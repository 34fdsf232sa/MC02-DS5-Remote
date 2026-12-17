"""python tools/merge_visuals.py OLD_CHASSIS_APK export_manifest.json"""
import json, struct, sys, zipfile
from pathlib import Path
import numpy as np

assets = Path(__file__).resolve().parents[1]/'app/src/main/assets/chassis'
def unpack(meta, raw):
    blocks = {}
    off = 0
    for name in meta['links']:
        pair = []
        for stride in (18,12):
            n, = struct.unpack_from('>I',raw,off)
            off += 4
            assert n and n % stride == 0
            pair.append(raw[off:off+n])
            off += n
        blocks[name] = pair
    assert off == len(raw)
    return blocks

meta = json.loads((assets/'binding.json').read_text())
blocks = unpack(meta,(assets/'cad.mesh').read_bytes())
with zipfile.ZipFile(sys.argv[1]) as apk:
    old = json.loads(apk.read('assets/chassis/binding.json'))
    prior = unpack(old,apk.read('assets/chassis/cad.mesh'))
assert all(j in old['joints'] for j in meta['joints'])
for joint in old['joints']:
    key,parent,name,_,_ = joint
    if name.startswith('gw_') and name not in blocks:
        assert parent == 'base_link'
        blocks[name] = prior[name]
        meta['links'].append(name)
        meta['joints'].append(joint)
assert len(blocks)==35 and len(meta['joints'])==34
meta['guideSource'] = old['source']
regions = json.loads(Path(sys.argv[2]).read_text(encoding='utf-8-sig'))['chassis_retrofits_verified']
lines = np.frombuffer(blocks['base_link'][1],'<i2').reshape(-1,2,3)
mask = np.zeros(len(lines),bool)
for key,part in regions.items():
    if key.startswith('Pico2W'):
        box = np.array(part['bbox_ros_mm'])*100
        mask |= ((lines>=box[:3]-5)&(lines<=box[3:]+5)).all(axis=(1,2))
assert mask.any()
blocks['base_link'][1] = lines[~mask].tobytes()+lines[mask].tobytes()
meta['picoRegionVertices'] = int(mask.sum()*2)
with (assets/'cad.mesh').open('wb') as f:
    for n in meta['links']:
        for b in blocks[n]:
            f.write(struct.pack('>I',len(b)))
            f.write(b)
(assets/'binding.json').write_text(json.dumps(meta,indent=2)+'\n')
print(len(blocks),mask.sum())
