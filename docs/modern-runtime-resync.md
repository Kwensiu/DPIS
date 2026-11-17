# Modern Runtime Route Resync

> This is the entrypoint for the Modern viewport/runtime route. Stable route semantics, current baseline, evidence rules, maintenance rules, and open questions remain here; detailed investigations and historical ledgers live under `docs/modern-runtime/`.
> Original working title: `App-process density projection baseline`.

## 0. Scope and Status Contract

- `event_date` means when the runtime event, experiment, or capture occurred.
- `recorded_or_updated` means when the document entry was written or revised;
  it remains `unknown` unless the source states it explicitly.
- `active`, `inactive`, `superseded`, `rejected`, and `unknown` retain their
  existing route-document meanings.
- `code-only`, `JVM`, `device`, `mixed`, and `inconclusive` describe evidence
  strength, not route validity by themselves.
- A source heading date is preserved as an event-date candidate only. The
  migration does not infer a record/update date from file position.
- Empty source records remain visible as `pending-confirmation`.

## 1. Current Architecture Baseline

Stable or candidate route rules. Source status and verification limits remain inside each record.

### 2026-11-12 Frozen owner, baseline, and scope contract

The Resources getter hooks now capture one immutable viewport route context at installation: package, process generation, owner, mode, and target. Established callbacks no longer resolve owner or compatibility mode from the store, probe system ownership, or switch writer after a callback. SYSTEM is system-server-owned and the app projection path fails closed; COMPAT is app-process-owned. A new process generation installs a new context.

Process-start display seeding registers an immutable source baseline bound to that generation and target. The projection accepts the baseline or the exact expected target output; a density/geometry input that is only a prior projected output is rejected instead of being used to reconstruct a source. Metrics reuse entries carry DISPLAY/WINDOW scope and strict source/generation checks; UNKNOWN never reuses or writes. Package-aware virtual-display reads no longer consume another package's global current result.

`WindowScopeKind.UNKNOWN` is preserved through `ViewportSourceSnapshot`; system mutation gates allow DISPLAY configuration/DisplayInfo fields, WINDOW frame fields, and no viewport mutation for UNKNOWN. JVM transition tests cover target freezing, projected-output rejection, package isolation, and DISPLAY/WINDOW/UNKNOWN cache transitions. These tests establish state-machine invariants only; device A/B remains required for any performance claim.

### 2026-11-11 Reuse the resolved Resources viewport route

ResourcesMetricsRead already obtains the process viewport snapshot before checking a system-server relative-result marker. Marker-probe eligibility now comes from that same immutable route decision; only callbacks before snapshot publication resolve the route from the backing store. This removes a repeated store/mode lookup on established Resources reads while preserving SYSTEM and unresolved SYSTEM marker fallback and keeping COMPAT out of system-marker ownership.

The marker still has to match target DPI and physical pixel dimensions before metrics are left untouched. ResourcesReadMetricsReuseTest continues to cover a system-owned window result winning over stale cached projection and an inset window rejecting display-scoped marker pixels. ProcessRuntimeSnapshotTest pins the SYSTEM/COMPAT/unresolved route eligibility matrix. This narrows one hot-path decision; it does not change viewport scaling semantics or establish a QQ performance improvement. Device A/B remains required.

### 2026-11-10 Generated launch lifecycle state machine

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

### 2026-11-13 System-server owner identity evidence

Device capture `533c25ed-7449-4303-b536-6e91010afe07` showed that QQ
`config-dispatch` and `relayout-dispatch` callbacks could identify the package
but previously lost the UID/user identity before config lookup, producing
`config_unresolved` without a mutation attempt. The shared package resolver now
follows `info`, `mInfo`, `mActivityRecord`, and `activityRecord` object links
when collecting UID evidence, while still requiring a matching
`ApplicationInfo`/`ActivityInfo` package and a positive UID. After rebuilding
and launching QQ explicitly, the same routes resolved `userId=0` and emitted
system-server `mutation_attempt`/`mutation_result` events; no user-0 guessing
or relayout text fallback was added. One `activity-start` callback remained
unresolved, while `launch-activity-item` published the display marker and later
configuration/relayout routes applied successfully. This proves the identity
resolution fix for the observed callbacks, not a general QQ performance fix.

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

### 2026-11-11 App-process relative projection uses a stable source baseline

Status: Modern JVM behavior tests pass; device A/B remains pending.

`AppProcessDensityProjection` records the source and result for Configuration and DisplayMetrics projections. When the same projected result is read again, the route returns without scaling it a second time. A changed Configuration geometry that still carries the prior projected density is converted back to the recorded source-density basis before calculating the new window result. DisplayMetrics uses the recorded source density with current physical pixel dimensions, so a changed pixel rectangle is recalculated while repeated reads remain at the same target density.

System-owned metrics that match the published relative result continue to stop at the existing ownership check. The source records survive in-process hot reload because framework objects may still contain the old projection; a process restart naturally establishes a fresh baseline. This prevents the observed app-process `404 -> 340 -> 286` ladder for repeated inputs, but does not prove a QQ performance improvement or replace system-server source/marker validation.

### 2026-10-20 Compat mode requires target app scope

Status: user-reported MultiApp behavior is consistent with the Modern
app-process Compat route; target-process injection must be verified separately
from the system_server System route.

Device configuration reported by the user:

- Chrome is selected in LSPosed from the primary-space DPIS configuration.
- Chrome is not selected in LSPosed from the MultiApp DPIS configuration.
- The Chrome viewport mode is Compat in both DPIS spaces.
- MultiApp Chrome does not receive the expected Compat behavior.

Interpretation:

- Compat viewport behavior is implemented by hooks installed inside the target
  app process. A system_server launch-configuration mutation does not install
  or execute those app-process hooks.
