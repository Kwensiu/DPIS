# App-process density projection baseline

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

## 2026-11-10 Density write trace session boundaries

`DensityWriteTrace` now resets its per-writer sampling and gate-report budgets on
an inactive-to-active capture transition. Calls outside a capture do not consume
the budget, so the first four gate records describe the current capture rather
than process startup.

The shared app-process trace covers the SYSTEM window-metrics projection, the
ordinary metrics projection, and the `ResourcesImpl`/`ResourcesConfiguration`/
`ResourcesManager` stable-target configuration and metrics paths. The trace is
observation-only; no Legacy or shared viewport ownership decision changes. This
improves attribution evidence but does not by itself claim to resolve QQ jank
or the anomalous density ladder.

## 2026-11-09 Ownerless font observation is not scheduled

`FontScaleOverride.resolveForResources()` continues to resolve the same font result for
`ResourcesImpl` and `ResourcesManager` callbacks, but skips owner arbitration when no
concrete `Resources` scope exists. The Legacy shared route therefore avoids repeated
`invalid_resourceScope` observations while preserving configuration and metrics writes;
owner-aware `ResourcesRead` callbacks remain unchanged.

## 2026-11-03 Resources ownership lookup cache

The shared Legacy app-process route now caches successfully parsed viewport
marker records by package, user, target fingerprint, and raw marker value.
Published markers and hot reload clear the cache, while an empty system
property continues to use the process-local fallback. `ResourcesMetricsRead`
also resolves one ownership context per callback so font metrics and viewport
ownership checks do not repeatedly parse the same marker.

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

## 2026-11-02 QQ diagnostic 2036 display-pixel ownership

Diagnostic 2036 recorded a complete system-server result of `299x658@578dpi`,
whose display-sized pixels are approximately `1080x2377`. In the same startup,
Resources callbacks also carried `1080x2208` and a later lifecycle snapshot
reported that size as `publishedDisplay`; other Resources evidence carried
`1080x2376`/`1080x2377`. This establishes a display-pixel ownership mismatch,
but the capture does not identify the exact `VirtualDisplayState` write that
first supplied `1080x2208`.

Review found that importing a complete marker could combine its system-server
dp/density result with cached process pixels based only on matching smallest
width. A system-bar-inset Resources height could therefore be retained as the
display height. Shared marker import now derives pixel bounds from the complete
marker and reuses cached pixels only when both dimensions agree within the
marker's integer-rounding tolerance. A behavior test covers the `1080x2208` versus `299x658@578dpi` mismatch;
Modern uses the same rule.

The trace has no QQ FrameTimeline rows. Its `dispatchInputEvent MOVE` slice is
167.24ms, but this is not proof of DPIS causality. The diagnostic aggregate
reports 35,356 Resources display-metrics calls (sampled p50/p95/p99 22/49/97us,
maximum 87,082us); this shows a hot path worth measuring, not the source of
visible jank. The package does not record a verifiable DPIS build identifier,
so it cannot establish whether this capture ran the latest local build.

## 2026-11-02 QQ floating-window resource route remains installed

Shared diagnostic 23 showed that QQ's flexible share Activity exposes
`1080x1920` physical pixels with a `360x640@480` Configuration even after a
system-server display result has been published. The confirmed display marker
must not disable the app-process Resources and WindowMetrics observation chain:
the secondary Activity still needs local window-scoped Configuration
projection, while display ownership and marker publication stay with
system_server.

The Legacy/Modern shared installer now keeps those hooks installed under
confirmed system ownership. The route still defers display-shaped callbacks,
records window bounds, and avoids publishing a window result as a display
baseline. The intermittent blank share symptom remains separate and
unreproduced.

## 2026-11-02 Marker user scope in the legacy system_server route

Legacy system_server marker publication and reuse now carry the target Activity
user ID end to end, including the window-scoped "is there a display baseline"
check inside `RelativeViewport.publish()`. That check previously read the marker
through the default user overload, which resolves to the calling process user;
`system_server` is always user 0, so a secondary-user launch consulted the wrong
marker namespace.

Marker values are `v3` with a scope field. `v1`/`v2` values still parse, but
their scope is unset, so any consumer that requires a display baseline treats
them as absent. Legacy builds share this marker format and the same hot-reload
reset of process-local marker, virtual-display, and projection state.

## 2026-11-02 QQ floating-window evidence enrichment

Shared resource lifecycle evidence now records configuration-derived physical
pixels, remembered active-window bounds, published display pixels, and explicit
window/display matches. The ResourcesManager route records the system-server
ownership early-defer decision with its window-scope evidence. This change only
improves diagnosis and does not claim to fix QQ floating-window scaling or the
separate intermittent blank share symptom.

## 2026-11-01 Floating-window configuration projection correction

The follow-up QQ capture showed the floating Activity could retain
`360x640@480` while its `DisplayMetrics` reached `@578`; metrics-only density
does not scale dp-based layout. Shared Resources configuration consumers now
allow app-process projection for a separately classified window even when
system_server owns the display result; compat keeps its existing metrics-only
window-borrow behavior. Display-scoped Configuration and display marker
ownership remain with system_server. A fresh device run is still required. The
intermittent blank share window is separate and remains unreproduced; this
change does not claim to fix it.

## 2026-11-01 Launch configuration ownership repair

The first repair kept a smaller actual-window result in the Activity override
configuration while protecting the current/display configuration. QQ diagnostic
1144 showed that this still coincided with another QQ process entry shortly
after the window launch. The shared system_server window launch write is now
disabled: smaller-window viewport and launch-only `fontScale` values are not
written to either LaunchActivityItem Configuration. Full-display launch
mutation remains unchanged; app-process window metrics own any window-local
density projection. Device validation remains pending.

## 2026-10-30 Window evidence follow-up

Real Chrome -> Android Sharesheet -> QQ -> send-to-my-computer probing showed
`qfileJumpActivity` and the following `ChatActivity` can report
`mWindowingMode=fullscreen` while their actual bounds are `1080x1920` inside a
`1080x2376` display. Window scope now accepts an explicit actual-window-bounds
evidence channel before windowing mode or configuration bounds. The
LaunchActivityItem route reads `ActivityWindowInfo.taskBounds` (with reflective
field/method fallbacks), passes those bounds into launch pixel calculation and
marker gating, and refuses to publish a display baseline for a smaller window.
A full-display bound is still allowed to establish the display baseline.

The device re-check reproduced the original failure before the final gate
change (`299x532@578dpi` for a `1080x1920` window). The gate was then refined
so a smaller launch window may apply that window-scoped result without
publishing a display baseline. A fresh device run of this final window-scaled
behavior is pending because the ADB target went offline; the earlier final-gate
run only proved the no-viewport path and must not be treated as proof of the
intended viewport result.

Status: JVM and Debug APK builds verified; final device behavior is pending.

Shared app-process consumers now distinguish an unresolved system route from a
confirmed owner: configuration fallback is allowed only when both the snapshot
and route policy allow it, while WindowMetrics continues to preserve physical
window bounds. Confirmed system ownership skips app-process baseline seeding.
Legacy system_server marker publication and reuse carry the target Activity
user ID, and hot-reload invalidates retained viewport/font route state. The
Resources configuration getter now applies the same orientation check as the
other cached-record consumers.

## 2026-11-01 Window return-transition ownership

Shared with Modern: retained `activeWindow` state is now treated as transition
confirmation evidence, not blanket ownership for all Resources callbacks. A
display-shaped configuration returns to display ownership as soon as the first
fullscreen observation starts the return transition; a configuration matching
the smaller physical window remains window-scoped. This prevents the initial
fullscreen callbacks from being projected with stale window geometry. Focused
Modern and Legacy tests pass; device behavior is not yet verified.


## 2026-10-30 Unified process runtime snapshot

Status: first migration wave implemented; full route performance A/B remains pending.

Modern and Legacy app-process entrypoints now publish one immutable
`ProcessRuntimeSnapshot` per target package. It carries a monotonic generation,
viewport mode/spec/owner/fallback state, and font configuration/metrics owners.
`AppProcessDensityProjection` reads the viewport decision from this snapshot
before using its compatibility fallback cache. Font Resources reads use the
same snapshot directly; the former font-only registry was removed to avoid a
second source of truth.

The snapshot distinguishes hook installation from result ownership. An
unresolved system route is allowed to use the app-process fallback but is not
reported as system-owned. `compat` owns viewport output in the app process,
while system font configuration and app-process font metrics may have separate
owners. This is an architectural migration only; existing marker checks remain
at result boundaries until each consumer is migrated.


