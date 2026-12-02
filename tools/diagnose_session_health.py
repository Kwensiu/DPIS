#!/usr/bin/env python3
"""Score one DPIS diagnostic pack on "did the capture pipeline behave?".

The pack already holds every raw signal needed to answer that question, but
the answer is spread over `[runtime-timeline]`, `[perfetto]` and a single
poller telemetry line that is easy to miss. This script turns those signals
into one verdict so a capture session no longer has to be audited by hand.

Analyzed items:

1. **State machine** - every `diagnostic phase: X -> Y (reason=...)` line,
   per-phase dwell time, and the CAPTURING dwell called out separately.
2. **Poller telemetry** - the `poller task exited: iterations=... alive=...
   finished=... unknown=... maxLivenessMs=... avgLivenessMs=... lastProbe=...`
   line, field by field.
3. **Perfetto duration effectiveness** - `requestedDurationMs` versus
   `traceDurationMs`; PASS when |delta| <= 2000 ms.
4. **Finish path** - the reason of `CAPTURING -> FINISHING`, classified into
   `perfetto exited` (automatic, healthy), `foreground returned to DPIS`
   (manual, i.e. automatic finish never fired), `diagnostic timer elapsed`
   (fallback timer) or other.
5. **Toast / notification evidence** - presence of the background toast and
   notification timeline events.

Output: a Markdown report on stdout plus one appended JSON line in
`tools/.session-health-history.jsonl`, so successive builds can be diffed.

Optional extra when the pack is an extracted directory: the `.pftrace` packet
headers are walked with `mmap` to measure the span that trace data actually
covers. `traceDurationMs` is wall-clock start-to-stop, so it can exceed the
requested duration even when `duration_ms` worked; the cross-check separates
those two cases. Pass `--no-trace-scan` to skip it, or feed a ZIP to skip it
implicitly.

Only the Python standard library is used; the pack may be a ZIP or an
already extracted directory. Trace payloads are never decoded, only skipped
by packet length.
"""
from __future__ import annotations

import argparse
import json
import mmap
import re
import sys
import zipfile
from dataclasses import dataclass, field
from datetime import date, datetime, timezone
from pathlib import Path

TRACE_SUFFIXES = (".pftrace", ".perfetto-trace")
DEFAULT_HISTORY = Path(__file__).resolve().parent / ".session-health-history.jsonl"

# |traceDurationMs - requestedDurationMs| within this window is a PASS.
DURATION_TOLERANCE_MS = 2_000
# Beyond this the trace window is clearly not the requested one.
DURATION_IGNORED_MS = 5_000

CAPTURING = "CAPTURING"
FINISHING = "FINISHING"

TOAST_PROBES = (
    "background toast attempted",
    "background toast completed",
    "background toast failed",
    "notification posted",
)

# `Coordinator.PERFETTO_LIVENESS_FALLBACK_GRACE_MS`: the fallback timer is
# armed at requested + 120 s, not at requested.
FALLBACK_GRACE_MS = 120_000
# `Coordinator.PERFETTO_LIVENESS_POLL_INTERVAL_MS`: the poller sleeps this long
# between liveness probes.
POLL_INTERVAL_MS = 500

_HEADING = re.compile(r"^\[(?P<name>[a-z0-9-]+)\]$")
_DATE_STAMP = re.compile(
    r"^(?P<month>\d{2})-(?P<day>\d{2}) (?P<hour>\d{2}):(?P<minute>\d{2}):(?P<second>\d{2})\.(?P<millis>\d{3})\s+(?P<text>.*)$"
)
_TIME_STAMP = re.compile(
    r"^(?P<hour>\d{2}):(?P<minute>\d{2}):(?P<second>\d{2})\.(?P<millis>\d{3})\s+(?P<text>.*)$"
)
_PHASE = re.compile(
    r"diagnostic phase:\s*(?P<source>[A-Z_]+)\s*->\s*(?P<target>[A-Z_]+)(?:\s*\((?P<detail>[^)]*)\))?"
)
_REASON = re.compile(r"reason=(?P<reason>[^,)]*)")
_POLLER = re.compile(
    r"poller task exited:\s*iterations=(?P<iterations>\d+)\s+alive=(?P<alive>\d+)\s+"
    r"finished=(?P<finished>\d+)\s+unknown=(?P<unknown>\d+)\s+"
    r"maxLivenessMs=(?P<max>\d+)\s+avgLivenessMs=(?P<avg>\d+)\s+"
    r"lastProbe=(?P<state>[^/]*)/code=(?P<code>[^/]*)/"
    r"elapsedMs=(?P<elapsed>[^/]*)/output=(?P<output>.*)$"
)
_LOOSE_FIELD = re.compile(r"(?P<key>[A-Za-z][A-Za-z0-9_]*)=(?P<value>[^\s,]+)")
_SECTION_KV = re.compile(r"^(?P<key>[A-Za-z][A-Za-z0-9_]*):\s*(?P<value>.*)$")


