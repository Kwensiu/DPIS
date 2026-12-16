from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import sys
import time
import zipfile
from pathlib import Path, PurePosixPath
from typing import Sequence

DPIS_PACKAGE = "io.github.kwensiu.dpis"
QQ_PACKAGE = "com.tencent.mobileqq"
ACTIVITY = f"{DPIS_PACKAGE}/io.github.kwensiu.dpis.diagnostics.DiagnosticAutomationActivity"
RECEIVER = f"{DPIS_PACKAGE}/io.github.kwensiu.dpis.diagnostics.DiagnosticAutomationMarkerReceiver"
TOKEN = "dpis-debug-automation"
ACTION_RUN = "io.github.kwensiu.dpis.action.AUTOMATION_DIAGNOSTIC"
ACTION_START = "io.github.kwensiu.dpis.action.AUTOMATION_WORKLOAD_START"
ACTION_END = "io.github.kwensiu.dpis.action.AUTOMATION_WORKLOAD_END"
ACTION_STOP = "io.github.kwensiu.dpis.action.AUTOMATION_DIAGNOSTIC_STOP"
SCENARIO_LABELS = {
    "cold-mini": "cold-first-mini",
    "restore": "mini-to-full-restore",
    "resize": "in-mini-resize",
    "scroll": "qq-scroll",
}
CAPTION_FRAME = re.compile(
    r"Embedded\{FlexibleTaskCaptionView#[^,\r\n]+,\s*frame=\[Rect\(\s*(-?\d+),\s*(-?\d+)\s*-\s*(-?\d+),\s*(-?\d+)\)\]"
)
SCREEN_SIZE = re.compile(r"(?m)^(Physical|Override) size:\s*(\d+)x(\d+)\s*$")


class RunnerError(RuntimeError):
    pass


def parse_status_records(text: str) -> list[dict[str, str]]:
    records: list[dict[str, str]] = []
    current: dict[str, str] = {}
    for line in text.splitlines():
        line = line.strip()
        if not line:
            if current:
                records.append(current)
                current = {}
            continue
        key, separator, value = line.partition("=")
        if separator:
            current[key.strip()] = value.strip()
    if current:
        records.append(current)
    return records


def latest_session_id(records: Sequence[dict[str, str]], label: str) -> str | None:
    for record in reversed(records):
        session_id = record.get("sessionId")
        if session_id and record.get("experimentLabel") == label:
            return session_id
    return None


def marker_present(
    records: Sequence[dict[str, str]],
    session_id: str,
    label: str,
    state: str,
) -> bool:
    return any(
        record.get("state") == state
        and record.get("sessionId") == session_id
        and record.get("experimentLabel") == label
        for record in records
    )


def parse_flexible_frame(window_dump: str) -> tuple[int, int, int, int] | None:
    match = CAPTION_FRAME.search(window_dump)
    if not match:
        return None
    return tuple(int(value) for value in match.groups())


def classify_resize(
    before: tuple[int, int, int, int] | None,
    after: tuple[int, int, int, int] | None,
) -> str:
    if before is None or after is None:
        return "unknown"
    before_left, before_top, before_right, before_bottom = before
    after_left, after_top, after_right, after_bottom = after
    if (before_right - before_left, before_bottom - before_top) != (
        after_right - after_left,
        after_bottom - after_top,
    ):
        return "resized"
    if (before_left, before_top) != (after_left, after_top):
        return "moved"
    return "unchanged"


def workload_report_available(diagnostic_text: str) -> bool:
    match = re.search(
        r"(?ms)^\[automation-workload\]\r?\n(.*?)(?=^\[|\Z)",
        diagnostic_text,
    )
    return bool(match and re.search(r"(?m)^state=available\r?$", match.group(1)))


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def parse_gesture(value: str) -> tuple[int, int, int, int]:
    try:
        points = tuple(int(part.strip()) for part in value.split(","))
    except ValueError as error:
        raise argparse.ArgumentTypeError("gesture must be x1,y1,x2,y2") from error
    if len(points) != 4 or any(point < 0 for point in points):
        raise argparse.ArgumentTypeError("gesture must be four non-negative coordinates: x1,y1,x2,y2")
    return points


