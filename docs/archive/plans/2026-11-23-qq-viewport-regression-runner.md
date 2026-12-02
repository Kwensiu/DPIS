# QQ Viewport Regression Runner Implementation Plan

> Completed and archived on 2026-11-26. The current implementation and remaining evidence limits are
> recorded in the active Modern/Legacy runtime documents and the YukiHook migration record.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development
> (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox
> syntax for tracking.

**Goal:** Add a no-touch ADB runner that validates QQ mini-window and restore paths with
screenshots, visible bounds, verified workload markers, and exported Perfetto evidence.

**Architecture:** Keep the existing manual diagnostic script unchanged. Add one Python
standard-library CLI that launches the existing Debug Automation Activity, uses the exported marker
receiver with a matching session label, captures screenshots and WindowManager dumps, and verifies
the diagnostic ZIP before reporting success. Support one workload scenario per session so
`WorkloadWindow` resolves the intended interval; do not compare mini and fullscreen geometry as if
they were equivalent viewports.

**Tech Stack:** Python 3 standard library, ADB, DPIS Debug Automation Activity/MarkerReceiver,
Perfetto diagnostic ZIP.

---

### Task 1: Test the status and geometry parsers

**Files:**

- Create: `scripts/test_qq_viewport_regression.py`
- Create: `scripts/run_qq_viewport_regression.py`

- [ ] Add behavior tests for CRLF status blocks, latest-session matching, exact workload marker
  validation, FlexibleTaskCaptionView frame parsing, and resize-vs-move classification.
- [ ] Run the focused Python unittest file and confirm the parser tests pass.

### Task 2: Implement the device runner

**Files:**

- Modify: `scripts/run_qq_viewport_regression.py`

- [ ] Implement authorized-device validation for `192.168.5.*`, explicit Activity/receiver
  components, and short-session polling.
- [ ] Implement separate `cold-mini`, `restore`, and coordinate-driven `resize` scenarios; require
  the marker label to match the Activity session label and verify the appended status records.
- [ ] Capture full/mini screenshots and WindowManager/Activity dumps without relying on UIAutomator;
  for restore, derive the drag start from the observed mini bottom edge and screen height.
- [ ] Stop the session, export the private ZIP through `run-as`, verify byte count and SHA-256, and
  assert the packaged `automation-workload` report is available.

### Task 3: Verify and record results

**Files:**

- Modify: `docs/modern-runtime-resync.md`
- Modify: `docs/legacy-runtime-resync.md`

- [ ] Run unit tests and `--help`/syntax checks.
- [ ] Run the runner on the authorized PJZ110 for cold-mini and restore; retain visual and
  marker-backed evidence.
- [ ] Run the resize scenario only with explicit gesture coordinates and report `unchanged`,
  `moved`, or `resized` from before/after frames.
- [ ] Record verified device, visual, WindowManager, frame-timeline, main-thread, and unresolved
  resize findings in the living Modern/Legacy validation docs.
