# DPIS Architecture Refactor Handoff

## Status

Updated 2026-12-11 for archive. The clean-room rewrite was integrated through the cycle branch into `main`; current source and active documentation are the implementation reference.

This file preserves the pre-merge architecture handoff. Its direction, next-work list, and implementation status below are historical snapshots, not active instructions. The original working principles were to assign one writer per coupled slice, preserve unrelated changes, and classify failures against the actual contract.

The verification details below were worker-reported at the time and did not include device or performance A/B evidence; they are retained for history, not as current validation claims.
## Current Direction (2026-12-08)

At the time of this snapshot, the clean-room branch was the candidate for the app's ownership structure. Its integrated result is now on `main`; the bullets below record the pre-merge direction.

- Organize real feature/domain owners inside `:app` first. Create a root Gradle module only when one complete owner and a removable dependency edge are proven. `:runtime-install-policy` is a narrow exception, not a module-per-policy template; item 51's `:update-policy` extraction was withdrawn.
- Keep Modern API 102 and Legacy API 82 lifecycle, capability, configuration transport, registration, timing, and failure ownership distinct. No shared executor is authorized.
- Item 70 already gives resource-route dispatch a concrete app-internal owner. Item 78 found no additional post-item-77 ownership cut; do not reimplement item 70 or infer performance from it.
- Item 55 integrated the temporary runtime-probe scenarios into Displaytool. Remove `:runtime-probe` only after replacement coverage includes the required launch/recreation/export cases; device/UI behavior remains a separate evidence gate.

## Next Work (historical snapshot, 2026-12-09)

1. Before adopting the clean-room branch, reconcile the original worktree's local `HookPlanRunner.kt` edit against the new resource owner and preserve any behavior that still applies. Review both flavor lifecycles and check runtime effects on an authorized device where the refactor changes a hook path.
2. Use the saved route and scheduler tests as the regression baseline for further Viewport/font work. Item 84 found no source-backed simplification of the per-`Resources` read path. Revisit it when a reproducible counterexample or a measured hot path identifies a specific change.
3. Treat items 75/76 as diagnostics-on observations. A paired cold-start and fixed scroll workload with diagnostics off and on is still needed to attribute the reported jank or measure a gain.

## Clean-room Rewrite Status

Item 83 created `E:/Develop/orca/workspaces/DPIS/dpis-clean-room-rewrite` at `c978746a628d07c4122b20d0253aaec3a1788a38`. Its manifest covers 1,218 tracked app source files and 11 build-configuration files. The original worktree's local `HookPlanRunner.kt` edit was excluded from the baseline. Item 83 holds the manifest method and hashes.

Item 84 closed without a rewrite. The resource-read branches have distinct scope and fallback semantics, and reuse requires a concrete resource identity and an immutable route snapshot. Item 85 added deterministic Kotest properties for cache-key isolation, suppression transitions, and stale receipt rejection in `594d8601`. Both flavors ran the property tests under JUnit 4.

Item 86 reorganized shared and flavor-specific app sources by behavior owner in `eba5d7b3f74918b63b9288eb53d44c152907632a` and `e4100236c0ebf0d484e190450f2ad83ad6fb745b`. Callers, tests, and route docs moved with their owners, and the old paths were removed. The worker reported passing focused Modern/Legacy tests, `:app:testAllDebugUnitTests`, `:app:assembleModernDebug`, and `:app:assembleLegacyDebug`, with no findings in independent review. CodeGraph was unavailable during implementation, so the worker reused the earlier source audit. Deployment and performance remain unmeasured.

Item 88 committed as `1304f43f820158f5f0f29f5e43d8bdbfe67103e0`. The config-owned package-key policy and restore replacement result/stage contracts now live under `config`; backup codecs and UI consume those contracts, removing the reverse config-to-backup owner dependency. Backup wire format, filtering, legacy migration/mirroring, and transaction rollback behavior remain unchanged. The worker reports focused config/backup tests, `:app:testAllDebugUnitTests`, both Debug assemblies, and an independent read-only no-findings review passing through the managed Gradle workflow. No device or performance claim is made.

Item 89 committed as `76db1f318bdf6b4d236347450aa4488aefa973ef`. Local `FontLibraryStore` and `FontLibraryConfigStore` construction now belongs to `fonts.FontLibraryStoreFactory`; `runtime.ConfigStoreFactory` retains only module-config construction and runtime delivery. All production callers were migrated, `DpisApplication` still migrates the private font catalog before module-config initialization, and font storage paths plus the legacy preference migration source are unchanged. All four tracked Modern/Legacy Release baseline and startup profiles were updated for the moved factory methods. Literal source search found no old Kotlin/Java font-factory calls and no runtime-to-font factory edge; CodeGraph did not index `ConfigStoreFactory`, so this boundary check used source search. Focused Modern/Legacy tests passed with 11 cases each; the full suite passed with 2,392 Modern and 2,381 Legacy tests, zero failures or skips; both Debug assemblies passed. Independent read-only review found no blockers. No device validation or performance measurement was performed.

