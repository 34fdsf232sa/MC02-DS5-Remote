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
from mc02_console.transports import sock_recvfrom_compat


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
                    data, addr = await sock_recvfrom_compat(loop, pico_sock, 1024)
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
                    auto_sync_on_connect=False,
                )
                try:
                    _, port = await app.start()
                    # 1. Verify HTTP endpoints
                    st, hdrs, body = await _http_get("127.0.0.1", port, "/")
                    self.assertEqual(st, 200)
                    self.assertIn("no-store", hdrs.get("cache-control", ""))
                    self.assertIn(b"MC02 LabConsole v4", body)
                    self.assertIn(b"stage-ghost", body)
                    self.assertIn(b"stage-dither", body)
                    self.assertIn(b"top-theme-btn", body)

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

    def test_v63_mcu_0x82_only_contract_e2e(self):
        async def _run():
            pico_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            pico_sock.bind(("127.0.0.1", 0))
            pico_sock.setblocking(False)
            pico_port = pico_sock.getsockname()[1]

            standup_mode = 0
            model_kind = 0
            mit_mode = 0
            seen_wire_cmds = []
            mock_cli_seq = 0
            loop = asyncio.get_running_loop()

            async def mock_v63_loop():
                nonlocal standup_mode, model_kind, mit_mode, mock_cli_seq
                while True:
                    data, addr = await sock_recvfrom_compat(loop, pico_sock, 1024)
                    if len(data) < 3 or data[0] != proto.SOF0 or data[1] != proto.SOF1:
                        continue
                    mtype = data[2]
                    if mtype == proto.MSG_APP_HELLO:
                        # v6.3 MCU emits ONLY 0x82 + 0x84 + 0x85 (NO 0x86 TelemetryExt)
                        sflags = proto.TLM_STATUS_IMU_ONLINE | proto.TLM_STATUS_HIPS_ONLINE
                        if model_kind:
                            sflags |= proto.TLM_STATUS_FULL_MODEL
                        cflags = proto.TLM_CFG_PURE_TORQUE if mit_mode else 0
                        tlm = proto.encode_telemetry(
                            proto.TelemetryFrame(
                                seq=5,
                                status_flags=sflags,
                                config_flags=cflags,
                                loop_hz=500,
                                infer_last_us=61,
                            )
                        )
                        cli = proto.encode_cli_chunk(
                            mock_cli_seq & 0xFF, b"[MC02] rl profile p0 ready\r\n"
                        )
                        mock_cli_seq += 1
                        dump_raw = b'{"profile":"p2","profile_default_s":6,"standup_mode":0,"last_fault":0,"rl_fault":0,"stop_incomplete":false,"disable_tx_fails":0}\r\n'
                        dump_chunks = bytearray()
                        for off in range(0, len(dump_raw), 57):
                            dump_chunks.extend(
                                proto.encode_cli_chunk(mock_cli_seq & 0xFF, dump_raw[off : off + 57])
                            )
                            mock_cli_seq += 1
                        pico_sock.sendto(tlm + cli + bytes(dump_chunks), addr)
                    elif mtype == proto.MSG_APP_CMD_UP:
                        cmd = proto.decode_app_command(data)
                        self.assertIsNotNone(cmd)
                        cid = cmd["cmd_id"]
                        u8 = cmd["arg_u8"]
                        seq = cmd["seq"]
                        seen_wire_cmds.append((cid, u8))

                        if cid == proto.ACT_SET_STANDUP_MODE:
                            if u8 > proto.STANDUP_MODE_MAX:
                                ack = proto.AckFrame(seq, cid, proto.ACK_ERR_INVALID_ARG)
                            else:
                                standup_mode = u8
                                if u8 in (2, 3):
                                    model_kind = 1
                                elif u8 in (0, 1):
                                    model_kind = 0
                                ack = proto.AckFrame(
                                    seq, cid, proto.ACK_OK, (standup_mode, model_kind, 0, 0)
                                )
                            pico_sock.sendto(proto.encode_ack(ack), addr)
                        elif cid == proto.ACT_SET_MODEL_AND_MIT:
                            model_kind, mit_mode, standup_mode = proto.resolve_standup_from_0x09(u8)
                            ack = proto.AckFrame(
                                seq, cid, proto.ACK_OK, (model_kind, mit_mode, standup_mode, 0)
                            )
                            pico_sock.sendto(proto.encode_ack(ack), addr)
                        elif cid in (proto.ACT_TRIGGER_RECOVERY, proto.ACT_SET_CHASSIS_MODE):
                            pico_sock.sendto(
                                proto.encode_ack(proto.AckFrame(seq, cid, proto.ACK_ERR_UNSUPPORTED)),
                                addr,
                            )
                        elif cid == proto.ACT_ARM_TELEOP:
                            pico_sock.sendto(
                                proto.encode_ack(
                                    proto.AckFrame(
                                        seq,
                                        cid,
                                        proto.ACK_ERR_SENSOR_OFFLINE,
                                        detail_u32=proto.ACK_DETAIL_STOP_INCOMPLETE,
                                    )
                                ),
                                addr,
                            )
                        elif cid == proto.ACT_PICO_GET_KEYMAP:
                            down = km.MC02_DEFAULT.encode_wire_frame(proto.MSG_KEYMAP_CFG_DOWN, seq)
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK)
                            pico_sock.sendto(down + proto.encode_ack(ack), addr)
                        elif cid == proto.ACT_PICO_ENTER_BOOTSEL:
                            status = proto.ACK_OK if u8 == proto.PICO_BOOTSEL_MAGIC else proto.ACK_ERR_INVALID_ARG
                            pico_sock.sendto(proto.encode_ack(proto.AckFrame(seq, cid, status)), addr)
                        else:
                            pico_sock.sendto(
                                proto.encode_ack(proto.AckFrame(seq, cid, proto.ACK_OK)), addr
                            )

            pico_task = asyncio.create_task(mock_v63_loop())

            with tempfile.TemporaryDirectory() as tmp:
                app = Mc02ConsoleApp(
                    web_dir=PC_CONSOLE_DIR / "web",
                    assets_dir=None,
                    data_dir=Path(tmp),
                    bind_host="127.0.0.1",
                    http_port=0,
                    initial_mode="udp",
                    pico_host="127.0.0.1",
                    pico_port=pico_port,
                    auto_sync_on_connect=False,
                )
                try:
                    _, port = await app.start()
                    ws = await _MiniWsClient.connect("127.0.0.1", port)
                    init_msg = await ws.recv_json()
                    self.assertEqual([m["id"] for m in init_msg["standup_modes"]], [0, 1, 2, 3, 4])
                    self.assertEqual(len(init_msg["ground_profiles"]), 6)
                    self.assertIn("loop_hz_min", init_msg["screening_thresholds"])

                    # Wait for first 0x82-only telemetry (ext must be None) and parsed rl_dump
                    deadline = asyncio.get_running_loop().time() + 2.5
                    got_tlm = None
                    got_dump = None
                    while asyncio.get_running_loop().time() < deadline and (got_tlm is None or got_dump is None):
                        msg = await ws.recv_json(timeout=2.5)
                        if msg["type"] == "tlm" and got_tlm is None:
                            got_tlm = msg
                        elif msg["type"] == "cli" and msg.get("rl_dump"):
                            got_dump = msg["rl_dump"]
                    self.assertIsNotNone(got_tlm)
                    self.assertIsNone(got_tlm["ext"])
                    self.assertIsNotNone(got_dump)
                    self.assertEqual(got_dump["profile"], "p2")
                    self.assertFalse(app.status_dict()["has_ext"])

                    # Dispatch finalized contract test sequence
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_SET_STANDUP_MODE, "arg_u8": 2, "arg_i16": [1, 0, 0, 0]})
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_SET_STANDUP_MODE, "arg_u8": 5})
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_SET_MODEL_AND_MIT, "arg_u8": 0x0D})
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_TRIGGER_RECOVERY, "arg_u8": 1})
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_SET_CHASSIS_MODE, "arg_u8": 1})
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_ARM_TELEOP, "arg_u8": 1})
                    await ws.send_json({"type": "keymap_get"})
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_PICO_ENTER_BOOTSEL, "arg_u8": 0xB0})

                    acks = []
                    got_keymap = False
                    deadline = asyncio.get_running_loop().time() + 3.0
                    while asyncio.get_running_loop().time() < deadline and (len(acks) < 8 or not got_keymap):
                        msg = await ws.recv_json(timeout=2.5)
                        if msg["type"] == "ack":
                            acks.append(msg["data"])
                        elif msg["type"] == "keymap":
                            got_keymap = True

                    self.assertTrue(got_keymap)
                    self.assertIn((0x24, 0), seen_wire_cmds)
                    self.assertIn((0x23, 0xB0), seen_wire_cmds)

                    by_cmd = {}
                    for a in acks:
                        by_cmd.setdefault(a["cmd_id"], []).append(a)

                    # 0x0F: first arg=2 OK [2,1,0,0], second arg=5 -> 0x03
                    self.assertEqual(by_cmd[0x0F][0]["status"], proto.ACK_OK)
                    self.assertEqual(by_cmd[0x0F][0]["result_i16"], [2, 1, 0, 0])
                    self.assertEqual(by_cmd[0x0F][1]["status"], proto.ACK_ERR_INVALID_ARG)

                    # 0x09 bit0|bit2|bit3 -> model=1, mit=0, standup=4 (legacy_direct overrides lqr_route)
                    self.assertEqual(by_cmd[0x09][0]["status"], proto.ACK_OK)
                    self.assertEqual(by_cmd[0x09][0]["result_i16"], [1, 0, 4, 0])

                    # 0x10 & 0x11 reserved -> 0x05 ACK_ERR_UNSUPPORTED
                    self.assertEqual(by_cmd[0x10][0]["status"], proto.ACK_ERR_UNSUPPORTED)
                    self.assertEqual(by_cmd[0x11][0]["status"], proto.ACK_ERR_UNSUPPORTED)

                    # 0x0C detail_u32 = 0x200 StopIncomplete
                    self.assertEqual(by_cmd[0x0C][0]["status"], proto.ACK_ERR_SENSOR_OFFLINE)
                    self.assertIn("StopIncomplete", by_cmd[0x0C][0]["detail_message"])

                    # 0x24 keymap & 0x23 BOOTSEL
                    self.assertEqual(by_cmd[0x24][0]["status"], proto.ACK_OK)
                    self.assertEqual(by_cmd[0x23][0]["status"], proto.ACK_OK)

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

    def test_vnext_0x05_0x18_0x19_0x25_and_0x15_safety_lock_e2e(self):
        async def _run():
            pico_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            pico_sock.bind(("127.0.0.1", 0))
            pico_sock.setblocking(False)
            pico_port = pico_sock.getsockname()[1]

            wire_cmds = []
            wire_cli_tx = bytearray()
            cli_seq = 0
            loop = asyncio.get_running_loop()

            async def mock_vnext_loop():
                nonlocal cli_seq
                while True:
                    data, addr = await sock_recvfrom_compat(loop, pico_sock, 1024)
                    if len(data) < 3 or data[0] != proto.SOF0 or data[1] != proto.SOF1:
                        continue
                    mtype = data[2]
                    if mtype == proto.MSG_APP_HELLO:
                        # Hip 0 (LF) offline, hips 1/2/3 + wheels online -> mask 0x3E
                        tlm = proto.encode_telemetry(
                            proto.TelemetryFrame(
                                seq=1,
                                status_flags=proto.TLM_STATUS_IMU_ONLINE,
                                motor_online_mask=0x3E,
                                loop_hz=500,
                            )
                        )
                        pico_sock.sendto(tlm, addr)
                    elif mtype == proto.MSG_CLI_TX_UP:
                        chunk = proto.decode_cli_tx_chunk(data)
                        self.assertIsNotNone(chunk)
                        wire_cli_tx.extend(chunk.data)
                        if b"rl dump" in wire_cli_tx:
                            dump_raw = b'{"profile":"p3","profile_default_s":8,"standup_mode":0,"last_fault":0,"rl_fault":0,"stop_incomplete":false,"disable_tx_fails":0}\r\n'
                            out = bytearray()
                            for off in range(0, len(dump_raw), 57):
                                out.extend(proto.encode_cli_chunk(cli_seq & 0xFF, dump_raw[off : off + 57]))
                                cli_seq += 1
                            pico_sock.sendto(bytes(out), addr)
                            wire_cli_tx.clear()
                    elif mtype == proto.MSG_APP_CMD_UP:
                        cmd = proto.decode_app_command(data)
                        self.assertIsNotNone(cmd)
                        cid, u8, seq = cmd["cmd_id"], cmd["arg_u8"], cmd["seq"]
                        wire_cmds.append((cid, u8))
                        if cid == proto.ACT_SET_SAFE_PROFILE:
                            self.assertEqual(data[6:26], b"\x00" * 20)
                            ack = proto.AckFrame(
                                seq,
                                cid,
                                proto.ACK_OK,
                                (u8, 0, 1550, 380),
                                detail_u32=0x20261218,
                                reserved_u32=1400 | (2000 << 16),
                            )
                        elif cid == proto.ACT_SET_BUZZER_CFG:
                            if u8 == proto.BUZZER_OP_TEST_TONE:
                                self.assertEqual(data[8:26], b"\x00" * 18)
                                ack = proto.AckFrame(seq, cid, proto.ACK_OK, (0, 1, cmd["arg_i16"][0], 1))
                            else:
                                self.assertEqual(data[6:26], b"\x00" * 20)
                                ack = proto.AckFrame(seq, cid, proto.ACK_OK, (1 if u8 == 2 else 0, 0, 0, 1))
                        elif cid == proto.ACT_PICO_GET_VERSION:
                            self.assertEqual(data[5:26], b"\x00" * 21)
                            caps = proto.PICO_CAP_CLI_0X05 | proto.PICO_CAP_PROFILE_0X18
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK, (3, 3, 0, 2), 0x62B88361, caps)
                        else:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK)
                        pico_sock.sendto(proto.encode_ack(ack), addr)

            pico_task = asyncio.create_task(mock_vnext_loop())

            with tempfile.TemporaryDirectory() as tmp:
                app = Mc02ConsoleApp(
                    web_dir=PC_CONSOLE_DIR / "web",
                    assets_dir=None,
                    data_dir=Path(tmp),
                    bind_host="127.0.0.1",
                    http_port=0,
                    initial_mode="udp",
                    pico_host="127.0.0.1",
                    pico_port=pico_port,
                    auto_sync_on_connect=False,
                )
                try:
                    _, port = await app.start()
                    ws = await _MiniWsClient.connect("127.0.0.1", port)
                    init_msg = await ws.recv_json()
                    self.assertEqual(init_msg["type"], "init")

                    # Wait for fresh telemetry (mask=0x3E: hip 0 offline, hips 1..3 healthy online)
                    deadline = asyncio.get_running_loop().time() + 2.5
                    while asyncio.get_running_loop().time() < deadline:
                        msg = await ws.recv_json(timeout=2.5)
                        if msg["type"] == "tlm":
                            break

                    # 1. Retired 0x12 blocked locally (never hits wire)
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_ZERO_HIPS_FLOOR, "arg_u8": 1})
                    # 2. 0x15 for ALL (0xFF) and healthy hip 1 blocked locally (never hits wire)
                    await ws.send_json({"type": "clear_hip_error", "hip_index": 0xFF})
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_CLEAR_HIP_ERROR, "arg_u8": 1})
                    # 3. 0x15 for offline hip 0 ALLOWED on wire
                    await ws.send_json({"type": "clear_hip_error", "hip_index": 0})
                    # 4. 0x18, 0x19, 0x25, 0x05 CLI TX
                    await ws.send_json({"type": "set_safe_profile", "profile_idx": 3})
                    await ws.send_json({"type": "buzzer_cfg", "op": 2})
                    await ws.send_json({"type": "buzzer_cfg", "op": 3, "tone_id": 5})
                    await ws.send_json({"type": "pico_get_version"})
                    await ws.send_json({"type": "cli_tx", "text": "rl dump", "newline": True})

                    acks = []
                    got_dump = None
                    deadline = asyncio.get_running_loop().time() + 3.0
                    while asyncio.get_running_loop().time() < deadline and (len(acks) < 8 or got_dump is None):
                        msg = await ws.recv_json(timeout=2.5)
                        if msg["type"] == "ack":
                            acks.append(msg["data"])
                        elif msg["type"] == "cli" and msg.get("rl_dump"):
                            got_dump = msg["rl_dump"]

                    # Verify wire safety: neither 0x12 nor blocked 0x15 targets reached UDP
                    self.assertNotIn((0x12, 1), wire_cmds)
                    self.assertNotIn((0x15, 0xFF), wire_cmds)
                    self.assertNotIn((0x15, 1), wire_cmds)
                    self.assertIn((0x15, 0), wire_cmds)
                    self.assertIn((0x18, 3), wire_cmds)
                    self.assertIn((0x19, 2), wire_cmds)
                    self.assertIn((0x19, 3), wire_cmds)
                    self.assertIn((0x25, 0), wire_cmds)

                    by_cmd = {}
                    for a in acks:
                        by_cmd.setdefault(a["cmd_id"], []).append(a)

                    self.assertEqual(by_cmd[0x12][0]["status"], proto.ACK_ERR_UNSUPPORTED)
                    self.assertFalse(by_cmd[0x12][0]["ok"])

                    self.assertFalse(by_cmd[0x15][0]["ok"])  # 0xFF blocked
                    self.assertFalse(by_cmd[0x15][1]["ok"])  # hip 1 blocked
                    self.assertTrue(by_cmd[0x15][2]["ok"])   # hip 0 allowed

                    self.assertTrue(by_cmd[0x18][0]["ok"])
                    self.assertAlmostEqual(by_cmd[0x18][0]["safe_profile"]["hw_hip_limit_nm"], 15.5, places=2)
                    self.assertEqual(app.status_dict()["last_safe_profile"]["profile_id"], "p3")

                    self.assertTrue(by_cmd[0x19][0]["ok"])
                    self.assertTrue(by_cmd[0x19][1]["ok"])
                    self.assertEqual(app.status_dict()["last_buzzer"]["last_tone_id"], 5)

                    self.assertTrue(by_cmd[0x25][0]["ok"])
                    self.assertEqual(app.status_dict()["pico_version"]["version"], "3.3.0")
                    self.assertIn("CLI_0x05", app.status_dict()["pico_version"]["capabilities"])

                    self.assertIsNotNone(got_dump)
                    self.assertEqual(got_dump["profile"], "p3")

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

    def test_sock_recvfrom_compat_py310_fallback_and_cancel(self):
        # 1. Real SelectorEventLoop proxy hiding sock_recvfrom (Python 3.10 _UnixSelectorEventLoop)
        sel_loop = asyncio.SelectorEventLoop()
        try:
            class _Py310LoopProxy:
                def __init__(self, inner):
                    self._inner = inner
                    self.added = []
                    self.removed = []

                def create_future(self):
                    return self._inner.create_future()

                def add_reader(self, fd, cb, *args):
                    self.added.append(fd)
                    return self._inner.add_reader(fd, cb, *args)

                def remove_reader(self, fd):
                    self.removed.append(fd)
                    return self._inner.remove_reader(fd)

            proxy = _Py310LoopProxy(sel_loop)
            self.assertFalse(hasattr(proxy, "sock_recvfrom"))

            async def _run_selector():
                rx_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
                tx_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
                rx_sock.bind(("127.0.0.1", 0))
                rx_sock.setblocking(False)
                rx_port = rx_sock.getsockname()[1]
                rx_fd = rx_sock.fileno()
                try:
                    recv_task = sel_loop.create_task(sock_recvfrom_compat(proxy, rx_sock, 1024))
                    await asyncio.sleep(0.02)
                    tx_sock.sendto(b"PY310_OK", ("127.0.0.1", rx_port))
                    data, sender = await asyncio.wait_for(recv_task, timeout=2.0)
                    self.assertEqual(data, b"PY310_OK")
                    self.assertEqual(sender[0], "127.0.0.1")
                    self.assertIn(rx_fd, proxy.added)
                    self.assertIn(rx_fd, proxy.removed)

                    # Cancellation with no traffic must remove reader cleanly
                    added_before = len(proxy.added)
                    removed_before = len(proxy.removed)
                    cancel_task = sel_loop.create_task(sock_recvfrom_compat(proxy, rx_sock, 1024))
                    await asyncio.sleep(0.02)
                    cancel_task.cancel()
                    with self.assertRaises(asyncio.CancelledError):
                        await cancel_task
                    self.assertEqual(len(proxy.added), added_before + 1)
                    self.assertGreaterEqual(len(proxy.removed), removed_before + 1)
                    self.assertEqual(proxy.removed[-1], rx_fd)
                finally:
                    tx_sock.close()
                    rx_sock.close()

            sel_loop.run_until_complete(_run_selector())
        finally:
            sel_loop.close()

        # 2. Deterministic fake selector loop: BlockingIOError retry + error propagation
        async def _run_fake_selector():
            real_loop = asyncio.get_running_loop()

            class _FakeSelectorLoop:
                def __init__(self):
                    self.readers = {}
                    self.removed = []

                def create_future(self):
                    return real_loop.create_future()

                def add_reader(self, fd, cb):
                    self.readers[fd] = cb

                def remove_reader(self, fd):
                    self.removed.append(fd)
                    self.readers.pop(fd, None)

            class _FakeSock:
                def __init__(self, outcomes):
                    self._outcomes = list(outcomes)

                def fileno(self):
                    return 42

                def recvfrom(self, _bufsize):
                    item = self._outcomes.pop(0)
                    if isinstance(item, Exception):
                        raise item
                    return item

            fake_loop = _FakeSelectorLoop()
            retry_sock = _FakeSock(
                [BlockingIOError(), BlockingIOError(), (b"RETRY_OK", ("127.0.0.1", 14550))]
            )
            task = asyncio.create_task(sock_recvfrom_compat(fake_loop, retry_sock, 1024))
            await asyncio.sleep(0)
            self.assertIn(42, fake_loop.readers)
            # Spurious wakeup raises BlockingIOError -> reader stays registered and task stays pending
            fake_loop.readers[42]()
            self.assertIn(42, fake_loop.readers)
            self.assertFalse(task.done())
            # Next wakeup succeeds -> returns payload and removes reader
            fake_loop.readers[42]()
            res = await task
            self.assertEqual(res, (b"RETRY_OK", ("127.0.0.1", 14550)))
            self.assertNotIn(42, fake_loop.readers)
            self.assertIn(42, fake_loop.removed)

            err_loop = _FakeSelectorLoop()
            err_sock = _FakeSock([BlockingIOError(), ConnectionResetError("boom")])
            err_task = asyncio.create_task(sock_recvfrom_compat(err_loop, err_sock, 1024))
            await asyncio.sleep(0)
            self.assertIn(42, err_loop.readers)
            err_loop.readers[42]()
            with self.assertRaises(ConnectionResetError):
                await err_task
            self.assertNotIn(42, err_loop.readers)
            self.assertIn(42, err_loop.removed)

        asyncio.run(_run_fake_selector())

        # 3. Missing add_reader fallback (e.g. Windows ProactorEventLoop on Python <3.11)
        async def _run_no_add_reader():
            real_loop = asyncio.get_running_loop()

            class _NoReaderLoop:
                def create_future(self):
                    return real_loop.create_future()

                def add_reader(self, _fd, _cb):
                    raise NotImplementedError("add_reader not supported")

                def remove_reader(self, _fd):
                    raise NotImplementedError("remove_reader not supported")

            rx_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            tx_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            rx_sock.bind(("127.0.0.1", 0))
            rx_sock.setblocking(False)
            rx_port = rx_sock.getsockname()[1]
            try:
                recv_task = asyncio.create_task(sock_recvfrom_compat(_NoReaderLoop(), rx_sock, 1024))
                await asyncio.sleep(0.02)
                tx_sock.sendto(b"POLL_OK", ("127.0.0.1", rx_port))
                data, sender = await asyncio.wait_for(recv_task, timeout=2.0)
                self.assertEqual(data, b"POLL_OK")
                self.assertEqual(sender[0], "127.0.0.1")

                cancel_task = asyncio.create_task(sock_recvfrom_compat(_NoReaderLoop(), rx_sock, 1024))
                await asyncio.sleep(0.02)
                cancel_task.cancel()
                with self.assertRaises(asyncio.CancelledError):
                    await cancel_task
            finally:
                tx_sock.close()
                rx_sock.close()

        asyncio.run(_run_no_add_reader())

    def test_v401_0x1a_precrouch_roundtrip_and_unsupported_fallback_e2e(self):
        from mc02_console.demo_sim import DemoSimulator

        # 1. Verify DemoSimulator 0x1A + 0x18 profile synchronization
        sim_frames = []
        sim = DemoSimulator(on_wire_bytes=lambda b: sim_frames.extend(proto.StreamFrameParser().feed(b)))
        sim.handle_upstream(proto.encode_set_precrouch_cfg(seq=1, op=0))
        self.assertEqual(sim_frames[-1].cmd_id, proto.ACT_SET_PRECROUCH_CFG)
        self.assertEqual(sim_frames[-1].reserved_u32, 1)
        sim.handle_upstream(proto.encode_set_safe_profile(seq=2, profile_idx=1))
        self.assertFalse(sim.precrouch_enabled)
        sim.handle_upstream(proto.encode_set_safe_profile(seq=3, profile_idx=2))
        self.assertTrue(sim.precrouch_enabled)
        sim.handle_upstream(proto.encode_set_precrouch_cfg(seq=4, op=2, ramp_ms=1300, max_tau_cnm=1500, ff_scale_pct=45, timeout_ms=3200))
        self.assertEqual(sim_frames[-1].result_i16, (1300, 1500, 45, 3200))
        sim.handle_upstream(proto.encode_set_precrouch_cfg(seq=5, op=1))
        self.assertFalse(sim.precrouch_enabled)

        # 2. Full UDP/WS E2E roundtrip: supported 0x1A + armed guard + unsupported fallback (status 5)
        async def _run():
            pico_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            pico_sock.bind(("127.0.0.1", 0))
            pico_sock.setblocking(False)
            pico_port = pico_sock.getsockname()[1]

            loop = asyncio.get_running_loop()
            wire_cmds = []
            unsupported_mode = False
            pc_state = {"en": True, "ramp": 1000, "tau": 1200, "ff": 35, "to": 2500}

            async def mock_mcu():
                while True:
                    data, addr = await sock_recvfrom_compat(loop, pico_sock, 1024)
                    if len(data) < 3 or data[0] != proto.SOF0 or data[1] != proto.SOF1:
                        continue
                    mtype = data[2]
                    if mtype == proto.MSG_APP_HELLO:
                        tlm = proto.encode_telemetry(
                            proto.TelemetryFrame(seq=1, status_flags=proto.TLM_STATUS_IMU_ONLINE, loop_hz=500)
                        )
                        pico_sock.sendto(tlm, addr)
                    elif mtype == proto.MSG_APP_CMD_UP:
                        cmd = proto.decode_app_command(data)
                        cid, u8, seq = cmd["cmd_id"], cmd["arg_u8"], cmd["seq"]
                        wire_cmds.append((cid, u8))
                        if cid == proto.ACT_SET_PRECROUCH_CFG:
                            self.assertEqual(data[14:26], b"\x00" * 12)
                            if unsupported_mode:
                                ack = proto.AckFrame(seq, cid, proto.ACK_ERR_UNSUPPORTED)
                            else:
                                if u8 == 1:
                                    pc_state["en"] = False
                                elif u8 == 2:
                                    pc_state["en"] = True
                                    r, t, f, to = cmd["arg_i16"]
                                    if r:
                                        pc_state["ramp"] = r
                                    if t:
                                        pc_state["tau"] = t
                                    if f:
                                        pc_state["ff"] = f
                                    if to:
                                        pc_state["to"] = to
                                ack = proto.AckFrame(
                                    seq,
                                    cid,
                                    proto.ACK_OK,
                                    (pc_state["ramp"], pc_state["tau"], pc_state["ff"], pc_state["to"]),
                                    detail_u32=0x20261229,
                                    reserved_u32=1 if pc_state["en"] else 0,
                                )
                        else:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK)
                        pico_sock.sendto(proto.encode_ack(ack), addr)

            pico_task = asyncio.create_task(mock_mcu())
            with tempfile.TemporaryDirectory() as tmp:
                app = Mc02ConsoleApp(
                    web_dir=PC_CONSOLE_DIR / "web",
                    assets_dir=None,
                    data_dir=Path(tmp),
                    bind_host="127.0.0.1",
                    http_port=0,
                    initial_mode="udp",
                    pico_host="127.0.0.1",
                    pico_port=pico_port,
                    auto_sync_on_connect=False,
                )
                try:
                    _, port = await app.start()
                    st, _, body = await _http_get("127.0.0.1", port, "/")
                    self.assertEqual(st, 200)
                    self.assertIn(b"v4.3.3", body)

                    ws = await _MiniWsClient.connect("127.0.0.1", port)
                    init_msg = await ws.recv_json()
                    self.assertEqual(init_msg["status"]["version"], "4.3.3")
                    self.assertEqual(init_msg["stage0_specs"]["launch_duration_presets_s"], [6, 8, 10])
                    self.assertEqual(init_msg["stage0_specs"]["hip_q_limit_rad"], 1.30)

                    # op=0 query, op=1 disable, op=2 tune + partial zero keep
                    await ws.send_json({"type": "precrouch_cfg", "op": 0})
                    await ws.send_json({"type": "precrouch_cfg", "op": 1})
                    await ws.send_json({"type": "precrouch_cfg", "op": 2, "ramp_ms": 1200, "max_tau_cnm": 1400, "ff_scale_pct": 40, "timeout_ms": 3000})
                    await ws.send_json({"type": "precrouch_cfg", "op": 2, "ramp_ms": 0, "max_tau_cnm": 0, "ff_scale_pct": 0, "timeout_ms": 0})

                    acks = []
                    deadline = asyncio.get_running_loop().time() + 3.0
                    while asyncio.get_running_loop().time() < deadline and len(acks) < 4:
                        msg = await ws.recv_json(timeout=2.5)
                        if msg["type"] == "ack" and msg["data"]["cmd_id"] == 0x1A:
                            acks.append(msg["data"])
                    self.assertEqual(len(acks), 4)
                    self.assertTrue(acks[0]["precrouch"]["enabled"])
                    self.assertFalse(acks[1]["precrouch"]["enabled"])
                    self.assertTrue(acks[2]["precrouch"]["enabled"])
                    self.assertEqual(acks[2]["precrouch"]["ramp_ms"], 1200)
                    self.assertEqual(acks[3]["precrouch"]["ramp_ms"], 1200)
                    self.assertEqual(acks[3]["precrouch"]["max_tau_cnm"], 1400)

                    # Armed guard blocks op=1/2 locally while op=0 query still reaches wire
                    app.last_tlm = proto.TelemetryFrame(status_flags=proto.TLM_STATUS_ARMED)
                    before_len = len(wire_cmds)
                    await ws.send_json({"type": "precrouch_cfg", "op": 1})
                    await ws.send_json({"type": "precrouch_cfg", "op": 2, "ramp_ms": 1000})
                    await ws.send_json({"type": "precrouch_cfg", "op": 0})
                    guard_acks = []
                    deadline = asyncio.get_running_loop().time() + 2.5
                    while asyncio.get_running_loop().time() < deadline and len(guard_acks) < 3:
                        msg = await ws.recv_json(timeout=2.0)
                        if msg["type"] == "ack" and msg["data"]["cmd_id"] == 0x1A:
                            guard_acks.append(msg["data"])
                    self.assertEqual(guard_acks[0]["status"], proto.ACK_ERR_ARMED)
                    self.assertEqual(guard_acks[1]["status"], proto.ACK_ERR_ARMED)
                    self.assertEqual(guard_acks[2]["status"], proto.ACK_OK)
                    self.assertEqual(wire_cmds[before_len:], [(0x1A, 0)])

                    # Graceful fallback on ACK_ERR_UNSUPPORTED (5) does not block subsequent 0x0D launch
                    app.last_tlm = proto.TelemetryFrame(status_flags=proto.TLM_STATUS_IMU_ONLINE)
                    unsupported_mode = True
                    await ws.send_json({"type": "precrouch_cfg", "op": 0})
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_TIMED_RUN, "arg_i16": [10000, 0, 0, 0]})
                    fb_ack = None
                    tr_ack = None
                    deadline = asyncio.get_running_loop().time() + 2.5
                    while asyncio.get_running_loop().time() < deadline and (fb_ack is None or tr_ack is None):
                        msg = await ws.recv_json(timeout=2.0)
                        if msg["type"] == "ack":
                            if msg["data"]["cmd_id"] == 0x1A:
                                fb_ack = msg["data"]
                            elif msg["data"]["cmd_id"] == 0x0D:
                                tr_ack = msg["data"]
                    self.assertIsNotNone(fb_ack)
                    self.assertTrue(fb_ack["graceful_fallback"])
                    self.assertFalse(fb_ack["precrouch"]["supported"])
                    self.assertEqual(fb_ack["precrouch"]["message"], "固件默认随档位自动启用（P0/P2–P5 开启，P1 关闭）")
                    self.assertIsNotNone(tr_ack)
                    self.assertTrue(tr_ack["ok"])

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

    def test_v410_auto_sync_probe_0x18ff_0x1f_0x1b_e2e(self):
        from mc02_console.demo_sim import DemoSimulator

        # 1. Verify DemoSimulator Run 18+ defaults, 0x18(0xFF), 0x1F & 0x1B
        sim_frames = []
        sim = DemoSimulator(on_wire_bytes=lambda b: sim_frames.extend(proto.StreamFrameParser().feed(b)))
        self.assertEqual(sim.active_profile_idx, 4)
        self.assertEqual(
            (sim.precrouch_ramp_ms, sim.precrouch_max_tau_cnm, sim.precrouch_ff_scale_pct, sim.precrouch_timeout_ms),
            (1200, 1400, 45, 3000),
        )
        sim.armed = True
        sim.handle_upstream(proto.encode_query_safe_profile(seq=1))
        self.assertEqual(sim_frames[-1].status, proto.ACK_OK)
        self.assertEqual(sim_frames[-1].result_i16[0], 4)
        self.assertEqual(sim_frames[-1].reserved_u32, 4000 | (5000 << 16))
        sim.handle_upstream(proto.encode_hip_comp(seq=2, hip_idx=2, kp_scale_pct=200, ff_scale_pct=140, coulomb_cnm=250, max_tau_cnm=2900))
        self.assertEqual(sim_frames[-1].status, proto.ACK_ERR_ARMED)
        sim.handle_upstream(proto.encode_set_wheel_tune_cfg(seq=3, op=2, wheel_gain_pct=20, dqw_obs_scale_pct=90, fir_alpha_pct=70, pitch_bias_cdeg=20))
        self.assertEqual(sim_frames[-1].status, proto.ACK_ERR_ARMED)

        sim.armed = False
        sim.handle_upstream(proto.encode_query_hip_comp(seq=4, hip_idx=2))
        self.assertEqual(sim_frames[-1].result_i16, (180, 130, 240, 3000))
        sim.handle_upstream(proto.encode_query_hip_comp(seq=5, hip_idx=0))
        self.assertEqual(sim_frames[-1].result_i16, (100, 100, 0, 1800))
        sim.handle_upstream(proto.encode_hip_comp(seq=6, hip_idx=2, kp_scale_pct=200, ff_scale_pct=140, coulomb_cnm=250, max_tau_cnm=2900))
        self.assertEqual(sim_frames[-1].result_i16, (200, 140, 250, 2900))
        # Direct malformed fir_alpha=40 rejected by simulator
        sim.handle_upstream(proto.encode_app_command(7, proto.ACT_SET_WHEEL_TUNE_CFG, 2, (20, 90, 40, 0), (0.0, 0.0, 0.0)))
        self.assertEqual(sim_frames[-1].status, proto.ACK_ERR_INVALID_ARG)
        sim.handle_upstream(proto.encode_set_wheel_tune_cfg(seq=8, op=2, wheel_gain_pct=20, dqw_obs_scale_pct=90, fir_alpha_pct=70, pitch_bias_cdeg=-25))
        self.assertEqual(sim_frames[-1].result_i16, (20, 90, 70, -25))
        self.assertEqual(sim_frames[-1].reserved_u32, 1)
        sim.handle_upstream(proto.encode_set_wheel_tune_cfg(seq=9, op=1))
        self.assertEqual(sim_frames[-1].result_i16, (0, 100, 100, 0))
        self.assertEqual(sim_frames[-1].reserved_u32, 0)

        # 2. Full UDP/WS E2E with auto_sync_on_connect=True + pre-Run19A 0x18(0xFF) & 0x1B fallbacks
        async def _run():
            pico_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            pico_sock.bind(("127.0.0.1", 0))
            pico_sock.setblocking(False)
            pico_port = pico_sock.getsockname()[1]

            loop = asyncio.get_running_loop()
            probe_order = []
            hc_store = {k: list(v) for k, v in proto.HIP_COMP_DEFAULTS.items()}
            wt_store = [0, 100, 100, 0, 0]
            pre_run19a = False
            wt_unsupported = False

            async def mock_mcu():
                while True:
                    data, addr = await sock_recvfrom_compat(loop, pico_sock, 1024)
                    if len(data) < 3 or data[0] != proto.SOF0 or data[1] != proto.SOF1:
                        continue
                    mtype = data[2]
                    if mtype == proto.MSG_APP_HELLO:
                        tlm = proto.encode_telemetry(
                            proto.TelemetryFrame(seq=1, status_flags=proto.TLM_STATUS_IMU_ONLINE, loop_hz=500)
                        )
                        pico_sock.sendto(tlm, addr)
                    elif mtype == proto.MSG_APP_CMD_UP:
                        cmd = proto.decode_app_command(data)
                        cid, u8, seq = cmd["cmd_id"], cmd["arg_u8"], cmd["seq"]
                        probe_order.append((cid, u8))
                        if cid == proto.ACT_PICO_GET_VERSION:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK, (4, 1, 0, 2), 0xABCDEF01, 0x03)
                        elif cid == proto.ACT_SET_SAFE_PROFILE:
                            if pre_run19a and u8 == 0xFF:
                                ack = proto.AckFrame(seq, cid, proto.ACK_ERR_INVALID_ARG)
                            else:
                                ack = proto.AckFrame(seq, cid, proto.ACK_OK, (4, 0, 1800, 416), 0x20261230, 4000 | (5000 << 16))
                        elif cid == proto.ACT_SET_PRECROUCH_CFG:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK, (1200, 1400, 45, 3000), 0x20261230, 1)
                        elif cid == proto.ACT_SET_HIP_COMP:
                            self.assertEqual(data[14:26], b"\x00" * 12)
                            if any(cmd["arg_i16"]):
                                hc_store[u8] = list(cmd["arg_i16"])
                            v = hc_store[u8]
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK, tuple(v), 0x20261230, u8)
                        elif cid == proto.ACT_SET_WHEEL_TUNE_CFG:
                            self.assertEqual(data[14:26], b"\x00" * 12)
                            if wt_unsupported:
                                ack = proto.AckFrame(seq, cid, proto.ACK_ERR_UNSUPPORTED)
                            else:
                                if u8 == 1:
                                    wt_store[:] = [0, 100, 100, 0, 0]
                                elif u8 == 2:
                                    g, d, f, p = cmd["arg_i16"]
                                    if g != -1:
                                        wt_store[0] = g
                                    if d not in (-1, 0):
                                        wt_store[1] = d
                                    if f != -1:
                                        wt_store[2] = f
                                    if p != -32768:
                                        wt_store[3] = p
                                    wt_store[4] = 1
                                ack = proto.AckFrame(seq, cid, proto.ACK_OK, tuple(wt_store[:4]), 0x20261230, wt_store[4])
                        else:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK)
                        pico_sock.sendto(proto.encode_ack(ack), addr)

            pico_task = asyncio.create_task(mock_mcu())
            with tempfile.TemporaryDirectory() as tmp:
                app = Mc02ConsoleApp(
                    web_dir=PC_CONSOLE_DIR / "web",
                    assets_dir=None,
                    data_dir=Path(tmp),
                    bind_host="127.0.0.1",
                    http_port=0,
                    initial_mode="udp",
                    pico_host="127.0.0.1",
                    pico_port=pico_port,
                    auto_sync_on_connect=True,
                    auto_sync_delay_s=0.04,
                    auto_sync_pace_s=0.015,
                )
                try:
                    _, port = await app.start()
                    ws = await _MiniWsClient.connect("127.0.0.1", port)
                    init_msg = await ws.recv_json()
                    self.assertEqual(init_msg["primary_default_profile_idx"], 4)

                    sync_acks = []
                    deadline = asyncio.get_running_loop().time() + 3.0
                    while asyncio.get_running_loop().time() < deadline and len(sync_acks) < 8:
                        msg = await ws.recv_json(timeout=2.5)
                        if msg["type"] == "ack" and msg["data"].get("silent_sync"):
                            sync_acks.append(msg["data"])

                    self.assertEqual(
                        probe_order[:8],
                        [(0x25, 0), (0x18, 0xFF), (0x1A, 0), (0x1F, 0), (0x1F, 1), (0x1F, 2), (0x1F, 3), (0x1B, 0)],
                    )
                    self.assertEqual(len(sync_acks), 8)
                    self.assertEqual(app.last_safe_profile["profile_id"], "p4")
                    self.assertEqual(app.last_hip_comp[2]["max_tau_cnm"], 3000)
                    self.assertEqual(app.last_wheel_tune["fir_alpha_pct"], 100)
                    self.assertEqual(app.last_wheel_tune["wheel_gain_pct"], 0)
                    self.assertEqual(app.last_wheel_tune["dqw_obs_scale_pct"], 100)
                    self.assertEqual(app.last_wheel_tune["pitch_bias_cdeg"], 0)

                    # 0x1F RF update & max_tau > 3000 local reject + 0x1B apply/reset
                    await ws.send_json({"type": "hip_comp", "hip_idx": 2, "kp_scale_pct": 190, "ff_scale_pct": 135, "coulomb_cnm": 260, "max_tau_cnm": 3000})
                    await ws.send_json({"type": "hip_comp", "hip_idx": 2, "kp_scale_pct": 190, "ff_scale_pct": 135, "coulomb_cnm": 260, "max_tau_cnm": 3001})
                    await ws.send_json({"type": "wheel_tune_cfg", "op": 2, "wheel_gain_pct": 22, "dqw_obs_scale_pct": 90, "fir_alpha_pct": 70, "pitch_bias_cdeg": 10})
                    await ws.send_json({"type": "wheel_tune_cfg", "op": 1})

                    edit_acks = []
                    deadline = asyncio.get_running_loop().time() + 2.5
                    while asyncio.get_running_loop().time() < deadline and len(edit_acks) < 4:
                        msg = await ws.recv_json(timeout=2.0)
                        if msg["type"] == "ack" and msg["data"]["cmd_id"] in (0x1F, 0x1B):
                            edit_acks.append(msg["data"])
                    hc_acks = [a for a in edit_acks if a["cmd_id"] == 0x1F]
                    wt_acks = [a for a in edit_acks if a["cmd_id"] == 0x1B]
                    self.assertEqual(len(hc_acks), 2)
                    self.assertTrue(any(a["ok"] for a in hc_acks))
                    self.assertTrue(any(a["status"] == proto.ACK_ERR_INVALID_ARG for a in hc_acks))
                    self.assertEqual(app.last_hip_comp[2]["kp_scale_pct"], 190)
                    self.assertEqual(len(wt_acks), 2)
                    self.assertTrue(wt_acks[0]["wheel_tune"]["modified"])
                    self.assertFalse(wt_acks[1]["wheel_tune"]["modified"])

                    # Pre-Run19A 0x18(0xFF) graceful ignore + 0x1B unsupported fallback does not block 0x0D
                    pre_run19a = True
                    wt_unsupported = True
                    await ws.send_json({"type": "set_safe_profile", "profile_idx": 0xFF})
                    await ws.send_json({"type": "wheel_tune_cfg", "op": 0})
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_TIMED_RUN, "arg_i16": [8000, 0, 0, 0]})

                    fb18 = fb1b = launch0d = None
                    deadline = asyncio.get_running_loop().time() + 2.5
                    while asyncio.get_running_loop().time() < deadline and not (fb18 and fb1b and launch0d):
                        msg = await ws.recv_json(timeout=2.0)
                        if msg["type"] == "ack":
                            if msg["data"]["cmd_id"] == 0x18:
                                fb18 = msg["data"]
                            elif msg["data"]["cmd_id"] == 0x1B:
                                fb1b = msg["data"]
                            elif msg["data"]["cmd_id"] == 0x0D:
                                launch0d = msg["data"]
                    self.assertTrue(fb18["probe_ignored"])
                    self.assertTrue(fb18["graceful_fallback"])
                    self.assertEqual(app.last_safe_profile["profile_id"], "p4")
                    self.assertTrue(fb1b["graceful_fallback"])
                    self.assertEqual(fb1b["wheel_tune"]["message"], "固件使用内置轮控参数（暂未启用 0x1B 在线调参）")
                    self.assertTrue(launch0d["ok"])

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

    def test_v420_hip_wrap_0x02_0x07_recovery_and_demo_e2e(self):
        from mc02_console.demo_sim import DemoSimulator

        # 1. DemoSimulator 0x02 / 0x07 support & guards
        sim_frames = []
        sim = DemoSimulator(on_wire_bytes=lambda b: sim_frames.extend(proto.StreamFrameParser().feed(b)))
        init_offsets = list(sim.hip_offsets_mrad)
        sim.handle_upstream(proto.encode_ping_sensors(seq=1))
        self.assertEqual(sim_frames[-1].status, proto.ACK_OK)
        self.assertEqual(list(sim_frames[-1].result_i16), init_offsets)
        self.assertEqual(sim_frames[-1].detail_u32, 0x3F)

        sim.armed = True
        sim.handle_upstream(proto.encode_hip_zero_custom(seq=2, offsets_mrad=[168, -1987, -168, 594]))
        self.assertEqual(sim_frames[-1].status, proto.ACK_ERR_ARMED)

        sim.armed = False
        sim.handle_upstream(proto.encode_app_command(3, proto.ACT_SET_HIP_ZERO_CUSTOM, 0, (12501, 0, 0, 0), (0.0, 0.0, 0.0)))
        self.assertEqual(sim_frames[-1].status, proto.ACK_ERR_INVALID_ARG)

        cfg_before = sim.config_version
        sim.handle_upstream(proto.encode_hip_zero_custom(seq=4, offsets_mrad=[168, -1987, -168, 594]))
        self.assertEqual(sim_frames[-1].status, proto.ACK_OK)
        self.assertEqual(list(sim_frames[-1].result_i16), [168, -1987, -168, 594])
        self.assertEqual(sim_frames[-1].detail_u32, cfg_before + 1)
        self.assertEqual(sim_frames[-1].reserved_u32, proto.HIP_ZERO_CUSTOM_RSV_FLASH_OK)

        # 2. Full UDP/WS 0x02 -> 0x07 recovery sequence, manual +/-1 turn & fault==5 launch
        async def _run():
            pico_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            pico_sock.bind(("127.0.0.1", 0))
            pico_sock.setblocking(False)
            pico_port = pico_sock.getsockname()[1]

            loop = asyncio.get_running_loop()
            offsets_store = [168, -1987, -168, -104]
            wire_ops = []

            async def mock_mcu():
                while True:
                    data, addr = await sock_recvfrom_compat(loop, pico_sock, 1024)
                    if len(data) < 3 or data[0] != proto.SOF0 or data[1] != proto.SOF1:
                        continue
                    mtype = data[2]
                    if mtype == proto.MSG_APP_HELLO:
                        tlm = proto.encode_telemetry(
                            proto.TelemetryFrame(
                                seq=1,
                                rl_mode=0,
                                rl_fault=5,
                                status_flags=(
                                    proto.TLM_STATUS_IMU_ONLINE
                                    | proto.TLM_STATUS_HIPS_ONLINE
                                    | proto.TLM_STATUS_WHEELS_ONLINE
                                ),
                                motor_online_mask=0x3F,
                                q_hip_rad=(0.40, 0.20, 0.40, 0.20),
                                p_hip_raw_rad=tuple(
                                    offsets_store[i] / 1000.0 + proto.HIP_SIGNS[i] * (0.40 if i % 2 == 0 else 0.20)
                                    for i in range(4)
                                ),
                                gyro_rad_s=(0.01, 0.0, 0.0),
                                up_in_body=(0.0, 0.0, 0.98),
                                loop_hz=500,
                            )
                        )
                        pico_sock.sendto(tlm, addr)
                    elif mtype == proto.MSG_APP_CMD_UP:
                        cmd = proto.decode_app_command(data)
                        cid, seq = cmd["cmd_id"], cmd["seq"]
                        wire_ops.append((cid, list(cmd["arg_i16"])))
                        if cid == proto.ACT_PING_SENSORS:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK, tuple(offsets_store), 0x3F, 0)
                        elif cid == proto.ACT_SET_HIP_ZERO_CUSTOM:
                            self.assertEqual(data[14:26], b"\x00" * 12)
                            offsets_store[:] = [int(v) for v in cmd["arg_i16"]]
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK, tuple(offsets_store), 0x20261231, 1)
                        elif cid == proto.ACT_TIMED_RUN:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK, (8000, 0, 0, 0), 0, 0)
                        else:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK)
                        pico_sock.sendto(proto.encode_ack(ack), addr)

            pico_task = asyncio.create_task(mock_mcu())
            with tempfile.TemporaryDirectory() as tmp:
                app = Mc02ConsoleApp(
                    web_dir=PC_CONSOLE_DIR / "web",
                    assets_dir=None,
                    data_dir=Path(tmp),
                    bind_host="127.0.0.1",
                    http_port=0,
                    initial_mode="udp",
                    pico_host="127.0.0.1",
                    pico_port=pico_port,
                    auto_sync_on_connect=False,
                )
                try:
                    _, port = await app.start()
                    ws = await _MiniWsClient.connect("127.0.0.1", port)
                    init_msg = await ws.recv_json()
                    self.assertIn("last_hip_offsets_mrad", init_msg)

                    # 1-tap recover RR remove_turns_m=+1 (-1 turn): 0x02 first, then 0x07 shifting RR -104 -> +594
                    await ws.send_json(
                        {"type": "recover_hip_wrap", "adjustments": [{"hip_idx": 3, "remove_turns_m": 1}]}
                    )
                    wrap_res = None
                    deadline = asyncio.get_running_loop().time() + 2.5
                    while asyncio.get_running_loop().time() < deadline and wrap_res is None:
                        msg = await ws.recv_json(timeout=2.0)
                        if msg["type"] == "hip_wrap_result":
                            wrap_res = msg["data"]
                    self.assertIsNotNone(wrap_res)
                    self.assertTrue(wrap_res["ok"])
                    self.assertTrue(wrap_res["flash_persisted"])
                    self.assertEqual(wrap_res["applied_offsets_mrad"], [168, -1987, -168, 594])
                    self.assertEqual(
                        wire_ops[:2],
                        [
                            (0x02, [0, 0, 0, 0]),
                            (0x07, [168, -1987, -168, 594]),
                        ],
                    )
                    self.assertEqual(app.last_hip_offsets_mrad, [168, -1987, -168, 594])

                    # Manual adjust_hip_turns: LF delta_q_turns=+1 -> remove_turns_m=-1 -> delta=+698 (168 -> 866)
                    await ws.send_json({"type": "adjust_hip_turns", "hip_idx": 0, "delta_q_turns": 1})
                    man_res = None
                    deadline = asyncio.get_running_loop().time() + 2.5
                    while asyncio.get_running_loop().time() < deadline and man_res is None:
                        msg = await ws.recv_json(timeout=2.0)
                        if msg["type"] == "hip_wrap_result":
                            man_res = msg["data"]
                    self.assertTrue(man_res["ok"])
                    self.assertEqual(man_res["applied_offsets_mrad"], [866, -1987, -168, 594])

                    # Armed guard blocks recover_hip_wrap without touching wire
                    ops_len_before = len(wire_ops)
                    app.last_tlm = proto.TelemetryFrame(status_flags=proto.TLM_STATUS_ARMED)
                    await ws.send_json(
                        {"type": "recover_hip_wrap", "adjustments": [{"hip_idx": 3, "remove_turns_m": 1}]}
                    )
                    armed_res = None
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and armed_res is None:
                        msg = await ws.recv_json(timeout=1.5)
                        if msg["type"] == "hip_wrap_result":
                            armed_res = msg["data"]
                    self.assertFalse(armed_res["ok"])
                    self.assertEqual(armed_res["stage"], "armed")
                    self.assertEqual(len(wire_ops), ops_len_before)

                    # Historical latched rl_fault==5 with green pose still allows 0x0D launch
                    app.last_tlm = proto.TelemetryFrame(
                        rl_mode=0,
                        rl_fault=5,
                        status_flags=(
                            proto.TLM_STATUS_IMU_ONLINE
                            | proto.TLM_STATUS_HIPS_ONLINE
                            | proto.TLM_STATUS_WHEELS_ONLINE
                        ),
                        motor_online_mask=0x3F,
                        q_hip_rad=(0.40, 0.20, 0.40, 0.20),
                        up_in_body=(0.0, 0.0, 0.98),
                    )
                    s0 = proto.classify_stage0_readiness(app.last_tlm, stage0_active=True, profile_idx=4)
                    self.assertTrue(s0["ready"])
                    self.assertTrue(s0["historical_fault5_cleared"])
                    await ws.send_json({"type": "cmd", "cmd_id": proto.ACT_TIMED_RUN, "arg_i16": [8000, 0, 0, 0]})
                    launch_ack = None
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and launch_ack is None:
                        msg = await ws.recv_json(timeout=1.5)
                        if msg["type"] == "ack" and msg["data"]["cmd_id"] == 0x0D:
                            launch_ack = msg["data"]
                    self.assertIsNotNone(launch_ack)
                    self.assertTrue(launch_ack["ok"])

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

    def test_v430_one_tap_teleop_0x0b_0x0c_and_csv_download_flush_e2e(self):
        async def _run():
            pico_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            pico_sock.bind(("127.0.0.1", 0))
            pico_sock.setblocking(False)
            pico_port = pico_sock.getsockname()[1]

            loop = asyncio.get_running_loop()
            wire_cmds = []

            async def mock_mcu():
                while True:
                    data, addr = await sock_recvfrom_compat(loop, pico_sock, 1024)
                    if len(data) < 3 or data[0] != proto.SOF0 or data[1] != proto.SOF1:
                        continue
                    mtype = data[2]
                    if mtype == proto.MSG_APP_HELLO:
                        tlm = proto.encode_telemetry(
                            proto.TelemetryFrame(
                                seq=1,
                                rl_mode=0,
                                rl_fault=7,  # StandupTimeout (non-blocking once green)
                                status_flags=(
                                    proto.TLM_STATUS_IMU_ONLINE
                                    | proto.TLM_STATUS_HIPS_ONLINE
                                    | proto.TLM_STATUS_WHEELS_ONLINE
                                ),  # ds5_online == 0 -> non-blocking warning
                                motor_online_mask=0x3F,
                                q_hip_rad=(0.40, 0.20, 0.40, 0.20),
                                p_hip_raw_rad=tuple(
                                    proto.PRESET_HIP_OFFSETS_RAD[i] + proto.HIP_SIGNS[i] * (0.40 if i % 2 == 0 else 0.20)
                                    for i in range(4)
                                ),
                                gyro_rad_s=(0.02, 0.0, 0.0),
                                up_in_body=(0.0, 0.0, 0.98),
                                loop_hz=500,
                            )
                        )
                        pico_sock.sendto(tlm, addr)
                    elif mtype == proto.MSG_APP_CMD_UP:
                        cmd = proto.decode_app_command(data)
                        cid, u8, seq = cmd["cmd_id"], cmd["arg_u8"], cmd["seq"]
                        wire_cmds.append((cid, u8, [round(v, 4) for v in cmd["arg_f32"]]))
                        if cid == proto.ACT_SET_TELEOP_LIMITS:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK)
                        elif cid == proto.ACT_ARM_TELEOP:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK, (1 if u8 else 0, 0, 0, 0))
                        else:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK)
                        pico_sock.sendto(proto.encode_ack(ack), addr)

            pico_task = asyncio.create_task(mock_mcu())
            with tempfile.TemporaryDirectory() as tmp:
                app = Mc02ConsoleApp(
                    web_dir=PC_CONSOLE_DIR / "web",
                    assets_dir=None,
                    data_dir=Path(tmp),
                    bind_host="127.0.0.1",
                    http_port=0,
                    initial_mode="udp",
                    pico_host="127.0.0.1",
                    pico_port=pico_port,
                    auto_sync_on_connect=False,
                )
                try:
                    _, port = await app.start()
                    ws = await _MiniWsClient.connect("127.0.0.1", port)
                    init_msg = await ws.recv_json()
                    self.assertEqual(init_msg["status"]["version"], "4.3.3")
                    self.assertEqual(init_msg["teleop_specs"]["hard_caps"]["max_vx"], 1.20)
                    self.assertEqual(init_msg["teleop_specs"]["hard_caps"]["max_wz"], 2.50)

                    # Wait for telemetry with rl_fault=7 & ds5 offline
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and app.last_tlm is None:
                        await asyncio.sleep(0.02)

                    # 1. 1-tap enter_teleop_mode clamps (2.14, 3.50, 0.12) -> (1.20, 2.50, 0.05) & runs 0x0B -> 0x0C(1)
                    await ws.send_json({"type": "enter_teleop_mode", "max_vx": 2.14, "max_wz": 3.50, "max_dz": 0.12})
                    t_res = None
                    deadline = asyncio.get_running_loop().time() + 2.5
                    while asyncio.get_running_loop().time() < deadline and t_res is None:
                        msg = await ws.recv_json(timeout=2.0)
                        if msg["type"] == "teleop_result":
                            t_res = msg["data"]
                    self.assertIsNotNone(t_res)
                    self.assertTrue(t_res["ok"])
                    self.assertEqual(t_res["limits"], [1.2, 2.5, 0.05])
                    self.assertTrue(t_res["ds5_warning"])
                    self.assertEqual(t_res["ds5_warning_message"], "请打开 DS5 手柄")
                    self.assertEqual(t_res["banner_text"], proto.TELEOP_BANNER_STANDBY_MSG)
                    self.assertEqual(
                        wire_cmds[:2],
                        [
                            (0x0B, 0, [1.2, 2.5, 0.05]),
                            (0x0C, 1, [0.0, 0.0, 0.0]),
                        ],
                    )

                    # 2. Exit teleop sends 0x0C(0)
                    await ws.send_json({"type": "exit_teleop_mode"})
                    ex_res = None
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and ex_res is None:
                        msg = await ws.recv_json(timeout=1.5)
                        if msg["type"] == "teleop_result":
                            ex_res = msg["data"]
                    self.assertTrue(ex_res["ok"])
                    self.assertEqual(wire_cmds[2], (0x0C, 0, [0.0, 0.0, 0.0]))

                    # 3. Direct 0x0B hard clamping
                    await ws.send_json({"type": "cmd", "cmd_id": 0x0B, "arg_f32": [2.14, 4.0, 0.20]})
                    await asyncio.sleep(0.15)
                    self.assertEqual(wire_cmds[3], (0x0B, 0, [1.2, 2.5, 0.05]))

                    # 4. Blocked cases never transmit 0x0B or 0x0C
                    sent_before = len(wire_cmds)
                    for bad_tlm in (
                        proto.TelemetryFrame(rl_mode=0, rl_fault=8, status_flags=proto.TLM_STATUS_IMU_ONLINE | proto.TLM_STATUS_HIPS_ONLINE | proto.TLM_STATUS_WHEELS_ONLINE, motor_online_mask=0x3F, q_hip_rad=(0.4, 0.2, 0.4, 0.2), up_in_body=(0.0, 0.0, 0.98)),
                        proto.TelemetryFrame(rl_mode=3, rl_fault=5, status_flags=proto.TLM_STATUS_IMU_ONLINE | proto.TLM_STATUS_HIPS_ONLINE | proto.TLM_STATUS_WHEELS_ONLINE, motor_online_mask=0x3F, q_hip_rad=(0.4, 0.2, 0.4, 0.2), up_in_body=(0.0, 0.0, 0.98)),
                        proto.TelemetryFrame(rl_mode=0, rl_fault=0, status_flags=proto.TLM_STATUS_IMU_ONLINE | proto.TLM_STATUS_HIPS_ONLINE | proto.TLM_STATUS_WHEELS_ONLINE, motor_online_mask=0x3F, q_hip_rad=(0.4, 0.2, 0.4, 0.2), gyro_rad_s=(0.50, 0.0, 0.0), up_in_body=(0.0, 0.0, 0.98)),
                        proto.TelemetryFrame(rl_mode=0, rl_fault=0, status_flags=proto.TLM_STATUS_IMU_ONLINE | proto.TLM_STATUS_HIPS_ONLINE | proto.TLM_STATUS_WHEELS_ONLINE, motor_online_mask=0x3E, q_hip_rad=(0.4, 0.2, 0.4, 0.2), up_in_body=(0.0, 0.0, 0.98)),
                    ):
                        app.last_tlm = bad_tlm
                        res_blk = await app.enter_teleop_mode()
                        self.assertFalse(res_blk["ok"])
                        self.assertEqual(res_blk["stage"], "not_ready")
                    self.assertEqual(len(wire_cmds), sent_before)

                    # 5. Live HTTP CSV download flushes active buffered rows cleanly
                    sid = app.recorder.start("UDP")
                    for i in range(45):
                        app.recorder.append_frame(proto.TelemetryFrame(seq=i, loop_hz=500, motor_online_mask=0x3F))
                    st_code, _, csv_body = await _http_get("127.0.0.1", port, f"/api/recordings/{sid}/csv")
                    self.assertEqual(st_code, 200)
                    csv_lines = [ln for ln in csv_body.decode("utf-8").splitlines() if ln]
                    self.assertEqual(len(csv_lines), 46)  # header + 45 rows
                    self.assertEqual(len(csv_lines[0].split(",")), 148)
                    app.recorder.stop()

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

    def test_v431_start_feedback_retry_estop_latch_and_demo_e2e(self):
        from mc02_console.demo_sim import DemoSimulator

        # 1. DemoSimulator StartWindow refill race hook (0x0B arms fault=13 on first 0x0C(1))
        sim_frames = []
        sim = DemoSimulator(on_wire_bytes=lambda b: sim_frames.extend(proto.StreamFrameParser().feed(b)))
        sim.simulate_start_feedback_race_count = 1
        sim.handle_upstream(proto.encode_set_teleop_limits(seq=1, max_vx=0.70, max_wz=1.20, max_dz=0.05)[0])
        self.assertEqual(sim_frames[-1].status, proto.ACK_OK)
        sim.handle_upstream(proto.encode_app_command(2, proto.ACT_ARM_TELEOP, 1, (0, 0, 0, 0), (0.0, 0.0, 0.0)))
        self.assertEqual(sim_frames[-1].status, proto.ACK_ERR_NOT_STATIONARY)
        self.assertEqual(sim_frames[-1].result_i16[0], proto.RL_FAULT_START_FEEDBACK)
        self.assertTrue(proto.is_teleop_start_feedback_retryable(sim_frames[-1]))
        sim.handle_upstream(proto.encode_app_command(3, proto.ACT_ARM_TELEOP, 1, (0, 0, 0, 0), (0.0, 0.0, 0.0)))
        self.assertEqual(sim_frames[-1].status, proto.ACK_OK)
        self.assertEqual(sim_frames[-1].result_i16[0], 1)

        # 2. Mock MCU UDP/WS E2E covering 350ms retry (status=4 & 3), 1-retry cap, 0-delay OK, E-Stop abort & latch
        async def _run():
            pico_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            pico_sock.bind(("127.0.0.1", 0))
            pico_sock.setblocking(False)
            pico_port = pico_sock.getsockname()[1]

            loop = asyncio.get_running_loop()
            wire_cmds = []
            scenario = {"fails_left": 0, "fail_status": proto.ACK_ERR_NOT_STATIONARY, "return_estop_on_arm": False}

            async def mock_mcu():
                while True:
                    data, addr = await sock_recvfrom_compat(loop, pico_sock, 1024)
                    if len(data) < 3 or data[0] != proto.SOF0 or data[1] != proto.SOF1:
                        continue
                    mtype = data[2]
                    if mtype == proto.MSG_APP_HELLO:
                        tlm = proto.encode_telemetry(
                            proto.TelemetryFrame(
                                seq=1,
                                rl_mode=0,
                                rl_fault=13,  # historical latched fault=13
                                status_flags=(
                                    proto.TLM_STATUS_IMU_ONLINE
                                    | proto.TLM_STATUS_HIPS_ONLINE
                                    | proto.TLM_STATUS_WHEELS_ONLINE
                                    | proto.TLM_STATUS_DS5_ONLINE
                                ),
                                motor_online_mask=0x3F,
                                q_hip_rad=(0.40, 0.20, 0.40, 0.20),
                                p_hip_raw_rad=tuple(
                                    proto.PRESET_HIP_OFFSETS_RAD[i] + proto.HIP_SIGNS[i] * (0.40 if i % 2 == 0 else 0.20)
                                    for i in range(4)
                                ),
                                gyro_rad_s=(0.01, 0.0, 0.0),
                                up_in_body=(0.0, 0.0, 0.98),
                                loop_hz=500,
                            )
                        )
                        pico_sock.sendto(tlm, addr)
                    elif mtype == proto.MSG_APP_CMD_UP:
                        cmd = proto.decode_app_command(data)
                        cid, u8, seq = cmd["cmd_id"], cmd["arg_u8"], cmd["seq"]
                        wire_cmds.append((cid, u8))
                        if cid == proto.ACT_SET_TELEOP_LIMITS:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK)
                        elif cid == proto.ACT_ARM_TELEOP and u8 == 1:
                            if scenario["return_estop_on_arm"]:
                                ack = proto.AckFrame(seq, cid, proto.ACK_ERR_NOT_STATIONARY, (16, 0, 0, 0))
                            elif scenario["fails_left"] > 0:
                                scenario["fails_left"] -= 1
                                ack = proto.AckFrame(seq, cid, scenario["fail_status"], (13, 0, 0, 0))
                            else:
                                ack = proto.AckFrame(seq, cid, proto.ACK_OK, (1, 0, 0, 0))
                        elif cid == proto.ACT_ARM_TELEOP and u8 == 0:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK, (0, 0, 0, 0))
                        else:
                            ack = proto.AckFrame(seq, cid, proto.ACK_OK)
                        pico_sock.sendto(proto.encode_ack(ack), addr)

            pico_task = asyncio.create_task(mock_mcu())
            with tempfile.TemporaryDirectory() as tmp:
                app = Mc02ConsoleApp(
                    web_dir=PC_CONSOLE_DIR / "web",
                    assets_dir=None,
                    data_dir=Path(tmp),
                    bind_host="127.0.0.1",
                    http_port=0,
                    initial_mode="udp",
                    pico_host="127.0.0.1",
                    pico_port=pico_port,
                    auto_sync_on_connect=False,
                )
                try:
                    _, port = await app.start()
                    ws = await _MiniWsClient.connect("127.0.0.1", port)
                    init_msg = await ws.recv_json()
                    self.assertEqual(init_msg["status"]["version"], "4.3.3")
                    self.assertFalse(init_msg["status"]["estop_latched_hint"])

                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and app.last_tlm is None:
                        await asyncio.sleep(0.02)

                    # (a) status=4 fault=13 -> waits ~350 ms and retries ONCE -> succeeds
                    wire_cmds.clear()
                    scenario["fails_left"] = 1
                    scenario["fail_status"] = proto.ACK_ERR_NOT_STATIONARY
                    t0 = asyncio.get_running_loop().time()
                    res_a = await app.enter_teleop_mode()
                    dt_a = asyncio.get_running_loop().time() - t0
                    self.assertTrue(res_a["ok"])
                    self.assertTrue(res_a["retried"])
                    self.assertGreaterEqual(dt_a, 0.28)
                    self.assertEqual(wire_cmds, [(0x0B, 0), (0x0C, 1), (0x0C, 1)])

                    # (b) status=3 (ACK_ERR_INVALID_ARG) fault=13 -> retries ONCE -> succeeds
                    wire_cmds.clear()
                    scenario["fails_left"] = 1
                    scenario["fail_status"] = proto.ACK_ERR_INVALID_ARG
                    res_b = await app.enter_teleop_mode()
                    self.assertTrue(res_b["ok"])
                    self.assertTrue(res_b["retried"])
                    self.assertEqual(wire_cmds, [(0x0B, 0), (0x0C, 1), (0x0C, 1)])

                    # (c) persistent fault=13 -> stops after 1 retry (no loop)
                    wire_cmds.clear()
                    scenario["fails_left"] = 5
                    scenario["fail_status"] = proto.ACK_ERR_NOT_STATIONARY
                    res_c = await app.enter_teleop_mode(start_feedback_retry_delay_s=0.05)
                    self.assertFalse(res_c["ok"])
                    self.assertTrue(res_c["retried"])
                    self.assertEqual(res_c["stage"], "0x0C_rejected")
                    self.assertEqual(wire_cmds, [(0x0B, 0), (0x0C, 1), (0x0C, 1)])

                    # (d) normal 0x0C(1) OK -> 0 retry delay
                    wire_cmds.clear()
                    scenario["fails_left"] = 0
                    t0 = asyncio.get_running_loop().time()
                    res_d = await app.enter_teleop_mode()
                    dt_d = asyncio.get_running_loop().time() - t0
                    self.assertTrue(res_d["ok"])
                    self.assertFalse(res_d["retried"])
                    self.assertLess(dt_d, 0.20)
                    self.assertEqual(wire_cmds, [(0x0B, 0), (0x0C, 1)])

                    # (e) estop_latched_hint lifecycle: 0x01 -> True, 0x0C=0 OK -> False, ACK fault=16 -> True, hw_enabled -> False
                    await app.trigger_estop()
                    self.assertTrue(app.estop_latched_hint)
                    ex_res = await app.exit_teleop_mode()
                    self.assertTrue(ex_res["ok"])
                    self.assertFalse(app.estop_latched_hint)

                    scenario["return_estop_on_arm"] = True
                    res_es = await app.enter_teleop_mode()
                    self.assertFalse(res_es["ok"])
                    self.assertTrue(app.estop_latched_hint)
                    scenario["return_estop_on_arm"] = False

                    tlm_hw = proto.TelemetryFrame(
                        seq=99,
                        rl_mode=2,
                        rl_fault=0,
                        status_flags=proto.TLM_STATUS_ARMED | proto.TLM_STATUS_HW_ENABLED | proto.TLM_STATUS_IMU_ONLINE,
                        motor_online_mask=0x3F,
                    )
                    app._on_rx_bytes(proto.encode_telemetry(tlm_hw))
                    self.assertFalse(app.estop_latched_hint)

                    # Restore disarmed green telemetry for abort check
                    tlm_ok = proto.TelemetryFrame(
                        seq=100,
                        rl_mode=0,
                        rl_fault=13,
                        status_flags=(
                            proto.TLM_STATUS_IMU_ONLINE
                            | proto.TLM_STATUS_HIPS_ONLINE
                            | proto.TLM_STATUS_WHEELS_ONLINE
                            | proto.TLM_STATUS_DS5_ONLINE
                        ),
                        motor_online_mask=0x3F,
                        q_hip_rad=(0.40, 0.20, 0.40, 0.20),
                        p_hip_raw_rad=tuple(
                            proto.PRESET_HIP_OFFSETS_RAD[i] + proto.HIP_SIGNS[i] * (0.40 if i % 2 == 0 else 0.20)
                            for i in range(4)
                        ),
                        gyro_rad_s=(0.01, 0.0, 0.0),
                        up_in_body=(0.0, 0.0, 0.98),
                    )
                    app._on_rx_bytes(proto.encode_telemetry(tlm_ok))

                    # (f) E-Stop during 350 ms retry wait aborts cleanly without sending retry 0x0C(1)
                    wire_cmds.clear()
                    scenario["fails_left"] = 1
                    scenario["fail_status"] = proto.ACK_ERR_NOT_STATIONARY
                    enter_task = asyncio.create_task(app.enter_teleop_mode(start_feedback_retry_delay_s=0.35))
                    await asyncio.sleep(0.10)
                    await app.trigger_estop()
                    res_aborted = await enter_task
                    self.assertFalse(res_aborted["ok"])
                    self.assertFalse(res_aborted["retried"])
                    self.assertEqual(res_aborted["stage"], "0x0C_retry_aborted")
                    self.assertTrue(app.estop_latched_hint)
                    self.assertEqual(sum(1 for c, u in wire_cmds if c == 0x0C and u == 1), 1)
                    self.assertTrue(any(c == 0x01 for c, _ in wire_cmds))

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

    def test_v432_ws_rename_session_and_rfc5987_download_e2e(self):
        from urllib.parse import quote

        async def _run():
            with tempfile.TemporaryDirectory() as tmp:
                app = Mc02ConsoleApp(
                    web_dir=PC_CONSOLE_DIR / "web",
                    assets_dir=None,
                    data_dir=Path(tmp),
                    bind_host="127.0.0.1",
                    http_port=0,
                    initial_mode="idle",
                    auto_sync_on_connect=False,
                )
                try:
                    _, port = await app.start()
                    ws1 = await _MiniWsClient.connect("127.0.0.1", port)
                    ws2 = await _MiniWsClient.connect("127.0.0.1", port)
                    init1 = await ws1.recv_json()
                    _ = await ws2.recv_json()
                    self.assertEqual(init1["status"]["version"], "4.3.3")

                    # Start recording via WS, write 12 telemetry rows
                    await ws1.send_json({"type": "recorder_start"})
                    sid = None
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and sid is None:
                        msg = await ws1.recv_json(timeout=1.5)
                        if msg["type"] == "status" and msg["data"]["recorder"]["active"]:
                            sid = msg["data"]["recorder"]["active"]
                    self.assertIsNotNone(sid)
                    for i in range(12):
                        app.recorder.append_frame(proto.TelemetryFrame(seq=i, loop_hz=500, motor_online_mask=0x3F))

                    # Reject renaming active session via WS
                    await ws1.send_json({"type": "rename_session", "old_id": sid, "new_name": "操场测试 1"})
                    act_res = None
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and act_res is None:
                        msg = await ws1.recv_json(timeout=1.5)
                        if msg["type"] == "rename_session_result":
                            act_res = msg["data"]
                    self.assertIsNotNone(act_res)
                    self.assertFalse(act_res["ok"])

                    # Stop manually -> expect recorder_stopped (manual: True)
                    await ws1.send_json({"type": "recorder_stop"})
                    stopped_msg = None
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and stopped_msg is None:
                        msg = await ws1.recv_json(timeout=1.5)
                        if msg["type"] == "recorder_stopped":
                            stopped_msg = msg["data"]
                    self.assertIsNotNone(stopped_msg)
                    self.assertEqual(stopped_msg["id"], sid)
                    self.assertTrue(stopped_msg["manual"])

                    # Reject all-illegal name via WS
                    await ws1.send_json({"type": "rename_session", "old_id": sid, "new_name": "///"})
                    bad_res = None
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and bad_res is None:
                        msg = await ws1.recv_json(timeout=1.5)
                        if msg["type"] == "rename_session_result":
                            bad_res = msg["data"]
                    self.assertIsNotNone(bad_res)
                    self.assertFalse(bad_res["ok"])

                    # Rename to Chinese + space with accidental .csv suffix
                    await ws1.send_json({"type": "rename_session", "old_id": sid, "new_name": "操场测试 1.csv"})
                    ren_res = None
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and ren_res is None:
                        msg = await ws1.recv_json(timeout=1.5)
                        if msg["type"] == "rename_session_result":
                            ren_res = msg["data"]
                    self.assertIsNotNone(ren_res)
                    self.assertTrue(ren_res["ok"])
                    self.assertEqual(ren_res["new_id"], "操场测试 1")
                    self.assertEqual(ren_res["recorder"]["sessions"][0]["id"], "操场测试 1")
                    self.assertEqual(ren_res["recorder"]["sessions"][0]["rows"], 12)

                    # Second WS client receives broadcast update
                    ws2_ren = None
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and ws2_ren is None:
                        msg = await ws2.recv_json(timeout=1.5)
                        if msg["type"] == "rename_session_result" and msg["data"].get("ok") is True:
                            ws2_ren = msg["data"]
                    self.assertIsNotNone(ws2_ren)
                    self.assertTrue(ws2_ren["ok"])
                    self.assertEqual(ws2_ren["new_id"], "操场测试 1")

                    # HTTP URL-decoded GET for CSV & LOG with pure-ASCII RFC 5987 Content-Disposition
                    enc_id = quote("操场测试 1", safe="")
                    st_csv, hdr_csv, csv_body = await _http_get("127.0.0.1", port, f"/api/recordings/{enc_id}/csv")
                    self.assertEqual(st_csv, 200)
                    csv_lines = [ln for ln in csv_body.decode("utf-8").splitlines() if ln]
                    self.assertEqual(len(csv_lines), 13)  # header + 12 rows
                    self.assertEqual(len(csv_lines[0].split(",")), 148)
                    cd_csv = hdr_csv.get("content-disposition", "")
                    cd_csv.encode("ascii")
                    self.assertIn("filename*=UTF-8''%E6%93%8D%E5%9C%BA%E6%B5%8B%E8%AF%95%201.csv", cd_csv)

                    st_log, hdr_log, _ = await _http_get("127.0.0.1", port, f"/api/recordings/{enc_id}/log")
                    self.assertEqual(st_log, 200)
                    cd_log = hdr_log.get("content-disposition", "")
                    cd_log.encode("ascii")
                    self.assertIn("filename*=UTF-8''%E6%93%8D%E5%9C%BA%E6%B5%8B%E8%AF%95%201.log", cd_log)

                    # Traversal attempt rejected
                    st_trav, _, _ = await _http_get("127.0.0.1", port, "/api/recordings/..%2Fevil/csv")
                    self.assertEqual(st_trav, 404)

                    # HTTP DELETE URL-decoded Chinese + space name
                    reader, writer = await asyncio.open_connection("127.0.0.1", port)
                    writer.write(
                        f"DELETE /api/recordings/{enc_id} HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n".encode("ascii")
                    )
                    await writer.drain()
                    raw_del = await reader.read()
                    writer.close()
                    await writer.wait_closed()
                    self.assertTrue(raw_del.startswith(b"HTTP/1.1 200"))
                    self.assertEqual(app.recorder.list_sessions(), [])

                    await ws1.close()
                    await ws2.close()
                finally:
                    await app.stop()

        asyncio.run(_run())

    def test_v433_ds5_low_battery_mid_drive_bt_drop_marker_dedup_and_dismiss_e2e(self):
        import csv

        async def _run():
            with tempfile.TemporaryDirectory() as tmp:
                app = Mc02ConsoleApp(
                    web_dir=PC_CONSOLE_DIR / "web",
                    assets_dir=None,
                    data_dir=Path(tmp),
                    bind_host="127.0.0.1",
                    http_port=0,
                    initial_mode="idle",
                    auto_sync_on_connect=False,
                )
                try:
                    _, port = await app.start()
                    ws = await _MiniWsClient.connect("127.0.0.1", port)
                    init_msg = await ws.recv_json()
                    self.assertEqual(init_msg["status"]["version"], "4.3.3")
                    self.assertEqual(init_msg["v63_specs"]["firmware_sync_tag"], "v6.3 v5 · P4 · 0.8s 断连刹停")

                    # 1. Disarmed low-battery (raw=1) alerts without blocking
                    sid = app.recorder.start("UDP")
                    app._on_rx_bytes(
                        proto.encode_bridge_status(
                            proto.BridgeStatusFrame(seq=1, bridge_flags=0x35, ds5_battery=1)
                        )
                    )
                    app._on_rx_bytes(
                        proto.encode_telemetry(
                            proto.TelemetryFrame(
                                seq=1,
                                rl_mode=0,
                                status_flags=(
                                    proto.TLM_STATUS_IMU_ONLINE
                                    | proto.TLM_STATUS_HIPS_ONLINE
                                    | proto.TLM_STATUS_WHEELS_ONLINE
                                    | proto.TLM_STATUS_DS5_ONLINE
                                ),
                                motor_online_mask=0x3F,
                                ds5_battery=1,
                            )
                        )
                    )
                    st1 = app.status_dict()
                    self.assertTrue(st1["ds5_low_battery"])
                    self.assertEqual(st1["ds5_battery_raw"], 1)
                    self.assertIn("<10% (raw=1)", st1["ds5_low_battery_message"])

                    # 2. Disarmed DS5 drop (0x35 -> 0x34, rl_mode=0) must NOT latch DS5_BT_DROPPED; raw=0 safe
                    app._on_rx_bytes(
                        proto.encode_bridge_status(
                            proto.BridgeStatusFrame(seq=2, bridge_flags=0x34, ds5_battery=0)
                        )
                    )
                    st2 = app.status_dict()
                    self.assertFalse(st2["ds5_bt_dropped_alert"])
                    self.assertFalse(st2["ds5_low_battery"])
                    self.assertNotIn("DS5_BT_DROPPED", app.cli.export_text())

                    # 3. Reconnect while driving (armed=1, rl_mode=2, raw=1), then drop via 0x84 + 0x82
                    app._on_rx_bytes(
                        proto.encode_bridge_status(
                            proto.BridgeStatusFrame(seq=3, bridge_flags=0x35, ds5_battery=1)
                        )
                    )
                    app._on_rx_bytes(
                        proto.encode_telemetry(
                            proto.TelemetryFrame(
                                seq=2,
                                rl_mode=2,
                                status_flags=(
                                    proto.TLM_STATUS_IMU_ONLINE
                                    | proto.TLM_STATUS_HIPS_ONLINE
                                    | proto.TLM_STATUS_WHEELS_ONLINE
                                    | proto.TLM_STATUS_DS5_ONLINE
                                    | proto.TLM_STATUS_ARMED
                                    | proto.TLM_STATUS_HW_ENABLED
                                ),
                                motor_online_mask=0x3F,
                                ds5_battery=1,
                            )
                        )
                    )
                    app._on_rx_bytes(
                        proto.encode_bridge_status(
                            proto.BridgeStatusFrame(seq=4, bridge_flags=0x34, ds5_battery=0)
                        )
                    )
                    app._on_rx_bytes(
                        proto.encode_telemetry(
                            proto.TelemetryFrame(
                                seq=3,
                                rl_mode=2,
                                status_flags=(
                                    proto.TLM_STATUS_IMU_ONLINE
                                    | proto.TLM_STATUS_HIPS_ONLINE
                                    | proto.TLM_STATUS_WHEELS_ONLINE
                                    | proto.TLM_STATUS_ARMED
                                    | proto.TLM_STATUS_HW_ENABLED
                                ),
                                motor_online_mask=0x3F,
                                ds5_battery=0,
                            )
                        )
                    )
                    st3 = app.status_dict()
                    self.assertTrue(st3["ds5_bt_dropped_alert"])
                    self.assertEqual(st3["ds5_bt_dropped_banner"], proto.DS5_BT_DROPPED_BANNER)
                    self.assertIn("source=0x84", st3["ds5_bt_dropped_detail"])
                    self.assertIn("armed=1", st3["ds5_bt_dropped_detail"])
                    self.assertIn("rl_mode=2", st3["ds5_bt_dropped_detail"])
                    self.assertIn("last_bat=1", st3["ds5_bt_dropped_detail"])
                    self.assertIn("pico_flags=0x34", st3["ds5_bt_dropped_detail"])

                    app.recorder.stop()
                    log_text = app.recorder.get_session_path(sid, "log").read_text(encoding="utf-8")
                    self.assertEqual(log_text.count("DS5_BT_DROPPED source="), 1)
                    self.assertEqual(log_text.count("MARKER DS5_BT_DROPPED"), 1)
                    self.assertEqual(app.cli.export_text().count("DS5_BT_DROPPED"), 1)

                    with open(app.recorder.get_session_path(sid, "csv"), "r", encoding="utf-8", newline="") as fp:
                        rows = list(csv.reader(fp))
                    self.assertEqual(len(rows[0]), 148)
                    marker_col = [r[-1] for r in rows[1:]]
                    self.assertEqual(marker_col.count("DS5_BT_DROPPED"), 1)

                    # 4. Dismiss via WS clears alert and broadcasts status
                    await ws.send_json({"type": "dismiss_ds5_drop_alert"})
                    cleared = None
                    deadline = asyncio.get_running_loop().time() + 2.0
                    while asyncio.get_running_loop().time() < deadline and cleared is None:
                        msg = await ws.recv_json(timeout=1.5)
                        if msg["type"] == "status" and msg["data"]["ds5_bt_dropped_alert"] is False:
                            cleared = msg["data"]
                    self.assertIsNotNone(cleared)
                    self.assertFalse(app.status_dict()["ds5_bt_dropped_alert"])

                    # 5. 0x82-only drop while rl_mode=2 (even if armed=0) lands marker on that exact CSV row
                    sid2 = app.recorder.start("UDP")
                    app._on_rx_bytes(
                        proto.encode_telemetry(
                            proto.TelemetryFrame(
                                seq=10,
                                rl_mode=2,
                                status_flags=proto.TLM_STATUS_DS5_ONLINE | proto.TLM_STATUS_IMU_ONLINE,
                                ds5_battery=26,
                            )
                        )
                    )
                    app._on_rx_bytes(
                        proto.encode_telemetry(
                            proto.TelemetryFrame(
                                seq=11,
                                rl_mode=2,
                                status_flags=proto.TLM_STATUS_IMU_ONLINE,
                                ds5_battery=0,
                            )
                        )
                    )
                    app.recorder.stop()
                    self.assertTrue(app.status_dict()["ds5_bt_dropped_alert"])
                    self.assertIn("source=0x82", app.status_dict()["ds5_bt_dropped_detail"])
                    self.assertIn("last_bat=26", app.status_dict()["ds5_bt_dropped_detail"])
                    with open(app.recorder.get_session_path(sid2, "csv"), "r", encoding="utf-8", newline="") as fp:
                        rows2 = list(csv.reader(fp))
                    self.assertEqual(rows2[-1][-1], "DS5_BT_DROPPED")

                    await ws.close()
                finally:
                    await app.stop()

        asyncio.run(_run())


if __name__ == "__main__":
    unittest.main()
