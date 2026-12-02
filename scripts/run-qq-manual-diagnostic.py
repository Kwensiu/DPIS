#!/usr/bin/env python3
"""Capture DPIS diagnostics while reproducing a QQ issue.

By default the script stops QQ and resolves its launcher activity before capture.
Use --nokill to attach to an already-running session without restarting QQ.
"""
from __future__ import annotations

import argparse
import json
import shlex
import subprocess
import time
import uuid
from datetime import datetime
from pathlib import Path

QQ = "com.tencent.mobileqq"
def resolve_qq_launcher(device: str) -> str | None:
    raw = adb(
        device,
        "shell",
        "cmd",
        "package",
        "resolve-activity",
        "--brief",
        "-a",
        "android.intent.action.MAIN",
        "-c",
        "android.intent.category.LAUNCHER",
        QQ,
        check=False,
    ).decode(errors="replace")
    for line in reversed(raw.splitlines()):
        component = line.strip()
        if component and "/" in component:
            return component
    return None

DIAGNOSTIC_DIR = "/data/local/tmp/dpis-feedback-diagnostic"
MARKER_FILE = f"{DIAGNOSTIC_DIR}/active-session"
SESSION_PROPERTY = "debug.dpis.diag.session"
EVENT_SUFFIX = "-runtime-events.jsonl"
QQ_LAUNCH_WAIT_SECONDS = 15
REMOTE_TRACE = "/data/local/tmp/dpis-manual-qq.pftrace"
REMOTE_CONFIG = "/data/local/tmp/dpis-manual-qq.cfg"

PERFETTO_CONFIG_TEMPLATE = '''buffers { size_kb: 131072 fill_policy: DISCARD }
duration_ms: __DURATION_MS__
data_sources { config { name: "linux.ftrace" ftrace_config {
__KERNEL_EVENTS__
  atrace_categories: "gfx"
  atrace_categories: "input"
} } }
data_sources { config { name: "android.surfaceflinger.frametimeline" } }
'''


def perfetto_config(duration_seconds: int, kernel_events: list[str]) -> str:
    event_lines = "\n".join(
        f'  ftrace_events: "{event}"' for event in kernel_events
    )
    return PERFETTO_CONFIG_TEMPLATE.replace(
        "__DURATION_MS__",
        str(duration_seconds * 1000),
    ).replace("__KERNEL_EVENTS__", event_lines)


def available_kernel_events(device: str) -> list[str]:
    candidates = (
        "sched/sched_switch",
        "sched/sched_wakeup",
        "sched/sched_waking",
        "signal/signal_generate",
        "signal/signal_deliver",
        "sched/sched_process_exit",
        "oom/oom_kill",
    )
    available = []
    for event in candidates:
        event_format = f"/sys/kernel/tracing/events/{event}/format"
        result = root(
            device,
            f"test -r {shlex.quote(event_format)} && echo available",
            check=False,
        ).decode(errors="replace")
        if "available" in result.split():
            available.append(event)
    return available

