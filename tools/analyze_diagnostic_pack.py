#!/usr/bin/env python3
"""Read a DPIS diagnostic ZIP or extracted directory.

The report answers the questions that a WeChat font/DPI pack actually needs:

- last ProcessPerformance aggregate per process (not the first snapshot)
- WeChat DPI hot-path evidence versus a module-effects "no effect" filler
- applied in=/out= pairs, including current_px_fallback rows that omit them
- timeline applied counts versus the last aggregate
- second-order *candidates*: incoming px equal to a first-scale output

A candidate is not a double-scale bug. Independent later sizes, including
another object's unscaled 28.2, must still rewrite. Do not treat
|incoming - earlier out| < epsilon (29.0 vs 29.14) as a match.
"""
from __future__ import annotations

import argparse
import collections
import csv
import io
import json
import re
import subprocess
import sys
import tempfile
import zipfile
from datetime import datetime
from dataclasses import dataclass
from pathlib import Path

KV = re.compile(r"([A-Za-z][A-Za-z0-9_]*)=([^,]+)")
ROUND_DP = 2


@dataclass
class AppliedRow:
    time: str
    route: str
    incoming: float | None
    outgoing: float | None
    view: str
    raw: str


@dataclass
class Pack:
    root_name: str
    files: dict[str, str]
    binaries: dict[str, bytes] | None = None


def load_pack(path: Path) -> Pack:
    if path.is_file() and zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as zf:
            files = {}
            binaries = {}
            for name in zf.namelist():
                if name.endswith("/"):
                    continue
                raw = zf.read(name)
                if name.endswith(".pftrace") or name.endswith(".perfetto-trace"):
                    binaries[name] = raw
                else:
                    files[name] = raw.decode("utf-8", errors="replace")
        return Pack(path.name, files, binaries)
    if path.is_dir():
        files = {}
        binaries = {}
        for child in path.iterdir():
            if not child.is_file():
                continue
            if child.name.endswith(".pftrace") or child.name.endswith(".perfetto-trace"):
                binaries[child.name] = child.read_bytes()
            else:
                files[child.name] = child.read_text(encoding="utf-8", errors="replace")
        return Pack(path.name, files, binaries)
    raise SystemExit(f"not a diagnostic zip or directory: {path}")


def section(text: str, start: str, end: str | None = None) -> str:
    begin = text.find(start)
    if begin < 0:
        return ""
    begin += len(start)
    stop = text.find(end, begin) if end else len(text)
    if stop < 0:
        stop = len(text)
    return text[begin:stop]


def heading_section(text: str, start: str) -> str:
    body = section(text, start)
    lines: list[str] = []
    for line in body.splitlines():
        if line.startswith("[") and line.endswith("]"):
            break
        lines.append(line)
    return "\n".join(lines)


def token(line: str, name: str) -> str:
    match = re.search(rf"(?:^|\s){re.escape(name)}=(\S+)", line)
    return match.group(1).rstrip(",;") if match else ""


def kv_map(message: str) -> dict[str, str]:
    return {match.group(1): match.group(2).strip() for match in KV.finditer(message)}


def timeline_tsv_lines(pack: Pack) -> list[str]:
    parsed: list[str] = []
    for row in pack.files.get("timeline.tsv", "").splitlines()[1:]:
        cols = row.split("\t")
        if len(cols) < 9:
            continue
        parsed.append(
            f"{cols[0]} source={cols[1]} category={cols[2]} route={cols[3]} "
            f"stage={cols[5]} routeName={cols[4]} process={cols[6]} "
            f"package={cols[7]} message={cols[8]}"
        )
    return parsed


def timeline_lines(pack: Pack) -> list[str]:
    diagnostic = pack.files.get("diagnostic.txt", "")
    body = section(diagnostic, "[runtime-timeline]\n", "[runtime-self-test]")
    if not body.strip():
        body = section(diagnostic, "[runtime-timeline]\n", "[raw-log]")
    lines = [line for line in body.splitlines() if line.strip()]
    return lines or timeline_tsv_lines(pack)


def _log_window(raw_lsposed: str) -> tuple[datetime, datetime] | None:
    fields: dict[str, datetime] = {}
    for line in raw_lsposed.splitlines():
        if line == "output:":
            break
        name, separator, value = line.partition(":")
        if separator and name.strip() in {"windowStart", "windowEnd"}:
            try:
                fields[name.strip()] = datetime.fromisoformat(value.strip())
            except ValueError:
                return None
    start = fields.get("windowStart")
    end = fields.get("windowEnd")
    if start is None or end is None or end < start:
        return None
    return start, end


def _raw_log_time(line: str, window_start: datetime, window_end: datetime) -> datetime | None:
    match = re.match(r"^\[\s*([^]]+)\]", line)
    if match is None:
        return None
    stamp = match.group(1).strip()
    for pattern in ("%Y-%m-%d %H:%M:%S.%f", "%Y-%m-%d %H:%M:%S"):
        try:
            return datetime.strptime(stamp, pattern)
        except ValueError:
            pass
    for pattern in ("%m-%d %H:%M:%S.%f", "%m-%d %H:%M:%S"):
        year_pattern = "%Y-" + pattern
        for year in (window_start.year - 1, window_start.year, window_start.year + 1):
            try:
                candidate = datetime.strptime(f"{year}-{stamp}", year_pattern)
            except ValueError:
                continue
            if window_start <= candidate <= window_end:
                return candidate
    return None