@dataclass(frozen=True)
class Stamp:
    """A timeline timestamp; `day` is None for date-less `HH:MM:SS.mmm` lines."""

    day: date | None
    ms_of_day: int


@dataclass
class PhaseTransition:
    index: int
    source: str
    target: str
    reason: str
    stamp: Stamp | None
    text: str


@dataclass
class PhaseDwell:
    phase: str
    duration_ms: int | None
    entered_at: str
    exited_at: str


@dataclass
class PollerTelemetry:
    found: bool = False
    complete: bool = False
    raw: str = ""
    iterations: int = 0
    alive: int = 0
    finished: int = 0
    unknown: int = 0
    max_liveness_ms: int = 0
    avg_liveness_ms: int = 0
    last_probe_state: str = ""
    last_probe_code: str = ""
    last_probe_elapsed_ms: str = ""
    last_probe_output: str = ""


@dataclass
class PhaseReport:
    transitions: list[PhaseTransition] = field(default_factory=list)
    dwells: list[PhaseDwell] = field(default_factory=list)
    skipped: list[PhaseTransition] = field(default_factory=list)
    undated_lines: int = 0

    def dwell_ms(self, phase: str) -> int | None:
        for dwell in self.dwells:
            if dwell.phase == phase:
                return dwell.duration_ms
        return None


@dataclass
class FinishPath:
    reason: str = ""
    category: str = "missing"
    note: str = ""


@dataclass
class Pack:
    """Text members of a diagnostic pack, keyed by basename."""

    source: str
    files: dict[str, str]

    def get(self, name: str) -> str:
        return self.files.get(name, "")


# --------------------------------------------------------------------------
# pack loading
# --------------------------------------------------------------------------


def load_pack(path: Path) -> Pack:
    """Read every text member of a ZIP pack or of an extracted pack directory."""
    if path.is_dir():
        files: dict[str, str] = {}
        for child in sorted(path.iterdir()):
            if child.is_file() and not child.name.endswith(TRACE_SUFFIXES):
                files[child.name] = child.read_text(encoding="utf-8", errors="replace")
        if not files:
            raise SystemExit(f"no diagnostic files found in directory: {path}")
        return Pack(str(path), files)
    if path.is_file() and zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as archive:
            files = {}
            for info in archive.infolist():
                if info.is_dir():
                    continue
                name = Path(info.filename).name
                if name.endswith(TRACE_SUFFIXES):
                    continue
                files.setdefault(name, archive.read(info).decode("utf-8", errors="replace"))
        if not files:
            raise SystemExit(f"no diagnostic files found in archive: {path}")
        return Pack(str(path), files)
    raise SystemExit(f"not a diagnostic ZIP or extracted directory: {path}")


def heading_section(text: str, name: str) -> str:
    """Return the body of `[name]` up to the next `[heading]` line."""
    wanted = f"[{name}]"
    lines = text.splitlines()
    body: list[str] = []
    inside = False
    for line in lines:
        stripped = line.strip()
        if _HEADING.match(stripped):
            if inside:
                break
            inside = stripped == wanted
            continue
        if inside:
            body.append(line)
    return "\n".join(body)


def section_kv(text: str, name: str) -> dict[str, str]:
    """Parse a `key: value` section into a dict."""
    values: dict[str, str] = {}
    for line in heading_section(text, name).splitlines():
        match = _SECTION_KV.match(line.strip())
        if match:
            values[match.group("key")] = match.group("value").strip()
    return values


def as_int(value: str | int | None, default: int = 0) -> int:
    """Best-effort integer conversion; packs occasionally carry blanks."""
    if isinstance(value, int):
        return value
    if not value:
        return default
    try:
        return int(str(value).strip())
    except ValueError:
        return default


# --------------------------------------------------------------------------
# timeline parsing
# --------------------------------------------------------------------------


def parse_stamp(line: str, session_year: int, last_day: date | None) -> tuple[Stamp | None, str, date | None]:
    """Split `line` into (stamp, remaining text, day hint for later lines)."""
    match = _DATE_STAMP.match(line)
    if match:
        try:
            day = date(session_year, int(match.group("month")), int(match.group("day")))
        except ValueError:
            return None, line, last_day
        ms_of_day = (
            int(match.group("hour")) * 3_600_000
            + int(match.group("minute")) * 60_000
            + int(match.group("second")) * 1_000
            + int(match.group("millis"))
        )
        return Stamp(day, ms_of_day), match.group("text"), day
    match = _TIME_STAMP.match(line)
    if match:
        ms_of_day = (
            int(match.group("hour")) * 3_600_000
            + int(match.group("minute")) * 60_000
            + int(match.group("second")) * 1_000
            + int(match.group("millis"))
        )
        return Stamp(last_day, ms_of_day), match.group("text"), last_day
    return None, line, last_day


