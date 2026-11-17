# Legacy Runtime Route Resync

> This is the entrypoint for the Legacy viewport/runtime route. Stable route semantics, current baseline, evidence rules, maintenance rules, and open questions remain here; detailed investigations and historical ledgers live under `docs/legacy-runtime/`.

> Original working title: `App-process density projection baseline`.

## 2026-11-12 Frozen route and scope ownership

Legacy app-process Resources hooks use the same generation-bound route context as Modern: SYSTEM remains system-server-owned, COMPAT remains app-process-owned, and getter callbacks do not reread route policy or hand ownership across writers. Display source baselines are captured at process start and are immutable for the generation; projected output is accepted only as an exact expected result, never as a new source.

DISPLAY, WINDOW, and UNKNOWN are explicit scope states. UNKNOWN is fail-closed, metrics cache entries require matching scope and source, and package-aware display reads cannot fall back to another package's current state. The route behavior is covered by JVM transition tests; this does not substitute for device A/B evidence.

## 2026-11-13 System-server owner identity evidence

The shared system-server package resolver now follows `info`, `mInfo`,
`mActivityRecord`, and `activityRecord` links when collecting UID evidence.
The change remains fail-closed: the discovered `ApplicationInfo` or
`ActivityInfo` must match the requested package and carry a positive UID.
Device capture `533c25ed-7449-4303-b536-6e91010afe07` confirmed that QQ
`config-dispatch` and `relayout-dispatch` callbacks then resolved `userId=0`
and reached `mutation_attempt`/`mutation_result`; no user-0 guessing or
relayout text fallback was added. One activity-start callback remained
unresolved, so the capture proves the observed identity chain rather than a
general runtime or performance fix.

## 2026-11-10 Generated launch lifecycle state machine

ViewportLifecycleStateMachineTest now drives 48 deterministic seeds with 36
interleaved events per seed. Events switch Android user, relative target,
orientation, and repeat the launch resolution/write sequence against the shared
system-server resolver. The test keeps one runtime Configuration per user and
orientation, so a target change is evaluated from an already scaled result
rather than from a fresh physical baseline. A failure reports the seed and the
full event trace for replay.

The first generated run exposed a real marker-reuse boundary: integer result dp
and density values can reconstruct callback pixels more than two pixels away
from the exact physical dimensions, especially at larger scales. The launch
marker guard now derives a bounded tolerance from the stored result dimensions
and density instead of rejecting these valid results. The guard remains a
consistency check; it does not accept an arbitrary stale marker. This JVM test
covers resolver convergence and does not replace device evidence for actual
hook callback loops.

ViewportWorkloadInvariantTest adds the observable workload contracts: 100
replays of one stable target produce one effective Configuration write, a
write aligns all four viewport fields, fontScale is untouched, and a marker
for a different target fingerprint is rejected even when its result dimensions
are identical. These assertions cover effective work, not hidden computation or
system-property read counts.

ViewportRectangleModeTest covers the route ownership matrix without device state:
SYSTEM and AUTO select the system-server viewport route, while COMPAT and OFF
stay out of it. A smaller actual rectangle is window-local and must not replace
launch configuration fields; an unknown or invalid rectangle cannot claim
DISPLAY ownership. A fullscreen return is modeled by removing actualWindowBounds
while retaining the physical display pixels, after which the display-owned
result converges across repeated launches. This is the JVM model of rectangle
ownership; it does not prove framework callback frequency or platform bounds
quality on a real device.

CrossFeatureRouteMatrixTest covers the independent feature matrix. Viewport
SYSTEM/AUTO and font SYSTEM_EMULATION are system_server-owned fields; viewport
COMPAT and font FIELD_REWRITE remain app-process-owned. The matrix includes
viewport-only, font-only, both system-owned, both compat-owned, and mixed
system/compat cases. Selecting a system config because one field is system-owned
must not promote the other field: each field is checked against its own route
owner.

CrossFeatureLifecycleStateMachineTest escalates this from a static matrix to
64 deterministic seeds with 72 interleaved events each. Every sequence visits
all 12 viewport/font mode combinations while independently changing target
scale, font percent, Android user, orientation, window evidence, and the
system_server entry (launch-activity-item versus config-dispatch). Each event
resolves and applies twice. The assertions require viewport changes only from
a system-owned viewport, fontScale changes only for a system-owned font on
launch, config-dispatch to remain font-stable, and the second apply to report no
new effective write. Failures retain the complete event trace.

CrossFeatureOperationModelTest adds operation-level differential coverage. It
can change the active configuration without dispatching it, switch user and
orientation, clear runtime markers, replay a historical configuration snapshot,
or re-enter the same callback. For every callback it compares the callable
runtime result with an independent field-ownership model, then invokes the
same callback again and requires zero additional effective work. This catches
ordering bugs that a fixed input matrix cannot expose, while keeping the seed
and operation trace reproducible.