## 2026-10-30 Resources consumers read unified ownership snapshot

Status: JVM verified; device performance A/B remains pending.

`ResourcesConfigurationRead` and `ResourcesMetricsRead` now consult the
process-level viewport decision before entering stable reuse and system-marker
checks. A compat snapshot is treated as app-process-owned; a confirmed system
snapshot does not re-probe ownership; an unresolved system snapshot still
allows the existing dynamic marker check and fallback route. Font configuration
and metrics handling remain independent from the viewport owner.

The projection test also verifies that after a process snapshot fixes compat at
80%, changing the backing store to viewport off does not change the active
process route. This is the first Resources adapter migration; resolver and
marker cleanup at `ResourcesImpl`, `ResourcesManager`, Display, and Window
boundaries remains a later wave.

## 2026-10-30 Snapshot ownership cleanup

Status: JVM verified; device performance A/B remains pending.

The app-process projection no longer keeps a second per-store route snapshot.
When a process snapshot exists, its viewport decision is the only stable route
fact. Calls made before snapshot publication retain a direct store-based
fallback without adding another cache. Configuration writes in Resources read,
ResourcesImpl, and ResourcesManager use the same `appProcessOwnsViewport`
adapter, so a backing-store change cannot disagree with an already-published
process route.


Status: JVM verified; device performance A/B remains pending.

The remaining app-process adapters now consult the unified process snapshot
before applying viewport results. `ResourcesImpl` and `ResourcesManager` keep
font/scaled-density handling independent, skip viewport writes for confirmed
system ownership, and allow compat ownership to proceed without re-running the
system ownership path. `DisplayHookInstaller` uses the snapshot for its
system/compat supplement gate, while retaining the old store fallback before
snapshot publication. `WindowMetricsHookInstaller` records bounds but only
rewrites them for an app-process owner.

These gates do not change physical display pixels or create an owner from hook
installation alone. An unresolved route remains eligible for the existing
marker-based fallback. The next migration should remove duplicate fallback
checks only after runtime evidence confirms snapshot publication precedes every
callback boundary.


Status: JVM verified; the device is online and the optimized APK is installed;
post-change channel-page performance comparison remains pending.

Compat viewport handling remains in the Resources projection route, but the app
process no longer installs `WindowMetricsHookInstaller` or `DisplayHookInstaller`
for effective `compat`. Those hooks previously returned late from each callback
after package resolution, window-bound recording, or diagnostic sampling, despite
not owning compat output. Effective `system` still installs the supplement hooks;
font-only confirmed system ownership still disables viewport handling while
retaining the font route.

The previous fixed QQ compat sample remains the evidence motivating this change:
`394` Buffer Stuffing, `36` App Deadline Missed, and `48` late finishes in a
30-second sample. A post-change device comparison has not yet been collected.

## 2026-10-29 App-process route snapshot for hot reads

Status: JVM verified; device performance re-test is pending.

`AppProcessDensityProjection` now snapshots the target spec and effective mode
per `DpisConfigStore` and package for the process lifetime. Repeated
`Resources.getConfiguration()` and `Resources.getDisplayMetrics()` calls no
longer re-read the same target configuration and mode before applying the same
projection. Compat also skips the system-server ownership/marker probe entirely;
that probe remains available for relative system ownership. The snapshot follows
the existing process-restart boundary for target configuration changes.

The channel-page compat trace showed the likely cost of the previous path: QQ's
main thread was Running for `25.684s` in a 30-second capture, with repeated
Buffer Stuffing and Deadline events. The 2026-10-29 QQ diagnostic package then
showed `279980` `getDisplayMetrics` route calls in the main process, including
`96444` `slow_path_resolve` entries and a sampled maximum of `58.452ms`. The
trace covered `20.238s`; QQ's main thread was Running for `10.557s`, and its
FrameTimeline contained `667` Buffer Stuffing rows and `19` App Deadline Missed
rows. The projection early-return path did not remember the returned metrics,
so subsequent reads repeatedly re-entered the route. The fix now remembers the
projected Configuration and DisplayMetrics for the same Resources scope. The
optimized APK is installed; a post-fix channel-page trace is still pending.

## 2026-10-29 Font decision snapshot for Resources reads

Status: JVM verified; device A/B remains pending.

The app-process installer now publishes the resolved font target and mode into
a process-lifetime snapshot. `FontScaleOverride` uses that snapshot in
ResourcesManager, ResourcesImpl, and Resources read paths instead of reading
font percent/mode/system-hook state from the config store on every callback.
`ResourcesFontScheduler` also memoizes stable per-Resources observations and
suppression results; its generation invalidates those memos when Compose font
state changes or hot reload resets the process route.

This keeps `system_emulation` out of the TextView/Paint field-rewrite route while
making its Resources path a stable-read path. It does not claim that QQ's own
110% text layout cost is zero; the required follow-up is a same-channel-page
font-on/font-off A/B with viewport configuration unchanged.

## 2026-10-28 Compat ownership rejects stale system evidence

Status: JVM regression coverage added; device verification remains limited to the
existing fixed QQ captures.

Relative system ownership is now mode-aware at every shared consumer boundary.
`metricsCarryRelativeResult`, published-density normalization, and system-window
metrics normalization accept a `provenance=system_server` marker only when the
effective viewport mode is `system`. The resolver does not import a stale system
marker in relative `compat`, and display-record lookup excludes old system-owned
records in that mode. This prevents Configuration, DisplayMetrics, and
VirtualDisplayState from mixing system and app-process ownership after a mode
change without relying on marker freshness alone.

The app-process hook installer reads the ownership marker once per process install
and preserves the confirmed-system fast path. Target mode changes still require
restarting the target process so process-scoped display/window hooks are installed
for the new route. Resource callbacks independently re-check mode-aware marker
ownership before consuming a system result when the resource route is enabled.

## 2026-10-28 Compat mode ignores prior system relative marker

Status: implemented and device-verified for the mode boundary; compat scrolling
still has residual dropped frames and needs a separate old-commit comparison.

When the selected viewport mode resolves to `compat`, a prior
`provenance=system_server` relative marker is no longer imported or treated as
a system result. This prevents a mode switch from mixing system-owned results
with app-process projection. App-process marker publication also deduplicates
across different source configurations when the target/result signature is
unchanged.

On the fixed QQ font-on workload, the clean compat sample had no
`system-marker` events, no repeated app-process marker publication, `7.25s`
main-thread Running in a `29.96s` trace, `0` App Deadline Missed, and `26`
dropped frames. This is better than the earlier mixed compat/system sample but
is not an old-commit comparison.

## 2026-10-28 Font-enabled system ownership domain gate

Status: implemented and JVM/device A/B verified for the gate boundary. This
is not yet an old-commit comparison.

The app process now separates viewport handling from font handling when a fresh,
target-matching `provenance=system_server` marker confirms system ownership.
`ResourcesManager`, `ResourcesImpl`, and `Resources.getConfiguration()` /
`getDisplayMetrics()` retain the font-only path but skip viewport resolution,
window derivation, app-process marker publication, and display supplement hooks.
The existing full resource-hook skip remains unchanged for system-owned routes
with font disabled. Compat and unconfirmed system fallback routes still retain
viewport handling.

The new contract is covered by `ResourcesImplHookInstallerTest` and
`ResourcesManagerHookInstallerTest`: font-only application changes
`fontScale`/`scaledDensity` without changing viewport dp, density, or physical
pixels. Full debug unit tests and both debug flavor builds pass. On the fixed
QQ workload, the gate changed main-thread Running from `7.77s` to `5.26s` and
`5.24s` across two runs; `App Deadline Missed` changed from `74` to `0` and
`10`, while `Buffer Stuffing` changed from `526` to `0` and `48`. This is a
gate-before/after result, not an old-commit comparison.

## 2026-10-28 QQ font route window metrics re-projection

The 19:25 QQ capture selected `auto` viewport and `system_emulation` font. The
package reports `110%` effective font scale because the device baseline font
scale is 110%. The main process entered the Resources metrics route 8,296 times
and took the slow resolver path 7,904 times. Perfetto recorded 12.86 seconds
of main-thread Running in a 17.09-second trace, with 173 janky frames, 44
`App Deadline Missed`, and 80 `Buffer Stuffing` events.

