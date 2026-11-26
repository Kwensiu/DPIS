# Shared Resource Projection Route Refactor Implementation Plan

> Completed and archived on 2026-11-26. The current implementation and remaining evidence limits are
> recorded in the active Modern/Legacy runtime documents and the YukiHook migration record.

> For agentic workers: execute this plan task by task with review checkpoints.

**Goal:** Replace the scattered ResourcesManager, ResourcesImpl, and ResourcesRead viewport writes
with one resource-instance projection contract for Modern and Legacy.

**Architecture:** Route selection and marker publication remain target sources. A shared resource
projection state is keyed by package, process generation, resource identity, and scope. All resource
entry points consume one decision that separates Configuration density from stored DisplayMetrics
density.

**Tech Stack:** Kotlin, Android Xposed/libxposed hooks, existing AppProcessDensityProjection,
ResourcesImplStoredMetrics, WindowBoundsState, JUnit4 JVM tests, ADB device evidence.

---

## Current Chain

CURRENT:

system_server launch/config/relayout
-> EnvironmentWrite / LaunchActivityItemApply
-> system-server Configuration, DisplayInfo, and Window frame mutation
-> ViewportRuntimeMarkerBridge publishes generation, target, and scope

app-process entry
-> AppProcessHookInstaller builds HookExecutionPlan
-> ResourcesManagerHookInstaller hooks configuration, creation, ResourcesKey, and getResources paths
each callback independently resolves route, lane, scope, and density
-> ResourcesImplHookInstaller hooks updateConfiguration
ResourcesImplOverrideEngine independently resolves route and scope
writes Configuration and ResourcesImpl.mMetrics
-> ResourcesReadHookInstaller may hook getConfiguration/getDisplayMetrics
ResourcesMetricsRead independently resolves or reuses a target on getter calls
-> DisplayHookInstaller and WindowMetrics hooks read settled state independently

shared state outside one decision
-> AppProcessDensityProjection stores generation, baseline, target, and projections
-> WindowBoundsState stores display baseline, active window, and fullscreen streak
-> ResourcesMetricsReadReuse stores per-Resources cache entries
-> ViewportRuntimeAudit observes decisions after they have already been made

application reads
-> Configuration.densityDpi
-> ResourcesImpl.mMetrics through Resources.getDisplayMetrics ()
-> different Resources identities can expose different source/output combinations

CURRENT FAILURE BOUNDARIES:

- One generation can alternate WINDOW and DISPLAY callbacks. QQ evidence reached high SCOPE_FLIP
  counts.
- ResourcesManager, ResourcesImpl, and ResourcesRead can choose different targets for one resource
  episode.
- Creation, update, and read paths can each write the same logical metrics independently.
- Configuration density and stored metrics density are controlled by separate branches.
- QQ base-width calibration was a vendor-specific empirical compensation, not a general scale
  formula.
- Disabling all resource writes prevents QQ self-termination but also removes scaling.

## Target Chain

TARGET:

route source
-> HookExecutionPlanner freezes package, generation, owner, mode, and target
-> ViewportRuntimeMarkerBridge supplies target evidence only

window episode
-> WindowBoundsState supplies geometry evidence
-> ScopeEpisodeCoordinator accepts ordered DISPLAY/WINDOW/UNKNOWN transitions
-> previous scope closes before a new scope can publish a write decision

resource instance
-> ResourceProjectionRegistry binds ResourcesImpl and Resources identities
-> captures one immutable source Configuration and source mMetrics baseline
-> classifies DISPLAY, WINDOW, or UNKNOWN
-> rejects projected output as a new source

one decision
-> ResourceProjectionDecision contains owner, generation, scope, source baseline,
target dp geometry, Configuration density policy, Metrics density policy, and pixel policy

entry points consume the same decision
-> ResourcesManager creation binds identity and seeds stored mMetrics
-> ResourcesImpl.updateConfiguration applies Configuration and stored mMetrics
-> Resources reads perform only identity lookup and O (1) decision consumption
-> Display and WindowMetrics consume settled results without resource writes

application reads
-> one coherent contract per Resources identity
-> UNKNOWN or missing baseline passes through
-> no cross-identity target reuse and no scope-flip write

## Invariants

1. A resource identity never uses another identity's source baseline.
2. One scope episode has one active owner; transitions are ordered.
3. Configuration density and Metrics density are explicit policies, not package branches.
4. Creation, update, and read consume one decision.
5. UNKNOWN scope or missing baseline fails closed and passes through.
6. Projected output is never reused as source without explicit identity proof.
7. Read hooks do not resolve ownership, markers, lanes, or baselines per getter.
8. Modern and Legacy use the same shared state machine.
9. No fixed DPI or fixed scale is introduced.

