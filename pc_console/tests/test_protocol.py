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
            standup_mode=proto.STANDUP_MODE_RECOVERY_360_250N,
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


if __name__ == "__main__":
    unittest.main()