The repeated records showed `582dpi -> 600dpi`, `scaledDensity 3.645 -> 4.125`,
and window pixels alternating between `2376` and `2208`. A confirmed
system-server marker plus current window bounds now uses direct density
normalization, preserving window pixels and applying the font factor without
re-entering the full viewport resolver. Compat mode and unconfirmed markers
retain the existing route.

## 2026-10-28 Confirmed system ownership removes redundant app-process hooks

Status: implemented; device verification requires installing the new build.

App-process installation now uses a current, target-matching
`provenance=system_server` marker as the ownership boundary. With the system
route confirmed and no Resources font route enabled, redundant viewport
Resources and Display supplement hooks are not installed. Compat mode,
font-enabled routes, and unconfirmed system fallback retain their hooks.

## 2026-10-28 QQ system startup hook-entry overhead

Status: fast path added; device verification requires installing the new build.

The QQ 18:33 capture was in scope and selected `auto` at `80%`. Unlike the
previous system capture, it showed no app-process viewport mutation and no
`600dpi -> 480dpi` reset. The system-owned result was stable, but the main
process still entered the Resources hooks thousands of times during startup;
the sampled aggregates recorded 18 slow-path metrics resolutions with a
maximum of about `1.79ms`, while configuration reads repeatedly reported
`system_server_owns_relative_viewport`. The `MSF` process showed the same shape
with a maximum of about `1.93ms`.

For a system-owned viewport with font configuration override disabled, the
Resources getConfiguration/getDisplayMetrics hooks now return at the hook
entry after the ownership check. This avoids repeating the full resolver,
font/resource scheduling, and reuse bookkeeping for a result that system_server
already owns. Font-enabled paths, compat mode, and unconfirmed system fallback
paths retain the existing processing.

The package contains a Perfetto trace, but this environment has no
`trace_processor_shell`; the trace is retained for device-side slice analysis.

## 2026-10-28 System result protection at a 2px display baseline boundary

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


Shared Legacy resource and Display consumers now use
`AppProcessDensityProjection` as the first app-process DPI boundary. It
projects target density into the standard Resources and Display API results,
keeps physical pixel dimensions unchanged, and preserves the incoming font
scale factor.

The Legacy route keeps system-server propagation and window ownership separate:
`compat` consumes the projection directly; `system` and effective `auto` use it
until a matching system result is available. Viewport-only configurations no
longer require ResourcesManager or ResourcesImpl write hooks. This avoids
re-entering configuration mutation for every app-process resource read while
retaining the existing fallback for missing or incomplete system evidence.


This is the living tracker for the Legacy viewport/runtime investigation.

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

# 2026-10-27 System route transaction observation on PJZ110

Status: shared diagnostic instrumentation added; no Legacy system-route behavior
was changed.

The app-process `viewport_marker_app_consume` event now records marker
provenance, elapsed id, source/result signatures, and the incoming
Configuration signature. This gives Legacy and Modern resource consumers the
same evidence boundary. The PJZ110 Bilibili capture observed only
`provenance=a` and `app-process-borrow-target`; it did not exercise the Legacy
system_server route. Do not use this capture as Legacy system-route evidence.

## 2026-10-27 Bilibili near-100% auto ratio boundary deferred

Status: shared runtime finding; observed and deferred.

Bilibili captures show that the current route's performance depends more on
metrics stability than on visible scale alone. Auto 101% produced about
`77,617` main-process display-metrics calls, with `9,859` slow-path resolutions
and output heights varying between approximately `2375` and `2378` pixels.
Its longest main-thread input slice was about `213 ms`, mostly Running. Auto
128% had about `192` slow-path resolutions and a longest input slice around
`220 ms`. By contrast, the user's compat 128% capture had only `49` slow-path
resolutions and a longest input slice around `98 ms`, and was reported as
comparatively fluent.

This is evidence for a near-100% rounding/state-boundary issue in the auto
route, not proof that DPIS directly occupies the full input slice. The issue is
deliberately deferred. Keep the captures and route counters as the baseline for
a future stable-pixel-rounding change; do not mark the 101% route fixed or
change shared ownership semantics based on this note alone.


Status: active.

The diagnostic package showed a configuration such as `379dp x 834dp at
456dpi` whose density-scaled pixels still matched the physical `1080 x 2376`
display, while `WindowBoundsState` retained a shorter active-window record.
The app-process resource bridge incorrectly treated that configuration as a
window and repeatedly rewrote it toward the `540dp` system result. When a
system-server relative result is published, a configuration that reconstructs
the current display pixels is now treated as display-owned before active-window
classification. Genuine smaller-window configurations remain app-process
owned.

The follow-up package showed why the first adjustment was insufficient: the
app-process `VirtualDisplayState` could still contain `1080 x 2208` while
`WindowMetrics` had already reported the physical `1080 x 2376` display. The
ownership check now prefers the package's recorded display baseline before
falling back to that shared state. The display callback also skips a density
already published by system_server, preventing a second `320 -> 213` rewrite.
The package was configured at `150%` in this capture, so no device result is
claimed from it.

A newer diagnostic capture showed that `Resources` can observe the same
system-server configuration in two stages: first `540dp x 1188dp` with the old
`456dpi`, then the matching `320dpi`. It can also run before a
`WindowMetrics` callback records `1080 x 2376`. The shared ownership policy
now reconstructs display pixels directly from the fresh system-server marker
and treats the published result dimensions as system-owned during that
short-lived density transition. This prevents `ResourcesRead` and
`ResourcesImpl` from alternately rewriting `379dp` and `540dp`; genuinely
shorter physical windows still do not match the marker baseline and remain
app-process owned. Unit tests cover both timing cases. Device behavior remains
unverified until this build is installed and a new diagnostic package is
captured.

Pack `dpis-diagnostic-com.tencent.mm-20261015-095005-202` skipped the main
WeChat configuration while side processes still rewrote `360dp` to `540dp`.
Shared with Modern: a source-width configuration stays on the generic app
path. Pixel equality is not treated as the published result. A full-display
window that already has the target width keeps that width instead of falling
back to the physical `379dp`. A shorter window keeps its existing density. A full-screen launch
configuration classified as a window still receives the relative result, so
the process starts at the target width. A smaller window does not.

## 2026-10-20 Legacy system_server target-user selection

Status: source and JVM behavior tests now require the target Activity's user
identity before applying a launch-item viewport. Device effectiveness remains
unverified.

Legacy `LaunchActivityItem` argument and post-construction routes resolve the
package through `ActivityInfo` and derive the Android user from its associated
`ApplicationInfo.uid`. The config source is queried with `(packageName, userId)`;
package-name-only parsing is not sufficient to select runtime config. If the
activity UID is missing or invalid, the route leaves the launch configuration
unchanged instead of defaulting to user 0. Shared `system_server` source lookups
now require explicit user identity; a matching snapshot owner may provide its
viewport config for any user, and that user's runtime properties take
precedence. Invalid UID evidence fails closed. HyperOS Rust-process native font
setup also requires UID evidence associated with the parsed package. Legacy
unit tests cover user 0, user 999, missing UID, System mode, and Compat mode.
Device effectiveness remains unverified.

## 2026-10-22 User-scoped font property transport

Status: shared implementation, full Legacy unit suite and Legacy Debug build
pass; a Legacy device/module run remains unverified.

Legacy property-backed stores pass the resolved process or target user to all
font scale/mode/typeface and hook-domain reads. Shared system-server native
publishers carry the target UID-derived user; native proxies read the process
UID's user-scoped forcefont/font/Rust binary properties. Package-only legacy
font properties are ignored for every user, not assigned to user 0. Each DPIS
installation republishes its own saved archive after upgrade. Existing proxy
copies need refresh from the upgraded module before native effectiveness can
be claimed. This changes the transport identity, not the Legacy launch-only
font scheduling or the separate unverified XSharedPreferences readability
question. See the Modern October 22 record for shared transport/device evidence.

## Route Map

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

## Feedback Diagnostic Runtime Timeline

Status: active first pass.

Feedback diagnostic sessions merge selected centralized `DpisLog` messages,
LSPosed lines parsed inside the diagnostic time window, and an experimental
append-only runtime transport into `diagnostic.txt`. Legacy routes are observed
through the same centralized logging boundary rather than new per-hook behavior.
Raw LSPosed evidence remains in `lsposed-log.txt`; structured parsed events are
marked `source=lsposed-log`.