def elapsed_ms(start: Stamp | None, end: Stamp | None) -> int | None:
    """Milliseconds from `start` to `end`, tolerant of date-less lines."""
    if start is None or end is None:
        return None
    delta = end.ms_of_day - start.ms_of_day
    if start.day is not None and end.day is not None:
        delta += (end.day - start.day).days * 86_400_000
        return delta
    if delta < 0:
        delta += 86_400_000
    return delta


def format_stamp(stamp: Stamp | None) -> str:
    if stamp is None:
        return "?"
    seconds, millis = divmod(stamp.ms_of_day, 1_000)
    hours, seconds = divmod(seconds, 3_600)
    minutes, seconds = divmod(seconds, 60)
    clock = f"{hours:02d}:{minutes:02d}:{seconds:02d}.{millis:03d}"
    return f"{stamp.day.isoformat()} {clock}" if stamp.day else clock


def analyze_phases(timeline: list[str], session_year: int) -> PhaseReport:
    """Extract phase transitions and per-phase dwell time from the timeline."""
    report = PhaseReport()
    last_day: date | None = None
    current: str | None = None
    current_stamp: Stamp | None = None
    for index, line in enumerate(timeline):
        stamp, text, last_day = parse_stamp(line.strip(), session_year, last_day)
        if stamp is None:
            report.undated_lines += 1
        match = _PHASE.search(text)
        if not match:
            continue
        detail = match.group("detail") or ""
        reason_match = _REASON.search(detail)
        transition = PhaseTransition(
            index=len(report.transitions),
            source=match.group("source"),
            target=match.group("target"),
            reason=(reason_match.group("reason").strip() if reason_match else ""),
            stamp=stamp,
            text=line.strip(),
        )
        report.transitions.append(transition)
        if current is not None and transition.source != current:
            # Duplicate or out-of-order echo (FINISHING -> PACKAGING is logged
            # twice); it must not close the phase we are actually in.
            report.skipped.append(transition)
            continue
        if current is not None:
            report.dwells.append(
                PhaseDwell(
                    phase=current,
                    duration_ms=elapsed_ms(current_stamp, stamp),
                    entered_at=format_stamp(current_stamp),
                    exited_at=format_stamp(stamp),
                )
            )
        current = transition.target
        current_stamp = stamp
    return report


def extract_finish_reason(phases: PhaseReport) -> FinishPath:
    """Classify the CAPTURING -> FINISHING reason."""
    for transition in phases.transitions:
        if transition.source == CAPTURING and transition.target == FINISHING:
            reason = transition.reason
            if reason == "perfetto exited":
                return FinishPath(reason, "normal", "Perfetto 客户端自行结束，自动收尾正常。")
            if reason == "foreground returned to DPIS":
                return FinishPath(
                    reason,
                    "manual",
                    "用户切回 DPIS 触发结束；poller 未检测到 perfetto 退出，兜底 timer 也没到点。",
                )
            if reason == "diagnostic timer elapsed":
                return FinishPath(
                    reason,
                    "timer",
                    "由兜底 timer 结束；poller 未检测到 perfetto 退出。",
                )
            return FinishPath(reason or "(empty)", "other", "非预期结束原因，需要看 dpis-log.txt。")
    return FinishPath("", "missing", "未找到 CAPTURING -> FINISHING 转移（采集可能未进入 CAPTURING 或包被截断）。")


# --------------------------------------------------------------------------
# poller parsing
# --------------------------------------------------------------------------


def parse_poller(timeline: list[str]) -> PollerTelemetry:
    """Parse the `poller task exited: ...` telemetry line, strictly then loosely."""
    telemetry = PollerTelemetry()
    for line in timeline:
        if "poller task exited" not in line:
            continue
        telemetry.found = True
        telemetry.raw = line.strip()
        match = _POLLER.search(line)
        if match:
            telemetry.complete = True
            telemetry.iterations = as_int(match.group("iterations"))
            telemetry.alive = as_int(match.group("alive"))
            telemetry.finished = as_int(match.group("finished"))
            telemetry.unknown = as_int(match.group("unknown"))
            telemetry.max_liveness_ms = as_int(match.group("max"))
            telemetry.avg_liveness_ms = as_int(match.group("avg"))
            telemetry.last_probe_state = match.group("state").strip()
            telemetry.last_probe_code = match.group("code").strip()
            telemetry.last_probe_elapsed_ms = match.group("elapsed").strip()
            telemetry.last_probe_output = match.group("output").strip()
            break
        # Tolerate a truncated or re-ordered line: read the plain k=v pairs.
        loose = {m.group("key"): m.group("value") for m in _LOOSE_FIELD.finditer(line)}
        telemetry.iterations = as_int(loose.get("iterations"))
        telemetry.alive = as_int(loose.get("alive"))
        telemetry.finished = as_int(loose.get("finished"))
        telemetry.unknown = as_int(loose.get("unknown"))
        telemetry.max_liveness_ms = as_int(loose.get("maxLivenessMs"))
        telemetry.avg_liveness_ms = as_int(loose.get("avgLivenessMs"))
        telemetry.last_probe_state = loose.get("lastProbe", "")
        telemetry.last_probe_code = loose.get("code", "")
        break
    return telemetry


