"""CLI entrypoint (`python -m mc02_console`) for Windows 10/11 & Ubuntu 22.04 NUC."""

from __future__ import annotations

import argparse
import asyncio
import os
import signal
import socket
import sys
import webbrowser
from pathlib import Path
from typing import List, Optional, Tuple

from . import PROTOCOL_TAG, VERSION
from . import protocol as proto
from .app import Mc02ConsoleApp


def _discover_lan_ips() -> List[str]:
    ips: List[str] = []
    try:
        hostname = socket.gethostname()
        for info in socket.getaddrinfo(hostname, None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith("127.") and ip not in ips:
                ips.append(ip)
    except OSError:
        pass
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("192.168.4.1", 14550))
        ip = s.getsockname()[0]
        s.close()
        if not ip.startswith("127.") and ip not in ips:
            ips.insert(0, ip)
    except OSError:
        pass
    return ips


def _parse_host_port(spec: str) -> Tuple[str, int]:
    if ":" in spec:
        h, p = spec.rsplit(":", 1)
        return (h.strip() or "127.0.0.1", int(p))
    return (spec.strip() or "127.0.0.1", 9870)


def _has_gui_session() -> bool:
    if os.name == "nt":
        return True
    return bool(os.environ.get("DISPLAY") or os.environ.get("WAYLAND_DISPLAY"))


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(
        prog="mc02_console",
        description="MC02 Wheel-Leg Robot Cross-Platform Lightweight Web Debug Console",
    )
    p.add_argument("--host", default="127.0.0.1", help="HTTP/WS listen host (default: 127.0.0.1; use 0.0.0.0 on NUC)")
    p.add_argument("--port", type=int, default=8765, help="HTTP/WS port (default: 8765)")
    p.add_argument("--mode", choices=["udp", "demo", "serial", "idle"], default="udp", help="Initial transport mode")
    p.add_argument("--demo", action="store_true", help="Shortcut for --mode demo")
    p.add_argument("--pico-host", default=proto.DEFAULT_WIFI_HOST, help="Pico 2 W SoftAP IP (default: 192.168.4.1)")
    p.add_argument("--pico-port", type=int, default=proto.DEFAULT_UDP_PORT, help="Pico 2 W UDP port (default: 14550)")
    p.add_argument("--serial-port", default="", help="USB-UART device for --mode serial (requires pyserial)")
    p.add_argument("--baud", type=int, default=proto.DEFAULT_BAUDRATE, help="Serial baudrate (default: 921600)")
    p.add_argument("--no-browser", action="store_true", help="Do not automatically open browser")
    p.add_argument("--enable-tcp-cli", action="store_true", help="Enable raw TCP CLI stream bridge (:14551)")
    p.add_argument("--tcp-cli-port", type=int, default=14551, help="TCP CLI bridge port (default: 14551)")
    p.add_argument("--enable-pty", action="store_true", help="Enable POSIX PTY (/tmp/mc02-wireless-uart) on Linux")
    p.add_argument("--enable-vofa", action="store_true", help="Enable VOFA+ TCP stream server (:14552)")
    p.add_argument("--vofa-port", type=int, default=14552, help="VOFA+ TCP server port (default: 14552)")
    p.add_argument("--vofa-proto", choices=["justfloat", "firewater"], default="justfloat", help="VOFA+ stream protocol")
    p.add_argument("--plotjuggler", default="", help="Stream PlotJuggler UDP JSON to host:port (e.g. 127.0.0.1:9870)")
    p.add_argument("--wpm-url", default="", help="Optional WPM-PRO HTTP /api/state endpoint URL (or 'auto')")
    p.add_argument("--wpm-hz", type=float, default=2.0, help="WPM-PRO HTTP polling rate in Hz (default: 2.0)")
    p.add_argument("--wpm-auto", action="store_true", help="Auto-discover WPM-PRO-V2 on 192.168.4.100..107 & 192.168.4.1")
    p.add_argument("--data-dir", default="", help="Directory for recordings/ and logs/ (default: pc_console/)")
    return p