Item 90 committed as `8c59a52917e59ec5c8dc99e4f45bc33401a3d379`. The `fonts` feature now groups library storage/models/files, font runtime support, and diagnostics under their owners; existing `ui`, `hookdomain`, and `device` owners remain distinct. Font tests follow those owner packages, while caller tests remain with their feature; all 41 Java tests changed by this migration were converted to Kotlin. Names drop redundant package prefixes where that preserves meaning; `FontApplyMode` and `ViewportApplyMode` remain explicit sibling-domain names, and `LibraryStore` keeps its broader library lifecycle responsibilities. Callers, active docs, source-path assertions, and the four tracked Modern/Legacy Release profile files were updated; archived docs and component authorities were preserved. Focused font tests passed on both flavors; `:app:testAllDebugUnitTests` passed with 2,392 Modern and 2,381 Legacy tests, zero failures/errors/skips; both Debug assemblies succeeded. Independent read-only review found no source defects. These are worker-reported checks; no device validation or performance claim is made. The unrelated `CONTEXT.md` edit was excluded from the commit.

## Selected Completed Slices

The following records retain contracts still relevant to Viewport/font and diagnostic reasoning. They are historical evidence, not current work; lower-priority implementation details remain in their linked commits and work items.
### Bounded Viewport/font planner input contract (item 56; implementation and independent review complete 2026-12-06)

Replaced `HookExecutionPlanner.buildPlan`'s positional input overloads with the immutable named `HookExecutionPlanner.BuildRequest`. Migrated the shared Modern and Legacy installation paths, diagnostic resolver, font-domain decision, package-ready supplements, and all affected tests. Package default lookup and `HookExecutionPlan` construction remain in the planner; `ModulePackagePlan`, runtime policy, secondary-process suppression, and Modern/Legacy final eligibility, lifecycle, registration, timing, and failure ownership are unchanged. No duplicate combined snapshot, package move, or Gradle module was introduced.

The implementation report records focused Modern/Legacy planner, package/config, font-domain, diagnostic, runtime, and projection tests, `:app:testAllDebugUnitTests`, both Debug flavor assemblies, and `git diff --check` as passing. Independent read-only review found no findings and confirmed all callers migrated with no positional shim; the reviewer did not run tests or builds. These are source/build checks only: no device/runtime validation or behavior change is claimed. The item 56 changes are committed as `b15ae902edd9e6d9a32ab84339659d8965099996` in `Kwensiu/dpis-diagnostic-store-cycle`; pre-existing `:runtime-install-policy` worktree changes were preserved.

**Item 57: target-process selected route evidence (implementation and independent review complete 2026-12-06).** Added a capture-gated `selected/pre-install` event emitted from the actual Modern and Legacy app-process plan boundaries, carrying package/user/process identity, source, requested/resolved Viewport and font modes, and resource/domain route fields. The event is routed through the existing runtime bridge and timeline parser/export. Diagnostic report values recomputed from the host store are now explicitly labeled config-derived/expected; plan selection is not represented as successful registration or runtime effect. No route, eligibility, registration, lifecycle, ordering, or failure behavior changed.

Implementation report: focused Modern/Legacy checks, `:app:testAllDebugUnitTests`, both Debug assemblies, and `git diff --check` passed. The implementation's managed Gradle helper was unavailable; no workflow ID was recorded, and the exited terminal retained no output, so these results are worker-reported rather than independently observed. Independent read-only review found no findings; its initial Legacy sink concern was retracted after tracing `Xposed82Runtime.emitDiagnosticSessionDiscovery`, which binds `XposedBridge::log` before plan selection. No device/runtime validation. Committed as `f507f6784b7fee31ad7815712a890674ea4ad312` on `b15ae902edd9e6d9a32ab84339659d8965099996`. Item 50's pre-existing `:runtime-install-policy` changes remain separate and untouched.

**Item 59: plan-driven hook registration receipts (implementation, independent review, and base validation complete 2026-12-07; item 60/61 assessments, item 62/63/64/65 receipt-boundary follow-ups, and item 66 ownership assessment complete).** Added immutable `RegistrationAttemptIdentity` and capture-gated receipts for native registration calls in the selected generic app-process `HookExecutionPlan`: Modern reports only direct `HookBuilder.intercept` handle-returned/throw outcomes made during the synchronous `HookPlanRunner.run` receipt scope; callback-nested and post-scope registrations are suppressed instead of inheriting the parent attempt. Legacy reports only `XposedBridge.hookMethod` `Unhook`-returned/throw outcomes, with member validation outside that boundary. Attempt IDs join the selected plan only to direct in-scope receipts. Timeline parsing and structured TSV preserve attempt, owner, install source, hook/executable identity, and session/correlation fields. None of these receipts proves route callback execution or effect; no aggregate whole-plan success is claimed. Registration order, exception handling/continuation, retry, lifecycle, hook IDs, and route behavior are unchanged.