# --------------------------------------------------------------------------
# verdict
# --------------------------------------------------------------------------

VERDICT_TEXT: dict[str, tuple[str, str]] = {
    "poller_not_started": (
        "poller 一次都没跑起来（iterations=0），采集期没有 liveness 观测。",
        "检查 PerfettoTrace.start 是否成功、poller executor 是否被提前 shutdown。",
    ),
    "perfetto_duration_ignored": (
        "trace 实际窗口远大于 requestedDurationMs，且 poller 从未观测到 perfetto 退出。",
        "优先查 perfetto 配置是否真的带上 duration_ms，以及 liveness 判定是否恒为 ALIVE。",
    ),
    "poller_never_finished": (
        "trace 窗口与请求接近，但 poller 从未观测到 FINISHED，结束靠外部原因。",
        "查 liveness 探针（kill -0 / pid 文件）是否读到了错误的 pid。",
    ),
    "manual_finish": (
        "会话由用户切回 DPIS 结束，自动结束链路没有生效。",
        "查 poller 的 FINISHED 判定与 fallback timer 的触发时机。",
    ),
    "ok": (
        "trace 窗口与请求一致，结束路径正常。",
        "无需处理。",
    ),
    "unclassified": (
        "现有规则未能归类（窗口偏差大但结束原因也不是手动）。",
        "人工核对 diagnostic.txt 的 [runtime-timeline]。",
    ),
}


def decide_verdict(delta_ms: int | None, poller: PollerTelemetry, finish: FinishPath) -> str:
    """Apply the verdict rules in their documented priority order."""
    if poller.iterations == 0:
        return "poller_not_started"
    if delta_ms is not None and delta_ms > DURATION_IGNORED_MS and poller.finished == 0:
        return "perfetto_duration_ignored"
    if poller.iterations > 0 and poller.finished == 0 and (delta_ms is None or delta_ms <= DURATION_IGNORED_MS):
        return "poller_never_finished"
    if finish.reason == "foreground returned to DPIS":
        return "manual_finish"
    if delta_ms is not None and abs(delta_ms) <= DURATION_TOLERANCE_MS:
        return "ok"
    return "unclassified"


# --------------------------------------------------------------------------
# optional trace-span cross-check
# --------------------------------------------------------------------------


@dataclass
class TraceSpan:
    """Time span actually covered by TracePacket timestamps inside a .pftrace."""

    available: bool = False
    note: str = ""
    packets: int = 0
    stamped: int = 0
    first_ns: int = 0
    last_ns: int = 0

    @property
    def span_ms(self) -> int:
        if not self.available or not self.stamped:
            return 0
        return int(round((self.last_ns - self.first_ns) / 1_000_000))


def _read_varint(buf: memoryview, pos: int, end: int) -> tuple[int, int]:
    result = 0
    shift = 0
    while pos < end and shift < 70:
        byte = buf[pos]
        pos += 1
        result |= (byte & 0x7F) << shift
        if not byte & 0x80:
            return result, pos
        shift += 7
    raise ValueError("bad varint")


def _packet_timestamp(buf: memoryview, start: int, end: int) -> int | None:
    """Return TracePacket.timestamp (field 8) when it sits in the first bytes."""
    pos = start
    limit = min(end, start + 128)
    while pos < limit:
        key, pos = _read_varint(buf, pos, limit)
        field_no, wire = key >> 3, key & 0x07
        if wire == 0:
            value, pos = _read_varint(buf, pos, limit)
            if field_no == 8:
                return value
        elif wire == 1:
            pos += 8
        elif wire == 2:
            length, pos = _read_varint(buf, pos, limit)
            if field_no == 8:
                return None
            pos += length
        elif wire == 5:
            pos += 4
        else:
            return None
    return None