## 2026-11-03 Shared app-process route corrections

The Legacy flavor shares the app-process Resources and window-classification
code, so four corrections from the same review apply here unchanged.

1. A display-scoped inset callback keeps one rectangle. `ResourcesImpl` derives
   from the observed pixels when `ViewportOverride.isInsetContentPixels`
   matches, and `ResourcesImplResultSelector` now ranks that result above
   `PUBLISHED_RECORD` and `TRUSTED_DISPLAY`. Previously a published record or a
   trusted display target won, so the configuration height came from max
   bounds (`2376px`) while the metrics stayed at the content height
   (`2208px`).
2. `ResourcesReadHookPolicy.metricsTargetFontOverrideEnabled` is independent of
   the viewport route again. A font-only configuration must still write
   `scaledDensity`; the viewport resolver stays gated by
   `viewportHandlingEnabled`.
3. `ConfigurationTransientPolicy` requires an implausible density **and** an
   implausible dp rectangle before a configuration is skipped. Independent
   ranges previously rejected real devices, and a configuration without
   dimensions was rejected outright.
4. `WindowScopeResolver` only short-circuits on conclusive actual bounds. An
   inconclusive bounds value falls through to the ordered vendor and
   configuration detectors, and `RelativeViewport` no longer drops the launch.

Legacy reaches these rules through the same shared classes; no Legacy-specific
hook entry changed. Both flavors build, and the JVM suite covers each rule.
Device validation remains pending for the Legacy flavor.

## 2026-11-11 Unified viewport audit and shadow evidence

Status: JVM verified; device A/B remains pending.

Shared Legacy/Modern viewport code now records one capture-gated audit model at the app-process projection, system-server marker, and `EnvironmentWrite` boundaries. Events carry the resolved owner, source/input fingerprint, shadow expected result, actual result, scope, and whether a mutation occurred. Aggregate counters remain for stable reuse/rewrite, while the first effective transition or first system-result consumption emits a `viewport_effect` event with start/end epoch time and `durationUs`. Repeated identical writes stay aggregate-only. Confirmed `SYSTEM_SERVER` ownership fails closed when its result is unavailable; unresolved ownership retains fallback. System display scope and window scope are reported separately; an unknown scope is retained when no reliable window identity is available.

This evidence does not change `system`/`compat` route selection and does not establish a performance fix. Device A/B still needs to correlate these events with system-server display/window state and app Resources/WindowMetrics.

## Living Document Rules

- Read this document before adding, changing, or removing any Legacy
  viewport/runtime route. If the change touches shared runtime code under
  `app/src/main/java/com/dpis/module/`, also read
  `docs/modern-runtime-resync.md`.
- For WeChat-specific investigation notes and the native target-field route,
  see `docs/private/` (not committed).
- For LSPosed log diagnostics, see `docs/lsposed-diagnostics.md`.
- Record every new route exploration, route detail adjustment, failed attempt,
  unused path, and important runtime finding here. Treat experiments as
  accumulated evidence, not disposable notes.
- Do not delete historical route records unless they are duplicated or
  misleading. Prefer marking them `active`, `inactive`, `superseded`,
  `rejected`, or `unknown`, with a short reason and the evidence that changed
  the decision.
- Keep the tree and ledger aligned: when a route moves between active and
  inactive use, update both the route tree and the experiment ledger.

## Route Map

Status: pending-confirmation; the source entry contained no body.

## Window Semantics

The shared `viewport/window` layer keeps four meanings separate:

- capability: whether a vendor/framework exposes flexible-window support;
- policy: whether an app or ratio is allowed by that framework;
- state: whether the current task is fullscreen, freeform, split-screen, or
  unknown;
- geometry: the current bounds, app bounds, and maximum bounds.

`WindowScopeResolver` answers only the current state and carries evidence,
confidence, geometry, and capability facts. A vendor policy method such as
ColorOS `FlexibleWindowUtils.isSupportFlexibleWindow` must not be treated as
proof that the current task is a small window. A future system_server adapter
may supply task state and geometry through this contract without making common
app-process code depend on vendor controller classes.

```text
Viewport mode
  auto
    -> system hooks enabled  => system
    -> system hooks unavailable or ineffective => compat

  system
    -> system_server mutation route
    -> app-process Resources bridge remains installed for resource sync/fallback
    -> app-process Display / WindowMetrics supplement is skipped by design

  compat
    -> app-process resource/display/window route
    -> explicit app-process route when selected

Font mode
  system
    -> internal system_server_font domain
    -> legacy system_server launch-activity-item writes
       Configuration.fontScale only
    -> internal app-process semantic supplements:
       activity_thread_font, resources_font, webview_text_zoom

  compat
    -> app-process field-rewrite route
    -> automatic defaults exclude resources_font
    -> resources_font remains manually selectable for read-path value rewrite
    -> custom hook-chain UI controls this mode only
```

