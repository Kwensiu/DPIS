import unittest
from datetime import datetime

from tools.analyze_diagnostic_pack import (
    Pack,
    _raw_log_time,
    report,
    summary_json,
    system_server_bridge_evidence,
    timeline_lines,
)


class SystemServerBridgeEvidenceTest(unittest.TestCase):
    def setUp(self):
        self.session_id = "11111111-1111-1111-1111-111111111111"
        self.other_session_id = "22222222-2222-2222-2222-222222222222"
        self.pack = Pack(
            "bridge-window-filter",
            {
                "diagnostic.txt": "\n".join(
                    [
                        "[manifest]",
                        "package: com.tencent.mobileqq",
                        "[runtime-timeline]",
                        f"2026-11-19 08:00:20.000 source=runtime-transport sessionId={self.session_id} correlationId={self.session_id}",
                        "[runtime-self-test]",
                    ]
                ) + "\n",
                "lsposed-log.txt": "\n".join(
                    [
                        "windowStart: 2026-11-19 08:00:00.000",
                        "windowEnd: 2026-11-19 08:01:00.000",
                        "output:",
                        self.bridge_line(
                            "2026-11-19 08:00:30.000",
                            self.session_id,
                            "com.tencent.mobileqq",
                            mutation=True,
                        ),
                        self.bridge_line(
                            "2026-11-19 08:00:31.000",
                            self.other_session_id,
                            "com.tencent.mobileqq",
                        ),
                        self.bridge_line(
                            "2026-11-19 08:02:00.000",
                            self.session_id,
                            "com.tencent.mobileqq",
                        ),
                        self.bridge_line(
                            "2026-11-19 08:00:32.000",
                            self.session_id,
                            "com.example.other",
                        ),
                    ]
                ) + "\n",
            },
        )

    @staticmethod
    def bridge_line(timestamp, session_id, package_name, mutation=False):
        route = " route=system_server stage=mutation_applied" if mutation else ""
        return (
            f"[{timestamp}] I/Hook DPIS_DIAG_HOTPATH sessionId={session_id} "
            f"correlationId={session_id} entry=config plane=system_server{route} "
            f"package={package_name}"
        )

    def test_bridge_rows_must_match_window_session_and_package(self):
        timeline = timeline_lines(self.pack)
        result = system_server_bridge_evidence(
            self.pack,
            timeline,
            "com.tencent.mobileqq",
        )

        self.assertEqual(1, result["included_count"])
        self.assertEqual(1, result["excluded_time"])
        self.assertEqual(1, result["excluded_session"])
        self.assertEqual(1, result["excluded_package"])
        self.assertIn("system mutation events: 1", report(self.pack, 0.94))
        summary = summary_json(self.pack)["system_server_bridge_filter"]
        self.assertEqual(1, summary["included_count"])
        self.assertEqual(1, summary["excluded_session"])

    def test_bridge_rows_fail_closed_without_export_window(self):
        pack = Pack(
            "missing-window",
            {"lsposed-log.txt": "output:\n" + self.bridge_line(
                "2026-11-19 08:00:30.000",
                self.session_id,
                "com.tencent.mobileqq",
            )},
        )
        result = system_server_bridge_evidence(
            pack,
            [f"sessionId={self.session_id}"],
            "com.tencent.mobileqq",
        )
        self.assertEqual(0, result["included_count"])
        self.assertEqual("lsposed_capture_window_missing_or_invalid", result["rejection_reason"])

    def test_bridge_rows_fail_closed_without_one_capture_session(self):
        result = system_server_bridge_evidence(
            self.pack,
            [f"sessionId={self.session_id}", f"sessionId={self.other_session_id}"],
            "com.tencent.mobileqq",
        )
        self.assertEqual(0, result["included_count"])
        self.assertEqual("capture_timeline_session_id_missing_or_ambiguous", result["rejection_reason"])

    def test_compact_timestamp_uses_capture_year_for_leap_day(self):
        start = datetime(2024, 2, 29, 12, 0, 0)
        end = datetime(2024, 2, 29, 12, 1, 0)
        parsed = _raw_log_time("[02-29 12:00:30.000] I/Hook", start, end)
        self.assertEqual(datetime(2024, 2, 29, 12, 0, 30), parsed)


if __name__ == "__main__":
    unittest.main()