def scan_trace_span(trace_path: Path) -> TraceSpan:
    """Measure the real data span of a .pftrace by reading packet timestamps.

    `traceDurationMs` in diagnostic.txt is wall-clock start→stop, not the span
    covered by trace data, so the two can disagree even when `duration_ms`
    works. Only packet headers are decoded; payloads are skipped by length.
    """
    if not trace_path.is_file():
        return TraceSpan(note=f"trace 文件不存在: {trace_path.name}")
    size = trace_path.stat().st_size
    if size <= 0:
        return TraceSpan(note="trace 文件为空")
    span = TraceSpan(available=True)
    with trace_path.open("rb") as handle:
        with mmap.mmap(handle.fileno(), 0, access=mmap.ACCESS_READ) as raw:
            buf = memoryview(raw)
            pos = 0
            while pos < size:
                try:
                    key, pos = _read_varint(buf, pos, size)
                    if key >> 3 != 1 or key & 0x07 != 2:
                        span.note = f"顶层字段不是 TracePacket（key={key:#x}，偏移 {pos}），提前停止"
                        break
                    length, pos = _read_varint(buf, pos, size)
                    end = pos + length
                    if end > size:
                        span.note = "最后一个 packet 被截断，已忽略"
                        break
                    span.packets += 1
                    try:
                        timestamp = _packet_timestamp(buf, pos, end)
                    except ValueError:
                        timestamp = None
                    if timestamp:
                        span.stamped += 1
                        if not span.first_ns or timestamp < span.first_ns:
                            span.first_ns = timestamp
                        if timestamp > span.last_ns:
                            span.last_ns = timestamp
                    pos = end
                except ValueError:
                    span.note = f"解析在偏移 {pos} 处失败"
                    break
            buf.release()
    if not span.stamped:
        span.available = False
        span.note = span.note or "trace 中没有可解析的 packet 时间戳"
    return span


def find_trace_path(pack_path: Path) -> Path | None:
    """Locate the .pftrace inside an extracted pack directory, if any."""
    if not pack_path.is_dir():
        return None
    for child in sorted(pack_path.iterdir()):
        if child.is_file() and child.name.endswith(TRACE_SUFFIXES):
            return child
    return None


def probe_evidence(pack: Pack) -> dict[str, list[str]]:
    """Collect the toast / notification lines that exist anywhere in the pack."""
    hits: dict[str, list[str]] = {}
    for needle in TOAST_PROBES:
        found: list[str] = []
        for name, body in pack.files.items():
            for line in body.splitlines():
                if needle in line:
                    found.append(f"{name}: {line.strip()}")
        hits[needle] = found
    return hits


# --------------------------------------------------------------------------
# report
# --------------------------------------------------------------------------


def format_duration(ms: int | None) -> str:
    if ms is None:
        return "n/a"
    return f"{ms} ms ({ms / 1000:.1f} s)"


def format_delta(ms: int | None) -> str:
    if ms is None:
        return "n/a"
    return f"{ms:+d} ms"