The transport path is intentionally small: root prepares a marker and event file
under `/data/local/tmp/dpis-feedback-diagnostic`, then hook processes attempt to
append events when the marker is readable. Android sandbox or SELinux failures
are silent in hooks and exported as `source=runtime-transport` notes. This is a
first-pass feasibility probe, not a replacement for LSPosed diagnostics.

Runtime hotpath fallback currently covers the shared font field-rewrite paths
that also serve Legacy app-process hooks: TextAppearance, TextView `setTextSize`
SP/absolute rewrites, TextView current-px attach/setText reinforcement,
TextView span rewrite, Paint/TextPaint fallback, Android WebView textZoom, and
X5 WebView textZoom. The events are diagnostic-only and gated by the active
feedback-diagnostic marker.

As of 2026-08-13, diagnostic ZIPs include `timeline.tsv` and
`module-effects.tsv`. `module-effects.tsv` emits a `source=diagnostic-plan`
zero row for any selected route that has no observed effect in the session
window. Treat this as a route-evidence gap, not as evidence that the Legacy route
executed or mutated the target process.

As of 2026-09-21, the shared exporter treats structured hot-path events as
observed modules, not only ProcessPerformance aggregates. Shared WeChat DPI
`mutation_applied` evidence must suppress the WeChat “no route effect”
filler even when the pack’s aggregates are font-only. Shared
`textview_current_px_fallback` details now include `in=`/`out=`. Pack
analysis lives in `tools/analyze_diagnostic_pack.py`.

As of 2026-08-14, the shared Modern `system_server` installer publishes
target-package-scoped, rate-limited `runtime-transport` events for its
viewport mutation and selected skip paths. Legacy does not install that shared
viewport installer, so its own launch-only font route is not represented by
these events. Transport absence remains an evidence gap, not proof that a
system-side route did not execute.

As of 2026-08-14, Legacy and shared app-process hotpath diagnostics enqueue
transport and LSPosed bridge records away from the hook callback thread. The
transport batches short writes and the DPIS stop path flushes its local queue;
the bridge queue is bounded so diagnostic capture cannot grow without limit.
Queue overflow is an evidence-completeness limitation, not evidence that the
Legacy route did not execute.

As of 2026-08-15, shared compat field-rewrite setters use a synchronous
`FontMutationScheduler` decision boundary. Paint/TextPaint fallback keeps an
already-target-sized object when the same recorded base size repeats, avoiding
redundant native setters. Legacy keeps required synchronous mutations and still
re-arbitrates after external drift, factor changes, or a new base size.
The diagnostic aggregate exports this outcome as `kept`, separately from
ordinary skipped callbacks.

As of 2026-09-21, the shared scheduler adds nested `PASS_THROUGH` and per-object
Paint slots. Legacy uses the same `runtime.font` installers: identity-bound
already-applied marks, in-flight `withMutation`, and layout-stack stronger
ownership. A later independent `28.2` still rewrites. Nested Paint is `kept`,
not a second `applied`. Do not treat `28.2 -> 26.508` as a WeChat-only branch.

The shared app-process font route implementation now lives under
`runtime.font`. Legacy flavor entry points still call the same install/reset
protocols; the move only classifies ActivityThread, Resources font scheduling,
TextView/Paint field rewrite, WebView, typeface replacement, Flutter, and
diagnostic font routes under their runtime owner package.
The shared app-process viewport/window route implementation now lives under
`runtime.application, runtime.resources, runtime.display, runtime.window, runtime.webapk, runtime.chromium`.
Flavor entry points still call the same
install/reset/apply protocols; the move is package classification only and does
not change route selection, mutation policy, or evidence semantics.

- 2026-07-12: Legacy imported typeface diagnostics now match Modern: Provider
  or fallback source, hook installation, first replacement hit per source, and
  load failure are emitted as stable `typeface` timeline stages. This is
  observational only and preserves Legacy hook behavior.

As of 2026-06-22, the Legacy WeChat DPI route participates in feedback
diagnostics as `route=wechat_dpi` for WeChat targets. A saved WeChat DPI config
makes callback and mutation evidence expected; without that config, callback or
mutation hits are unexpected route activity. The legacy load-package route and
DisplayMetrics hook emit structured evidence for route entry, install attempt,
hook ready, callback, applied mutation, and skipped or failed locator paths.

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

## Experiment Ledger

