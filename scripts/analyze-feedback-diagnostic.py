#!/usr/bin/env python3
"""Create an evidence-oriented Perfetto report from a DPIS feedback ZIP."""

import argparse
import csv
import io
import math
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
from pathlib import Path


TRACE_ENTRY = "perfetto-trace.pftrace"
DIAGNOSTIC_ENTRY = "diagnostic.txt"
WORKLOAD_ENTRY = "workload-window.txt"
TRACE_PROCESSOR_URL = "https://get.perfetto.dev/trace_processor"


def parse_args():
    parser = argparse.ArgumentParser(
        description="Analyze the Perfetto trace exported in a DPIS feedback diagnostic ZIP."
    )
    parser.add_argument("diagnostic_zip", type=Path)
    parser.add_argument(
        "--output",
        type=Path,
        help="Write the Markdown report here instead of stdout.",
    )
    parser.add_argument(
        "--trace-processor",
        type=Path,
        help="Use an existing official trace_processor wrapper instead of the repo-local one.",
    )
    return parser.parse_args()


def repo_root():
    return Path(__file__).resolve().parents[1]


def ensure_trace_processor(explicit_path):
    processor = explicit_path or repo_root() / "trace_processor"
    if processor.is_file():
        return processor

    if explicit_path:
        raise RuntimeError(f"trace_processor does not exist: {processor}")

    print(f"Downloading official trace_processor wrapper to {processor}", file=sys.stderr)
    try:
        urllib.request.urlretrieve(TRACE_PROCESSOR_URL, processor)
    except OSError as error:
        raise RuntimeError(f"Unable to download trace_processor: {error}") from error
    return processor


def validate_archive(archive):
    if not zipfile.is_zipfile(archive):
        raise RuntimeError(f"not a ZIP diagnostic pack: {archive}")
    with zipfile.ZipFile(archive) as source:
        broken = source.testzip()
        if broken:
            raise RuntimeError(f"ZIP integrity check failed at {broken}")
        names = set(source.namelist())
        missing = [name for name in (DIAGNOSTIC_ENTRY, TRACE_ENTRY) if name not in names]
        if missing:
            raise RuntimeError("diagnostic pack missing required entries: " + ", ".join(missing))
        return {
            "entries": len(names),
            "has_workload": WORKLOAD_ENTRY in names,
            "trace_bytes": source.getinfo(TRACE_ENTRY).file_size,
        }


def package_name(diagnostic):
    for line in diagnostic.splitlines():
        if line.startswith("package: "):
            return line.removeprefix("package: ").strip()
    return ""


def perfetto_summary(diagnostic):
    wanted = {"available", "exported", "sizeBytes", "truncated", "note"}
    values = {}
    in_section = False
    for line in diagnostic.splitlines():
        if line == "[perfetto]":
            in_section = True
            continue
        if in_section and line.startswith("["):
            break
        if in_section and ": " in line:
            key, value = line.split(": ", 1)
            if key in wanted:
                values[key] = value
    return values


def font_aggregates(diagnostic):
    return [line for line in diagnostic.splitlines() if line.startswith("route: ")]


def sql_literal(value):
    return "'" + value.replace("'", "''") + "'"


def run_query(processor, trace_path, sql):
    command = [sys.executable, str(processor), "query", str(trace_path), sql]
    completed = subprocess.run(command, capture_output=True, text=True, encoding="utf-8")
    if completed.returncode != 0:
        message = (completed.stderr or completed.stdout).strip()
        return None, message or f"trace_processor exited with {completed.returncode}"
    return completed.stdout.strip(), ""


def compact_query_error(error):
    lines = [line.strip() for line in error.splitlines() if line.strip()]
    missing_table = next((line for line in lines if line.startswith("no such table:")), "")
    if missing_table:
        return missing_table
    return "\n".join(lines[-3:]) if lines else "trace_processor query failed"


def table_or_text(text):
    if not text:
        return "(no rows)"
    try:
        rows = list(csv.reader(io.StringIO(text)))
    except csv.Error:
        return text
    if not rows:
        return "(no rows)"
    if len(rows) == 1:
        return "(no matching rows)"
    widths = [max(len(row[index]) if index < len(row) else 0 for row in rows)
              for index in range(max(len(row) for row in rows))]
    rendered = []
    for row_index, row in enumerate(rows):
        padded = row + [""] * (len(widths) - len(row))
        rendered.append(" | ".join(value.ljust(widths[index]) for index, value in enumerate(padded)))
        if row_index == 0:
            rendered.append("-+-".join("-" * width for width in widths))
    return "\n".join(rendered)