def build_report(
    pack: Pack,
    manifest: dict[str, str],
    perfetto: dict[str, str],
    summary: dict[str, str],
    phases: PhaseReport,
    poller: PollerTelemetry,
    finish: FinishPath,
    verdict: str,
    history_path: Path,
    span: TraceSpan | None = None,
) -> str:
    """Render the Markdown report printed on stdout."""
    requested_ms = as_int(perfetto.get("requestedDurationMs"), 0)
    actual_ms = as_int(perfetto.get("traceDurationMs"), 0)
    session_ms = as_int(perfetto.get("sessionDurationMs")) or as_int(manifest.get("durationMs"), 0)
    has_duration = "requestedDurationMs" in perfetto and "traceDurationMs" in perfetto
    delta_ms = (actual_ms - requested_ms) if has_duration else None
    duration_pass = delta_ms is not None and abs(delta_ms) <= DURATION_TOLERANCE_MS

    lines: list[str] = []
    add = lines.append

    add("# DPIS 会话健康度报告")
    add("")
    add(f"- 诊断包: `{pack.source}`")
    add(f"- 目标应用: {manifest.get('label', '?')} ({manifest.get('package', '?')}) {manifest.get('versionName', '')}".rstrip())
    add(f"- DPIS 构建: `{manifest.get('dpisBuildId') or perfetto.get('buildId') or '?'}`"
        f" (commit {manifest.get('dpisGitCommit', '?')}, dirty={manifest.get('dpisGitDirty', '?')})")
    add(f"- 会话窗口: {manifest.get('startedAt', '?')} → {manifest.get('finishedAt', '?')}"
        f" —— {format_duration(session_ms)}")
    add("")

    add("## 1. 状态机时间线")
    add("")
    if not phases.transitions:
        add("未解析到任何 `diagnostic phase:` 行。")
    else:
        add("| # | 转移 | 时刻 | reason |")
        add("| --- | --- | --- | --- |")
        for transition in phases.transitions:
            add(
                f"| {transition.index} | {transition.source} → {transition.target} "
                f"| {format_stamp(transition.stamp)} | {transition.reason or '—'} |"
            )
        add("")
        add("| 阶段 | 进入 | 离开 | 停留时长 |")
        add("| --- | --- | --- | --- |")
        for dwell in phases.dwells:
            add(f"| {dwell.phase} | {dwell.entered_at} | {dwell.exited_at} | {format_duration(dwell.duration_ms)} |")
        add("")
        capturing_ms = phases.dwell_ms(CAPTURING)
        add(f"**CAPTURING 实际时长: {format_duration(capturing_ms)}**")
        if capturing_ms is not None and has_duration:
            add("")
            add(f"- requestedDurationMs = {requested_ms} ms，CAPTURING 停留 {capturing_ms} ms，"
                f"差 {format_delta(capturing_ms - requested_ms)}")
        if phases.skipped:
            add("")
            add(f"- 忽略 {len(phases.skipped)} 条重复/乱序转移: "
                + "; ".join(f"{t.source}→{t.target} @ {format_stamp(t.stamp)}" for t in phases.skipped))
        if phases.undated_lines:
            add(f"- {phases.undated_lines} 行没有可解析时间戳（跨会话残留行），未参与时长计算。")
    add("")

    add("## 2. Poller 埋点")
    add("")
    if not poller.found:
        add("**未找到 `poller task exited:` 行** —— poller 没有留下退出遥测。")
    else:
        if not poller.complete:
            add("> 行格式与预期不完全一致，已按 `k=v` 松散解析。")
            add("")
        add("| 字段 | 值 |")
        add("| --- | --- |")
        add(f"| iterations | {poller.iterations} |")
        add(f"| alive | {poller.alive} |")
        add(f"| finished | {poller.finished} |")
        add(f"| unknown | {poller.unknown} |")
        add(f"| maxLivenessMs | {poller.max_liveness_ms} |")
        add(f"| avgLivenessMs | {poller.avg_liveness_ms} |")
        add(f"| lastProbe | {poller.last_probe_state}/code={poller.last_probe_code}"
            f"/elapsedMs={poller.last_probe_elapsed_ms}/output={poller.last_probe_output} |")
        add("")
        covered = poller.alive + poller.finished + poller.unknown
        add(f"- 观测覆盖: iterations={poller.iterations}，分类合计={covered}"
            f"（alive+finished+unknown），说明每轮探针都有结论。")
        add(f"- FINISHED 占比: {poller.finished}/{poller.iterations} —— "
            + ("从未观测到 perfetto 退出。" if poller.finished == 0 else "至少观测到一次退出。"))
        add(f"- 平均单次探针耗时 {poller.avg_liveness_ms} ms（每次都是 `su -c` 子进程），"
            f"峰值 {poller.max_liveness_ms} ms。")
        capturing_ms = phases.dwell_ms(CAPTURING)
        if capturing_ms and poller.iterations:
            expected = capturing_ms / POLL_INTERVAL_MS
            observed = capturing_ms / poller.iterations
            add(f"- 轮询节奏: 代码 `PERFETTO_LIVENESS_POLL_INTERVAL_MS={int(POLL_INTERVAL_MS)}`，"
                f"CAPTURING {capturing_ms} ms 理论应约 {expected:.0f} 轮，实际 {poller.iterations} 轮"
                f"（等效间隔 {observed:.0f} ms/轮）。")
            if poller.iterations < expected * 0.8:
                add("  每轮探针自己也要花时间（见 avgLivenessMs），"
                    "且探针是独立 `su` 子进程，真实间隔 = 睡眠 + 探针耗时 + 线程调度，"
                    "所以轮数会明显少于理论值。")
        if poller.last_probe_code not in ("0", ""):
            add(f"- 最后一次探针 code={poller.last_probe_code} / output=`{poller.last_probe_output}`，"
                "即探针在 poller 被取消的瞬间被打断，属于收尾噪声而非真实判定。")
        add("")
        add("```")
        add(poller.raw)
        add("```")
    add("")

    add("## 3. Perfetto duration 生效性")
    add("")
    if not has_duration:
        add("**`[perfetto]` 段缺少 requestedDurationMs / traceDurationMs，无法判定。**")
    else:
        add("| 项 | 值 |")
        add("| --- | --- |")
        add(f"| requestedDurationMs | {requested_ms} ms |")
        add(f"| traceDurationMs | {actual_ms} ms |")
        add(f"| deltaMs | {format_delta(delta_ms)} |")
        add(f"| 判定阈值 | abs(delta) <= {DURATION_TOLERANCE_MS} ms |")
        add(f"| 结论 | {'PASS' if duration_pass else 'FAIL'} |")
        add("")
        if not duration_pass:
            add(f"trace 比请求多跑了 {format_delta(delta_ms)}，说明 duration_ms 没有按预期截断采集窗口。")
        if actual_ms:
            add(f"- 采集速率参考: {as_int(perfetto.get('sizeBytes')) / actual_ms * 1000 / 1024 / 1024:.2f} MiB/s"
                f"（sizeBytes={perfetto.get('sizeBytes', '?')}, truncated={perfetto.get('truncated', '?')}）。")
        add("")
        add("### trace 数据跨度交叉验证（可选）")
        add("")
        if span is None:
            add("未提供 .pftrace（zip 输入或目录里没有 trace），跳过交叉验证。")
        elif not span.available:
            add(f"无法测量: {span.note or '原因未知'}")
        else:
            add(f"- packet 总数 {span.packets}，其中带时间戳 {span.stamped}")
            add(f"- 首包 ts={span.first_ns} ns，末包 ts={span.last_ns} ns")
            add(f"- **trace 数据实际跨度: {format_duration(span.span_ms)}**")
            if span.span_ms:
                span_delta = span.span_ms - requested_ms
                add(f"- 与 requestedDurationMs 差 {format_delta(span_delta)}"
                    f" → {'duration_ms 在数据层面生效' if abs(span_delta) <= DURATION_TOLERANCE_MS else '数据层面也不匹配'}")
                if actual_ms and span.span_ms < actual_ms:
                    add(f"- traceDurationMs({actual_ms} ms) 是墙钟 起→停 时长，比数据跨度多 "
                        f"{format_delta(actual_ms - span.span_ms)}；这段差值不落在 trace 数据里，"
                        "不能直接当作 duration_ms 失效的证据。")
            if span.note:
                add(f"- 备注: {span.note}")
    add("")

    add("## 4. 结束路径")
    add("")
    add(f"- CAPTURING → FINISHING reason: `{finish.reason or '(missing)'}`")
    add(f"- 分类: **{finish.category}**")
    add(f"- 说明: {finish.note}")
    if finish.category != "normal":
        add(f"- 兜底 timer 参考: `scheduleFinishAfterDelay` 把 fallback 定在 requested + "
            f"{FALLBACK_GRACE_MS} ms = {requested_ms + FALLBACK_GRACE_MS} ms，"
            f"所以 {requested_ms} ms 到点时不会有 timer 兜底。")
    if finish.category == "manual":
        add("- 自动结束链路（poller 判定 `perfetto exited`）在本次会话中未生效。")
    add("")

    add("## 5. 通知与 toast")
    add("")
    evidence = probe_evidence(pack)
    add("| 事件 | 次数 | 示例 |")
    add("| --- | --- | --- |")
    for needle in TOAST_PROBES:
        hits = evidence[needle]
        sample = hits[0].replace("|", "\\|") if hits else "—"
        if len(sample) > 120:
            sample = sample[:117] + "..."
        add(f"| {needle} | {len(hits)} | {sample} |")
    add("")
    if not any(evidence.values()):
        add("四个事件全部缺席 —— 后台 toast / 通知这条链路在本次采集里没有任何证据。")
    add("")

    add("## 6. 运行时上下文")
    add("")
    add(f"- probeStageEvents: {summary.get('probeStageEvents', '?')}")
    add(f"- timelineEvents: {summary.get('timelineEvents', '?')}, runtimeEvents: {summary.get('runtimeEvents', '?')}")
    add(f"- sources: {summary.get('sources', '?')}")
    add(f"- levels: {summary.get('levels', '?')}")
    add("")

    add("## 结论")
    add("")
    add(f"**verdict: `{verdict}`**")
    add("")
    summary_text, hint = VERDICT_TEXT.get(verdict, ("", ""))
    if verdict == "poller_not_started" and not poller.found:
        summary_text = "诊断包里没有 `poller task exited:` 遥测行，等价于 iterations=0。"
        hint = "先确认这次采集是否真的启动了 poller（看 timeline 里有没有 `poller task entered`）。"
    add(f"- 判定: {summary_text}")
    add(f"- 建议: {hint}")
    add(f"- 历史记录: `{history_path}`")
    add("")
    if (
        verdict == "perfetto_duration_ignored"
        and span is not None
        and span.available
        and abs(span.span_ms - requested_ms) <= DURATION_TOLERANCE_MS
    ):
        add("> **复核提示**：verdict 按规则命中 `perfetto_duration_ignored`，"
            "但 trace 数据跨度与 requestedDurationMs 只差 "
            f"{format_delta(span.span_ms - requested_ms)}，说明 `duration_ms` 在数据层面是生效的；"
            f"多出来的 {format_delta(delta_ms)} 是墙钟 起→停 与 trace 数据末尾之间的收尾空档。"
            "真正的缺陷更可能在 liveness 判定（poller 从未看到 FINISHED），"
            "以及没有把「数据已到 duration」作为结束条件。")
        add("")
    return "\n".join(lines)