def system_server_bridge_evidence(
    pack: Pack,
    timeline: list[str],
    target_package: str,
) -> dict[str, object]:
    """Join exported system_server rows only to a bounded, matching capture.

    WHAT IT IS FOR. The exported LSPosed excerpt is windowed and package-filtered, and
    the analyzer additionally joins system_server rows to the unique session id in the
    capture timeline.

    WHY IT FAILS CLOSED. A local LSPosed log may contain adjacent or overlapping captures;
    including an uncorrelated row would turn shared process evidence into a false current-
    session result. The exporter records its actual time window, which this analyzer checks.

    WHEN TO OVERTURN. If the export format replaces windowed text with typed events that
    carry a guaranteed session id and epoch timestamp, consume that schema directly.
    """
    raw = pack.files.get("lsposed-log.txt", "")
    window = _log_window(raw)
    session_ids = {token(line, "sessionId") for line in timeline if token(line, "sessionId")}
    session_id = next(iter(session_ids)) if len(session_ids) == 1 else ""
    candidates = [
        line for line in raw.splitlines()
        if "DPIS_DIAG_HOTPATH" in line and "plane=system_server" in line
    ]
    included: list[str] = []
    excluded_time = 0
    excluded_session = 0
    excluded_package = 0
    rejection_reason = None
    if window is None:
        rejection_reason = "lsposed_capture_window_missing_or_invalid"
    elif not session_id:
        rejection_reason = "capture_timeline_session_id_missing_or_ambiguous"
    else:
        start, end = window
        for line in candidates:
            timestamp = _raw_log_time(line, start, end)
            if timestamp is None or not start <= timestamp <= end:
                excluded_time += 1
                continue
            if token(line, "sessionId") != session_id or token(line, "correlationId") != session_id:
                excluded_session += 1
                continue
            if not target_package or token(line, "package") != target_package:
                excluded_package += 1
                continue
            included.append(line)
    return {
        "lines": included,
        "window_start": window[0].isoformat() if window else None,
        "window_end": window[1].isoformat() if window else None,
        "session_id": session_id or None,
        "candidate_count": len(candidates),
        "included_count": len(included),
        "excluded_time": excluded_time,
        "excluded_session": excluded_session,
        "excluded_package": excluded_package,
        "rejection_reason": rejection_reason,
    }


def message_of(line: str) -> str:
    idx = line.find("message=")
    if idx >= 0:
        return line[idx + 8 :]
    idx = line.find("detail=")
    return line[idx + 7 :] if idx >= 0 else ""


def parse_applied(lines: list[str]) -> list[AppliedRow]:
    rows: list[AppliedRow] = []
    for line in lines:
        if "stage=applied" not in line:
            continue
        route = token(line, "routeName") or token(line, "route")
        msg = message_of(line)
        fields = kv_map(msg)
        incoming = _float(fields.get("in"))
        outgoing = _float(fields.get("out"))
        rows.append(
            AppliedRow(
                time=line[:18],
                route=route,
                incoming=incoming,
                outgoing=outgoing,
                view=fields.get("view") or fields.get("paint") or "",
                raw=line,
            )
        )
    return rows


def _float(value: str | None) -> float | None:
    if value is None:
        return None
    try:
        return float(value)
    except ValueError:
        return None


def last_aggregates(lines: list[str]) -> dict[str, tuple[str, str]]:
    by_process: dict[str, tuple[str, str]] = {}
    for line in lines:
        if "stage=aggregate" not in line or "category=performance" not in line:
            continue
        msg = message_of(line)
        match = re.search(r"process=([^,;]+)", msg)
        process = match.group(1) if match else "unknown"
        by_process[process] = (line[:18], msg)
    return by_process


def parse_route_counts(aggregate_message: str) -> dict[str, dict[str, int]]:
    counts: dict[str, dict[str, int]] = {}
    for part in aggregate_message.split(";"):
        part = part.strip()
        if not part.startswith("route="):
            continue
        body = part[len("route=") :]
        fields = body.split(",")
        if not fields:
            continue
        route = fields[0]
        parsed = {
            "calls": 0, "applied": 0, "skipped": 0, "kept": 0,
            "measuredCalls": 0, "p50Us": 0, "p95Us": 0, "maxUs": 0,
        }
        for field in fields[1:]:
            name, _, value = field.partition("=")
            if name in parsed:
                try:
                    parsed[name] = int(value)
                except ValueError:
                    pass
        counts[route] = parsed
    return counts


def identity_section(diagnostic: str, heading: str) -> dict[str, str]:
    body = heading_section(diagnostic, heading + "\n")
    result: dict[str, str] = {}
    for line in body.splitlines():
        name, separator, value = line.partition(":")
        if separator:
            result[name.strip()] = value.strip()
    return result


def evidence_ref(pack: Pack, line: str, index: int) -> dict[str, object]:
    return {"pack": pack.root_name, "event_index": index, "timestamp": line[:18]}