Independent review found no generic-path correctness or standards issue. A second review identified missing WeChat-special-route receipts; the claimed Legacy early return was disproved because `WechatDpiRoute.handleLoadPackage` returns false and generic planning continues. The real boundary is that Legacy WeChat registers before the generic plan, and Modern WeChat owns separate module/package-ready/hot-reload callbacks. Item 60 recommends a distinct route attempt, target-user identity (not `ownerUserId`), and explicit selection/registration/effect stages; sink availability is a prerequisite. Item 61 found direct package-ready supplements outside the generic plan; delayed Flutter classloader registrations must not reuse a plan identity. Item 62 bounds generic Modern receipts to the synchronous plan scope. Item 63 adds a distinct attempt only for Flutter settings classloader retry on package-ready and hot-reload replay. Item 64 adds a separate attempt for Modern package-ready typeface retry, including hot-reload replay. Item 65 adds an independent attempt for the Modern QQ manager-metrics viewport supplement on package-ready and hot-reload replay. Item 66 assessed structural extraction and found NO-GO because QQ metrics selection/return remains inside the shared `Resources.getDisplayMetrics()` interceptor. Other supplements and WeChat remain outside telemetry coverage. Do not interpret item 59 as complete all-route coverage.

Managed Gradle workflow `31963dbce8104a192e8407f4782e2061`: sequence 1 focused Modern tests passed (exit 0, 136.631 s); sequence 2 focused Legacy tests passed (exit 0, 74.405 s); sequence 3 `:app:testAllDebugUnitTests`, `:app:assembleModernDebug`, and `:app:assembleLegacyDebug` passed (exit 0, 129.694 s). Existing KSP, Kotlin condition, deprecation, and Gradle 10 compatibility warnings remain. `git diff --check` exited 0 with no actionable lines; only line-ending notices. Independent reviewer ran no tests. No device/runtime validation. Committed as `d1d7d52ee02808727710a46c9d6e21cfe462ddd5` on `f507f6784b7fee31ad7815712a890674ea4ad312`; pre-existing item 50 and other worktree changes were preserved.

**Item 62: synchronous Modern receipt boundary (implementation, independent review, and validation complete 2026-12-07).** Added an explicit receipt lifetime around `HookPlanRunner.run` and Modern callback-depth suppression: direct native registration return/throw calls during the selected-plan scope retain that attempt identity; callback-nested/reentrant calls and registrations made through a retained backend after the scope closes emit no parent-attempt receipt. Hook execution, ordering, exception propagation, retries, lifecycle, and Legacy behavior are unchanged. The worker reports focused Modern/Legacy receipt tests (7 and 5 tests), `RuntimeBridgePlanEventTest` in both flavors, `:app:testAllDebugUnitTests` with 2,345 tests per flavor and zero failures/errors/skips, and both Debug assemblies passed. The managed terminal was released and its handle was stale at coordinator verification, so these Gradle results are worker-reported, not independently observed. Independent read-only review found no findings and ran no tests/builds. No device/runtime validation. Committed as `f7fa6a13b1093e4fea20b35c1cda7e2b2f2dd972` on `d1d7d52ee02808727710a46c9d6e21cfe462ddd5`; eight pre-existing item-50 paths remain uncommitted.

