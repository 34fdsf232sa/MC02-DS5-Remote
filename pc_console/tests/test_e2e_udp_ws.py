import asyncio
import base64
import hashlib
import json
import os
import socket
import struct
import sys
import tempfile
import unittest
from pathlib import Path

PC_CONSOLE_DIR = Path(__file__).resolve().parents[1]
REPO_ROOT = PC_CONSOLE_DIR.parent
if str(PC_CONSOLE_DIR) not in sys.path:
    sys.path.insert(0, str(PC_CONSOLE_DIR))

from mc02_console import keymap as km
from mc02_console import protocol as proto
from mc02_console.app import Mc02ConsoleApp


class _MiniWsClient:
    """Minimal stdlib-only RFC-6455 client for testing HttpWsServer end-to-end."""

    def __init__(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter) -> None:
        self.reader = reader
        self.writer = writer

    @classmethod
    async def connect(cls, host: str, port: int) -> "_MiniWsClient":
        reader, writer = await asyncio.open_connection(host, port)
        key = base64.b64encode(os.urandom(16)).decode("ascii")
        req = (
            f"GET /ws HTTP/1.1\r\n"
            f"Host: {host}:{port}\r\n"
            "Upgrade: websocket\r\n"
            "Connection: Upgrade\r\n"
            f"Sec-WebSocket-Key: {key}\r\n"
            "Sec-WebSocket-Version: 13\r\n\r\n"
        ).encode("ascii")
        writer.write(req)
        await writer.drain()
        hdr = await reader.readuntil(b"\r\n\r\n")
        expected_accept = base64.b64encode(
            hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode("ascii")).digest()
        ).decode("ascii")
        if b"101 Switching Protocols" not in hdr or expected_accept.encode("ascii") not in hdr:
            raise AssertionError(f"WS handshake failed: {hdr!r}")
        return cls(reader, writer)

    async def send_json(self, obj: dict) -> None:
        payload = json.dumps(obj).encode("utf-8")
        mask = os.urandom(4)
        hdr = bytearray([0x81])
        n = len(payload)
        if n < 126:
            hdr.append(0x80 | n)
        elif n <= 0xFFFF:
            hdr.append(0x80 | 126)
            hdr.extend(struct.pack(">H", n))
        else:
            hdr.append(0x80 | 127)
            hdr.extend(struct.pack(">Q", n))
        hdr.extend(mask)
        masked = bytes(payload[i] ^ mask[i & 3] for i in range(n))
        self.writer.write(bytes(hdr) + masked)
        await self.writer.drain()

    async def recv_json(self, timeout: float = 3.0) -> dict:
        while True:
            b0, b1 = await asyncio.wait_for(self.reader.readexactly(2), timeout=timeout)
            opcode = b0 & 0x0F
            length = b1 & 0x7F
            if length == 126:
                length = struct.unpack(">H", await self.reader.readexactly(2))[0]
            elif length == 127:
                length = struct.unpack(">Q", await self.reader.readexactly(8))[0]
            data = await asyncio.wait_for(self.reader.readexactly(length), timeout=timeout)
            if opcode == 0x1:
                return json.loads(data.decode("utf-8"))
            if opcode == 0x8:
                raise EOFError("WS closed")

    async def close(self) -> None:
        try:
            self.writer.close()
            await self.writer.wait_closed()
        except Exception:
            pass


async def _http_get(host: str, port: int, path: str) -> tuple:
    reader, writer = await asyncio.open_connection(host, port)
    writer.write(f"GET {path} HTTP/1.1\r\nHost: {host}:{port}\r\nConnection: close\r\n\r\n".encode("ascii"))
    await writer.drain()
    raw = await reader.read()
    writer.close()
    await writer.wait_closed()
    head, body = raw.split(b"\r\n\r\n", 1)
    lines = head.decode("latin-1").split("\r\n")
    status = int(lines[0].split()[1])
    headers = {k.lower(): v.strip() for k, v in (l.split(":", 1) for l in lines[1:] if ":" in l)}
    return status, headers, body