def frame_timeline_summary(pack: Pack, package: str) -> dict[str, object]:
    binaries = pack.binaries or {}
    trace_names = list(binaries)
    if not trace_names:
        return {"has_data": None, "trace_files": [], "missing_reason": "trace_file_missing"}
    processor = Path(__file__).resolve().parents[1] / "trace_processor"
    if not processor.is_file():
        return {"has_data": None, "trace_files": trace_names, "missing_reason": "trace_processor_missing"}

    def query(trace: Path, sql: str) -> str | None:
        result = subprocess.run(
            [sys.executable, str(processor), "query", str(trace), sql],
            capture_output=True, text=True, encoding="utf-8",
        )
        return result.stdout if result.returncode == 0 else None

    with tempfile.TemporaryDirectory(prefix="dpis-frame-") as temp_dir:
        trace = Path(temp_dir) / trace_names[0]
        trace.write_bytes(binaries[trace_names[0]])
        tables = query(trace, "select name from sqlite_master where type='table' and name in ('actual_frame_timeline_slice','expected_frame_timeline_slice','android_frame_stats','process');")
        if tables is None:
            return {"has_data": None, "trace_files": trace_names, "missing_reason": "trace_processor_query_failed"}
        table_names = {row[0] for row in csv.reader(io.StringIO(tables)) if row and row[0] != "name"}
        if "actual_frame_timeline_slice" not in table_names:
            return {"has_data": False, "trace_files": trace_names, "missing_reason": "frame_timeline_absent", "tables": sorted(table_names)}
        actual = query(trace, "select count(*) from actual_frame_timeline_slice;")
        expected = query(trace, "select count(*) from expected_frame_timeline_slice;") if "expected_frame_timeline_slice" in table_names else None
        package_sql = package.replace("'", "''")
        suffix_sql = package[-15:].replace("'", "''")
        process_sql = "select p.upid,p.pid,p.name,p.start_ts,count(a.id) as frame_rows from actual_frame_timeline_slice a left join process p using(upid) group by p.upid,p.pid,p.name,p.start_ts order by frame_rows desc limit 50;"
        process_rows = query(trace, process_sql)
        target_sql = "select count(*) from actual_frame_timeline_slice a left join process p using(upid) where p.name = '" + package_sql + "' or p.name glob '" + package_sql + ":*' or p.name like '%" + suffix_sql + "';"
        duration_sql = "select count(*),sum(case when dur>16.67*1000000 then 1 else 0 end),sum(case when dur>33.3*1000000 then 1 else 0 end),sum(case when dur>50*1000000 then 1 else 0 end),min(dur)/1000000.0,max(dur)/1000000.0,percentile(dur,50)/1000000.0,percentile(dur,95)/1000000.0,percentile(dur,99)/1000000.0 from actual_frame_timeline_slice a left join process p using(upid) where p.name = '" + package_sql + "' or p.name glob '" + package_sql + ":*' or p.name like '%" + suffix_sql + "';"
        duration_rows = query(trace, duration_sql)
        expected_target = query(trace, "select count(*) from expected_frame_timeline_slice a left join process p using(upid) where p.name = '" + package_sql + "' or p.name glob '" + package_sql + ":*' or p.name like '%" + suffix_sql + "';") if "expected_frame_timeline_slice" in table_names else None
        target = query(trace, target_sql)
        main_thread = trace_main_thread_summary(lambda sql: query(trace, sql), package)

    def scalar(text: str | None) -> int | None:
        if not text:
            return None
        rows = list(csv.reader(io.StringIO(text)))
        try:
            return int(rows[-1][0])
        except (IndexError, ValueError):
            return None

    process_list = []
    if process_rows:
        for row in csv.reader(io.StringIO(process_rows)):
            if row and row[0] != "upid" and len(row) >= 5:
                raw_name = row[2]
                pid = int(row[1])
                if raw_name == "encent.mobileqq":
                    resolved_name = package
                    match_method = "comm_suffix_15"
                    unresolved_reason = None
                elif raw_name == "[NULL]":
                    resolved_name = None
                    match_method = None
                    unresolved_reason = "process_name_and_thread_identity_missing"
                else:
                    resolved_name = raw_name
                    match_method = "exact" if raw_name == package else None
                    unresolved_reason = None if match_method else "package_identity_not_matching"
                process_list.append({"upid": int(row[0]), "pid": pid, "name": raw_name, "resolved_name": resolved_name, "match_method": match_method, "unresolved_reason": unresolved_reason, "start_ts": None if row[3] == "[NULL]" else int(row[3]), "frame_rows": int(row[4])})
    actual_rows = scalar(actual)
    target_rows = scalar(target)
    duration_values = []
    if duration_rows:
        rows = list(csv.reader(io.StringIO(duration_rows)))
        if len(rows) > 1:
            duration_values = rows[-1]
    frame_stats = {
        "total": int(duration_values[0]) if duration_values else None,
        "gt16_67ms": int(duration_values[1]) if duration_values else None,
        "gt33_3ms": int(duration_values[2]) if duration_values else None,
        "gt50ms": int(duration_values[3]) if duration_values else None,
        "min_ms": float(duration_values[4]) if duration_values else None,
        "max_ms": float(duration_values[5]) if duration_values else None,
        "p50_ms": float(duration_values[6]) if duration_values else None,
        "p95_ms": float(duration_values[7]) if duration_values else None,
        "p99_ms": float(duration_values[8]) if duration_values else None,
    }
    if frame_stats["total"]:
        total = frame_stats["total"]
        for key in ("gt16_67ms", "gt33_3ms", "gt50ms"):
            frame_stats[key + "_ratio"] = frame_stats[key] / total
    return {
        "has_data": bool(actual_rows), "trace_files": trace_names,
        "actual_rows": actual_rows, "expected_rows": scalar(expected),
        "target_rows": target_rows, "process_table_target_rows": len(process_list),
        "processes": process_list[:50],
        "target_frame_duration": frame_stats,
        "expected_target_rows": scalar(expected_target),
        "deadline_jank_missing_reason": "expected_actual_jank_type_not_joined",
        "missing_reason": None if target_rows else "frame_timeline_present_target_process_missing",
        "frame_stats_missing_reason": "frame_stats_table_missing" if "android_frame_stats" not in table_names else None,
        "tables": sorted(table_names),
        "main_thread": main_thread,
    }