## Preference Boundary (LSPosed 2.3)

Status: active compatibility boundary.

Legacy remains the only hook family that owns the classic
`XSharedPreferencesAdapter`. It is implemented in the Legacy source set as a
Kotlin snapshot adapter and is used only when the runtime-property bridge or a
Modern remote-preferences service is not available. The Legacy APK retains the
classic Xposed metadata for hosts that still expose that API. Do not move this
adapter back into shared code or add it to Modern fallback paths: LSPosed 2.3
may remove the class and Modern must remain remote-preferences-only.

## Full Tree

```text
DPIS viewport target package
  |
  +-- flavor boundary
  |     |
  |     +-- modern
  |     |     |
  |     |     +-- entry: app/src/modern/java/com/dpis/module/ModuleMain.kt
  |     |     +-- system_server route:
  |     |     |     runtime.systemserver.HookInstaller
  |     |     +-- app-process route:
  |     |           runtime.application.AppProcessHookInstaller
  |     |           runtime.resources.ResourcesManagerHookInstaller
  |     |           runtime.resources.ResourcesImplHookInstaller
  |     |           runtime.resources.ResourcesReadHookInstaller
  |     |           runtime.display.DisplayHookInstaller / runtime.window.WindowMetricsHookInstaller
  |     |
  |     +-- legacy
  |           |
  |           +-- entry: app/src/legacy/java/com/dpis/module/LegacyModuleHook.java
  |           +-- system_server route:
  |           |     LegacySystemServerHookInstaller
  |           |       |
  |           |       +-- launch-activity-item
  |           |       |     status: applies FONT_SCALE only for system font mode
  |           |       |
  |           |       +-- rust-process
  |           |       |     status: HyperOS native font environment route;
  |           |       |             unrelated to viewport
  |           |
  |           +-- app-process route:
  |                 |
  |                 +-- ResourcesImpl.updateConfiguration
  |                 |     writes Configuration / DisplayMetrics
  |                 |
  |                 +-- ResourcesManager.applyConfigurationToResources
  |                 |     writes process resource configuration
  |                 |
  |                 +-- ResourcesManager.updateResourcesForActivity
  |                 |     status: active for navigation refresh
  |                 |
  |                 +-- ResourcesManager.createResourcesImpl(ResourcesKey)
  |                 |     status: active for key override fill
  |                 |
  |                 +-- Resources.getConfiguration / getDisplayMetrics / getSystem
  |                 |     read-time compensation
  |                 |     configuration: ResourcesConfigurationRead
  |                 |     display metrics: ResourcesMetricsRead
  |                 |
  |                 +-- Display.getMetrics / getRealMetrics / getSize / getRealSize / getDisplayInfo
  |                 |     app-process display supplement
  |                 |
  |                 +-- WindowMetrics.getBounds
  |                 |     app-process window supplement
  |                 |
  |                 +-- ActivityThread.handleBindApplication
  |                 |     system-font semantic bind-time supplement
  |                 |
  |                 +-- Resources / WebView semantic font routes
  |                 |     resources_font and webview_text_zoom for system font mode
  |                 |
  |                 +-- TextView / Paint / WebView field-rewrite routes
  |                 |     custom hook-chain UI controls these in compat font mode;
  |                 |     resources_font is manual, not automatic
  |                 |
  |                 +-- FlutterJNI.setViewportMetrics
  |                 |     status: active for Flutter/mixed shells
  |                 |     aligns Flutter devicePixelRatio to DPIS target density
  |                 |
  |                 +-- WebView / XWeb / TBS layout JS supplement
  |                       status: per-app configurable; disabled for unstable targets
  |
  +-- requested mode
        |
        +-- system
        |     +-- EffectiveModeResolver => system
        |     +-- system_server hooks required
        |     +-- app-process Resources bridge remains installed
        |     +-- app-process Display / WindowMetrics supplement skipped
        |
        +-- compat
        |     +-- EffectiveModeResolver => compat
        |     +-- app-process hooks required
        |
        +-- auto
              +-- system hooks enabled
              |     +-- EffectiveModeResolver => system
              +-- system hooks disabled
                    +-- EffectiveModeResolver => compat
```

## Current Route Decision

The legacy absolute-width viewport route is this coverage model when the
resolved route is `system` or `compat`:

```text
legacy auto/system absolute viewport
  |
  +-- app-process Resources bridge
  |     -> covers Java resource reads and ResourcesKey creation during navigation
  |
  +-- app-process Display / WindowMetrics supplements
  |     -> covers app-local display metric reads when resolved mode is compat;
  |        skipped when resolved mode is system
  |
  +-- app-process FlutterJNI viewport metrics bridge
        -> covers Flutter/mixed shells that consume engine viewport DPR
```