| Date       | Route                                               | Change                                                                                                                                                                                                                            | Status                                     | Notes                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
|------------|-----------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 2026-10-01 | WeChat DPI                                          | Legacy getter hook returns a detached metrics copy instead of mutating the caller's object                                                                                                                                        | active / shared                            | Same ownership as Modern. The window viewport keeps Resources metrics                                                                                                                                                                                                                                                                                                                                                                                                          |
| 2026-10-01 | WeChat DPI                                          | Shared static table adds WeChat 8.0.78 / versionCode 3180 on `le5.f` getters `d` and `e`                                                                                                                                          | active / shared                            | Legacy uses the same table. Bottom-tab scale stays off. Device class check was the Tinker dex on the Modern phone                                                                                                                                                                                                                                                                                                                                                              |
| 2026-10-01 | shared app-process font                             | Legacy SP field rewrite skips the extra multiply when scaledDensity already carries the target factor                                                                                                                             | active / shared                            | Same policy as Modern. Device confirmation is the Modern pack `20261001-003852-2`. The nested-call guard still stays set so the delegated unit hook and paint hook do not scale that call again                                                                                                                                                                                                                                                                                |
| 2026-09-30 | shared app-process viewport                         | Legacy metrics override reuses a read by returned metrics and generation, without a configuration stamp                                                                                                                           | active / shared                            | Legacy calls `applyMetricsOverride` directly. A hit now returns before the font-store and virtual-display reads                                                                                                                                                                                                                                                                                                                                                                |
| 2026-09-30 | shared app-process viewport                         | Record reused display-metrics skips after the timed interval, every 50 hits                                                                                                                                                       | active / shared, device validation pending | Legacy inherits the shared read through `app/src/main/java`. The hit path increments a counter and emits one skipped event per 50 hits after duration is captured                                                                                                                                                                                                                                                                                                              |
| 2026-09-29 | shared app-process viewport                         | A display-metrics hit compares returned density, pixel size, and a generation; it does not read configuration or the font store                                                                                                   | active / shared, device validation pending | Legacy inherits the shared read through `app/src/main/java`. Generation bumps on `updateConfiguration`, preference commits, and virtual-display replacement. The first reuse still read configuration and left Xiaohongshu `p50Us` at 9                                                                                                                                                                                                                                        |
| 2026-09-29 | shared app-process viewport                         | Reuse an unchanged `Resources.getDisplayMetrics` read for one second before font observation and viewport resolution                                                                                                              | superseded                                 | First reuse still read configuration on every hit                                                                                                                                                                                                                                                                                                                                                                                                                              |
| 2026-06-01 | system                                              | Restore launch-activity-item config mutation                                                                                                                                                                                      | rejected                                   | Did not hold final viewport state                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| 2026-06-01 | system                                              | ActivityRecord config-dispatch hook                                                                                                                                                                                               | shared-modern evidence                     | Required for apps whose layout depends on Activity-level config, but not currently installed by legacy                                                                                                                                                                                                                                                                                                                                                                         |
| 2026-06-01 | system                                              | DisplayManagerInfo UID-gated hook                                                                                                                                                                                                 | shared-modern evidence                     | Required for display metric consumers bypassing app-process Display, but not currently installed by legacy                                                                                                                                                                                                                                                                                                                                                                     |
| 2026-06-01 | compat                                              | ResourcesKey empty override fill                                                                                                                                                                                                  | active                                     | Shared helper; preserves viewport in resource key path                                                                                                                                                                                                                                                                                                                                                                                                                         |
| 2026-06-01 | compat                                              | App-process Display / WindowMetrics supplement skipped for system mode                                                                                                                                                            | current design                             | Resources bridge still installs; the design gate only applies to display/window supplement hooks                                                                                                                                                                                                                                                                                                                                                                               |
| 2026-06-01 | legacy                                              | FlutterJNI viewport metrics bridge                                                                                                                                                                                                | active, per-app guarded                    | Covers Flutter/mixed shells; guard scope per target                                                                                                                                                                                                                                                                                                                                                                                                                            |
| 2026-06-02 | legacy                                              | LaunchActivityItem post-construction object mutation                                                                                                                                                                              | active                                     | Aligns legacy launch delivery with modern                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| 2026-06-04 | WeChat target-field                                 | Keep app-specific route alongside generic hooks, share target-field runtime property handling, and add the required write-side companion route for versions that need it                                                          | superseded                                 | Detailed version-specific evidence lives in `docs/private/wechat-target-field.md`                                                                                                                                                                                                                                                                                                                                                                                              | Replaced by the WeChat DisplayMetrics DPI route; do not reintroduce target-field hooks without fresh evidence |
| 2026-06-04 | WeChat 8.0.71 target-field                          | Replace stale constructor-field route with the verified getter/setter route shape                                                                                                                                                 | superseded                                 | Shared route registry evidence lives in `docs/private/wechat-target-field.md`                                                                                                                                                                                                                                                                                                                                                                                                  | Kept as locator history only |
| 2026-06-07 | font system emulation                               | Add `system_server_font` as an explicit internal domain for `Configuration.fontScale`                                                                                                                                             | active / superseded fallback               | Douyin and Bilibili repros stopped flickering when only system_server font mutation was skipped; app-process font domains still scaled text                                                                                                                                                                                                                                                                                                                                    | Kept as planner/runtime diagnostic state, not a compat custom-chain switch |
| 2026-06-07 | font system emulation                               | Route `FONT_SCALE` through field-level system_server scheduling and allow it only at `launch-activity-item`                                                                                                                       | active                                     | Unit policy tests cover viewport multi-entry scheduling and font launch-only scheduling                                                                                                                                                                                                                                                                                                                                                                                        | Avoids later config-dispatch writes that can surface as `CONFIG_FONT_SCALE` relaunches |
| 2026-06-07 | shared app-process viewport                         | Relative-scale app-process borrow targets preserve small-window dp geometry while applying target density in ResourcesImpl / ResourcesRead metrics                                                                                | active                                     | Shared unit tests cover ResourcesImpl and ResourcesRead window density compensation                                                                                                                                                                                                                                                                                                                                                                                            | This is package-neutral shared behavior; legacy inherits it through `app/src/main/java` |
| 2026-06-08 | WeChat DPI                                          | Replace the old target-field route with the WeKit-style DisplayMetrics post-processing route as the official WeChat independent path                                                                                              | active                                     | Runtime check confirmed property publication, hook installation, and mutation callback on `q35.f` for 8.0.71; TabIconView supplement was rejected as disproportionate at DPIS custom values; details in `docs/private/wechat-target-field.md`                                                                                                                                                                                                                                  | DPIS now only mutates returned `DisplayMetrics` |
| 2026-06-09 | WeChat DPI                                          | Move method discovery to a shared WeKit-style DexKit locator with the static version table as fallback only                                                                                                                       | active                                     | Unit/source tests cover the DexKit rule, fallback ownership, and shared runtime mutation formula                                                                                                                                                                                                                                                                                                                                                                               | Locator matches the `MMDensityManager` / `screenResolution_target_field` signature and logs whether `dexkit` or `static-route` installed hooks |
| 2026-06-09 | WeChat DPI                                          | Shared DexKit locator now falls back to extracted module native library paths when LSPosed cannot load `libdexkit.so` from `base.apk!/lib/...`                                                                                    | active / shared                            | Modern real-device WeChat 8.0.74 / versionCode 3120 reached `hook ready`, `callback hit`, and `applied` after this shared fix; legacy has source/unit coverage but no separate device run in this note                                                                                                                                                                                                                                                                         | Keep as shared locator behavior, not a compat-specific route change; 3120 / `j65.f` is also in the static fallback table |
| 2026-06-15 | shared app-process font                             | Add an event-gated `resources_font` scheduler for Resources read-path font conflicts                                                                                                                                              | active / shared                            | Bilibili `resources_font`-only repro on Modern showed base/target font-scale alternation in shared Resources read paths; unit tests cover the shared scheduler semantics and Legacy inherits the fix through `app/src/main/java`. TapTap system-font repro later showed the same shared metrics-read boundary: read-side configuration writes must stay off, while metrics should not be downgraded from the target font factor by a lower system config                       | Read-conflict target suppression outranks Compose base suppression; non-Compose observations must not clear an established read-conflict target state. Compat `resources_font` uses `ResourcesImpl` as a low-frequency metrics seed plus `ResourcesRead` fallback; when `ResourcesRead` is installed only for font it skips viewport target resolution and `VirtualDisplayState` reuse while keeping metrics density synchronized with configuration; system font emulation does not let `ResourcesRead(getConfiguration)` force target `fontScale` on every read, but `ResourcesRead(getDisplayMetrics)` may fill `scaledDensity` from the target factor so read-side metrics do not downgrade an already-targeted font scale; Compose diagnostics can detach after the read-conflict target event is established; `ResourcesManager` write-side hooks remain for viewport and system font emulation |
| 2026-06-26 | Chrome WebAPK owner routing                         | Shared WebAPK owner extraction exists, but Legacy does not claim Chrome content app-process carrier support                                                                                                                       | active / partial                           | Shared unit tests cover conservative owner parsing; Modern device validation proves Android Resources and Chromium Java `WindowAndroid` can see WebAPK owner scale in Chrome, but that probe is installed from Modern package-ready libxposed routing                                                                                                                                                                                                                          | WebAPK splash package can still receive normal package hooks; Legacy does not add a separate Chrome WebAPK carrier route or promise final renderer scaling |
| 2026-06-27 | Chrome WebAPK logging policy                        | Keep WebAPK owner evidence low-volume and gate detailed Chromium probes                                                                                                                                                           | shared logging rule                        | Modern now installs the Chromium Java viewport probe only when `debug.dpis.webapk.chromium_probe_package` explicitly matches Chrome in a debug build; shared owner bridge logs only state changes and value changes                                                                                                                                                                                                                                                            | Legacy inherits the shared owner parser/log wording but still does not claim Chrome content carrier support |
| 2026-06-28 | Legacy Chrome system marker handoff                 | Legacy `system` mode on Chrome can publish a fresh system marker, but the visible app-process effect remains metrics-only                                                                                                         | active / Chrome-specific evidence          | On `192.168.5.131:5555`, Chrome saved as `viewport.mode=system` first logged `LegacyResourcesRead(getConfiguration)` marker miss `reason=stale`, then the same launch observed `result=hit, ageMs=24` plus `LegacyResourcesManager (metrics) override`. `dumpsys activity` still showed Chrome `CurrentConfiguration` at the platform `sw462dp / 374dpi`, so this route proved marker publication/app-process handoff rather than launch-time Activity `Configuration` rewrite | Treat “Legacy Chrome system mode not effective” as “launch-time system marker is consumed by the app-process bridge, but legacy does not currently provide a stronger Chrome system viewport mutation path” rather than as a pure scope/config failure |
| 2026-06-28 | Legacy Chrome stronger launch-time system viewport  | Let legacy `launch-activity-item` commit viewport `Configuration` for resolved system-mode packages, not only publish a marker                                                                                                    | active                                     | `PerAppDisplayConfigSource` already suppresses compat/off viewport targets in system_server, so `applyConfiguration(configuration, environment)` at `launch-activity-item` strengthens only `system` / `auto->system` launches. Focused unit tests cover `system` rewriting `462x1001@374dpi` to `924x2002@187dpi` and `compat` staying unchanged                                                                                                                              | This is intentionally stronger than the earlier marker-only legacy behavior. If Chrome still ignores content scaling after this, the remaining boundary is Chromium content consumption rather than launch-time Activity `Configuration` handoff |
| 2026-06-28 | Legacy Chrome launch-item object mutation follow-up | Mirror the modern two-stage launch path in legacy by mutating constructed `LaunchActivityItem` fields (`mCurConfig`, `mOverrideConfig`) after constructor proceed, not only raw constructor args before proceed                   | active                                     | On `192.168.5.131:5555`, Chrome kept consuming fresh system markers in app-process logs while no legacy `launch-activity-item apply` evidence appeared from the constructor-args path. The likely missing boundary was post-construction object fields on platform builds where the effective launch config is held on the item instance                                                                                                                                       | Keep logs low-frequency and package-scoped. This route is meant to prove whether legacy can hand the stronger launch configuration to Chrome before blaming Chromium renderer consumption |
| 2026-09-04 | shared app-process viewport                         | Reject incomplete display configurations for viewport mutation, preserve eligible font-only updates, reject non-positive font-scale writes, and derive Display fallbacks from valid physical metrics when no shared record exists | active / device validation pending         | Affected-app diagnostic showed `ResourcesImpl` / `ResourcesRead` writes against zero-valued display fields and skipped `Display` overrides with `no_package_scoped_override`                                                                                                                                                                                                                                                                                                   | Shared behavior is inherited from `app/src/main/java`; validate on Legacy before calling the startup stall resolved |