**Item 63: Modern Flutter package-ready font retry receipts (implementation, independent review, and validation complete 2026-12-07).** Added a fresh per-invocation supplement identity for `FlutterSettingsFontHookInstaller.retryWithAppClassLoader` from package-ready and hot-reload replay, only after existing gates pass. The event uses a dedicated supplement route/source and preserves config-owner `ownerUserId`, process, capture correlation, and timeline/TSV identity; native receipts report only `HookBuilder.intercept` handle returns/throws. It does not reuse the generic plan ID, claim callback execution or font effect, or cover other supplements/WeChat. Item 62's scope closure suppresses callback-nested and post-return registrations from inheriting this attempt. Existing gates, ordering, dedup/retry, Legacy, and WeChat behavior are unchanged. Managed workflow `c8e744f258688242175af23cfe482c68`: focused Modern receipt tests, focused Legacy receipt tests, and `:app:testAllDebugUnitTests` recorded exit 0 in the worker terminal log; both Debug assemblies were worker-reported passed. `gradle_run.py status` returned `finished` without a stored run result and the managed terminal tail is empty, so assembly evidence remains worker-reported. Independent read-only review found no findings. No device/runtime validation. Committed as `e9683fe6bd6f3a8ffec2b644bc5caac712a3734a` on `f7fa6a13b1093e4fea20b35c1cda7e2b2f2dd972`; eight pre-existing item-50 paths remain uncommitted.
**Item 64: Modern package-ready typeface supplement receipts (implementation, independent review, and managed validation complete 2026-12-07).** Added a distinct per-invocation identity for `AppProcessHookInstaller.installTypefaceHooks` from package-ready and hot-reload replay, created only after the existing non-system/process and enabled-typeface gates pass. The route uses the config owner's `ownerUserId` and the lifecycle process; each receipt reports only the synchronous native `HookBuilder.intercept` return/throw outcome. It does not reuse `execution_plan`, claim aggregate installation success or font effect, or extend coverage to other supplements/WeChat. Item 62's receipt scope suppresses callback-nested and post-return registrations from inheriting this attempt. Existing gates, PID deduplication, partial-failure/continuation/retry behavior, ordering, capture gating, Legacy, and WeChat remain unchanged. Managed workflow `1d512a7b622d2c152942d07d0014fc75`: focused Modern and Legacy tests, `:app:testAllDebugUnitTests`, and both Debug assemblies recorded exit 0 in the retained worker transcript; the workflow is finished and its terminal tail is empty. Gradle emitted Kotlin/Android deprecation and Gradle 10 compatibility warnings. Independent read-only review found no findings and ran no checks. No device/runtime validation. Committed as `bb3c9810c07faed816cd1afb36bd838b9f7152dc` on `e9683fe6bd6f3a8ffec2b644bc5caac712a3734a`; the eight pre-existing item-50 paths and pre-existing `docs/modern-runtime-resync.md` change remain uncommitted.
**Item 65: Modern QQ manager-metrics supplement receipts (implementation and independent review complete 2026-12-07).** Added a separate per-invocation identity for the QQ viewport supplement on package-ready and hot-reload replay, preserving configuration-owner `ownerUserId`, process, source, and capture correlation. Receipts describe only synchronous native registration returns/throws; they do not imply the readiness event, successful metrics consumption, or viewport effect. Existing gates, registration order, rollback, attempted-loader reset, and retry behavior remain unchanged. Managed workflow `8d63283eb62e00f485fdc579badb5dfe`: the worker reports focused Modern/Legacy tests, `:app:testAllDebugUnitTests`, and both Debug assemblies passed with exit 0 and no failed tasks. The workflow is finished, but its managed terminal tail is empty, so results are worker-reported rather than coordinator-observed. Independent read-only review found no actionable findings; it noted the new integration test does not assert the consumer-visible metrics-owner result. No device/runtime validation. Committed as `fac53c2471ce5c2a2b35f8c48b61cb2e65d978ea` on `bb3c9810c07faed816cd1afb36bd838b9f7152dc`; the pre-existing item-50 changes remain uncommitted.
**Item 66: QQ manager-metrics owner boundary assessment (read-only; NO-GO at the pre-item-67 boundary, 2026-12-07).** At `fac53c2471ce5c2a2b35f8c48b61cb2e65d978ea`, `ResourcesProbeHookInstaller` owned QQ registration/state and the single `Resources.getDisplayMetrics()` interceptor that selected and returned QQ `customMetrics`; moving registration alone would have left consumption behind. Existing tests did not prove the consumer-visible metrics, so extraction was NO-GO until one-hook composition had exact metrics/fallback tests, registration-order/rollback/retry/hot-reload coverage, and old-owner deletion proof. Item 67 has since met that source/JVM evidence gate; see the completion record below. The assessment made no source, build, device, or commit changes.

#### Item 67: complete QQ metrics owner behind the single Resources hook (implementation, validation, and review complete 2026-12-07)

Commit `8ee76d1bc5a81c575cf3d085d92457ef56a0041d` on parent `fac53c2471ce5c2a2b35f8c48b61cb2e65d978ea` moves QQ manager registrations, state, and metrics selection from `ResourcesProbeHookInstaller` to `QqMetricsOwner`; `DisplayMetricsProviderRegistry` is the composition point for the one existing `Resources.getDisplayMetrics()` hook. The generic installer retains only its shared hook and a fallback that calls the viewport override only while the live probe gate is enabled. The owner is installed for either resource probes or QQ isolation, so probe-only copy hooks remain available without enabling metrics isolation. The Modern test fixture models QQ's `customMetrics` as a static field, matching the production reflection contract.

Focused tests exercise the manager's consumer-visible QQ metrics result, original fallback for missing owner and probes-disabled viewport handling, probe-only copy hooks, the seven-registration order, reverse rollback/retry, and reset wiring. Managed workflow `7734e1cf30d6342f6fd8b7d5792f9888` sequence 11 passed `:app:testAllDebugUnitTests` and both Debug assemblies; sequence 12 passed `RuntimeEntryWiringTest` in both flavors. Independent final review found no findings. No device or performance validation was performed.

Item 68 completed the read-only audit and authorized this bounded slice. Item 70 implemented the route installer, passed focused Modern/Legacy behavior tests, `:app:testAllDebugUnitTests`, both Debug assemblies, and the final focused rerun after deleting the source-text assertion. It is committed as `132b73cfc978be2a699803f008436202704c4f05`; no device or performance validation was performed.

### Item 77: bounded app-process font resolution reuse (implementation, validation, and review complete 2026-12-08)

