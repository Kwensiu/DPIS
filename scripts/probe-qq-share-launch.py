#!/usr/bin/env python3
"""Capture QQ share-launch state without starting the DPIS diagnostic session."""

from __future__ import annotations

import argparse
import subprocess
import sys
import time
from pathlib import Path

DEFAULT_DEVICE = "100.73.133.83:5555"
PACKAGE = "com.tencent.mobileqq"
COMPONENT = "com.tencent.mobileqq/.activity.JumpActivity"
REMOTE_CONFIG = "/data/local/tmp/qq-share-probe.cfg"
REMOTE_TRACE = "/data/local/tmp/qq-share-probe.pftrace"
REMOTE_LOG = "/data/local/tmp/qq-share-probe.log"
CONFIG = """buffers { size_kb: 131072 fill_policy: DISCARD }
duration_ms: 30000
data_sources { config { name: \"linux.ftrace\" ftrace_config {
  ftrace_events: \"sched/sched_switch\"
  ftrace_events: \"sched/sched_wakeup\"
  ftrace_events: \"sched/sched_waking\"
  atrace_categories: \"input\"
  atrace_categories: \"gfx\"
  atrace_categories: \"view\"
  atrace_categories: \"wm\"
  atrace_categories: \"am\"
} } }
data_sources { config { name: \"android.surfaceflinger.frametimeline\" } }
"""


def run_adb(device: str, *args: str, output: Path | None = None) -> bytes:
    command = ["adb", "-s", device, *args]
    if output is None:
        return subprocess.check_output(command, stderr=subprocess.STDOUT)
    with output.open("wb") as stream:
        completed = subprocess.run(command, stdout=stream, stderr=subprocess.STDOUT)
    if completed.returncode != 0:
        raise RuntimeError(f"ADB command failed ({completed.returncode}): {' '.join(command)}")
    return b""


def snapshot(device: str, output: Path, point: str) -> None:
    output.mkdir(parents=True, exist_ok=True)
    run_adb(device, "shell", "date", output=output / f"{point}-date.txt")
    run_adb(device, "shell", "dumpsys", "activity", "top", output=output / f"{point}-activity-top.txt")
    run_adb(device, "shell", "dumpsys", "window", "windows", output=output / f"{point}-window.txt")
    run_adb(device, "shell", "dumpsys", "display", output=output / f"{point}-display.txt")
    run_adb(device, "shell", "wm", "size", output=output / f"{point}-wm-size.txt")
    run_adb(device, "shell", "wm", "density", output=output / f"{point}-wm-density.txt")
    run_adb(device, "shell", "settings", "get", "system", "font_scale", output=output / f"{point}-font-scale.txt")
    try:
        run_adb(device, "shell", "pidof", PACKAGE, output=output / f"{point}-qq-pid.txt")
    except RuntimeError:
        (output / f"{point}-qq-pid.txt").write_text("<not running>\n", encoding="ascii")
    with (output / f"{point}.png").open("wb") as stream:
        completed = subprocess.run(
            ["adb", "-s", device, "exec-out", "screencap", "-p"],
            stdout=stream,
            stderr=subprocess.PIPE,
        )
    if completed.returncode != 0:
        raise RuntimeError(f"screencap failed: {completed.stderr.decode(errors='replace')}")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--device", default=DEFAULT_DEVICE)
    parser.add_argument(
        "--output",
        type=Path,
        default=Path(".tmp/qq-share-probe-20261029-23"),
    )
    args = parser.parse_args()
    output: Path = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    (output / "command-line.txt").write_text(
        f"device={args.device}\npackage={PACKAGE}\ncomponent={COMPONENT}\n"
        "intent=android.intent.action.SEND\ntype=text/plain\ntext=DPIS share probe\n"
        "diagnostic_session=not_started\n",
        encoding="ascii",
    )
    (output / "trace-config.cfg").write_text(CONFIG, encoding="ascii")

    run_adb(args.device, "shell", "am", "force-stop", PACKAGE)
    run_adb(args.device, "push", str(output / "trace-config.cfg"), REMOTE_CONFIG)
    run_adb(args.device, "shell", "rm", "-f", REMOTE_TRACE, REMOTE_LOG)
    snapshot(args.device, output, "00-before")

    trace_process = subprocess.Popen(
        [
            "adb", "-s", args.device, "shell", "perfetto", "--txt",
            "-c", REMOTE_CONFIG, "-o", REMOTE_TRACE,
        ],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    try:
        time.sleep(1.0)
        start_output = run_adb(
            args.device,
            "shell", "am", "start", "-W", "-n", COMPONENT,
            "-a", "android.intent.action.SEND", "-t", "text/plain",
            "--es", "android.intent.extra.TEXT", "DPIS share probe",
        )
        (output / "start-result.txt").write_bytes(start_output)
        started = time.monotonic()
        for point, target_seconds in (("0200", 0.2), ("1000", 1.0), ("3000", 3.0), ("8000", 8.0)):
            remaining = target_seconds - (time.monotonic() - started)
            if remaining > 0:
                time.sleep(remaining)
            snapshot(args.device, output, point)
    finally:
        trace_process.terminate()
        try:
            trace_process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            trace_process.kill()
            trace_process.wait()
        time.sleep(1.0)
        run_adb(args.device, "pull", REMOTE_TRACE, str(output / "perfetto-trace.pftrace"))
        run_adb(args.device, "shell", "am", "force-stop", PACKAGE)
        run_adb(args.device, "shell", "rm", "-f", REMOTE_CONFIG, REMOTE_TRACE, REMOTE_LOG)

    print(output)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (RuntimeError, subprocess.CalledProcessError) as error:
        print(error, file=sys.stderr)
        raise SystemExit(1)