2026-10-01 viewport finding: the shared relative-scale resolver now keeps the first process baseline, applies that baseline before the app-process borrow branch, does not cache relative results across virtual-display publication, and app-process `Resources.getSystem()` explicitly skips app viewport overrides. Display callbacks reuse the current physical-size result instead of deriving from transformed density. This prevents a second ratio pass such as `360->432` followed by `432->518`; Legacy inherits the shared fix.
2026-10-01 viewport ownership boundary: shared app-process configuration, ResourcesManagerKey, and DisplayMetrics supplements defer only when the effective viewport mode resolves to `system` for a relative target and system hooks are enabled. Explicit `compat` and WebAPK owner routes remain app-owned. Each defer now emits `system_server_owns_relative_viewport` evidence for diagnostic packages.
2026-10-05 viewport ownership boundary: a system-owned relative read defers only when that
configuration or display density already carries the published result. A still-physical display
configuration is written once to the same dp and density. Legacy inherits the shared fix. A
configuration that already matches the result is still not multiplied again.
2026-10-05 display metrics: system-owned viewport still installs the shared app-process Display
metrics hooks, so `getRealMetrics` density matches Resources. Legacy inherits that install gate.
Window-bounds replacement stays with system_server. `getRealMetrics` stays on the display pixels.
`getMetrics` keeps a real window's own pixels at that same density. Legacy inherits the shared rule.
A matching dpi does not skip a metrics object whose density or scaledDensity still disagree.
2026-10-05 window aspect: Legacy inherits the shared ResourcesImpl rule. A relative configuration
whose long-to-short ratio differs from the published display result by more than 0.15 stays a window
and is not published as the display. A display-sized callback reuses the remembered window only when
they share an orientation.
2026-10-05 copied display result: Legacy inherits the shared rule. System mode records window bounds
without replacing the rect. A configuration that already carries the full display result is
rewritten to the remembered window's height when that window has a different shape. The stored
display pixels stay unchanged.
2026-10-05 display evidence: Legacy inherits the shared bridge retain. A Display metrics mutation
that happens before the diagnostic bridge can deliver is written once later with the original
`densityDpi` before and after. The performance counter is not incremented a second time.
2026-10-05 Chrome tab-grid limit: Legacy inherits the shared limit. Relative scale
leaves the physical width beside the published result. Chrome's page snapshot
animates with the physical width while the toolbar and tab card use the published
width. The animation does not change Configuration or WindowMetrics, so the shared
viewport hooks cannot see those frames. A Chrome-only snapshot route was not added.

2026-10-09 shared display-pixel ownership: a relative-scale diagnostic showed an
active same-orientation window where stale viewport pixels replaced a taller
display metrics callback, producing stretched image edges. Shared
`ResourcesRead` now keeps display-sized physical pixels whenever a window
episode is active and does not reuse cached virtual-display pixels for that
callback. Legacy inherits this boundary.
2026-10-10 shared fullscreen ownership: a relative-scale system-mode app
stuttered on 2.3.1 because the app process rewrote a still-physical fullscreen
configuration that 2.3.0 left with system_server. Shared ownership now defers
that fullscreen configuration, including before the relative result is
published. A smaller window is still rewritten in the app process. Legacy
inherits this boundary.
2026-10-10 shared fullscreen update: `ResourcesImpl.updateConfiguration` and
`Resources.getConfiguration` leave a system-owned fullscreen configuration
unchanged. A feed trace showed a one-percent app-process change before a long
run of main-thread inflation. A smaller window is still rewritten in the app
process. Legacy inherits this boundary.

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

## Update Log

- 2026-06-21: shared feedback diagnostic LSPosed timeline semantics now keep
  same-timestamp runtime events in stage order (`begin`, `applied`/`skipped`,
  `end`), and explicit `DPIS_VIEWPORT*` evidence no longer misclassifies to the
  generic font route when the message also mentions `fontScale`. Shared
  diagnostic runtime hotpath evidence now covers selected compat
  viewport/resources boundaries including runtime marker observation,
  `ResourcesManager` override, `ResourcesImpl` observe/override/stable target,
  and `ResourcesRead` configuration/display-metrics overrides.
- 2026-06-21: shared app-process viewport diagnostics now include first-hit plus
  counted-sample `runtime.display.DisplayHookInstaller` and
  `runtime.window.WindowMetricsHookInstaller`
  runtime-hotpath evidence. Repeated callback evidence carries `hitCount` and
  `suppressedCount`, aimed at rapid-scrolling repros where callback hit versus
  skipped supplement behavior needs to be separated before drawing conclusions.
- 2026-06-21: shared diagnostic log behavior now carries
  `diagnosticLogFingerprint=diag-log-2026-06-21-counted-hotpath-v1` in the app
  hook plan and Display/WindowMetrics supplement readiness/probe evidence. Bump
  `RuntimeDiagnosticLogFingerprint.VALUE` whenever runtime diagnostic log
  semantics change.
- 2026-06-01: initial tracker created.
- 2026-06-01: shared modern route evidence confirmed auto absolute-width route
  needs ActivityRecord config-dispatch plus DisplayManagerInfo in addition to
  app-process Resources/Display supplements. legacy does not currently
  install these two shared modern system_server entries.
- 2026-06-01: added FlutterJNI viewport metrics bridge for Flutter/mixed
  shells; ViewRoot probing is inactive diagnostic evidence.
- 2026-06-02: added LaunchActivityItem post-construction object mutation to
  align legacy launch delivery with modern.
- 2026-06-03: consolidated app-process viewport policy into a domain switch
  with per-app guard configuration.
- 2026-06-04: WeChat target-field route no longer suppresses generic app-process
  hooks; shared target-field runtime property handling now writes and reads with
  persistent fallback. Legacy shares the write-side companion route support
  used by versions that need it.
- 2026-06-08: WeChat target-field hooks were superseded by the official WeChat
  DPI route. The compat app-specific route now hooks no-arg `DisplayMetrics`
  methods on the version-specific WeChat density-manager class and
  post-processes `density`, `densityDpi`, and `scaledDensity` from the
  configured DPI.
- 2026-06-07: diagnostic overrides showed that skipping only system_server
  `Configuration.fontScale` removes Douyin and Bilibili flicker while
  app-process font domains can still scale text. The route is now represented
  as the explicit internal `system_server_font` domain for planner/runtime
  scheduling evidence, not as part of the compat custom-chain switch group.
- 2026-06-07: field-level system_server mutation scheduling now keeps viewport
  multi-entry behavior but narrows `FONT_SCALE` to launch-time configuration
  mutation. This moves the Bilibili/Douyin relaunch mitigation into DPIS
  scheduling instead of relying on users to know which sub-route to disable.
- 2026-06-07: documented the semantic boundary between requested hook domains
  and effective system_server execution. Bilibili/Douyin remain reproduction
  evidence for package-neutral scheduling; they are not built-in recommended
  hook-chain targets.
- 2026-06-07: restored the product boundary that custom font hook domains edit
  only the compat/field-rewrite chain. System-mode font routes remain internal
  scheduled routes and no longer share the custom-chain switch state.
- 2026-06-22: shared Paint/TextPaint field-rewrite fallback now uses libxposed
  argument replacement instead of a post-call `setTextSize` rewrite. It remains
  independently selectable, but observes TextView/layout owned writes and keeps
  Paint provenance as the fallback write authority. Paint fallback provenance is
  resolved in one tracker pass per write. Active diagnostics include Paint
  fallback caller summaries so shared Legacy/Modern field-rewrite evidence can
  distinguish self-drawn fallback use from stronger TextView/layout candidates.
- 2026-06-07: updated the route map to show system font mode explicitly and to
  split the app-process Resources bridge from the Display / WindowMetrics
  supplement that is skipped when viewport resolves to system.
- 2026-06-07: shared modern system_server package selection is now
  field-aware per entry. This records shared-code behavior for 100/101 review;
  legacy still does not install the shared modern system_server entries.
- 2026-06-07: shared app-process relative-scale borrow handling now keeps
  small-window width/height dp owned by the window manager while deriving target
  density locally for `ResourcesImpl` and `ResourcesRead(getDisplayMetrics)`.
  This avoids using compat app-process routes to publish display baselines from
  a borrowed small-window result.