Owner-provided QQ cold-start evidence reports SplashActivity jank frames of 1.8s/1.27s/0.84s, bindApplication at 1.95s, inflate/nativeLoad contention, about 4.2 CPU seconds on DPIS-diagnostic, frequent font resolution, and ResourcesImpl conflict. The raw trace was not available for this implementation review, so these values were not independently remeasured and do not attribute the long frame to DPIS. Three `ResourcesReadCallbacks.configuration` branches that proceed to font handling—the existing Resources identity decision, a display-scope decision miss, and the frozen-route success path—resolve font before returning; the fallback `ResourcesConfigurationRead.apply` path resolves font before its stable configuration reuse check. Each path resolves at most once per callback, so the repeated work is across `getConfiguration` calls. The reported 62,234 resolve samples cannot be assigned to one branch from source alone. This is distinct from the earlier captures documented under item 67 and `docs/modern-runtime/history.md`.

The bounded fix adds an explicit owner-reuse resolver in `app/src/main/java/com/dpis/module/runtime/font/FontScaleOverride.kt` and a weak `Resources`-identity receipt in `app/src/main/java/com/dpis/module/runtime/font/ResourcesFontScheduler.kt`. Reuse requires the same package, immutable process-route generation, normalized input fontScale bits, target-factor bits, and scheduler state version; it returns the exact post-suppression result. Scheduler state versions advance before production state-map transitions, and receipt publication is skipped if the version changed during suppression. Only the three shared `ResourcesReadCallbacks.configuration` branches and `ResourcesConfigurationRead.apply` for a concrete `Resources` owner opt in. The default resolver, Legacy `ResourceReadHooks`, `ResourcesManagerConfiguration`, `ResourceProjectionCoordinator`, ownerless callers, and store-backed fallback remain uncached.

`app/src/test/java/com/dpis/module/runtime/font/ProcessRuntimeSnapshotFontTest.kt` covers stable owner reuse, base-to-target suppression transition, route-generation invalidation, default-resolver non-publication, and transition-before-publication rejection. Focused Modern/Legacy tests passed for this test class plus `ResourcesConfigurationReadReuseTest`, `ResourcesReadFontMetricsTest`, `ResourcesReadRelativeScaleTest`, and `ResourceProjectionGateTest`. `:app:testAllDebugUnitTests` passed with 2,384 Modern and 2,373 Legacy tests, zero failures or skips; `:app:assembleModernDebug` and `:app:assembleLegacyDebug` passed. Independent read-only review found no remaining issues. No device or performance A/B was run. The code is committed as `6ec7e509f581c04bd3a8f7f73056e69f74c01671`; revert by removing the four explicit opt-ins and the owner-reuse receipt path.

### RuntimeTransport writer, codec, and correlation (items 72/74/81; implementation and verification complete 2026-12-08)

`RuntimeEventWriter` owns asynchronous queueing, batching, worker state, write statistics, and writability caching. `RuntimeEventCodec` owns event-line encoding and parsing. `RuntimeTransport` owns session/capture policy, bridge dispatch, shell I/O, and close ordering. `stopSnapshot` flushes accepted writes before reading and deleting the file. `cancel` closes and deletes the file without snapshot flushing. Item 81 preserves append-time session/correlation across capture switches. Appends rejected by the close gate retain failure accounting and publish diagnostics after releasing `STATE_LOCK`.

Focused Modern and Legacy `RuntimeTransportTest` runs, `:app:testAllDebugUnitTests`, both Debug assemblies, and final `git diff --check` passed after the final edits. A fresh independent read-only review found no findings. These are worker-reported checks; no device/runtime validation or performance measurement was performed. The combined selective commit is `613d15a13ec0e91c1b4992d8df45e09ec4ca9e61` on `6ec7e509f581c04bd3a8f7f73056e69f74c01671`. Existing JSON control-character escaping and permissive unterminated-string parsing were unchanged; they predate item 74 and remain separate follow-up candidates.
## Device Evidence Boundary

Historical AVD inventories, package installs, and device state are not maintained here as current facts. A device claim needs its own authorized item, a fresh read-only baseline, and a demonstrated recovery path; old logs or framework/root presence do not prove DPIS route acceptance, scope, or rendered output.
***

## Goal

Make the complete Viewport/font chain, from user configuration and persistence through route planning, flavor adapters, hook registration, resource effects, and diagnostics, clear enough to diagnose and repair without merging distinct contracts. Reduce accidental coupling inside `:app` before considering more Gradle modules, and migrate Java to Kotlin only when the boundary and callable surface are understood.

## Current Source Facts

- `:app` contains Modern and Legacy flavors. Package folders organize source but do not enforce dependency boundaries.
- Local package configuration remains the user-owned source of truth. Modern remote preferences are a one-way runtime projection; Legacy retains its separate `XSharedPreferences` mirror/read path.
- `RuntimeInstallPlanner` and the pure `:runtime-install-policy` module own shared package/user/process applicability only. Modern and Legacy retain final eligibility and execution.
- `ResourcesHookPlanInstaller` owns shared Manager/Impl/Read route dispatch. Projection identity/state, font effects, and flavor-local registration remain separate owners.
- Runtime evidence distinguishes expected configuration, selected plan, native registration receipts, and later callback/effect events. One stage must not be reported as proof of another.
***

## In-App Organization Direction

Organize around behavior ownership and dependency direction, not directory count or a prescribed layer tree. Keep current package names unless a behavior-driven slice removes an actual responsibility from an old owner. UI can remain with its feature; do not introduce `presentation/` by default.