def adb(device: str, *args: str, check: bool = True) -> bytes:
    result = subprocess.run(
        ["adb", "-s", device, *args],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    if check and result.returncode != 0:
        raise RuntimeError(
            f"adb failed ({result.returncode}): {' '.join(args)}\n"
            f"{result.stdout.decode(errors='replace')}"
        )
    return result.stdout


def root(device: str, command: str, check: bool = True) -> bytes:
    return adb(device, "shell", "su", "-c", command, check=check)


def process_state(device: str) -> dict[str, list[str]]:
    state = {}
    for process_name in (QQ, f"{QQ}:MSF", f"{QQ}:mini3"):
        raw = adb(device, "shell", "pidof", process_name, check=False)
        state[process_name] = sorted(raw.decode(errors="replace").split())
    return state


def wait_for_qq(device: str, timeout_seconds: int = QQ_LAUNCH_WAIT_SECONDS) -> dict[str, list[str]]:
    deadline = time.monotonic() + timeout_seconds
    state = process_state(device)
    while not state[QQ] and time.monotonic() < deadline:
        time.sleep(0.5)
        state = process_state(device)
    return state


def write_snapshot(device: str, output: Path, label: str) -> None:
    (output / f"{label}-date").write_bytes(adb(device, "shell", "date", check=False))
    (output / f"{label}.png").write_bytes(adb(device, "exec-out", "screencap", "-p"))
    commands = {
        "activity.txt": ("shell", "dumpsys", "activity", "top"),
        "activities.txt": ("shell", "dumpsys", "activity", "activities"),
        "recents.txt": ("shell", "dumpsys", "activity", "recents"),
        "activity-processes.txt": ("shell", "dumpsys", "activity", "processes"),
        "exit-info.txt": ("shell", "dumpsys", "activity", "exit-info", QQ),
        "window.txt": ("shell", "dumpsys", "window", "windows"),
        "window-displays.txt": ("shell", "dumpsys", "window", "displays"),
        "display.txt": ("shell", "dumpsys", "display"),
        "qq-pid.txt": ("shell", "pidof", QQ),
        "qq-msf-pid.txt": ("shell", "pidof", f"{QQ}:MSF"),
        "qq-mini3-pid.txt": ("shell", "pidof", f"{QQ}:mini3"),
    }
    for suffix, command in commands.items():
        (output / f"{label}-{suffix}").write_bytes(adb(device, *command, check=False))
    activity = (output / f"{label}-activity.txt").read_bytes()
    window = (output / f"{label}-window.txt").read_bytes()
    package_marker = QQ.encode()
    (output / f"{label}-qq-activity.txt").write_bytes(
        b"\n".join(line for line in activity.splitlines() if package_marker in line)
    )
    (output / f"{label}-qq-window.txt").write_bytes(
        b"\n".join(line for line in window.splitlines() if package_marker in line)
    )
    ui = adb(device, "exec-out", "uiautomator", "dump", "/dev/tty", check=False)
    (output / f"{label}-ui.xml").write_bytes(ui)


def pull_lsposed_logs(device: str, output: Path) -> None:
    listing = root(device, f"ls -1t /data/adb/lspd/log/modules_*.log /data/adb/lspd/log/verbose_*.log 2>/dev/null", check=False)
    names = [line.strip() for line in listing.decode(errors="replace").splitlines() if line.strip()]
    for name in names[:2]:
        safe_name = Path(name).name.replace(":", "_")
        content = adb(device, "exec-out", "su", "-c", f"cat {shlex.quote(name)}", check=False)
        (output / safe_name).write_bytes(content.replace(b"\x00", b""))


def next_output_dir(root: Path) -> Path:
    """Choose the next dated diagnostic directory without overwriting evidence."""
    prefix = f"qq-manual-diagnostic-{datetime.now():%Y%m%d}-"
    candidates = []
    for path in root.parent.glob(f"{prefix}*"):
        if not path.is_dir() or not path.name.startswith(prefix):
            continue
        suffix = path.name[len(prefix):]
        if suffix.isdigit():
            candidates.append(int(suffix))
    number = max(candidates, default=0) + 1
    return root.parent / f"{prefix}{number:02d}"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--device", default="192.168.5.130:5555")
    parser.add_argument(
        "-t",
        type=int,
        default=120,
        metavar="SECONDS",
        help="manual capture duration in seconds (default: 120)",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=None,
        help="explicit output directory; otherwise create the next dated .tmp directory",
    )
    parser.add_argument(
        "--nokill",
        action="store_true",
        help="do not force-stop QQ before or after capture",
    )
    parser.add_argument(
        "--snapshot-interval",
        type=int,
        default=10,
        metavar="SECONDS",
        help="interval between periodic state snapshots (default: 10)",
    )
    args = parser.parse_args()
    if args.t <= 0:
        raise SystemExit("-t must be positive")
    if args.snapshot_interval <= 0:
        raise SystemExit("--snapshot-interval must be positive")

    output = (args.output or next_output_dir(Path(".tmp/qq-manual-diagnostic"))).resolve()
    if output.exists() and any(output.iterdir()):
        raise SystemExit(f"output directory is not empty: {output}")
    output.mkdir(parents=True, exist_ok=True)
    session_id = str(uuid.uuid4())
    event_path = f"{DIAGNOSTIC_DIR}/{session_id}{EVENT_SUFFIX}"
    kernel_events = available_kernel_events(args.device)
    metadata = {
        "device": args.device,
        "package": QQ,
        "durationSeconds": args.t,
        "snapshotIntervalSeconds": args.snapshot_interval,
        "killTargetBeforeCapture": not args.nokill,
        "killTargetAfterCapture": not args.nokill,
        "sessionId": session_id,
        "startedAtEpoch": time.time(),
        "manualWorkload": "user-controlled QQ share -> fullscreen -> interaction",
        "diagnosticProtocol": "DPIS RuntimeTransport marker/property",
        "processLifecycle": "poll pidof for main, MSF, and mini3; snapshot on PID changes",
        "snapshotArtifacts": "date and screenshot first; then activity, recents, window/display, process and UI dumps",
        "logcat": "stream all buffers from current tail through cleanup",
        "perfettoProfile": "scheduler/thread-state, gfx/input, frame timeline, process lifecycle; 128MiB discard",
        "kernelTraceEvents": kernel_events,
    }
    perfetto_config_text = perfetto_config(args.t, kernel_events)
    (output / "metadata.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    (output / "perfetto.cfg").write_text(perfetto_config_text, encoding="ascii")

    setup = (
        f"mkdir -p {shlex.quote(DIAGNOSTIC_DIR)} && "
        # Some device builds allow the marker/property but deny app-process
        # writes under /data/local/tmp. Keep the session alive so LSPosed and
        # full logcat still provide direct callback evidence in that case.
        f"(: > {shlex.quote(event_path)} && chmod 666 {shlex.quote(event_path)}) || true; "
        f"(printf '%s\\n' {shlex.quote(event_path)} > {shlex.quote(MARKER_FILE)}) || true; "
        f"setprop {shlex.quote(SESSION_PROPERTY)} {shlex.quote(session_id)} && "
        f"printf %s {shlex.quote(perfetto_config_text)} > {shlex.quote(REMOTE_CONFIG)} && "
        f"rm -f {shlex.quote(REMOTE_TRACE)}"
    )
    cleanup = (
        f": > {shlex.quote(event_path)}; "
        f"if [ \"$(cat {shlex.quote(MARKER_FILE)} 2>/dev/null)\" = {shlex.quote(event_path)} ]; then rm -f {shlex.quote(MARKER_FILE)}; fi; "
        f"if [ \"$(getprop {shlex.quote(SESSION_PROPERTY)} 2>/dev/null)\" = {shlex.quote(session_id)} ]; then setprop {shlex.quote(SESSION_PROPERTY)} ''; fi; "
        f"rm -f {shlex.quote(REMOTE_CONFIG)} {shlex.quote(REMOTE_TRACE)}"
    )

    logcat_file = None
    logcat = None
    try:
        markers_path = output / "session-markers.jsonl"
        logcat_file = (output / "logcat.txt").open("wb")
        logcat = subprocess.Popen(
            ["adb", "-s", args.device, "logcat", "-T", "1", "-b", "all", "-v", "threadtime"],
            stdout=logcat_file,
            stderr=subprocess.STDOUT,
        )
        with markers_path.open("w", encoding="utf-8") as markers_file:
            def mark(name: str) -> None:
                markers_file.write(json.dumps({
                    "name": name,
                    "epoch": time.time(),
                    "deviceTime": adb(args.device, "shell", "date", check=False).decode(errors="replace").strip(),
                }, separators=(",", ":")) + "\n")
                markers_file.flush()

            if not args.nokill:
                mark("force_stop_start")
                adb(args.device, "shell", "am", "force-stop", QQ)
                mark("force_stop_end")
            else:
                mark("force_stop_skipped")
            root(args.device, setup)
            mark("capture_ready")
            if not args.nokill:
                mark("qq_launch_start")
                launcher = resolve_qq_launcher(args.device)
                if launcher is None:
                    mark("qq_launcher_unavailable")
                    print(
                        "Warning: Android did not resolve a QQ MAIN/LAUNCHER activity; "
                        "capture continues without auto-launch.",
                        flush=True,
                    )
                else:
                    mark("qq_launcher_resolved:" + launcher)
                    adb(
                        args.device,
                        "shell",
                        "am",
                        "start",
                        "-n",
                        launcher,
                    )
                    mark("qq_launch_end")
                    launch_state = wait_for_qq(args.device)
                    if launch_state[QQ]:
                        mark("qq_launch_ready")
                        print(
                            f"QQ started automatically; main PID(s): {' '.join(launch_state[QQ])}",
                            flush=True,
                        )
                    else:
                        mark("qq_launch_timeout")
                        print(
                            "Warning: QQ launcher returned, but no main PID appeared within "
                            f"{QQ_LAUNCH_WAIT_SECONDS}s.",
                            flush=True,
                        )
        trace = subprocess.Popen(
            [
                "adb", "-s", args.device, "shell", "su", "-c",
                f"perfetto --txt -c {shlex.quote(REMOTE_CONFIG)} -o {shlex.quote(REMOTE_TRACE)}",
            ],
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
        )
        with (output / "process-lifecycle.jsonl").open("w", encoding="utf-8") as lifecycle_file:
            previous_processes = None
            lifecycle_sequence = 0
            snapshot_sequence = 0
            next_snapshot_at = 0.0
            state = "without stopping QQ" if args.nokill else "after stopping QQ"
            print(f"Manual diagnostic is running {state} for {args.t} seconds.", flush=True)
            instruction = (
                "Reproduce the share/fullscreen problem now."
                if args.nokill
                else "QQ has been started automatically; reproduce the share/fullscreen problem now."
            )
            print(instruction, flush=True)
            print(f"output={output}", flush=True)
            print(f"remaining={args.t}s", flush=True)
            deadline = time.monotonic() + args.t
            progress_width = 30
            while True:
                remaining_seconds = deadline - time.monotonic()
                if remaining_seconds <= 0:
                    break
                current_processes = process_state(args.device)
                now = time.monotonic()
                if current_processes != previous_processes:
                    lifecycle_sequence += 1
                    lifecycle_file.write(json.dumps({
                        "sequence": lifecycle_sequence,
                        "epoch": time.time(),
                        "deviceTime": adb(args.device, "shell", "date", check=False).decode(errors="replace").strip(),
                        "processes": current_processes,
                    }, separators=(",", ":")) + "\n")
                    lifecycle_file.flush()
                    write_snapshot(args.device, output, f"process-{lifecycle_sequence:03d}")
                    print(f"process change {lifecycle_sequence}: {current_processes}", flush=True)
                    previous_processes = current_processes
                    next_snapshot_at = now + args.snapshot_interval
                elif now >= next_snapshot_at:
                    snapshot_sequence += 1
                    write_snapshot(args.device, output, f"periodic-{snapshot_sequence:03d}")
                    next_snapshot_at = now + args.snapshot_interval
                remaining = max(0, int(remaining_seconds + 0.999))
                elapsed = args.t - remaining
                filled = min(progress_width, int(progress_width * elapsed / args.t))
                bar = "#" * filled + "-" * (progress_width - filled)
                print(f"\r[{bar}] {remaining:>3}s remaining", end="", flush=True)
                time.sleep(max(0.0, min(1.0, deadline - time.monotonic())))
            print(flush=True)

        write_snapshot(args.device, output, "after-capture")
        event_data = root(args.device, f"cat {shlex.quote(event_path)} 2>/dev/null", check=False)
        (output / "runtime-events.jsonl").write_bytes(event_data)
        try:
            trace.wait(timeout=30)
        except subprocess.TimeoutExpired:
            print("Perfetto did not exit after the capture window; stopping the local adb session and pulling the trace.", flush=True)
            trace.terminate()
            try:
                trace.wait(timeout=5)
            except subprocess.TimeoutExpired:
                trace.kill()
                trace.wait(timeout=5)
        trace_data = adb(args.device, "exec-out", "su", "-c", f"cat {shlex.quote(REMOTE_TRACE)}", check=False)
        (output / "perfetto-trace.pftrace").write_bytes(trace_data)
        pull_lsposed_logs(args.device, output)
        print(output, flush=True)
        return 0
    finally:
        if logcat is not None:
            logcat.terminate()
            try:
                logcat.wait(timeout=5)
            except subprocess.TimeoutExpired:
                logcat.kill()
                logcat.wait(timeout=5)
        if logcat_file is not None:
            logcat_file.close()
        root(args.device, cleanup, check=False)
        if not args.nokill:
            adb(args.device, "shell", "am", "force-stop", QQ, check=False)


if __name__ == "__main__":
    raise SystemExit(main())