def trace_main_thread_summary(query, package: str) -> dict[str, object]:
    """Collect scheduler/slice evidence without making old traces fatal."""
    suffix = package[-15:].replace("'", "''")
    proc = query("select upid,pid from process where name = '" + package.replace("'", "''") + "' or name like '%" + suffix + "' order by start_ts desc limit 1;")
    p_rows = [r for r in csv.reader(io.StringIO(proc or "")) if r]
    if len(p_rows) < 2:
        return {"missing_reason": "thread_table_or_target_process_absent"}
    upid, pid = int(p_rows[-1][0]), int(p_rows[-1][1])
    threads = [r for r in csv.reader(io.StringIO(query("select utid,tid,name,upid,is_main_thread from thread where upid=" + str(upid) + ";") or "")) if r]
    main = next((r for r in threads[1:] if int(r[1]) == pid), None) or next((r for r in threads[1:] if len(r) > 4 and r[4] == "1"), None)
    if main is None:
        return {"missing_reason": "thread_state_table_absent"}
    utid, tid = int(main[0]), int(main[1])
    def csv_rows(text: str | None) -> list[list[str]]:
        return [r for r in csv.reader(io.StringIO(text or "")) if r]
    states = {}
    for r in csv_rows(query("select end_state,count(*),sum(dur)/1000000.0 from __intrinsic_sched_slice where utid=" + str(utid) + " group by end_state;"))[1:]:
        states[r[0]] = float(r[2])
    def slices(depth: str = "", limit: int = 30) -> list[dict[str, object]]:
        sql = "select s.name,count(*),sum(s.dur)/1000000.0,avg(s.dur)/1000000.0,percentile(s.dur,95)/1000000.0,max(s.dur)/1000000.0 from slice s join thread_track tt on s.track_id=tt.id where tt.utid=" + str(utid) + depth + " group by s.name order by sum(s.dur) desc limit " + str(limit) + ";"
        return [{"name":r[0],"count":int(r[1]),"total_ms":float(r[2]),"avg_ms":float(r[3]),"p95_ms":float(r[4]),"max_ms":float(r[5])} for r in csv_rows(query(sql))[1:]]
    wbase = "select ts.waker_utid,count(*),sum(ts.dur)/1000000.0,avg(ts.dur)/1000000.0,th.name,p.name,th.tid,p.pid from thread_state ts left join thread th on ts.waker_utid=th.utid left join process p on th.upid=p.upid where ts.utid=" + str(utid) + " and ts.waker_utid is not null group by ts.waker_utid,th.name,p.name,th.tid,p.pid order by "
    def waker_rows(sql: str) -> list[dict[str, object]]:
        return [{"utid":int(r[0]),"count":int(r[1]),"total_ms":float(r[2]),"avg_ms":float(r[3]),"thread_name":r[4],"process_name":r[5],"tid":r[6],"pid":r[7]} for r in csv_rows(query(sql))[1:]]
    wakers_total = waker_rows(wbase + "sum(ts.dur) desc limit 10;")
    wakers_count = waker_rows(wbase + "count(*) desc,sum(ts.dur) desc limit 10;")
    blocked = csv_rows(query("select count(*),sum(blocked_function is not null),sum(waker_utid is not null),sum(io_wait is not null) from thread_state where utid=" + str(utid) + ";"))
    b = blocked[-1] if len(blocked) > 1 else [0,0,0,0]
    raw = csv_rows(query("select count(*) from raw where name='sched_blocked_reason';"))
    cov = csv_rows(query("select count(*),sum(s.dur)/1000000.0 from slice s join thread_track tt on s.track_id=tt.id where tt.utid=" + str(utid) + ";"))
    cov_row = cov[-1] if len(cov) > 1 else [0, 0]
    total_ms = float(cov_row[1])
    running_ms = states.get("R", 0.0)
    return {"utid":utid,"tid":tid,"thread_name":main[2],"process_name":package,"pid":pid,"running_ms":running_ms,"sleeping_ms":states.get("S",0.0),"runnable_ms":states.get("R+",0.0),"disk_sleep_ms":states.get("D",0.0),"slice_coverage":{"total_ms":total_ms,"row_count":int(cov_row[0]),"ratio":total_ms / running_ms if running_ms else None,"missing_reason":None},"top_slices_by_total":slices(),"top_slices_depth0":slices(" and s.depth=0", 20),"top_wakers":{"by_total":wakers_total,"by_count":wakers_count},"blocked_reason":{"raw_event_count":int(raw[-1][0]) if len(raw)>1 else None,"thread_state_rows":int(b[0]),"blocked_function_nonnull":int(b[1]),"waker_utid_nonnull":int(b[2]),"io_wait_nonnull":int(b[3]),"missing_reason":None}}