Root Gradle modules require a complete responsibility, one-way dependencies, a concrete `:app` edge that disappears, and tests/build evidence. If persistence, transport, lifecycle, effects, or substantive callers stay in `:app`, keep the boundary app-internal. `:runtime-install-policy` remains the only validated narrow exception recorded here.

The temporary `:runtime-probe` is not a production layer. Its useful scenarios were integrated into Displaytool under item 55; removal of the APK still requires replacement and evidence checks rather than a source move alone.
***


## Architecture Views And Drift Controls

This handoff contains three different architecture views. They must not be merged into one implementation instruction:

1. **Current source ownership** is factual and follows `app/src/**`, current callers, lifecycle callbacks, installation paths, registration paths, and tests.
2. **Approved implementation slice** is the only scope that may change source in the current phase. Its exact files, names, inputs, outputs, dependency edges, exclusions, tests, deletion gate, and rollback condition are authoritative.
3. **Speculative target boundaries** describe possible future deep modules. They are discussion-only until a later slice receives its own approved contract. A target module name or arrow does not authorize creating a package, Gradle module, interface, adapter, or engine.

Every implementation slice must carry this minimum anti-drift record before source edits:

- physical owner and package path;
- canonical type and function names, including names that must not be introduced;
- immutable inputs and outputs, with each decision stage distinguished from later execution plans;
- solid dependency edges and forbidden reverse or duplicate edges;
- lifecycle, capability, transport, registration, timing, and failure semantics that remain flavor-local;
- callable behavior tests, plus one minimal structural check only where the wiring contract cannot be called;
- deletion condition for the old owner or policy, and rollback condition if parity or behavior changes.

Implementation review must compare the final diff against that record. A slice is incomplete if the code passes compilation but leaves a second owner, compatibility alias, parallel policy, unapproved module, ambiguous plan name, or an undocumented dependency edge. If the source proves that a target edge has no singular dispatch owner, defer that edge rather than implementing both sides.

The repository's verification layers are separate: behavior tests prove callable decisions; structural checks prove uncallable ownership and dependency wiring; Modern/Legacy tests prove equivalent decisions and intentional divergences; builds prove flavor wiring; device evidence proves runtime claims. Passing one layer does not satisfy another. Before a real commit, the full unit-suite gate in `AGENTS.md` remains mandatory.

The historical package/process decision and its current narrow policy boundary are summarized below; only the currently authorized slice may change source.
***

## Non-Negotiable DPIS Semantics

- Local package configuration remains the sole user-owned source of truth. Modern remote preferences are a one-way runtime projection; remote data must not overwrite existing local values. Follow `docs/runtime-configuration-delivery-roadmap.md` for migration and delivery rules.
- Keep Modern libxposed API 102 and Legacy Xposed API 82 adapters distinct. Do not route Legacy through Modern service APIs or claim Legacy supports Modern hot reload.
- Model capability differences explicitly. A common planner may share decisions, but it must not invent capabilities unavailable in one flavor.
- Preserve user-scoped package identity and fail-closed behavior. Do not simplify snapshot identity or property fallback during module extraction.
- Treat runtime properties as transport/fallback, not as a second user-editable source of truth.
- Runtime route and viewport ownership semantics remain governed by `CONTEXT.md`, `docs/modern-runtime-resync.md`, and `docs/legacy-runtime-resync.md`; module movement must not redefine them.

## Reference Review: LuckyTool (2026-12-06)

The read-only comparison used `E:/System/Documents/GitHub/archive/LuckyTool`. Borrow its feature/host grouping and explicit OS/ROM evidence inventory, not its broad static scope, centralized dispatcher, compatibility thresholds, or realtime claim. Keep Modern and Legacy lifecycle and identity evidence distinct. This comparison authorizes no runtime behavior change or module boundary.
***

## Completed Decisions and Deferred Boundaries

- Candidate 1 and Legacy owner-user parity established shared package/process planning while leaving final eligibility and lifecycle in each adapter (`93dfe5ce`, `779ea772`). The bounded diagnostic-store cycle removal is committed as `076e8639`.
- Canonical package mutation and Modern configuration-read ownership were completed in `2194c247` and `e794bec`; local configuration remains authoritative and Legacy delivery remains distinct.
- App-internal planning and projection ownership work is recorded in `9824e149`, `3091ba8`, `af905a0`, and `68212c4`. These commits do not authorize a shared runtime engine or a new module.
- The broader shared executor remains no-go: Modern and Legacy differ in lifecycle, capability, registration order, timing, retry, and failure ownership. Keep those adapters separate unless a future contract proves exact equivalence.
- Extracting `HookRuntimePolicy` store factories remains no-go until a single owner can preserve null/default, `has-*`, owner identity, and desired/effective-state semantics across all callers.
- Stable-target/window-borrow and stable-target recovery remain distinct effects. Do not merge them without a decision model and tests that preserve callback/stored timing, configuration ownership, pixel policy, and fallback conditions; device evidence remains required for output claims.
- Validate APK entries, shrinker rules, native assets, and both flavor entry paths for any future packaging or module-boundary change.
***