def csv_rows(text):
    if not text:
        return []
    rows = list(csv.reader(io.StringIO(text)))
    if len(rows) < 2:
        return []
    header = rows[0]
    return [dict(zip(header, row)) for row in rows[1:]]


def percentile(values, fraction):
    if not values:
        return None
    ordered = sorted(values)
    position = (len(ordered) - 1) * fraction
    lower = math.floor(position)
    upper = math.ceil(position)
    if lower == upper:
        return ordered[lower]
    weight = position - lower
    return ordered[lower] + (ordered[upper] - ordered[lower]) * weight


def parse_workload_window(workload):
    """Read the window DPIS already validated for this capture.

    DPIS writes `workload-window.txt` only when one start/end pair belongs to the exported
    capture, so this parser validates that record instead of re-deriving a window from the raw
    marker stream. It never widens a window on its own.
    """
    fields = {}
    for line in workload.splitlines():
        stripped = line.strip()
        if "=" in stripped:
            key, value = stripped.split("=", 1)
            fields[key] = value
    if fields.get("state") != "available":
        return None, "workload window 未标记为 available"
    session_id = fields.get("automationSessionId", "")
    if not session_id:
        return None, "workload window 缺少 automationSessionId"
    try:
        # Elapsed-realtime milliseconds share the boot clock Perfetto uses for slice timestamps.
        start_ns = int(fields["workloadStartedElapsedMs"]) * 1_000_000
        end_ns = int(fields["workloadEndedElapsedMs"]) * 1_000_000
    except (KeyError, ValueError):
        return None, "workload window 缺少可解析的 elapsed 时间"
    if end_ns <= start_ns:
        return None, "workload end 不晚于 start"
    return (session_id, start_ns, end_ns), ""


def diagnostic_workload_state(diagnostic):
    """Read the always-present `[automation-workload]` decision from diagnostic.txt."""
    in_section = False
    values = {}
    for line in diagnostic.splitlines():
        if line.strip() == "[automation-workload]":
            in_section = True
            continue
        if in_section and line.startswith("["):
            break
        if in_section and "=" in line:
            key, value = line.split("=", 1)
            values[key.strip()] = value.strip()
    return values


def frame_gap_lines(processor, trace_path, process_filter, workload):
    output, error = run_query(
        processor,
        trace_path,
        "SELECT a.ts FROM actual_frame_timeline_slice a "
        "LEFT JOIN process p USING (upid) "
        f"WHERE {process_filter} ORDER BY a.ts;",
    )
    lines = ["## Frame Timestamp Gaps", "", "```text"]
    if error:
        lines.append(f"Unavailable: {compact_query_error(error)}")
        lines.extend(["```", ""])
        return lines
    timestamps = []
    for row in csv_rows(output):
        try:
            timestamps.append(int(float(row["ts"])))
        except (KeyError, TypeError, ValueError):
            continue
    window, window_error = parse_workload_window(workload)
    if not workload.strip():
        window_error = "no available workload window; statistics cover the full trace"
    selected = timestamps
    window_label = "full trace"
    if window is not None:
        _, start_ns, end_ns = window
        selected = [value for value in timestamps if start_ns <= value <= end_ns]
        window_label = f"workload window {start_ns / 1e9:.3f}s..{end_ns / 1e9:.3f}s"
    if len(selected) < 2:
        lines.append(f"window={window_label}")
        lines.append(f"actualFrames={len(selected)}")
        lines.append("gap statistics unavailable: fewer than two frame timestamps")
        if window_error:
            lines.append(f"workload={window_error}")
        lines.extend(["```", ""])
        return lines
    gaps_ms = [(right - left) / 1_000_000.0 for left, right in zip(selected, selected[1:])]
    longest_index = max(range(len(gaps_ms)), key=gaps_ms.__getitem__)
    thresholds = (16.67, 33.3, 100.0, 500.0)
    lines.append(f"window={window_label}")
    lines.append(f"actualFrames={len(selected)}")
    lines.append(f"gapCount={len(gaps_ms)}")
    lines.append(f"gapP50Ms={percentile(gaps_ms, 0.50):.3f}")
    lines.append(f"gapP95Ms={percentile(gaps_ms, 0.95):.3f}")
    lines.append(f"gapP99Ms={percentile(gaps_ms, 0.99):.3f}")
    lines.append(f"gapMaxMs={max(gaps_ms):.3f}")
    for threshold in thresholds:
        lines.append(f"gapGt{str(threshold).replace('.', '_')}Ms={sum(gap > threshold for gap in gaps_ms)}")
    lines.append(
        f"maxGapStartNs={selected[longest_index]} maxGapEndNs={selected[longest_index + 1]} "
        f"maxGapMs={gaps_ms[longest_index]:.3f}"
    )
    if window_error:
        lines.append(f"workload={window_error}")
    lines.extend(["```", ""])
    return lines


