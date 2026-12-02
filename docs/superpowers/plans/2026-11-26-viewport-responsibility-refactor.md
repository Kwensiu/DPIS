# Viewport Responsibility Refactor Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this
> plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Viewport source, ownership, target resolution, projection, publication, and
resource-entry orchestration separate and auditable while preserving Modern/Legacy, cold-mini,
resize, restore, and diagnostics behavior.

**Architecture:** Keep one immutable input record and one explicit resolution outcome flowing
through a one-way pipeline. Separate pure policies from stateful registries and Android/Xposed entry
adapters; do not let a host recompute a target or publish a new baseline from an already projected
result. Consolidate tests around these contracts, retaining separate coverage only where the entry
or Android lifecycle changes behavior.

**Tech Stack:** Kotlin/JVM, Android Configuration/DisplayMetrics adapters, JUnit4, existing Modern
and Legacy flavors, Perfetto plus authorized Android device validation.

---

## Findings and Current Boundaries

The current code already has useful pieces, but the complete decision is distributed across several
layers:

- `ViewportSourceSnapshot` represents input geometry, scope, origin and density, while
  `ViewportLaneResolver`, `WindowScopeResolver`, `WindowBoundsState`, and
  `RelativeViewportOwnership` each add a different part of source/ownership interpretation.
- `TargetViewportWidthResolver` combines target selection, mode normalization, fallback eligibility,
  marker reads/import, in-process record lookup, relative baseline reuse, and result selection. Its
  ordering is behaviorally significant: marker/record paths can return before the first-wins
  relative baseline check.
- `ViewportProjectionDecision` owns an owner/scope capability matrix, but production hosts also make
  route/write/publication decisions in `ResourcesManagerConfiguration`,
  `ResourceProjectionRouteResolver`, `ResourceProjectionEffects`, `ResourceProjectionPublication`,
  and `ViewportModePolicy`.
- `AppProcessDensityProjection`, `ConfigurationProjection`, `ResourceProjectionState`,
  `ResourceProjectionRegistry`, `SettledResourceState`, and `VirtualDisplayState` hold related but
  non-identical baselines/results. Their lifetimes and keys differ (process, generation, resource
  identity, display source, route).
- `ResourcesImplHookInstaller`, `ResourcesManagerHooker` / `ResourcesManagerConfiguration`,
  `ResourcesReadCallbacks` / fallback readers, and system_server hooks adapt Android inputs, call
  policy, write state, and emit diagnostics. The manager and ResourcesImpl hosts can independently
  enter target resolution.
- Diagnostics (`ViewportRuntimeAudit`, hot-path events, marker probes) observe decisions from
  multiple hosts; aggregated effects without workload markers are not valid performance evidence.

This is not a proposal to merge all state into one global cache. Each state owner below keeps a
single documented lifetime and identity key.

## Proposed Target Structure

### 1. Model and validation

- `model/ViewportTargetSpec.kt`: authoritative user target only (`relative_scale`, `absolute_dp`,
  `off`).
- `model/ViewportSourceSnapshot.kt`: immutable observed input, with explicit origin and pixel
  evidence; it is never mutated into the result.
- `model/ViewportResolution.kt` (new): one outcome containing source identity, resolved target,
  owner, scope lane, route generation, result geometry, provenance and reason. It distinguishes a
  fresh source, an already-applied result, a borrowed display result, and no decision.
- Keep `ViewportRuntimeRecord` as the versioned cross-entry/cross-process transport record, not a
  second policy model.

### 2. Pure policies

- `policy/ViewportLaneResolver.kt`: classify DISPLAY / INSET_CONTENT / WINDOW / UNKNOWN only from
  supplied evidence.
- `window/WindowScopeResolver.kt`, detectors, and `WindowBoundsState`: classify and track window
  episodes; do not resolve target or write Configuration.
- `policy/ViewportTargetPolicy.kt` (new extraction from `TargetViewportWidthResolver`): pure target
  math and eligibility from route + validated source + existing result facts. It cannot read
  preferences, system properties, markers, or registries.
- `policy/ViewportProjectionDecision.kt`: the single owner × scope authorization rule for which
  plane may write, publish, or borrow. Remove parallel owner/scope booleans where the decision can
  be carried directly.
