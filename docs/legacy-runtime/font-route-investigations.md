# Legacy Runtime: Font Route Investigations

> Scope: Font ownership, font-only Resources projection, user-scoped transport, and font/viewport evidence.
>
> This is a living investigation document linked from `docs/legacy-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

## Imported typeface file visibility

Staged `filesDir/fonts` files are owner-only. Target processes read imported faces through the UID-authorized provider, then the root-published `/data/local/tmp` copy. If both provider and publication fail, direct private-path access is unavailable and the original Typeface remains in use.

## 2026-11-09 Ownerless font observation is not scheduled

`FontScaleOverride.resolveForResources()` continues to resolve the same font result for
`ResourcesImpl` and `ResourcesManager` callbacks, but skips owner arbitration when no
concrete `Resources` scope exists. The Legacy shared route therefore avoids repeated
`invalid_resourceScope` observations while preserving configuration and metrics writes;
owner-aware `ResourcesRead` callbacks remain unchanged.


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