- The user report is consistent with MultiApp Chrome not loading DPIS because
  that clone is not selected in its LSPosed scope. The report alone does not
  establish the framework's exact scope matching behavior; confirm with the
  user-999 Chrome module-entry and hook-install logs after changing scope.
- This does not contradict the earlier user-999 System-mode probe: that result
  was produced by system_server and target-user property fallback. It does not
  prove that Compat works without Chrome app-process injection.
- A DPIS UI clone is not needed for the system_server viewport route, but the
  current app-process scope API is invoked through the active DPIS installation's
  XposedService context. On PJZ110, the LSPosed scope database stores rows with
  `user_id`, and the user-0 and user-999 package scopes differ. The API exposes
  no explicit target-user argument; its effective scope belongs to the calling
  DPIS Android user. Compat hooks in a clone therefore require the target
  package scope to be enabled through that user context (or another explicitly
  verified framework-supported mechanism). The primary-space instance cannot
  request user-999 scope through the current API.

Next verification: in the MultiApp DPIS instance, inspect/request Chrome scope,
force-stop and explicitly relaunch user-999 Chrome, then require a DPIS module
entry and Compat hook/mutation evidence before claiming success. The user-999
scope row must be verified independently of user 0. Do not change LSPosed scope
as part of a diagnostic run without the user's explicit action.

This is the living tracker for the Modern viewport/runtime investigation.

### Window Semantics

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

### 102 Coexistence Plan

The Modern codebase stays single-track. API 102 does not get a separate business
tree; it adds hook-management capabilities on top of the existing 101 runtime
routes.

Artifact/runtime rule:

- the shipped Modern artifact declares `minApiVersion=101` and
  `targetApiVersion=102`;
- the target declaration does not mean "102-only runtime behavior";
- on a 101-capable LSPosed framework, DPIS still runs the same Modern route tree
  and degrades to the 101 capability set;
- on a 102-capable LSPosed framework, DPIS keeps the same route tree but also
  enables stable hook ids and hot-reload callbacks where the framework exposes
  them.

Naming rule:

- user-facing terminology stays `modern`;
- internal capability boundaries may be named by concrete libxposed API
  versions such as `101`, `102`, and later `103`/`104`;
- shared routing, planner, and runtime semantics should not be renamed to
  `modern101` / `modern102` because they still describe one Modern route tree.

Planned shape:

- keep the current shared app-process and system_server routing model;
- declare `autoHotReload=true` in the single Modern artifact so API 102 hosts
  can use the hot-reload lifecycle while API 101 hosts keep the normal
  install-and-restart path;
- treat hook ids as the preferred 102-level maintenance path for hooks that
  already have stable identities;
- keep 101-compatible install behavior as the default runtime path and fall back
  to full reinstall when a hook is not yet id-stable;
- avoid splitting installer logic into `101` and `102` copies unless a route
  proves it needs different runtime behavior.

API 102 capability notes:

- when a hook can be given a stable id, assign it once at install time instead
  of adding a second replacement path later;
- use runtime capability detection before applying a hook id; API 101 must keep
  the same install path and simply return the original builder;
- API 102 hosts can use the hot-reload lifecycle. API 101 hosts keep the normal
  install-and-restart path and must not depend on reload callbacks for
  correctness.

### Preference Boundary (LSPosed 2.3)

Status: active.

Modern configuration is delivered exclusively through the libxposed remote
preferences service. `ConfigStoreFactory.createForXposedHost` and the Modern
font store fail explicitly when that service is unavailable; they do not link
or instantiate classic `XSharedPreferences`. This keeps the Modern artifact
compatible with LSPosed 2.3's removal path and makes a service outage visible
as an unsupported configuration source instead of a late class-loading error.

The classic adapter is Legacy-only under `app/src/legacy`. Legacy retains its
startup snapshot fallback for classic Xposed hosts, but that path is a
compatibility boundary and must not be introduced into shared or Modern code.
The old `xposedminversion`/`xposedsharedprefs` Manifest metadata is likewise
Legacy-only; Modern uses `META-INF/xposed/module.prop` and `remotePreferences`.

Practical boundary:

- the Modern artifact targets 102, but shared route semantics still use the 101
  capability set as the runtime fallback baseline;
- 102 is used to add stable hook ids and automatic hot reload when the host
  framework actually exposes those features;
- Legacy stays on its own 100 surface and is not part of the 102 migration.
- version-specific capability code should stay explicit (`101`, `102`) rather
  than introducing vague tiers like `baseline` / `enhanced`.

Current structure note:

- `system_server` hook entry definitions now live in a dedicated catalog so the
  shared installer no longer owns raw entry arrays inline;
- 102 may assign stable hook ids for those entries as future maintenance
  anchors, but `system_server` still does not advertise replay/hot-reload
  support until install ownership is narrowed beyond the current process-scoped
  one-shot gate.
- App-process font route support now lives under `runtime.font`: ActivityThread,
  Resources font scheduling/evidence, TextView/Paint field rewrite, WebView,
  Flutter, HyperOS Flutter, typeface replacement, and Compose diagnostics keep
  the same install/reset semantics behind the moved package boundary.

### 101 / 100 Boundary

```text
101-only
  |
  +-- app/src/modern/java/com/dpis/module/ModuleMain.kt
  +-- libxposed XposedModule lifecycle
  +-- runtime.systemserver.HookInstaller installation through XposedInterface
  +-- API 102 target enhancements are optional: stable hook ids and hot-reload
      callbacks run only when the host framework exposes the API 102 lifecycle

100-only
  |
  +-- app/src/legacy/java/com/dpis/module/LegacyModuleHook.java
  +-- legacy IXposedHookLoadPackage / IXposedHookZygoteInit lifecycle
  +-- LegacySystemServerHookInstaller
  +-- Legacy-specific WebView layout JS supplement

shared
  |
  +-- runtime.application.AppProcessHookInstaller
  +-- HookExecutionPlanner
  +-- runtime.resources.ResourcesManagerHookInstaller
  +-- runtime.resources.ResourcesImplHookInstaller
  +-- runtime.resources.ResourcesReadHookInstaller
  +-- runtime.display.DisplayHookInstaller / runtime.window.WindowMetricsHookInstaller
  +-- ViewportModePolicy / EffectiveModeResolver
```

