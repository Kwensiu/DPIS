# COMPAT Window Density Compatibility Implementation Plan

> Completed and archived on 2026-11-26. The current implementation and remaining evidence limits are
> recorded in the active Modern/Legacy runtime documents and the YukiHook migration record.

> For agentic workers: Execute inline in the current session, task by task, with the user's approval
> already recorded. Preserve existing unrelated worktree changes.

**Goal:** Preserve app-process COMPAT window Configuration density with projected dp extents and
target DisplayMetrics density; reduce repeated same-signature rejected-configuration work after the
r1292 lag report.

**Architecture:** One shared viewport policy decides that only COMPAT + WINDOW preserves
Configuration density. ResourcesImpl, Resources.getConfiguration, ResourcesManager, and
AppProcessDensityProjection use the same decision so cache and writes agree. DISPLAY and
system-server writes retain their current four-field behavior.

**Tech Stack:** Kotlin, Android Configuration/DisplayMetrics, JUnit4, Gradle Modern/Legacy flavors,
adb.

---

## Files

- Modify app/src/main/java/com/dpis/module/viewport/policy/ViewportModePolicy.kt to own the
  route/scope density-write rule and its behavior test.
- Modify app/src/main/java/com/dpis/module/viewport/runtime/AppProcessDensityProjection.kt so its
  cached Configuration output matches the density retained for COMPAT windows.
- Modify app/src/main/java/com/dpis/module/runtime/resources/ResourcesImplOverrideEngine.kt to use
  extent-only writes for COMPAT windows while continuing to project stored metrics.
- Modify app/src/main/java/com/dpis/module/runtime/resources/ResourcesConfigurationRead.kt and
  app/src/main/java/com/dpis/module/runtime/resources/ResourcesManagerHookInstaller.kt to apply the
  same rule at read and resource-creation boundaries.
- Add behavior assertions in app/src/test/java/com/dpis/module/viewport/ViewportModePolicyTest.java,
  app/src/test/java/com/dpis/module/viewport/AppProcessDensityProjectionTest.kt,
  app/src/test/java/com/dpis/module/runtime/resources/ResourcesImplHookInstallerTest.kt, and the
  existing ResourcesConfigurationRead/ResourcesManager behavior tests.
- Update docs/modern-runtime-resync.md and docs/legacy-runtime-resync.md with the confirmed rule and
  device-validation evidence.

## Task 1: Pin the policy

- [x] Add a policy test proving COMPAT + WINDOW preserves Configuration density.
- [x] Add matrix assertions proving COMPAT + DISPLAY, SYSTEM + WINDOW, and SYSTEM + DISPLAY keep
  current density-write behavior.
- [x] Run .gradlew.bat :app:testModernDebugUnitTest --tests
  com.dpis.module.viewport.ViewportModePolicyTest and verify the new expectation fails before
  implementation.

## Task 2: Align every app-process Configuration writer

- [x] Implement the shared policy and use it in ResourcesImpl and ResourcesConfigurationRead.
- [x] Use the same decision in ResourcesManager config creation/update handling.
- [x] Make AppProcessDensityProjection cache the actual projected Configuration density for WINDOW
  while deriving dp geometry from the target density.
- [x] Test that WINDOW retains source density and target dp geometry, DISPLAY still writes target
  density, and repeated WINDOW callbacks remain stable.
- [x] Run the focused ViewportModePolicy, AppProcessDensityProjection, ResourcesImpl, ResourcesRead,
  and ResourcesManager test classes.

## Task 3: Validate both flavors

- [x] Run .gradlew.bat :app:testAllDebugUnitTests.
- [x] Build with .gradlew.bat :app:assembleModernDebug :app:assembleLegacyDebug.
- [x] Install Modern Debug only on authorized 192.168.5. *devices; do not install on 100.73.*.

## Task 4: Repeated configuration rejection performance follow-up

- [x] Trace the r1292 configuration_source_changed counter to the missing-baseline reject branch; do
  not interpret audit counts as writes or CPU time.
- [x] Memoize repeated rejected Configuration inputs per projection entry and foreign Metrics
  densities per package route after per-instance source/output guards; retry changed
  density/route/generation/baseline.
- [x] Add capture-active tests proving identical Configuration/Metrics rejects audit once,
  cross-Resources pixel jitter deduplicates, and changed inputs are rechecked.
- [x] Run full Modern/Legacy unit tests and build both Debug flavors.
- [ ] Install the latest route-wide Metrics memo build on 192.168.5.130; the reconnect attempt timed
  out while the device was offline.
- [ ] Compare scroll feel against the r1292 severe-lag report after the user repeats the same
  page/workload.

## Task 5: Device acceptance

- [ ] Cold start QQ, enter small window once, and confirm the process stays alive and geometry
  scales.
- [ ] Resize while remaining in the small window and confirm geometry follows the window.
- [ ] Return fullscreen and re-enter small window once to detect the prior window/display overwrite
  race.
- [ ] Record that the current diagnostics lack Perfetto/workload markers; use the user's observed
  crash and geometry result for acceptance, not as quantitative performance evidence.
