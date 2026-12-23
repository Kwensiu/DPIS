# Modern Runtime: Resources and WindowMetrics

> Scope: Resources snapshots, cache scope, stale markers, generations, and configuration/metrics boundaries.
>
> This is a living investigation document linked from `docs/modern-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

Resources snapshots, cache scope, stale markers, generations, and configuration/metrics boundaries.

## 2026-12-23 Configuration pixel ownership

A COMPAT configuration can keep the source density after its dp values change. A Manager write supplies the conversion density to nested updates during the same call. If creation passes a copy with matching fields but no identity evidence, pixel repair waits for the returned implementation. Later updates can reuse a conversion only for that implementation, generation, target, scope and output. Matching a published display's dp dimensions alone still prevents repeat projection but does not establish pixel ownership.

An empty creation override cannot reset the framework's font scale or density. Without a known conversion density, missing pixels remain unknown. The JVM scenarios exercise callback order and identity isolation, not QQ device behavior or performance after this change.

## 2026-12-22 QQ ResourcesImpl missing pixel geometry

Status: source/JVM verified; user reports the QQ device scenario now behaves normally.

The QQ 9.3.95 four-mode captures recorded 13 `ResourcesImpl` snapshots with `metrics=0x0` only in the combined viewport+font run. Font-only had no invalid-geometry read; viewport-only did record invalid read inputs but no zero-sized stored metrics. This isolates a combined-route correlation, not proof that zero geometry directly caused QQ images to disappear.

The shared stored-metrics writer derives each missing pixel dimension from the same valid resource Configuration and effective density, while rejecting configurations classified as transient; density and font writes remain unchanged. Resource creation seeding and post-update main/settled writes use this fallback; existing nonzero window/display geometry remains untouched. Both regression tests passed for Modern and Legacy. The user reports that the real-device QQ scenario is now normal. The supplied diagnostic package identifies DPIS `2.3.3-debug.r1950`, built before this fix, and still contains zero-sized snapshots; it is historical pre-fix evidence, not a post-fix capture. No Perfetto trace was included.

### 2026-11-18 QQ compat display scope and settled-density reads

The 2026-11-18 QQ 9.3.80 compat captures separated three facts that had initially
been conflated:

- r1170 showed `viewport.install/read=true_vp=true`, but a fallback callback passed
  `viewportHandlingEnabled=false`; the displayed target check was therefore disabled.
- r1193 later showed 8,188 `scope=DISPLAY` callbacks carrying
  `smallestScreenWidthDp=508` while the published display result was 428dp@404dpi.
  The old fallback treated the mutable width mismatch as a different scope and left
  incoming 436dpi metrics untouched, even though the Resources callback had already
  classified itself as DISPLAY.
- r1195 passed the callback's resolved DISPLAY/WINDOW/UNKNOWN scope through the
  fallback. Explicit DISPLAY callbacks no longer use smallest-width equality as an
  ownership proxy; WINDOW and UNKNOWN remain excluded. The behavior test pins the
  observed 508dp DISPLAY transition and preserves window isolation.
- The first generic compat Display callbacks reported `target=-1`: lookup depended on
  a VirtualDisplayState record matching the current process generation. The route was
  changed to publish a separate DISPLAY-only density slot from explicitly classified
  ResourcesImpl and DISPLAY read callbacks; Display consumers take that generation-bound
  density without deriving from UNKNOWN metrics.

The scope correction and DISPLAY slot are code/JVM evidence about route ownership and
handoff. They do not establish that QQ's internal caches consume every getter result,
nor do they support a performance claim. The dated device measurements and visual
reports are in [`evidence-validation.md`](evidence-validation.md); the route decision
is in [`history.md`](history.md).

### 2026-11-03 Resources ownership lookup cache

`ResourcesRead(getDisplayMetrics)` may run at high frequency when system-emulation
font scaling is enabled alongside viewport. The marker bridge now caches only
successfully parsed marker records, keyed by package, user, target fingerprint,
and the raw marker value. A new publication or hot reload clears the cache;
empty system properties still fall through to the process-local marker.

`ResourcesMetricsRead` resolves one marker-derived ownership context per callback
and reuses it for the ownership gates. This reduces repeated marker parsing
without caching a scope decision across configuration, window, inset, or
fullscreen changes. Font-scale and metrics reuse rules remain separate.

### 2026-11-03 Display-scoped inset callback keeps one rectangle

A device capture of a viewport-on QQ session showed the display at
`1080x2376` while one early `ResourcesImpl` callback carried
`Configuration ~1080x2209` and `DisplayMetrics 1080x2208`. The route then
performed a real `resources_impl_override` that moved the configuration height
from `685dp` to `737dp` and left the metrics at `2208px`. The two therefore
described different rectangles for the same callback.

The cause was selection order, not the inset-content rule. An inset-content
callback already identifies its own rectangle through
`ViewportOverride.isInsetContentPixels`, and the shared selector derived from
those pixels only when no other source matched. A published record or a
trusted display target matched first, so the projection came from max bounds
(`2376px`) while the caller's metrics stayed at the content height.

`ResourcesImplResultSelector` now lets an inset-content result outrank both
`PUBLISHED_RECORD` and `TRUSTED_DISPLAY`. A callback that carries the content
height of the display is projected from its own pixels, so `Configuration` and
`DisplayMetrics` describe the same rectangle. `ResourcesImplRouteScenarioTest`
pins both directions: an inset callback and a full-display callback each keep
one rectangle within the marker's integer-rounding tolerance.

An inset callback also refuses to publish a display baseline and does not
publish a shared result, so it cannot poison `VirtualDisplayState` for later
callbacks. This is unchanged from the 2026-11-02 inset-content entry.

`ResourcesLifecycleEvidence` now records `metricsPixels`, `pixelsAgree`,
`insetContent`, `result` and `resultScope` so a future capture can show the
classification and the mutation that followed it in one record.

Status: JVM verified with `ResourcesImplRouteScenarioTest`; device A/B
pending.

### 2026-11-03 Transient configuration needs two agreeing signals

`ConfigurationTransientPolicy` (moved to `viewport/policy/`) replaces the
previous three-range heuristic. That heuristic OR-ed independent ranges, so
`densityDpi > 1000` alone rejected a configuration, and
`screenWidthDp in 200..250 && screenHeightDp in 430..470` alone rejected a real
697dpi phone. It also treated any configuration without dimensions as
transient, which disabled font handling for callbacks that legitimately carry a
density without a surface size.

A rejection now requires an implausible density **and** a dp rectangle outside
any real screen. A compact watch, a landscape phone, a small window and a large
tablet therefore keep their route. The rule is JVM-tested per boundary in
`ConfigurationTransientPolicyTest`, and `ResourcesImpl` now records
`reason=transient_configuration` instead of returning silently.

### 2026-11-03 Inconclusive actual bounds do not veto the detector chain

`WindowScopeResolver` used to return `UNKNOWN` when actual bounds proved
neither a smaller window nor a full-display match, and `RelativeViewport`
treated that as "give up", so a launch could lose its viewport entirely on
ROMs whose `ActivityWindowInfo` bounds were transient. Only conclusive
actual-bounds evidence may short-circuit now; an inconclusive value falls
through to the ordered vendor and configuration detectors. `RelativeViewport`
no longer drops the environment on `UNKNOWN`.

### 2026-10-30 Window evidence follow-up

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

The unresolved system-route snapshot now allows configuration fallback only when
its explicit `fallbackAllowed` contract and the route policy both permit it.
Resources, ResourcesImpl, and ResourcesManager use that configuration-specific
decision; WindowMetrics remains system-owned for physical bounds and does not
turn unresolved state into a bounds rewrite. A confirmed system marker also
prevents the app-process baseline seeder from replacing system-owned virtual
display state.

Legacy system-server marker publication and reuse now carry the target Activity
user ID end to end, so work-profile and secondary-user routes do not read the
system_server process's default user namespace. Hot-reload reset clears process-
local marker, virtual-display, projection, resolver, and Resources font state.
The direct Resources configuration path also validates cached viewport records
against the current orientation before applying them.

### 2026-10-30 Unified process runtime snapshot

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

### 2026-10-30 Resources consumers read unified ownership snapshot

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

### 2026-10-30 Snapshot ownership cleanup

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

### 2026-10-29 App-process route snapshot for hot reads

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

### 2026-11-11 Viewport runtime audit and shadow evidence

Status: JVM verified; device A/B remains pending.

`ViewportRuntimeAudit` now provides one semantic classifier for app-process projection and system-server marker publication. During an active diagnostic capture, app `Configuration`/`DisplayMetrics` writes and stable reuse decisions carry the route generation, owner, scope, source/input fingerprint, shadow target, actual result, and write flag. `RelativeViewport` reports the same evidence at the system marker boundary, including whether a result is display- or window-scoped. Stable repeated decisions remain aggregate counters, while only the first effective transition or first system-result consumption emits a `viewport_effect` event. That event includes start/end epoch time, `durationUs`, owner/actor, scope, source, shadow expected result, and actual result. Repeated identical writes stay aggregate-only so diagnostics do not create a new per-getter I/O path. Compounded projection, missing projection, shadow mismatch, app writes under confirmed system ownership, and window results publishing a display baseline are classified as audit violations. Confirmed `SYSTEM_SERVER` ownership now fails closed when no system result is available; unresolved ownership retains the existing fallback. No audit state is created outside an active capture.

This is observability and semantic evidence only: it does not change system/compat route selection or claim a QQ performance fix. A device capture still needs to compare the audit evidence with system-server window/display snapshots and app Resources/WindowMetrics observations.

### 2026-10-30 Window/display consumer boundary

The QQ cold-start share diagnostic showed that a ColorOS fullscreen content
area (`1080x2208`) must not create active window evidence, while a real share
window (`1080x1920`) may use the system-published `299x532` target. The
app-process consumer now requires physical window bounds before constructing a
window-scoped result; configuration-only window inference fails open. The
package-wide applied-viewport deduplication and broad forced-display shortcut
were removed because they could suppress a required window-to-display
transition or share stale state across QQ resources/process lifetimes. Display
consumers continue to use the published display record (`299x658`) and window
consumers remain separate from that record.

Verification: focused Modern route tests passed after this change. A fresh
cold-start device run is still required to establish launch latency, window
visual correctness, fullscreen transition stability, and QQ crash absence.
Runtime transport events remain unavailable when `runtime-events.jsonl` is
empty; that file must not be used as negative evidence.

### 2026-10-30 Generation-scoped resolution cache

Diagnostic 25 showed that transient tiny configurations were observed but no
longer overridden; the remaining startup cost was repeated resolution and
application of stable `299x531` window and `299x658` display results. The
resolver now caches the resolution only within the current process-local
`VirtualDisplayState` generation and source signature. A generation changes
when the display target, ownership, or invalidation state changes, so a
window-to-display transition cannot consume an old resolution. The cache does
not skip per-ResourcesImpl configuration mutation, and equal target values do
not create a new generation merely because a new result object was imported.

Verification: full Modern/Legacy debug unit tests and both Debug APK builds
passed. Device validation of startup latency remains pending.

### 2026-11-01 Resources metrics ownership before reuse

QQ diagnostic 19 showed that launch-field ownership was corrected, but the
app process still alternated between fullscreen `1080x2376@578`, stale window
`1080x2208`, and `650dpi`. The cause was the Resources display-metrics fast
path: raw metrics returned while `system_server` owned the relative viewport
could be reused before ownership was checked, and the raw result was also
remembered as a stable cache entry. A later window/fullscreen transition could
therefore bypass the app-process projection and preserve the raw density.

The read hook now resolves `metricsCarryRelativeResult` before either metrics
reuse check and does not cache raw system-owned metrics. This keeps the
system-server route authoritative while allowing the app-process projection
to recompute after bounds or ownership changes.

Verification: focused Modern Resources reuse tests passed. A new device run is
still required to confirm that QQ no longer shows `650dpi`, `1080x2208`, or a
visible white reload during the window/fullscreen transition.

### 2026-11-01 Stale launch marker rejection

Diagnostic 20 showed a persisted system-server marker being treated as already
applied even though its result did not reconstruct the current physical bounds:
QQ briefly exposed `299x658@650` for a `1080x2208`/`1080x2376` surface before
the valid `299x532@578` or `299x658@578` result arrived. Launch resolution now
rejects a complete marker whose result dp and density cannot reproduce the
callback pixels within a small rounding tolerance. That stale marker no longer
gets copied into `LaunchActivityItem` and cannot trigger the first wrong
configuration dispatch.

### 2026-11-01 Window return-transition ownership

The QQ window-to-fullscreen path exposed a remaining ownership ambiguity.
`WindowBoundsState` keeps the last `activeWindow` until two fullscreen
observations confirm the episode ended, but Resources consumers were treating
that retained state as window ownership for every callback. The first
fullscreen callback could therefore still be projected with the old window
geometry, causing a second configuration transition and visible white reload.

ResourcesManager and Resources read routes now classify a configuration against
the active window's shape. A display-shaped configuration is no longer treated
as window-scoped once the fullscreen confirmation streak starts, while a
configuration matching the real window shape remains window-scoped. The
retained window is still kept for transition confirmation and is not cleared
early. Focused Modern tests pass; device verification is still required.

### 2026-11-01 Window launch mutation disabled

Diagnostic 1144 showed that the current Activity override-only launch policy
still allowed a new QQ app-process entry about 3.5 seconds after the smaller
window launch. The system_server window launch mutation is now fail-open: a
smaller window receives the platform Configuration unchanged, including
launch-only `fontScale`, while full-display launches retain the system route.
The app-process `Resources.getDisplayMetrics()` window path is the only place
allowed to apply the window-local density; physical pixels and display marker
ownership remain unchanged. This is intended to avoid a DPIS-induced Activity
Configuration dispatch during window entry/resize. Device validation is
required because diagnostic 1144 has no explicit lifecycle or frame trace.

### 2026-11-03: system-property reflection handle reuse

The viewport target-spec and runtime-marker readers now resolve the reflective
`SystemProperties.get(String, String)` method once per process and invoke that
method for each read. Property values are not cached, so cross-process marker
changes remain visible; this only removes repeated class/method lookup from the
Resources slow path.

### 2026-11-03: system-owned display fast path

When a Resources metrics callback already has a valid display-scoped
system_server marker, the app-process route reuses the published density and
viewport result instead of resolving the target properties again. Window and
inset-scoped callbacks continue through the local resolver because their
geometry may differ from the display result.

## 2026-11-24 COMPAT source-drift experiment boundary

A structural candidate was tested against the existing ResourcesMetricsReadReuse cache. The cache
already exposes allowSourceDrift, but the flag was unused; the candidate enabled it only for Modern
COMPAT so the same confirmed scope/configuration could reuse the projection after QQ rewrote source
Metrics back to 392/441. Focused cache tests passed, but device cold-mini did not expose a stable
FlexibleTaskCaptionView with the candidate. The candidate and its test were reverted.

After reverting, a fresh Modern APK build/install also failed the same cold-mini runner check, so
this device sequence is currently path/state unstable and does not prove the candidate alone caused
the failure. No source-drift optimization is retained. Modern remains unresolved; the next
validation must first restore a stable repeated cold-mini baseline, then test any post-scope cache
reuse against cold-mini, resize, and restore.