System-server route implementation classes now live under `runtime.systemserver`, split into stable
entry protocols and focused `hook`, `selection`, `mutation`, `viewport`, `diagnostics`,
`reflection`, and `process` responsibilities. The HyperOS Rust-process installer lives under the
existing `runtime.hyperos` package. Flavor entry points still use the same protocols; this is
package classification only, not a route behavior change.

### 2026-10-28 System result protection at a 2px display baseline boundary

Status: fixed in shared ownership and projection policy; QQ device effectiveness
requires a fresh in-scope diagnostic capture.

The QQ comparison packages selected the same `relative_scale:80000` target but
contained no QQ-process hook events: both reported `inScope=false`, and the
LSPosed filtered window was empty. They therefore do not prove the route result
by themselves. The runtime path did expose a real risk found while correlating
the existing Chrome baseline: a system result such as `288x634@600dpi` can
reconstruct to `1080x2378`, while an app `DisplayMetrics` callback may still
report `1080x2376`. Exact pixel matching then misclassified the system result as
app-owned and allowed the app-process projection to apply 80% a second time.

`AppProcessDensityProjection` now refuses configurations and metrics already
owned by a matching system-server marker. `RelativeViewportOwnership` accepts
up to a 2px physical baseline difference when recognizing the published system
metrics. This protects the system route from a second density projection while
leaving compat and unconfirmed system fallback behavior unchanged.

A new in-scope QQ capture must include `viewport_marker_app_consume`, a
system-server mutation event, and the resulting `Configuration`/metrics values
before visual system-versus-compat conclusions are treated as verified.

The viewport app-process route now uses `AppProcessDensityProjection` as its
first consumer-facing boundary. It projects the configured target density into
`Resources.getConfiguration()`, `Resources.getDisplayMetrics()`,
`Display.getMetrics()`, and `Display.getRealMetrics()` while preserving physical
pixel dimensions and the existing font-scale factor.

Ownership is deliberately split:

- `compat` uses the projection directly and does not install viewport-only
  `ResourcesManager` or `ResourcesImpl` write hooks.
- `system` and effective `auto` use the projection as the app-process fallback
  until a matching system-server result is present.
- A matching system-server result is recognized by the existing ownership and
  marker policy; the projection does not overwrite that result.
- Window bounds, multi-window geometry, and system-server propagation remain
  separate routes. The projection does not change `widthPixels`,
  `heightPixels`, or `WindowMetrics` bounds.

This is the maintained default route contract, not a debug experiment. The
projection accepts both relative-scale and absolute-width target specs and
computes density from the source configuration on each boundary, so rotation,
configuration changes, and different Resources instances do not reuse a stale
process-wide density value.

Status: instrumentation added; system_server effectiveness remains blocked by
runtime service/scope state.

The debug Modern build now records an app-process `viewport_marker_app_consume`
event at the `ResourcesImpl` boundary. It includes the marker elapsed id,
provenance, source/result signatures, current Configuration signature, and
whether the incoming Configuration already matches the published result. This
is diagnostic-only and does not change route selection or mutation.

After installing the build and rebooting PJZ110, the Bilibili probe showed the
following boundary:

- the marker observed by Bilibili had `provenance=a`, not `provenance=s`;
- `ResourcesImpl` first consumed `461x1014@375` with a matching app-process
  marker, then later received `360x736@480` and applied
  `app-process-borrow-target` metrics/configuration work;
- no Bilibili `launch-activity-item` or system-server viewport mutation was
  observed;
- the Bilibili/WebView processes reported
  `serviceAvailable=false, scopeSelected=false, effective=false`, while the
  DPIS UI process itself reported `serviceAvailable=true, scopeSelected=true,
  effective=true` after opening the UI.

Conclusion: this capture does not exercise the system route. The next runtime
probe must first keep the Modern Xposed service/scope effective for the target
process and then require a `provenance=s` marker plus system-server mutation
before evaluating resource feedback or changing system ownership. Do not use
this capture as evidence for system-route performance.

Follow-up on 2026-10-27: the debug package-config broadcast originally used
an asynchronous property projection, so an explicit `system` request could
leave the Bilibili runtime property at `compat`. The debug path now calls the
existing synchronous `ViewportPropertySyncer.syncTarget` after saving. On
PJZ110, an explicit receiver broadcast verified `saved=true`,
`viewportMode=system`, and both volatile and persistent mode properties equal
to `system`. The matrix runner now uses the explicit receiver and user 0.

The system-route transaction was then optimized after resolving an app-process
record priority bug. `TargetViewportWidthResolver` now checks a fresh
system-server marker whose source signature matches before consulting an older
`VirtualDisplayState` record. With Bilibili configured as
`relative_scale:128000`, `mode=system`, the final Modern Debug build logged
`resolution={reason=system-marker-source,target=461,record=yes}` and did not log
`app-process-borrow-target` for the verified ResourcesImpl display callbacks.
The remaining metrics write is the necessary first synchronization from the
physical `360x792@480` input to the system result `461x1014@375`; it reuses the
system record instead of deriving or publishing an app-owned target again.

Status: observed and deferred; do not treat as fixed.

Three same-day Bilibili captures provide the current comparison:

- `auto`, scale `128%`: main-process `resources_read_display_metrics_override`
  recorded `62,613` calls, `62,421` fast-path reuse hits, `192` slow-path
  resolutions, and a sampled maximum of `1.897 ms`. The longest main-thread
  input slice was about `220 ms`, with the main thread Running for about
  `212 ms` inside that slice.