Legacy main-process auto treats any enabled viewport target as an app-process
compat projection route. This keeps relative-scale targets from falling back to
off when system hooks are unavailable.

legacy does not currently install the shared modern
`runtime.systemserver.HookInstaller`, so `config-dispatch` and
`display-manager-info` are not active legacy system_server routes. The
legacy system_server installer keeps only the launch-time Configuration
route and the HyperOS Rust process environment route.

Per-app guards (splash startup filter, Display/WindowMetrics disable,
Flutter activity scope) are configured independently per target package.
See `docs/private/` for app-specific investigation notes.

## System Font Route Decision

```text
legacy system font mode
  |
  +-- system_server launch-activity-item
  |     -> writes Configuration.fontScale only at launch time
  |
  +-- app-process ActivityThread bind supplement
  |     -> rewrites AppBindData.config.fontScale before app bind proceeds
  |
  +-- app-process Resources / WebView semantic supplements
  |     -> preserve fontScale reads and WebView text zoom without TextView field rewrite
  |
  +-- optional Flutter/HyperOS native supplements
        -> remain package/config gated
```

`system_server_font` and `activity_thread_font` are internal scheduler domains.
They are not saved in the custom hook-chain override, and restoring the hook
chain returns only to the compat/field-rewrite recommended template.

System-server route implementation classes now live under `runtime.systemserver`, split into stable
entry protocols and focused `hook`, `selection`, `mutation`, `viewport`, `diagnostics`,
`reflection`, and `process` responsibilities. The HyperOS Rust-process installer lives under the
existing `runtime.hyperos` package. Flavor entry points still use the same protocols; this is
package classification only, not a route behavior change.

## Safety Rules

- Changes under `app/src/modern/java/` should not be described as legacy
  behavior.
- Changes under `app/src/main/java/` are shared and must be reviewed for both
  100 and 101.
- For legacy system route, require system_server install evidence plus
  callback/mutation evidence. `hook ready` alone is not enough.
- Per-app stability guards (e.g., splash filter, Display/WindowMetrics disable,
  WebView supplement skip, Flutter activity scope) are configured per target
  package. Do not change default boundaries without per-target evidence.
- Treat Bilibili/Douyin flicker findings as evidence for the generic
  `FONT_SCALE` field policy, not as package-name recommendations. Hook-chain
  restore default clears the compat custom override and returns to the compat
  recommended template; it must not grow a Bilibili/Douyin default list.

## 3. Active Investigation Index

Detailed Legacy investigation records are split by technical problem so each file can retain complete evidence without making this entrypoint unwieldy.

| Topic | Document | Primary evidence boundary |
| --- | --- | --- |
| QQ/window ownership | [qq-window-ownership.md](legacy-runtime/qq-window-ownership.md) | QQ floating windows, display/window scope, WindowMetrics, dual rectangles |
| Resources/WindowMetrics | [resources-windowmetrics.md](legacy-runtime/resources-windowmetrics.md) | snapshots, cache, generation, stale markers, configuration and metrics |
| Density/Perfetto | [density-perfetto.md](legacy-runtime/density-perfetto.md) | density writes, captures, environment write surfaces |
| Font route | [font-route-investigations.md](legacy-runtime/font-route-investigations.md) | font ownership, font-only projection, scoped transport |
| System route evidence | [system-route-evidence.md](legacy-runtime/system-route-evidence.md) | Legacy system_server transaction and target-user evidence |
| Diagnostic runtime | [diagnostic-runtime.md](legacy-runtime/diagnostic-runtime.md) | runtime timeline and structured/raw evidence |
| Historical evidence | [history.md](legacy-runtime/history.md) | experiments, failed attempts, superseded interpretations, Update Log |

Stable semantics that already have dedicated documents remain linked rather than duplicated:

- [Font Routing Semantics](font-routing.md)
- [Diagnostic Performance Architecture](diagnostic-performance-architecture.md)
- [Runtime Configuration Delivery Decisions](runtime-configuration-delivery-roadmap.md)
- [MultiApp User Investigation](multiapp-user-investigation.md)
- [Dedicated Density Write Ownership](density-write-ownership.md)

## 4. Open Questions

- Legacy device/module effectiveness remains unverified where the source records say so.
- The empty QQ/WindowMetrics records remain pending confirmation.
- The Legacy/Modern shared route evidence must not be interpreted as Legacy-specific device proof.

## Appendix A. Migration Invariants

- Historical experiments and failed attempts remain available in `docs/legacy-runtime/history.md`.
- `active`, `inactive`, `superseded`, `rejected`, and `unknown` statuses remain distinct.
- Code/JVM evidence does not establish device or performance verification.
- Shared runtime changes continue to require Modern and Legacy review where applicable.
