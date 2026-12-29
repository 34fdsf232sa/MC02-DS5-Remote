"""Build standalone portable MC02 PC Web Console release archives (Windows .zip + Ubuntu .tar.gz)."""

from __future__ import annotations

import argparse
import hashlib
import io
import sys
import tarfile
import time
import zipfile
from pathlib import Path
from typing import Dict, List, Optional, Tuple

PC_CONSOLE_DIR = Path(__file__).resolve().parents[1]
if str(PC_CONSOLE_DIR) not in sys.path:
    sys.path.insert(0, str(PC_CONSOLE_DIR))

from mc02_console import VERSION  # noqa: E402

LF_REQUIRED_REL = frozenset({
    "start_ubuntu.sh",
    "systemd/mc02-pc-console.service",
})
EXECUTABLE_REL = frozenset({
    "start_ubuntu.sh",
})


def _collect_payload_entries(pc_dir: Path) -> List[Tuple[str, bytes, int]]:
    """Collect deterministic `(arc_rel_path, raw_bytes, unix_mode)` tuples."""
    entries: Dict[str, Tuple[bytes, int]] = {}

    def add_file(rel_posix: str, src_path: Path) -> None:
        raw = src_path.read_bytes()
        if rel_posix in LF_REQUIRED_REL:
            raw = raw.replace(b"\r\n", b"\n")
        mode = 0o755 if rel_posix in EXECUTABLE_REL else 0o644
        entries[rel_posix] = (raw, mode)

    for top_file in ("README.md", "start_windows.bat", "start_windows.ps1", "start_ubuntu.sh"):
        p = pc_dir / top_file
        if not p.is_file():
            raise FileNotFoundError(f"Missing required launcher/doc: {p}")
        add_file(top_file, p)

    svc = pc_dir / "systemd" / "mc02-pc-console.service"
    if not svc.is_file():
        raise FileNotFoundError(f"Missing systemd unit: {svc}")
    add_file("systemd/mc02-pc-console.service", svc)

    for py_path in sorted((pc_dir / "mc02_console").glob("*.py")):
        add_file(f"mc02_console/{py_path.name}", py_path)

    for web_path in sorted((pc_dir / "web").iterdir()):
        if web_path.is_file():
            add_file(f"web/{web_path.name}", web_path)

    for test_path in sorted((pc_dir / "tests").glob("*.py")):
        add_file(f"tests/{test_path.name}", test_path)

    # Bundle 38-link 3D CAD assets for offline standalone operation
    repo_assets = pc_dir.parent / "android_app" / "app" / "src" / "main" / "assets" / "chassis"
    bundled_assets = pc_dir / "assets" / "chassis"
    chassis_dir = repo_assets if repo_assets.is_dir() else bundled_assets
    if not chassis_dir.is_dir():
        raise FileNotFoundError(f"Missing 3D chassis assets in {repo_assets} or {bundled_assets}")

    for asset_name in ("binding.json", "cad.mesh"):
        ap = chassis_dir / asset_name
        if not ap.is_file():
            raise FileNotFoundError(f"Missing required chassis asset: {ap}")
        add_file(f"assets/chassis/{asset_name}", ap)

    # Optional animated placement/standup guide (include automatically when present)
    for opt_asset in ("p2_guide.json",):
        for cand_dir in (bundled_assets, repo_assets):
            opt_path = cand_dir / opt_asset
            if opt_path.is_file():
                add_file(f"assets/chassis/{opt_asset}", opt_path)
                break

    return [(k, *entries[k]) for k in sorted(entries.keys())]


def _sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as fp:
        for chunk in iter(lambda: fp.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def build_release_archives(
    out_dir: Path,
    pc_dir: Path = PC_CONSOLE_DIR,
    version: str = VERSION,
) -> Dict[str, Path]:
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    prefix = f"mc02-pc-console-v{version}"
    items = _collect_payload_entries(pc_dir)

    zip_path = out_dir / f"{prefix.replace('mc02-pc-console', 'MC02-PC-Console')}-portable.zip"
    tgz_path = out_dir / f"{prefix.replace('mc02-pc-console', 'MC02-PC-Console')}-ubuntu-nuc.tar.gz"
    sums_path = out_dir / "SHA256SUMS.txt"

    fixed_date_time = time.localtime(time.time())[:6]

    with zipfile.ZipFile(
        zip_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6
    ) as zf:
        for rel_posix, raw, mode in items:
            zi = zipfile.ZipInfo(f"{prefix}/{rel_posix}", date_time=fixed_date_time)
            zi.create_system = 3  # Unix permissions metadata preserved
            zi.external_attr = ((0o100000 | mode) & 0xFFFF) << 16
            zf.writestr(zi, raw, compress_type=zipfile.ZIP_DEFLATED, compresslevel=6)

    now_sec = int(time.time())
    with tarfile.open(tgz_path, "w:gz", compresslevel=6) as tf:
        for rel_posix, raw, mode in items:
            ti = tarfile.TarInfo(f"{prefix}/{rel_posix}")
            ti.size = len(raw)
            ti.mode = mode
            ti.mtime = now_sec
            ti.uname = "mc02"
            ti.gname = "mc02"
            tf.addfile(ti, io.BytesIO(raw))

    lines = [
        f"{_sha256_file(zip_path)}  {zip_path.name}",
        f"{_sha256_file(tgz_path)}  {tgz_path.name}",
    ]
    sums_path.write_bytes(("\n".join(lines) + "\n").encode("utf-8"))
    return {"zip": zip_path, "tar_gz": tgz_path, "sha256": sums_path}


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Build standalone MC02 PC Web Console archives (.zip + .tar.gz + SHA256SUMS.txt)."
    )
    parser.add_argument("--out-dir", required=True, help="Output directory for generated archives")
    args = parser.parse_args(argv)
    out = build_release_archives(Path(args.out_dir))
    for k, p in out.items():
        print(f"{k}: {p} ({p.stat().st_size} bytes)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