- `auto`, scale `101%`: the same route recorded `77,617` calls, only `67,758`
  fast-path reuse hits, and `9,859` slow-path resolutions. The sampled maximum
  was `4.496 ms`. Logs showed physical metrics oscillating around
  `2208/2376` input pixels and `2375/2378` output pixels. The longest input
  slice was about `213 ms`, with about `207 ms` Running.
- `compat`, scale `128%`: the same route recorded `91,098` calls,
  `91,049` fast-path reuse hits, and only `49` slow-path resolutions. The
  longest input slice was about `98 ms`, with about `83 ms` Running. This
  capture was reported as comparatively fluent by the user.

The 101% capture therefore exposes a near-100% rounding/state boundary rather
than a simple visual-scale cost. A small visual change can still cause repeated
Resources metrics invalidation and slow-path resolution. The evidence does not
prove that DPIS directly consumes the full input duration: the main thread is
mostly Running, and no direct DPIS slice accounts for the long input event.

Decision: defer the near-100% metrics stabilization fix for now. Keep the
capture as a regression and investigation reference. Do not claim that the
101% auto route is fixed; revisit only with a targeted policy for stable pixel
rounding and a fresh 101%/128%/compat A/B capture. The current fast-path and
configuration-reuse optimizations remain in place.

Status: diagnostic route and per-user viewport mutation are verified on device;
remaining work is independent visual verification.

The system_server diagnostic path now records, with existing low-frequency
sampling and user-aware keys:

- the actual Xposed interceptor dispatch before `HookCallback`, including the
  matched hook method name; constructor dispatch for `launch-activity-item` is
  logged separately because it bypasses `HookCallback`;
- the exact selected method/constructor signatures at install time, sent directly
  through the Modern LSPosed bridge;
- the independent `display-manager-info` branch and hot-entry inspection skips;
- package-associated UID evidence, including UID source type and derived user;
- source lookup identity, snapshot owner/match, snapshot package hit, fallback
  attempt/hit, result reason, and final viewport spec/mode;
- policy filtering and mutation outcomes as `no_target`, `policy_skip`,
  `changed`, or `unchanged`;
- the separate `launch-activity-item` path, which does not pass through the
  common `HookCallback` flow.

The direct Xposed bridge was then added to low-frequency runtime dispatch and
callback diagnostics. On PJZ110, build SHA-256
`9c7ed9927c4663396fe22c26b4e1240e713b7c77b1bff4c01bf991899c622a43` produced the
following two-user evidence:

- `activity-start.execute`, `LaunchActivityItem` constructors,
  `relayoutWindow`, `config-dispatch`, and `display-manager-info.getDisplayInfo`
  all dispatch at runtime;
- user 0 Chrome resolved UID `10488`, user `0`, and selected
  `relative_scale:80000`. `launch-activity-item` changed configurations from
  `360x792@480dpi` to `288x634@600dpi`; `display-manager-info` changed logical
  density from `480` to `600`;
- user 999 Chrome resolved UID `99910488`, user `999`, and selected
  `relative_scale:160000`. `launch-activity-item` changed configurations from
  `360x792@480dpi` to `576x1267@300dpi`; `display-manager-info` changed logical
  density from `480` to `300`;
- user 999's snapshot reported owner `0` and `ownerMatches=false`, but the
  resulting lookup still selected the user 999 value `160000`, not user 0's
  `80000`.

The source contract is now explicit: `PerAppDisplayConfigSource.get` requires a
target `userId`; matching snapshot owners can supply viewport config for any
Android user, while that user's runtime property takes precedence. Invalid UID
conversion fails closed. HyperOS Rust-process font setup requires UID evidence
associated with the parsed package instead of using a default user lookup.

This proves Modern system_server hook dispatch, target-user identity resolution,
per-user selection, and actual configuration/display-info mutation on device.
When `snapshotOwner=0` and `ownerMatches=false`, `snapshotPackageHit=true` only
means the owner snapshot contains that package name; the snapshot config is not
used. The observed `fallbackHit=true` selected the target user's `160000` value.

Additional observed limitation: `activity-start`, `config-dispatch`, and
`relayout-dispatch` sometimes report `uid_missing` for Chrome. The launch-item
and display-manager-info routes independently resolve its package-associated UID
and apply the correct per-user value. Legacy target-process
`XSharedPreferences` readability remains a separate P4 investigation.

## 2. Route Map and Ownership Model

Route trees, mode maps, hook boundaries, and cross-route matrices.

### Route Map

```text
Viewport mode
  auto
    -> system hooks enabled  => system
    -> system hooks unavailable or ineffective => compat

  system
    -> libxposed system_server route
    -> runtime.systemserver.HookInstaller installs the route
    -> ConfigSelection admits system and auto, including relative scale
    -> LaunchActivityItemApply and EnvironmentWrite apply the viewport
    -> target selection is field-aware for each system_server entry
    -> app-process Resources bridge remains installed for resource sync/fallback
    -> app-process Display / WindowMetrics supplement is skipped

  compat
    -> libxposed app-process route
    -> runtime.application.AppProcessHookInstaller owns Resources / Display / WindowMetrics hooks

Font mode
  system
    -> internal system_server_font domain
    -> FontScale writes Configuration.fontScale only at launch-activity-item
    -> internal app-process semantic supplements:
       activity_thread_font, resources_font, webview_text_zoom

  compat
    -> app-process field-rewrite route
    -> custom hook-chain UI controls this mode only
```

### Write-Entry Map (viewport)

Three independent app-process code paths can write a viewport projection. They are
installed and gated separately, so a change that opens one does not open the others.

