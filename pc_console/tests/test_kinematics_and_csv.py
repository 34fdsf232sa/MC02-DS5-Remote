import csv
import sys
import tempfile
import unittest
from pathlib import Path

PC_CONSOLE_DIR = Path(__file__).resolve().parents[1]
if str(PC_CONSOLE_DIR) not in sys.path:
    sys.path.insert(0, str(PC_CONSOLE_DIR))

from mc02_console import kinematics as kin
from mc02_console import protocol as proto
from mc02_console.recorder import SENSOR_COLUMNS, SessionRecorder


class KinematicsAndCsvTest(unittest.TestCase):
    def test_closed_chain_matches_urdf_closure_reference(self):
        left = kin.solve_left(0.425, -0.225)
        right = kin.solve_right(0.21, -0.15)
        self.assertTrue(left.valid)
        self.assertTrue(right.valid)
        self.assertAlmostEqual(left.coupler_rel_angle_rad, -0.5389492, places=4)
        self.assertAlmostEqual(right.coupler_rel_angle_rad, -0.2919212, places=4)
        self.assertAlmostEqual(left.knee_rel_angle_rad, 0.5389492, places=4)
        self.assertAlmostEqual(right.knee_rel_angle_rad, 0.2919212, places=4)
        self.assertAlmostEqual(left.virtual_length_m, 0.3623, delta=0.002)
        self.assertLess(left.wheel_axle_w.up_m, -0.34)

        zero_pose = kin.solve_left(0.0, 0.0)
        self.assertTrue(zero_pose.valid)
        self.assertAlmostEqual(zero_pose.virtual_length_m, 0.2693, delta=0.002)

    def test_148_csv_schema_and_streaming_recorder(self):
        self.assertEqual(len(SENSOR_COLUMNS), 148)
        self.assertEqual(len(set(SENSOR_COLUMNS)), 148)
        self.assertEqual(SENSOR_COLUMNS[0], "time_s")
        self.assertEqual(SENSOR_COLUMNS[-1], "event_marker")
        for col in ("wpm_voltage_v", "wpm_current_a", "wpm_power_w", "wpm_protect_mask", "wpm_sag_pct"):
            self.assertIn(col, SENSOR_COLUMNS)

        wpm_v_idx = SENSOR_COLUMNS.index("wpm_voltage_v")
        wpm_mask_idx = SENSOR_COLUMNS.index("wpm_protect_mask")
        wpm_sag_idx = SENSOR_COLUMNS.index("wpm_sag_pct")

        with tempfile.TemporaryDirectory() as tmp:
            rec = SessionRecorder(Path(tmp))
            sid = rec.start("UDP")
            rec.update_kinematics(kin.solve_left(0.425, -0.225), kin.solve_right(0.425, -0.225))
            rec.append_frame(proto.BridgeStatusFrame(seq=3, ds5_battery=200))
            rec.append_frame(proto.TelemetryExtFrame(seq=7, battery_v=24.3, standup_mode=1))
            rec.add_marker('STEP, "quoted"')
            rec.append_frame(proto.TelemetryFrame(seq=11, loop_hz=500, motor_online_mask=0x3F))

            # Update WPM-PRO sample before 2nd telemetry row
            rec.update_wpm(
                {
                    "voltage_v": 24.15,
                    "current_a": 5.2,
                    "power_w": 125.58,
                    "energy_mwh": 810.4,
                    "charge_mah": 33.5,
                    "board_temp_c": 36.5,
                    "chip_temp_c": 42.1,
                    "meter_time_ms": 91234,
                    "output_on": True,
                    "protect_bypassed": False,
                    "protect_mask": 2,
                    "uptime_ms": 92000,
                },
                sag_pct=3.4,
            )
            rec.append_frame(proto.TelemetryFrame(seq=12, loop_hz=500, motor_online_mask=0x3F))
            rec.flush_and_update_rates()
            rec.stop()

            csv_path = rec.get_session_path(sid, "csv")
            self.assertIsNotNone(csv_path)
            with open(csv_path, "r", encoding="utf-8", newline="") as fp:
                rows = list(csv.reader(fp))
            self.assertEqual(len(rows), 3)  # header + 2 telemetry rows
            self.assertEqual(len(rows[0]), 148)
            self.assertEqual(len(rows[1]), 148)
            self.assertEqual(len(rows[2]), 148)
            self.assertEqual(rows[1][wpm_v_idx], "")
            self.assertEqual(rows[1][-1], 'STEP, "quoted"')
            self.assertEqual(rows[2][wpm_v_idx], "24.15")
            self.assertEqual(rows[2][wpm_mask_idx], "2")
            self.assertEqual(rows[2][wpm_sag_idx], "3.4")
            self.assertEqual(rows[2][-1], "")

            # Path traversal guard
            self.assertIsNone(rec.get_session_path("../evil", "csv"))
            ok, _ = rec.delete_session(sid)
            self.assertTrue(ok)
            self.assertEqual(rec.list_sessions(), [])

    def test_v430_active_session_flush_and_full_row_alignment(self):
        with tempfile.TemporaryDirectory() as tmp:
            rec = SessionRecorder(Path(tmp))
            sid = rec.start("UDP")
            total = 260
            for i in range(total):
                if i == 50:
                    rec.add_marker("MID_WALK")
                rec.append_frame(proto.TelemetryFrame(seq=i & 0xFF, loop_hz=500, motor_online_mask=0x3F))

            # Flush active session WITHOUT stopping (emulating live CSV download)
            self.assertTrue(rec.flush_session(sid))
            csv_path = rec.get_session_path(sid, "csv")
            log_path = rec.get_session_path(sid, "log")
            self.assertIsNotNone(csv_path)
            self.assertIsNotNone(log_path)

            with open(csv_path, "r", encoding="utf-8", newline="") as fp:
                rows = list(csv.reader(fp))
            self.assertEqual(len(rows), 1 + total)
            self.assertEqual(len(rows[0]), 148)
            self.assertEqual(len(rows[-1]), 148)

            with open(log_path, "r", encoding="utf-8") as fp:
                log_lines = fp.readlines()
            self.assertTrue(any("MARKER MID_WALK" in ln for ln in log_lines))
            tlm_lines = [ln for ln in log_lines if " TLM " in ln]
            self.assertEqual(len(tlm_lines), total)

            sessions = rec.list_sessions()
            self.assertEqual(len(sessions), 1)
            self.assertTrue(sessions[0]["active"])
            self.assertTrue(sessions[0]["is_full_session"])
            self.assertEqual(sessions[0]["rows"], total)
            rec.stop()


if __name__ == "__main__":
    unittest.main()