- `policy/ViewportGeometry.kt` (new extraction from `ViewportOverride`, `VirtualDisplayOverride`,
  and calculator helpers): derive target dp/density/pixel geometry from an accepted source and
  target; no state lookup or publication.

### 3. State and transport

- `runtime/ViewportBaselineStore.kt` (new, replacing the baseline map embedded in the resolver):
  owns the first valid physical display source/result for
  `(package, target fingerprint, route generation, display episode)`. Reject result-as-source
  explicitly; reset on target/generation/display episode, not arbitrary callback order.
- `runtime/VirtualDisplayState.kt`: owns settled display results indexed by package, target, source
  signature and route generation. It does not infer scope from dp equality alone.
- `resources/state/ResourceProjectionRegistry.kt`: owns per-ResourcesImpl identity and generation
  baselines/decisions only. It does not become a shared display-result store.
- `SettledResourceState`: keep only settled target values required by resource creation; remove
  duplicated projections once callers use the resolution record.
- `ViewportRuntimeMarkerBridge.kt`: encode/decode and validate transport only. Marker
  observation/import must not silently become target calculation.

### 4. Execution and platform adapters

- `resources/projection/ResourceProjectionCoordinator.kt`: sequence resolve -> authorize ->
  derive -> apply -> publish for one ResourcesImpl callback. It should accept an immutable input and
  return an effect/result; no Android hook installation.
- `ResourceProjectionRouteResolver.kt` and `ResourceProjectionEffects.kt`: fold their decisions into
  the coordinator or keep narrowly named collaborators for route selection and effects; eliminate
  duplicated `needsViewportUpdate`, owner, and source eligibility calculations.
- `runtime/resources/ResourcesImplHookInstaller.kt`: hook installation and extraction of arguments
  only; delegate one call to the coordinator and preserve Android 17 `mMetrics` stored-field
  semantics.
- `resources/hooks/ResourcesManagerConfiguration.kt` and `ResourcesManagerHooker.kt`: creation-time
  adapter only. Preserve unknown/empty configuration handling; consume an existing
  resolution/settled result and never start an independent relative-scale chain for a projected
  Configuration.
- `resources/hooks/ResourcesReadCallbacks.kt`, `resources/fallback/ViewportMetricsRead.kt`, and
  `ResourcesMetricsReadReuse.kt`: read/borrow adapter and identity-scoped reuse only. A read
  callback cannot establish a display baseline.
- `runtime/systemserver/RelativeViewport.kt` and its sub-operations: system_server adapter for the
  same model/policy contract; no app-process state access beyond explicit marker transport.
- Modern/Legacy entry installers remain flavor-specific wiring. They must not contain viewport
  target math.

## Test Audit

- `ViewportTargetResolverTest.java` and `TargetViewportWidthResolverTest.java` both exercise
  relative target/marker/record behavior around `TargetViewportWidthResolver`. Audit each method by
  invariant and merge into one resolver contract suite; retain a test only once unless it covers a
  distinct owner or source origin.
- `ViewportOverrideTest.java` and `ViewportOverrideTest.kt` use the same simple test class name in
  different packages. Their responsibilities differ (core display geometry versus window-scoped
  stable-height rules), so do not delete by filename. Move/rename them to `ViewportGeometryTest` and
  `WindowViewportGeometryTest`, then remove assertions duplicated by the new geometry contract
  suite.
- `ViewportProjectionDecisionTest.kt` tests the pure owner/scope capability matrix;
  `ResourceProjectionDecisionTest.kt` tests identity-bound ResourcesImpl source/baseline state. Keep
  both domains, but remove repeated matrix assertions from host integration tests once a single
  matrix parameterized test covers them.
- `ViewportRuntimeAuditTest.kt` tests diagnostic classification, while
  `ViewportWorkloadInvariantTest.kt` exercises a runtime marker harness. They are not equivalent.
  Keep audit classifier tests concise and retain workload invariants only when they prove effective
  configuration writes and do not use test-only direct state to stand in for a real route.
- `AppProcessDensityProjectionTest.kt` is a 1,100+ line mixed policy/state/route suite. Split by
  behavior as extraction proceeds; do not duplicate tests in the new class and leave old copies
  behind.