```text
1. Configuration and stored-metrics writer
   ResourcesImplOverrideEngine.applyDensityOverride
     entry   ResourcesImpl.updateConfiguration callback
     writes  Configuration.screenWidthDp / screenHeightDp / smallestScreenWidthDp
             / densityDpi
             and, through ResourcesImplStoredMetrics, ResourcesImpl.mMetrics
     gate    HookExecutionPlanner: resourcesImpl = resourcesWrite
     scope   resolved per callback from ViewportConfigurationScope
             plus WindowBoundsState.hasActiveWindow / matchesWindowConfiguration
     note    primary projection layer for every viewport mode
     note    the DisplayMetrics argument is a scratch object; mMetrics is what
             Resources.getDisplayMetrics() returns

2. Resource-manager writer
   ResourcesManagerHookInstaller
     entry   ResourcesManager creation callbacks, plus ActivityThread seeding
     writes  Configuration, then mMetrics on the created Resources
     gate    HookExecutionPlanner: resourcesWrite = emulationEnabled || viewportEnabledBase
     note    this is what keeps one process from holding two densities

3. Metrics reader
   ResourcesMetricsRead.apply
     entry   Resources.getDisplayMetrics callback
     writes  DisplayMetrics.densityDpi / density / scaledDensity / widthPixels
             / heightPixels
     gate    HookExecutionPlanner: resourcesRead = any of the three
             ResourcesReadHookPolicy gates
             meaning the hook is not installed at all when none can pass
     note    carries the viewport only for compat; system reaches the application
             through entries 1 and 2
```

#### Entry points are not interchangeable

`ResourcesImplOverrideEngine` exposes four entry functions. Only one of them is
the installed hook:

| Entry | Caller | Target width |
| --- | --- | --- |
| `applyProduction` | the `updateConfiguration` hook, via `ResourcesImplHookInstaller` | resolved record |
| `apply` | legacy call shape | derived locally (`deriveCompatTargetLocally = true`) |
| `applyForTest` | unit tests | explicit window flag |
| `applyDensityOverride` | private core, reached from the three above | from the caller |

`ResourcesImplHookInstaller.applyDensityOverride` is a thin public wrapper, not
the hook. Instrumenting it produces no runtime evidence because the hook calls
`ResourcesImplOverrideEngine.applyProduction` directly. This was confirmed by
probe on 2026-11-17.

#### The projection is written where the application reads it

`ResourcesImpl.updateConfiguration(Configuration, DisplayMetrics, CompatibilityInfo)`
is handed a scratch `DisplayMetrics`: three consecutive calls arrived with three
different identities while the stored field stayed constant
(`viewport.metrics_identity/arg=4223743,9dbe70b,b7f99ec -> stored=3a21c0`). Writing
the projection into that argument reached no reader, which is why the projected
`Configuration` took effect while the density did not, and why a hook on
`Resources.getDisplayMetrics()` had to exist just to reach the same value.

`ResourcesImplStoredMetrics` writes `ResourcesImpl.mMetrics` instead. The field is
`mMetrics` on Android 17, it is readable and writable by reflection
(`viewport.metrics_identity/same=false_writable=true`), and it is the object the
application receives from `Resources.getDisplayMetrics()`. Four return paths in
`ResourcesImplOverrideEngine` reach it: the main path, `stableTarget`,
`windowBorrow`, and `deferred`.

#### The resource-write hooks are not a font decision

`HookExecutionPlanner` used to derive `resourcesWrite` from the font emulation
mode alone:

```kotlin
val resourcesWrite = !debug.flutterSettingsOnly && emulationEnabled
```

With the font route off, `ResourcesManagerHookInstaller` never installed, so every
`Resources` created through `ResourcesManager` kept the unprojected density while the
instances reached through `updateConfiguration` carried the target. One process then
held two different `Configuration.densityDpi` values.

QQ treats that difference as a reason to kill itself. Its decompiled
`GlobalDisplayMetricsManager.checkChangeOfSysDensity` compares
`Configuration.densityDpi` against `sOriginDisplayMetrics`, a snapshot of
`context.getResources().getDisplayMetrics()` taken on first use, and calls
`killProcess` when they differ. Because `mMetrics` is now projected, the snapshot
reads the target, so any `Configuration` still at the physical density triggers the
kill.

The flag now answers "does any projection need to write resources":

```kotlin
val resourcesWrite =
    !debug.flutterSettingsOnly && (emulationEnabled || viewportEnabledBase)
```

Measured on 2026-11-17 with QQ: before the change the app killed itself twice in a
30 s capture (`checkChangeOfSysDensity` present, `Quit itself: 2`); after it, zero in
a 22 s capture while `ResourcesManager` creation hooks logged 148 entries and 258
snapshots read `@404` against 16 still at `@480` (those are pre-projection entry
records).

#### Android 17 creation methods

`installResourceCreationHooks` matched three names; none of them is how Android 17
reaches the creation path, so nothing installed. The match now also accepts any
method whose return type is `Resources`, and `findConfigurationArgIndex` recognises a
`ResourcesKey` argument by class name, reading its configuration through
`getConfiguration()` or the `mOverrideConfiguration` field. The methods observed on
device are `createResources`, `createResourcesImpl`, `createResourcesForActivity`,
`createResourcesForActivityLocked`, `createBaseTokenResources`, and `getResources`.

#### The read route carries viewport only for compat

`system` reaches the application through the resource-creation path, so the read
hook has nothing to resolve there. `compat` keeps it because its projection is
defined as an app-process read-time rewrite.

The route used to be installed whenever the `ResourcesImpl` route was enabled,
which charged every process for a hook whose gates were already decided when the
plan was built. A process with all three read gates off installed the hook and
then returned at the first check on every `getDisplayMetrics` and
`getConfiguration` call. QQ is that process, and it calls `getDisplayMetrics`
from inside its asynchronous inflater.

`resourcesRead` now follows the three gates in `ResourcesReadHookPolicy`
rather than the neighbouring route.

Measured on 2026-11-18 with QQ (r1109): the
`resources_read_display_metrics_override` route no longer appears in the capture
at all, the projection is applied 130 times through `ResourcesImpl.mMetrics`,
and `Configuration.densityDpi` holds the target across 440 lifecycle snapshots
(260 full screen, 171 resized, 100 small window) with no `checkChangeOfSysDensity`
and no self-kill.