def summary_json(pack: Pack) -> dict[str, object]:
    diagnostic = pack.files.get("diagnostic.txt", "")
    lines = timeline_lines(pack)
    manifest = identity_section(diagnostic, "[manifest]")
    target_package = manifest.get("package", "")
    bridge = system_server_bridge_evidence(pack, lines, target_package)
    lines = lines + bridge["lines"]
    build = identity_section(diagnostic, "[build-identity]")
    runtime = identity_section(diagnostic, "[runtime-package-identity]")
    identity_keys = ("versionName", "versionCode", "buildId", "gitCommit", "variant", "buildTime", "apkSha256")
    identity_match = all(build.get(key) and build.get(key) == runtime.get(key) for key in identity_keys)
    identity_reason = "all_identity_fields_match" if identity_match else "missing_or_mismatched_identity_fields"
    sha256 = runtime.get("apkSha256") or build.get("apkSha256")
    sha256_status = "valid_sha256" if sha256 and re.fullmatch(r"[0-9a-fA-F]{64}", sha256) else "invalid_or_missing_sha256"
    duration_ms = None
    try:
        duration_ms = int(manifest.get("durationMs", ""))
    except ValueError:
        pass

    display_2208: list[dict[str, object]] = []
    gate_allow = 0
    gate_reject = 0
    rejected_after_write: list[dict[str, object]] = []
    marker_display_rejected_but_applied: list[dict[str, object]] = []
    marker_display_allowed: list[dict[str, object]] = []
    inset_window_preserved: list[dict[str, object]] = []
    cross_counts: collections.Counter[str] = collections.Counter()
    selection_source_field_seen = False
    resolution_reason_field_seen = False
    write_points: collections.Counter[str] = collections.Counter()
    for index, line in enumerate(lines):
        message = message_of(line)
        fields = kv_map(message)
        if fields.get("inputMetricsHeightPx") == "2208" and fields.get("scope") == "display":
            display_2208.append(evidence_ref(pack, line, index))
        decision = fields.get("gateDecision")
        source = fields.get("selectionSource", "unknown")
        reason = fields.get("resolutionReason", "unknown")
        selection_source_field_seen |= "selectionSource" in fields
        resolution_reason_field_seen |= "resolutionReason" in fields
        stage = fields.get("stage", token(line, "stage") or "unknown")
        marker_reason = reason.startswith("system-marker")
        display_source = source in {"PUBLISHED_RECORD", "TRUSTED_DISPLAY"}
        preserved_source = source in {
            "INSET_CONTENT", "WINDOW", "WINDOW_LIKE_BORROW",
            "APP_PROCESS_WINDOW_METRICS",
        }
        cross_counts[f"{source}|{reason}|{decision or 'unknown'}|{stage}"] += 1
        if decision == "ALLOW":
            gate_allow += 1
        elif decision == "REJECT" or fields.get("decision") == "REJECT":
            gate_reject += 1
        route = token(line, "routeName") or token(line, "route") or "unknown"
        if "stage=applied" in line or "stage=mutation_applied" in line:
            write_points[route] += 1
            if decision == "REJECT" or fields.get("decision") == "REJECT":
                rejected_after_write.append(evidence_ref(pack, line, index))
            ref = evidence_ref(pack, line, index)
            if marker_reason and display_source and decision == "REJECT":
                marker_display_rejected_but_applied.append(ref)
            if marker_reason and display_source and decision == "ALLOW":
                marker_display_allowed.append(ref)
            if preserved_source and source != "unknown":
                inset_window_preserved.append(ref)

    aggregates = last_aggregates(lines)
    aggregate_rows: list[dict[str, object]] = []
    for process, (timestamp, message) in aggregates.items():
        for route, counts in parse_route_counts(message).items():
            aggregate_rows.append({"process": process, "timestamp": timestamp, "route": route, **counts})
    primary = max(
        (row for row in aggregate_rows if row.get("calls", 0) > 0),
        key=lambda row: row.get("calls", 0),
        default=None,
    )
    if primary:
        calls = primary.get("calls")
        slow = primary.get("skipped")
        measured = primary.get("measuredCalls", 0)
        calls_per_second = (calls * 1000.0 / duration_ms) if duration_ms and calls is not None else None
        slow_per_second = (slow * 1000.0 / duration_ms) if duration_ms and slow is not None else None
        perf = {
            "calls": calls,
            "slow_calls": slow,
            "calls_per_second": calls_per_second,
            "slow_calls_per_second": slow_per_second,
            "p50Us": primary.get("p50Us") if measured else None,
            "p95Us": primary.get("p95Us") if measured else None,
            "maxUs": primary.get("maxUs") if measured else None,
            "measuredCalls": measured,
            "missing_reason": None if duration_ms else "session_duration_not_emitted",
        }
    else:
        perf = {"calls": None, "slow_calls": None, "calls_per_second": None,
                "slow_calls_per_second": None, "p50Us": None, "p95Us": None,
                "maxUs": None, "measuredCalls": None,
                "missing_reason": "performance_aggregate_not_found"}

    package = manifest.get("package", "") or re.search(r"^package: (.+)$", diagnostic, re.MULTILINE).group(1) if re.search(r"^package: (.+)$", diagnostic, re.MULTILINE) else ""
    frame = frame_timeline_summary(pack, package)
    return {
        "schemaVersion": 2,
        "criteria_version": "lane-aware-marker-v1",
        "success_criteria": {
            "count_2208_display": "descriptive_only; retained 2208 inset content is valid",
            "marker_display_rejected_but_applied": "must_be_zero",
            "marker_display_allowed": "reported_for_matching_marker_display_callbacks",
            "inset_window_preserved": "must_remain_nonzero_when inset/window callbacks are observed",
        },
        "pack": pack.root_name,
        "buildId": build.get("buildId"),
        "identity": {"match": identity_match, "reason": identity_reason,
                     "apkSha256Status": sha256_status,
                     "build": build, "runtime": runtime},
        "count_2208_display": {"value": len(display_2208), "evidence": display_2208[:50]},
        "gate": {"allow": gate_allow, "reject": gate_reject},
        "lane_gate": {
            "marker_display_rejected_but_applied": {
                "value": len(marker_display_rejected_but_applied),
                "evidence": marker_display_rejected_but_applied[:50],
                "missing_reason": None if selection_source_field_seen and resolution_reason_field_seen
                else "selection_source_or_resolution_reason_not_emitted",
            },
            "marker_display_allowed": {
                "value": len(marker_display_allowed),
                "evidence": marker_display_allowed[:50],
                "missing_reason": None if selection_source_field_seen and resolution_reason_field_seen
                else "selection_source_or_resolution_reason_not_emitted",
            },
            "inset_window_preserved": {
                "value": len(inset_window_preserved),
                "evidence": inset_window_preserved[:50],
                "missing_reason": None if selection_source_field_seen else "selection_source_not_emitted",
            },
            "field_coverage": {
                "selectionSource": selection_source_field_seen,
                "resolutionReason": resolution_reason_field_seen,
                "missing_reason": None if selection_source_field_seen and resolution_reason_field_seen
                else "selection_source_or_resolution_reason_not_emitted",
            },
            "cross_counts": dict(cross_counts),
        },
        "reject_after_write_conflict": {"value": len(rejected_after_write),
                                         "evidence": rejected_after_write[:50],
                                         "missing_reason": None},
        "writePoint_distribution": {
            "value": dict(write_points),
            "missing_reason": None if write_points else "no_mutation_events",
        },
        "resources": perf,
        "session_duration_ms": duration_ms,
        "system_server_bridge_filter": {key: value for key, value in bridge.items() if key != "lines"},
        "frameTimeline": frame,
        "evidence": {"timeline_event_count": len(lines), "aggregate_rows": aggregate_rows},
    }


def infer_factor(rows: list[AppliedRow], fallback: float) -> float:
    for row in rows:
        fields = kv_map(message_of(row.raw))
        factor = _float(fields.get("factor"))
        if factor is not None and 0 < factor < 1.5 and factor != 1.0:
            return factor
    return fallback


def second_order_candidates(rows: list[AppliedRow]) -> list[AppliedRow]:
    """Incoming equals a *first-scale output*, not merely near a previous out."""
    scaled_outs: set[float] = set()
    for row in rows:
        if row.incoming is None or row.outgoing is None:
            continue
        if abs(row.incoming - row.outgoing) < 1e-6:
            continue
        scaled_outs.add(round(row.outgoing, ROUND_DP))
    candidates: list[AppliedRow] = []
    for row in rows:
        if row.incoming is None:
            continue
        if round(row.incoming, ROUND_DP) in scaled_outs:
            candidates.append(row)
    return candidates


def wechat_events(lines: list[str]) -> list[str]:
    return [
        line
        for line in lines
        if "route=wechat_dpi" in line or "routeName=wechat_dpi" in line
    ]


