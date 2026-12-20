# Viewport Scope Projection Decision Implementation Plan

> For agentic workers: use inline task execution with the existing project rules.

**Goal:** Unify app-process permission decisions for system-owned display results and independent window-local results without allowing a window result to replace the display baseline.

**Architecture:** Keep ProcessRuntimeSnapshot immutable and generation-scoped. Add a small pure policy object that combines the frozen route owner with the current DISPLAY/WINDOW/UNKNOWN scope. Both WindowMetrics and app-process configuration/metrics projection call this policy; existing writers only apply the returned decision. RelativeViewport and system_server mutation behavior remain unchanged in this refactor.

**Tech Stack:** Kotlin, JUnit4, existing DPIS viewport models and test fixtures.

---

### Task 1: Lock the decision contract with behavior tests

**Files:**
- Create: app/src/main/java/io/github/kwensiu/dpis/viewport/policy/ViewportProjectionDecision.kt
- Test: app/src/test/java/io/github/kwensiu/dpis/viewport/ViewportProjectionDecisionTest.kt

- [ ] Define the pure result contract for SYSTEM_SERVER + DISPLAY, SYSTEM_SERVER + WINDOW, and UNKNOWN.
- [ ] Add tests proving display ownership forbids app writes, window scope allows only window-local app handling, window scope cannot publish a display marker, and UNKNOWN fails closed.
- [ ] Run the focused test before wiring callers.

### Task 2: Wire WindowMetrics to scope-aware permission

**Files:**
- Modify: app/src/main/java/io/github/kwensiu/dpis/runtime/window/WindowMetricsHookInstaller.kt
- Test: app/src/test/java/io/github/kwensiu/dpis/viewport/ViewportProjectionDecisionTest.kt

- [ ] Resolve current window scope from WindowBoundsState and the returned bounds.
- [ ] Replace the owner-only early return with the shared decision.
- [ ] Preserve the existing display-only fail-closed behavior and allow only a proven WINDOW result to use a window-local override.

### Task 3: Wire configuration and metrics projection to scope-aware permission

**Files:**
- Modify: app/src/main/java/io/github/kwensiu/dpis/viewport/runtime/AppProcessDensityProjection.kt
- Modify: app/src/main/java/io/github/kwensiu/dpis/hooks/ProcessRuntimeSnapshot.kt only if the existing public helper cannot express the result contract
- Test: app/src/test/java/io/github/kwensiu/dpis/viewport/AppProcessDensityProjectionTest.kt

- [ ] Pass the current scope through the decision policy before the SYSTEM_SERVER fail-closed branch.
- [ ] Keep DISPLAY system results immutable and reject UNKNOWN.
- [ ] Allow WINDOW-local projection only when its source is window evidence and its output is stored under a window scope key.
- [ ] Keep marker publication outside app-process projection.

### Task 4: Add the full-screen/window/full-screen state behavior

**Files:**
- Test: app/src/test/java/io/github/kwensiu/dpis/viewport/AppProcessDensityProjectionTest.kt
- Test: app/src/test/java/io/github/kwensiu/dpis/viewport/window/WindowBoundsStateTest.kt if the existing test file owns the transition contract

- [ ] Pin DISPLAY baseline, enter a smaller WINDOW frame, assert window-local handling does not replace the baseline, then confirm two fullscreen observations close the window episode.
- [ ] Assert a later fullscreen callback does not reuse the prior window projection as a source.
- [ ] Keep existing display-only tests and rename only when a test currently conflates display and window semantics.

### Task 5: Verify and audit

**Files:**
- Review all changed files and the plan-linked tests.

- [ ] Run the focused viewport and WindowMetrics tests.
- [ ] Run git diff --check and inspect the complete diff.
- [ ] Run the relevant Modern unit-test task if the focused tests pass.
- [ ] Do not install or change device state in this change.

---
