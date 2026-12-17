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

    def test_134_csv_schema_and_streaming_recorder(self):
        self.assertEqual(len(SENSOR_COLUMNS), 134)
        self.assertEqual(len(set(SENSOR_COLUMNS)), 134)
        self.assertEqual(SENSOR_COLUMNS[0], "time_s")
        self.assertEqual(SENSOR_COLUMNS[-1], "event_marker")

        with tempfile.TemporaryDirectory() as tmp:
            rec = SessionRecorder(Path(tmp))
            sid = rec.start("UDP")
            rec.update_kinematics(kin.solve_left(0.425, -0.225), kin.solve_right(0.425, -0.225))
            rec.append_frame(proto.BridgeStatusFrame(seq=3, ds5_battery=200))
            rec.append_frame(proto.TelemetryExtFrame(seq=7, battery_v=24.3, standup_mode=1))
            rec.add_marker('STEP, "quoted"')
            rec.append_frame(proto.TelemetryFrame(seq=11, loop_hz=500, motor_online_mask=0x3F))
            rec.append_frame(proto.TelemetryFrame(seq=12, loop_hz=500, motor_online_mask=0x3F))
            rec.flush_and_update_rates()
            rec.stop()

            csv_path = rec.get_session_path(sid, "csv")
            self.assertIsNotNone(csv_path)
            with open(csv_path, "r", encoding="utf-8", newline="") as fp:
                rows = list(csv.reader(fp))
            self.assertEqual(len(rows), 3)  # header + 2 telemetry rows
            self.assertEqual(len(rows[0]), 134)
            self.assertEqual(len(rows[1]), 134)
            self.assertEqual(len(rows[2]), 134)
            self.assertEqual(rows[1][-1], 'STEP, "quoted"')
            self.assertEqual(rows[2][-1], "")

            # Path traversal guard
            self.assertIsNone(rec.get_session_path("../evil", "csv"))
            ok, _ = rec.delete_session(sid)
            self.assertTrue(ok)
            self.assertEqual(rec.list_sessions(), [])


if __name__ == "__main__":
    unittest.main()