def correlation_summary(lines: list[str]) -> dict[str, object]:
    """Report optional join fields without inferring route effectiveness."""
    fields = ("sessionId", "correlationId", "entry", "plane")
    coverage = {field: 0 for field in fields}
    session_ids: set[str] = set()
    correlation_ids: set[str] = set()
    planes: collections.Counter[str] = collections.Counter()
    entries: collections.Counter[str] = collections.Counter()
    marker_publish = 0
    marker_consume = 0
    marker_publish_results: collections.Counter[str] = collections.Counter()
    callback_stages: collections.Counter[str] = collections.Counter()
    callback_reasons: collections.Counter[str] = collections.Counter()
    system_mutations = 0
    for line in lines:
        values = {field: token(line, field) for field in fields}
        for field, value in values.items():
            if value:
                coverage[field] += 1
        if values["sessionId"]:
            session_ids.add(values["sessionId"])
        if values["correlationId"]:
            correlation_ids.add(values["correlationId"])
        if values["plane"]:
            planes[values["plane"]] += 1
        if values["entry"]:
            entries[values["entry"]] += 1
        if "viewport_marker" in line or "DPIS_VIEWPORT_MARKER" in line:
            if "publish" in line:
                marker_publish += 1
                result = token(line, "publishResult")
                if result:
                    marker_publish_results[result] += 1
            if "consume" in line or "marker_app_observe" in line:
                marker_consume += 1
        if "routeName=system_server_callback" in line:
            stage = token(line, "stage")
            if stage:
                callback_stages[stage] += 1
            reason = token(line, "reason")
            if reason:
                callback_reasons[reason] += 1
        if "route=system_server" in line and "stage=mutation_applied" in line:
            system_mutations += 1
    return {
        "event_count": len(lines),
        "coverage": coverage,
        "session_ids": sorted(session_ids),
        "correlation_ids": sorted(correlation_ids),
        "planes": dict(planes),
        "entries": dict(entries),
        "marker_publish": marker_publish,
        "marker_consume": marker_consume,
        "marker_publish_results": dict(marker_publish_results),
        "callback_stages": dict(callback_stages),
        "callback_reasons": dict(callback_reasons),
        "system_mutations": system_mutations,
    }


def raw_lsposed_correlation_summary(pack: Pack) -> dict[str, object]:
    """Count correlation fields on raw LSPosed bridge lines before timeline parsing."""
    raw = pack.files.get("lsposed-log.txt", "")
    lines = [line for line in raw.splitlines() if "DPIS_DIAG_" in line]
    fields = ("sessionId", "correlationId", "entry", "plane")
    coverage = {field: 0 for field in fields}
    session_ids: set[str] = set()
    correlation_ids: set[str] = set()
    for line in lines:
        values = {field: token(line, field) for field in fields}
        for field, value in values.items():
            if value:
                coverage[field] += 1
        if values["sessionId"]:
            session_ids.add(values["sessionId"])
        if values["correlationId"]:
            correlation_ids.add(values["correlationId"])
    return {
        "line_count": len(lines),
        "coverage": coverage,
        "session_ids": sorted(session_ids),
        "correlation_ids": sorted(correlation_ids),
    }


