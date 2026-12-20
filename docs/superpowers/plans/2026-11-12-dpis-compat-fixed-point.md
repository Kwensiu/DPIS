# DPIS Compat Fixed-Point Viewport Implementation Plan

> **For agentic workers:** Implement this plan task-by-task with review checkpoints.

**Goal:** Make the app-process compat route behave like a Guise-style fixed-point projection: reject invalid zero geometry, preserve an immutable physical source baseline, reuse an already-installed target, and report APP_PROCESS ownership explicitly without changing the user-visible system route.

**Architecture:** Keep the existing system and compat settings and the system-server marker path. Narrow this change to the app-process Resources metrics route. A valid source baseline is captured before projection for each Resources scope and generation; target values are derived only from that baseline. Invalid geometry is a pass-through diagnostic condition, never a projection source. Cache decisions distinguish target reuse, source reuse, and invalid input.

**Tech Stack:** Kotlin, Android DisplayMetrics/Resources hooks, JUnit4, Gradle Modern/Legacy flavors.

---

### Task 1: Pin compat input and ownership rules

**Files:**
- Modify: app/src/test/java/io/github/kwensiu/dpis/viewport/AppProcessDensityProjectionTest.kt
- Modify: app/src/test/java/io/github/kwensiu/dpis/runtime/resources/ResourcesMetricsReadReuseTest.kt
- Modify: app/src/test/java/io/github/kwensiu/dpis/runtime/resources/ResourcesReadMetricsReuseTest.kt

- [x] Add callable tests for zero/negative geometry rejection, valid target reuse, explicit APP_PROCESS ownership, and preserving a valid baseline across invalid callbacks.
- [x] Run focused tests and confirm the implemented rules with callable behavior tests.

### Task 2: Reject invalid DisplayMetrics before projection

**Files:**
- Modify: app/src/main/java/io/github/kwensiu/dpis/runtime/resources/ResourcesReadHookInstaller.kt
- Modify: app/src/main/java/io/github/kwensiu/dpis/runtime/resources/ResourcesMetricsRead.kt
- Modify: app/src/main/java/io/github/kwensiu/dpis/viewport/runtime/ResourcesMetricsReadReuse.kt

- [x] Add one shared validity rule: width and height must be positive; density and scaled density must be finite and positive when used as a source.
- [x] Classify invalid geometry as pass-through before cache lookup and projection; record only a low-volume invalid-input counter; never remember the invalid source.
- [x] Ensure a later valid source can reuse the last valid baseline after an invalid callback.
- [x] Preserve font-only behavior and the existing system-owned fail-closed path.

### Task 3: Make compat ownership explicit and fixed-point reuse authoritative

**Files:**
- Modify: app/src/main/java/io/github/kwensiu/dpis/viewport/runtime/AppProcessDensityProjection.kt
- Modify: app/src/main/java/io/github/kwensiu/dpis/runtime/resources/ResourcesMetricsReadReuse.kt
- Modify: app/src/main/java/io/github/kwensiu/dpis/runtime/resources/ResourcesReadHookInstaller.kt

- [x] Resolve compat route once per process generation at the existing route snapshot boundary; do not switch owners from a getter callback.
- [x] Mark compat observations as APP_PROCESS owner; reserve SYSTEM_SERVER for consumed system results and unresolved only for deferred input.
- [x] Separate source baseline fields from projected output fields and never replace the baseline with an output or invalid input.
- [x] Make target-equivalent callbacks pass through stable reuse while allowing a real valid physical source change to invalidate the installation.
- [x] Keep stable repeated writes aggregate-only; emit sparse effect events only for real effective transitions.

### Task 4: Verify route semantics and document the boundary

**Files:**
- Modify: docs/modern-runtime-resync.md
- Modify: docs/legacy-runtime-resync.md
- Modify: docs/diagnostic-performance-architecture.md
- Modify: tools/analyze-dpis-diagnostic.ps1 only if a new formal counter needs parsing.

- [x] Document that compat owns app-process output but does not treat zero geometry as a display source.
- [x] Document that effect count is not callback count and source invalidation is distinct from effective writes.

### Task 5: Full verification

- [x] Run focused viewport and Resources cache tests.
- [x] Run gradlew :app:testAllDebugUnitTests.
- [x] Run gradlew :app:assembleModernDebug :app:assembleLegacyDebug :runtime-probe:assembleDebug.
- [x] Run git diff --check and inspect status without touching user-owned site/wiki changes.
- [x] Do not install an APK or alter device state; collect device A/B evidence separately before any performance claim.

## Boundary recorded during implementation

The marker format was not extended with a synthetic route generation or window
identity. `system_server` does not currently receive the app-process snapshot
generation, and the shared runtime path does not expose a stable display id or
window token at the cache boundary. Adding either field without an end-to-end
producer/consumer contract would weaken the ownership proof. The current
implementation therefore enforces generation inside `VirtualDisplayState`,
freezes route facts from `ProcessRuntimeSnapshot`, and keeps device A/B evidence
as a separate runtime validation step.
