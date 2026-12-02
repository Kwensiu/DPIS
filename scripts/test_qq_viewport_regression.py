from __future__ import annotations

import unittest
from unittest.mock import patch

from run_qq_viewport_regression import (
    RegressionRunner,
    RunnerError,
    classify_resize,
    latest_session_id,
    marker_present,
    parse_flexible_frame,
    parse_status_records,
    workload_report_available,
)


class RegressionParserTests(unittest.TestCase):
    def test_status_parser_handles_crlf_and_matches_session_label(self) -> None:
        status = (
            "state=recording\r\nemittedElapsedMs=100\r\n"
            "experimentLabel=cold-first-mini\r\nsessionId=session-a\r\n\r\n"
            "state=workload_started\r\nsessionId=session-a\r\n"
            "emittedElapsedMs=200\r\nexperimentLabel=cold-first-mini\r\n\r\n"
            "state=workload_ended\r\nsessionId=session-a\r\n"
            "experimentLabel=cold-first-mini\r\n"
        )
        records = parse_status_records(status)

        self.assertEqual(latest_session_id(records, "cold-first-mini"), "session-a")
        self.assertTrue(marker_present(records, "session-a", "cold-first-mini", "workload_started"))
        self.assertTrue(marker_present(records, "session-a", "cold-first-mini", "workload_ended"))
        self.assertFalse(marker_present(records, "session-a", "other-label", "workload_ended"))

    def test_frame_parser_extracts_flexible_caption_bounds(self) -> None:
        dump = "Embedded{FlexibleTaskCaptionView#53526}, frame=[Rect(759, 144 - 1020, 608)], touchableRegion=..."

        self.assertEqual(parse_flexible_frame(dump), (759, 144, 1020, 608))
        self.assertIsNone(parse_flexible_frame("no mini window"))

    def test_resize_classification_distinguishes_move_from_size_change(self) -> None:
        before = (759, 144, 1020, 608)

        self.assertEqual(classify_resize(before, (700, 144, 961, 608)), "moved")
        self.assertEqual(classify_resize(before, (759, 144, 1020, 650)), "resized")
        self.assertEqual(classify_resize(before, before), "unchanged")
        self.assertEqual(classify_resize(None, before), "unknown")

    def test_workload_report_requires_available_state(self) -> None:
        self.assertTrue(workload_report_available("[automation-workload]\nstate=available\nreason=none\n"))
        self.assertFalse(workload_report_available("[automation-workload]\nstate=unavailable\nreason=no_marker_stream\n"))


class RegressionReadinessTests(unittest.TestCase):
    def test_scroll_readiness_rejects_noninteractive_runs(self) -> None:
        with patch("run_qq_viewport_regression.sys.stdin") as stdin:
            stdin.isatty.return_value = False
            with patch("run_qq_viewport_regression.sys.stderr"):
                with self.assertRaisesRegex(RunnerError, "interactive terminal"):
                    RegressionRunner.confirm_scroll_ready()

    def test_scroll_readiness_waits_for_interactive_confirmation(self) -> None:
        with patch("run_qq_viewport_regression.sys.stdin") as stdin:
            stdin.isatty.return_value = True
            with patch("run_qq_viewport_regression.sys.stderr"):
                with patch("builtins.input", return_value="") as confirmation:
                    RegressionRunner.confirm_scroll_ready()

        confirmation.assert_called_once_with()


if __name__ == "__main__":
    unittest.main()