def report(pack: Pack, factor_fallback: float) -> str:
    out = io.StringIO()
    lines = timeline_lines(pack)
    applied = parse_applied(lines)
    factor = infer_factor(applied, factor_fallback)
    module_effects = pack.files.get("module-effects.tsv", "")
    diagnostic = pack.files.get("diagnostic.txt", "")
    manifest = identity_section(diagnostic, "[manifest]")
    target_package = manifest.get("package", "")
    bridge = system_server_bridge_evidence(pack, lines, target_package)
    lines.extend(bridge["lines"])

    print(f"pack: {pack.root_name}", file=out)
    print(f"timeline events: {len(lines)}", file=out)
    print(f"applied with in/out: {sum(1 for row in applied if row.incoming is not None)}", file=out)
    print(f"applied missing in/out: {sum(1 for row in applied if row.incoming is None)}", file=out)
    print(f"factor used for notes: {factor}", file=out)

    correlation = correlation_summary(lines)
    raw_correlation = raw_lsposed_correlation_summary(pack)
    print("\n== system_server bridge filter ==", file=out)
    print(
        f"window: {bridge['window_start']}..{bridge['window_end']}; "
        f"sessionId: {bridge['session_id'] or 'unavailable'}",
        file=out,
    )
    print(
        f"candidates={bridge['candidate_count']} included={bridge['included_count']} "
        f"excluded_time={bridge['excluded_time']} "
        f"excluded_session={bridge['excluded_session']} "
        f"excluded_package={bridge['excluded_package']} "
        f"reason={bridge['rejection_reason'] or 'none'}",
        file=out,
    )

    print("\n== evidence correlation ==", file=out)
    event_count = correlation["event_count"]
    coverage = correlation["coverage"]
    print(f"events: {event_count}", file=out)
    for field in ("sessionId", "correlationId", "entry", "plane"):
        print(f"{field} coverage: {coverage[field]}/{event_count}", file=out)
    print(
        "session ids: " + ",".join(correlation["session_ids"]) if correlation["session_ids"] else "session ids: none",
        file=out,
    )
    print(
        "correlation ids: " + ",".join(correlation["correlation_ids"])
        if correlation["correlation_ids"] else "correlation ids: none",
        file=out,
    )
    print(f"planes: {correlation['planes'] or 'none'}", file=out)
    print(f"entries: {correlation['entries'] or 'none'}", file=out)
    print(f"marker publish events: {correlation['marker_publish']}", file=out)
    print(f"marker consume events: {correlation['marker_consume']}", file=out)
    print(f"marker publish results: {correlation['marker_publish_results'] or 'none'}", file=out)
    print(f"system callback stages: {correlation['callback_stages'] or 'none'}", file=out)
    print(f"system callback reasons: {correlation['callback_reasons'] or 'none'}", file=out)
    print(f"system mutation events: {correlation['system_mutations']}", file=out)
    print(
        "raw LSPosed bridge lines: " + str(raw_correlation["line_count"]),
        file=out,
    )
    raw_coverage = raw_correlation["coverage"]
    for field in ("sessionId", "correlationId", "entry", "plane"):
        print(
            f"raw LSPosed {field} coverage: "
            f"{raw_coverage[field]}/{raw_correlation['line_count']}",
            file=out,
        )

    plan = heading_section(diagnostic, "[diagnostic-plan]\n")
    if plan.strip():
        print("\n== diagnostic plan ==", file=out)
        print(plan.strip(), file=out)

    wechat_section = heading_section(diagnostic, "[wechat-dpi-evidence]\n")
    if wechat_section.strip():
        print("\n== wechat-dpi-evidence ==", file=out)
        print(wechat_section.strip(), file=out)

    print("\n== last performance aggregate per process ==", file=out)
    aggregates = last_aggregates(lines)
    if not aggregates:
        print("none", file=out)
    last_counts: dict[str, dict[str, int]] = {}
    primary_process = ""
    primary_score = (-1, -1, -1, -1, -1, "")
    for process, (time, msg) in aggregates.items():
        print(f"{time} {process}", file=out)
        counts = parse_route_counts(msg)
        applied_total = sum(route.get("applied", 0) for route in counts.values())
        calls_total = sum(route.get("calls", 0) for route in counts.values())
        skipped_total = sum(route.get("skipped", 0) for route in counts.values())
        is_target_process = int(bool(target_package) and process == target_package)
        is_known_process = int(process not in {"", "unknown"})
        # When every route has applied=0, process identity, calls, skipped
        # counts, and timestamp still identify the most informative aggregate.
        # Prefer the target package over auxiliary processes and unknown labels.
        score = (
            applied_total,
            is_target_process,
            is_known_process,
            calls_total,
            skipped_total,
            time,
        )
        if score > primary_score:
            primary_score = score
            primary_process = process
            last_counts = counts
        for part in msg.split(";"):
            print(f"  {part[:480]}", file=out)

    print("\n== wechat vs module-effects ==", file=out)
    wechat = wechat_events(lines)
    filler = "selected but no WeChat DPI route effect observed"
    has_filler = filler in module_effects
    print(f"wechat_dpi timeline events: {len(wechat)}", file=out)
    print(f"module-effects filler present: {has_filler}", file=out)
    if wechat and has_filler:
        print(
            "CONTRADICTION: WeChat DPI hot-path evidence exists, but "
            "module-effects still claims no route effect. Observed modules "
            "must include timeline route=wechat_dpi, not only ProcessPerformance "
            "aggregates.",
            file=out,
        )
    elif wechat:
        print("ok: WeChat evidence present and filler absent.", file=out)
    elif has_filler:
        print("ok: filler matches missing WeChat timeline evidence.", file=out)
    else:
        print("no WeChat selection evidence in this pack.", file=out)
    for line in wechat[:12]:
        print(f"  {line[:240]}", file=out)

    print("\n== current_px_fallback in/out ==", file=out)
    current_px = [row for row in applied if row.route == "textview_current_px_fallback"]
    missing = [row for row in current_px if row.incoming is None]
    print(f"timeline applied: {len(current_px)}", file=out)
    print(f"timeline applied missing in=/out=: {len(missing)}", file=out)
    agg_applied = last_counts.get("textview_current_px_fallback", {}).get("applied", 0)
    if agg_applied:
        print(
            f"last aggregate applied: {agg_applied}; "
            f"timeline/aggregate gap: {agg_applied - len(current_px)}",
            file=out,
        )
    if missing:
        print(
            "current_px applied rows should carry in=/out= like SP/absolute "
            "rewrites; begin/end must keep the same detail string.",
            file=out,
        )

    print("\n== applied incoming histogram (in/out present) ==", file=out)
    sized = [row for row in applied if row.incoming is not None]
    incoming_hist = collections.Counter(round(row.incoming or 0.0, ROUND_DP) for row in sized)
    for value, count in incoming_hist.most_common(20):
        print(f"  in={value:8.2f}  n={count}", file=out)

    print("\n== second-order candidates (incoming == first-scale output) ==", file=out)
    candidates = second_order_candidates(sized)
    print(f"count: {len(candidates)}", file=out)
    print(
        "These are value-space observations only. Same-object already-scaled "
        "Paint must not re-multiply; an independent later size still must.",
        file=out,
    )
    grouped = collections.Counter(
        (
            round(row.incoming or 0.0, ROUND_DP),
            round(row.outgoing or 0.0, ROUND_DP) if row.outgoing is not None else None,
            row.route,
        )
        for row in candidates
    )
    for key, count in grouped.most_common(20):
        print(f"  n={count:4d} {key}", file=out)

    print("\n== timeline applied vs last aggregate ==", file=out)
    if primary_process:
        print(f"primary process: {primary_process}", file=out)
    timeline_applied = collections.Counter(row.route for row in applied)
    routes = sorted(set(timeline_applied) | set(last_counts))
    if not routes:
        print("none", file=out)
    for route in routes:
        timeline_n = timeline_applied.get(route, 0)
        agg_n = last_counts.get(route, {}).get("applied", 0)
        if timeline_n == 0 and agg_n == 0:
            continue
        print(f"  {route}: timeline={timeline_n} aggregate={agg_n}", file=out)

    return out.getvalue()


def viewport_report(pack: Pack) -> str:
    """Print only viewport counters, quirk states, and config/metrics pairs."""
    lines = timeline_lines(pack)
    if not last_aggregates(lines):
        lines = lines + timeline_tsv_lines(pack)
    output = io.StringIO()
    aggregates = last_aggregates(lines)

    print("== viewport read_assert / display_density ==", file=output)
    for process, (_, message) in sorted(aggregates.items()):
        counter_match = re.search(r"(?:^|[;,\s])counters=([^\s]+)", message)
        counter_text = counter_match.group(1) if counter_match else ""
        counter_map: dict[str, int] = {}
        for item in counter_text.split("|"):
            key, separator, value = item.rpartition(":")
            if not separator:
                continue
            try:
                counter_map[key] = int(value)
            except ValueError:
                continue
        read_assert = {
            key: value
            for key, value in counter_map.items()
            if key.startswith("viewport.read_assert/from=")
        }
        display_density = {
            key: value
            for key, value in counter_map.items()
            if key.startswith("viewport.display_density/from=")
        }
        if not read_assert and not display_density:
            continue
        print(f"process={process}", file=output)
        print("  read_assert: " + ("; ".join(f"{key}={value}" for key, value in sorted(read_assert.items())) or "none"), file=output)
        print("  display_density: " + ("; ".join(f"{key}={value}" for key, value in sorted(display_density.items())) or "none"), file=output)

    print("\n== quirk states ==", file=output)
    quirk_events = []
    for line in lines:
        if token(line, "routeName") != "qq_metrics_base_width":
            continue
        status = token(line, "stage") or token(line, "status") or "unknown"
        quirk_events.append((line[:18], status, message_of(line)))
    if not quirk_events:
        print("none", file=output)
    else:
        for timestamp, status, details in quirk_events:
            print(f"{timestamp} status={status} {details}", file=output)

    print("\n== config / metrics pairs ==", file=output)
    pairs: collections.Counter[str] = collections.Counter()
    for line in lines:
        config = re.search(r"(?:^|[\s,])config=([^,\s]+)", line)
        metrics = re.search(r"(?:^|[\s,])metrics=([^,\s]+)", line)
        if config and metrics:
            pairs[f"config={config.group(1)} metrics={metrics.group(1)}"] += 1
    if not pairs:
        print("none", file=output)
    else:
        for pair, count in sorted(pairs.items()):
            print(f"{pair} count={count}", file=output)
    return output.getvalue()