class E2eUdpWsTest(unittest.TestCase):
    def test_udp_ws_http_and_commands_roundtrip(self):
        async def _run():
            # Mock Pico UDP endpoint
            pico_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            pico_sock.bind(("127.0.0.1", 0))
            pico_sock.setblocking(False)
            pico_port = pico_sock.getsockname()[1]

            received_cmds = []
            estop_count = 0
            mock_cli_seq = 0
            loop = asyncio.get_running_loop()
            client_addr = None

            async def mock_pico_loop():
                nonlocal client_addr, estop_count, mock_cli_seq
                while True:
                    data, addr = await loop.sock_recvfrom(pico_sock, 1024)
                    if len(data) >= 3 and data[0] == proto.SOF0 and data[1] == proto.SOF1:
                        mtype = data[2]
                        if mtype == proto.MSG_APP_HELLO:
                            self.assertIsNotNone(proto.decode_app_hello(data))
                            client_addr = addr
                            # Emit telemetry + ext + CLI upon discovery/heartbeat
                            tlm = proto.encode_telemetry(proto.TelemetryFrame(seq=10, loop_hz=500, torque_scale_pct=75))
                            ext = proto.encode_telemetry_ext(proto.TelemetryExtFrame(seq=10, battery_v=24.6, standup_mode=2))
                            cli = proto.encode_cli_chunk(mock_cli_seq & 0xFF, b"FDCAN1: TEC=0 REC=0 LEC=7 BO=0 EP=0 EW=0\r\n")
                            mock_cli_seq += 1
                            pico_sock.sendto(tlm + ext + cli, client_addr)
                        elif mtype == proto.MSG_APP_CMD_UP:
                            cmd = proto.decode_app_command(data)
                            self.assertIsNotNone(cmd)
                            received_cmds.append(cmd)
                            if cmd["cmd_id"] == proto.ACT_EMERGENCY_STOP:
                                estop_count += 1
                            ack = proto.encode_ack(
                                proto.AckFrame(seq=cmd["seq"], cmd_id=cmd["cmd_id"], status=proto.ACK_OK)
                            )
                            pico_sock.sendto(ack, addr)
                        elif mtype == proto.MSG_KEYMAP_CFG_UP:
                            prof = km.GamepadProfile.from_wire_frame(data, km.TEAM_PRESETS)
                            self.assertIsNotNone(prof)
                            seq = data[3]
                            echo = prof.encode_wire_frame(proto.MSG_KEYMAP_CFG_DOWN, seq)
                            ack = proto.encode_ack(
                                proto.AckFrame(seq=seq, cmd_id=proto.ACT_PICO_GET_KEYMAP, status=proto.ACK_OK)
                            )
                            pico_sock.sendto(echo + ack, addr)

            pico_task = asyncio.create_task(mock_pico_loop())

            with tempfile.TemporaryDirectory() as tmp:
                assets_dir = REPO_ROOT / "android_app" / "app" / "src" / "main" / "assets" / "chassis"
                app = Mc02ConsoleApp(
                    web_dir=PC_CONSOLE_DIR / "web",
                    assets_dir=assets_dir if assets_dir.is_dir() else None,
                    data_dir=Path(tmp),
                    bind_host="127.0.0.1",
                    http_port=0,
                    initial_mode="udp",
                    pico_host="127.0.0.1",
                    pico_port=pico_port,
                )
                try:
                    _, port = await app.start()
                    # 1. Verify HTTP endpoints
                    st, hdrs, body = await _http_get("127.0.0.1", port, "/")
                    self.assertEqual(st, 200)
                    self.assertIn("no-store", hdrs.get("cache-control", ""))
                    self.assertIn(b"MC02 LabConsole v3", body)

                    st, hdrs, body = await _http_get("127.0.0.1", port, "/api/health")
                    self.assertEqual(st, 200)
                    self.assertTrue(json.loads(body)["ok"])

                    if assets_dir.is_dir():
                        st, _, body = await _http_get("127.0.0.1", port, "/assets/chassis/binding.json")
                        self.assertEqual(st, 200)
                        self.assertEqual(len(json.loads(body)["links"]), 38)

                    # 2. Connect WS client & collect messages
                    ws = await _MiniWsClient.connect("127.0.0.1", port)
                    init_msg = await ws.recv_json()
                    self.assertEqual(init_msg["type"], "init")
                    self.assertEqual(len(init_msg["presets"]), 5)

                    seen_types = set()
                    seen_ack_cmds = set()
                    keymap_synced = False

                    # Wait briefly for initial UDP telemetry + CLI batch
                    deadline = asyncio.get_running_loop().time() + 2.5
                    while asyncio.get_running_loop().time() < deadline and not {"tlm", "cli"}.issubset(seen_types):
                        msg = await ws.recv_json(timeout=2.5)
                        seen_types.add(msg["type"])
                        if msg["type"] == "tlm":
                            self.assertAlmostEqual(msg["ext"]["battery_v"], 24.6, places=2)
                            self.assertEqual(msg["ext"]["standup_mode"], 2)

                    self.assertIn("tlm", seen_types)
                    self.assertIn("cli", seen_types)

                    # Send strategy command + E-STOP + Keymap push
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_SET_TORQUE_SCALE, "arg_f32": [0.75, 0, 0]})
                    await ws.send_json({"type": "estop"})
                    await ws.send_json({"type": "keymap_push", "profile": km.YUELU_RM.to_dict(), "persist": True})

                    deadline = asyncio.get_running_loop().time() + 3.0
                    while asyncio.get_running_loop().time() < deadline:
                        if (
                            proto.ACT_SET_TORQUE_SCALE in seen_ack_cmds
                            and proto.ACT_EMERGENCY_STOP in seen_ack_cmds
                            and keymap_synced
                            and estop_count >= 3
                        ):
                            break
                        msg = await ws.recv_json(timeout=2.0)
                        if msg["type"] == "ack":
                            seen_ack_cmds.add(msg["data"]["cmd_id"])
                            self.assertTrue(msg["data"]["ok"])
                            self.assertIsNotNone(msg["data"]["rtt_ms"])
                        elif msg["type"] == "keymap":
                            keymap_synced = True
                            self.assertEqual(msg["data"]["presetId"], proto.KEYMAP_PRESET_YUELU_RM)

                    self.assertIn(proto.ACT_SET_TORQUE_SCALE, seen_ack_cmds)
                    self.assertIn(proto.ACT_EMERGENCY_STOP, seen_ack_cmds)
                    self.assertGreaterEqual(estop_count, 3)
                    self.assertTrue(keymap_synced)

                    await ws.close()
                finally:
                    pico_task.cancel()
                    try:
                        await pico_task
                    except asyncio.CancelledError:
                        pass
                    pico_sock.close()
                    await app.stop()

        asyncio.run(_run())


if __name__ == "__main__":
    unittest.main()