#### The system owner applies its own projection

`ViewportProjectionDecision` used to close `SYSTEM_SERVER + SCOPE_DISPLAY` and
`AppProcessDensityProjection.applyMetrics` declined every `SYSTEM` write with
`system_owner_no_app_write`, on the theory that system_server is the single
writer. On device system_server never wrote: every `relayout-dispatch` and
`config-dispatch` mutation reported `status=unchanged` (2026-11-15 and
2026-11-16 captures). The guards did not protect a single writer, they removed
the only one, which is why the `Configuration` was projected while
`Resources.getDisplayMetrics()` stayed at the physical density.

Both declines are gone. The owner field still records which layer produced the
target; it no longer decides whether the value may be applied. What made the
difference was not lifting the guard on its own — that was tried on 2026-11-17
and the density still did not reach a reader — but writing to
`ResourcesImpl.mMetrics`, which is the object the application actually reads.

### Full Tree

```text
DPIS modern target package
  |
  +-- entry
  |     |
  |     +-- app/src/modern/java/com/dpis/module/ModuleMain.kt
  |           |
  |           +-- onModuleLoaded
  |           |     |
  |           |     +-- record current process
  |           |     +-- initialize host config store
  |           |     +-- maybeInstallAppProcessFromModuleLoaded
  |           |
  |           +-- onPackageLoaded
  |           |     |
  |           |     +-- maybeInstallAppProcessFromPackageLoaded
  |           |           generic app-process early install only
  |           |
  |           +-- onSystemServerStarting
  |           |     |
  |           |     +-- maybeInstallSystemServerHooks (official system_server entry)
  |           |
  |           +-- onPackageReady
  |                 |
  |                 +-- maybeInstallSystemServerHooks (package-ready fallback)
  |                 +-- installAppProcessHooksIfConfigured
  |                 +-- retryTypefaceHooksWithPackageReady
  |                 +-- retryFlutterHooksWithAppClassLoader
  |
  +-- system_server route
  |     |
  |     +-- guard:
  |     |     runtime.systemserver.MutationPolicy.shouldInstallSystemServerHooks
  |     |
  |     +-- installer:
  |     |     runtime.systemserver.HookInstaller.install
  |     |
  |     +-- source:
  |     |     PerAppDisplayConfigSource
  |     |
  |     +-- important entries:
  |           |
  |           +-- activity-start
  |           +-- launch-activity-item
  |           +-- config-dispatch
  |           +-- display-content-config
  |           +-- display-manager-info
  |           +-- relayout-dispatch
  |           +-- display-policy-layout
  |           +-- hyperos-rust-process
  |                 HyperOS native font process environment route
  |
  |     +-- mutation fields:
  |           |
  |           +-- VIEWPORT
  |           |     multi-entry system-side lifecycle maintenance;
  |           |     config-dispatch writes after proceed() so the framework's
  |           |     own change detection sees the untouched configuration
  |           |
  |           +-- FONT_SCALE
  |                 launch-activity-item only; later config-dispatch writes can
  |                 surface as CONFIG_FONT_SCALE relaunches
  |
  |     +-- entry selection:
  |           |
  |           +-- font-only configs are selected only for launch-activity-item
  |           +-- viewport configs remain selected for viewport lifecycle entries
  |
  +-- app-process route
        |
        +-- guard:
        |     ModulePackagePlan.resolve
        |
        +-- planner:
        |     HookExecutionPlanner.buildPlan
        |
        +-- installer:
              runtime.application.AppProcessHookInstaller.install
                |
                +-- runtime.resources.ResourcesManagerHookInstaller
                |     ResourcesManager.applyConfigurationToResources
                |     ResourcesManager.updateResourcesForActivity
                |     ResourcesManager create/get resource methods
                |     ResourcesKey override fill
                |
                +-- runtime.resources.ResourcesImplHookInstaller
                |     ResourcesImpl.updateConfiguration
                |
                +-- runtime.resources.ResourcesReadHookInstaller
                |     Resources.getConfiguration -> ResourcesConfigurationRead
                |     Resources.getDisplayMetrics -> ResourcesMetricsRead
                |     Resources.getSystem
                |
                +-- runtime.display.DisplayHookInstaller
                |     Display.getMetrics
                |     Display.getRealMetrics
                |     Display.getSize
                |     Display.getRealSize
                |     Display.getDisplayInfo
                |
                +-- runtime.window.WindowMetricsHookInstaller
                |     WindowMetrics.getBounds
                |
                +-- system-font semantic supplements
                |     ActivityThreadFontHookInstaller
                |       ActivityThread.handleBindApplication
                |     runtime.resources.ResourcesManagerHookInstaller
                |     runtime.resources.ResourcesImplHookInstaller
                |     runtime.resources.ResourcesReadHookInstaller
                |     WebViewFontHookInstaller
                |
                +-- compat-font field-rewrite routes
                |     ForceTextSizeHookInstaller
                |     WebViewFontHookInstaller
                |
                +-- optional typeface / cross-runtime font routes
                      FlutterSettingsFontHookInstaller
                      HyperOsFlutterFontHookInstaller
                      TypefaceOverrideHookInstaller
```

### Mode Tree

```text
requested mode
  |
  +-- system
  |     |
  |     +-- EffectiveModeResolver => system
  |     +-- expects system_server scope and hook installation
  |     +-- app-process resources may observe and publish records
  |     +-- app-process Display / WindowMetrics supplement is skipped when resolved mode is system
  |
  +-- compat
  |     |
  |     +-- EffectiveModeResolver => compat
  |     +-- app-process resources apply configuration directly
  |     +-- Display / WindowMetrics supplement is installed
  |
  +-- auto
        |
        +-- system hooks enabled
        |     |
        |     +-- EffectiveModeResolver => system
        |     +-- must be debugged as system unless a guarded fallback is designed
        |
        +-- system hooks disabled
              |
              +-- EffectiveModeResolver => compat
```