def self_check() -> int:
    synthetic = Pack(
        "self-check",
        {
            "diagnostic.txt": "\n".join(
                [
                    "[diagnostic-plan]",
                    "wechatDpiRoute: selected (targetDpi=380)",
                    "[runtime-summary]",
                    "[wechat-dpi-evidence]",
                    "displayMetrics: mutation applied",
                    "[runtime-timeline]",
                    "11-15 06:13:20.100 source=runtime-transport category=performance "
                    "route=runtime stage=aggregate package=com.tencent.mm "
                    "sessionId=11111111-1111-1111-1111-111111111111 "
                    "correlationId=11111111-1111-1111-1111-111111111111 "
                    "entry=aggregate plane=app-process "
                    "message=process=com.tencent.mm,pid=1;"
                    "route=textview_current_px_fallback,calls=10,applied=8,skipped=0,kept=2",
                    "11-15 06:13:20.200 source=runtime-hotpath category=runtime "
                    "route=font stage=applied routeName=textview_absolute_rewrite "
                    "message=view=TextView, in=29.0, out=27.26, factor=0.94",
                    "11-15 06:13:20.300 source=runtime-hotpath category=runtime "
                    "route=font stage=applied routeName=textview_current_px_fallback "
                    "message=view=TextView, factor=0.94, percent=94",
                    "11-15 06:13:20.400 source=runtime-hotpath category=runtime "
                    "route=wechat_dpi stage=mutation_applied routeName=displaymetrics "
                    "message=densityDpi=480->380",
                    "[runtime-self-test]",
                    "lsposedHotpathProbe: found",
                ]
            )
            + "\n",
            "module-effects.tsv": (
                "source\tprocess\tpid\tmodule\troute\tcalls\tapplied\tskipped\tkept\t"
                "measuredCalls\tp50Us\tp95Us\tp99Us\tmaxUs\tnote\n"
                "diagnostic-plan\tunknown\tunknown\twechat_dpi\twechat_dpi\t0\t0\t0\t0"
                "\t0\t0\t0\t0\t0\tselected but no WeChat DPI route effect observed\n"
            ),
        },
    )
    text = report(synthetic, 0.94)
    required = [
        "CONTRADICTION",
        "timeline applied missing in=/out=: 1",
        "count: 0",
        "textview_current_px_fallback: timeline=1 aggregate=8",
        "sessionId coverage: 1/4",
        "plane coverage: 1/4",
    ]
    failed = [item for item in required if item not in text]
    if failed:
        sys.stderr.write("self-check missing:\n" + "\n".join(failed) + "\n\n" + text)
        return 1
    # 29.0 vs a later 29.14 must not count as second-order.
    near = Pack(
        "near",
        {
            "diagnostic.txt": "\n".join(
                [
                    "[runtime-timeline]",
                    "11-15 06:13:20.200 source=runtime-hotpath category=runtime "
                    "route=font stage=applied routeName=textview_absolute_rewrite "
                    "message=in=31.0, out=29.14, factor=0.94",
                    "11-15 06:13:20.300 source=runtime-hotpath category=runtime "
                    "route=font stage=applied routeName=paint_text_size_fallback "
                    "message=in=29.0, out=27.26, factor=0.94",
                    "[runtime-self-test]",
                ]
            )
            + "\n",
            "module-effects.tsv": "",
        },
    )
    near_text = report(near, 0.94)
    if "count: 0" not in near_text:
        sys.stderr.write("epsilon near-miss was treated as second-order\n" + near_text)
        return 1
    zero_applied = Pack(
        "zero-applied-primary",
        {
            "diagnostic.txt": "\n".join(
                [
                    "[manifest]",
                    "package: com.tencent.mm",
                    "[runtime-timeline]",
                    "11-15 06:13:20.100 source=runtime-hotpath category=performance "
                    "route=runtime stage=aggregate package=com.tencent.mm "
                    "message=process=unknown,pid=1;"
                    "route=resources_read_display_metrics_override,calls=1,applied=0,skipped=1",
                    "11-15 06:13:21.100 source=runtime-hotpath category=performance "
                    "route=runtime stage=aggregate package=com.tencent.mm "
                    "message=process=com.tencent.mm,pid=2;"
                    "route=resources_read_display_metrics_override,calls=3,applied=0,skipped=3",
                ]
            )
            + "\n",
            "module-effects.tsv": "",
        },
    )
    zero_text = report(zero_applied, 0.94)
    if "primary process: com.tencent.mm" not in zero_text:
        sys.stderr.write("zero-applied aggregate selected an invalid primary\n" + zero_text)
        return 1
    sys.stdout.write("self-check ok\n")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "path",
        nargs="?",
        type=Path,
        help="diagnostic zip or extracted directory",
    )
    parser.add_argument(
        "--factor",
        type=float,
        default=0.94,
        help="fallback scale factor when events do not include factor=",
    )
    parser.add_argument(
        "--self-check",
        action="store_true",
        help="run synthetic packing checks and exit",
    )
    parser.add_argument(
        "--summary-json",
        type=Path,
        help="also write the machine-readable summary JSON to this path",
    )
    parser.add_argument(
        "--section",
        choices=("viewport",),
        help="print only one focused diagnostic section",
    )
    args = parser.parse_args(argv)
    if args.self_check:
        return self_check()
    if args.path is None:
        parser.error("path is required unless --self-check is set")
    pack = load_pack(args.path)
    text = viewport_report(pack) if args.section == "viewport" else report(pack, args.factor)
    sys.stdout.write(text)
    if args.summary_json:
        Path(args.summary_json).write_text(
            json.dumps(summary_json(pack), ensure_ascii=False, indent=2) + "\n",
            encoding="utf-8",
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