- `ResourcesManagerHookInstallerTest.kt`, `ResourcesManagerRelativeOwnershipTest.kt`,
  `ResourcesImplHookInstallerTest.kt`, `ResourcesImplRouteScenarioTest.kt`,
  `ResourcesReadStableDensityTest.kt`, and `ResourcesMetricsReadReuseTest.kt` overlap at route
  boundaries. Keep narrow host contract tests for argument extraction/dispatch and one end-to-end
  route scenario per entry; move pure ownership, geometry, marker and cache behavior to their owning
  unit suites.
- Preserve Modern and Legacy verification where shared code or flavor hook wiring differs. Do not
  keep tests that assert only source text or duplicate one callable policy decision; source smoke
  tests remain only for framework registration/ABI wiring that JVM behavior tests cannot exercise.

## Structural Consolidation Addendum (2026-11-27)

The previous plan correctly separated source, scope, owner, target, resolution, effects,
publication, and observation, but its file layout still left one projection feature distributed
across three top-level families. The implementation target is now explicit:

- `viewport/` is the single domain root for viewport/resource projection decisions and state. New
  and migrated projection code belongs below this root.
- `viewport/model` owns immutable source, target, resolution, provenance, and effect contracts.
- `viewport/policy` owns pure scope, owner, target, geometry, and write authorization rules.
- `viewport/state` owns display baseline, settled display result, per-Resources identity
  baseline/decision, generation, and episode state. No state owner is duplicated under
  `resources/state`, `runtime/display`, or resolver-local maps.
- `viewport/platform/resources` owns Android ResourcesImpl, ResourcesManager, ResourcesRead argument
  extraction, stored-mMetrics writes, and read fallback adapters. These are adapters, not
  independent projection owners.
- `viewport/platform/display` owns physical display acquisition and system_server publication
  adapters.
- `viewport/runtime` owns lifecycle, Hook installation planning, reset/invalidation, and
  framework-neutral orchestration. Generic hook infrastructure that also serves fonts, Rust, or
  unrelated features remains outside this domain root.
- `resources/` and `runtime/resources` are migration source locations, not target ownership
  boundaries. They must disappear for viewport-specific production classes after callers are
  migrated; compatibility aliases are not an accepted final state.

The final dependency direction is:
`platform adapters -> runtime orchestration -> domain model/policy/state`; diagnostics observe the
result and never resolve a target. ResourcesImpl, ResourcesManager, and ResourcesRead must consume
one immutable resolution/effect contract. They may not each call TargetViewportWidthResolver,
maintain a baseline, or publish a display result.

Viewport and font are sibling feature domains. `runtime/font` remains the font owner. Shared
resource-read adapters that serve both domains, including FontMetricsRead and
ResourcesReadHookPolicy, remain under generic `runtime/resources`; they are not viewport state or
font state. Viewport-specific resource adapters remain under `viewport/platform/resources`. Legacy
ResourceReadHooks/ResourceWriteHooks remain flavor bridges and only delegate into these
shared/platform adapters.

Migration order is deliberately structural: (1) move/rename model and state owners, (2) move
platform resource/display adapters, (3) reduce runtime planners/installers to wiring, (4) delete old
packages and compatibility aliases, (5) run static call-site and old-package scans, (6) compile both
flavors, then (7) perform device validation only after the complete source tree is coherent.
Intermediate compile failures are expected during the migration and are resolved by the integrating
agent, not hidden with duplicate implementations.

Acceptance is expanded: no viewport-specific production class remains under the old
`resources/projection`, `resources/state`, `resources/hooks`, `resources/fallback`,
`runtime/display`, or `runtime/resources` directories; no production caller independently resolves a
relative target; and the final tree has one visible viewport/resource-projection domain root with
platform/runtime subpackages beneath it.

## Implementation Tasks

### Task 1: Lock source, result, and ownership contracts

**Files:** `ViewportSourceSnapshot.kt`, new `ViewportResolution.kt`, `ViewportLaneResolver.kt`,
`ViewportProjectionDecision.kt`, `ViewportLaneResolverTest.kt`, `ViewportProjectionDecisionTest.kt`.

- [ ] Define source/result/provenance states and document transitions as types, not loosely coupled
  strings.
- [ ] Add behavior cases for physical source, exact projected result, stale result, window/inset,
  unknown scope, and generation mismatch.
- [ ] Remove duplicate scope/owner assertions from unrelated integration suites only after these
  contracts pass.

### Task 2: Separate target policy from baseline and marker state