def resolve_assets_dir(pc_console_dir: Path) -> Optional[Path]:
    """Locate 3D chassis assets, preferring standalone bundled assets over repo Android assets."""
    bundled = Path(pc_console_dir) / "assets" / "chassis"
    if bundled.is_dir():
        return bundled
    repo_assets = (
        Path(pc_console_dir).parent / "android_app" / "app" / "src" / "main" / "assets" / "chassis"
    )
    if repo_assets.is_dir():
        return repo_assets
    return None


async def _run(args: argparse.Namespace) -> int:
    pkg_dir = Path(__file__).resolve().parent
    pc_console_dir = pkg_dir.parent
    web_dir = pc_console_dir / "web"
    assets_dir = resolve_assets_dir(pc_console_dir)
    data_dir = Path(args.data_dir) if args.data_dir else pc_console_dir

    mode = "demo" if args.demo else args.mode
    pj_target = _parse_host_port(args.plotjuggler) if args.plotjuggler else None

    app = Mc02ConsoleApp(
        web_dir=web_dir,
        assets_dir=assets_dir,
        data_dir=data_dir,
        bind_host=args.host,
        http_port=args.port,
        initial_mode=mode,
        pico_host=args.pico_host,
        pico_port=args.pico_port,
        serial_port=args.serial_port,
        baudrate=args.baud,
        enable_tcp_cli=args.enable_tcp_cli,
        tcp_cli_port=args.tcp_cli_port,
        enable_pty=args.enable_pty,
        enable_vofa=args.enable_vofa,
        vofa_port=args.vofa_port,
        vofa_proto=args.vofa_proto,
        plotjuggler_target=pj_target,
        wpm_url=args.wpm_url,
        wpm_hz=args.wpm_hz,
        wpm_auto=args.wpm_auto,
    )

    stop_event = asyncio.Event()
    loop = asyncio.get_running_loop()
    for sig_name in ("SIGINT", "SIGTERM"):
        sig = getattr(signal, sig_name, None)
        if sig is not None:
            try:
                loop.add_signal_handler(sig, stop_event.set)
            except (NotImplementedError, RuntimeError):
                pass

    bound_host, bound_port = await app.start()
    local_url = f"http://127.0.0.1:{bound_port}"
    print("=" * 68)
    print(f" MC02 PC Web Console v{VERSION} ({PROTOCOL_TAG})")
    print("=" * 68)
    print(f" Local URL    : {local_url}")
    if bound_host == "0.0.0.0":
        for ip in _discover_lan_ips():
            print(f" LAN URL      : http://{ip}:{bound_port}")
        print(f" SSH Tunnel   : ssh -N -L {bound_port}:127.0.0.1:{bound_port} <user>@<nuc-ip>")
    print(f" Mode         : {mode} (Pico={args.pico_host}:{args.pico_port})")
    print(f" Recordings   : {app.recorder.recordings_dir}")
    if app.tcp_cli_bridge.running:
        print(f" TCP CLI Raw  : {app.tcp_cli_bridge.host}:{app.tcp_cli_bridge.port}")
    if app.pty_bridge.enabled:
        print(f" Linux PTY    : {app.pty_bridge.symlink_path} -> {app.pty_bridge.pts_path}")
    if app.vofa_bridge.tcp.running:
        print(f" VOFA+ TCP    : {app.vofa_bridge.tcp.host}:{app.vofa_bridge.tcp.port} ({app.vofa_bridge.protocol})")
    if app.pj_bridge.enabled:
        print(f" PlotJuggler  : udp://{app.pj_bridge.host}:{app.pj_bridge.port}")
    if app.wpm_poller.enabled:
        print(f" WPM-PRO HTTP : {app.wpm_poller.url} ({app.wpm_poller.poll_hz:.1f} Hz)")
    elif app._init_wpm_auto:
        print(f" WPM-PRO HTTP : auto-discovering 192.168.4.100..107 / 192.168.4.1 ({app._init_wpm_hz:.1f} Hz)")
    print(" Press Ctrl+C to stop.")
    print("=" * 68, flush=True)

    if not args.no_browser and _has_gui_session():
        try:
            webbrowser.open(local_url)
        except Exception:
            pass

    try:
        await stop_event.wait()
    except (KeyboardInterrupt, asyncio.CancelledError):
        pass
    finally:
        await app.stop()
    return 0


def main(argv: Optional[List[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        return asyncio.run(_run(args))
    except KeyboardInterrupt:
        return 0


if __name__ == "__main__":
    sys.exit(main())