def query_section(title, processor, trace_path, sql):
    output, error = run_query(processor, trace_path, sql)
    lines = [f"## {title}", "", "```text"]
    lines.append(
        table_or_text(output) if not error else f"Unavailable: {compact_query_error(error)}"
    )
    lines.extend(["```", ""])
    return lines


def build_report(source_zip, diagnostic, trace_path, processor):
    package = package_name(diagnostic)
    package_match = sql_literal(package if package else "%")
    report = [
        "# DPIS Feedback Diagnostic Perfetto Report",
        "",
        f"- Source ZIP: `{source_zip}`",
        f"- Target package: `{package or 'unknown'}`",
        f"- Trace bytes: `{trace_path.stat().st_size}`",
        f"- Trace processor: `{processor}`",
        "",
        "## Export Metadata",
        "",
    ]
    try:
        integrity = validate_archive(source_zip)
        report.extend([
            f"- ZIP integrity: `PASS` ({integrity['entries']} entries)",
            f"- Required trace bytes: `{integrity['trace_bytes']}`",
            f"- Workload marker entry: `{'present' if integrity['has_workload'] else 'missing'}`",
        ])
    except RuntimeError as error:
        report.append(f"- ZIP integrity: `FAIL` ({error})")
    for key, value in perfetto_summary(diagnostic).items():
        report.append(f"- {key}: `{value}`")
    report.extend(["", "## DPIS Font Aggregates", ""])
    report.extend([f"- `{line}`" for line in font_aggregates(diagnostic)] or ["- unavailable"])
    report.extend(["", "## Workload Window", ""])
    with zipfile.ZipFile(source_zip) as workload_zip:
        names = workload_zip.namelist()
        workload = (
            workload_zip.read(WORKLOAD_ENTRY).decode("utf-8", errors="replace")
            if WORKLOAD_ENTRY in names
            else ""
        )
    decision = diagnostic_workload_state(diagnostic)
    report.append("```text")
    if workload.strip():
        report.append(workload.rstrip())
    elif decision:
        # diagnostic.txt always carries the decision, so an absent entry is explained, not silent.
        report.append("\n".join(f"{key}={value}" for key, value in decision.items()))
    else:
        report.append(
            f"Unavailable: neither {WORKLOAD_ENTRY} nor a [automation-workload] section is present"
        )
    report.extend(["```", ""])
    if workload.strip():
        workload_identity, workload_error = parse_workload_window(workload)
        if workload_identity is None:
            report.append(f"- Workload window integrity: `FAIL` ({workload_error})")
        else:
            report.append(
                f"- Workload window integrity: `PASS` (sessionId={workload_identity[0]}, "
                f"windowMs={(workload_identity[2] - workload_identity[1]) / 1_000_000:.0f})"
            )
    else:
        reason = decision.get("reason", "no_marker_stream")
        report.append(
            f"- Workload window integrity: `UNAVAILABLE` ({reason}); "
            "frame-gap statistics fall back to the full trace"
        )
    report.append("")

    # Use raw trace tables so the report remains useful even when a capture did not include
    # SurfaceFlinger frame metrics. A missing jank table is reported as unavailable, not zero.
    process_filter = (
        f"p.name = {package_match} OR p.name GLOB {sql_literal(package + ':*')}"
        # Android can expose a truncated comm (for example `encent.mobileqq`)
        # when the trace starts after the process was created. Match the stable
        # package suffix so valid frame/scheduler rows are not reported missing.
        f" OR p.name LIKE {sql_literal('%' + package[-15:])}"
        if package
        else "1 = 1"
    )
    report.extend(query_section(
        "Target Processes",
        processor,
        trace_path,
        f"SELECT p.pid, p.name FROM process p WHERE {process_filter} ORDER BY p.pid;",
    ))
    report.extend(query_section(
        "Target Frame Coverage",
        processor,
        trace_path,
        "SELECT COUNT(*) AS actual_frames, "
        "ROUND(COUNT(*) / ((MAX(a.ts + a.dur) - MIN(a.ts)) / 1000000000.0), 3) AS actual_per_second, "
        "ROUND(PERCENTILE(a.dur, 50) / 1000000.0, 3) AS p50_ms, "
        "ROUND(PERCENTILE(a.dur, 95) / 1000000.0, 3) AS p95_ms, "
        "ROUND(PERCENTILE(a.dur, 99) / 1000000.0, 3) AS p99_ms, "
        "ROUND(MAX(a.dur) / 1000000.0, 3) AS max_ms, "
        "SUM(CASE WHEN a.dur > 16670000 THEN 1 ELSE 0 END) AS gt16_ms, "
        "SUM(CASE WHEN a.dur > 33300000 THEN 1 ELSE 0 END) AS gt33_ms, "
        "SUM(CASE WHEN a.dur > 100000000 THEN 1 ELSE 0 END) AS gt100_ms, "
        "SUM(CASE WHEN a.dur > 500000000 THEN 1 ELSE 0 END) AS gt500_ms "
        "FROM actual_frame_timeline_slice a "
        "LEFT JOIN process p USING (upid) "
        f"WHERE {process_filter};",
    ))
    report.extend(frame_gap_lines(processor, trace_path, process_filter, workload))
    report.extend(query_section(
        "Global FrameTimeline Coverage",
        processor,
        trace_path,
        "SELECT COUNT(*) AS actual_frames, "
        "ROUND(COUNT(*) / ((MAX(a.ts + a.dur) - MIN(a.ts)) / 1000000000.0), 3) AS actual_per_second, "
        "ROUND(PERCENTILE(a.dur, 50) / 1000000.0, 3) AS p50_ms, "
        "ROUND(PERCENTILE(a.dur, 95) / 1000000.0, 3) AS p95_ms, "
        "ROUND(PERCENTILE(a.dur, 99) / 1000000.0, 3) AS p99_ms, "
        "ROUND(MAX(a.dur) / 1000000.0, 3) AS max_ms, "
        "SUM(CASE WHEN a.dur > 16670000 THEN 1 ELSE 0 END) AS gt16_ms, "
        "SUM(CASE WHEN a.dur > 33300000 THEN 1 ELSE 0 END) AS gt33_ms, "
        "SUM(CASE WHEN a.dur > 100000000 THEN 1 ELSE 0 END) AS gt100_ms, "
        "SUM(CASE WHEN a.dur > 500000000 THEN 1 ELSE 0 END) AS gt500_ms "
        "FROM actual_frame_timeline_slice a;",
    ))
    report.extend(query_section(
        "Target Expected Frames",
        processor,
        trace_path,
        "SELECT COUNT(*) AS expected_frames "
        "FROM expected_frame_timeline_slice a "
        "LEFT JOIN process p USING (upid) "
        f"WHERE {process_filter};",
    ))
    report.extend(query_section(
        "Global Expected Frames",
        processor,
        trace_path,
        "SELECT COUNT(*) AS expected_frames FROM expected_frame_timeline_slice;",
    ))
    report.extend(query_section(
        "Unattributed FrameTimeline Rows",
        processor,
        trace_path,
        "SELECT COUNT(*) AS rows_without_process, "
        "ROUND(MIN(a.ts) / 1000000000.0, 6) AS first_ts_s, "
        "ROUND(MAX(a.ts + a.dur) / 1000000000.0, 6) AS last_ts_s "
        "FROM actual_frame_timeline_slice a LEFT JOIN process p USING (upid) "
        "WHERE p.upid IS NULL OR p.name IS NULL OR p.name = '[NULL]';",
    ))
    report.extend(query_section(
        "Frame Jank",
        processor,
        trace_path,
        "SELECT COUNT(*) AS frame_count, SUM(was_jank) AS jank_count "
        "FROM android_frame_stats;",
    ))
    report.extend(query_section(
        "FrameTimeline Jank Types",
        processor,
        trace_path,
        "SELECT p.name, a.jank_type, COUNT(*) AS frame_count, "
        "ROUND(SUM(a.dur) / 1000000.0, 3) AS total_ms "
        "FROM actual_frame_timeline_slice a LEFT JOIN process p USING (upid) "
        f"WHERE {process_filter} GROUP BY p.name, a.jank_type "
        "ORDER BY frame_count DESC;",
    ))
    report.extend(query_section(
        "Longest FrameTimeline Frames",
        processor,
        trace_path,
        "SELECT ROUND(a.ts / 1000000000.0, 6) AS ts_s, "
        "ROUND(a.dur / 1000000.0, 3) AS dur_ms, a.jank_type, "
        "a.layer_name, p.name "
        "FROM actual_frame_timeline_slice a LEFT JOIN process p USING (upid) "
        f"WHERE {process_filter} ORDER BY a.dur DESC LIMIT 30;",
    ))
    report.extend(query_section(
        "Target CPU Scheduling",
        processor,
        trace_path,
        "SELECT p.name, ROUND(SUM(s.dur) / 1000000.0, 3) AS running_ms, "
        "COUNT(*) AS sched_slices "
        "FROM sched s JOIN thread t USING (utid) JOIN process p USING (upid) "
        f"WHERE {process_filter} GROUP BY p.upid, p.name ORDER BY running_ms DESC;",
    ))
    report.extend(query_section(
        "Longest Target Thread Runs",
        processor,
        trace_path,
        "SELECT ROUND(s.ts / 1000000000.0, 6) AS ts_s, "
        "ROUND(s.dur / 1000000.0, 3) AS dur_ms, t.tid, t.name "
        "FROM sched s JOIN thread t USING (utid) JOIN process p USING (upid) "
        f"WHERE {process_filter} ORDER BY s.dur DESC LIMIT 20;",
    ))
    report.extend(query_section(
        "Longest Target Atrace Slices",
        processor,
        trace_path,
        "SELECT ROUND(s.ts / 1000000000.0, 6) AS ts_s, "
        "ROUND(s.dur / 1000000.0, 3) AS dur_ms, t.tid, t.name AS thread_name, s.name "
        "FROM slice s JOIN thread_track tt ON s.track_id = tt.id "
        "JOIN thread t ON tt.utid = t.utid JOIN process p ON t.upid = p.upid "
        f"WHERE {process_filter} ORDER BY s.dur DESC LIMIT 30;",
    ))
    report.extend(query_section(
        "Bad Frame Overlap: Images, GC, and Locks",
        processor,
        trace_path,
        "WITH frames AS ("
        "SELECT a.ts, a.dur FROM actual_frame_timeline_slice a "
        "LEFT JOIN process p USING (upid) WHERE " + process_filter + " AND a.dur > 16670000"
        "), slices AS ("
        "SELECT s.ts, s.dur, s.name, t.name AS thread_name FROM slice s "
        "JOIN thread_track tt ON s.track_id = tt.id JOIN thread t ON tt.utid = t.utid "
        "JOIN process p ON t.upid = p.upid WHERE " + process_filter.replace("p.", "p.") +
        " AND (lower(s.name) GLOB '*librapicloader*' OR lower(s.name) GLOB '*bitmap*' "
        "OR lower(s.name) GLOB '*gc*' OR lower(s.name) GLOB '*waitholdinglocks*' "
        "OR lower(s.name) GLOB '*monitor*contention*' OR lower(s.name) GLOB '*binder*')"
        ") SELECT CASE WHEN lower(s.name) GLOB '*librapicloader*' OR lower(s.name) GLOB '*bitmap*' THEN 'image' "
        "WHEN lower(s.name) GLOB '*gc*' THEN 'gc' "
        "WHEN lower(s.name) GLOB '*waitholdinglocks*' OR lower(s.name) GLOB '*monitor*contention*' THEN 'lock' "
        "ELSE 'binder_or_other' END AS category, COUNT(*) AS overlapping_slices, "
        "ROUND(SUM(MAX(0, MIN(f.ts + f.dur, s.ts + s.dur) - MAX(f.ts, s.ts))) / 1000000.0, 3) AS overlap_ms, "
        "ROUND(MAX(s.dur) / 1000000.0, 3) AS max_slice_ms FROM frames f JOIN slices s "
        "ON s.ts < f.ts + f.dur AND s.ts + s.dur > f.ts GROUP BY category ORDER BY overlap_ms DESC;",
    ))
    report.extend(query_section(
        "Longest Bad Frames With Dependency Overlap",
        processor,
        trace_path,
        "WITH frames AS (SELECT a.ts, a.dur FROM actual_frame_timeline_slice a LEFT JOIN process p USING (upid) "
        "WHERE " + process_filter + " AND a.dur > 16670000 ORDER BY a.dur DESC LIMIT 30), "
        "deps AS (SELECT s.ts, s.dur, s.name FROM slice s JOIN thread_track tt ON s.track_id = tt.id "
        "JOIN thread t ON tt.utid = t.utid JOIN process p ON t.upid = p.upid WHERE " + process_filter + ") "
        "SELECT ROUND(f.ts / 1000000000.0, 6) AS frame_ts_s, ROUND(f.dur / 1000000.0, 3) AS frame_ms, "
        "ROUND(SUM(CASE WHEN lower(d.name) GLOB '*librapicloader*' OR lower(d.name) GLOB '*bitmap*' THEN "
        "MAX(0, MIN(f.ts + f.dur, d.ts + d.dur) - MAX(f.ts, d.ts)) ELSE 0 END) / 1000000.0, 3) AS image_overlap_ms, "
        "ROUND(SUM(CASE WHEN lower(d.name) GLOB '*gc*' OR lower(d.name) GLOB '*waitholdinglocks*' OR lower(d.name) GLOB '*monitor*contention*' THEN "
        "MAX(0, MIN(f.ts + f.dur, d.ts + d.dur) - MAX(f.ts, d.ts)) ELSE 0 END) / 1000000.0, 3) AS gc_lock_overlap_ms "
        "FROM frames f LEFT JOIN deps d ON d.ts < f.ts + f.dur AND d.ts + d.dur > f.ts "
        "GROUP BY f.ts, f.dur ORDER BY f.dur DESC;",
    ))
    report.extend(query_section(
        "Target Thread States",
        processor,
        trace_path,
        "SELECT t.name, ts.state, ROUND(SUM(ts.dur) / 1000000.0, 3) AS state_ms, "
        "COUNT(*) AS slices "
        "FROM thread_state ts JOIN thread t USING (utid) JOIN process p USING (upid) "
        f"WHERE {process_filter} GROUP BY t.name, ts.state ORDER BY state_ms DESC;",
    ))
    report.extend([
        "## Interpretation Boundary",
        "",
        "- `Frame Jank` is authoritative only when `android_frame_stats` is available.",
        "- `FrameTimeline Jank Types` is authoritative when the actual FrameTimeline table is available.",
        "- A zero jank count is meaningful only when that query succeeds and returns frames.",
        "- CPU and slice rows are evidence for follow-up; attribute a stall only after checking "
        "the matching thread-state and dependency window.",
        "",
    ])
    return "\n".join(report)


def main():
    args = parse_args()
    archive = args.diagnostic_zip.resolve()
    if not archive.is_file():
        raise SystemExit(f"Diagnostic ZIP does not exist: {archive}")

    try:
        validate_archive(archive)
    except RuntimeError as error:
        raise SystemExit(str(error))
    with zipfile.ZipFile(archive) as source:
        diagnostic = source.read(DIAGNOSTIC_ENTRY).decode("utf-8", errors="replace")
        with tempfile.TemporaryDirectory(prefix="dpis-perfetto-") as temp_dir:
            trace_path = Path(temp_dir) / TRACE_ENTRY
            trace_path.write_bytes(source.read(TRACE_ENTRY))
            processor = ensure_trace_processor(args.trace_processor)
            report = build_report(archive, diagnostic, trace_path, processor)

    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(report, encoding="utf-8")
        print(f"Wrote {args.output}")
    else:
        print(report)


if __name__ == "__main__":
    main()
