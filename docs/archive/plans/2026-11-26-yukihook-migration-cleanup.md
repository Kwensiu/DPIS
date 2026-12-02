# YukiHook Migration Cleanup Record

> Status: implementation and Debug validation complete on 2026-11-26. This record is archived;
> active runtime contracts live in `docs/modern-runtime-resync.md`, `docs/legacy-runtime-resync.md`,
> and `docs/adr/0005-dpis-hook-resource-boundaries.md`.
>
> The source migration is ready to submit as logic plus development documentation when the
> performance claim is treated as a separate follow-up. The controlled QQ sample below does not prove
> a jank fix, and release signing/shrink remains unverified.

> **For agentic workers:** Execute the scoped tasks below under the existing runtime route and
> architecture contracts. Integration owns builds and device operations.

**Goal:** Finish the remaining publicly supported YukiHook migration, remove superseded code, and
replace mixed thousand-line runtime files with focused owners while preserving Modern API102 and
Legacy behavior.

**Architecture:** YukiHook owns entry and supported registration; DPIS owns configuration, planning,
state, projection, mutation and evidence. Retain only measured public-API gaps at the flavor
boundary: stable ID/numeric priority, early installation context, previous-generation handle
adoption. Do not use internal bridges, fake callback parameters, a second production entry, or
replay installation solely to change framework infrastructure.

**Tech Stack:** Kotlin/Java17, Android, YukiHook1.5.1, Modern libxposed102, Legacy Xposed82,
existing JUnit4 behavior suites.

## Required invariants

- Modern remains min/target102. API101 is no longer a supported Modern baseline. Legacy remains
  distinct and must not pretend to provide API102 IDs or reload.
- Preserve install order, classloader identity, exactly-once original invocation, exception
  propagation, handle adoption and reload failure recovery.
- Preserve resource creation writes, all four stored mMetrics paths, latest ResourcesImpl identity,
  confirmed-missing reflection cache, package/user/generation/scope gates and font-only fallback.
- Do not merge non-equivalent source records merely to reduce maps. Different nullable/partial
  projection inputs and first-bound paired-valid identity baselines require explicit contracts.
- Split by ownership, not line ranges or extension-function dumping. Aim for focused files around
  200–600 lines; no final migration-owned 1000+ line file without a written cohesive-responsibility
  justification. No new catch-all helper classes or exposed state for the sole purpose of moving
  lines.
- Preserve unrelated existing changes, including ignored site content. Do not commit or publish
  during implementation.

## Task 1: Legacy registration and old aggregate removal

- [x] Evaluate public Yuki registration for the Legacy callback families. It cannot preserve
  synchronous failure/retry receipts, so the minimal flavor-owned native `Xposed82HookRegistration`
  boundary remains intentionally in place with before/after ordering and original exception handling
  preserved.
- [x] Put framework adaptation in `app/src/legacy/java/com/dpis/module/entry/`; keep package
  lifecycle, resources, display/window and font registration in separate focused owners.
- [x] Update `LegacyHookEntry` to the actual runtime owner and remove `LegacyModuleHook` once no
  production or test caller depends on it.
- [x] Update existing Legacy wiring tests to assert the current contract rather than obsolete class
  paths.

## Task 2: Modern runtime boundary

- [x] Split `app/src/modern/java/com/dpis/module/entry/ModernRuntime.kt` into lifecycle adaptation,
  reload/handle reconciliation, configuration policy and package supplements.
- [x] Move framework-independent policy into existing `runtime/planning` owners. Retain one
  RuntimeCoordinator and one authoritative replay state.
- [x] Recheck each native branch in `ModernHookBackend` against public YukiHook1.5.1 capabilities.
  Remove only branches with equivalent public behavior.

## Task 3: Resource owners

- [x] Split `resources/projection/ResourceProjectionCoordinator.kt` into explicit route/episode
  inputs and ordered projection dispatch using existing writer/publication/diagnostics.
- [x] Split `resources/hooks/ResourcesManagerHooker.kt` by registration, create/key input matching,
  callbacks and diagnostic observation.
- [x] Split `resources/hooks/ResourcesReadHooker.kt` by viewport/metrics/configuration/font callback
  handling and shared read observation.
- [x] Split `resources/fallback/ResourcesReadFallback.kt` into viewport target reuse/fallback and
  font-only behavior; retain one public read dispatch contract and one state owner.
- [x] Retire obsolete names and update call sites without compatibility aliases.

## Task 4: Shared font/display complexity

- [x] Split `runtime/font/FlutterSettingsFontHookInstaller.java` into engine lookup, settings
  rewrite, typeface probe and channel registration with one session/cache owner per behavior.
  Preserve Java interop needed by callers.
- [x] Split `runtime/font/ForceTextSizeHookRuntime.kt` by rewrite handling, target lookup and audit.
- [x] Split `runtime/display/DisplayHookInstaller.kt` by display target discovery, callback mutation
  and diagnostics.

## Task 5: Integration and stale-code audit

- [x] Clean the retired ModernAPI101 baseline without erasing the actual low-capability Legacy
  contract. Keep shared code independent of Xposed/Yuki framework types.
- [x] Inspect current references for old ModuleMain, LegacyModuleHook, moved resource names,
  deprecated event DSL and internal Yuki bridge access. Treat archive records as history, not
  production leftovers.
- [x] Review final diff by ownership against CONTEXT, ADR0005 and both living route documents.
  Update their architecture status and explicit remaining upstream gaps.
- [x] Audit final migration-scope file sizes and justify any exception by cohesive responsibility.

## Task 6: Verification after implementation stabilizes

- [x] Run
  `./gradlew.bat :app:testAllDebugUnitTests :app:assembleModernDebug :app:assembleLegacyDebug --no-daemon --no-configuration-cache`
  after all scoped edits: 4,543 tests passed, both Debug APKs assembled.
- [x] Follow local precommit review checks. Release shrink/signing remains unverified because
  release signing inputs are unavailable.
- [x] Inspect each APK for exactly one generated entry, correct metadata, and absence of retired
  entry classes.
- [x] Probe `adb devices`; install both artifacts on authorized `192.168.5.130:5555`, verify hashes,
  reboot between flavor intervals, and leave Modern installed last.
- [x] Capture module/verbose logs for Modern entry, package-ready and resource callback
  reachability; capture the Legacy self-activation boundary. Legacy QQ-specific callback
  reachability remains unverified after the clean flavor-switch reboot. Preserve and restore package
  config; the final comparison left zero QQ keys and zero changed pre-run keys.
- [~] Verify explicit QQ cold launch, scrolling/input workload and on/off frame data. Cold-mini
  produced a mini frame but timed out at `package_ready`; resize timed out at `host_backgrounded`;
  no complete small-window acceptance or jank improvement claim is made.
- [x] Report exact passed/failed/missing evidence. The final Modern launch reached `onPackageReady`/
  `package ready`; Legacy QQ behavior and release shrink remain explicitly limited. Legacy build
  success cannot stand in for Legacy device success, and raw window geometry cannot stand in for
  projection correctness.