#### Narrow pure decision-module extraction (item 50; implementation, requested validation, and independent review complete 2026-12-06)

This is a bounded exception to the broader runtime-module deferral above, not approval for a shared runtime engine or general module split. Extract only the pure package/process applicability and secondary-process viewport-suppression decision from `RuntimeInstallPlanner` into a Kotlin/JVM subproject. The new module must not depend on Android, persistence, `ConfigSnapshot`, `ModulePackagePlan`, `HookExecutionPlan`, or hook registration. The app adapter retains owner-scoped `(packageName, ownerUserId)` configured lookup and maps the pure decision back to `ModulePackagePlan`; Modern and Legacy retain final hook eligibility and their distinct lifecycle/registration behavior.

The fixed-point review at `8ee76d1bc5a81c575cf3d085d92457ef56a0041d` reported focused planner tests (8/8 per flavor), module tests (4/4), full debug unit tests (2,334 per flavor), and both Debug assemblies passing; the independent reviewers did not rerun checks. One reviewer noted low-confidence type/data-clump smells, not standards violations. The combined dirty-tree diff also contained Typeface/QQ receipt documentation in `docs/modern-runtime-resync.md:29-38` from separate items 64/65; keep those hunks out of an item-50-only commit. Item 50 remains uncommitted; its review fixed point is historical and the current oracle HEAD is `6ec7e509f581c04bd3a8f7f73056e69f74c01671`.

Next: keep `:runtime-install-policy` narrow; do not forward `ConfigSnapshot`, `ModulePackagePlan`, or hook execution into it. Consider another module only when one complete owner removes a real `:app` dependency edge.
***

#### Item 51: `:update-policy` extraction withdrawn (2026-12-06)

The owner withdrew this move. `UpdateCoordinator`, `UpdatePromptPolicy`, their behavior tests, and all update behavior remain in `:app`.
***


**Runtime registration ownership reassessment: no-go at `68212c4b164a35001e105c173201e35864adde10`.** Modern `HookPlanRunner` owns its plan-driven order; Legacy `Xposed82Runtime` retains Xposed82 callback timing, prefork, synchronous registration receipts, ordered hook families, and flavor-local failure handling. A shared executor/engine would erase those contracts. Reconsider only with per-flavor ordered registration, supplement/retry, callback-timing, and failure-receipt behavior matrices; keep separate executors and validate API/build compatibility. Device behavior remains separately gated by ADR-0005.

#### Bounded in-app planner input reduction (authorized; completed 2026-12-06)

`RuntimeInstallPlanner.appProcessPlan` accepts `HookExecutionPlan` but reads only `viewportEnabled` when deciding secondary-process viewport suppression. Replace that parameter with `effectiveViewportEnabled: Boolean`; Modern `RuntimeHookInstallation` and Legacy `Xposed82Runtime` pass the bit from their already-built initial plan. Do not move plan construction or final flavor eligibility into the shared planner.

Preserve package/user identity and configured-state checks, the DPIS-disabled skip, process-name matching, secondary viewport suppression/reporting, and each flavor's final route/font eligibility. Existing Modern secondary-process suppression coverage and Legacy effective-mode-off `SYSTEM_EMULATION` coverage remain normative.

Scope was limited to `RuntimeInstallPlanner.kt`, its two production callers, and affected `RuntimeInstallPlannerTest.kt` helper/assertion updates. No module extraction, shared executor, `HookBackend`, configuration-policy, resource-route, or device changes. Focused Modern/Legacy planner tests, `:app:testAllDebugUnitTests`, and both Debug assemblies passed in Gradle workflow `850da79ca9d7a919f3a96a11ecad7582`; an independent read-only review found no code findings. No device validation was run, so this dependency-only change makes no runtime or device claim.

#### 5a. Keep Debug Agent adapters explicit (authorized; implementation completed 2026-12-06)

The Debug Agent is one same-UID ContentProvider surface with two caller adapters: the existing in-app/Debug adapter and the host MCP adapter. The Provider remains the owner of authorization, request decoding, method dispatch, adapter selection, lab gating, and export URI validation; `AgentService` remains the diagnostic/configuration operation owner; `AdbTransport` remains the host MCP transport owner. The adapter marker is transport metadata, not a second configuration source or a new runtime policy.

The completed slice accepts optional `adapter=mcp` metadata, rejects unknown values, removes the metadata before operation-specific key validation, and selects `mcpAdapterEnabled` only for MCP-tagged lab operations. Diagnostic export reads use `content://<package>.agent/mcp-exports/<session>` for MCP and preserve `exports/<session>` for the existing adapter. Same-UID and debug-build checks remain unchanged. The old single-switch behavior was incorrect for independent Debug/MCP settings and is deleted at the gate; no dispatcher, Gradle module, Modern/Legacy runtime path, or device behavior was changed.