## Implementation Tasks

### Task 1: Record and freeze the route

- Add the current and target diagrams to docs/modern-runtime-resync.md and
  docs/legacy-runtime-resync.md.
- Record the QQ evidence: resource writes disabled means no self-termination but no scaling; writes
  enabled can trigger checkChangeOfSysDensity; scope callbacks interleave.
- Create a migration index mapping each current writer and reader to its future decision-layer
  responsibility.

### Task 2: Add pure projection contracts

- Create ResourceProjectionDecision, ResourceSourceBaseline, and explicit
  Configuration/Metrics/Pixel policies under app/src/main/java/com/dpis/module/viewport/runtime/.
- Add JVM tests for source preservation, Configuration SOURCE plus Metrics TARGET, WINDOW pixel
  preservation, UNKNOWN pass-through, and projected-output rejection.
- Do not connect hooks until this model is independently valid.

### Task 3: Add resource identity state

- Create ResourceProjectionRegistry under app/src/main/java/com/dpis/module/viewport/runtime/.
- Bind ResourcesImpl identity at creation and update callbacks; bind Resources wrappers when
  mResourcesImpl is available.
- Store one baseline per identity and generation.
- Add tests for two identities with different sources and for foreign projected output.

### Task 4: Add ordered scope episodes

- Create ScopeEpisodeCoordinator under app/src/main/java/com/dpis/module/viewport/runtime/.
- Convert WindowBoundsState evidence into DISPLAY_ACTIVE, WINDOW_ACTIVE, FULLSCREEN_PENDING, and
  UNKNOWN transitions.
- Reject callbacks from closed episodes; require confirmed evidence before a new write episode.
- Add cold fullscreen, first window, resize, restore, stale callback, and interleaving tests.

### Task 5: Migrate ResourcesManager and ResourcesImpl

- ResourcesManager creation binds identity and consumes one decision for seeding.
- ResourcesImpl.updateConfiguration consumes the same decision and applies separate
  Configuration/Metrics policies.
- Keep no-argument creation fallback as source evidence only, never as a cross-instance target.
- Remove local ownership and target derivation from ResourcesImplOverrideEngine after the registry
  path is connected.

### Task 6: Collapse ResourcesRead

- Reduce ResourcesReadHookInstaller and ResourcesMetricsRead to identity lookup plus O (1) decision
  consumption.
- Remove per-read ownership, marker, lane, and store resolution.
- Keep bounded miss diagnostics only.
- Enable the route on QQ only after creation/update scaling works without self-termination.

### Task 7: Remove obsolete state and vendor compensation

- Compare AppProcessDensityProjection projection maps, ResourcesMetricsReadReuse, and
  WindowBoundsState against the new registry/coordinator.
- Delete only state with a verified replacement.
- Remove QQ base-width calibration if the generic decision contract makes it unnecessary.
- Do not add WeChat or other package-specific branches during this refactor.

### Task 8: Validate both flavors and device paths

- Build app:assembleModernDebug and app:assembleLegacyDebug.
- Install Modern on connected 192.168.5.* devices.
- Validate cold start to first small window, resize inside window, restore fullscreen, and repeated
  transitions.
- Inspect self-termination, scope flips, identity conflicts, scaling, and jank.
- Run focused JVM tests only after the behavior is confirmed, then the required broader
  verification.

## Validation Gates

- Gate A: pure decision tests pass.
- Gate B: identity and scope transition tests pass.
- Gate C: creation/update/read consume the same decision.
- Gate D: QQ with read hooks disabled scales without self-termination.
- Gate E: QQ with read hooks enabled has no unacceptable jank or self-termination.
- Gate F: Modern and Legacy builds and device paths pass.

## Current Verification (2026-11-23)

- `:app:testAllDebugUnitTests` passed on Modern and Legacy; both Debug APKs assemble.
- Previous r1415 full-route Modern and Legacy captures showed Configuration density 480 retained,
  target stored Metrics density 404, DISPLAY/WINDOW writes, and no QQ process death. Legacy getter
  probes progressed from initial misses to Decision hits for both getter paths.
- The latest implementation snapshots source Metrics from ResourcesImpl.mMetrics rather than the
  updateConfiguration scratch argument. This final baseline-source change passes the unit
  suite/build and was verified on the final r1424 Modern and Legacy captures.
- Final Modern capture: 23 ResourcesImpl writes; Legacy capture: 15; both retained Configuration 480
  and targeted Metrics 404 with no QQ process death.
- Dedicated stale cross-scope device rejection, rendered-scale screenshots, and quantitative
  performance remain unverified; no performance claim is made.

---
