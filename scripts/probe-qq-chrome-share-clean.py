#!/usr/bin/env python3
"""Clean Chrome -> Android Sharesheet -> QQ share-launch probe."""
from __future__ import annotations

import argparse
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

DEFAULT_DEVICE = "100.73.133.83:5555"
CHROME = "com.android.chrome"
QQ = "com.tencent.mobileqq"
URL = "https://example.com"
REMOTE_CONFIG = "/data/local/tmp/qq-clean-share-probe.cfg"
REMOTE_TRACE = "/data/local/tmp/qq-clean-share-probe.pftrace"
CONFIG = '''buffers { size_kb: 131072 fill_policy: DISCARD }
duration_ms: 20000
data_sources { config { name: "linux.ftrace" ftrace_config {
  ftrace_events: "sched/sched_switch"
  ftrace_events: "sched/sched_wakeup"
  ftrace_events: "sched/sched_waking"
  atrace_categories: "input"
  atrace_categories: "gfx"
  atrace_categories: "view"
  atrace_categories: "wm"
  atrace_categories: "am"
} } }
data_sources { config { name: "android.surfaceflinger.frametimeline" } }
'''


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


def write_adb(device: str, path: Path, *args: str, check: bool = True) -> None:
    path.write_bytes(adb(device, *args, check=check))


def dump_ui(device: str, output: Path) -> list[ET.Element]:
    raw_output = adb(device, "exec-out", "uiautomator", "dump", "/dev/tty")
    text = raw_output.decode(errors="replace")
    start = text.find("<?xml")
    if start < 0:
        raise RuntimeError(f"uiautomator did not return XML: {text[:500]}")
    raw_xml = text[start:]
    end = raw_xml.find("</hierarchy>")
    if end < 0:
        raise RuntimeError(f"uiautomator XML is incomplete: {raw_xml[:500]}")
    raw_xml = raw_xml[: end + len("</hierarchy>")]
    output.write_text(raw_xml, encoding="utf-8")
    return list(ET.fromstring(raw_xml).iter())


def node_bounds(node: ET.Element) -> tuple[int, int, int, int]:
    match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.attrib["bounds"])
    if not match:
        raise RuntimeError(f"invalid UI bounds: {node.attrib.get('bounds')}")
    return tuple(map(int, match.groups()))


def tap_label(
    device: str,
    nodes: list[ET.Element],
    labels: tuple[str, ...],
    description: str,
) -> str:
    for node in nodes:
        value = " ".join((node.attrib.get("text", ""), node.attrib.get("content-desc", "")))
        if any(label in value for label in labels):
            left, top, right, bottom = node_bounds(node)
            x, y = (left + right) // 2, (top + bottom) // 2
            adb(device, "shell", "input", "tap", str(x), str(y))
            return f"{description}: {value.strip()} @ {x},{y} bounds={node.attrib['bounds']}"
    raise RuntimeError(f"could not find {description}: {labels}")


def snapshot(device: str, output: Path, label: str) -> None:
    write_adb(device, output / f"{label}-date.txt", "shell", "date")
    write_adb(device, output / f"{label}-activity-top.txt", "shell", "dumpsys", "activity", "top")
    write_adb(device, output / f"{label}-window.txt", "shell", "dumpsys", "window", "windows")
    write_adb(device, output / f"{label}-display.txt", "shell", "dumpsys", "display")
    write_adb(device, output / f"{label}-wm-size.txt", "shell", "wm", "size")
    write_adb(device, output / f"{label}-wm-density.txt", "shell", "wm", "density")
    write_adb(device, output / f"{label}-font-scale.txt", "shell", "settings", "get", "system", "font_scale")
    write_adb(device, output / f"{label}-qq-pid.txt", "shell", "pidof", QQ, check=False)
    (output / f"{label}.png").write_bytes(adb(device, "exec-out", "screencap", "-p"))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--device", default=DEFAULT_DEVICE)
    parser.add_argument("--output", type=Path, default=Path(".tmp/qq-clean-share-probe"))
    args = parser.parse_args()
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    (output / "trace-config.cfg").write_text(CONFIG, encoding="ascii")
    (output / "metadata.txt").write_text(
        f"device={args.device}\nsource=Chrome\nurl={URL}\n"
        "route=Chrome menu Share -> system sharesheet -> QQ -> send to my computer\n"
        "dpis_diagnostic_started=false\n",
        encoding="ascii",
    )

    trace_process: subprocess.Popen[bytes] | None = None
    actions: list[str] = []
    try:
        adb(args.device, "shell", "am", "force-stop", QQ)
        adb(args.device, "shell", "am", "force-stop", CHROME)
        adb(args.device, "push", str(output / "trace-config.cfg"), REMOTE_CONFIG)
        adb(args.device, "shell", "rm", "-f", REMOTE_TRACE)
        trace_process = subprocess.Popen(
            ["adb", "-s", args.device, "shell", "perfetto", "--txt", "-c", REMOTE_CONFIG, "-o", REMOTE_TRACE],
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
        )
        time.sleep(1.0)

        adb(args.device, "shell", "am", "start", "-W", "-n", "com.android.chrome/com.google.android.apps.chrome.Main", "-d", URL)
        time.sleep(1.5)
        snapshot(args.device, output, "00-chrome-before-share")
        nodes = dump_ui(args.device, output / "01-chrome-ui.xml")
        actions.append(tap_label(args.device, nodes, ("自定义及控制 Google Chrome", "Customize and control"), "Chrome menu"))

        time.sleep(0.6)
        nodes = dump_ui(args.device, output / "02-chrome-menu-ui.xml")
        actions.append(tap_label(args.device, nodes, ("分享…", "分享", "Share"), "Chrome share"))

        time.sleep(1.0)
        snapshot(args.device, output, "03-system-sharesheet-before-qq")
        nodes = dump_ui(args.device, output / "04-system-sharesheet-ui.xml")
        actions.append(tap_label(args.device, nodes, ("QQ",), "QQ target"))

        time.sleep(1.0)
        snapshot(args.device, output, "05-qq-menu-before-send")
        nodes = dump_ui(args.device, output / "06-qq-menu-ui.xml")
        actions.append(tap_label(args.device, nodes, ("发送到我的电脑",), "QQ send to my computer"))
        (output / "actions.txt").write_text("\n".join(actions) + "\n", encoding="utf-8")

        action_start = time.monotonic()
        for label, target_seconds in (("07-t0200", 0.2), ("08-t1000", 1.0), ("09-t3000", 3.0), ("10-t8000", 8.0)):
            delay = target_seconds - (time.monotonic() - action_start)
            if delay > 0:
                time.sleep(delay)
            snapshot(args.device, output, label)

        print(output)
        return 0
    finally:
        if trace_process is not None:
            try:
                trace_process.wait(timeout=22)
            except subprocess.TimeoutExpired:
                trace_process.terminate()
                trace_process.wait(timeout=5)
        time.sleep(1.0)
        adb(args.device, "pull", REMOTE_TRACE, str(output / "perfetto-trace.pftrace"), check=False)
        adb(args.device, "shell", "am", "force-stop", QQ, check=False)
        adb(args.device, "shell", "am", "force-stop", CHROME, check=False)
        adb(args.device, "shell", "rm", "-f", REMOTE_CONFIG, REMOTE_TRACE, check=False)


if __name__ == "__main__":
    raise SystemExit(main())