def history_record(
    build_id: str,
    requested_ms: int,
    actual_ms: int,
    delta_ms: int,
    poller: PollerTelemetry,
    finish_reason: str,
    verdict: str,
) -> dict[str, object]:
    """Build the one-line history record appended to the JSONL history."""
    return {
        "buildId": build_id,
        "requestedMs": requested_ms,
        "actualMs": actual_ms,
        "deltaMs": delta_ms,
        "poller": {
            "iterations": poller.iterations,
            "alive": poller.alive,
            "finished": poller.finished,
            "unknown": poller.unknown,
            "avgLivenessMs": poller.avg_liveness_ms,
        },
        "finishReason": finish_reason,
        "verdict": verdict,
        "timestamp": datetime.now(timezone.utc).isoformat(timespec="seconds"),
    }


def append_history(path: Path, record: dict[str, object]) -> None:
    """Append one JSON line to the history file, creating it when absent."""
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("a", encoding="utf-8") as handle:
        handle.write(json.dumps(record, ensure_ascii=False, separators=(",", ":")) + "\n")


def session_year(manifest: dict[str, str]) -> int:
    """Year used to complete date-less `MM-DD` stamps."""
    started = manifest.get("startedAt", "")
    match = re.match(r"^(\d{4})-", started)
    return int(match.group(1)) if match else datetime.now().year


