import csv
import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

PC_CONSOLE_DIR = Path(__file__).resolve().parents[1]
if str(PC_CONSOLE_DIR) not in sys.path:
    sys.path.insert(0, str(PC_CONSOLE_DIR))

from mc02_console import kinematics as kin
from mc02_console import protocol as proto
from mc02_console.recorder import (
    MAX_SESSION_NAME_LEN,
    SENSOR_COLUMNS,
    SessionRecorder,
    sanitize_session_name,
    validate_session_name,
)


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

    def test_v432_session_name_sanitization_validation_and_atomic_rename(self):
        # 1. Sanitization
        self.assertEqual(sanitize_session_name("  操场测试   1.csv  "), "操场测试 1")
        self.assertEqual(sanitize_session_name("run_A.LOG"), "run_A")
        self.assertEqual(sanitize_session_name("run_A.csv.log"), "run_A.csv")
        self.assertEqual(sanitize_session_name("P4 (操场) [ok]+1.2"), "P4 (操场) [ok]+1.2")
        self.assertEqual(sanitize_session_name("a/b\\c:d*e?f\"g<h>i|j"), "a_b_c_d_e_f_g_h_i_j")
        self.assertEqual(sanitize_session_name("a___b   c\x00\x1f\x7f\u200b"), "a_b c")
        self.assertEqual(sanitize_session_name("  ..操场测试 1..  "), "操场测试 1")
        for empty_raw in ("", "   ", "///", "...", "___", " ._. ", ".csv", ".LOG", "\x00\x07"):
            self.assertEqual(sanitize_session_name(empty_raw), "", msg=f"raw={empty_raw!r}")

        # 2. Validation
        existing = ["MC02-old", "操场测试 1", "CaseCheck"]
        ok, cleaned, err = validate_session_name("新测试 (操场) 2.csv", existing)
        self.assertTrue(ok)
        self.assertEqual(cleaned, "新测试 (操场) 2")
        self.assertEqual(err, "")

        # 80 chars allowed, 81 chars rejected
        self.assertTrue(validate_session_name("测" * MAX_SESSION_NAME_LEN, existing)[0])
        self.assertFalse(validate_session_name("测" * (MAX_SESSION_NAME_LEN + 1), existing)[0])

        for bad in (
            "",
            "   ",
            ".",
            "..",
            "///",
            "diagnostics",
            "DIAGNOSTICS",
            "CON",
            "prn",
            "AUX",
            "nul",
            "COM1",
            "com9",
            "LPT1",
            "lpt9",
            "con.txt",
            "NUL.log",
            "mc02-old",
            "操场测试 1",
        ):
            v_ok, _, v_err = validate_session_name(bad, existing)
            self.assertFalse(v_ok, msg=f"Expected reject for {bad!r}")
            self.assertTrue(v_err)

        # current_id exclusion allows same name and case-only rename
        self.assertTrue(validate_session_name("casecheck", existing, current_id="CaseCheck")[0])
        self.assertTrue(validate_session_name("CaseCheck", existing, current_id="CaseCheck")[0])

        # 3. Atomic paired rename, rollback, cache migration, traversal & sort order
        with tempfile.TemporaryDirectory() as tmp:
            rec = SessionRecorder(Path(tmp))
            # Create older session first
            sid_old = rec.start("UDP")
            rec.append_frame(proto.TelemetryFrame(seq=1, loop_hz=500, motor_online_mask=0x3F))
            rec.stop()
            for ext in ("csv", "log"):
                p = rec.get_session_path(sid_old, ext)
                os.utime(p, (1700000100.0, 1700000100.0))
            ok_old, _, old_renamed = rec.rename_session(sid_old, "Z_old")
            self.assertTrue(ok_old)
            self.assertEqual(old_renamed, "Z_old")

            # Create newer session with 5 rows
            sid_new = rec.start("UDP")
            for i in range(5):
                rec.append_frame(proto.TelemetryFrame(seq=i, loop_hz=500, motor_online_mask=0x3F))
            # Reject while active
            ok_act, _, _ = rec.rename_session(sid_new, "操场测试 1")
            self.assertFalse(ok_act)
            rec.stop()
            for ext in ("csv", "log"):
                p = rec.get_session_path(sid_new, ext)
                os.utime(p, (1700000900.0, 1700000900.0))

            # Populate row cache and capture mtime/content
            rec.list_sessions()
            old_csv = rec.get_session_path(sid_new, "csv")
            old_log = rec.get_session_path(sid_new, "log")
            csv_bytes_before = old_csv.read_bytes()
            log_bytes_before = old_log.read_bytes()
            mtime_before = old_csv.stat().st_mtime

            # Reject missing, traversal, duplicate
            self.assertFalse(rec.rename_session("nonexistent", "OK")[0])
            self.assertFalse(rec.rename_session("../evil", "OK")[0])
            self.assertIsNone(rec.get_session_path("../evil", "csv"))
            self.assertFalse(rec.rename_session(sid_new, "z_old")[0])

            # Rollback when 2nd file in pair fails to rename
            orig_rename = Path.rename
            calls = {"n": 0}

            def flaky_rename(self_p: Path, target_p: Path) -> Path:
                calls["n"] += 1
                if calls["n"] == 2:
                    raise OSError("simulated rename failure")
                return orig_rename(self_p, target_p)

            with mock.patch.object(Path, "rename", flaky_rename):
                ok_rb, msg_rb, new_rb = rec.rename_session(sid_new, "回滚测试")
            self.assertFalse(ok_rb)
            self.assertIsNone(new_rb)
            self.assertIn("回滾", msg_rb)
            self.assertTrue(old_csv.is_file())
            self.assertTrue(old_log.is_file())
            self.assertIsNone(rec.get_session_path("回滚测试", "csv"))

            # Successful paired rename to Chinese + space (starting with A_, still newer than Z_old!)
            ok_ren, _, new_id = rec.rename_session(sid_new, "A 操场测试 1.csv")
            self.assertTrue(ok_ren)
            self.assertEqual(new_id, "A 操场测试 1")
            self.assertNotIn(sid_new, rec._cached_rows)
            self.assertEqual(rec._cached_rows["A 操场测试 1"][1], 5)

            new_csv = rec.get_session_path("A 操场测试 1", "csv")
            new_log = rec.get_session_path("A 操场测试 1", "log")
            self.assertIsNotNone(new_csv)
            self.assertIsNotNone(new_log)
            self.assertEqual(new_csv.read_bytes(), csv_bytes_before)
            self.assertEqual(new_log.read_bytes(), log_bytes_before)
            self.assertAlmostEqual(new_csv.stat().st_mtime, mtime_before, places=2)

            # Active session stays first, then newer mtime ("A 操场测试 1") above older ("Z_old")
            sessions = rec.list_sessions()
            self.assertEqual([s["id"] for s in sessions], ["A 操场测试 1", "Z_old"])
            self.assertEqual(sessions[0]["rows"], 5)

            sid_active = rec.start("DEMO")
            sessions_with_active = rec.list_sessions()
            self.assertEqual([s["id"] for s in sessions_with_active], [sid_active, "A 操场测试 1", "Z_old"])
            rec.stop()

            # Case-only rename works on both NTFS and POSIX
            ok_case, _, case_id = rec.rename_session("Z_old", "z_OLD")
            self.assertTrue(ok_case)
            self.assertEqual(case_id, "z_OLD")


if __name__ == "__main__":
    unittest.main()
