# Legacy Runtime: Resources and WindowMetrics

> Scope: Resources snapshots, cache scope, stale markers, generations, and configuration/metrics boundaries.
>
> This is a living investigation document linked from `docs/legacy-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

## 2026-12-23 Stored pixel conversion scope

The shared update writer uses conversion evidence from the current implementation and route, never from a different resource with matching dp dimensions. Without such evidence, only the configuration's own positive density can convert source dp. A settled metrics density alone cannot establish missing pixels. Legacy retains its existing before/after hooks; the Modern Manager creation and activity hooks remain disabled on Legacy. Shared JVM scenarios do not establish Legacy device behavior.

## 2026-12-22 Shared missing ResourcesImpl pixel geometry fallback

The shared writer fills non-positive stored pixel dimensions from the same valid Configuration and effective density at resource creation and after configuration updates, while preserving existing nonzero geometry. The Modern QQ four-mode capture showed zero-sized stored metrics only with viewport and font enabled together; this is not Legacy device evidence and does not establish the image-loading cause. The repair's focused JVM behavior tests passed for both flavors; Legacy device validation remains pending.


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


## 2026-11-11 Unified viewport audit and shadow evidence

Status: JVM verified; device A/B remains pending.

Shared Legacy/Modern viewport code now records one capture-gated audit model at the app-process projection, system-server marker, and `EnvironmentWrite` boundaries. Events carry the resolved owner, source/input fingerprint, shadow expected result, actual result, scope, and whether a mutation occurred. Aggregate counters remain for stable reuse/rewrite, while the first effective transition or first system-result consumption emits a `viewport_effect` event with start/end epoch time and `durationUs`. Repeated identical writes stay aggregate-only. Confirmed `SYSTEM_SERVER` ownership fails closed when its result is unavailable; unresolved ownership retains fallback. System display scope and window scope are reported separately; an unknown scope is retained when no reliable window identity is available.

This evidence does not change `system`/`compat` route selection and does not establish a performance fix. Device A/B still needs to correlate these events with system-server display/window state and app Resources/WindowMetrics.

## 5. 2026-11-26 Legacy COMPAT read-context correction

The r1625 QQ diagnostic package used Legacy + explicit COMPAT (110%) with both ResourcesImpl and
ResourcesRead enabled. Its timeline recorded dense ResourcesRead activity and repeated 480/486 ->
436 corrections, including 436 -> 436 events. The package had no usable workload marker stream and
measured DPIS CPU samples were empty, so it does not prove a DPIS time share or an A/B performance
regression.

Static tracing found that Legacy `getDisplayMetrics()` and `getSystem()` called the three-argument
ResourcesRead fallback overload, dropping the current `Resources` identity and resolved
`DpisConfigStore`. That bypassed the settled `ResourcesImpl.mMetrics` fast path and forced the read
fallback to repeat ownership/source/cache work. The callbacks now pass the current `Resources` and
`activeStore` to the existing context-aware overload. Focused Legacy tests pass; Modern/Legacy Debug
builds pass, and the authorized device was reinstalled with Legacy first and Modern last. A new
marker-backed loading/scroll/interaction A/B is still required before claiming a performance
improvement.