- 2026-06-08: shared relative-scale app-process consumers now classify matching
  local or target runtime records as borrow targets. This covers flexible-window
  mixed configurations where `smallestWidthDp` has reached the target but
  width/height and density still describe the source window.
- 2026-06-09: shared WeChat DexKit locator gained an extracted native library
  fallback for LSPosed module classloaders. This preserves DPIS legacy native
  packaging used by existing HyperOS native proxy paths while allowing DexKit
  to load from `/data/app/.../lib/<abi>/libdexkit.so` when
  `System.loadLibrary("dexkit")` cannot resolve `base.apk!/lib/...`.
- 2026-06-09: shared review follow-up tightened WeChat DPI config recovery.
  Legacy `wekit_dpi` migration no longer overwrites an official mirror value,
  3120 / `j65.f` is recorded as a static fallback, save failures no longer
  publish runtime properties, and recovery always clears the fixed WeChat
  property pair when no enabled WeChat DPI value exists.
- 2026-06-13: config-source ownership is now local-authoritative for the
  module app. LSPosed remote preferences remain a runtime delivery copy for
  hook processes, while `createLocalUiModuleConfigStore` reads only local
  `dpi_config` and never treats remote values as UI, backup, migration, or
  app-list input. Runtime-only fallback stores such as system properties plus
  XSharedPreferences remain explicit hook-side compatibility inputs.
- 2026-06-13: real config saves now route through a single runtime delivery
  resync action after successful local persistence. Per-field system property
  publishers still provide immediate hot-path mirrors, while
  `RuntimeConfigDelivery.publishLocalSnapshotAfterSave()` republishes the local
  authoritative snapshot to LSPosed remote preferences for hook-process startup
  and reconnection.
- 2026-06-14: shared runtime property fallback no longer lets global debug
  mirrors mark a package as configured. This keeps boot-time app-process hooks
  able to fall back to persisted LSPosed delivery when always-running targets
  start before DPIS has replayed volatile per-package runtime mirrors.
- 2026-06-26: shared app-process Resources and Display hooks can now resolve a
  Chrome WebAPK owner only when the carrier process is `com.android.chrome` and
  launch/lifecycle evidence identifies `SameTaskWebApkActivity` with an
  `org.chromium.webapk.*` owner. The hot path reads that owner's runtime
  property store; Legacy does not add a separate WebAPK carrier route. Modern's
  Chrome package-ready Chromium Java probe is diagnostic evidence for Modern
  only and does not change Legacy support claims.
- 2026-10-04: Small-window sizing uses each resource callback's own pixels at
  one relative scale. A size that is not the display replaces the remembered
  window; a display-sized callback keeps it. Two consecutive fullscreen
  observations that match the display, including origin, end the episode.
  Source identity is evidence only. A top-left split or freeform that still
  fits inside the display does not clear the global viewport. When the stored
  pixels are only a window, a larger origin rect becomes the display baseline
  before that stale viewport is cleared. A complete relative-scale marker,
  published at the ResourcesManager boundary and reused by ResourcesImpl and
  Display, replaces a second application of the same scale and wins over a
  conflicting in-memory display record while physical pixels stay. When window
  metadata is missing, a configuration whose aspect differs from that marker
  stays a window and keeps its physical bounds. A display-sized metrics read
  keeps the display pixels. Hot reload drops
  the remembered window. Window frame override stays off. Consistency snapshots
  and layout diagnostics stay bounded evidence and are not the size source.
  Scope is platform windowing mode plus bounds versus maximum bounds, with
  optional ColorOS task reflection. The resolver keeps the evidence source so
  another vendor detector can be added without changing viewport callers. A
  sibling resource object may briefly rewrite the previous window, an
  off-origin full-size rect is not fullscreen, and a short window may keep its
  own smallest width at the same density.
- 2026-10-05: A complete display marker does not replace a window callback's
  height. At 120%, 1080x1920 stays 768dp and 1079x1439 stays 576dp, both at
  density 400. system_server keeps the display-shaped configuration. A window
  configuration is still scaled in the app process. Display pixels 1080x2376
  stay on the display scale 432x950, including while a window is active.
  A relative configuration whose aspect differs from that display result is a
  window even when no window bounds have been recorded, and it does not replace
  the display pixels. A display-sized callback reuses the remembered window
  only when that window has the same orientation.
  Shared app-process code; Modern and Legacy see the same resource route.
- 2026-10-05: Chrome's tab grid is a shared relative-scale limit. The page snapshot
  animates from the physical width while the toolbar and card use the published
  width. The clicks do not change WindowMetrics, so the shared viewport route
  cannot see those frames. No Chrome-only route was added.
- 2026-10-11: A system-mode preference without a current system_server result
  marker no longer suppresses the app-process fullscreen fallback. The app route
  defers only after a current marker with system_server provenance; this keeps
  AUTO effective when system hooks are enabled but their mutation route did not run.
- 2026-10-12: Shared with Modern. AUTO relative launch is applied in modern
  system_server from physical max bounds. Explicit compat is stripped before
  delivery. A system_server launch write stopped the cover-edge stretch and
  was not kept, because compat must not require a system-framework hook.
  Legacy still skips a compat viewport if one arrives. Compat Display
  callbacks stay untouched, including density.
- 2026-10-15: Shared with Modern. A configuration still at the source width
  is scaled on the generic app path. It is left alone only after it shows
  the published width and height. When that width and height are already
  published but the density is still physical, the app process writes the
  published density and keeps that display result. It does not scale again.
- 2026-10-22: Shared with Modern. MultiApp viewport runtime properties and
  runtime markers now include Android user ID in transient and persistent
  namespaces. system_server resolves the target user from the target app UID
  and skips selection when UID evidence is missing, rather than defaulting to
  user 0. Unit tests and both Debug builds pass. PJZ110 confirmed distinct
  Chrome 80%/160% values and marker namespaces; MultiApp system hook remains
  ineffective (`scopeSelected=false`), and initial zero-sized resource callbacks
  Device verification remains mixed: one fresh-task run reached
  `360x792 @ 480dpi`, while subsequent fresh-task runs received
  `288x634 @ 600dpi` again. system_server still logs the old package-only
  marker key (`debug.dpis.vprtm.0f493ae6`), indicating the updated runtime has
  not been consistently reloaded. Require system_server reload and repeated
  fresh-task checks before considering the change device-verified.

- 2026-11-01: Shared with Modern. QQ diagnostic 19 showed that launch-field
  ownership was corrected, but the app process still alternated between
  fullscreen `1080x2376@578`, stale window `1080x2208`, and `650dpi`. The
  Resources display-metrics fast path could reuse raw metrics returned while
  system_server owned the relative viewport before ownership was checked, and
  it also remembered that raw result. The shared read hook now resolves
  `metricsCarryRelativeResult` before either metrics reuse check and does not
  cache raw system-owned metrics. Focused Modern Resources reuse tests pass;
  a new device run is still required for Legacy/Modern QQ visual confirmation.

- 2026-11-01: Shared with Modern. Diagnostic 20 showed a persisted
  system-server marker being treated as already applied even though its result
  did not reconstruct the current physical bounds: QQ briefly exposed
  `299x658@650` before the valid `299x532@578` or `299x658@578` result arrived.
  Launch resolution now rejects a complete marker whose result dp and density
  cannot reproduce the callback pixels within rounding tolerance, preventing a
  stale marker from being copied into `LaunchActivityItem`.
- 2026-11-01: Shared with Modern. The window return-transition boundary now
  separates retained `activeWindow` confirmation state from current resource
  ownership. A display-shaped configuration is not treated as window-scoped
  after the first fullscreen observation, while a configuration matching the
  real smaller window remains window-scoped until the episode is confirmed
  closed. This prevents the first fullscreen Resources callbacks from being
  rewritten with the old window geometry. Focused tests pass; device behavior
  remains unverified.

- 2026-11-01: Shared with Modern. Diagnostic 2204 separated QQ's list Activity
  from the floating share Activity. The list kept the system-server result
  (`299x658@578`), but the share Activity exposed `360x640@480` resources and
  `1080x1920` physical metrics. Process-wide system ownership incorrectly
  skipped that secondary configuration. ResourcesImpl, ResourcesManager, and
  configuration reads now defer only when the current configuration matches
  the published system-server result; a distinct window-local configuration
  can use the app-process projection without changing display marker ownership.
  Device validation is still required.