**Files:** new `ViewportTargetPolicy.kt`, new `ViewportBaselineStore.kt`,
`TargetViewportWidthResolver.kt`, `ViewportRuntimeMarkerBridge.kt`, resolver tests.

- [ ] Make pure target calculations accept explicit source/route inputs and return an outcome
  without reading mutable state.
- [ ] Give baseline state one key/lifetime and make result-as-source rejection precede mutable
  marker/record fallback.
- [ ] Test changed target, route generation, real display geometry change, callback-order race,
  published-result replay, and window resize/restore.
- [ ] Delete duplicate resolver assertions/helpers only after the combined behavior suite preserves
  each distinct invariant.

### Task 3: Isolate geometry and resource identity state

**Files:** new `ViewportGeometry.kt`, `ViewportOverride.kt`, `VirtualDisplayState.kt`,
`ResourceProjectionRegistry.kt`, `ResourceProjectionState.kt`, geometry/state tests.

- [ ] Move pure dp/density/pixel math to one policy owner and keep adapters thin.
- [ ] Specify display-record keys separately from per-ResourcesImpl identity keys.
- [ ] Remove duplicated projection/matching helpers after call sites use the explicit result model.
- [ ] Test portrait/landscape, source-density drift, inset pixels, full display, smaller window, and
  equal-but-distinct resource identities.

### Task 4: Reduce host orchestration duplication

**Files:** `ResourceProjectionCoordinator.kt`, `ResourceProjectionRouteResolver.kt`,
`ResourceProjectionEffects.kt`, `ResourceProjectionPublication.kt`, `ResourcesImplHookInstaller.kt`,
`ResourcesManagerConfiguration.kt`, `ResourcesManagerHooker.kt` and their focused tests.

- [ ] Make the coordinator the only app-process projection sequence and return explicit
  write/publication effects.
- [ ] Reduce hooks to input extraction, coordinator call, and framework write; preserve stored
  `mMetrics`, cold-mini, resize and restore contracts.
- [ ] Keep ResourcesManager creation consuming settled/marker result without independently
  re-scaling projected dp.
- [ ] Retain one representative integration scenario per entry and delete host tests that merely
  restate pure policy decisions.

### Task 5: Consolidate workload diagnostics and flavor boundaries

**Files:** `ViewportRuntimeMarkerProbe.kt`, `ViewportRuntimeAudit.kt`, Modern/Legacy entry wiring,
`ViewportRuntimeAuditTest.kt`, `ViewportWorkloadInvariantTest.kt`, both living runtime documents.

- [ ] Keep event classification separate from trace workload boundaries; markerless traces cannot
  satisfy performance acceptance.
- [ ] Confirm each flavor delegates to the same shared policy and only owns framework
  registration/lifecycle.
- [ ] Preserve only diagnostic tests that assert a stable classifier contract or a real effective
  write.

### Task 6: Validate and retire redundant tests

- [ ] Run focused policy/state/host tests before removing old coverage.
- [ ] Run `:app:testModernDebugUnitTest` and `:app:testLegacyDebugUnitTest`; resolve new failures
  without weakening explicit SYSTEM/COMPAT behavior.
- [ ] Run `:app:assembleModernDebug :app:assembleLegacyDebug`, install each built flavor once on
  authorized `192.168.5.*` devices, and verify APK hash/flavor.
- [ ] Device-check cold launch to mini, mini resize, restore, loading, scrolling, and interaction
  with marker-backed workload windows. Compare frame timing, traversal/layout, GC, DPIS slices, and
  resource effects against the same-device baseline.
- [ ] Remove only tests proven duplicate by behavior coverage and report any remaining
  baseline/toolchain blocker.

## Acceptance

- One immutable source and one explicit result flow through target resolution and projection; no
  resource callback scales an already projected display result as a fresh relative source.
- APP_PROCESS, SYSTEM_SERVER, window, inset, unknown, cold-mini, resize and restore ownership rules
  remain explicit and behavior-tested.
- Resource identity state cannot overwrite shared display baseline state; marker transport cannot
  choose a new target by itself.
- Modern and Legacy focused/full tests and both Debug builds pass; installed APKs match the built
  artifacts.
- QQ jank is claimed improved only after valid marker-backed Modern loading, scrolling and
  interaction evidence. A correct route or geometry alone is not a performance pass.