class RegressionRunner:
    def __init__(self, args: argparse.Namespace) -> None:
        self.args = args
        self.device = args.device
        base_label = SCENARIO_LABELS[args.scenario]
        self.label = f"{base_label}-{time.time_ns()}"
        self.session_id: str | None = None
        self.marker_started = False
        self.marker_ended = False
        self.stopped = False
        self.records: list[dict[str, str]] = []
        self.failures: list[str] = []
        self.output = args.output
        self.manifest: dict[str, object] = {
            "device": self.device,
            "targetPackage": QQ_PACKAGE,
            "scenario": args.scenario,
            "experimentLabel": self.label,
            "createdAtLocal": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
            "screenshots": {},
            "windowDumps": {},
            "activityDumps": {},
        }

    def adb_text(self, *args: str) -> str:
        result = subprocess.run(
            ["adb", "-s", self.device, *args],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
        )
        if result.returncode:
            raise RunnerError(f"adb {' '.join(args)} failed: {result.stderr.strip()}")
        return result.stdout

    def validate_device(self) -> None:
        if not re.fullmatch(r"192\.168\.5\.\d+(?::\d+)?", self.device):
            raise RunnerError("refusing to control a device outside the authorized 192.168.5.* range")
        state = self.adb_text("get-state").strip()
        if state != "device":
            raise RunnerError(f"ADB device is not ready: {state or 'empty state'}")
        self.output.mkdir(parents=True, exist_ok=True)

    def read_status(self, allow_missing: bool = False) -> list[dict[str, str]]:
        try:
            text = self.adb_text(
                "shell", "run-as", DPIS_PACKAGE, "cat", "cache/diagnostic-automation-status.txt"
            )
        except RunnerError as error:
            # The Activity creates the status file after its first lifecycle event.
            # Treat that short startup gap as pending evidence, not a failed workload.
            if allow_missing and "No such file or directory" in str(error):
                self.records = []
                return self.records
            raise
        self.records = parse_status_records(text)
        return self.records

    def wait_for(self, predicate, description: str, timeout: float, allow_missing: bool = False) -> list[dict[str, str]]:
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            records = self.read_status(allow_missing=allow_missing)
            if predicate(records):
                return records
            time.sleep(0.25)
        raise RunnerError(f"timed out waiting for {description}")

    def start_session(self) -> None:
        try:
            previous_records = self.read_status()
        except RunnerError:
            previous_records = []
        previous_ids = {
            record.get("sessionId")
            for record in previous_records
            if record.get("experimentLabel") == self.label and record.get("sessionId")
        }
        self.adb_text(
            "shell", "am", "start", "-n", ACTIVITY, "-a", ACTION_RUN,
            "--es", "automationToken", TOKEN,
            "--es", "targetPackage", QQ_PACKAGE,
            "--ei", "durationMs", str(self.args.session_seconds * 1000),
            "--ez", "perfettoEnabled", str(not self.args.no_perfetto).lower(),
            "--es", "experimentLabel", self.label,
        )

        def ready(records: Sequence[dict[str, str]]) -> bool:
            session_id = latest_session_id(records, self.label)
            return bool(
                session_id
                and session_id not in previous_ids
                and marker_present(records, session_id, self.label, "host_backgrounded")
            )

        records = self.wait_for(ready, "QQ automation host_backgrounded", 30, allow_missing=True)
        self.session_id = latest_session_id(records, self.label)
        if not self.session_id:
            raise RunnerError("automation session id missing after host_backgrounded")
        self.manifest["sessionId"] = self.session_id

    def send_marker(self, action: str, expected_state: str) -> None:
        if not self.session_id:
            raise RunnerError("cannot send a workload marker without a session id")
        # The receiver requires the marker label to match the Activity session label.
        self.adb_text(
            "shell", "am", "broadcast", "-n", RECEIVER, "-a", action,
            "--es", "automationToken", TOKEN,
            "--es", "automationSessionId", self.session_id,
            "--es", "experimentLabel", self.label,
        )
        try:
            records = self.wait_for(
                lambda current: marker_present(current, self.session_id or "", self.label, expected_state),
                expected_state,
                10,
            )
        except RunnerError:
            if action != ACTION_END:
                raise
            # The host Activity retains the session after it is backgrounded, while
            # a receiver-only end can run in a fresh process with no registry state.
            # Retry through the Activity's onNewIntent contract before declaring the
            # workload boundary missing.
            self.adb_text(
                "shell", "am", "start", "-n", ACTIVITY, "-a", ACTION_STOP,
                "--es", "automationToken", TOKEN,
                "--es", "automationSessionId", self.session_id,
                "--es", "experimentLabel", self.label,
            )
            records = self.wait_for(
                lambda current: marker_present(current, self.session_id or "", self.label, expected_state),
                expected_state,
                30,
            )
        self.records = records
        if expected_state == "workload_started":
            self.marker_started = True
        elif expected_state == "workload_ended":
            self.marker_ended = True

    def screen_size(self) -> tuple[int, int]:
        text = self.adb_text("shell", "wm", "size")
        matches = SCREEN_SIZE.findall(text)
        if not matches:
            raise RunnerError(f"could not parse device screen size from: {text.strip()}")
        overrides = [match for match in matches if match[0] == "Override"]
        kind, width, height = (overrides or matches)[-1]
        return int(width), int(height)

    def input_swipe(self, start_x: int, start_y: int, end_x: int, end_y: int) -> None:
        self.adb_text(
            "shell", "input", "swipe",
            str(start_x), str(start_y), str(end_x), str(end_y), str(self.args.swipe_ms),
        )
        time.sleep(self.args.settle_ms / 1000)

    def enter_mini(self) -> tuple[int, int, int, int]:
        width, height = self.screen_size()
        self.input_swipe(width // 2, height - 2, round(width * 0.9167), round(height * 0.2357))
        frame = self.capture_window("mini-after-entry")
        if frame is None:
            raise RunnerError("QQ mini window did not expose FlexibleTaskCaptionView bounds")
        self.manifest["miniFrame"] = frame
        self.manifest["screenSizeForGestures"] = (width, height)
        return frame

    def capture_screenshot(self, name: str) -> Path:
        path = self.output / f"{name}.png"
        with path.open("wb") as stream:
            result = subprocess.run(
                ["adb", "-s", self.device, "exec-out", "screencap", "-p"],
                stdout=stream,
                stderr=subprocess.PIPE,
            )
        if result.returncode or not path.exists() or path.stat().st_size == 0:
            error = result.stderr.decode("utf-8", errors="replace")
            raise RunnerError(f"screenshot {name} failed: {error.strip()}")
        self.manifest["screenshots"][name] = str(path)
        return path

    def capture_window(self, name: str) -> tuple[int, int, int, int] | None:
        dump = self.adb_text("shell", "dumpsys", "window", "windows")
        path = self.output / f"{name}-window.txt"
        path.write_text(dump, encoding="utf-8")
        self.manifest["windowDumps"][name] = str(path)
        return parse_flexible_frame(dump)

    def capture_activity(self, name: str) -> str:
        dump = self.adb_text("shell", "dumpsys", "activity", "activities")
        path = self.output / f"{name}-activities.txt"
        path.write_text(dump, encoding="utf-8")
        self.manifest["activityDumps"][name] = str(path)
        return dump

    def run_cold_mini(self) -> None:
        self.capture_screenshot("full-before-mini")
        self.capture_window("full-before-mini")
        self.send_marker(ACTION_START, "workload_started")
        self.input_swipe(*self.mini_entry_gesture())
        mini_frame = self.capture_window("mini-after-cold-launch")
        self.capture_screenshot("mini-after-cold-launch")
        self.manifest["miniFrame"] = mini_frame
        self.send_marker(ACTION_END, "workload_ended")
        if mini_frame is None:
            self.failures.append("mini window bounds were missing after cold launch")

    def mini_entry_gesture(self) -> tuple[int, int, int, int]:
        width, height = self.screen_size()
        return width // 2, height - 2, round(width * 0.9167), round(height * 0.2357)

    def run_restore(self) -> None:
        mini_frame = self.enter_mini()
        self.capture_screenshot("mini-before-restore")
        self.capture_window("mini-before-restore")
        self.send_marker(ACTION_START, "workload_started")
        left, top, right, bottom = mini_frame
        width, height = self.screen_size()
        self.input_swipe((left + right) // 2, bottom - 2, (left + right) // 2, height - 2)
        self.capture_screenshot("full-after-restore")
        window_dump = self.adb_text("shell", "dumpsys", "window", "windows")
        window_path = self.output / "full-after-restore-window.txt"
        window_path.write_text(window_dump, encoding="utf-8")
        self.manifest["windowDumps"]["full-after-restore"] = str(window_path)
        activity_dump = self.capture_activity("full-after-restore")
        top_resumed_qq = bool(re.search(r"(?m)^\s*topResumedActivity=.*com\.tencent\.mobileqq", activity_dump))
        fullscreen_mode = "mWindowingMode=fullscreen" in window_dump
        no_mini_caption = parse_flexible_frame(window_dump) is None
        self.manifest["restoreState"] = {
            "qqTopResumed": top_resumed_qq,
            "fullscreenWindowingMode": fullscreen_mode,
            "miniCaptionAbsent": no_mini_caption,
        }
        if not (top_resumed_qq and fullscreen_mode and no_mini_caption):
            self.failures.append("QQ was not verified as fullscreen after restore")
        self.send_marker(ACTION_END, "workload_ended")

    def run_resize(self) -> None:
        if self.args.gesture is None:
            raise RunnerError("resize scenario requires --gesture x1,y1,x2,y2")
        before = self.enter_mini()
        self.capture_screenshot("mini-before-resize")
        self.capture_window("mini-before-resize")
        self.send_marker(ACTION_START, "workload_started")
        self.input_swipe(*self.args.gesture)
        after = self.capture_window("mini-after-resize")
        self.capture_screenshot("mini-after-resize")
        outcome = classify_resize(before, after)
        self.manifest["resize"] = {
            "beforeFrame": before,
            "afterFrame": after,
            "outcome": outcome,
            "gesture": self.args.gesture,
        }
        self.send_marker(ACTION_END, "workload_ended")
        if outcome != "resized":
            self.failures.append(f"gesture result was {outcome}, not resized")

    @staticmethod
    def confirm_scroll_ready() -> None:
        if not sys.stdin.isatty():
            raise RunnerError(
                "scroll scenario requires an interactive terminal to confirm QQ's conversation list is ready"
            )
        print(
            "Wait for QQ's conversation list to finish loading and settle; "
            "press Enter to start the measured scroll window.",
            file=sys.stderr,
        )
        try:
            input()
        except EOFError as error:
            raise RunnerError("scroll readiness confirmation was not received") from error


    def run_scroll(self) -> None:
        width, height = self.screen_size()
        gesture = (
            width // 2,
            round(height * 1800 / 2376),
            width // 2,
            round(height * 650 / 2376),
        )
        self.confirm_scroll_ready()

        self.capture_screenshot("scroll-before")
        self.capture_window("scroll-before")
        self.capture_activity("scroll-before")
        self.send_marker(ACTION_START, "workload_started")
        gestures = []
        for index in range(self.args.scroll_count):
            self.input_swipe(*gesture)
            gestures.append({"index": index + 1, "gesture": gesture})
        self.capture_screenshot("scroll-after")
        self.capture_window("scroll-after")
        self.capture_activity("scroll-after")
        self.manifest["scroll"] = {
            "gestures": gestures,
            "count": len(gestures),
        }
        self.send_marker(ACTION_END, "workload_ended")

    def execute_scenario(self) -> None:
        if self.args.scenario == "cold-mini":
            self.run_cold_mini()
        elif self.args.scenario == "restore":
            self.run_restore()
        elif self.args.scenario == "resize":
            self.run_resize()
        else:
            self.run_scroll()

    def stop_and_export(self) -> None:
        if not self.session_id or self.stopped:
            return
        self.adb_text(
            "shell", "am", "broadcast", "-n", RECEIVER, "-a", ACTION_STOP,
            "--es", "automationToken", TOKEN,
            "--es", "automationSessionId", self.session_id,
            "--es", "experimentLabel", self.label,
        )
        package_timeout = max(45, self.args.session_seconds + 15)
        try:
            records = self.wait_for(
                lambda current: any(
                    record.get("sessionId") == self.session_id and record.get("state") == "package_ready"
                    for record in current
                ),
                "diagnostic package_ready",
                package_timeout,
            )
        except RunnerError:
            # Once the host is backgrounded, a receiver can be recreated without
            # the in-memory session registry. Route the stop through Activity.onNewIntent.
            self.adb_text(
                "shell", "am", "start", "-n", ACTIVITY, "-a", ACTION_STOP,
                "--es", "automationToken", TOKEN,
                "--es", "automationSessionId", self.session_id,
                "--es", "experimentLabel", self.label,
            )
            records = self.wait_for(
                lambda current: any(
                    record.get("sessionId") == self.session_id and record.get("state") == "package_ready"
                    for record in current
                ),
                "diagnostic package_ready after Activity stop fallback",
                max(90, package_timeout),
            )
        package_record = next(
            (record for record in reversed(records)
             if record.get("sessionId") == self.session_id and record.get("zipPath")),
            None,
        )
        if package_record is None:
            raise RunnerError("package_ready status did not include zipPath")
        remote_path = PurePosixPath(package_record["zipPath"])
        expected_parent = PurePosixPath("/data/user/0") / DPIS_PACKAGE / "cache"
        if remote_path.parent != expected_parent or not remote_path.name.endswith(".zip"):
            raise RunnerError(f"refusing unexpected diagnostic ZIP path: {remote_path}")
        local_zip = self.output / "diagnostic.zip"
        with local_zip.open("wb") as stream:
            result = subprocess.run(
                ["adb", "-s", self.device, "exec-out", "run-as", DPIS_PACKAGE,
                 "cat", remote_path.as_posix()],
                stdout=stream,
                stderr=subprocess.PIPE,
            )
        if result.returncode:
            error = result.stderr.decode("utf-8", errors="replace")
            raise RunnerError(f"diagnostic ZIP export failed: {error.strip()}")
        expected_size = int(package_record.get("zipBytes", "-1"))
        actual_size = local_zip.stat().st_size
        digest = sha256_file(local_zip)
        expected_digest = package_record.get("zipSha256", "")
        size_matches = actual_size == expected_size
        digest_matches = bool(expected_digest and digest == expected_digest)
        if not size_matches or not digest_matches:
            raise RunnerError(
                f"diagnostic ZIP integrity mismatch: size {actual_size}/{expected_size}, "
                f"sha256 {digest}/{expected_digest}"
            )
        with zipfile.ZipFile(local_zip) as archive:
            diagnostic_text = archive.read("diagnostic.txt").decode("utf-8", errors="replace")
        available = workload_report_available(diagnostic_text)
        self.manifest["diagnostic"] = {
            "zip": str(local_zip),
            "bytes": actual_size,
            "sha256": digest,
            "workloadAvailable": available,
        }
        if not available:
            raise RunnerError("exported diagnostic.txt did not report automation-workload state=available")
        self.stopped = True

    def finish(self) -> None:
        if self.session_id and self.marker_started and not self.marker_ended:
            try:
                self.send_marker(ACTION_END, "workload_ended")
            except Exception as error:
                self.failures.append(f"best-effort workload end marker failed: {error}")
        if self.session_id and not self.stopped:
            self.stop_and_export()

    def write_manifest(self) -> Path:
        path = self.output / "manifest.json"
        self.manifest["manifest"] = str(path)
        path.write_text(json.dumps(self.manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        return path


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Run marker-verified QQ mini-window regressions over ADB.")
    parser.add_argument("--device", required=True, help="Authorized ADB serial in the 192.168.5.* range")
    parser.add_argument("--scenario", required=True, choices=tuple(SCENARIO_LABELS))
    parser.add_argument("--output", type=Path, required=True, help="Directory for screenshots, dumps, ZIP, and manifest")
    parser.add_argument("--gesture", type=parse_gesture, help="Resize swipe x1,y1,x2,y2; required for resize")
    parser.add_argument("--session-seconds", type=int, default=60)
    parser.add_argument("--no-perfetto", action="store_true", help="Collect route evidence without a performance trace")
    parser.add_argument("--swipe-ms", type=int, default=1000)
    parser.add_argument("--settle-ms", type=int, default=1500)
    parser.add_argument("--scroll-count", type=int, default=10, help="Number of vertical swipes for scroll")
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.scenario == "resize" and args.gesture is None:
        parser.error("--scenario resize requires --gesture x1,y1,x2,y2")
    if args.scenario == "scroll" and args.scroll_count <= 0:
        parser.error("--scroll-count must be positive")
    runner = RegressionRunner(args)
    error: str | None = None
    try:
        runner.validate_device()
        runner.start_session()
        runner.execute_scenario()
    except Exception as exception:
        error = str(exception)
    finally:
        try:
            runner.finish()
        except Exception as exception:
            error = error or str(exception)
        try:
            runner.write_manifest()
        except Exception as exception:
            error = error or str(exception)
    print(json.dumps(runner.manifest, indent=2, ensure_ascii=False))
    if error:
        print(error, file=sys.stderr)
        return 2
    if runner.failures:
        for failure in runner.failures:
            print(failure, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
