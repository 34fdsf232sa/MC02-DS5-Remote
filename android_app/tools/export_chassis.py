"""Run python tools/export_chassis.py DESCRIPTION_DIRECTORY_OR_JOINTED_ZIP with numpy and vtk installed."""
from pathlib import Path
import shutil, tempfile, zipfile
import json, struct, sys, xml.etree.ElementTree as ET
import numpy as np
import vtk
from vtk.util.numpy_support import vtk_to_numpy


root = Path(sys.argv[1])
archive = zipfile.ZipFile(root) if root.is_file() else None
if archive:
    source, = [n for n in archive.namelist() if n.endswith('.urdf')]
    tree = ET.parse(archive.open(source))
    tmp = tempfile.TemporaryDirectory()
else:
    source = 'balance_chassis_description/urdf/balance_chassis.urdf'
    tree = ET.parse(root/'urdf/balance_chassis.urdf')
def xyz(element, attr='xyz'):
    return list(map(float, element.get(attr, '0 0 0').split()))

def packed(a):
    return np.rint(a*100000).astype('<i2').tobytes()

def convert(link):
    name = link.get('name')
    visual = link.find('visual')
    assert xyz(visual.find('origin')) == [0]*3 and xyz(visual.find('origin'), 'rpy') == [0]*3
    uri = visual.find('geometry/mesh').get('filename')
    if archive:
        path = Path(tmp.name)/'current.stl'
        with archive.open(uri) as stream, path.open('wb') as out:
            shutil.copyfileobj(stream,out,512*1024)
    else:
        path = root / uri.split('description/')[1]
    stl = vtk.vtkSTLReader()
    stl.SetFileName(str(path))
    stl.Update()
    edges = vtk.vtkFeatureEdges()
    edges.SetInputConnection(stl.GetOutputPort())
    edges.ManifoldEdgesOff()
    edges.SetFeatureAngle(32)
    edges.Update()
    poly = edges.GetOutput()
    lines = vtk_to_numpy(poly.GetPoints().GetData())[vtk_to_numpy(poly.GetLines().GetConnectivityArray()).reshape(-1,2)]
    lengths = np.linalg.norm(lines[:,0]-lines[:,1],axis=1)
    limit = 32000 if name=='base_link' else 7500
    threshold = .0025 if name=='base_link' else .0007
    if len(lines)>limit: threshold = max(threshold,np.partition(lengths,-limit)[-limit])
    lines = lines[lengths >= threshold]
    del edges, poly, lengths
    if name.startswith('gw_'):
        radius = float(link.find('collision/geometry/cylinder').get('radius'))
        t = np.linspace(0, 2*np.pi, 65)
        for y in (-.005, .005):
            ring = np.stack([radius*np.cos(t),np.full_like(t,y),radius*np.sin(t)],axis=1)
            lines = np.vstack([lines,np.stack([ring[:-1],ring[1:]],axis=1)])
    if name.endswith('_wheel'):
        # Rounded tyres have no sharp edges. Trace actual CAD sections across the tread.
        bounds = stl.GetOutput().GetBounds()
        for y in np.linspace(bounds[2]*.8,bounds[3]*.8,3):
            plane = vtk.vtkPlane()
            plane.SetNormal(0,1,0)
            plane.SetOrigin(0,y,0)
            cutter = vtk.vtkCutter()
            cutter.SetCutFunction(plane)
            cutter.SetInputConnection(stl.GetOutputPort())
            cutter.Update()
            cut = cutter.GetOutput()
            tread = vtk_to_numpy(cut.GetPoints().GetData())[vtk_to_numpy(cut.GetLines().GetConnectivityArray()).reshape(-1,2)]
            lines = np.vstack([lines,tread[np.linalg.norm(tread[:,0],axis=1)>.063]])
    # Keep a separate depth mesh so simplification never changes the CAD strokes.
    model = stl.GetOutput()
    if model.GetNumberOfCells() > 500000:
        cluster = vtk.vtkQuadricClustering()
        cluster.SetInputData(model)
        cluster.SetNumberOfDivisions(128,144,128)
        cluster.UseInputPointsOn()
        cluster.Update()
        model = cluster.GetOutput()
    lod = vtk.vtkQuadricDecimation()
    lod.SetInputData(model)
    lod.SetTargetReduction(max(0,1-(100000 if name=='base_link' else 11500)/model.GetNumberOfCells()))
    lod.Update()
    mesh = lod.GetOutput()
    faces = vtk_to_numpy(mesh.GetPoints().GetData())[vtk_to_numpy(mesh.GetPolys().GetConnectivityArray())]
    assert len(lines) and max(abs(lines).max(),abs(faces).max())<0.32767
    print(name,len(faces)//3,len(lines),flush=True)
    return [packed(faces),packed(lines)]

links = {l.get('name'):convert(l) for l in tree.findall('link')}
if archive:
    archive.close()
    tmp.cleanup()

bindings = []
for joint in tree.findall('joint'):
    origin = joint.find('origin')
    axis_el = joint.find('axis')
    axis = xyz(axis_el) if axis_el is not None else [0.0, 0.0, 0.0]
    rpy = xyz(origin, 'rpy')
    bindings.append([
        joint.get('name'),
        joint.find('parent').get('link'),
        joint.find('child').get('link'),
        xyz(origin),
        axis,
        rpy,
    ])

order = ['base_link'] + [row[2] for row in bindings]
assert len(order) == len(links) and set(order) == set(links)
assert len([n for n in order if not n.startswith('gw_')]) in (15, 18)
assert all(order.index(parent) < order.index(child) and axis in ([0.0, 1.0, 0.0], [0.0, 0.0, 1.0], [0.0, 0.0, 0.0])
           for _, parent, child, _, axis, _ in bindings)
assets = Path(__file__).resolve().parents[1]/'app/src/main/assets/chassis'
assets.mkdir(parents=True, exist_ok=True)
with (assets/'cad.mesh').open('wb') as out:
    for name in order:
        for data in links[name]:
            out.write(struct.pack('>I', len(data)))
            out.write(data)
manifest = dict(source=source, links=order, joints=bindings)
(assets/'binding.json').write_text(json.dumps(manifest, indent=2) + '\n', encoding='utf8')