### Font Mode Tree

```text
requested font mode
  |
  +-- system
  |     |
  |     +-- EffectiveModeResolver => system
  |     +-- system_server_font is an internal scheduler domain
  |     +-- FONT_SCALE may write only at launch-activity-item
  |     +-- app-process semantic supplements remain available for fallback
  |     +-- optional Flutter/HyperOS native supplements remain package/config gated
  |     +-- custom hook-chain UI state is ignored
  |
  +-- compat
  |     |
  |     +-- EffectiveModeResolver => compat
  |     +-- custom hook-chain UI state can select field-rewrite domains
  |     +-- Resources / TextView / Paint / WebView field routes apply in app process
  |     +-- TextView setTextSize(float) forwarding guard uses depth ThreadLocal, not getStackTrace
  |
  +-- off
        |
        +-- no font route
```

### 2026-11-02 Marker user scope and system_server hook selection

Two route-boundary defects found during review of the floating-window work are
corrected here.

`RelativeViewport.publish()` already received the target Activity user ID but
read the shared marker through the three-argument `read()` overload, which falls
back to the calling process user. In `system_server` that user is always 0, so a
work-profile or secondary-user launch gated its publish on user 0's marker. The
read now uses the same `userId` that the surrounding publish path resolved.
Marker ownership is user-scoped by design (`debug.dpis.vprtm.<userId>.<hash>`),
so this was an internal inconsistency rather than an intentional fallback.

`HookInstaller.installTargetHooks()` now hooks only the first class in a hook
spec that yields a matching method. Several `HookCatalog` entries list both the
legacy and the modern system_server class name for one entry; hooking every
matching class in every candidate class loader runs the same entry callback more
than once per framework operation, duplicating marker reads, environment
resolution, and mutation attempts. Method-level overloads of a matched class are
still hooked, which is unchanged behavior.

Marker values are now `v3` and carry a scope field. `v1` and `v2` remain
parseable, but a parsed `v1`/`v2` record has `scope == null` and is therefore not
a display-scope record. Consumers that require a display baseline ignore those
records, so a pre-upgrade persisted marker is inert until system_server
publishes a `v3` record again. That is the intended migration shape: the marker
is a short-lived cross-process hint, not durable state.

Scoped marker publication is also deduplicated by result rather than by source
signature, and hot reload clears the process-local marker, virtual-display,
projection, resolver, and Resources font state.

### 2026-11-10 Environment write surface matrix

`EnvironmentWriteSurfaceMatrixTest` exercises system-server effects beyond the top-level `Configuration`. It checks frame ownership for relayout and display-policy entries, DisplayInfo dimensions and density for display-content configuration, and propagation into direct and merged nested Configuration objects during config dispatch. Repeated calls must converge without another effective write. Android JVM tests initialize `Rect` fields explicitly because the platform stub does not implement its multi-argument constructor.

App-process projection boundaries are covered separately by `AppProcessDensityProjectionTest`: relative and absolute targets, physical-pixel preservation, system-marker non-reprojection, explicit font multiplier composition, invalid metrics, and the currently observed repeated-relative-configuration ladder. The surface matrix does not imply real framework reflection compatibility; its fake containers validate DPIS field selection and mutation semantics only. Cross-process system-property behavior, concurrent callbacks, and OEM callback ordering remain device-only evidence.

The launch-route oracle is now independently pinned by `ViewportResolverNumericOracleTest`. With a 400x880 dp source at 420 dpi and a 1050x2310 px physical rectangle, 30%, 150%, and 300% targets must resolve to 120x264@1400 dpi, 600x1320@280 dpi, and 1200x2640@140 dpi respectively, while preserving physical pixels. Absolute 600 dp has the same expected result as 150%. Invalid scales, non-positive source geometry/density, and stale incoming dp fields are exercised separately. A 1200 dpi source whose pixel-derived dp rectangle remains plausible is still accepted, matching the transient policy's requirement for corroborating geometry rather than a density-only cutoff. Ten repeated launch resolutions must retain the 150% oracle and cause no effective writes after the initial mutation.

Marker-dependent lifecycle, workload, and generated operation tests preflight JVM marker publish/read with an explicit user. This proves only the in-process test harness, not cross-process SystemProperties. The operation model can replay a failing seed and greedily remove events while the failure persists; failure output includes the minimized sequence. A 200x400 window against a 1050x2310 display is checked against the generic geometry rule. The Android JVM Configuration stub cannot provide hidden windowConfiguration evidence, so the resolver remains UNKNOWN; a local launch result is allowed, but no display baseline marker may be published. `LaunchViewportMarkerToleranceTest` exercises the marker through publish and launch resolution: at 600x1320 dp and 280 dpi, reconstructed physical-pixel deltas of 4 px in width and 6 px in height are accepted, while N+1 forces recomputation. It also pins a real quantized result: 658x1448 dp at 262 dpi reconstructs to 1077x2371 px, 3/5 px from the original 1080x2376 px rectangle; this must reuse the marker rather than compound scaling. These cases protect the integer-rounding allowance without bypassing target, user, or configuration-signature checks. Real platform reflection, OEM detection, ResourcesImpl/ResourcesManager mutation, cross-process properties, and callback timing remain device-only evidence.

## 3. Active Investigation Index

Detailed investigation records are split by technical problem so that each file can retain complete evidence without making the route entrypoint unwieldy. The linked files remain part of the Modern living route record.