Evidence: `app/src/debug/java/com/dpis/module/agent/AgentProvider.kt`, `app/src/test/java/com/dpis/module/agent/AgentServiceTest.kt`, `tools/dpis-agent/src/dpis_agent/adb_transport.py`, and `tools/dpis-agent/tests/test_adb_transport.py`. The Python contract suite passed 17 tests, and the owner-confirmed rerun passed the focused Kotlin Agent/Provider tests, `:app:testAllDebugUnitTests`, and both Debug flavor assemblies. An independent read-only review found no code findings. No device validation was performed.


#### Bounded Resources plan dispatch owner (item 70; completed 2026-12-07)

`ResourcesHookPlanInstaller` now owns the app-internal dispatch of Manager, Impl, and Read routes and their resource-specific debug gates; `HookPlanRunner` delegates to it. Existing route decisions and Modern/Legacy adapter boundaries remain in place, as do font routes and per-`Resources` projection ownership. The superseded runner helper and source-text-only dispatch assertion were removed in favor of behavior coverage. No Gradle module or runtime behavior change was intended.

Evidence: `ResourcesHookPlanInstaller.kt`, `HookPlanRunner.kt`, `ResourcesHookPlanInstallerTest.kt`, and the affected `AppProcessHookInstallerTest.kt`. Focused Modern/Legacy tests passed; `:app:testAllDebugUnitTests` passed with 4,737 tests and no failures or skips, and both Debug assemblies passed. After the source-text assertion was removed, the focused Modern/Legacy installer tests passed again. No device or performance evidence was collected.

## UI Ownership

`presentation/` is optional, not a required feature layer. Keep a simple screen with its feature owner; introduce a presentation boundary only when it owns a real independent state machine, multi-screen composition, or stable adapter contract. Do not create or preserve it solely for SonarCloud coverage. Backup/diagnostics extraction remains deferred while it would forward picker, shell, editor, runtime-launch, permission, or transactional-restore responsibilities instead of removing an owner edge.
***

## Verification and Rewrite Gates

For each slice, run focused behavior tests after the final edit, then the repository-required `:app:testAllDebugUnitTests` before committing. Run both debug assemblies after shared runtime, flavor adapter, dependency, or packaging changes:

```powershell
.\gradlew.bat :app:testAllDebugUnitTests
.\gradlew.bat :app:assembleModernDebug :app:assembleLegacyDebug
```

Keep one exact regression example for every fixed bug. Use the existing JUnit 4 and `kotest-property` setup for deterministic properties where generators, shrinking, or state sequences add coverage. Prefer finite exhaustive checks for small, fully enumerable domains. Verify discovery and execution in both flavor test tasks. Record the domain and assumptions for any formal proof separately from test results.

Android/Xposed lifecycle, reflection, native registration, and rendered effects require behavior tests and device evidence where they can affect runtime; record counterexamples and unverified assumptions rather than claim proof. A successful save, selected plan, hook-ready event, or build does not prove downstream registration or effect.

For performance claims, retain raw Perfetto and pair diagnostics-off/on runs for cold start, a fixed scroll/recycle workload, and Resources/font callbacks separately. Report route callback/resolve/cache/lock counts, process/thread CPU, and frame p50/p95/p99 with paired ratios and uncertainty. Claim 100x only for a named operation whose measured ratio supports it, not for end-to-end startup by implication. Track production LOC removed as an outcome, never a quota; delete an old path only after callers, behavior tests, both flavor builds, and runtime evidence where effects change are clear.
***
## Deferred Boundaries

- Do not create a shared Modern/Legacy executor or broad runtime Gradle module from the target diagram alone.
- Do not merge stable-target/window-borrow with stable-target recovery; their ownership and timing contracts differ.
- Package mutation is already defined by the owner-aware complete-value writer; do not reopen it without a concrete behavior failure.
***

## Historical Package/Process Decision

Candidate 1 and Legacy parity are complete in commits `93dfe5ce` and `779ea772`; item 45 later narrowed `RuntimeInstallPlanner.appProcessPlan` to the effective viewport input. Item 50 extracts only pure package/process applicability and secondary-process viewport suppression into `:runtime-install-policy`; it does not own configuration storage, `ModulePackagePlan`, hook planning/execution, or final flavor eligibility.

Keep `(packageName, ownerUserId)` identity and the precedence of configured-package applicability, DPIS enablement, then secondary-process viewport suppression. Modern and Legacy retain their own final eligibility, including Legacy-only field-rewrite and `SYSTEM_EMULATION` behavior. `ModulePackagePlan` is config-derived route input; `HookExecutionPlan` is a later selected plan; `AppProcessInstallPlan` is only the shared applicability result.

Item 50 is committed as `2cbd062402280bb7b79200d02a46dec263b4bc24` on `613d15a13ec0e91c1b4992d8df45e09ec4ca9e61`. The pure module test passed 4/4, focused Modern/Legacy planner tests passed 8/8 each, the full Debug unit suite passed with 2,334 tests per flavor, and both Debug assemblies passed; the later item-81 full suite and assemblies also ran after the final shared-worktree edits. These historical decisions remain constraints, not authorization to create more policy modules. For latest work, use the item-specific records and linked commits.
