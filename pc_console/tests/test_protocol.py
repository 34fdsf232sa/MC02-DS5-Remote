import struct
import sys
import unittest
from dataclasses import replace
from pathlib import Path

PC_CONSOLE_DIR = Path(__file__).resolve().parents[1]
if str(PC_CONSOLE_DIR) not in sys.path:
    sys.path.insert(0, str(PC_CONSOLE_DIR))

from mc02_console import keymap as km
from mc02_console import protocol as proto


class ProtocolAndKeymapTest(unittest.TestCase):
    def test_app_hello_and_cmd_encoding_crc(self):
        hello = proto.encode_app_hello(seq=5, subscribe_telemetry=True)
        self.assertEqual(len(hello), proto.SIZE_APP_HELLO)
        decoded_hello = proto.decode_app_hello(hello)
        self.assertIsNotNone(decoded_hello)
        self.assertEqual(decoded_hello["seq"], 5)
        self.assertEqual(decoded_hello["client_caps"], 0x01)

        cmd = proto.encode_app_command(
            seq=19,
            cmd_id=proto.ACT_SET_TELEOP_LIMITS,
            arg_u8=1,
            arg_i16=(2, 4, 1, -1),
            arg_f32=(0.45, 1.8, 0.03),
        )
        self.assertEqual(len(cmd), proto.SIZE_APP_CMD_UP)
        decoded_cmd = proto.decode_app_command(cmd)
        self.assertIsNotNone(decoded_cmd)
        self.assertEqual(decoded_cmd["seq"], 19)
        self.assertEqual(decoded_cmd["cmd_id"], proto.ACT_SET_TELEOP_LIMITS)
        self.assertEqual(decoded_cmd["arg_i16"], [2, 4, 1, -1])
        self.assertAlmostEqual(decoded_cmd["arg_f32"][0], 0.45, places=5)

    def test_stream_parser_chunked_resync_with_fake_prefix(self):
        tlm = proto.TelemetryFrame(
            seq=42,
            uptime_ms=88000,
            rl_mode=2,
            rl_fault=0,
            status_flags=proto.TLM_STATUS_ARMED | proto.TLM_STATUS_IMU_ONLINE,
            torque_scale_pct=65,
            loop_hz=500,
            infer_last_us=58,
            infer_max_us=74,
            motor_online_mask=0x3F,
            max_motor_temp_c=36,
            ds5_battery=200,
            link_meta=1,
        )
        tlm_bytes = proto.encode_telemetry(tlm)
        self.assertEqual(len(tlm_bytes), proto.SIZE_TELEMETRY_DOWN)

        ack_bytes = proto.encode_ack(
            proto.AckFrame(seq=9, cmd_id=proto.ACT_RUN_BENCHMARK, status=proto.ACK_OK, result_i16=(52, 58, 71, 100))
        )
        self.assertEqual(len(ack_bytes), proto.SIZE_ACK_DOWN)

        fake_prefix = bytes([0x99, proto.SOF0, proto.SOF1, proto.MSG_ACK_DOWN, 0x11])
        stream = fake_prefix + tlm_bytes + ack_bytes

        parser = proto.StreamFrameParser()
        decoded = []
        for off in range(0, len(stream), 20):
            decoded.extend(parser.feed(stream[off : off + 20]))

        self.assertEqual(len(decoded), 2)
        self.assertIsInstance(decoded[0], proto.TelemetryFrame)
        self.assertEqual(decoded[0].seq, 42)
        self.assertEqual(decoded[0].loop_hz, 500)
        self.assertEqual(decoded[0].infer_last_us, 58)
        self.assertTrue(decoded[0].is_armed)

        self.assertIsInstance(decoded[1], proto.AckFrame)
        self.assertEqual(decoded[1].seq, 9)
        self.assertEqual(decoded[1].result_i16[1], 58)

    def test_telemetry_ext_full_96b_roundtrip(self):
        ext = proto.TelemetryExtFrame(
            seq=171,
            uptime_ms=0x12345678,
            dq_hip_rad_s=(-1.25, 2.34, -0.512, 0.89),
            q_hip_target_rad=(0.425, -0.225, 0.41, -0.24),
            hip_temp_c=(35, 38, 36, 41),
            wheel_temp_c=(31, 33),
            hip_fault_state=(0, 1, 0, 2),
            gimbal_yaw_rad=-0.314,
            gimbal_pitch_rad=0.157,
            gimbal_dyaw_rad_s=1.2,
            gimbal_dpitch_rad_s=-0.85,
            gimbal_tau_nm=(-1.45, 2.20),
            head_imu_rpy_deg=(-12.34, 5.67, -89.01),
            rl_action=(-1.0, 0.5, -0.25, 1.0, 0.0, -0.75),
            l0_m=(0.362, 0.358),
            v_est_mps=-0.45,
            stagger_mm=-6.5,
            battery_v=24.15,
            bus_current_a=-3.25,
            handoff_dwell_ms=280,
            standup_mode=proto.STANDUP_MODE_LEGACY_DIRECT,
            standup_phase=proto.STANDUP_PHASE_BLEND,
            chassis_mode=proto.CHASSIS_MODE_CROUCH,
            blend_weight_pct=75,
            guard_flags=(
                proto.GUARD_PITCH_OK
                | proto.GUARD_ROLL_OK
                | proto.GUARD_STAGGER_OK
                | proto.GUARD_HIP_DIFF_TRIPPED
                | proto.GUARD_GIMBAL_HOLD_ACTIVE
            ),
            active_keymap_id=3,
            active_keymap_hash=0x8E6C,
        )
        raw = proto.encode_telemetry_ext(ext)
        self.assertEqual(len(raw), proto.SIZE_TELEMETRY_EXT_DOWN)

        parser = proto.StreamFrameParser()
        decoded = []
        for off in range(0, len(raw), 19):
            decoded.extend(parser.feed(raw[off : off + 19]))
        self.assertEqual(len(decoded), 1)
        self.assertEqual(parser.crc_errors, 0)
        d = decoded[0]
        self.assertIsInstance(d, proto.TelemetryExtFrame)
        self.assertEqual(d.seq, 171)
        self.assertEqual(d.uptime_ms, 0x12345678)
        self.assertAlmostEqual(d.battery_v, 24.15, places=3)
        self.assertAlmostEqual(d.bus_current_a, -3.25, places=2)
        self.assertAlmostEqual(d.stagger_mm, -6.5, places=1)
        self.assertTrue(d.is_pitch_gate_ok)
        self.assertTrue(d.is_hip_diff_guard_tripped)
        self.assertTrue(d.is_gimbal_hold_active)
        self.assertEqual(d.active_keymap_hash, 0x8E6C)

    def test_five_team_presets_match_pico_firmware_hashes_and_crcs(self):
        expected_hashes = [0x15F3, 0x9918, 0xE54E, 0x8E6C, 0x01F8]
        expected_down_crcs = [0xD623, 0x36DD, 0x4171, 0x1888, 0x8FC7]

        for idx, preset in enumerate(km.TEAM_PRESETS):
            fw_preset = replace(preset, persist_to_flash=False, deadman_latch_mode=False)
            self.assertEqual(fw_preset.compute_hash(), expected_hashes[idx])
            down = fw_preset.encode_wire_frame(proto.MSG_KEYMAP_CFG_DOWN, seq=0)
            self.assertEqual(len(down), 64)
            down_crc = struct.unpack_from("<H", down, 62)[0]
            self.assertEqual(down_crc, expected_down_crcs[idx])

            roundtrip = km.GamepadProfile.from_wire_frame(down, km.TEAM_PRESETS)
            self.assertIsNotNone(roundtrip)
            self.assertEqual(roundtrip.id, preset.id)
            self.assertFalse(roundtrip.persist_to_flash)

    def test_keymap_conflict_detection_and_json_roundtrip(self):
        base = km.MC02_DEFAULT
        unbound_dm = replace(base, action_masks=(0,) + base.action_masks[1:])
        self.assertTrue(any(c.severity == "ERROR" for c in unbound_dm.detect_conflicts()))

        overlap = replace(
            base,
            action_masks=(proto.BTN_L1, proto.BTN_L1 | proto.BTN_OPTIONS) + base.action_masks[2:],
        )
        self.assertTrue(any(c.severity == "ERROR" for c in overlap.detect_conflicts()))

        raw_json = km.YUELU_RM.to_json()
        import json

        parsed = km.GamepadProfile.from_dict(json.loads(raw_json))
        self.assertEqual(parsed.compute_hash(), km.YUELU_RM.compute_hash())

    def test_v63_contract_ids_standup_model_faults_and_ack_details(self):
        self.assertEqual(proto.ACT_PICO_ENTER_BOOTSEL, 0x23)
        self.assertEqual(proto.PICO_BOOTSEL_MAGIC, 0xB0)
        self.assertEqual(proto.ACT_PICO_GET_KEYMAP, 0x24)

        self.assertEqual(len(proto.STANDUP_MODES), 5)
        self.assertEqual(proto.STANDUP_MODE_MAX, 4)
        self.assertEqual([m[0] for m in proto.STANDUP_MODES], [0, 1, 2, 3, 4])
        self.assertEqual(proto.standup_mode_code(0), "rl_unified_headless")
        self.assertEqual(proto.standup_mode_code(1), "lqr_headless")
        self.assertEqual(proto.standup_mode_code(2), "rl_unified_full")
        self.assertEqual(proto.standup_mode_code(3), "lqr_to_rl_full")
        self.assertEqual(proto.standup_mode_code(4), "legacy_direct")

        # 0x09 bitmask decoding & precedence (legacy_direct overrides lqr_route)
        self.assertEqual(proto.resolve_standup_from_0x09(0x00), (0, 0, 0))
        self.assertEqual(proto.resolve_standup_from_0x09(0x01), (1, 0, 2))
        self.assertEqual(proto.resolve_standup_from_0x09(0x04), (0, 0, 1))
        self.assertEqual(proto.resolve_standup_from_0x09(0x07), (1, 1, 3))
        self.assertEqual(proto.resolve_standup_from_0x09(0x08), (0, 0, 4))
        self.assertEqual(proto.resolve_standup_from_0x09(0x0D), (1, 0, 4))
        self.assertEqual(proto.resolve_standup_from_0x09(0x0F), (1, 1, 4))

        # RlFault 7 & 8
        self.assertIn("StandupTimeout", proto.rl_fault_name(7))
        self.assertIn("CanTxFailed", proto.rl_fault_name(8))

        # 0x0C / 0x0D detail_u32 decoding on ACK_ERR_SENSOR_OFFLINE
        ack_imu = proto.AckFrame(
            seq=1,
            cmd_id=proto.ACT_ARM_TELEOP,
            status=proto.ACK_ERR_SENSOR_OFFLINE,
            detail_u32=proto.ACK_DETAIL_IMU_OFFLINE,
        ).to_dict()
        self.assertIn("0x100", ack_imu["detail_message"])
        self.assertIn("IMU", ack_imu["detail_message"])

        ack_stop = proto.AckFrame(
            seq=2,
            cmd_id=proto.ACT_TIMED_RUN,
            status=proto.ACK_ERR_SENSOR_OFFLINE,
            detail_u32=proto.ACK_DETAIL_STOP_INCOMPLETE,
        ).to_dict()
        self.assertIn("0x200", ack_stop["detail_message"])
        self.assertIn("StopIncomplete", ack_stop["detail_message"])

        # OK ACK result summaries for 0x0F and 0x09
        ack_0f = proto.AckFrame(
            seq=3,
            cmd_id=proto.ACT_SET_STANDUP_MODE,
            status=proto.ACK_OK,
            result_i16=(3, 1, 0, 0),
        ).to_dict()
        self.assertIn("lqr_to_rl_full", ack_0f["detail_message"])
        self.assertIn("kFullVehicle", ack_0f["detail_message"])

        ack_09 = proto.AckFrame(
            seq=4,
            cmd_id=proto.ACT_SET_MODEL_AND_MIT,
            status=proto.ACK_OK,
            result_i16=(1, 1, 4, 0),
        ).to_dict()
        self.assertIn("PureTorque", ack_09["detail_message"])
        self.assertIn("legacy_direct", ack_09["detail_message"])

    def test_round1_ground_profiles_and_screening(self):
        self.assertEqual(len(proto.GROUND_PROFILES), 6)
        by_id = {p["id"]: p for p in proto.GROUND_PROFILES}
        self.assertEqual([p["id"] for p in proto.GROUND_PROFILES], ["p0", "p1", "p2", "p3", "p4", "p5"])
        self.assertEqual(by_id["p0"]["name"], "dry6")
        self.assertAlmostEqual(by_id["p1"]["torque_scale"], 0.35)
        self.assertAlmostEqual(by_id["p2"]["start_up_z"], 0.940)
        self.assertEqual(by_id["p3"]["duration_s"], 8)
        self.assertAlmostEqual(by_id["p4"]["wheel_limit_nm"], 4.1633)
        self.assertEqual(by_id["p5"]["standup_mode"], proto.STANDUP_MODE_LQR_HEADLESS)

        # Clean frame -> PASS overall (wpm_sag NA when offline)
        clean_tlm = proto.TelemetryFrame(
            loop_hz=500,
            infer_last_us=61,
            infer_max_us=85,
            roll_deg=2.0,
            pitch_deg=-3.5,
            q_hip_rad=(0.42, -0.22, 0.43, -0.23),
            max_motor_temp_c=38,
        )
        res_ok = proto.evaluate_screening(clean_tlm, wpm_status=None)
        self.assertEqual(res_ok["overall"], "PASS")
        self.assertEqual(res_ok["checks"]["wpm_sag"]["status"], "NA")

        # Warning band: infer=1600, q=0.785, sag=8.0%
        warn_tlm = proto.TelemetryFrame(
            loop_hz=500,
            infer_last_us=1600,
            infer_max_us=1650,
            roll_deg=1.0,
            pitch_deg=2.0,
            q_hip_rad=(0.785, -0.20, 0.78, -0.20),
            max_motor_temp_c=40,
        )
        res_warn = proto.evaluate_screening(warn_tlm, wpm_status={"max_sag_pct": 8.0})
        self.assertEqual(res_warn["overall"], "WARN")
        self.assertEqual(res_warn["checks"]["infer"]["status"], "WARN")
        self.assertEqual(res_warn["checks"]["hip_q"]["status"], "WARN")
        self.assertEqual(res_warn["checks"]["wpm_sag"]["status"], "WARN")

        # Hard failure: tilt 15 deg, sym 0.12 rad, temp 52 C, sag 11.2%
        fail_tlm = proto.TelemetryFrame(
            loop_hz=450,
            infer_last_us=2100,
            infer_max_us=2200,
            roll_deg=15.0,
            pitch_deg=1.0,
            q_hip_rad=(0.60, -0.57, 0.48, -0.20),
            max_motor_temp_c=52,
        )
        res_fail = proto.evaluate_screening(fail_tlm, wpm_status={"max_sag_pct": 11.2})
        self.assertEqual(res_fail["overall"], "FAIL")
        for key in ("loop", "infer", "tilt", "pair_diff", "lr_sym", "temp", "wpm_sag"):
            self.assertEqual(res_fail["checks"][key]["status"], "FAIL")

    def test_v63_constants_and_0x17_preflight_exact_wire_vectors(self):
        self.assertEqual(proto.ACT_ZERO_HIPS_FLOOR, 0x12)
        self.assertEqual(proto.ACT_READ_HIP_DIAG, 0x13)
        self.assertEqual(proto.ACT_ZERO_HIPS_MEASURED, 0x14)
        self.assertEqual(proto.ACT_CLEAR_HIP_ERROR, 0x15)
        self.assertEqual(proto.ACT_SET_IDLE_HIP_POLL, 0x16)
        self.assertEqual(proto.ACT_STAND_PREFLIGHT, 0x17)
        self.assertEqual(proto.STAND_PREFLIGHT_V1_P2, 0x5102)
        self.assertEqual(proto.ZERO_FLOOR_OP_CHECK, 0)
        self.assertEqual(proto.ZERO_FLOOR_OP_COMMIT, 1)
        self.assertEqual(proto.ZERO_FLOOR_OP_SHOW, 2)
        self.assertEqual(proto.FIRMWARE_SYNC_TAG, "v6.3 v5 · P4 · 0.8s 断连刹停")
        self.assertEqual(proto.ACK_DETAIL_HIP_ONLINE_HEALTHY, 0x1501)
        ack_1501 = proto.AckFrame(
            seq=80,
            cmd_id=proto.ACT_CLEAR_HIP_ERROR,
            status=proto.ACK_ERR_UNSUPPORTED,
            detail_u32=0x1501,
        ).to_dict()
        self.assertIn(
            "target hip is online and healthy; MCU refused MIT 0xFB clear",
            ack_1501["detail_message"],
        )
        self.assertIn("0x1501", ack_1501["detail_message"])
        self.assertIn("FDCAN1", proto.BUS_FDCAN1_SUMMARY)
        self.assertIn("FDCAN2", proto.BUS_FDCAN2_SUMMARY)

        # Exact C++/Kotlin cross-language byte vectors
        vec1 = proto.encode_stand_preflight(seq=0x2A, nonce=0x12345678)
        self.assertEqual(vec1.hex(), "a55a022a17017856341200000000000000000000000000000000a4fe")
        vec2 = proto.encode_stand_preflight(seq=0x2B, nonce=0xFFFEFFFF)
        self.assertEqual(vec2.hex(), "a55a022b1701fffffeff00000000000000000000000000000000c7b8")

        for bad_nonce in (0, -1, 0x100000000, True):
            with self.assertRaises(ValueError):
                proto.encode_stand_preflight(seq=1, nonce=bad_nonce)

        # 0x17 ACK decode + reserved_u32 roundtrip + unsigned config_version reconstruction
        raw_ok = proto.encode_ack(
            proto.AckFrame(
                seq=0x2B,
                cmd_id=proto.ACT_STAND_PREFLIGHT,
                status=proto.ACK_OK,
                result_i16=(0, proto.STAND_PREFLIGHT_V1_P2, -1, -32768),
                detail_u32=0xFFFEFFFF,
                reserved_u32=0,
            )
        )
        decoded_ok = proto.decode_ack(raw_ok)
        self.assertIsNotNone(decoded_ok)
        self.assertEqual(decoded_ok.reserved_u32, 0)
        parsed_ok = proto.parse_stand_preflight_ack(decoded_ok, expected_nonce=0xFFFEFFFF)
        self.assertTrue(parsed_ok["passed"])
        self.assertTrue(parsed_ok["schema_ok"])
        self.assertEqual(parsed_ok["config_version"], 0x8000FFFF)

        # Reject malformed reserved_u32 / wrong nonce / fault code 10 (START_FOLD)
        bad_rsv = proto.decode_ack(
            proto.encode_ack(
                proto.AckFrame(
                    seq=0x2B,
                    cmd_id=proto.ACT_STAND_PREFLIGHT,
                    status=proto.ACK_OK,
                    result_i16=(0, proto.STAND_PREFLIGHT_V1_P2, 1, 0),
                    detail_u32=0xFFFEFFFF,
                    reserved_u32=1,
                )
            )
        )
        parsed_bad_rsv = proto.parse_stand_preflight_ack(bad_rsv, expected_nonce=0xFFFEFFFF)
        self.assertFalse(parsed_bad_rsv["passed"])
        self.assertFalse(parsed_bad_rsv["schema_ok"])
        self.assertIsNone(parsed_bad_rsv["config_version"])

        bad_nonce_ack = proto.AckFrame(
            seq=0x2B,
            cmd_id=proto.ACT_STAND_PREFLIGHT,
            status=proto.ACK_OK,
            result_i16=(0, proto.STAND_PREFLIGHT_V1_P2, 1, 0),
            detail_u32=0x12345678,
            reserved_u32=0,
        )
        self.assertFalse(proto.parse_stand_preflight_ack(bad_nonce_ack, expected_nonce=0xFFFEFFFF)["passed"])

        fold_fault_ack = proto.AckFrame(
            seq=0x2C,
            cmd_id=proto.ACT_STAND_PREFLIGHT,
            status=proto.ACK_ERR_NOT_STATIONARY,
            result_i16=(10, proto.STAND_PREFLIGHT_V1_P2, 5, 2),
            detail_u32=0x01020304,
            reserved_u32=0,
        )
        parsed_fault = proto.parse_stand_preflight_ack(fold_fault_ack, expected_nonce=0x01020304)
        self.assertFalse(parsed_fault["passed"])
        self.assertTrue(parsed_fault["schema_ok"])
        self.assertEqual(parsed_fault["config_version"], 0x00020005)
        self.assertIn("START_FOLD", parsed_fault["fault_message"])
        self.assertIn("START_FOLD", fold_fault_ack.to_dict()["detail_message"])

    def test_v63_diag_and_measured_zero_encoders(self):
        # 0x14
        for op in range(4):
            raw = proto.encode_zero_hips_measured(seq=10 + op, op=op)
            dec = proto.decode_app_command(raw)
            self.assertEqual(dec["cmd_id"], proto.ACT_ZERO_HIPS_MEASURED)
            self.assertEqual(dec["arg_u8"], op)
            self.assertEqual(dec["arg_i16"], [0, 0, 0, 0])
            self.assertEqual(dec["arg_f32"], [0.0, 0.0, 0.0])
        with self.assertRaises(ValueError):
            proto.encode_zero_hips_measured(seq=1, op=4)

        # 0x13
        raw13 = proto.encode_read_hip_diag(seq=20, subcode=3)
        dec13 = proto.decode_app_command(raw13)
        self.assertEqual(dec13["cmd_id"], proto.ACT_READ_HIP_DIAG)
        self.assertEqual(dec13["arg_u8"], 3)
        self.assertEqual(dec13["arg_i16"], [0, 0, 0, 0])
        with self.assertRaises(ValueError):
            proto.encode_read_hip_diag(seq=20, subcode=256)

        # 0x15
        for idx in (0, 1, 2, 3, 0xFF):
            raw15 = proto.encode_clear_hip_error(seq=30, hip_index=idx)
            dec15 = proto.decode_app_command(raw15)
            self.assertEqual(dec15["cmd_id"], proto.ACT_CLEAR_HIP_ERROR)
            self.assertEqual(dec15["arg_u8"], idx)
            self.assertEqual(dec15["arg_i16"], [0, 0, 0, 0])
        with self.assertRaises(ValueError):
            proto.encode_clear_hip_error(seq=30, hip_index=4)

        # 0x16
        raw16 = proto.encode_set_idle_hip_poll(seq=40, mask=0x0F, duration_ms=5000, interval_ms=200)
        dec16 = proto.decode_app_command(raw16)
        self.assertEqual(dec16["cmd_id"], proto.ACT_SET_IDLE_HIP_POLL)
        self.assertEqual(dec16["arg_u8"], 0x0F)
        self.assertEqual(dec16["arg_i16"], [5000, 200, 0, 0])
        self.assertEqual(dec16["arg_f32"], [0.0, 0.0, 0.0])
        with self.assertRaises(ValueError):
            proto.encode_set_idle_hip_poll(seq=40, mask=0x10, duration_ms=1000, interval_ms=100)
        with self.assertRaises(ValueError):
            proto.encode_set_idle_hip_poll(seq=40, mask=0x01, duration_ms=40000, interval_ms=100)

    def test_vnext_0x05_cli_tx_0x18_0x19_0x25_and_0x12_retired(self):
        # Frame sizes & reserved blocks
        self.assertEqual(proto.MSG_CLI_TX_UP, 0x05)
        self.assertEqual(proto.SIZE_CLI_TX_UP, 64)
        self.assertEqual(proto.EXPECTED_FRAME_SIZES[proto.MSG_CLI_TX_UP], 64)
        self.assertEqual(proto.DEFAULT_PICO_CLI_TCP_PORT, 2323)
        self.assertEqual(proto.RESERVED_UPLINK_MSG_RANGE, (0x06, 0x07))
        self.assertEqual(proto.MSG_TELEMETRY_GIMBAL_RESERVED, 0x88)
        self.assertEqual(proto.MSG_PICO_DIAG_RESERVED, 0x89)
        self.assertEqual(proto.RESERVED_GIMBAL_CMD_RANGE, (0x30, 0x3F))

        # 0x12 retired
        self.assertIn(proto.ACT_ZERO_HIPS_FLOOR, proto.RETIRED_ACT_IDS)
        self.assertIn("已退役", proto.cmd_name(proto.ACT_ZERO_HIPS_FLOOR))
        self.assertIn("HZC1", proto.cmd_name(proto.ACT_ZERO_HIPS_FLOOR))

        # 0x05 CLI TX encode/decode + zero padding + seq wrapping
        raw_tx = proto.encode_cli_tx_chunk(seq=0xFE, payload=b"rl status\r\n")
        self.assertEqual(len(raw_tx), 64)
        self.assertEqual(raw_tx[2], proto.MSG_CLI_TX_UP)
        self.assertEqual(raw_tx[4], len(b"rl status\r\n"))
        self.assertEqual(raw_tx[5 + len(b"rl status\r\n") : 62], b"\x00" * (57 - len(b"rl status\r\n")))
        dec_tx = proto.decode_cli_tx_chunk(raw_tx)
        self.assertIsNotNone(dec_tx)
        self.assertEqual(dec_tx.seq, 0xFE)
        self.assertEqual(dec_tx.data, b"rl status\r\n")
        with self.assertRaises(ValueError):
            proto.encode_cli_tx_chunk(seq=1, payload=b"x" * 58)
        chunks = proto.encode_cli_tx_text("a" * 70, seq_start=255, append_newline=True)
        self.assertEqual(len(chunks), 2)
        self.assertEqual(chunks[0][0], 255)
        self.assertEqual(chunks[1][0], 0)
        self.assertEqual(
            proto.decode_cli_tx_chunk(chunks[0][1]).data + proto.decode_cli_tx_chunk(chunks[1][1]).data,
            b"a" * 70 + b"\r\n",
        )

        # 0x18 SET_SAFE_PROFILE: strict zero bytes [6..25] + ACK parser (raw limits)
        for pidx in range(6):
            raw18 = proto.encode_set_safe_profile(seq=50 + pidx, profile_idx=pidx)
            self.assertEqual(len(raw18), 28)
            self.assertEqual(raw18[4], 0x18)
            self.assertEqual(raw18[5], pidx)
            self.assertEqual(raw18[6:26], b"\x00" * 20)
        for bad_idx in (-1, 6, True):
            with self.assertRaises(ValueError):
                proto.encode_set_safe_profile(seq=1, profile_idx=bad_idx)
        ack18 = proto.AckFrame(
            seq=53,
            cmd_id=proto.ACT_SET_SAFE_PROFILE,
            status=proto.ACK_OK,
            result_i16=(3, 0, 1550, 380),
            detail_u32=0x20261218,
            reserved_u32=1400 | (2000 << 16),
        )
        p18 = proto.parse_safe_profile_ack(ack18)
        self.assertTrue(p18["ok"])
        self.assertEqual(p18["profile_id"], "p3")
        self.assertAlmostEqual(p18["hw_hip_limit_nm"], 15.5, places=2)
        self.assertAlmostEqual(p18["hw_wheel_limit_nm"], 3.8, places=2)
        self.assertEqual(p18["config_version"], 0x20261218)
        self.assertAlmostEqual(p18["start_tilt_deg"], 14.0, places=2)
        self.assertAlmostEqual(p18["run_tilt_deg"], 20.0, places=2)
        self.assertIn("profile=p3", ack18.to_dict()["detail_message"])

        # 0x19 SET_BUZZER_CFG: strict zero bytes + op 0..3 validation
        for op in (0, 1, 2):
            raw19 = proto.encode_set_buzzer_cfg(seq=60 + op, op=op)
            self.assertEqual(raw19[4], 0x19)
            self.assertEqual(raw19[5], op)
            self.assertEqual(raw19[6:26], b"\x00" * 20)
        with self.assertRaises(ValueError):
            proto.encode_set_buzzer_cfg(seq=60, op=1, tone_id=2)
        raw19t = proto.encode_set_buzzer_cfg(seq=63, op=3, tone_id=15)
        self.assertEqual(raw19t[5], 3)
        self.assertEqual(struct.unpack_from("<h", raw19t, 6)[0], 15)
        self.assertEqual(raw19t[8:26], b"\x00" * 18)
        for bad_op, bad_tone in ((4, 0), (-1, 0), (3, 16), (3, -1), (3, True)):
            with self.assertRaises(ValueError):
                proto.encode_set_buzzer_cfg(seq=63, op=bad_op, tone_id=bad_tone)
        ack19 = proto.AckFrame(seq=63, cmd_id=proto.ACT_SET_BUZZER_CFG, status=proto.ACK_OK, result_i16=(0, 1, 15, 1))
        p19 = proto.parse_buzzer_cfg_ack(ack19)
        self.assertTrue(p19["ok"])
        self.assertFalse(p19["muted"])
        self.assertTrue(p19["playing"])
        self.assertEqual(p19["last_tone_id"], 15)
        self.assertEqual(p19["tier_label"], "NPWM")
        self.assertIn("NPWM", ack19.to_dict()["detail_message"])

        # 0x25 PICO_GET_VERSION: bytes [5..25] strictly zero + capability flags
        raw25 = proto.encode_pico_get_version(seq=70)
        self.assertEqual(raw25[4], 0x25)
        self.assertEqual(raw25[5:26], b"\x00" * 21)
        caps = (
            proto.PICO_CAP_CLI_0X05
            | proto.PICO_CAP_PROFILE_0X18
            | proto.PICO_CAP_SWD_STAGE
            | proto.PICO_CAP_SELF_OTA
        )
        ack25 = proto.AckFrame(
            seq=70,
            cmd_id=proto.ACT_PICO_GET_VERSION,
            status=proto.ACK_OK,
            result_i16=(3, 3, 1, 2),
            detail_u32=0x0ABCDEF1,
            reserved_u32=caps,
        )
        p25 = proto.parse_pico_version_ack(ack25)
        self.assertTrue(p25["ok"])
        self.assertEqual(p25["version"], "3.3.1")
        self.assertEqual(p25["proto_ver"], 2)
        self.assertEqual(p25["git_short_hash"], "0abcdef1")
        self.assertEqual(p25["capabilities"], ["CLI_0x05", "PROFILE_0x18", "SWD_STAGE", "SELF_OTA"])
        self.assertIn("v3.3.1", ack25.to_dict()["detail_message"])

    def test_0x14_measured_zero_detail_and_sector7_reserved_bits(self):
        self.assertEqual(proto.ZERO_MEASURED_NS_HIP_MOVING, 1 << 0)
        self.assertEqual(proto.ZERO_MEASURED_NS_SAMPLE_SKEW, 1 << 1)
        self.assertEqual(proto.ZERO_MEASURED_NS_GYRO_MOVING, 1 << 2)
        self.assertEqual(proto.ZERO_MEASURED_NS_IMU_TILT_Z, 1 << 3)
        self.assertEqual(proto.ZERO_MEASURED_NS_IMU_TILT_XY, 1 << 4)
        self.assertEqual(proto.ZERO_MEASURED_OFFLINE_IMU, 0x10)
        self.assertEqual(proto.ZERO_MEASURED_RSV_FLASH_OK, 1 << 0)
        self.assertEqual(proto.ZERO_MEASURED_RSV_FLASH_ERR, 1 << 1)

        ack_ns = proto.AckFrame(
            seq=1,
            cmd_id=proto.ACT_ZERO_HIPS_MEASURED,
            status=proto.ACK_ERR_NOT_STATIONARY,
            detail_u32=0x1F,
        ).to_dict()
        for name in ("hip_moving", "sample_skew", "gyro_moving", "imu_tilt_z", "imu_tilt_xy"):
            self.assertIn(name, ack_ns["detail_message"])

        ack_off = proto.AckFrame(
            seq=2,
            cmd_id=proto.ACT_ZERO_HIPS_MEASURED,
            status=proto.ACK_ERR_SENSOR_OFFLINE,
            detail_u32=0x11,
        ).to_dict()
        self.assertIn("0x11", ack_off["detail_message"])
        self.assertIn("LF", ack_off["detail_message"])
        self.assertIn("IMU", ack_off["detail_message"])

        ack_ok_s7 = proto.AckFrame(
            seq=3,
            cmd_id=proto.ACT_ZERO_HIPS_MEASURED,
            status=proto.ACK_OK,
            result_i16=(724, 1188, 724, 1188),
            reserved_u32=proto.ZERO_MEASURED_RSV_FLASH_OK,
        ).to_dict()
        self.assertIn("724/1188/724/1188 mrad", ack_ok_s7["detail_message"])
        self.assertIn("Sector 7 Flash persisted OK", ack_ok_s7["detail_message"])

        ack_ok_err = proto.AckFrame(
            seq=4,
            cmd_id=proto.ACT_ZERO_HIPS_MEASURED,
            status=proto.ACK_OK,
            result_i16=(724, 1188, 724, 1188),
            reserved_u32=proto.ZERO_MEASURED_RSV_FLASH_ERR,
        ).to_dict()
        self.assertIn("Sector 7 Flash write error (RAM updated)", ack_ok_err["detail_message"])

    def test_v401_0x1a_precrouch_cfg_and_stage0_3state_gates(self):
        from mc02_console import VERSION

        self.assertEqual(VERSION, "4.3.3")
        self.assertEqual(proto.ACT_SET_PRECROUCH_CFG, 0x1A)
        self.assertEqual(proto.LAUNCH_DURATION_PRESETS_S, (6, 8, 10))
        self.assertEqual(proto.BATTERY_RECOMMENDED_MIN_V, 23.0)
        self.assertEqual(sorted(proto.STAGE0_DEFAULT_ENABLED_PROFILES), [0, 2, 3, 4, 5])

        # op=0 query and op=1 disable must keep bytes [6..25] strictly zero
        for op in (proto.PRECROUCH_OP_QUERY, proto.PRECROUCH_OP_DISABLE):
            raw = proto.encode_set_precrouch_cfg(seq=10 + op, op=op)
            self.assertEqual(len(raw), 28)
            self.assertEqual(raw[4], 0x1A)
            self.assertEqual(raw[5], op)
            self.assertEqual(raw[6:26], b"\x00" * 20)
            with self.assertRaises(ValueError):
                proto.encode_set_precrouch_cfg(seq=10, op=op, ramp_ms=1000)

        # op=2 defaults/custom/partial zeros + strictly zero arg_f32 bytes [14..25]
        raw_en = proto.encode_set_precrouch_cfg(
            seq=12, op=proto.PRECROUCH_OP_ENABLE, ramp_ms=1200, max_tau_cnm=1400, ff_scale_pct=40, timeout_ms=3000
        )
        self.assertEqual(raw_en[4], 0x1A)
        self.assertEqual(raw_en[5], 2)
        self.assertEqual(struct.unpack_from("<4h", raw_en, 6), (1200, 1400, 40, 3000))
        self.assertEqual(raw_en[14:26], b"\x00" * 12)

        raw_keep = proto.encode_set_precrouch_cfg(seq=13, op=2, ramp_ms=0, max_tau_cnm=0, ff_scale_pct=0, timeout_ms=0)
        self.assertEqual(struct.unpack_from("<4h", raw_keep, 6), (0, 0, 0, 0))
        self.assertEqual(raw_keep[14:26], b"\x00" * 12)

        for bad_kwargs in (
            {"op": 3},
            {"op": -1},
            {"op": True},
            {"op": 2, "ramp_ms": 499},
            {"op": 2, "ramp_ms": 2501},
            {"op": 2, "max_tau_cnm": 599},
            {"op": 2, "max_tau_cnm": 1801},
            {"op": 2, "ff_scale_pct": -1},
            {"op": 2, "ff_scale_pct": 101},
            {"op": 2, "timeout_ms": 1499},
            {"op": 2, "timeout_ms": 4001},
            {"op": 2, "ramp_ms": True},
        ):
            with self.assertRaises(ValueError):
                proto.encode_set_precrouch_cfg(seq=1, **bad_kwargs)

        # ACK_OK ON / OFF decoding
        ack_on = proto.AckFrame(
            seq=12,
            cmd_id=proto.ACT_SET_PRECROUCH_CFG,
            status=proto.ACK_OK,
            result_i16=(1200, 1400, 40, 3000),
            detail_u32=0x20261229,
            reserved_u32=1,
        )
        p_on = proto.parse_precrouch_cfg_ack(ack_on)
        self.assertTrue(p_on["ok"])
        self.assertTrue(p_on["supported"])
        self.assertTrue(p_on["enabled"])
        self.assertAlmostEqual(p_on["max_tau_nm"], 14.0, places=2)
        self.assertEqual(p_on["config_version"], 0x20261229)
        self.assertIn("Stage-0=ON", ack_on.to_dict()["detail_message"])

        ack_off = proto.AckFrame(
            seq=13,
            cmd_id=proto.ACT_SET_PRECROUCH_CFG,
            status=proto.ACK_OK,
            result_i16=(1000, 1200, 35, 2500),
            detail_u32=0x20261229,
            reserved_u32=0,
        )
        p_off = proto.parse_precrouch_cfg_ack(ack_off)
        self.assertTrue(p_off["ok"])
        self.assertFalse(p_off["enabled"])
        self.assertIn("Stage-0=OFF", ack_off.to_dict()["detail_message"])

        # Graceful fallback on ACK_ERR_UNSUPPORTED (5)
        ack_unsup = proto.AckFrame(
            seq=14,
            cmd_id=proto.ACT_SET_PRECROUCH_CFG,
            status=proto.ACK_ERR_UNSUPPORTED,
        )
        p_unsup = proto.parse_precrouch_cfg_ack(ack_unsup)
        self.assertFalse(p_unsup["ok"])
        self.assertFalse(p_unsup["supported"])
        self.assertIsNone(p_unsup["enabled"])
        self.assertEqual(p_unsup["message"], "固件默认随档位自动启用（P0/P2–P5 开启，P1 关闭）")
        self.assertEqual(ack_unsup.to_dict()["detail_message"], "固件默认随档位自动启用（P0/P2–P5 开启，P1 关闭）")

        # 3-state readiness classification
        r_wait = proto.classify_stage0_readiness(None, stage0_active=True, profile_idx=2)
        self.assertEqual(r_wait["state"], "waiting")
        self.assertFalse(r_wait["ready"])

        # State 1: crouched pose skips Stage-0
        crouch_tlm = proto.TelemetryFrame(
            q_hip_rad=(-0.37, 0.56, -0.37, 0.56),
            up_in_body=(0.0, 0.0, 0.98),
        )
        r_s1 = proto.classify_stage0_readiness(crouch_tlm, stage0_active=True, profile_idx=2)
        self.assertEqual(r_s1["state"], "crouch_direct")
        self.assertEqual(r_s1["state_num"], 1)
        self.assertTrue(r_s1["ready"])
        self.assertEqual(r_s1["label"], "已满足蹲姿（将跳过 Stage-0 直起）")

        # State 2: vertical-shin flat-floor unpropped pose (up_z=0.85 <=35 deg) accepted with Stage-0 ON
        vert_tlm = proto.TelemetryFrame(
            q_hip_rad=(0.724, 1.188, 0.724, 1.188),
            up_in_body=(0.526, 0.0, 0.85),
        )
        r_s2_vert = proto.classify_stage0_readiness(vert_tlm, stage0_active=True, profile_idx=2)
        self.assertEqual(r_s2_vert["state"], "stage0_ready")
        self.assertEqual(r_s2_vert["state_num"], 2)
        self.assertTrue(r_s2_vert["ready"])
        self.assertEqual(r_s2_vert["label"], "平地自动进蹲姿就绪（Stage-0 -> RL）")

        # Wide pair_diff (-1.25 rad between -1.28 and -1.16) accepted with Stage-0 ON, rejected with Stage-0 OFF
        wide_diff_tlm = proto.TelemetryFrame(
            q_hip_rad=(-0.625, 0.625, -0.625, 0.625),
            up_in_body=(0.0, 0.0, 0.98),
        )
        self.assertEqual(proto.classify_stage0_readiness(wide_diff_tlm, stage0_active=True, profile_idx=2)["state"], "stage0_ready")
        r_p1_wide = proto.classify_stage0_readiness(wide_diff_tlm, stage0_active=False, profile_idx=1)
        self.assertEqual(r_p1_wide["state"], "blocked")
        self.assertIn("diff_l", r_p1_wide["violating_axes"])
        self.assertIn("diff_r", r_p1_wide["violating_axes"])

        # P1 / Stage-0 OFF rejects vertical-shin (q and tilt) and up_z=0.95 (tilt)
        r_p1_vert = proto.classify_stage0_readiness(vert_tlm, stage0_active=False, profile_idx=1)
        self.assertEqual(r_p1_vert["state"], "blocked")
        self.assertIn("q", r_p1_vert["violating_axes"])
        self.assertIn("tilt", r_p1_vert["violating_axes"])

        r_p1_tilt = proto.classify_stage0_readiness(
            proto.TelemetryFrame(q_hip_rad=(0.1, 0.1, 0.1, 0.1), up_in_body=(0.0, 0.0, 0.95)),
            stage0_active=False,
            profile_idx=1,
        )
        self.assertEqual(r_p1_tilt["state"], "blocked")
        self.assertIn("tilt", r_p1_tilt["violating_axes"])

        # Stage-0 ON hard limits: |q|=1.31, pair_diff=-1.29, up_z=0.81
        r_bad_q = proto.classify_stage0_readiness(
            proto.TelemetryFrame(q_hip_rad=(1.31, 0.40, 0.40, 0.40), up_in_body=(0.0, 0.0, 0.98)),
            stage0_active=True,
            profile_idx=3,
        )
        self.assertEqual(r_bad_q["state"], "blocked")
        self.assertIn("q", r_bad_q["violating_axes"])

        r_bad_diff = proto.classify_stage0_readiness(
            proto.TelemetryFrame(q_hip_rad=(-0.645, 0.645, 0.0, 0.0), up_in_body=(0.0, 0.0, 0.98)),
            stage0_active=True,
            profile_idx=3,
        )
        self.assertEqual(r_bad_diff["state"], "blocked")
        self.assertIn("diff_l", r_bad_diff["violating_axes"])

        r_bad_tilt = proto.classify_stage0_readiness(
            proto.TelemetryFrame(q_hip_rad=(0.2, 0.2, 0.2, 0.2), up_in_body=(0.0, 0.0, 0.81)),
            stage0_active=True,
            profile_idx=3,
        )
        self.assertEqual(r_bad_tilt["state"], "blocked")
        self.assertIn("tilt", r_bad_tilt["violating_axes"])

    def test_v410_profiles_0x18ff_0x1f_0x1b_and_live_gate_override(self):
        # 1. Corrected Run 18+ P0..P5 profiles, tilt gates, timeout & primary P4 default
        self.assertIs(proto.GROUND_SAFE_PROFILES, proto.GROUND_PROFILES)
        self.assertEqual(proto.PRIMARY_DEFAULT_PROFILE_IDX, 4)
        self.assertEqual(proto.DEFAULT_LAUNCH_DURATION_MS, 8000)
        by_id = {p["id"]: p for p in proto.GROUND_SAFE_PROFILES}
        self.assertEqual(by_id["p0"]["label"], "P0 零力干跑自检 (6s)")
        self.assertEqual(by_id["p1"]["label"], "P1 弱力通信探测 (6s/无Stage-0)")
        self.assertFalse(by_id["p1"]["stage0_default"])
        self.assertEqual(by_id["p2"]["label"], "P2 保守低矩试站 (6s)")
        self.assertAlmostEqual(by_id["p2"]["start_tilt_deg"], 20.0)
        self.assertAlmostEqual(by_id["p2"]["run_tilt_deg"], 36.9)
        self.assertEqual(by_id["p3"]["label"], "P3 标准平地起身 (8s)")
        self.assertAlmostEqual(by_id["p3"]["start_tilt_deg"], 25.0)
        self.assertAlmostEqual(by_id["p3"]["run_tilt_deg"], 40.0)
        self.assertEqual(by_id["p4"]["label"], "P4 全力平地自主起身 (8s·主力)")
        self.assertTrue(by_id["p4"]["primary"])
        self.assertAlmostEqual(by_id["p4"]["start_tilt_deg"], 40.0)
        self.assertAlmostEqual(by_id["p4"]["start_up_z"], 0.766)
        self.assertAlmostEqual(by_id["p4"]["run_tilt_deg"], 50.0)
        self.assertAlmostEqual(by_id["p4"]["run_up_z"], 0.643)
        self.assertAlmostEqual(by_id["p4"]["timeout_s"], 4.0)
        self.assertEqual(by_id["p5"]["label"], "P5 LQR->RL 备用起身 (8s)")
        self.assertAlmostEqual(by_id["p5"]["start_tilt_deg"], 40.0)
        self.assertAlmostEqual(by_id["p5"]["run_tilt_deg"], 50.0)

        # Updated 0x1A defaults
        self.assertEqual(
            (
                proto.PRECROUCH_RAMP_MS_DEFAULT,
                proto.PRECROUCH_MAX_TAU_CNM_DEFAULT,
                proto.PRECROUCH_FF_SCALE_PCT_DEFAULT,
                proto.PRECROUCH_TIMEOUT_MS_DEFAULT,
            ),
            (1200, 1400, 45, 3000),
        )

        # 2. 0x18(0xFF) read-only query, custom=-1 ACK, and live 40 deg gate override
        raw_q18 = proto.encode_query_safe_profile(seq=7)
        self.assertEqual(raw_q18[4], 0x18)
        self.assertEqual(raw_q18[5], 0xFF)
        self.assertEqual(raw_q18[6:26], b"\x00" * 20)

        ack_p4 = proto.AckFrame(
            seq=7,
            cmd_id=proto.ACT_SET_SAFE_PROFILE,
            status=proto.ACK_OK,
            result_i16=(4, 0, 1800, 416),
            detail_u32=0x20261230,
            reserved_u32=4000 | (5000 << 16),
        )
        p4_parsed = proto.parse_safe_profile_ack(ack_p4)
        self.assertTrue(p4_parsed["ok"])
        self.assertEqual(p4_parsed["profile_id"], "p4")
        self.assertAlmostEqual(p4_parsed["start_up_z"], 0.766, places=3)
        self.assertAlmostEqual(p4_parsed["run_up_z"], 0.6428, places=3)

        ack_custom = proto.AckFrame(
            seq=8,
            cmd_id=proto.ACT_SET_SAFE_PROFILE,
            status=proto.ACK_OK,
            result_i16=(-1, 0, 1600, 390),
            detail_u32=0x20261230,
            reserved_u32=3800 | (4800 << 16),
        )
        custom_parsed = proto.parse_safe_profile_ack(ack_custom)
        self.assertEqual(custom_parsed["profile_id"], "custom")
        self.assertTrue(custom_parsed["is_custom"])
        self.assertIn("profile=custom", ack_custom.to_dict()["detail_message"])

        # up_z=0.79 (~37.8 deg) fails fallback 35 deg gate, passes live P4 40 deg gate; up_z=0.75 fails both
        tlm_38 = proto.TelemetryFrame(q_hip_rad=(0.2, 0.2, 0.2, 0.2), up_in_body=(0.613, 0.0, 0.79))
        self.assertEqual(
            proto.classify_stage0_readiness(tlm_38, stage0_active=True, profile_idx=4, live_profile=None)["state"],
            "blocked",
        )
        r_live_ok = proto.classify_stage0_readiness(tlm_38, stage0_active=True, profile_idx=4, live_profile=p4_parsed)
        self.assertEqual(r_live_ok["state"], "stage0_ready")
        self.assertEqual(r_live_ok["limits"]["source"], "live_0x18")
        self.assertEqual(
            proto.classify_stage0_readiness(
                proto.TelemetryFrame(q_hip_rad=(0.2, 0.2, 0.2, 0.2), up_in_body=(0.661, 0.0, 0.75)),
                stage0_active=True,
                profile_idx=4,
                live_profile=p4_parsed,
            )["state"],
            "blocked",
        )

        # 3. 0x1F hip comp query/write/validation/ACK
        raw_q1f = proto.encode_query_hip_comp(seq=11, hip_idx=2)
        self.assertEqual(raw_q1f[4], 0x1F)
        self.assertEqual(raw_q1f[5], 2)
        self.assertEqual(raw_q1f[6:26], b"\x00" * 20)
        raw_w1f = proto.encode_hip_comp(seq=12, hip_idx=2, kp_scale_pct=180, ff_scale_pct=130, coulomb_cnm=240, max_tau_cnm=3000)
        self.assertEqual(struct.unpack_from("<4h", raw_w1f, 6), (180, 130, 240, 3000))
        self.assertEqual(raw_w1f[14:26], b"\x00" * 12)
        for bad in (
            {"hip_idx": 4},
            {"hip_idx": -1},
            {"hip_idx": 2, "kp_scale_pct": 49, "ff_scale_pct": 100, "coulomb_cnm": 0, "max_tau_cnm": 1800},
            {"hip_idx": 2, "kp_scale_pct": 100, "ff_scale_pct": 301, "coulomb_cnm": 0, "max_tau_cnm": 1800},
            {"hip_idx": 2, "kp_scale_pct": 100, "ff_scale_pct": 100, "coulomb_cnm": 601, "max_tau_cnm": 1800},
            {"hip_idx": 2, "kp_scale_pct": 100, "ff_scale_pct": 100, "coulomb_cnm": 0, "max_tau_cnm": 3001},
        ):
            with self.assertRaises(ValueError):
                proto.encode_hip_comp(seq=1, **bad)
        ack_1f = proto.AckFrame(
            seq=12, cmd_id=proto.ACT_SET_HIP_COMP, status=proto.ACK_OK,
            result_i16=(180, 130, 240, 3000), detail_u32=0x20261230, reserved_u32=2,
        )
        hc = proto.parse_hip_comp_ack(ack_1f)
        self.assertTrue(hc["ok"])
        self.assertEqual(hc["hip_code"], "RF")
        self.assertEqual(hc["max_tau_cnm"], 3000)
        self.assertIn("RF(2)", ack_1f.to_dict()["detail_message"])

        # 4. 0x1B wheel tune query/reset/apply/sentinels/fir 0..49 reject/unsupported fallback
        for op in (0, 1):
            raw_1b = proto.encode_set_wheel_tune_cfg(seq=20 + op, op=op)
            self.assertEqual(raw_1b[4], 0x1B)
            self.assertEqual(raw_1b[5], op)
            self.assertEqual(raw_1b[6:26], b"\x00" * 20)
            with self.assertRaises(ValueError):
                proto.encode_set_wheel_tune_cfg(seq=20, op=op, wheel_gain_pct=15)

        raw_1b_sent = proto.encode_set_wheel_tune_cfg(
            seq=22, op=2, wheel_gain_pct=-1, dqw_obs_scale_pct=0, fir_alpha_pct=-1, pitch_bias_cdeg=-32768
        )
        self.assertEqual(struct.unpack_from("<4h", raw_1b_sent, 6), (-1, 0, -1, -32768))
        self.assertEqual(raw_1b_sent[14:26], b"\x00" * 12)
        for bad_kw in (
            {"op": 2, "wheel_gain_pct": -2, "dqw_obs_scale_pct": -1, "fir_alpha_pct": -1, "pitch_bias_cdeg": -32768},
            {"op": 2, "wheel_gain_pct": 51, "dqw_obs_scale_pct": -1, "fir_alpha_pct": -1, "pitch_bias_cdeg": -32768},
            {"op": 2, "wheel_gain_pct": -1, "dqw_obs_scale_pct": 49, "fir_alpha_pct": -1, "pitch_bias_cdeg": -32768},
            {"op": 2, "wheel_gain_pct": -1, "dqw_obs_scale_pct": 101, "fir_alpha_pct": -1, "pitch_bias_cdeg": -32768},
            {"op": 2, "wheel_gain_pct": -1, "dqw_obs_scale_pct": -1, "fir_alpha_pct": 0, "pitch_bias_cdeg": -32768},
            {"op": 2, "wheel_gain_pct": -1, "dqw_obs_scale_pct": -1, "fir_alpha_pct": 49, "pitch_bias_cdeg": -32768},
            {"op": 2, "wheel_gain_pct": -1, "dqw_obs_scale_pct": -1, "fir_alpha_pct": 101, "pitch_bias_cdeg": -32768},
            {"op": 2, "wheel_gain_pct": -1, "dqw_obs_scale_pct": -1, "fir_alpha_pct": -1, "pitch_bias_cdeg": -301},
            {"op": 2, "wheel_gain_pct": -1, "dqw_obs_scale_pct": -1, "fir_alpha_pct": -1, "pitch_bias_cdeg": 301},
        ):
            with self.assertRaises(ValueError):
                proto.encode_set_wheel_tune_cfg(seq=1, **bad_kw)

        ack_1b = proto.AckFrame(
            seq=23, cmd_id=proto.ACT_SET_WHEEL_TUNE_CFG, status=proto.ACK_OK,
            result_i16=(22, 85, 70, -40), detail_u32=0x20261230, reserved_u32=1,
        )
        wt = proto.parse_wheel_tune_ack(ack_1b)
        self.assertTrue(wt["ok"])
        self.assertTrue(wt["modified"])
        self.assertAlmostEqual(wt["pitch_bias_deg"], -0.4, places=2)
        self.assertIn("MOD", ack_1b.to_dict()["detail_message"])

        ack_1b_unsup = proto.AckFrame(seq=24, cmd_id=proto.ACT_SET_WHEEL_TUNE_CFG, status=proto.ACK_ERR_UNSUPPORTED)
        wt_u = proto.parse_wheel_tune_ack(ack_1b_unsup)
        self.assertFalse(wt_u["ok"])
        self.assertFalse(wt_u["supported"])
        self.assertEqual(wt_u["message"], "固件使用内置轮控参数（暂未启用 0x1B 在线调参）")
        self.assertEqual(ack_1b_unsup.to_dict()["detail_message"], "固件使用内置轮控参数（暂未启用 0x1B 在线调参）")

    def test_v420_0x02_0x07_wrap_detector_fault5_and_boot3(self):
        import math

        # 1. Re-enabled 0x02 & 0x07; 0x03..0x06, 0x08 remain deprecated; 0x12 remains retired
        self.assertNotIn(proto.ACT_PING_SENSORS, proto.DEPRECATED_ACT_IDS)
        self.assertNotIn(proto.ACT_SET_HIP_ZERO_CUSTOM, proto.DEPRECATED_ACT_IDS)
        for dep_id in (0x03, 0x04, 0x05, 0x06, 0x08):
            self.assertIn(dep_id, proto.DEPRECATED_ACT_IDS)
        self.assertIn(proto.ACT_ZERO_HIPS_FLOOR, proto.RETIRED_ACT_IDS)

        # v4.1 verified 0x1B defaults
        self.assertEqual(
            (
                proto.WHEEL_TUNE_GAIN_DEFAULT,
                proto.WHEEL_TUNE_DQW_DEFAULT,
                proto.WHEEL_TUNE_FIR_DEFAULT,
                proto.WHEEL_TUNE_PITCH_BIAS_DEFAULT,
            ),
            (0, 100, 100, 0),
        )
        self.assertEqual(proto.FIRMWARE_SYNC_TAG, "v6.3 v5 · P4 · 0.8s 断连刹停")

        # 2. 0x02 & 0x07 encoding / validation / ACK parsing (incl. Sector 7 Flash status)
        raw02 = proto.encode_ping_sensors(seq=5)
        self.assertEqual(len(raw02), 28)
        self.assertEqual(raw02[4], 0x02)
        self.assertEqual(raw02[5:26], b"\x00" * 21)
        ack02 = proto.AckFrame(
            seq=5,
            cmd_id=proto.ACT_PING_SENSORS,
            status=proto.ACK_OK,
            result_i16=(168, -1987, -168, -104),
            detail_u32=0x3F,
        )
        p02 = proto.parse_ping_sensors_ack(ack02)
        self.assertTrue(p02["ok"])
        self.assertEqual(p02["offsets_mrad"], [168, -1987, -168, -104])
        self.assertEqual(p02["motor_online_mask"], 0x3F)
        self.assertIn("168/-1987/-168/-104 mrad", ack02.to_dict()["detail_message"])

        raw07 = proto.encode_hip_zero_custom(seq=6, offsets_mrad=[168, -1987, -168, 594])
        self.assertEqual(len(raw07), 28)
        self.assertEqual(raw07[4], 0x07)
        self.assertEqual(raw07[5], 0)
        self.assertEqual(struct.unpack_from("<4h", raw07, 6), (168, -1987, -168, 594))
        self.assertEqual(raw07[14:26], b"\x00" * 12)
        for bad_offsets in (
            [0, 0, 0],
            [12501, 0, 0, 0],
            [0, -12501, 0, 0],
            [True, 0, 0, 0],
            [1.5, 0, 0, 0],
        ):
            with self.assertRaises(ValueError):
                proto.encode_hip_zero_custom(seq=6, offsets_mrad=bad_offsets)

        for rsv, exp_status, exp_text in (
            (1, "persisted", "Sector 7 Flash persisted OK"),
            (2, "flash_error", "Sector 7 Flash write error (RAM updated)"),
            (0, "ram_only", "legacy RAM-only"),
        ):
            ack07 = proto.AckFrame(
                seq=6,
                cmd_id=proto.ACT_SET_HIP_ZERO_CUSTOM,
                status=proto.ACK_OK,
                result_i16=(168, -1987, -168, 594),
                detail_u32=0x20261231,
                reserved_u32=rsv,
            )
            p07 = proto.parse_hip_zero_custom_ack(ack07)
            self.assertTrue(p07["ok"])
            self.assertEqual(p07["flash_status"], exp_status)
            self.assertIn(exp_text, ack07.to_dict()["detail_message"])

        # 3. Exact 9:1 wrap delta math for all 4 hip signs & +/-1, +/-2 turns
        self.assertAlmostEqual(proto.ONE_ROTOR_TURN_RAD, 2.0 * math.pi / 9.0, places=9)
        self.assertEqual(proto.hip_wrap_delta_offset_mrad(0, 1), -698)   # LF m=+1 (-1 turn) -> -698
        self.assertEqual(proto.hip_wrap_delta_offset_mrad(0, -1), 698)   # LF m=-1 (+1 turn) -> +698
        self.assertEqual(proto.hip_wrap_delta_offset_mrad(1, 2), -1396)  # LR m=+2 (-2 turns) -> -1396
        self.assertEqual(proto.hip_wrap_delta_offset_mrad(2, -2), -1396) # RF m=-2 (+2 turns) -> -1396
        self.assertEqual(proto.hip_wrap_delta_offset_mrad(3, 1), 698)    # RR m=+1 (-1 turn) -> +698
        self.assertEqual(proto.hip_wrap_delta_offset_mrad(3, -1), -698)  # RR m=-1 (+1 turn) -> -698

        base_flags = (
            proto.TLM_STATUS_IMU_ONLINE
            | proto.TLM_STATUS_HIPS_ONLINE
            | proto.TLM_STATUS_WHEELS_ONLINE
        )
        turn = proto.ONE_ROTOR_TURN_RAD

        # Live RR wrap case: RR +1.854 vs LR +1.156 (offset -104 -> +594 mrad)
        def _mk_tlm(q_hip, *, known_off=None, gyro=(0.01, 0.0, 0.0), flags=base_flags, mask=0x3F, rl_mode=0, rl_fault=0, up_z=0.98):
            offs = known_off or [168, -1987, -168, -104]
            p_raw = tuple(offs[i] / 1000.0 + proto.HIP_SIGNS[i] * q_hip[i] for i in range(4))
            return proto.TelemetryFrame(
                status_flags=flags,
                motor_online_mask=mask,
                rl_mode=rl_mode,
                rl_fault=rl_fault,
                q_hip_rad=tuple(q_hip),
                p_hip_raw_rad=p_raw,
                gyro_rad_s=gyro,
                up_in_body=(0.0, 0.0, up_z),
            )

        res_rr = proto.detect_hip_wrap(
            _mk_tlm((0.724, 1.156, 0.724, 1.854), known_off=[168, -1987, -168, -104]),
            connected=True,
            fresh=True,
            known_offsets_mrad=[168, -1987, -168, -104],
        )
        self.assertTrue(res_rr["detected"])
        self.assertEqual(res_rr["pass_num"], 1)
        a_rr = res_rr["adjustments"][0]
        self.assertEqual(a_rr["hip_idx"], 3)
        self.assertEqual(a_rr["remove_turns_m"], 1)
        self.assertEqual(a_rr["delta_q_turns"], -1)
        self.assertEqual(a_rr["delta_offset_mrad"], 698)
        self.assertEqual(a_rr["estimated_offset_mrad"], 594)
        self.assertIn("RR +1.854 -> +1.156 rad (-1 圈)", res_rr["summary"])
        self.assertEqual(res_rr["confirm_prompt"], "仅在未动车/物理姿态与对侧对称时使用")

        # Single-hip wrap on LF (+1 turn needed), LR (-2 turns needed), RF (+2 turns needed)
        res_lf = proto.detect_hip_wrap(_mk_tlm((0.724 - turn, 0.40, 0.724, 0.40)))
        self.assertTrue(res_lf["detected"])
        self.assertEqual((res_lf["adjustments"][0]["hip_idx"], res_lf["adjustments"][0]["remove_turns_m"]), (0, -1))
        self.assertEqual(res_lf["adjustments"][0]["delta_offset_mrad"], 698)

        res_lr2 = proto.detect_hip_wrap(_mk_tlm((0.40, 0.20 + 2 * turn, 0.40, 0.20)))
        self.assertTrue(res_lr2["detected"])
        self.assertEqual((res_lr2["adjustments"][0]["hip_idx"], res_lr2["adjustments"][0]["remove_turns_m"]), (1, 2))
        self.assertEqual(res_lr2["adjustments"][0]["delta_offset_mrad"], -1396)

        res_rf2 = proto.detect_hip_wrap(_mk_tlm((0.724, 1.156, 0.724 - 2 * turn, 1.156)))
        self.assertTrue(res_rf2["detected"])
        self.assertEqual((res_rf2["adjustments"][0]["hip_idx"], res_rf2["adjustments"][0]["remove_turns_m"]), (2, -2))
        self.assertEqual(res_rf2["adjustments"][0]["delta_offset_mrad"], -1396)

        # Pass 2 dual-hip wrap on distinct mirror pairs (LF + RR both >= 1.30 rad)
        res_dual = proto.detect_hip_wrap(_mk_tlm((0.724 + turn, 1.156, 0.724, 1.156 + turn)))
        self.assertTrue(res_dual["detected"])
        self.assertEqual(res_dual["pass_num"], 2)
        self.assertEqual([(a["hip_idx"], a["remove_turns_m"]) for a in res_dual["adjustments"]], [(0, 1), (3, 1)])

        # False-positive rejections
        self.assertFalse(proto.detect_hip_wrap(_mk_tlm((0.40, 0.20, 0.75, 0.20)))["detected"])  # real 0.35 rad asym
        self.assertFalse(proto.detect_hip_wrap(_mk_tlm((0.40, 0.20, 1.38, 0.20)))["detected"])  # 0.98 rad non-wrap
        self.assertFalse(proto.detect_hip_wrap(_mk_tlm((0.724, 1.156, 0.724, 1.854), gyro=(0.20, 0.0, 0.0)))["detected"])
        self.assertFalse(proto.detect_hip_wrap(_mk_tlm((0.724, 1.156, 0.724, 1.854), flags=base_flags | proto.TLM_STATUS_ARMED))["detected"])
        self.assertFalse(proto.detect_hip_wrap(_mk_tlm((0.724, 1.156, 0.724, 1.854), rl_mode=2))["detected"])
        self.assertFalse(proto.detect_hip_wrap(_mk_tlm((0.724, 1.156, 0.724, 1.854), mask=0x3E))["detected"])
        self.assertFalse(proto.detect_hip_wrap(_mk_tlm((0.724, 1.156, 0.724, 1.854)), fresh=False)["detected"])
        self.assertFalse(proto.detect_hip_wrap(_mk_tlm((0.724, 1.156, 0.724, 1.854)), connected=False)["detected"])
        self.assertFalse(
            proto.detect_hip_wrap(
                _mk_tlm((0.724, 1.156, 0.724, 1.854), known_off=[0, 0, 0, 12200]),
                known_offsets_mrad=[0, 0, 0, 12200],
            )["detected"]
        )

        # 4. Historical latched rl_fault==5 non-blocking readiness rule
        tlm_f5_ok = _mk_tlm((0.40, 0.20, 0.40, 0.20), rl_mode=0, rl_fault=5, up_z=0.98)
        r_f5_ok = proto.classify_stage0_readiness(tlm_f5_ok, stage0_active=True, profile_idx=4)
        self.assertTrue(r_f5_ok["ready"])
        self.assertTrue(r_f5_ok["historical_fault5_cleared"])
        self.assertFalse(r_f5_ok["fault_blocked"])
        self.assertEqual(r_f5_ok["fault_notice"], "上次锁存故障: 超限 (已修正，可直接进遥控)")

        # Still blocks rl_mode==3, non-5 fault, offline motor, or out-of-range live pose
        r_m3 = proto.classify_stage0_readiness(_mk_tlm((0.40, 0.20, 0.40, 0.20), rl_mode=3, rl_fault=5), stage0_active=True, profile_idx=4)
        self.assertFalse(r_m3["ready"])
        self.assertTrue(r_m3["fault_blocked"])

        r_f4 = proto.classify_stage0_readiness(_mk_tlm((0.40, 0.20, 0.40, 0.20), rl_mode=0, rl_fault=4), stage0_active=True, profile_idx=4)
        self.assertFalse(r_f4["ready"])
        self.assertTrue(r_f4["fault_blocked"])

        r_off = proto.classify_stage0_readiness(_mk_tlm((0.40, 0.20, 0.40, 0.20), rl_mode=0, rl_fault=5, mask=0x3E), stage0_active=True, profile_idx=4)
        self.assertFalse(r_off["ready"])
        self.assertIn("nodes", r_off["violating_axes"])

        r_bad_pose = proto.classify_stage0_readiness(_mk_tlm((0.724, 1.156, 0.724, 1.854), rl_mode=0, rl_fault=5), stage0_active=True, profile_idx=4)
        self.assertFalse(r_bad_pose["ready"])
        self.assertTrue(r_bad_pose["fault_blocked"])

    def test_v430_teleop_readiness_caps_fault57_and_v41_defaults(self):
        # 1. Teleop defaults & hard cap clamping
        self.assertEqual(
            (proto.TELEOP_DEFAULT_VX_MPS, proto.TELEOP_DEFAULT_WZ_RAD_S, proto.TELEOP_DEFAULT_DZ_M),
            (0.70, 1.20, 0.05),
        )
        self.assertEqual(proto.clamp_teleop_limits(None, None, None), (0.70, 1.20, 0.05))
        self.assertEqual(proto.clamp_teleop_limits(2.14, 4.0, 0.12), (1.20, 2.50, 0.05))
        self.assertEqual(proto.clamp_teleop_limits(-0.5, -1.0, -0.02), (0.0, 0.0, 0.0))
        for bad in (float("nan"), float("inf"), True, "fast"):
            with self.assertRaises(ValueError):
                proto.clamp_teleop_limits(bad, 1.0, 0.05)

        raw_0b, clamped_0b = proto.encode_set_teleop_limits(seq=11, max_vx=2.14, max_wz=3.0, max_dz=0.10)
        self.assertEqual(clamped_0b, (1.20, 2.50, 0.05))
        dec_0b = proto.decode_app_command(raw_0b)
        self.assertEqual(dec_0b["cmd_id"], proto.ACT_SET_TELEOP_LIMITS)
        self.assertAlmostEqual(dec_0b["arg_f32"][0], 1.20, places=4)
        self.assertAlmostEqual(dec_0b["arg_f32"][1], 2.50, places=4)
        self.assertAlmostEqual(dec_0b["arg_f32"][2], 0.05, places=4)

        # 2. v4.1 0x1B defaults & FIRMWARE_SYNC_TAG
        self.assertEqual(
            (
                proto.WHEEL_TUNE_GAIN_DEFAULT,
                proto.WHEEL_TUNE_DQW_DEFAULT,
                proto.WHEEL_TUNE_FIR_DEFAULT,
                proto.WHEEL_TUNE_PITCH_BIAS_DEFAULT,
            ),
            (0, 100, 100, 0),
        )
        self.assertEqual(proto.FIRMWARE_SYNC_TAG, "v6.3 v5 · P4 · 0.8s 断连刹停")

        base_flags = (
            proto.TLM_STATUS_IMU_ONLINE
            | proto.TLM_STATUS_HIPS_ONLINE
            | proto.TLM_STATUS_WHEELS_ONLINE
        )

        def _mk(q_hip=(0.40, 0.20, 0.40, 0.20), *, flags=base_flags, mask=0x3F, rl_mode=0, rl_fault=0, up_z=0.98, gyro=(0.01, 0.0, 0.0)):
            p_raw = tuple(proto.PRESET_HIP_OFFSETS_RAD[i] + proto.HIP_SIGNS[i] * q_hip[i] for i in range(4))
            return proto.TelemetryFrame(
                status_flags=flags,
                motor_online_mask=mask,
                rl_mode=rl_mode,
                rl_fault=rl_fault,
                q_hip_rad=tuple(q_hip),
                p_hip_raw_rad=p_raw,
                gyro_rad_s=gyro,
                up_in_body=(0.0, 0.0, up_z),
            )

        # 3. Non-blocking DS5 warning when ds5_online==0 + fault==5 and fault==7 bypass
        t_f5 = _mk(rl_fault=5, flags=base_flags)  # ds5 offline
        r_f5 = proto.evaluate_teleop_readiness(t_f5)
        self.assertTrue(r_f5["ready"])
        self.assertTrue(r_f5["ds5_warning"])
        self.assertEqual(r_f5["ds5_warning_message"], "请打开 DS5 手柄")
        self.assertTrue(r_f5["historical_fault_cleared"])
        self.assertEqual(r_f5["fault_notice"], "上次锁存故障: 超限 (已修正，可直接进遥控)")

        t_f7 = _mk(rl_fault=7, flags=base_flags | proto.TLM_STATUS_DS5_ONLINE)
        r_f7 = proto.evaluate_teleop_readiness(t_f7)
        self.assertTrue(r_f7["ready"])
        self.assertFalse(r_f7["ds5_warning"])
        self.assertTrue(r_f7["historical_fault_cleared"])
        self.assertEqual(r_f7["fault_notice"], "上次锁存故障: 起身超时 (已就绪，可直接进遥控)")

        # 4. Strict blocking cases
        for f_bad in (1, 2, 3, 8):
            self.assertFalse(proto.evaluate_teleop_readiness(_mk(rl_fault=f_bad))["ready"])
        self.assertFalse(proto.evaluate_teleop_readiness(_mk(rl_mode=3, rl_fault=5))["ready"])
        self.assertFalse(proto.evaluate_teleop_readiness(_mk(rl_fault=7, mask=0x3E))["ready"])
        self.assertFalse(proto.evaluate_teleop_readiness(_mk(rl_fault=7, gyro=(0.45, 0.0, 0.0)))["ready"])
        self.assertFalse(proto.evaluate_teleop_readiness(_mk(q_hip=(0.724, 1.156, 0.724, 1.854)))["ready"])
        self.assertFalse(proto.evaluate_teleop_readiness(_mk(up_z=0.75))["ready"])

        # 5. Standby & active banners
        r_stby = proto.evaluate_teleop_readiness(_mk(flags=base_flags | proto.TLM_STATUS_ARMED))
        self.assertTrue(r_stby["armed"])
        self.assertFalse(r_stby["hw_enabled"])
        self.assertEqual(r_stby["banner_text"], proto.TELEOP_BANNER_STANDBY_MSG)
        r_act = proto.evaluate_teleop_readiness(_mk(flags=base_flags | proto.TLM_STATUS_ARMED | proto.TLM_STATUS_HW_ENABLED, rl_mode=2))
        self.assertTrue(r_act["armed"])
        self.assertTrue(r_act["hw_enabled"])
        self.assertEqual(r_act["banner_text"], proto.TELEOP_BANNER_ACTIVE_MSG)

    def test_v431_start_feedback_retry_helper_and_fault13_nonblocking(self):
        self.assertEqual(proto.RL_FAULT_START_FEEDBACK, 13)
        self.assertEqual(proto.RL_FAULT_EMERGENCY_STOP, 16)
        self.assertAlmostEqual(proto.TELEOP_START_FEEDBACK_RETRY_DELAY_S, 0.35, places=6)
        self.assertEqual(proto.NONBLOCKING_HISTORICAL_FAULTS, frozenset({5, 7, 13}))
        self.assertEqual(
            proto.HISTORICAL_FAULT13_CLEARED_MSG,
            "上次锁存故障: 启动反馈缺失 (已就绪，可直接进遥控)",
        )
        self.assertIn("StartFeedback", proto.rl_fault_name(13))
        self.assertIn("EmergencyStop", proto.rl_fault_name(16))

        # Retryable ACK helper (both AckFrame and dict, status=4 and status=3)
        for st in (proto.ACK_ERR_NOT_STATIONARY, proto.ACK_ERR_INVALID_ARG):
            ack_obj = proto.AckFrame(seq=1, cmd_id=proto.ACT_ARM_TELEOP, status=st, result_i16=(13, 0, 0, 0))
            self.assertTrue(proto.is_teleop_start_feedback_retryable(ack_obj))
            self.assertTrue(proto.is_teleop_start_feedback_retryable(ack_obj.to_dict()))

        for bad_ack in (
            proto.AckFrame(seq=1, cmd_id=proto.ACT_ARM_TELEOP, status=proto.ACK_ERR_NOT_STATIONARY, result_i16=(0, 0, 0, 0)),
            proto.AckFrame(seq=1, cmd_id=proto.ACT_ARM_TELEOP, status=proto.ACK_ERR_INVALID_ARG, result_i16=(0, 0, 0, 0)),
            proto.AckFrame(seq=1, cmd_id=proto.ACT_ARM_TELEOP, status=proto.ACK_ERR_NOT_STATIONARY, result_i16=(16, 0, 0, 0)),
            proto.AckFrame(seq=1, cmd_id=proto.ACT_ARM_TELEOP, status=proto.ACK_OK, result_i16=(13, 0, 0, 0)),
            proto.AckFrame(seq=1, cmd_id=proto.ACT_ARM_TELEOP, status=proto.ACK_ERR_ARMED, result_i16=(13, 0, 0, 0)),
            proto.AckFrame(seq=1, cmd_id=proto.ACT_TIMED_RUN, status=proto.ACK_ERR_NOT_STATIONARY, result_i16=(13, 0, 0, 0)),
            {"cmd_id": proto.ACT_ARM_TELEOP, "status": proto.ACK_ERR_NOT_STATIONARY, "result_i16": []},
            None,
        ):
            self.assertFalse(proto.is_teleop_start_feedback_retryable(bad_ack))

        # Historical rl_fault==13 non-blocking once disarmed & live green
        base_flags = (
            proto.TLM_STATUS_IMU_ONLINE
            | proto.TLM_STATUS_HIPS_ONLINE
            | proto.TLM_STATUS_WHEELS_ONLINE
            | proto.TLM_STATUS_DS5_ONLINE
        )

        def _mk(q_hip=(0.40, 0.20, 0.40, 0.20), *, mask=0x3F, rl_mode=0, rl_fault=0, up_z=0.98, gyro=(0.01, 0.0, 0.0)):
            p_raw = tuple(proto.PRESET_HIP_OFFSETS_RAD[i] + proto.HIP_SIGNS[i] * q_hip[i] for i in range(4))
            return proto.TelemetryFrame(
                status_flags=base_flags,
                motor_online_mask=mask,
                rl_mode=rl_mode,
                rl_fault=rl_fault,
                q_hip_rad=tuple(q_hip),
                p_hip_raw_rad=p_raw,
                gyro_rad_s=gyro,
                up_in_body=(0.0, 0.0, up_z),
            )

        s0_f13 = proto.classify_stage0_readiness(_mk(rl_fault=13), stage0_active=True, profile_idx=4)
        self.assertTrue(s0_f13["ready"])
        self.assertTrue(s0_f13["historical_fault13_cleared"])
        self.assertFalse(s0_f13["fault_blocked"])
        self.assertEqual(s0_f13["fault_notice"], "上次锁存故障: 启动反馈缺失 (已就绪，可直接进遥控)")

        tr_f13 = proto.evaluate_teleop_readiness(_mk(rl_fault=13))
        self.assertTrue(tr_f13["ready"])
        self.assertTrue(tr_f13["historical_fault_cleared"])
        self.assertEqual(tr_f13["fault_notice"], "上次锁存故障: 启动反馈缺失 (已就绪，可直接进遥控)")

        # Strictly block fault==16 (EmergencyStop), fault==8, rl_mode==3, offline node, non-stationary gyro & wrap
        for bad_tlm in (
            _mk(rl_fault=16),
            _mk(rl_fault=8),
            _mk(rl_mode=3, rl_fault=13),
            _mk(rl_fault=13, mask=0x3E),
            _mk(rl_fault=13, gyro=(0.45, 0.0, 0.0)),
            _mk(q_hip=(0.724, 1.156, 0.724, 1.854), rl_fault=13),
        ):
            self.assertFalse(proto.evaluate_teleop_readiness(bad_tlm)["ready"])

    def test_v433_ds5_low_battery_thresholds_labels_and_v5_sync_tag(self):
        self.assertEqual(proto.FIRMWARE_SYNC_TAG, "v6.3 v5 · P4 · 0.8s 断连刹停")
        self.assertEqual(proto.DS5_LOW_BATTERY_RAW_THRESHOLD, 38)
        self.assertEqual(proto.DS5_BT_DROPPED_MARKER, "DS5_BT_DROPPED")
        self.assertIn("0.8s", proto.DS5_BT_DROPPED_BANNER)

        # Low-battery thresholds: raw=0 never alerts; offline never alerts; 1..38 alert; >=39 safe
        self.assertFalse(proto.is_ds5_low_battery(True, 0))
        self.assertTrue(proto.is_ds5_low_battery(True, 1))
        self.assertTrue(proto.is_ds5_low_battery(True, 26))
        self.assertTrue(proto.is_ds5_low_battery(True, 38))
        self.assertFalse(proto.is_ds5_low_battery(True, 39))
        self.assertFalse(proto.is_ds5_low_battery(True, 51))
        self.assertFalse(proto.is_ds5_low_battery(True, 251))
        self.assertFalse(proto.is_ds5_low_battery(False, 1))
        self.assertFalse(proto.is_ds5_low_battery(False, 26))

        # Labels
        self.assertEqual(proto.format_ds5_battery_label(0), "--")
        lbl_1 = proto.format_ds5_battery_label(1)
        self.assertEqual(lbl_1, "<10% (raw=1)")
        self.assertIn("<10%", lbl_1)
        self.assertIn("raw=1", lbl_1)
        self.assertEqual(proto.format_ds5_battery_label(26), "10% (raw=26)")
        self.assertEqual(proto.format_ds5_battery_label(38), "15% (raw=38)")
        self.assertEqual(proto.format_ds5_battery_label(251), "98% (raw=251)")

        # Non-blocking exposure in evaluate_teleop_readiness()
        base_flags = (
            proto.TLM_STATUS_IMU_ONLINE
            | proto.TLM_STATUS_HIPS_ONLINE
            | proto.TLM_STATUS_WHEELS_ONLINE
            | proto.TLM_STATUS_DS5_ONLINE
        )

        def _mk_bat(bat_raw: int):
            q_hip = (0.40, 0.20, 0.40, 0.20)
            p_raw = tuple(proto.PRESET_HIP_OFFSETS_RAD[i] + proto.HIP_SIGNS[i] * q_hip[i] for i in range(4))
            return proto.TelemetryFrame(
                status_flags=base_flags,
                motor_online_mask=0x3F,
                rl_mode=0,
                rl_fault=0,
                ds5_battery=bat_raw,
                q_hip_rad=q_hip,
                p_hip_raw_rad=p_raw,
                gyro_rad_s=(0.01, 0.0, 0.0),
                up_in_body=(0.0, 0.0, 0.98),
            )

        r_low = proto.evaluate_teleop_readiness(_mk_bat(1))
        self.assertTrue(r_low["ready"])
        self.assertTrue(r_low["ds5_low_battery"])
        self.assertEqual(r_low["ds5_battery_raw"], 1)
        self.assertIn("<10% (raw=1)", r_low["ds5_low_battery_message"])
        self.assertIn("<10% (raw=1)", r_low["ds5_low_battery_arm_hint"])

        r_zero = proto.evaluate_teleop_readiness(_mk_bat(0))
        self.assertFalse(r_zero["ds5_low_battery"])
        self.assertEqual(r_zero["ds5_low_battery_message"], "")

        r_ok = proto.evaluate_teleop_readiness(_mk_bat(51))
        self.assertFalse(r_ok["ds5_low_battery"])
        self.assertEqual(r_ok["ds5_low_battery_message"], "")


if __name__ == "__main__":
    unittest.main()
