import asyncio
import inspect
import json
import socket
import struct
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest import mock

PC_CONSOLE_DIR = Path(__file__).resolve().parents[1]
if str(PC_CONSOLE_DIR) not in sys.path:
    sys.path.insert(0, str(PC_CONSOLE_DIR))

from mc02_console import __main__ as cli_main
from mc02_console import protocol as proto
from mc02_console.bridges import (
    JUSTFLOAT_TAIL,
    PlotJugglerBridge,
    TcpBroadcastServer,
    VofaBridge,
)
from mc02_console.cli_stream import CliStreamProcessor, strip_ansi
from mc02_console.wpm_pro import (
    DEFAULT_WPM_DISCOVERY_CONCURRENCY,
    DEFAULT_WPM_DISCOVERY_HOSTS,
    DEFAULT_WPM_DISCOVERY_TIMEOUT_S,
    DEFAULT_WPM_POLL_TIMEOUT_S,
    MAX_WPM_TIMEOUT_S,
    WPM_AUTO_REDISCOVER_THRESHOLD,
    WPM_OFFLINE_ERROR_THRESHOLD,
    WpmProPoller,
    discover_wpm_pro,
    fetch_wpm_state_sync,
    normalize_wpm_url,
    parse_wpm_payload,
)


class CliAndBridgesTest(unittest.TestCase):
    def test_cli_fragmented_utf8_seq_gap_secret_and_fdcan(self):
        proc = CliStreamProcessor()
        line = "\x1b[32mFDCAN1: 共 8 幀 | TEC=3 REC=1 LEC=3 BO=0 EP=0 EW=0 TxFree=2\x1b[0m\r\n".encode("utf-8")
        # Split mid-UTF-8 across seq 255 -> 0
        c1 = proto.TerminalChunk(seq=255, data=line[:12])
        c2 = proto.TerminalChunk(seq=0, data=line[12:])
        ev1 = proc.feed_chunk(c1)
        ev2 = proc.feed_chunk(c2)
        self.assertEqual(ev1, [])
        self.assertEqual(len(ev2), 1)
        self.assertEqual(ev2[0].source, "CAN")
        self.assertEqual(ev2[0].level, "WARN")  # LEC=3 ACK error
        buses = proc.snapshot_buses()
        self.assertEqual(len(buses), 1)
        self.assertEqual(buses[0]["tec"], 3)
        self.assertIn("ACK 錯誤", buses[0]["summary"])

        # Sequence gap drops partial line safely without splicing
        proc.feed_chunk(proto.TerminalChunk(seq=1, data=b"FDCAN2: TEC=2 "))
        gap_evs = proc.feed_chunk(proto.TerminalChunk(seq=3, data=b"REC=9 LEC=0\r\n"))
        self.assertTrue(any("不連續" in e.text for e in gap_evs))
        self.assertEqual(len(proc.snapshot_buses()), 1)  # FDCAN2 was NOT spliced!

        # Secret filter
        secret_evs = proc.feed_chunk(proto.TerminalChunk(seq=4, data=b"wifi password=mc02balance\n"))
        self.assertEqual(secret_evs, [])
        self.assertEqual(proc.filtered_secrets, 1)

        # Strip ANSI helper
        self.assertEqual(strip_ansi("\x1b[31mERR\x1b[0m"), "ERR")

    def test_vofa_tcp_and_plotjuggler_udp_bridges(self):
        async def _run():
            tcp_cli = TcpBroadcastServer("cli")
            await tcp_cli.start("127.0.0.1", 0)
            vofa = VofaBridge()
            await vofa.start(tcp_enabled=True, tcp_host="127.0.0.1", tcp_port=0, protocol="justfloat", preset="att_imu")

            # Connect local TCP readers
            cli_r, cli_w = await asyncio.open_connection("127.0.0.1", tcp_cli.port)
            vofa_r, vofa_w = await asyncio.open_connection("127.0.0.1", vofa.tcp.port)
            await asyncio.sleep(0.05)

            # PlotJuggler local UDP receiver
            pj_rx = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            pj_rx.bind(("127.0.0.1", 0))
            pj_rx.settimeout(2.0)
            pj_port = pj_rx.getsockname()[1]

            pj = PlotJugglerBridge()
            pj.start("127.0.0.1", pj_port)

            tlm = proto.TelemetryFrame(roll_deg=1.5, pitch_deg=-2.5, yaw_deg=10.0, loop_hz=500)
            ext = proto.TelemetryExtFrame(battery_v=24.2, bus_current_a=3.1, v_est_mps=0.42)

            tcp_cli.broadcast(b"HELLO_CLI\r\n")
            vofa.publish(tlm, ext, None, None)
            pj.publish(tlm, ext, None, None)

            cli_got = await asyncio.wait_for(cli_r.readexactly(11), timeout=2.0)
            self.assertEqual(cli_got, b"HELLO_CLI\r\n")

            # att_imu has 7 float32 channels (28 B) + 4 B JustFloat tail = 32 B
            vofa_got = await asyncio.wait_for(vofa_r.readexactly(32), timeout=2.0)
            self.assertTrue(vofa_got.endswith(JUSTFLOAT_TAIL))
            floats = struct.unpack("<7f", vofa_got[:28])
            self.assertAlmostEqual(floats[0], 1.5, places=3)
            self.assertAlmostEqual(floats[1], -2.5, places=3)

            pj_raw, _ = pj_rx.recvfrom(2048)
            pj_doc = json.loads(pj_raw.decode("utf-8"))
            self.assertAlmostEqual(pj_doc["imu"]["roll_deg"], 1.5, places=3)
            self.assertAlmostEqual(pj_doc["power"]["battery_v"], 24.2, places=3)

            cli_w.close()
            vofa_w.close()
            pj_rx.close()
            pj.stop()
            await vofa.stop()
            await tcp_cli.stop()

        asyncio.run(_run())

    def test_wpm_pro_poller_discovery_sag_and_full_schema(self):
        self.assertEqual(normalize_wpm_url("192.168.4.50:8080"), "http://192.168.4.50:8080/api/state")
        with self.assertRaises(ValueError):
            normalize_wpm_url("file:///etc/passwd")

        computed = parse_wpm_payload({"voltage_v": 24.0, "current_a": 2.5})
        self.assertIsNotNone(computed)
        self.assertAlmostEqual(computed["power_w"], 60.0, places=2)

        async def _run():
            step_idx = 0

            def make_body(voltage: float) -> bytes:
                return json.dumps(
                    {
                        "voltage_v": voltage,
                        "current_a": 4.20,
                        "power_w": round(voltage * 4.20, 2),
                        "energy_mwh": 1520.5,
                        "charge_mah": 62.4,
                        "board_temp_c": 34.2,
                        "chip_temp_c": 41.8,
                        "meter_time_ms": 55100,
                        "uptime_ms": 56000,
                        "output_on": True,
                        "protect_bypassed": False,
                        "protect": {"otp": False, "ovp": False, "uvp": True, "ocp": False},
                        "wifi_mode": "STA",
                    }
                ).encode("utf-8")

            async def handle_client(reader: asyncio.StreamReader, writer: asyncio.StreamWriter):
                nonlocal step_idx
                try:
                    req = await reader.readuntil(b"\r\n\r\n")
                    first = req.split(b"\r\n", 1)[0].decode("ascii", errors="ignore")
                    if "/api/state" in first:
                        v = 25.0 if step_idx < 2 else 22.5  # 10% sag on later reads
                        step_idx += 1
                        body = make_body(v)
                        hdr = (
                            "HTTP/1.1 200 OK\r\n"
                            "Content-Type: application/json\r\n"
                            f"Content-Length: {len(body)}\r\n"
                            "Connection: close\r\n\r\n"
                        ).encode("ascii")
                        writer.write(hdr + body)
                    else:
                        writer.write(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n")
                    await writer.drain()
                finally:
                    writer.close()
                    await writer.wait_closed()

            srv = await asyncio.start_server(handle_client, "127.0.0.1", 0)
            port = srv.sockets[0].getsockname()[1]
            updates = []
            poller = WpmProPoller(on_update=lambda s: updates.append(s))
            try:
                ok_bad = await poller.start("file:///etc/hosts")
                self.assertFalse(ok_bad)
                self.assertFalse(poller.enabled)

                # Test parallel discovery across dead host + live host
                discovered = await discover_wpm_pro(hosts=[f"127.0.0.1:{port}"], timeout_s=0.6)
                self.assertIsNotNone(discovered)
                d_url, d_sample = discovered
                self.assertIn("/api/state", d_url)
                self.assertEqual(d_sample["wifi_mode"], "STA")
                self.assertEqual(d_sample["protect_mask"], 4)  # uvp bit2
                self.assertTrue(d_sample["protect_tripped"])

                ok = await poller.start(f"127.0.0.1:{port}", poll_hz=10.0)
                self.assertTrue(ok)
                deadline = asyncio.get_running_loop().time() + 2.5
                while asyncio.get_running_loop().time() < deadline and poller.rx_count < 3:
                    await asyncio.sleep(0.05)

                self.assertTrue(poller.connected)
                self.assertIsNotNone(poller.sample)
                self.assertEqual(poller.sample["meter_time_ms"], 55100)
                self.assertEqual(poller.sample["output_on"], True)
                self.assertEqual(poller.sample["protect_mask"], 4)
                self.assertIsNotNone(poller.max_sag_pct)
                self.assertGreaterEqual(poller.max_sag_pct, 9.9)
                self.assertTrue(len(updates) >= 1)

                poller.reset_sag_stats()
                self.assertEqual(poller.max_sag_pct, 0.0)
            finally:
                await poller.stop()
                srv.close()
                await srv.wait_closed()

        asyncio.run(_run())

    def test_cli_rl_dump_json_passive_parser(self):
        proc = CliStreamProcessor()
        raw = json.dumps(
            {
                "profile": "p2",
                "profile_default_s": 6,
                "standup_mode": 0,
                "last_fault": 7,
                "rl_fault": 0,
                "stop_incomplete": True,
                "disable_tx_fails": 2,
            }
        ) + "\r\n"
        b = raw.encode("utf-8")
        ev1 = proc.feed_chunk(proto.TerminalChunk(seq=10, data=b[:35]))
        ev2 = proc.feed_chunk(proto.TerminalChunk(seq=11, data=b[35:]))
        self.assertEqual(ev1, [])
        self.assertEqual(len(ev2), 1)
        self.assertEqual(ev2[0].source, "DUMP")
        self.assertEqual(ev2[0].level, "FAULT")
        snap = proc.snapshot_rl_dump()
        self.assertIsNotNone(snap)
        self.assertEqual(snap["profile"], "p2")
        self.assertEqual(snap["profile_default_s"], 6)
        self.assertTrue(snap["stop_incomplete"])
        self.assertEqual(snap["disable_tx_fails"], 2)

    def test_resolve_assets_dir_prefers_bundled_over_repo(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            pc_dir = root / "pc_console"
            pc_dir.mkdir()
            self.assertIsNone(cli_main.resolve_assets_dir(pc_dir))

            repo_assets = root / "android_app" / "app" / "src" / "main" / "assets" / "chassis"
            repo_assets.mkdir(parents=True)
            self.assertEqual(cli_main.resolve_assets_dir(pc_dir), repo_assets)

            bundled = pc_dir / "assets" / "chassis"
            bundled.mkdir(parents=True)
            self.assertEqual(cli_main.resolve_assets_dir(pc_dir), bundled)

    def test_wpm_pro_vnext_live_hardware_contract(self):
        # 1. Constants & defaults
        self.assertEqual(MAX_WPM_TIMEOUT_S, 4.0)
        self.assertEqual(DEFAULT_WPM_POLL_TIMEOUT_S, 3.5)
        self.assertEqual(DEFAULT_WPM_DISCOVERY_TIMEOUT_S, 2.5)
        self.assertEqual(DEFAULT_WPM_DISCOVERY_CONCURRENCY, 2)
        self.assertEqual(WPM_OFFLINE_ERROR_THRESHOLD, 4)
        self.assertEqual(WPM_AUTO_REDISCOVER_THRESHOLD, 6)
        self.assertEqual(DEFAULT_WPM_DISCOVERY_HOSTS[0], "192.168.4.1")
        self.assertEqual(
            inspect.signature(discover_wpm_pro).parameters["timeout_s"].default,
            2.5,
        )
        self.assertEqual(
            inspect.signature(WpmProPoller.discover_and_start).parameters["timeout_s"].default,
            2.5,
        )
        self.assertEqual(WpmProPoller().timeout_s, 3.5)

        # 2. Exact live 400B WPM-PRO-V2-E73DF5 payload + fallbacks + output_on str/int/bool
        live_doc = {
            "voltage_v": 24.643,
            "current_a": -0.272,
            "power_w": 6.704,
            "board_temp_c": 22.49,
            "chip_temp_c": 31.30,
            "energy_mwh": -773.070,
            "charge_mah": -31.289,
            "meter_time_ms": 1218735,
            "output_on": True,
            "protect_bypassed": False,
            "uptime_ms": 1218735,
            "protect": {"otp": 0, "ovp": 0, "uvp": 0, "ocp": 0},
            "wifi": {
                "mode": "ap_provision",
                "state": 0,
                "ip": "192.168.4.1",
                "ap_ssid": "WPM-PRO-V2-E73DF5",
                "boot_enabled": True,
                "last_error": "none",
            },
        }
        p_live = parse_wpm_payload(live_doc)
        self.assertIsNotNone(p_live)
        self.assertEqual(p_live["wifi_mode"], "ap_provision")
        self.assertEqual(p_live["wifi_state"], 0)
        self.assertEqual(p_live["wifi_ip"], "192.168.4.1")
        self.assertEqual(p_live["wifi_ap_ssid"], "WPM-PRO-V2-E73DF5")
        self.assertEqual(p_live["wifi_last_error"], "none")
        self.assertTrue(p_live["wifi_boot_enabled"])
        self.assertAlmostEqual(p_live["current_a"], -0.272, places=3)
        self.assertAlmostEqual(p_live["current_abs_a"], 0.272, places=3)
        self.assertAlmostEqual(p_live["power_w"], 6.704, places=3)
        self.assertEqual(p_live["protect_mask"], 0)

        p_top = parse_wpm_payload({"voltage_v": 24.1, "current_a": 1.0, "mode": "ap_provision", "output_on": "1"})
        self.assertEqual(p_top["wifi_mode"], "ap_provision")
        self.assertTrue(p_top["output_on"])

        p_outer = parse_wpm_payload({"mode": "ap_provision", "state": {"voltage_v": 24.0, "output_on": "off"}})
        self.assertEqual(p_outer["wifi_mode"], "ap_provision")
        self.assertFalse(p_outer["output_on"])

        p_nested = parse_wpm_payload({"mode": "outer_mode", "state": {"voltage_v": 24.0, "mode": "inner_ap"}})
        self.assertEqual(p_nested["wifi_mode"], "inner_ap")

        p_pref = parse_wpm_payload({"voltage_v": 24.0, "wifi_mode": "STA", "mode": "ap_provision"})
        self.assertEqual(p_pref["wifi_mode"], "STA")

        async def _run():
            # 3. Concurrency-2, skip_hosts, early return on first valid hit
            lock = threading.Lock()
            in_flight = 0
            max_in_flight = 0
            probed_urls = []
            release_slow = threading.Event()

            def fake_fetch(url: str, timeout_s: float = DEFAULT_WPM_POLL_TIMEOUT_S):
                nonlocal in_flight, max_in_flight
                with lock:
                    probed_urls.append(url)
                    in_flight += 1
                    if in_flight > max_in_flight:
                        max_in_flight = in_flight
                try:
                    if "10.0.0.1" in url:
                        return dict(live_doc)
                    release_slow.wait(timeout=0.6)
                    raise TimeoutError("simulated slow host")
                finally:
                    with lock:
                        in_flight -= 1

            with mock.patch("mc02_console.wpm_pro.fetch_wpm_state_sync", side_effect=fake_fetch):
                t0 = time.monotonic()
                found = await discover_wpm_pro(
                    hosts=["10.0.0.99", "10.0.0.1", "10.0.0.2", "10.0.0.3", "10.0.0.4"],
                    skip_hosts=["10.0.0.99"],
                )
                elapsed = time.monotonic() - t0
            release_slow.set()
            self.assertIsNotNone(found)
            self.assertEqual(found[0], "http://10.0.0.1/api/state")
            self.assertEqual(found[1]["wifi_mode"], "ap_provision")
            self.assertLess(elapsed, 0.35)
            self.assertLessEqual(max_in_flight, 2)
            self.assertNotIn("http://10.0.0.99/api/state", probed_urls)
            self.assertNotIn("http://10.0.0.3/api/state", probed_urls)
            self.assertNotIn("http://10.0.0.4/api/state", probed_urls)

            # 4. Verify request headers (Accept: application/json, Accept-Encoding: identity) and /api/state path
            captured_req = {}

            async def handle_client(reader: asyncio.StreamReader, writer: asyncio.StreamWriter):
                try:
                    req_raw = await reader.readuntil(b"\r\n\r\n")
                    req_text = req_raw.decode("latin-1")
                    req_lines = req_text.split("\r\n")
                    captured_req["line"] = req_lines[0]
                    captured_req["headers"] = {
                        k.strip().lower(): v.strip().lower()
                        for k, v in (l.split(":", 1) for l in req_lines[1:] if ":" in l)
                    }
                    body = json.dumps(live_doc).encode("utf-8")
                    # Match live WPM-PRO-V2-E73DF5: no Connection or Keep-Alive header
                    hdr = (
                        "HTTP/1.1 200 OK\r\n"
                        "Content-Type: application/json\r\n"
                        f"Content-Length: {len(body)}\r\n\r\n"
                    ).encode("ascii")
                    writer.write(hdr + body)
                    await writer.drain()
                finally:
                    writer.close()
                    await writer.wait_closed()

            srv = await asyncio.start_server(handle_client, "127.0.0.1", 0)
            port = srv.sockets[0].getsockname()[1]
            poller = WpmProPoller()
            try:
                doc_hdr = await asyncio.get_running_loop().run_in_executor(
                    None, fetch_wpm_state_sync, normalize_wpm_url(f"127.0.0.1:{port}"), 3.5
                )
                self.assertAlmostEqual(doc_hdr["current_a"], -0.272, places=3)
                self.assertTrue(captured_req["line"].startswith("GET /api/state "))
                self.assertEqual(captured_req["headers"].get("accept"), "application/json")
                self.assertEqual(captured_req["headers"].get("accept-encoding"), "identity")

                # 5. 4-miss hysteresis + abs(current_a) peak tracking
                step_gate = asyncio.Event()
                seq_responses = [
                    dict(live_doc),  # current_a = -0.272 -> |pk| 0.272
                    RuntimeError("drop 1"),
                    RuntimeError("drop 2"),
                    RuntimeError("drop 3"),
                    {**live_doc, "current_a": -1.85},  # reset errors, |pk| 1.85
                    RuntimeError("drop A"),
                    RuntimeError("drop B"),
                    RuntimeError("drop C"),
                    RuntimeError("drop D"),  # 4th miss -> connected=False
                ]
                call_idx = {"i": 0}
                checkpoints = []
                base_rx = poller.rx_count
                base_err = poller.error_count
                orig_emit = poller._emit_update

                def capture_emit():
                    orig_emit()
                    if poller.enabled:
                        checkpoints.append(
                            (
                                poller.connected,
                                poller.consecutive_errors,
                                poller.rx_count - base_rx,
                                poller.error_count - base_err,
                                poller.i_peak_abs_a,
                            )
                        )
                        if len(checkpoints) >= len(seq_responses):
                            step_gate.set()

                def scripted_fetch_safe(url: str, timeout_s: float = DEFAULT_WPM_POLL_TIMEOUT_S):
                    i = call_idx["i"]
                    call_idx["i"] += 1
                    if i >= len(seq_responses):
                        raise RuntimeError("extra tick after script")
                    item = seq_responses[i]
                    if isinstance(item, Exception):
                        raise item
                    return item

                poller._emit_update = capture_emit
                with mock.patch("mc02_console.wpm_pro.fetch_wpm_state_sync", side_effect=scripted_fetch_safe):
                    await poller.start(f"127.0.0.1:{port}", poll_hz=10.0)
                    checkpoints.clear()
                    await asyncio.wait_for(step_gate.wait(), timeout=2.5)
                    await poller.stop()

                poller._emit_update = orig_emit
                self.assertEqual(
                    checkpoints[:9],
                    [
                        (True, 0, 1, 0, 0.272),
                        (True, 1, 1, 1, 0.272),
                        (True, 2, 1, 2, 0.272),
                        (True, 3, 1, 3, 0.272),
                        (True, 0, 2, 3, 1.85),
                        (True, 1, 2, 4, 1.85),
                        (True, 2, 2, 5, 1.85),
                        (True, 3, 2, 6, 1.85),
                        (False, 4, 2, 7, 1.85),
                    ],
                )

                # 6. Auto-rediscover at consecutive_errors == 6 when started via discover_and_start()
                rediscover_done = asyncio.Event()
                rediscover_calls = {"n": 0}
                err_hits = {"n": 0}

                async def fake_discover(hosts, timeout_s=DEFAULT_WPM_DISCOVERY_TIMEOUT_S, **kwargs):
                    rediscover_calls["n"] += 1
                    return (f"http://127.0.0.1:{port}/api/state", parse_wpm_payload(live_doc))

                def always_fail(url: str, timeout_s: float = DEFAULT_WPM_POLL_TIMEOUT_S):
                    err_hits["n"] += 1
                    raise TimeoutError("transient AP stall")

                def watch_rediscover():
                    orig_emit()
                    if rediscover_calls["n"] >= 2 and poller.connected and poller.consecutive_errors == 0:
                        rediscover_done.set()

                poller._emit_update = watch_rediscover
                with (
                    mock.patch("mc02_console.wpm_pro.discover_wpm_pro", side_effect=fake_discover),
                    mock.patch("mc02_console.wpm_pro.fetch_wpm_state_sync", side_effect=always_fail),
                ):
                    found_url = await poller.discover_and_start(
                        hosts=[f"127.0.0.1:{port}"], poll_hz=10.0
                    )
                    self.assertIsNotNone(found_url)
                    await asyncio.wait_for(rediscover_done.wait(), timeout=2.5)
                    await poller.stop()
                poller._emit_update = orig_emit
                self.assertEqual(rediscover_calls["n"], 2)
                self.assertGreaterEqual(err_hits["n"], 6)
            finally:
                await poller.stop()
                srv.close()
                await srv.wait_closed()

        asyncio.run(_run())


if __name__ == "__main__":
    unittest.main()