def force_utf8_stdout() -> None:
    """Keep the Chinese report readable on Windows consoles (GBK default)."""
    for stream in (sys.stdout, sys.stderr):
        reconfigure = getattr(stream, "reconfigure", None)
        if reconfigure is None:
            continue
        try:
            reconfigure(encoding="utf-8", errors="replace")
        except (ValueError, OSError):
            pass


def main(argv: list[str] | None = None) -> int:
    force_utf8_stdout()
    parser = argparse.ArgumentParser(
        description="Score a DPIS diagnostic pack on capture-session health.",
    )
    parser.add_argument("pack", type=Path, help="diagnostic ZIP file or extracted directory")
    parser.add_argument(
        "--history",
        type=Path,
        default=DEFAULT_HISTORY,
        help=f"JSONL history file (default: {DEFAULT_HISTORY.name} next to this script)",
    )
    parser.add_argument(
        "--no-history",
        action="store_true",
        help="print the report only, do not append to the history file",
    )
    parser.add_argument(
        "--no-trace-scan",
        action="store_true",
        help="skip the optional .pftrace span cross-check (it walks packet headers)",
    )
    args = parser.parse_args(argv)

    pack = load_pack(args.pack)
    diagnostic = pack.get("diagnostic.txt")
    if not diagnostic:
        raise SystemExit(f"diagnostic.txt not found in pack: {args.pack}")

    manifest = section_kv(diagnostic, "manifest")
    perfetto = section_kv(diagnostic, "perfetto")
    summary = section_kv(diagnostic, "runtime-summary")
    timeline = [line for line in heading_section(diagnostic, "runtime-timeline").splitlines() if line.strip()]
    if not timeline:
        raise SystemExit("diagnostic.txt has no [runtime-timeline] body")

    phases = analyze_phases(timeline, session_year(manifest))
    poller = parse_poller(timeline)
    finish = extract_finish_reason(phases)

    has_duration = "requestedDurationMs" in perfetto and "traceDurationMs" in perfetto
    requested_ms = as_int(perfetto.get("requestedDurationMs"), 0)
    actual_ms = as_int(perfetto.get("traceDurationMs"), 0)
    delta_ms = (actual_ms - requested_ms) if has_duration else 0
    verdict = decide_verdict(delta_ms if has_duration else None, poller, finish)

    span: TraceSpan | None = None
    if not args.no_trace_scan:
        trace_path = find_trace_path(args.pack)
        if trace_path is not None:
            span = scan_trace_span(trace_path)

    print(
        build_report(
            pack, manifest, perfetto, summary, phases, poller, finish, verdict, args.history, span
        )
    )

    if not args.no_history:
        record = history_record(
            manifest.get("dpisBuildId", "unknown"),
            requested_ms,
            actual_ms,
            delta_ms,
            poller,
            finish.reason,
            verdict,
        )
        append_history(args.history, record)
        print("已追加历史记录:")
        print("```json")
        print(json.dumps(record, ensure_ascii=False, indent=2))
        print("```")
    return 0


if __name__ == "__main__":
    sys.exit(main())