## 2026-11-02 Window configuration without WindowMetrics evidence

## 2026-11-02 QQ dual-rectangle callback boundary

## 2026-11-03 Font-only Resources route boundary

Legacy and Modern now share the same rule: installing a Resources font route
does not enable viewport handling. The app-process installer passes the planned
viewport flag instead of forcing it on, so `viewport=off` skips ownership,
projection, and display-metrics viewport work while font configuration and
font-metric handling continue. A fresh QQ A/B capture is required to measure
the hot-path reduction.

For `system_emulation` with viewport off, the shared ResourcesRead hook remains
installed but its DisplayMetrics callback returns before viewport work when no
font-metrics override is enabled. ResourcesImpl still handles the font route;
field-rewrite and enabled viewport routes keep their existing read behavior.
The emulation metrics override is likewise disabled when viewport is off;
ResourcesImpl and ActivityThread remain the system-font owners.

Shared Resources logic now treats a full-width but shorter metrics frame as
system-bar-inset content when its density-converted width matches the current
configuration and its height is smaller. Such a callback cannot publish a
display baseline derived from max bounds; local window projection uses the
observed pixels instead. This prevents `1080x2208` content metrics from being
paired with a `1080x2376` display configuration. Marker pixel-consistency and
window-scope rules remain active for the Legacy route as well.

Diagnostic skip outcomes now contribute calls and measured duration, queued
performance bridge delivery avoids sink I/O on hook threads, and hot-path
sampling is time-based. The manual Perfetto profile includes scheduler,
thread-state, gfx/input, frame timeline, and process lifecycle evidence.

Diagnostic 23 showed that QQ's floating process did not emit any app-process
WindowMetrics callback. Its Resources configuration nevertheless represented a
smaller physical surface (`360x640@480` or `360x736@480`, equivalent to
`1080x1920` or `1080x2208`) while the published system display was
`1080x2376`. The previous ownership check required `activeWindow` evidence and
therefore classified this configuration as system-server-owned, leaving the
configuration at the source values while only metrics were rewritten.

Window scope now also accepts a configuration whose density-converted physical
pixels differ from the published display when no active WindowMetrics evidence
exists. The display result remains system-server-owned; only the distinct
window-local Resources projection is allowed in the app process.

Follow-up review found that the physical-bounds path already rejects a
full-width system-bar-excluded content area (`1080x2208` on a `1080x2376`
display), but the configuration-only path treated every different pixel size as
a floating window. Both paths now share the same near-fullscreen geometry rule:
that content area is not window evidence, while the smaller `1080x1920` QQ share
window remains eligible for local projection without WindowMetrics evidence.
This changes only inferred scope; observed smaller window bounds and display
marker ownership remain unchanged. JVM coverage is added; device performance
and visual validation remain pending.
### 2026-11-03: system-property reflection handle reuse

The viewport target-spec and runtime-marker readers now resolve the reflective
`SystemProperties.get(String, String)` method once per process and invoke that
method for each read. Property values are not cached, so cross-process marker
changes remain visible; this only removes repeated class/method lookup from the
Resources slow path.

### 2026-11-03: font-enabled metrics reuse

The shared app-process display-metrics hook keeps source/output reuse enabled
when system-emulation font metrics are active. The cache includes source
density, scaled density, pixels, and configuration identity, so a changed font
or inset/fullscreen source still invalidates reuse while stable reads no longer
re-enter viewport resolution on every callback.

### 2026-11-03: system-owned display fast path

When a Resources metrics callback already has a valid display-scoped
system_server marker, the app-process route reuses the published density and
viewport result instead of resolving the target properties again. Window and
inset-scoped callbacks continue through the local resolver because their
geometry may differ from the display result.

### 2026-11-03: metrics shape can establish the window lane

When a metrics callback arrives before `WindowConfiguration` reflects the new
window, a known current-window pixel rectangle that differs from the display
rectangle is treated as WINDOW evidence. This prevents the display marker
result from being applied to inset resources during the transition.

### 2026-11-03: distinguish configuration and metrics window evidence

Lifecycle evidence now reports `configMatchesWindow` and
`metricsMatchesWindow` separately. During a transition, Configuration may still
describe the display while DisplayMetrics already describes the inset window;
the latter is the evidence used by the metrics lane classifier.

### 2026-11-03: display marker requires display-shaped metrics

The system-owned display fast path now requires the incoming metrics pixels to
match the known display baseline. An inset/content metrics object cannot inherit
the fullscreen marker just because WindowConfiguration has not exposed window
evidence yet; it falls back to the local window/inset resolver instead.

### 2026-11-03: marker pixels are the display authority

ResourcesImpl now validates a display-scoped system marker against the marker's
own published pixel rectangle before selecting the trusted display result.
`VirtualDisplayState` is not used as the sole baseline because startup inset
callbacks can temporarily replace that state with content pixels.

### 2026-11-03: final ResourcesImpl rectangle invariant

After source selection, a published or trusted display result is accepted only
when its derived physical pixels match the callback metrics within two pixels.
If it does not, the engine derives an inset-content result from the callback's
own pixels or declines the viewport result. This final invariant covers startup
callbacks where upstream lane evidence is incomplete.

### 2026-11-03: shared viewport lane decision

`ViewportLaneResolver` is now the shared ownership decision for resource
callbacks. It accepts a system-server display result only when its published
pixels match the current metrics; WINDOW and INSET_CONTENT callbacks use local
geometry, and UNKNOWN never borrows the display marker. `ResourcesMetricsRead`
and `ResourcesManagerHookInstaller` consume this decision instead of making
independent display/window guesses.

## 2026-11-10 Environment write surface matrix

`EnvironmentWriteSurfaceMatrixTest` exercises system-server effects beyond the top-level `Configuration`. It checks frame ownership for relayout and display-policy entries, DisplayInfo dimensions and density for display-content configuration, and propagation into direct and merged nested Configuration objects during config dispatch. Repeated calls must converge without another effective write. Android JVM tests initialize `Rect` fields explicitly because the platform stub does not implement its multi-argument constructor.

App-process projection boundaries are covered separately by `AppProcessDensityProjectionTest`: relative and absolute targets, physical-pixel preservation, system-marker non-reprojection, explicit font multiplier composition, invalid metrics, and the currently observed repeated-relative-configuration ladder. The surface matrix does not imply real framework reflection compatibility; its fake containers validate DPIS field selection and mutation semantics only. Cross-process system-property behavior, concurrent callbacks, and OEM callback ordering remain device-only evidence.

The launch-route oracle is now independently pinned by `ViewportResolverNumericOracleTest`. With a 400x880 dp source at 420 dpi and a 1050x2310 px physical rectangle, 30%, 150%, and 300% targets must resolve to 120x264@1400 dpi, 600x1320@280 dpi, and 1200x2640@140 dpi respectively, while preserving physical pixels. Absolute 600 dp has the same expected result as 150%. Invalid scales, non-positive source geometry/density, and stale incoming dp fields are exercised separately. A 1200 dpi source whose pixel-derived dp rectangle remains plausible is still accepted, matching the transient policy's requirement for corroborating geometry rather than a density-only cutoff. Ten repeated launch resolutions must retain the 150% oracle and cause no effective writes after the initial mutation.

Marker-dependent lifecycle, workload, and generated operation tests preflight JVM marker publish/read with an explicit user. This proves only the in-process test harness, not cross-process SystemProperties. The operation model can replay a failing seed and greedily remove events while the failure persists; failure output includes the minimized sequence. A 200x400 window against a 1050x2310 display is checked against the generic geometry rule. The Android JVM Configuration stub cannot provide hidden windowConfiguration evidence, so the resolver remains UNKNOWN; a local launch result is allowed, but no display baseline marker may be published. `LaunchViewportMarkerToleranceTest` exercises the marker through publish and launch resolution: at 600x1320 dp and 280 dpi, reconstructed physical-pixel deltas of 4 px in width and 6 px in height are accepted, while N+1 forces recomputation. It also pins a real quantized result: 658x1448 dp at 262 dpi reconstructs to 1077x2371 px, 3/5 px from the original 1080x2376 px rectangle; this must reuse the marker rather than compound scaling. These cases protect the integer-rounding allowance without bypassing target, user, or configuration-signature checks. Real platform reflection, OEM detection, ResourcesImpl/ResourcesManager mutation, cross-process properties, and callback timing remain device-only evidence.

