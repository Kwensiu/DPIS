#!/usr/bin/env python3
"""Capture a direct QQ launcher baseline without DPIS diagnostic transport."""
from __future__ import annotations

import subprocess
import time
from pathlib import Path

DEVICE = "100.73.133.83:5555"
PACKAGE = "com.tencent.mobileqq"
COMPONENT = "com.tencent.mobileqq/.activity.SplashActivity"
OUTPUT = Path(".tmp/qq-direct-launch-baseline-20261030-00").resolve()


def adb(*args: str, check: bool = True) -> bytes:
    result = subprocess.run(
        ["adb", "-s", DEVICE, *args],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    if check and result.returncode != 0:
        raise RuntimeError(result.stdout.decode(errors="replace"))
    return result.stdout


def snapshot(label: str) -> None:
    for name, args in {
        "activity-top": ("shell", "dumpsys", "activity", "top"),
        "window": ("shell", "dumpsys", "window", "windows"),
        "display": ("shell", "dumpsys", "display"),
        "wm-size": ("shell", "wm", "size"),
        "wm-density": ("shell", "wm", "density"),
        "font-scale": ("shell", "settings", "get", "system", "font_scale"),
        "pid": ("shell", "pidof", PACKAGE),
    }.items():
        (OUTPUT / f"{label}-{name}.txt").write_bytes(adb(*args, check=False))
    (OUTPUT / f"{label}.png").write_bytes(adb("exec-out", "screencap", "-p"))
    xml = adb("exec-out", "uiautomator", "dump", "/dev/tty", check=False).decode(errors="replace")
    start = xml.find("<?xml")
    end = xml.find("</hierarchy>", start)
    if start >= 0 and end >= 0:
        (OUTPUT / f"{label}-ui.xml").write_text(xml[start:end + len("</hierarchy>")], encoding="utf-8")


OUTPUT.mkdir(parents=True, exist_ok=True)
(OUTPUT / "metadata.txt").write_text(
    f"device={DEVICE}\ncomponent={COMPONENT}\ndpis_diagnostic_started=false\n",
    encoding="ascii",
)
adb("shell", "am", "force-stop", PACKAGE)
adb("shell", "am", "force-stop", "com.android.chrome")
adb("shell", "am", "start", "-W", "-n", COMPONENT)
start = time.monotonic()
for label, seconds in (("t0200", 0.2), ("t1000", 1.0), ("t3000", 3.0), ("t8000", 8.0)):
    delay = seconds - (time.monotonic() - start)
    if delay > 0:
        time.sleep(delay)
    snapshot(label)
adb("shell", "am", "force-stop", PACKAGE)
print(OUTPUT)