| Topic | Document | Primary evidence boundary |
| --- | --- | --- |
| QQ/window ownership | [qq-window-ownership.md](modern-runtime/qq-window-ownership.md) | QQ floating windows, missing WindowMetrics, display/window scope |
| Resources/WindowMetrics | [resources-windowmetrics.md](modern-runtime/resources-windowmetrics.md) | snapshots, cache, generation, stale markers, configuration and metrics |
| Density/Perfetto | [density-perfetto.md](modern-runtime/density-perfetto.md) | density writes, captures, slices, repeated-scaling interpretation |
| Font route | [font-route-investigations.md](modern-runtime/font-route-investigations.md) | font ownership, font-only projection, scoped transport |
| WeChat | [wechat-route.md](modern-runtime/wechat-route.md) | active, superseded, rejected WeChat records |
| Diagnostic runtime | [diagnostic-runtime.md](modern-runtime/diagnostic-runtime.md) | workload markers, runtime timeline, raw/structured evidence |
| Evidence and validation | [evidence-validation.md](modern-runtime/evidence-validation.md) | device, multi-user, JVM, system_server, and inconclusive validation |
| Historical evidence | [history.md](modern-runtime/history.md) | experiments, failed attempts, superseded interpretations, Update Log |

Stable semantics that already have dedicated documents remain linked rather than duplicated:

- [Font Routing Semantics](font-routing.md)
- [Diagnostic Performance Architecture](diagnostic-performance-architecture.md)
- [Runtime Configuration Delivery Decisions](runtime-configuration-delivery-roadmap.md)
- [MultiApp User Investigation](multiapp-user-investigation.md)
- [Dedicated Density Write Ownership](density-write-ownership.md)

## 4. Evidence and Validation Index

Detailed validation records are kept in [evidence-validation.md](modern-runtime/evidence-validation.md). It covers multi-user delivery, device checks, per-user gates, and the compat fixed-point input boundary.

## 5. Maintenance and Agent Rules

Living-document, safety, status transition, and shared Modern/Legacy review rules.

### Living Document Rules

- Read this document before adding, changing, or removing any Modern
  viewport/runtime route. If the change touches shared runtime code under
  `app/src/main/java/com/dpis/module/`, also read
  `docs/legacy-runtime-resync.md`. See `docs/private/` for
  app-specific investigation notes (not committed).
- Record every new route exploration, route detail adjustment, failed attempt,
  unused path, and important runtime finding here. Treat experiments as
  accumulated evidence, not disposable notes.
- Do not delete historical route records unless they are duplicated or
  misleading. Prefer marking them `active`, `inactive`, `superseded`,
  `rejected`, or `unknown`, with a short reason and the evidence that changed
  the decision.
- Keep the tree and ledger aligned: when a route moves between active and
  inactive use, update both the route tree and the experiment ledger.

### Safety Rules

- Changes under `app/src/main/java/` are shared and must be reviewed for both
  100 and 101.
- Any change to `runtime.resources.ResourcesManagerHookInstaller`,
  `runtime.resources.ResourcesImplHookInstaller`,
  `runtime.resources.ResourcesReadHookInstaller`, `runtime.display.DisplayHookInstaller`,
  `runtime.window.WindowMetricsHookInstaller`, `HookExecutionPlanner`, or
  `ViewportModePolicy` is a 101-impacting change.
- For 101 system route, require system_server install evidence plus
  callback/mutation evidence. `hook ready` alone is not enough.
- Treat Bilibili/Douyin flicker findings as evidence for the generic
  `FONT_SCALE` field policy, not as package-name recommendations. Hook-chain
  restore default clears the compat custom override and returns to the compat
  recommended template; it must not grow a Bilibili/Douyin default list.

## 6. Open Questions

Questions and unresolved interpretations that must not be promoted to baseline.

### Current Question

How does the Modern APK route viewport and font runtime changes through
libxposed, and how do we keep future Legacy experiments from accidentally
changing Modern behavior?

### Attempts already ruled out (do not repeat)

| Attempt | Result |
| --- | --- |
| Let the display projection win by keeping the configuration height when the style is already the stable target | Broke the "shorter window keeps its own height" contract in six tests; reverted |
| Keep the system density in the window scope instead of projecting it | Regressed to content drawn past the window edge (the defect `d46bf5ff` fixed) |
| Register the source baseline at hook install time | Reads `Resources.getSystem().configuration` before it is initialised (width 0, density 640) and is silently dropped |
| Reuse a per-identity `WindowMetrics` rectangle as the display baseline | `1081x2379` vs `1080x2376`: the dp round trip adds three pixels, so an exact comparison never matches |
| Treat a `windowScoped` callback as a display mismatch and veto the write | `compat` legitimately keeps display pixels; two contract tests failed |
| Open the read route for the system mode and let the app process apply the marker | Route fires but `getDisplayMetrics` still exits through `font_off`; QQ jank returned. Superseded: the marker is applied through `ResourcesImpl.mMetrics` instead, and the route stays closed |
| Remove the `system_owner_no_app_write` guard | On its own this is not enough: another decline sits deeper in `applyMetrics` and the value still reaches no reader. It only worked once the write targeted `ResourcesImpl.mMetrics` |
| Write the projection into the `DisplayMetrics` that `updateConfiguration` receives | That argument is a scratch instance; three consecutive calls arrive with three identities while `mMetrics` stays constant, so the write reaches no reader |

### Drag-resize limitation

Dragging a freeform window changes the window on screen while `Configuration`
and `WindowMetrics` keep reporting the last settled rectangle
(`1080x1920` while the surface grew). The application itself does not learn the
new size, so any projection that follows the application is already consistent
with what the application measured. Recorded as a platform limitation, not a
DPIS defect.

## Appendix A. Migration Invariants

- Every original H2 record and explicitly split investigation subsection is present exactly once.
- Original technical details, dates, measurements, and uncertainty remain available.
- Historical records are retained even when later evidence supersedes their interpretation.
- `Experiment Ledger` remains distinct from `Update Log`.
- JVM marker harnesses do not prove cross-process system properties.
- Device A/B or Perfetto evidence remains required for runtime/performance claims.
- Shared runtime changes continue to require Modern and Legacy review where applicable.
