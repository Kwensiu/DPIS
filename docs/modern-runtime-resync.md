# App-process density projection baseline

## 2026-11-11 Reuse the resolved Resources viewport route

ResourcesMetricsRead already obtains the process viewport snapshot before checking a system-server relative-result marker. Marker-probe eligibility now comes from that same immutable route decision; only callbacks before snapshot publication resolve the route from the backing store. This removes a repeated store/mode lookup on established Resources reads while preserving SYSTEM and unresolved SYSTEM marker fallback and keeping COMPAT out of system-marker ownership.

The marker still has to match target DPI and physical pixel dimensions before metrics are left untouched. ResourcesReadMetricsReuseTest continues to cover a system-owned window result winning over stale cached projection and an inset window rejecting display-scoped marker pixels. ProcessRuntimeSnapshotTest pins the SYSTEM/COMPAT/unresolved route eligibility matrix. This narrows one hot-path decision; it does not change viewport scaling semantics or establish a QQ performance improvement. Device A/B remains required.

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

The trace also covers the app-process metrics writers that were previously
invisible: the SYSTEM window-metrics projection, the ordinary app-process
metrics projection, and the `ResourcesImpl`/`ResourcesConfiguration`/
`ResourcesManager` stable-target configuration and metrics paths. The trace
remains observation-only; no viewport ownership decision or density write order
changes. This improves attribution evidence but does not by itself claim to
resolve QQ jank or the anomalous density ladder.

## 2026-11-09 Ownerless font observation is not scheduled

`FontScaleOverride.resolveForResources()` still resolves the configured font result for
`ResourcesImpl` and `ResourcesManager` callers that do not provide a concrete `Resources`
owner. Those callers cannot participate in `ResourcesFontScheduler` owner arbitration, so
the scheduler now observes only when `resourceScope` is non-null. This removes a repeated
`invalid_resourceScope` diagnostic branch without changing `Configuration.fontScale`,
`DisplayMetrics.scaledDensity`, or the owner-aware `ResourcesRead` path.

## 2026-11-09 Diagnostic workload markers

The debug-only `DiagnosticAutomationMarkerReceiver` records external workload
boundaries in `diagnostic-automation-status.txt`. Codeg/ADB automation owns the
actual gesture injection and sends `AUTOMATION_WORKLOAD_START` immediately
before the fixed scroll window and `AUTOMATION_WORKLOAD_END` immediately after
it. The receiver does not touch runtime hooks, resources, font settings, or
viewport behavior; it only makes the frame-analysis window explicit.

### 2026-11-09 A window must be validated against its own capture

The first export contract dumped `diagnostic-automation-status.txt` into the
package verbatim. That produced two opposite failures on real captures. The
r356 package shipped an aborted attempt (`workload_started` immediately followed
by `stop_requested`, never a `workload_ended`) as if it were the analysed
workload, and the r358 package shipped no workload evidence at all, so
"no workload was recorded" was indistinguishable from "the marker pipeline never
ran".

`WorkloadWindow` now owns that decision. A marker counts only when its emission
time falls inside the exported capture's `startedAtMillis..finishedAtMillis`,
the start and end must belong to the same `sessionId`, and the end must be
strictly later than the start. A retried driver keeps its last complete attempt
instead of merging attempts into one long window. Every rejection carries a
stable reason token: `no_marker_stream`, `outside_session`, `no_end_marker`,
`no_start_marker`, `end_not_after_start`, or `mixed_sessions`.

`diagnostic.txt` always reports the decision in `[automation-workload]` as
`state=available` or `state=unavailable` plus its reason. The separate
`workload-window.txt` entry appears only for a validated window, so an ordinary
feedback package gains no empty artifact and the result sheet keeps its current
file cards. For an available window the entry carries both clock domains:
`workloadStartedEpochMs`/`workloadEndedEpochMs` identify the capture, and
`workloadStartedElapsedMs`/`workloadEndedElapsedMs` are the boot-clock bounds
that `scripts/analyze-feedback-diagnostic.py` compares with Perfetto `ts`. The
analyzer now validates that record instead of re-deriving a window from the raw
marker stream, and it reports `UNAVAILABLE (<reason>)` rather than silence when
no window exists.

The marker stream reader is injected through `ExportBuilder.MarkerStreamReader`
like the existing log readers, so the rule is covered on the JVM without a
device or an Android `Context`.

## 2026-11-03 Resources ownership lookup cache

`ResourcesRead(getDisplayMetrics)` may run at high frequency when system-emulation
font scaling is enabled alongside viewport. The marker bridge now caches only
successfully parsed marker records, keyed by package, user, target fingerprint,
and the raw marker value. A new publication or hot reload clears the cache;
empty system properties still fall through to the process-local marker.

`ResourcesMetricsRead` resolves one marker-derived ownership context per callback
and reuses it for the ownership gates. This reduces repeated marker parsing
without caching a scope decision across configuration, window, inset, or
fullscreen changes. Font-scale and metrics reuse rules remain separate.

## 2026-11-03 Display-scoped inset callback keeps one rectangle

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

## 2026-11-03 Font-metrics route is independent of the viewport route

`HookExecutionPlanner` briefly gated `metricsTargetFontOverrideEnabled` on
`viewportEnabledBase`. A font-only configuration (`viewport=off` with
`font=system_emulation`) then produced a read policy of
`(viewportHandlingEnabled=false, metricsTargetFontOverrideEnabled=false)`, and
`ResourcesReadHookInstaller` returned from the `getDisplayMetrics` hook before
any `scaledDensity` write. `ResourcesImpl` skipped its font write for the same
reason because it receives `plan.viewportEnabled`. The result was a silent
`scaledDensity` regression for the most common DPIS configuration.

The flag is now independent of the viewport route again. Viewport work inside
the read hooks stays gated by `viewportHandlingEnabled`, so restoring the flag
cannot re-open the viewport resolver. `AppProcessHookInstallerTest` pins
"viewport handling off, font metrics on" together.

## 2026-11-03 Transient configuration needs two agreeing signals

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

## 2026-11-03 Inconclusive actual bounds do not veto the detector chain

`WindowScopeResolver` used to return `UNKNOWN` when actual bounds proved
neither a smaller window nor a full-display match, and `RelativeViewport`
treated that as "give up", so a launch could lose its viewport entirely on
ROMs whose `ActivityWindowInfo` bounds were transient. Only conclusive
actual-bounds evidence may short-circuit now; an inconclusive value falls
through to the ordered vendor and configuration detectors. `RelativeViewport`
no longer drops the environment on `UNKNOWN`.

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
display height. Marker import now derives pixel bounds from the complete marker
and reuses cached pixels only when both dimensions agree within two pixels. A
behavior test covers the `1080x2208` versus `299x658@578dpi` mismatch; the same
rule is shared by Legacy.

The trace has no QQ FrameTimeline rows. Its `dispatchInputEvent MOVE` slice is
167.24ms, but this is not proof of DPIS causality. The diagnostic aggregate
reports 35,356 Resources display-metrics calls (sampled p50/p95/p99 22/49/97us,
maximum 87,082us); this shows a hot path worth measuring, not the source of
visible jank. The package does not record a verifiable DPIS build identifier,
so it cannot establish whether this capture ran the latest local build.

## 2026-11-02 QQ floating-window resource route remains installed

Diagnostic 23 confirmed that QQ's flexible share Activity receives physical
window pixels (`1080x1920`) while its resource Configuration remains
`360x640@480`. The process-wide system-server display marker was correct, but
the app-process hook installer was using that marker to disable the entire
Resources and WindowMetrics observation chain. As a result, the secondary
Activity could only expose metrics changes and never reach the window-scoped
Configuration projection path.

Confirmed system-server ownership now suppresses only display-owned mutation
semantics. Resources, ResourcesImpl, Resources read, and WindowMetrics hooks
remain installed so a later Activity/window can be classified and projected
locally. Window-scoped results remain local and must not publish a replacement
display marker. The intermittent blank share symptom remains a separate,
unreproduced issue.

## 2026-11-02 Marker user scope and system_server hook selection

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

## 2026-11-02 QQ floating-window evidence enrichment

## 2026-11-02 QQ dual-rectangle callback boundary

## 2026-11-03 Font-only Resources route boundary

The standard QQ capture used `viewport=off` with `font=system_emulation`, but
the app-process planner still enabled viewport handling whenever the Resources
font route was installed. The final installer also forced that flag to `true`.
As a result, a font-only process entered the full `Resources.getDisplayMetrics`
viewport resolver and produced hundreds of thousands of calls even though no
viewport target was configured. Font configuration and font-metric hooks remain
installed; only viewport ownership, projection, and display-metrics handling are
disabled when `plan.viewportEnabled` is false. The behavior is covered by a
planner test and must be validated with a same-workload QQ A/B capture.

The same boundary keeps the shared ResourcesRead hook installed for lifecycle
compatibility, but its `getDisplayMetrics()` callback returns before any
viewport ownership, cache, projection, or performance sampling when both
viewport handling and font-metrics override are disabled. `ResourcesImpl`
remains the owner of system-emulated font configuration.

System-emulated font metrics are also disabled on the ResourcesRead route when
viewport is off. The system font route remains owned by ResourcesImpl and
ActivityThread; this prevents a font-only process from re-entering the
DisplayMetrics hook solely to perform a second projection.

Diagnostic `qq-manual-diagnostic-20261102-03` contains a single callback where
the configuration projection used the max-bounds display height (`658dp`, about
`2377px`) while the returned `DisplayMetrics` remained the inset content height
(`2208px`). This is two different rectangles, not a stable display baseline.
The app-process Resources route now recognizes a full-width, shorter metrics
frame as inset content, keeps the local result based on the observed pixels,
and refuses to publish that callback as a display baseline. A real smaller
floating window remains eligible for a window-scoped projection. The existing
marker import pixel-consistency rule remains necessary for callbacks that carry
stale cached pixels.

The same evidence also exposed diagnostic-only gaps: skip callbacks now count
and measure like other route outcomes, performance bridge aggregates use the
queued bridge path, and hot-path evidence sampling is time-limited rather than
forced every 50 hits. Manual Perfetto capture now includes scheduler wake/switch,
gfx/input, frame timeline, process lifecycle events, and a 128 MiB DISCARD
buffer so main-thread attribution is possible.

Resources lifecycle snapshots now include configuration-derived physical pixels,
the remembered active window bounds, the published display pixels, and explicit
configuration matches for the active window and display. The ResourcesManager
configuration route also records when a system-server-owned configuration causes
an early defer, including whether the configuration is window-scoped. This is
diagnostic evidence only; it does not claim to fix QQ floating-window scaling or
the separate intermittent blank share symptom.

## 2026-11-01 Floating-window configuration projection correction

The follow-up QQ capture showed the floating Activity could retain
`360x640@480` while its `DisplayMetrics` reached `@578`; metrics-only density
does not scale dp-based layout. A system-server-owned display result therefore
must not blanket-block configuration projection for a separately classified
window. Resources configuration consumers now allow the app process to project
window-scoped Configuration locally only when system_server owns the display;
compat keeps its existing metrics-only window-borrow behavior. Display-scoped
Configuration and display marker ownership remain with system_server. This
fixes the identified ownership gate; a fresh device run is still required. The
intermittent blank share window is a separate, unreproduced symptom and is not
attributed to this change.

## 2026-11-01 Launch configuration ownership repair

The first repair kept a smaller actual-window result in the Activity override
configuration while protecting the current/display configuration. QQ diagnostic
1144 showed that this still coincided with another QQ process entry shortly
after the window launch. The window launch write is therefore disabled in
system_server: smaller-window viewport and launch-only fontScale values are no
longer written to either LaunchActivityItem Configuration. Full-display launch
mutation remains unchanged. The app-process Resources metrics route remains the
owner of a window-local density projection and must not publish it as a display
marker. Device validation of this revised boundary remains pending.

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

## 2026-11-11 App-process relative projection uses a stable source baseline

Status: Modern JVM behavior tests pass; device A/B remains pending.

`AppProcessDensityProjection` records the source and result for Configuration and DisplayMetrics projections. When the same projected result is read again, the route returns without scaling it a second time. A changed Configuration geometry that still carries the prior projected density is converted back to the recorded source-density basis before calculating the new window result. DisplayMetrics uses the recorded source density with current physical pixel dimensions, so a changed pixel rectangle is recalculated while repeated reads remain at the same target density.

System-owned metrics that match the published relative result continue to stop at the existing ownership check. The source records survive in-process hot reload because framework objects may still contain the old projection; a process restart naturally establishes a fresh baseline. This prevents the observed app-process `404 -> 340 -> 286` ladder for repeated inputs, but does not prove a QQ performance improvement or replace system-server source/marker validation.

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
package reports `110%` effective font scale even though the user configured
100%, because the device baseline font scale is 110%. The main process entered
`resources_read_display_metrics_override` 8,296 times; 7,904 went through the
slow resolver path. Perfetto recorded 12.86 seconds of main-thread Running in
a 17.09-second trace, 358 frames with 173 janky frames, 44 `App Deadline
Missed`, and 80 `Buffer Stuffing` events.

The repeated applied records show `582dpi -> 600dpi`, `scaledDensity 3.645 ->
4.125`, and window pixels changing between `2376` and `2208`. A confirmed
system-server marker plus current window bounds now takes a direct density
normalization path: it preserves window pixels, applies the configured font
factor, and avoids the full viewport resolver. Full-display metrics,
compatibility mode, and unconfirmed markers retain the existing route.

## 2026-10-28 Confirmed system ownership removes redundant app-process hooks

Status: implemented; device verification requires installing the new build.

A current, target-matching marker with `provenance=system_server` is now treated
as the ownership boundary during app-process hook installation. When the system
route is confirmed and no Resources font route is enabled, DPIS skips the
app-process viewport Resources and Display supplement hooks entirely. This
removes repeated hook-entry work instead of relying only on a fast path inside
the hooks. Compat mode, font-enabled routes, and system routes without a
confirmed marker still install the app-process fallback hooks.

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

## 2026-10-19 Multi-user configuration delivery probe

Status: baseline probe recorded before the P1 local-authority change; device evidence
is from the still-installed Modern build on `PJZ110` (`192.168.5.130:5555`).

Evidence:

- Android users 0 (`Kevin`) and 999 (`MultiApp`) were both running.
- The installed DPIS APK was version 2.3.3 and its SHA-256 matched the local
  `app-modern-debug.apk`; this was a Modern build.
- DPIS had separate private preference paths for both users:
  `/data/user/0/io.github.kwensiu.dpis/` and
  `/data/user/999/io.github.kwensiu.dpis/`.
- User 0's `dpi_config.xml` contained the package-only Chrome viewport config
  (`relative_scale`, `80000` milli-percent). User 999's `dpi_config.xml`
  contained only an empty `target_packages` set. No user-0 Chrome package config
  was observed in user 999's local archive.
- Pre-P1 source audit: `DpisApplication.onServiceBind` created local and remote
  stores and migrated each store's package-key format, but did not call the
  then-unused `publishRuntimeConfig(local, remote)`. The UI factory selected
  remote preferences as primary when service was present, so package edits could
  update remote without updating the local archive. A local XML import seeded
  remote only if remote had no user-visible package config.
- User 999 DPIS startup also logged `libxposedService=true`; its system hook
  logged `serviceAvailable=true, scopeSelected=false`. This proves the UI
  process can bind the service, but not that Chrome is selected/injected for
  user 999.
- A fresh user-0 Chrome cold start produced DPIS `module loaded`,
  `onPackageLoaded`, and `package ready` LSPosed evidence. `package ready` is
  reached after Modern obtains `createForXposedHost()` and reads a config
  snapshot, so the remote-preferences API path was available in that process.
  The logs do not identify a remote snapshot revision or package value.
- The same Chrome launch logged `target app matched ...
  source=module-loaded, targetViewportSpec=relative_scale:80000` from the
  module-loaded property-backed store, followed by viewport application from
  the published marker. This proves the property path supplied the 80% runtime
  value; it does not prove the remote snapshot supplied that value.
- Starting Chrome for user 999 produced a real `u999_a488` process, but the
  current LSPosed module log contained no matching DPIS entry for UID
  `99910488`. It does not prove that DPIS was injected into that Chrome process
  or that the Modern remote snapshot was read there.

Interpretation:

- Android's per-user DPIS private storage provides a natural ownership
  boundary for existing package-only local records. This is evidence for a
  migration investigation, not proof that Legacy XML mirrors or backups have
  the same ownership semantics.
- P1 is now implemented in the working tree: UI stores remain local, existing
  remote runtime keys seed only absent local keys once per user, local values
  win conflicts, and each successful reload projects the local runtime snapshot
  outward. Targeted and full debug unit tests pass, as do Modern/Legacy Debug
  builds. The new build has not been installed, so none of this behavior is yet
  device-verified; the device evidence above describes the pre-P1 APK.
- Modern service availability is observable in both DPIS UI users, but the
  probe did not observe a successful local-to-remote publication revision and
  target-process read. `serviceAvailable` must not yet be treated as complete
  configuration readiness.

## 2026-10-19 P1 local-authority device verification

Status: partial runtime verification; configuration publication is verified,
but the target-process source of the effective Chrome value remains unproven.

Evidence from `PJZ110` (`192.168.5.130:5555`):

- Installed DPIS reports versionCode `20303` / versionName `2.3.3`. Its
  `base.apk` SHA-256 matches local `app-modern-debug.apk`:
  `d6487b5f7b467c31f7c90232cfb4ab8c5baa5bd1ef25bdbbb94569349f65d674`.
- User 0 `dpi_config.xml` retains Chrome's `relative_scale`, `80000`
  milli-percent config and has `runtime.remote_config_seed_complete_v1=true`.
  No data was cleared. This confirms local preservation and one-time seed
  completion, not remote publication by itself.
- User 999's separate `dpi_config.xml` contains only an empty
  `target_packages` set and no seed marker. No user-0 package settings were
  observed in that user's local store.
- User 0 DPIS `app_log.jsonl` records at 22:24:24:
  `runtime config projection: source=local, destination=libxposed_remote,
  result=published`.
- At 22:43:08, a cold user-0 Chrome process (UID 10488) logged DPIS
  `module loaded`, `onPackageLoaded`, and `package ready`. The latter confirms
  the Modern `createForXposedHost()` remote-preferences config path reached its
  snapshot initialization boundary. The logs do not include the snapshot value
  or revision, so they do not prove the process read Chrome's 80% remote value.
- No matching `source=module-loaded` 80% target/apply event was found in that
  launch window. Do not attribute Chrome's effective 80% to remote preferences
  from this probe; the property-backed route remains a possible source.
- The user-999 file and prior stopped state were inspected only; no Chrome
  injection claim is made for that user.

Conclusion: P1 local authority and UI-to-remote publication are device-verified
for user 0. Modern module entry and remote-store initialization are verified in
user-0 Chrome, but value-specific remote consumption and visible 80% behavior
are not. A follow-up needs explicit source/value evidence from the Chrome hook
process (and, if effectiveness is claimed, runtime mutation/visible behavior).

No app data was cleared. The only target action was an explicit Chrome
force-stop and launcher intent for user 0; DPIS was opened through its resolved
launcher Activity to capture application logs.

No device configuration was edited and no APK was installed during this probe.

## 2026-10-20 P1 remote snapshot source and value verification

Status: Modern remote preference reads and app-process resource mutations are
verified for users 0 and 999. The system_server route and screenshot-level
pixel comparison were not part of this probe.

Evidence from `PJZ110` (`192.168.5.130:5555`):

- Installed Modern Debug APK SHA-256
  `5fbc323e48422584043c9ec21df4efc42ecd242b8a9de1fc8d04bf2182a8a9d0`
  matched the local `app-modern-debug.apk`.
- The local per-user config archives contain different Chrome settings:
  user 0 has `relative_scale:80000`, `mode=system`; user 999 has
  `relative_scale:160000`, `mode=auto`.
- For user 0, both transient and persistent Chrome `vpscale` properties were
  temporarily set to `0`. After a cold start, the module logged
  `module-loaded-fallback` and `targetViewportSpec=relative_scale:80000`.
  The property-backed snapshot was empty, so this fallback came from the
  Modern store created by `createForXposedHost()` using
  `XposedInterface.getRemotePreferences()`.
- That user-0 process logged a `ResourcesManager` mutation from
  `360x792 @ 480dpi` to `288x634 @ 600dpi` for Chrome. This is app-process
  resource-route evidence; `system hook resolve` still reported
  `effective=false` in the Chrome process.
- The same controlled check in user 999, with only that user's transient and
  persistent Chrome `vpscale` properties set to `0`, logged
  `module-loaded-fallback` and `targetViewportSpec=relative_scale:160000`.
  Its `ResourcesManager` mutation targeted `576x1267 @ 300dpi`. The distinct
  user-999 value confirms that the remote preference endpoint read by the
  user-999 Chrome process is user-scoped rather than the user-0 snapshot.
- User 0 properties were restored to `80000`; user 999 properties were
  restored to `160000`. The temporary Chromium probe selector was cleared.
  Both local XML archives remained unchanged. User 999 Chrome was relaunched
  after restoring its property.

This closes the P1 target-process source/value question for the app-process
route: Modern Chrome can consume the per-user remote snapshot independently of
the runtime-property mirror, and its `Resources` metrics were mutated from the
remote value. This does not establish system_server effectiveness or provide a
pixel-diff screenshot of the rendered page.

This is the living tracker for the Modern viewport/runtime investigation.

## 2026-10-20 User 999 Chrome without app-process entry

Status: the system_server route applied the user-999 Chrome viewport during an
explicit cold launch; no matching DPIS app-process entry was observed in the
current LSPosed log window.

Evidence from `PJZ110` (`192.168.5.130:5555`):

- DPIS is installed for user 999, and Chrome ran as UID `99910488`. Package
  installation in user 999 is separate from whether its app process loaded DPIS.
- Chrome was force-stopped and explicitly launched with `--user 999`. At
  `2026-10-20 20:35:47`, the LSPosed module log recorded the DPIS hook in
  `system_server` resolving `com.android.chrome` to UID `99910488`, user `999`.
- The same launch selected `relative_scale:160000`, `mode=system`, with
  `snapshotOwner=0`, `ownerMatches=false`, and `fallbackHit=true`. The
  `launch-activity-item` route changed the launch configuration from
  `360x792@480dpi` to `576x1267@300dpi`; the `display-manager-info` route
  changed logical density from `480` to `300`.
- The current LSPosed log window contained no DPIS module-entry for the Chrome
  app process around that launch. Treat this as no app-process entry observed,
  not as proof that every possible app-process hook was absent.

Interpretation:

- Chrome app-process injection is not required for this observed launch-time
  viewport mutation. DPIS is loaded in `system_server`; that hook resolves the
  target Activity's UID/user and changes the configuration sent to Chrome.
  Chrome then receives the changed configuration as an ordinary app process.
- The selected user-999 value came from the target-user property fallback in
  this system_server route. This is evidence of the existing per-user runtime
  delivery path, not evidence that the primary UI has already committed the
  user-999 archive through a centralized root-backed editor.
- App-process scope remains necessary for behavior implemented only by hooks
  installed inside the target app, such as app-specific Resources/WebView/font
  routes that are not covered by system_server mutation. Package-level scope
  must not be represented as per-user authorization.
- Therefore, a separate DPIS UI instance in MultiApp is not needed for the
  system_server viewport route. Whether the target app needs to be selected in
  LSPosed depends on which app-process hooks are required; the package-scoped
  selector does not itself establish user-specific config ownership.

The active target was started explicitly; LSPosed scope was not changed and no
configuration or persistent properties were edited.

This is the living tracker for the Modern viewport/runtime investigation.

## 2026-10-20 Compat mode requires target app scope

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

## 2026-10-20 Modern system_server per-user gate feasibility experiment

Status: historical probe only. The temporary gate implementation and its
experiment-only tests were removed after confirming per-user UI ownership. The
system_server target-UID/user identity route and user-specific property fallback
remain active; there is no current user-facing or runtime `user_gate` control.

Historical probe implementation:

- `UserPackageRuntimeGate` temporarily read a root-published property keyed by
  `(packageName, targetUserId)`. Explicit `0` skipped both snapshot and
  property-fallback lookup; a missing property preserved the pre-gate behavior.
- Modern `HookInstaller` enabled that optional check. Legacy was unchanged.
- The probe tested the gate's per-user selectivity. It did not establish a
  centralized configuration owner or authorize one user's UI to edit another
  user's archive.

Device experiment on `PJZ110` (`192.168.5.130:5555`):

- Installed Modern Debug APK SHA-256:
  `1015e392bc255c01b7d472fe297410163f021d57a36237376f63afd73802c751`.
- Set only user 999 Chrome gate to `0`, user 0 gate to `1`, rebooted so
  system_server loaded the new hook, and explicitly cold-started Chrome in both
  users. User 999 launched at `360x792@480dpi`; user 0 remained at
  `288x634@600dpi` (`sw288dp`).
- Reversed gates: user 0 `0`, user 999 `1`. User 0 launched at
  `360x792@480dpi`; user 999 returned to `sw576dp` (`576x1267@300dpi`).
- Existing archives remained unchanged: user 0 Chrome stays at
  `relative_scale:80000`, user 999 at `relative_scale:160000`. Existing
  viewport properties also remained unchanged.
- Both gate properties were restored to explicit `1` (allowed) after the
  experiment. Android `setprop` does not remove a persistent property by setting
  an empty value. No archive edits were made. The probe proved only that the
  temporary runtime gate could suppress one target user without changing saved
  config; DPIS no longer reads these gate properties.

The 2026-10-20 user/package gate experiment remains runtime-selection evidence,
not a cross-user UI implementation plan. A primary-space editor for another
user's archive is out of the current product scope; reconsider it only through
a separate product decision and a verified LSPosed scope/persistence design.

## Living Document Rules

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

## 2026-10-15 WeChat Relative Ownership Adjustment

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

Pack `dpis-diagnostic-com.tencent.mm-20261015-095005-202` is viewport `150%` /
auto with no saved WeChat DPI. The main process skipped every
`Resources.getConfiguration` with `system_server_owns_relative_viewport`.
`:push` and the appbrand processes still rewrote `360dp -> 540dp`. The same
physical pixels fit both widths, so a pixel match was treating the source
width as already published. The app process now scales a configuration that
is still at the source width. It leaves a configuration alone only after that
object already shows the published width and height. Pack
`20261015-100754` then showed the main process writing `540dp -> 379dp` at
density `456` because a full-display window already had the target width.
That width is kept, and the density becomes the one that fits `1080x2376`.
A shorter window keeps the density it already has. Width mode is visible
because the launch configuration is already the target width. Relative scale
above 100% was dropped when that same full-screen launch configuration was
classified as a window, so the process still started at the physical width.
A full-screen window now keeps the relative result at launch. A smaller
window still does not publish a new baseline. Pack `20261015-113519` then
showed the main process already at `540dp`, with density still `456` until a
later write, and `createResourcesForActivity` skipped as an empty
configuration. That empty activity configuration now receives the published
viewport from virtual-display state or, when that state is absent, from the
published marker. Other empty resource creation does not. Pack
`20261015-114920` still skipped the activity create because
`virtualDisplayState=none` while the marker already reported `540dp`. Pack
`20261015-194315` filled that empty activity configuration
`0 -> 540dp` at density `320`. The main process still read an existing
`540dp` configuration whose density was `456` until the later rewrite,
`Display.getMetrics` stayed skipped as `system_server_owns_relative_viewport`,
and the window stayed `1080x2376` with `virtualDisplayState=none`. A
configuration that already has the published width and height now receives
the published density, and that result is kept as the process virtual
display. It is not scaled again.

## Current Question

How does the Modern APK route viewport and font runtime changes through
libxposed, and how do we keep future Legacy experiments from accidentally
changing Modern behavior?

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

## 102 Coexistence Plan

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

## Preference Boundary (LSPosed 2.3)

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

## Route Map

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

## Feedback Diagnostic Runtime Timeline

Status: active first pass.

Feedback diagnostic sessions now merge three best-effort runtime sources into
`diagnostic.txt`:

- UI-process `DpisLog` mirror while the session is active.
- LSPosed log lines parsed inside the diagnostic time window. Raw LSPosed
  evidence remains in `lsposed-log.txt`; `diagnostic.txt` only receives
  structured `source=lsposed-log` events.
- An experimental append-only runtime transport using a root-prepared marker and
  event file under `/data/local/tmp/dpis-feedback-diagnostic`. Hook processes
  try to append centralized `DpisLog` events when the marker is readable. Android
  sandbox or SELinux failures are silent at runtime and exported as
  `source=runtime-transport` notes.

The collector is scoped to the requested package and classifies centralized log
messages into config, viewport, font, typeface, route, skipped,
unexpected-route, and repeated-write events. This remains a first-pass
diagnostic aid and does not add new per-hook behavior.

Runtime hotpath fallback now emits `DPIS_DIAG_HOTPATH` only while a diagnostic
marker is active. First covered font field-rewrite points are TextAppearance,
TextView `setTextSize` SP/absolute rewrites, TextView current-px attach/setText
reinforcement, TextView span rewrite, Paint/TextPaint fallback, Android WebView
textZoom, and X5 WebView textZoom. These events are intended to prove callback
and mutation timing; they are not a user-visible summary layer.

As of 2026-06-24, `ForceTextSizeHookInstaller` also emits LSPosed bridge-window
evidence for API 102-friendly field-rewrite hooks. Runtime diagnostics can now
look for `DPIS_FONT ForceTextSize hook ready` plus first-hit
`... override applied` bridge lines to distinguish install success from actual
rewrite callbacks.

The performance-evidence refactor is active on the diagnostic-performance
branch. Hot-path route counters and latency samples are owned by the injected
target process, not the DPIS UI process. While the diagnostic marker is active,
the target process publishes bounded aggregate snapshots through the existing
runtime transport; the exporter groups them by process and pid before falling
back to any UI-process-only snapshot. This is the first cross-process evidence
boundary. Perfetto lifecycle capture and transport completeness reporting remain
the next implementation stages.

As of 2026-08-13, diagnostic ZIPs also include `timeline.tsv` and
`module-effects.tsv`. `module-effects.tsv` emits a `source=diagnostic-plan`
zero row when a selected route, such as `viewport_auto`, has no observed route
effect in the session window. This is an explicit evidence gap, not proof that
the route executed or mutated runtime state.

As of 2026-09-21, that filler consults structured hot-path events as well as
ProcessPerformance aggregates. WeChat DPI mutations are `route=wechat_dpi`
runtime events and never appear as aggregate route names; a font aggregate
plus `wechat_dpi` `mutation_applied` must not emit
`selected but no WeChat DPI route effect observed`. The same date,
`textview_current_px_fallback` applied/kept/reinforce details include `in=`
and `out=` so a pack can be read without a current-px false gap. Use
`tools/analyze_diagnostic_pack.py` on an exported ZIP to compare last
aggregates, WeChat filler contradiction, current-px `in=`/`out=`, and
value-space second-order candidates. A candidate is not a double-scale bug:
same-object already-scaled Paint must not re-multiply, but an independent
later size still must.

As of 2026-08-14, Modern `system_server` viewport mutations and selected skip
outcomes publish target-package-scoped `runtime-transport` evidence. Emission
shares the existing `HookLogGate`, so diagnostic collection adds no
second high-frequency callback stream. A transport event with
`route=system_server` and `stage=mutation_applied` proves the gated mutation
log was emitted; `stage=skipped` records bounded marker, relayout, and
display-manager skip reasons. Missing transport remains an evidence gap rather
than proof that a system-side mutation did not happen.

As of 2026-08-14, high-frequency runtime evidence no longer performs file
append or LSPosed bridge logging on the hook callback thread. Runtime transport
uses a bounded process-local queue and short batched writes; the DPIS-side stop
path flushes its own pending writes before reading the event file. Hotpath
bridge lines use a bounded asynchronous dispatcher, while low-frequency session
and aggregate lines remain direct. A full queue is a transport completeness
gap and must not be interpreted as a missing callback or mutation.

As of 2026-08-15, compat field-rewrite setters use a shared synchronous
`FontMutationScheduler` decision boundary. Paint/TextPaint fallback and
TextView `setTextSize` retain an already-target-sized object when the same
recorded base size is submitted again, avoiding a redundant native setter and
the TextView old-size-then-target double write. External drift, factor changes,
and new base sizes still enter normal arbitration. This is a hot-path mutation
deduplication rule, not asynchronous font application; the setter remains
synchronous so layout observes the target immediately.

The `kept` outcome is now published as a separate target-process performance
counter and timeline stage. It must not be folded into `skipped`: `kept` means
DPIS intentionally preserved the current target and did not call the native
setter, while `skipped` means the route was observed and allowed to continue.

As of 2026-09-21, that scheduler also owns an in-flight mutation stack and
`PASS_THROUGH` for nested Paint/TextPaint writes whose incoming size already
equals the TextView apply target. Recognition is identity-bound: Paint 4-slot
provenance, the same `TextView` paint object, then the layout-stack stronger
owner. A process-global `(px, factor)` table is not a rewrite gate. An
independent later `28.2` that is not this object's applied slot still
rewrites. Nested pass-through counts as `kept` (`calls++`, `applied` unchanged)
and does not emit a second `applied` timeline event. The live `Paint.setTextSize`
hook remains `PaintTextSizeHookInstaller` only. Regression signature:
`28.2 -> 26.508` on an already-scaled same-object or layout-owned write.

As of 2026-10-10, a relative-scale system-mode app stuttered on 2.3.1 and was
smooth on 2.3.0. Hook body time is not the difference: `getDisplayMetrics`
stays near 1 µs. The route difference is `resources_manager_config_override`.
2.3.0 skipped it with `system_server_owns_relative_viewport`. 2.3.1 applied
the still-physical display configuration, including during
`createBaseTokenResources`. A later capture with the Display supplement absent
still applied that configuration and still kept the main thread busy.
Fullscreen configuration, including a still-physical one, stays with
system_server. Resource creation, `ResourcesImpl.updateConfiguration`, and
`Resources.getConfiguration` do not rewrite it. A smaller window, and a display
result copied onto that window, stay in the app process so the window keeps its
own height. Display metrics keep the physical height when a cached target is
shorter than the Surface the callback already reported.
A later feed trace showed the same boundary. `ResourcesImpl.updateConfiguration`
applied a one-percent fullscreen change before a long run of main-thread
traversal, inflation, and layout. Any applied fullscreen change, including a
very small one, sent the scrolling list down that creation path. That
app-process write now stays deferred with resource creation.
Display and WindowMetrics supplements stay installed for system mode.
The same capture showed a same-orientation active window whose display-sized
metrics were replaced by a shorter cached height, which stretched image edges.
Resources display reads now keep the physical display pixels whenever a window
episode is active, even when the window and display have the same aspect ratio.
The classification also compares the callback's physical size with the active
window bounds before trusting cached virtual-display pixels, so stale target
pixels cannot turn a full display callback into a window-sized image surface.

## Full Tree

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
  |           |     multi-entry system-side lifecycle maintenance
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

## Mode Tree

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

## Font Mode Tree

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

## WeChat Route Notes

Detailed app-specific runtime evidence lives in
`docs/private/wechat-dpi-runtime-notes.md`.

- 2026-06-22 active: WeChat independent DPI participates in feedback
  diagnostics as `route=wechat_dpi` for WeChat targets. A saved WeChat DPI config
  makes callback and mutation evidence expected; without that config, callback
  or mutation hits are unexpected route activity. The modern route emits
  structured diagnostic evidence for package-ready, application-attach retry,
  DisplayMetrics hook, and bottom-tab icon hook stages so diagnostic packages
  can distinguish hook ready, callback, applied mutation, and skipped locator
  paths. Package-loaded and broad module-loaded class-loader probes remain
  removed after user reports of crashes/jank in newer builds, but a narrower
  application-attach retry was restored after 8.0.74 validation proved WeChat
  can move the live density-manager class to Tinker `DelegateLastClassLoader`.
- 2026-06-22 debug-only crash triage: modern debug builds temporarily ran a
  WeChat bisection route for user crash isolation. For 8.0.74 / versionCode
  3120, the confirmed stable independent route keeps static DisplayMetrics
  getters `j65.f#d` and `j65.f#e`, keeps the narrow
  `Application.attach(Context)` classloader retry, and keeps bottom-tab icon
  compensation on. The older static-table target-field / mutator roles
  `g/k/l` remain only as commented historical reference and are not active.
- 2026-06-23 active: feedback diagnostics for the 8.0.74 route now also emit
  the selected route plan (`versionCode`, locator source, `d/e` metrics
  targets, bottom-tab enabled state, and retired `g/k/l` status), the
  `Application.attach(Context)` retry install result, the first callback method
  short name, and the applied method short name. These details stay on the
  feedback-diagnostic hot path only; they do not widen normal always-on probes.
- 2026-08-17 active: unknown WeChat versions defer APK-wide DexKit discovery
  from `package_ready` to the existing `Application.attach(Context)` retry.
  This preserves the static-table fast path for known versions while avoiding
  two synchronous scans during cold start. Bottom-tab icon compensation remains
  a separate structural `TabIconView` route and must not be gated on either a
  static version-table match or a density-manager locator result; WeChat 8.0.76
  exposed that accidental migration gate when DPI still worked but tab icons did
  not receive compensation. Diagnostic exports now summarize the independent
  `displaymetrics` and `bottom_tab_icon` milestones as applied, skipped with a
  reason, hook-ready without a callback, or no evidence. Bottom-tab setup also
  publishes class resolution, init-signature, and scale-field failures as
  low-frequency structured events, so a user diagnostic identifies the failed
  boundary without adding logging work to its draw-time callback.
- 2026-08-17 diagnostic contract: every WeChat hot-path record carries the
  semantic `routeName` (`displaymetrics` or `bottom_tab_icon`) in both the
  UI-memory event and the runtime-transport JSON line. Export aggregation keeps
  legacy message-only route markers readable, but no longer depends on the
  asynchronous LSPosed bridge. `deferred` means an intentional lifecycle
  deferral (normally package-ready before the application class loader is
  available), not a failed installation. `skipped` is terminal for that attempt.
  When events disagree, `mutation_applied` wins over callback, hook-ready,
  skipped, and deferred evidence; hook-ready without a callback is reported as a
  coverage gap rather than a mutation failure.
- 2026-08-17 long-idle recovery: independent WeChat DPI also observes the
  framework `ResourcesImpl.updateConfiguration` boundary and Activity resume.
  When a running process receives a new `DisplayMetrics` baseline, the route
  reasserts only the configured independent DPI and leaves `Configuration`
  untouched, avoiding a system-framework route or a relaunch-triggering config
  write. State changes are written as sparse `DPIS_WECHAT_DPI_HISTORY` records
  to the persistent LSPosed module log. Feedback export retains only this
  package-scoped history from the preceding 48 hours, so a diagnostic started
  after an overnight drift can still show the observed DPI, target DPI, and
  whether reapplication succeeded.
- 2026-06-17 superseded: WeChat independent DPI route tested a module-loaded
  `ClassLoader.loadClass(String, boolean)` probe in the WeChat main process and
  an `Application.attach(Context)` retry from the runtime `Context` classloader.
  The broad `ClassLoader.loadClass` probe was removed on 2026-06-22 as the
  highest-risk startup-time expansion. The `Application.attach(Context)` retry
  was later restored as a narrow WeChat-only classloader retry after 8.0.74
  validation showed the live density-manager class can come from Tinker
  `DelegateLastClassLoader`.
- 2026-09-02 active: WeChat 8.0.77 / versionCode 3160 retains the
  `TabIconView#a(int,int,int,boolean)` shape and default `p=1.1666666`, but
  after independent DPI 380 is applied it creates `d/e/f` bitmaps at 83x83
  before the eventual `TabIconView` has a 67x67 layout. The old pre-init `p`
  rewrite was disproven as the cause because disabling it left the same crop.
  The bottom-tab route therefore uses a version-independent structural rule:
  after the matched init method, it posts until the View has a positive layout,
  then retries for a bounded number of animation frames until layout is ready,
  replacing only oversized Bitmap/Rect state with bitmaps scaled to the
  measured square edge and invalidating the view. The output correction is
  version-independent; the legacy pre-init scale supplement remains owned by
  the existing validated route metadata. Both paths preserve the
  DisplayMetrics route.
- 2026-06-17 superseded: WeChat bottom-tab icon compensation was scoped to
  `com.tencent.mm.ui.TabIconView`, not to a WeChat version range. The route
  hooked the 4-argument bottom-tab icon init method when that
  structure exists and writes the non-static float scale field using
  `dpi * 1.1666666 / 400`, matching the upstream behavior while keeping chat,
  article, and other DPI effects owned by the density-manager route. The write
  intentionally happens before the matched init method, following the upstream
  route where the init path consumes the prepared scale.
- 2026-06-17 rejected: WeChat module-loaded
  `BaseDexClassLoader.findClass(String)` probe. It installed successfully but
  did not produce a density-manager class hit during validation. The route is
  too broad for production or continued diagnosis.
- 2026-06-17 active: WeChat target-field setter hook now proceeds exactly once.
  Reason: the previous interceptor called `chain.proceed()` before checking the
  setter/getter branches, which could write the original value and then write
  the configured value again.

## 101 / 100 Boundary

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

## Experiment Ledger

Keep every trial here. Do not delete failed attempts. Mark them as inactive or
superseded.

| Date       | Route                             | Change                                                                                                                                                                                                                            | Status                                  | Evidence                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  | Notes                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
|------------|-----------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 2026-10-15 | WeChat DPI                        | WeChat getters install only for a saved WeChat DPI. Viewport width and font scale stay on the generic routes. Published width keeps that density on generic metrics.                                                                | active / shared                         | Pack `20261015-092844`: viewport 150% auto, no WeChat DPI. `wechat_dpi` skipped. Generic metrics wrote 456→320 then viewport-target wrote 320→456.                                                                                                                          | Do not feed viewport or font results into the WeChat route.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| 2026-10-01 | WeChat DPI                        | WeChat density returns an independent metrics copy and no longer writes Resources metrics                                                                                                                                         | active / shared                         | Pack `20261001-005830-2` showed Resources reads rewriting WeChat `480` back to viewport `362`. Recovery on `ResourcesImpl.updateConfiguration` and activity resume was that write                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         | Viewport remains the owner of window metrics. Font stays on text setters                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| 2026-10-01 | WeChat DPI                        | Add static route for WeChat 8.0.78 / versionCode 3180 on `le5.f` getters `d` and `e`                                                                                                                                              | active / shared, device class confirmed | Pack `20261001-005830-2` installed 2 DexKit hooks and applied `le5.f#e`. The Tinker class has exactly two no-arg DisplayMetrics methods, `d` and `e`. Bottom-tab scale stays off                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | Package-ready can install this version without the APK-wide scan. Mutator `l` and target-field `g`/`k` stay out                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| 2026-10-01 | shared app-process font           | SP field rewrite does not multiply when the view's scaledDensity already carries the target font factor                                                                                                                           | active / device confirmed               | Xiaohongshu 130% pack `20261001-003852-2`: `textview_sp_rewrite` skipped 121, including `scaled_density_at_target` at density 2.5625, scaledDensity 3.33125, px 46.6375. The previous `46.64 → 60.63` pair is gone. Remaining SP applies are system 125% conversions times 1.3, such as 44.84375 → 58.29687                                                                                                                                                                                                                                                                                                                                                               | Absolute `35.875 → 46.6375` still scales once. A system 1.25 ratio is not treated as the 1.30 target                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| 2026-06-01 | system                            | `launch-activity-item` system route restored in 101 work                                                                                                                                                                          | active baseline                         | commit history contains launch route restoration                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | Keep separate from legacy experiments                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| 2026-06-01 | shared app-process                | ResourcesKey empty override fill                                                                                                                                                                                                  | active / shared                         | unit test covers empty override fill                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      | Shared path; check 101 tests when changing                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| 2026-06-04 | WeChat target-field               | Keep app-specific route alongside generic hooks and add the required write-side companion route for versions that need it                                                                                                         | superseded                              | Detailed version-specific evidence lives in `docs/private/wechat-target-field.md`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         | Replaced by the WeChat DisplayMetrics DPI route; do not reintroduce target-field hooks without fresh evidence                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| 2026-06-04 | WeChat 8.0.71 target-field        | Replace stale constructor-field route with the verified getter/setter route shape                                                                                                                                                 | superseded                              | Detailed evidence lives in `docs/private/wechat-target-field.md`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | Kept as locator history only                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| 2026-06-07 | font system emulation             | Add `system_server_font` as an explicit internal domain for `Configuration.fontScale`                                                                                                                                             | active / superseded fallback            | Douyin and Bilibili repros stopped flickering when only system_server font mutation was skipped; app-process font domains still scaled text                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               | Kept as planner/runtime diagnostic state, not a compat custom-chain switch                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| 2026-06-07 | font system emulation             | Route `FONT_SCALE` through field-level system_server scheduling and allow it only at `launch-activity-item`                                                                                                                       | active                                  | Unit policy tests cover viewport multi-entry scheduling and font launch-only scheduling                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   | Avoids later config-dispatch writes that can surface as `CONFIG_FONT_SCALE` relaunches                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| 2026-06-07 | font system emulation             | Make modern system_server package selection field-aware per entry                                                                                                                                                                 | active                                  | Unit policy tests cover font-only launch selection and non-launch skip                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    | Keeps font-only packages out of non-launch hot paths while preserving viewport multi-entry scheduling                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| 2026-06-07 | shared app-process viewport       | Preserve small-window geometry for relative-scale app-process borrow targets while applying target density through ResourcesImpl / ResourcesRead metrics                                                                          | active                                  | Quetta small-window route isolation showed disabling ResourcesImpl stops flicker but loses Chromium scaling; focused unit tests cover window density compensation                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         | Keeps DPIS unified scheduling active without publishing app-process borrow targets or forcing small-window Configuration width/height to the display target                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| 2026-06-08 | WeChat DPI                        | Replace the old target-field route with the WeKit-style DisplayMetrics post-processing route as the official WeChat independent path                                                                                              | active / adjusted                       | Runtime check confirmed property publication, hook installation, and mutation callback on `q35.f` for 8.0.71; later 8.0.74 validation required restoring version-scoped target-field/mutator roles and bottom-tab support through the static method table                                                                                                                                                                                                                                                                                                                                                                                                                 | DPIS primarily mutates returned `DisplayMetrics`; selected versions may also enable table-owned target-field, mutator, and bottom-tab supplements                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| 2026-06-09 | WeChat DPI                        | Move method discovery to a shared WeKit-style DexKit locator with a static version table                                                                                                                                          | active / adjusted                       | Unit/source tests cover the DexKit rule, static ownership, and shared runtime mutation formula                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            | Locator matches the `MMDensityManager` / `screenResolution_target_field` signature and logs whether `dexkit` or `static-route` installed hooks                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| 2026-06-09 | WeChat DPI                        | Add extracted-native-library fallback for DexKit inside the LSPosed module classloader                                                                                                                                            | active                                  | Real-device WeChat 8.0.74 / versionCode 3120 showed `System.loadLibrary("dexkit")` failed in `LspModuleClassLoader`; after fallback, logs reached `hook ready`, `callback hit`, and `applied` on `j65.f#e`, and visual effect was confirmed without uninstalling DPIS                                                                                                                                                                                                                                                                                                                                                                                                     | Keep this as a module-loading fix, not a config-reset workaround; 3120 / `j65.f` is also in the static fallback table                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| 2026-06-15 | shared app-process font           | Add an event-gated `resources_font` scheduler for Resources read-path font conflicts                                                                                                                                              | active / shared                         | Bilibili `resources_font`-only repro showed `Configuration.fontScale` alternating between base and target while `getDisplayMetrics` recomputed `scaledDensity`; after the event gate, `scaledDensity=3.0` and `1.4 -> 1.0` disappeared, and read metrics logging dropped sharply after idempotent writes. TapTap system-font repro later showed no config churn after disabling read-side configuration writes, but `getDisplayMetrics` could still downgrade target metrics from `4.2` to `3.9` when the system config stayed at `1.3`                                                                                                                                   | Read-conflict target suppression outranks Compose base suppression; non-Compose observations must not clear an established read-conflict target state. Compat `resources_font` uses `ResourcesImpl` as a low-frequency metrics seed plus `ResourcesRead` fallback; when `ResourcesRead` is installed only for font it skips viewport target resolution and `VirtualDisplayState` reuse while keeping metrics density synchronized with configuration; system font emulation does not let `ResourcesRead(getConfiguration)` force target `fontScale` on every read, but `ResourcesRead(getDisplayMetrics)` may fill `scaledDensity` from the target factor so read-side metrics do not downgrade an already-targeted font scale; Compose diagnostics can detach after the read-conflict target event is established; `ResourcesManager` write-side hooks remain for viewport and system font emulation |
| 2026-06-17 | WeChat DPI                        | Prefer verified static routes before DexKit discovery for known WeChat versions                                                                                                                                                   | active                                  | Runtime validation showed the static route installs earlier than DexKit discovery and avoids missing early one-shot metrics reads                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         | Static route keeps known versions on the shortest install path; DexKit remains the automatic adaptation path for unknown versions                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| 2026-06-17 | WeChat DPI                        | Test density-manager constructor and static `DisplayMetrics` cache correction                                                                                                                                                     | rejected                                | Decompilation and runtime validation did not prove a stable cache mutation point                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | Do not keep constructor/cache retry as production behavior without mutation evidence                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| 2026-06-17 | WeChat DPI                        | Expand the independent route from getter-only hooks to the `Configuration + DisplayMetrics` mutator inside `MMDensityManager`                                                                                                     | superseded / narrowed                   | Full-dex analysis showed WeChat resources can forward configuration updates into the same density-manager class while constructor/cache probes produced no mutation evidence                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              | Broad locator-driven expansion was removed 2026-06-22 after crash/jank reports; exact mutator or target-field roles may only return as verified static-table entries for a specific version                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| 2026-06-17 | WeChat DPI                        | Move the independent route's first install attempt to package-loaded                                                                                                                                                              | superseded                              | Runtime validation showed package-loaded is useful for timing but not sufficient by itself                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | Package-loaded and module-loaded class probes remain removed; package-ready is the main app-specific entry, with only a narrow `Application.attach(Context)` retry for WeChat runtime classloader recovery                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| 2026-06-22 | WeChat DPI                        | Remove high-risk new route expansion, then reintroduce only the runtime pieces proven necessary on 8.0.74                                                                                                                         | active / adjusted                       | User reports indicated newer builds could crash/jank while v1.12.3 behavior was best; later device validation showed 8.0.74 needs `package-ready` plus `Application.attach` retry to reach Tinker `DelegateLastClassLoader`, and versionCode 3120 uses static method roles `d/e/g/k/l` with bottom-tab enabled                                                                                                                                                                                                                                                                                                                                                            | Keep static route preferred for known versions, DexKit as fallback for unknown versions, and express version-specific extras through the static table instead of broad route expansion                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| 2026-06-18 | modern system_server              | Move the first system_server installer attempt to libxposed's `onSystemServerStarting` callback                                                                                                                                   | active                                  | LSPosed_20260617_235835 showed preconfigured unrestricted apps launching at boot before DPIS UI, while the system process had only `module-loaded app hook install skipped system process` and no system_server hook/callback evidence                                                                                                                                                                                                                                                                                                                                                                                                                                    | `onPackageReady` remains a de-duplicated fallback; this is a lifecycle timing fix, not an app-specific package recommendation                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| 2026-06-26 | Chrome WebAPK owner routing       | Let Chrome app-process hot paths resolve configured `org.chromium.webapk.*` owners from WebAPK carrier evidence                                                                                                                   | active / Chromium Java boundary proven  | Unit tests cover owner extraction from `org.chromium.chrome.browser.webapk_package_name`, `webapp://webapk-...`, config fallback from `com.android.chrome` to the configured WebAPK owner, hot-entry gating, ordinary Chrome activity rejection, debug-gated Chrome package-ready Chromium probe installation, and low-frequency owner handoff logging. Device validation with Chrome 80% and GitHub WebAPK 150% showed early Chrome Resources writes at 80%, then WebAPK owner handoff to 150%; `WindowAndroid.<init>` sees `widthDp=540,densityDpi=320` after owner sync when `debug.dpis.webapk.chromium_probe_package=com.android.chrome` enables the temporary probe | This is not a Chrome global alias. Default logs keep owner handoff and resource-sync state changes only; detailed Chromium Java viewport probe logs are explicit debug evidence, not normal Xposed log output. Android Resources and Chromium Java `WindowAndroid` now prove owner scaling, but DPIS still should not claim final web-content scale until Chromium native/renderer device-scale behavior is proven                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| 2026-06-28 | modern generic app-process        | Reintroduce `onPackageLoaded` only for generic app-process early install                                                                                                                                                          | active                                  | User follow-up isolated the remaining concern to apps that may read runtime state before `package-ready`, while prior WeChat investigation had already shown package-loaded is not sufficient as an app-specific classloader route                                                                                                                                                                                                                                                                                                                                                                                                                                        | This does not restore the removed WeChat package-loaded route. It is a generic early-install supplement before `package-ready`, with system_server and app-specific routes still owned by their later/narrower entries. libxposed API 101 `PackageLoadedParam` has no process-name accessor, so the entry uses the already-recorded module-loaded process name and falls back to runtime process-name resolution when needed                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| 2026-06-28 | modern app-process policy         | Treat hooked modern app processes as scope-proven runtime and stop downgrading route planning on missing `XposedService`                                                                                                          | active                                  | LSPosed_20260627_152714 `full.log` showed target app processes logging `system hook resolve: desired=true, serviceAvailable=false, scopeSelected=false, effective=false` immediately before `package ready`, while the user reported WeChat, Google, and Telegram all failing after boot                                                                                                                                                                                                                                                                                                                                                                                  | Keep `SystemScopeCoordinator.resolveSystemHookEffectiveEnabled(...)` for UI/effective-state observation and non-hooked contexts. Inside already-hooked runtime processes, use stored policy directly because `XposedService` availability is not a reliable capability signal there                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| 2026-09-04 | affected app app-process viewport | Reject incomplete display configurations for viewport mutation, preserve eligible font-only updates, reject non-positive font-scale writes, and derive Display fallbacks from valid physical metrics when no shared record exists | active / device validation pending      | Affected-app diagnostic showed `ResourcesImpl` / `ResourcesRead` writes against zero-valued display fields and skipped `Display` overrides with `no_package_scoped_override`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              | Shared app-process behavior; validate on both Modern and Legacy before calling the startup stall resolved                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| 2026-09-30 | shared app-process viewport       | Resolve-path reuse uses the same returned-metrics and generation comparison as the hook hit                                                                                                                                       | active / shared                         | The 19-field configuration stamp could not hit after the hook had already missed, and still read the font store before comparing                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | Font, viewport, and virtual-display writes already bump the generation. Legacy `applyMetricsOverride` uses the same comparison                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| 2026-09-30 | shared app-process viewport       | Record reused display-metrics skips after the timed interval, every 50 hits                                                                                                                                                       | active / device validation pending      | After the generation hit, Xiaohongshu `p50Us` fell below 1 while `p95Us` stayed about 32 because the hit path still sampled inside the timer                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              | The hit path now increments a counter and emits one skipped event per 50 hits after duration is captured. It does not lock or build a skip string on the hit                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| 2026-09-29 | shared app-process viewport       | Reuse an unchanged `Resources.getDisplayMetrics` read for one second before font observation and viewport resolution                                                                                                              | active / device validation pending      | Xiaohongshu 9.47.1 before `p50Us=10`; after the first reuse `p50Us=9` because the hit still read configuration and the font store                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         | A hit now compares only returned density, pixel size, and a generation. `updateConfiguration`, preference commits, and virtual-display replacement bump that generation. Cross-process property changes still apply within one second                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| 2026-09-29 | shared app-process viewport       | Reuse an unchanged `Resources.getDisplayMetrics` read for one second before font observation and viewport resolution                                                                                                              | superseded                              | Xiaohongshu 9.47.1 diagnostic `calls=83488` in 31.4s, `sampleStride=50`, `p50Us=10`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       | First reuse still read configuration on every hit. Superseded by the generation hit on the same date                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |

2026-10-01 viewport finding: relative-scale compat resolution now keeps the first process baseline, applies that baseline before the app-process borrow branch, does not cache relative results across virtual-display publication, and app-process `Resources.getSystem()` explicitly skips app viewport overrides. Display callbacks reuse the current physical-size result instead of deriving from transformed density. This prevents a second ratio pass such as `360->432` followed by `432->518`; focused regression coverage was added.
2026-10-01 viewport ownership boundary: app-process configuration, ResourcesManagerKey, and DisplayMetrics supplements defer only when the effective viewport mode resolves to `system` for a relative target and system hooks are enabled. Explicit `compat` and WebAPK owner routes remain app-owned. Each defer now emits `system_server_owns_relative_viewport` evidence for diagnostic packages.
2026-10-05 viewport ownership boundary: a system-owned relative read defers only when that
configuration or display density already carries the published result. A still-physical display
configuration is written once to the same dp and density. This stops a title and the first list row
from using 480 dpi configuration against 369 dpi metrics, as in Moshi 3.15.2 at 130%. A
configuration that already matches the result is still not multiplied again.
2026-10-05 display metrics: system-owned viewport still installs app-process `Display.getMetrics` /
`getRealMetrics` hooks. React Native measures text with Resources `scaledDensity` and draws it with
the density copied from `getRealMetrics`. Leaving that call at the physical 480 dpi clips the last
glyphs when Resources are already 369 dpi. Window-bounds replacement stays with system_server.
`getRealMetrics` stays on the display pixels so a small window does not replace the 130% screen
metrics. `getMetrics` keeps a real window's own pixels and the same density. A metrics object whose
dpi already matches is still rewritten when its density, scaledDensity, or pixel size does not.
2026-10-05 window aspect: a relative configuration whose long-to-short ratio differs from the
published display result by more than 0.15 is a window on ResourcesImpl as well as ResourcesManager.
ResourcesImpl does not publish that configuration as the display, so a later `getRealMetrics` keeps
the portrait display pixels. A callback whose pixels match the stored display reuses the remembered
window only when the two share an orientation. Moshi pack 19(1) published 640×360 as display pixels
1921×1081, then scaled the next landscape window with the portrait window 1080×1920. Pack 19(2)
never received that configuration.
2026-10-05 copied display result: system mode still records `WindowMetrics.getBounds` in the app
process and does not replace the rect. When that window's shape differs from a configuration that
already carries the full display result, the app process rewrites the configuration to the window
height at the display density. At 120%, a 1080x1920 window under a copied 432x950 result becomes
432x768 at density 400, and the stored display stays 1080x2376. Moshi pack 2031 left the 150% small
window on the full 540x1188 result because the copy was treated as system-owned and no window bounds
were recorded. Pack 2030 width mode already rewrote each window from its own incoming size.
2026-10-05 display evidence: a Display metrics mutation that happens before the diagnostic bridge
can deliver is kept and written once after the bridge sink and capture are both ready. The line
keeps `densityDpi` before and after, marked `delivery=retained-until-bridge`. The performance
counter is not incremented a second time.
2026-10-05 Chrome tab-grid limit: relative scale leaves the physical width observable
beside the published result, and Chrome's page snapshot animates with the physical
width while the toolbar and tab card use the published width. At 120% on
1080x2376, Chrome 154 kept bounds at 1080x2376 across repeated tab-button clicks
while the page preview sat inside the card and the fullscreen page. Width mode
does not do this, because the app process keeps one absolute width. The animation
never changes Configuration or WindowMetrics, so the shared viewport hooks cannot
see those frames. A Chrome-only snapshot route was not added.

## Safety Rules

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

## Update Log

- 2026-07-02: `ForceTextSizeHookInstaller` TextView `setTextSize(float)`
  hot path no longer calls `Thread.currentThread().getStackTrace()` to detect
  forwarding from the `setTextSize(int, float)` overload. The check now uses
  the existing `TEXT_VIEW_SET_TEXT_SIZE_DEPTH` ThreadLocal, which the WITH_UNIT
  hook already maintains around its `chain.proceed()`. `depth > 0` is
  semantically equivalent to seeing >= 2 `TextView#setTextSize` frames on the
  stack (the former `isForwardedFromSetTextSizeWithUnit()` definition), so the
  float-hook fast path on AOSP (where `setTextSize(float)` is always the
  outermost call, depth == 0) drops a full per-call stack snapshot allocation.
  The OEM ROM reverse-delegation case (`setTextSize(int,float) ->
  setTextSize(float)`) is still skipped correctly because the WITH_UNIT hook
  has already incremented depth before the nested float call enters. The
  standalone `isForwardedFromSetTextSizeWithUnit()` method was removed;
  `isInsideTextViewSetTextSize()` (depth > 0) is now the single shared guard
  for both the float hook and the Paint fallback `paintFallbackContext()`
  short-circuit.

- 2026-07-02: `FontDebugStatsReporter` hot-path entry points gated so the
  per-event String allocation is skipped when diagnostics logging is off, and
  the application `Context` is now resolved once and cached. The
  `text-size-unit` call site (the only chain key built with a runtime
  concatenation, `"text-size-unit-" + unit`) now calls
  `FontDebugStatsReporter.recordUnit(int, String, Context)`, which only builds
  the chain string after the `DpisLog.isLoggingEnabled()` gate. The remaining
  call sites pass literal chain keys, so their argument evaluation is already
  allocation-free. `resolveContext(Context)` caches the process-wide
  application `Context` in a `volatile` field after the first successful
  resolution, so subsequent `record()` calls skip `getApplicationContext()`
  (and the `ActivityThread.currentApplication()` reflection fallback). Only
  `Application` instances are cached; a per-call Activity context is never
  retained, avoiding cross-process-lifetime leaks. This addresses issue #54
  item 4's "debug stats on the hot path" concern for the logging-off production
  path; the lock-contention / snapshot-build cost under high-density logging
  is deferred to a later pass.

- 2026-07-03: `ForceTextSizeHookInstaller` Paint/TextPaint fallback hot path
  no longer calls `Thread.currentThread().getStackTrace()` on every
  `Paint.setTextSize` / `TextPaint.setTextSize` invocation. The ownership
  decision (`isPaintSizeOwnedByTextLayout`, which detects span processing
  inside a text layout) is now deferred to the write gate: a provisional
  `paintFallbackContextProvisional()` (depth-based, allocation-free) is used
  first, and the expensive stack snapshot only runs when the provisional
  decision is `WRITE`, to re-check whether a stronger domain already owns the
  paint size. Behaviour is unchanged because `strongerDomainOwns=true` only
  ever makes the decision skip (never write), so a provisional skip is always
  final. The dead no-arg `isPaintSizeOwnedByTextLayout()` overload (its only
  caller was the array overload) was removed. Measured on bilibili (compat
  mode, feed scroll, simpleperf): this workload is write-dominated so the
  deferral did not reduce the residual `getStackTrace` sample rate here
  (~0.03% of process CPU is the Paint ownership scan; the remaining ~0.18% of
  `Throwable.nativeGetStackTrace` cost is the app's own stack inspection, not
  DPIS). The deferral benefits skip-dominated workloads where most
  `Paint.setTextSize` calls resolve to a non-WRITE decision for other reasons.
  Fully eliminating the residual ~0.03% would require hooking hot framework
  text-layout entry methods (`StaticLayout.generate` / `Builder.build`), whose
  own per-call hook overhead is assessed to meet or exceed the saving; that
  trade is deferred as not worth the risk of a visual double-apply regression
  on spanned text.

- 2026-07-03: `runtime.resources.ResourcesReadHookInstaller` viewport override hot path
  (`Resources.getConfiguration` / `getDisplayMetrics`) optimized via two
  caches addressing issue #54 item 6. (1) `ViewportConfigurationScope` now
  caches the `Configuration.windowConfiguration` `Field` and the
  `getBounds`/`getAppBounds`/`getMaxBounds`/`getWindowingMode` `Method`
  reflection metadata at class level, eliminating per-call
  `getDeclaredMethod` + `setAccessible` lookups. Rect/int values are still
  read fresh each call. (2) `TargetViewportWidthResolver.resolve(store,
  packageName, source)` now memoizes its `ViewportTargetResolution` result in
  a single-entry 1-second TTL cache keyed by `(packageName, sourceSignature)`.
  On a cache hit the full target resolution is skipped: 4
  `SystemProperties.get` reflections (`ViewportPropertyBridge.readTargetSpec`),
  `VirtualDisplayState` synchronized lookups, and cross-process marker reads.
  The cache key uses raw int fields (widthDp/heightDp/smallestWidthDp/densityDpi)
  plus scope and origin, so a Configuration change naturally misses; the TTL
  bounds staleness if the viewport spec (a runtime property) changes in another
  process. The key includes `origin` because the resolver branches on
  `appProcessConsumerScoped()` (resources_impl / resources_read) and
  `canPublishFreshRelativeBaseline()` (excludes resources_read), so two calls
  with identical dp/density/scope but different origins yield different
  resolutions and must not reuse each other's entry. Per CONTEXT.md, viewport
  config changes take effect on restart/rebind, so 1s staleness is acceptable. Measured on bilibili (compat mode, feed scroll,
  simpleperf): `TargetViewportWidthResolver.resolve` 10.14%→3.58%,
  `applyConfigurationOverride` 9.32%→5.57%, `applyMetricsOverride`
  6.37%→2.12%, `isWindowScoped` 4.65%→0.45%, `readRectMethod` 2.71%→0.22%,
  `readTargetSpec` 6.84%→0.01%. Residual cost is the cache-key computation
  (`ViewportSourceSnapshot.sourceSignature` + `shortHash` ~6.9%); a stage-3
  pass replaced the hashed-string cache key with raw int field comparisons
  (widthDp/heightDp/smallestWidthDp/densityDpi/scope), eliminating the
  string-concat + hash on cache hits. After stage 3, measured:
  `TargetViewportWidthResolver.resolve` 10.14%→0.06%, `sourceSignature`
  3.55%→0.00%, `shortHash` 3.37%→0.00%, `applyConfigurationOverride`
  9.32%→3.91%, `applyMetricsOverride` 6.37%→0.96%. The remaining
  `applyConfigurationOverride` cost (~3.9%) is the per-call apply logic
  (derive + write to live Configuration + `observeAppProcessProbe` +
  `VirtualDisplayState.publish`) which cannot be cached because it mutates
  the caller's Configuration object; `observeAppProcessProbe` (3.19%) is
  the largest remaining residual and a candidate for a future pass.

- 2026-06-23: hot reload validation now treats LSPosed bridge logs as the
  primary evidence source. `ModuleMain` emits `hot reload begin/replay/end`
  through the libxposed log channel so a future reinstall can distinguish
  framework-level reload failure from module replay failure.
- 2026-06-24: feedback diagnostics and the in-app LSPosed log page now retain
  LSPosedService hot-reload warnings that explicitly mention DPIS. These lines
  are framework outcomes, not module-emitted hook evidence, and are classified
  separately as `route=hot_reload stage=skipped`.
- 2026-06-23: removed the unused Modern hook handle registry. API 102 hook
  identity is represented by `setId(...)`; API 101 compatibility remains the
  existing install-and-restart path and does not share this hot-reload surface.
- 2026-06-23: completed the first API 102 hook-id pass for app-process
  resources hooks. `ResourcesManager` fixed hooks now use stable ids, and the
  dynamic resource-creation / `createResourcesImpl` overload hooks derive ids
  from their method signatures so hot reload can replace them instead of
  stacking id-less duplicates.
- 2026-06-23: Modern runtime now plans for API 102 hot reload by keeping 101
  as the baseline route, assigning stable IDs to replaceable resource hooks,
  and treating `replaceHook()` as a possible path only for hooks that already
  have a known executable owner. This is a lifecycle addition, not a new
  viewport or font semantics route.
- 2026-06-24: shared Modern hook code now routes version-specific hook
  capabilities through explicit `101` / `102` capability helpers instead of
  hardcoding `setId(...)` directly in every installer. The external product
  name remains `modern`; the version split is an internal code capability
  boundary.
- 2026-06-24: typeface replacement joined the API 102 stable-id pass. Its
  TextView/Paint hooks now have concrete ids and first-hit bridge evidence, so
  hot-reload validation can distinguish hook install from actual typeface
  replacement without creating a separate 102-only typeface route.
- 2026-06-21: feedback diagnostic LSPosed timeline now preserves semantic
  stage ordering for same-timestamp runtime events (`begin` before
  `applied`/`skipped`, then `end`), and explicit `DPIS_VIEWPORT*` messages no
  longer fall through to the generic font classifier when they mention
  `fontScale`. Diagnostic runtime hotpath evidence now also records selected
  compat viewport/resources boundaries such as runtime marker observation,
  `ResourcesManager` config override, `ResourcesImpl` observe/override/stable
  target, and `ResourcesRead` configuration/display-metrics overrides.
- 2026-06-21: shared app-process viewport diagnostics now also emit first-hit
  plus counted-sample runtime-hotpath evidence from `runtime.display.DisplayHookInstaller` and
  `runtime.window.WindowMetricsHookInstaller`. Repeated callback evidence includes `hitCount`
  and `suppressedCount`, so rapid-scrolling repros can distinguish callback hit,
  stable-target/no-record skip, and actual display/window mutation without
  flooding LSPosed logs.
- 2026-06-21: shared diagnostic log behavior now carries
  `diagnosticLogFingerprint=diag-log-2026-06-21-counted-hotpath-v1` in the app
  hook plan and Display/WindowMetrics supplement readiness/probe evidence. Bump
  `RuntimeDiagnosticLogFingerprint.VALUE` whenever runtime diagnostic log
  semantics change.
- 2026-06-01: initial tracker created.
- 2026-06-04: WeChat target-field route no longer suppresses generic app-process
  hooks; target-field runtime property publication now mirrors volatile and
  persistent properties, and hook reads use persistent fallback.
- 2026-06-08: WeChat target-field hooks were superseded by the official WeChat
  DPI route. The app-specific route now hooks no-arg `DisplayMetrics` methods
  on the version-specific WeChat density-manager class and post-processes
  `density`, `densityDpi`, and `scaledDensity` from the configured DPI.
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
- 2026-06-17: compat/field-rewrite automatic font domains no longer include
  `resources_font`; the custom-chain font page can still enable it manually.
  System-mode `resources_font` remains an internal semantic supplement.
- 2026-06-22: Paint/TextPaint field-rewrite fallback now uses the libxposed
  argument-replacement path instead of a post-call `setTextSize` rewrite. The
  route remains an independent custom-chain domain, but observes TextView/layout
  owned writes and relies on Paint provenance before applying fallback writes.
  The Paint provenance fallback decision is resolved in one tracker pass to
  avoid repeated hotpath drift/known-applied/scale lookups for each Paint write.
  Active diagnostics include a Paint fallback caller summary so repeated Paint
  writes can be classified as self-drawn fallback evidence or as candidates for
  stronger TextView/layout ownership.
- 2026-06-07: updated the route map to show system font mode explicitly:
  `system_server_font` is launch-only for `FONT_SCALE`, while
  `activity_thread_font`, `resources_font`, and `webview_text_zoom` remain
  internal app-process semantic supplements.
- 2026-06-07: system_server package selection is now field-aware per entry.
  Font-only configs are selected for `launch-activity-item`, but skipped for
  non-launch hot paths such as `config-dispatch` and `display-manager-info`.
- 2026-06-07: relative-scale app-process borrow targets now treat small-window
  geometry as owned by the window manager. `ResourcesImpl` and
  `ResourcesRead(getDisplayMetrics)` still derive the target density locally,
  but keep the current window dp size and do not publish display baselines from
  that borrowed result. This records the Quetta/Chromium small-window finding
  without adding package-specific behavior.
- 2026-06-08: Quetta small-window validation exposed a mixed configuration
  during flexible-window transitions: `widthDp` / `heightDp` still described
  the small window while `smallestWidthDp` already matched the relative-scale
  target and `densityDpi` was still the source density. Relative-scale
  app-process consumers now treat matching local or target records as borrow
  targets, so the stable record density is reused instead of falling back to
  the source density.
- 2026-06-09: WeChat 8.0.74 / versionCode 3120 validation found that LSPosed
  exposes module native libraries through `base.apk!/lib/...`, while DPIS keeps
  legacy extracted native packaging for existing HyperOS native proxy behavior.
  The WeChat DexKit locator now falls back to loading the extracted
  `/data/app/.../lib/<abi>/libdexkit.so` path parsed from the module
  classloader. Covered evidence: `hook ready`, `callback hit`, `applied`, and
  user-confirmed visual effect after overlay install without uninstalling DPIS.
- 2026-06-09: review follow-up tightened WeChat DPI recovery behavior. Legacy
  `wekit_dpi` migration no longer overwrites an official value found through a
  mirror store, 3120 / `j65.f` is recorded as a static fallback, save failures
  no longer publish runtime properties, and recovery always clears the fixed
  WeChat property pair when no enabled WeChat DPI value exists.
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
- 2026-06-14: boot-time always-running app processes must not treat global
  runtime debug mirrors as package configuration. `RuntimePropertyConfigPreferences`
  now marks `target_packages` only when a package-level viewport, font, or
  typeface mirror is present, so `ModuleMain` can fall back to
  LSPosed remote preferences when volatile per-package properties are empty
  after reboot but before DPIS has replayed runtime mirrors.
- 2026-06-26: Chrome WebAPK final-content validation gained a minimal
  app-process owner bridge. In `com.android.chrome` only, ActivityThread launch
  records and `SameTaskWebApkActivity` lifecycle callbacks cache the
  `org.chromium.webapk.*` owner; shared Resources and Display hot paths can then
  resolve that owner's runtime-property store instead of Chrome's carrier
  values. This is explicitly not a global Chrome alias, and it does not rewrite
  system_server `ActivityRecord` configuration.
- 2026-06-26: Device validation on `192.168.5.130:5555` with Chrome configured
  to 80% and GitHub WebAPK `org.chromium.webapk.ac19cf34f94565db5_v2`
  configured to 150% showed the owner bridge first observes Chrome's 80%
  module-loaded Resources writes, then caches the WebAPK owner at
  `handleLaunchActivity` / `SameTaskWebApkActivity` and rewrites shared
  Resources paths to the WebAPK target. After resolving the owner runtime store
  with `AutoViewportRuntimeRoute.ANY_ENABLED_TARGET`, `ResourcesManager`,
  `ResourcesImpl`, `ResourcesManagerActivity`, and lifecycle resource sync all
  report `targetViewportWidthDp=540` / `densityDpi=320`. A Chrome package-ready
  Chromium Java probe also shows `org.chromium.ui.base.WindowAndroid` receives
  the `SameTaskWebApkActivity` context at `widthDp=540,densityDpi=320`. The
  remaining unproven boundary is Chromium native/renderer final page scale;
  `dumpsys activity` may still show the system-side `CurrentConfiguration` at
  `sw360dp / 480dpi` for compat mode, which is not by itself a negative signal
  for app-process Resources or Chromium Java visibility.
- 2026-06-27: WebAPK logging policy was tightened after validation. The owner
  bridge still emits low-frequency semantic evidence for owner cache, owner
  handoff, owner clear, unresolved state changes, and activity resource-sync
  value changes. The Chromium Java `WindowAndroid` / `ResourceManager` viewport
  probe is no longer installed by default; enable it only in debug builds with
  `setprop debug.dpis.webapk.chromium_probe_package com.android.chrome` when
  proving the Java-to-Chromium boundary. This keeps LSPosed/Xposed logs useful
  without making validation probes part of normal runtime noise.
- 2026-06-27: Chrome rotation behavior was corrected after side-by-side device
  validation. Explicit `system` mode does not visibly relaunch Chrome on either
  tested device, but only the browser shell UI follows the viewport target; web
  content does not. `auto` when it falls back to compat, and explicit `compat`,
  make web content follow the target but Chrome can schedule an Activity
  relaunch on rotation. A temporary Chrome/WebAPK metrics-only experiment reduced
  app-process `Configuration` writes but also made compat mode scale web content
  without scaling Chrome UI, and did not prove relaunch avoidance. The active
  behavior is therefore to keep compat applying both `Configuration` and metrics
  for Chrome/WebAPK so UI and content scale together; the relaunch risk is
  documented as a Chrome compat-route tradeoff instead of hidden by partial
  scaling.
- 2026-06-27: Device `192.168.5.130:5555` showed Chrome explicit `system`
  viewport had LSPosed `system` scope selected and the module loaded in the
  `system` process, but the Modern system_server installer did not enter through
  the normal callback path. Modern now also tries system_server installation
  from `onModuleLoaded` when the current process is `system` / `android`.
  Inside that system process, reaching the process is treated as runtime scope
  proof, because `XposedService` is UI-side and may be unavailable there; the
  stored user `system_server.hooks_enabled` switch still gates installation.
  Validation after reinstall showed `DPIS system_server hot reload replay ready:
  process=system, package=android`.
- 2026-06-27: Follow-up validation showed Chrome can theoretically work through
  the system-mode chain on Legacy (`192.168.5.131:5555`), so the Modern Chrome
  failure is not recorded as a package-level auto-to-compat exception. Broader
  testing on `192.168.5.130:5555` indicated Modern explicit `system` was not
  effective for multiple apps. The first confirmed Modern defect was an internal
  installer gate that re-read `XposedService` inside the hooked `system` process
  and therefore treated system hooks as unavailable even after the system
  process had already proven scope. The installer now uses the stored user
  switch in that runtime path and reports real installed/missing counts instead
  of an outer false-ready message. After reboot, launch-time system mode became
  effective, but shrinking into a floating window restored the platform
  configuration. Current evidence shows only `launch-activity-item` installed
  while maintenance entries such as `config-dispatch` and `display-manager-info`
  remain missing. The device `services.jar` still contains the configured
  `ActivityRecord`, `DisplayContent`, `DisplayManagerService`,
  `WindowManagerService`, and `DisplayPolicy` methods, so the likely Modern
  delta is classloader reachability: `onSystemServerStarting` exposes the
  system_server classloader, but the installer previously ignored it and
  searched only generic/module/boot loaders. The Modern entry now passes
  `SystemServerStartingParam.getClassLoader()` into the shared installer for
  method-entry resolution; module-loaded and hot-reload replay still cannot
  provide that classloader and should be treated as launch-entry-only unless a
  later complete install observes the real system_server classloader. The
  installer no longer marks the process-level install gate complete when any
  requested entry is missing, and `ModuleMain` only closes its local install
  gate after a complete result. This lets the early module-loaded attempt keep
  `LaunchActivityItem` coverage without blocking `onSystemServerStarting` from
  installing resize/rotation maintenance entries such as `config-dispatch` and
  `display-manager-info`.
- 2026-06-27: Floating-window resize and repeated orientation changes exposed a
  separate relative-scale safety issue: app-process read paths could derive a
  new relative target from a configuration that had already been scaled. That
  makes repeated resize/rotation compound the scale and can visibly shrink the
  app each cycle. `ResourcesRead`-scoped relative-scale consumers now require a
  display/system baseline record before borrowing a target; without that
  baseline they skip rather than multiplying the current window/configuration
  again. This is a safety clamp, not proof that Modern system-mode resize
  maintenance is complete. Stable resize still depends on installing the
  system_server maintenance entries or importing a trusted display baseline.
- 2026-06-27: The visible difference from the pre-auto-unification behavior is
  that `auto` now resolves to `system` whenever the stored system switch is on.
  That is correct only if the system route produces a fresh runtime marker. On
  devices where Modern installs only `launch-activity-item` and misses resize
  maintenance entries, floating-window resize can leave the marker empty. Empty
  marker is now treated as system-route ineffective for `auto` only, so relative
  scale may fall back to compat; explicit `system` still requires system-route
  evidence and does not use this fallback.
- 2026-06-27: The empty-marker fallback alone did not cover floating-window
  resize because app-process consumer paths also refuse to derive relative
  scale without a stable display baseline, to avoid compounding. The existing
  app-process viewport state seed now publishes a display-scoped baseline for
  relative-scale targets too. Resize/window paths can borrow that baseline
  instead of multiplying the current window configuration again.
- 2026-06-27: Explicit `system` mode must not use app-process configuration
  fallback. Only `auto` may fall back when system evidence is missing or
  ineffective. This keeps explicit system honest: launch-time system mutation
  may still be visible, but resize/rotation maintenance requires real
  system_server entries instead of repeated app-process rewrites.
- 2026-06-27: Hook installation is not the same as an effective viewport
  mutation. Fullscreen rotation and floating-window resize both exposed the
  same relative-scale system-route bug: maintenance entries may receive a
  `Configuration` that already contains DPIS' previous target, so deriving a
  fresh relative target from that configuration compounds the scale every
  cycle. System-server relative-scale target resolution now mirrors the compat
  route's baseline discipline: reuse an already-applied marker, reuse a
  complete marker result, or derive only on the first display-baseline pass
  when no marker exists. Stale markers are read for result reuse; they are not
  permission to multiply the current configuration again.
- 2026-06-27: Follow-up floating-window validation showed safe mode installed
  `config-dispatch` and `display-manager-info` but not
  `display-content-config`; Chrome's app-side `ViewRootImpl` still received
  `smallestScreenWidthDp=360` during Oplus zoom-window relayout. Safe mode now
  includes `display-content-config` as a configuration maintenance entry while
  still excluding the hotter `relayout-dispatch` and `display-policy-layout`
  frame/layout hooks.
- 2026-06-27: Retest with `display-content-config` installed still left the
  Oplus floating-window path at `smallestScreenWidthDp=360`. The observed final
  transition is `WindowManager.relayoutWindow` for
  `Window{... com.android.chrome/...}`, so safe mode now includes
  `relayout-dispatch` as the next maintenance entry. `display-policy-layout`
  remains excluded until relayout evidence proves it is still insufficient.
- 2026-06-27: Retest with `relayout-dispatch` installed still showed no DPIS
  `relayout-dispatch` target/apply/probe lines during Oplus zoom-window resize,
  while `config-dispatch` continued to run. This points at the hot-entry quick
  gate rather than a missing hook. The relayout gate now scans later arguments
  for window/package hints so `Window{... com.android.chrome/...}` can pass the
  filter even when it is not among the first three arguments.
- 2026-06-27: The later-argument text scan was still too weak for real
  `WindowManagerService.relayoutWindow` paths. The method signature identifies
  the app through the `IWindow` client and `WindowManagerService.mWindowMap`,
  not necessarily through argument `toString()` text. `relayout-dispatch` now
  resolves the client to its `WindowState` first, then reuses the existing
  package/config/frame resolver on that concrete window object. Once a
  `WindowState` is found, the hot-entry quick gate yields to normal
  package/config resolution instead of requiring another cheap text hit.
- 2026-06-27: Retest after the `WindowState` resolver proved
  `relayout-dispatch` reached Chrome and computed the intended
  `wDp=540,hDp=1188,swDp=540,dpi=320` target, but then skipped mutation with
  `reason=marker-publish-failed`. The source configuration was window-scoped
  (`wDp=360,hDp=640,swDp=360,dpi=480`), so the marker publisher correctly
  refused to create a new baseline from the floating-window config. The gate now
  allows window-scoped maintenance to apply only when the target environment
  exactly matches a complete existing display/system marker result. This keeps
  the anti-compounding rule while letting resize maintenance reuse the proven
  display baseline.
- 2026-07-04: SystemUI / Control Center reports stopped reproducing after the
  system-server safe route was narrowed. LSPosed packages showed DPIS scoped to
  `system` but not configured for `com.android.systemui`; SystemUI scopes in the
  reports belonged to LuckyTool and ShortX. The final route boundary is:
  window maintenance must not select an app config from `toString()` text alone,
  and `relayout-dispatch` mutation must require a real owner package match from
  the resolved window identity. This is a strong reject with no fallback to
  later text candidates. Non-SystemUI targets are rejected for system windows,
  while explicit `com.android.systemui` configuration remains eligible.
  `display-content-config` no longer installs in safe mode because it acts on
  global `DisplayContent`, did not resolve the Oplus floating-window path in
  earlier validation, and is not needed once `relayout-dispatch` owns resize
  maintenance. Full mode can still install it for explicit route exploration.
- 2026-06-28: A modern runtime-policy regression showed that app-process route
  planning was still calling
  `SystemScopeCoordinator.resolveSystemHookEffectiveEnabled(store)` inside
  already-hooked target processes. In LSPosed export
  `LSPosed_20260627_152714`, `full.log` captured
  `system hook resolve: desired=true, serviceAvailable=false, scopeSelected=false, effective=false`
  from hooked WeChat sub-processes even though DPIS had already been injected.
  This caused route planning to treat system hooks as ineffective simply
  because `XposedService` was unavailable in the runtime process. Modern hooked
  app processes now resolve runtime policy directly from stored config; the
  UI/effective-state resolver remains for non-hooked/UI contexts and for
  explicit scope observation.
- 2026-06-26: A pending-owner property experiment was rejected because
  app-process publication did not reliably persist and the earlier
  system_server publisher would require system-scope effectiveness. Do not
  reintroduce that route. Product semantics should describe Chrome WebAPK as
  owner-aware through Android Resources and Chromium Java boundaries, with final
  renderer/device-scale impact still experimental until native evidence exists.

The shared app-process viewport/window route implementation now lives under
`runtime.application, runtime.resources, runtime.display, runtime.window, runtime.webapk, runtime.chromium`.
Flavor entry points still call the same
install/reset/apply protocols; the move is package classification only and does
not change route selection, mutation policy, or evidence semantics.

- 2026-07-12: Imported typeface diagnostics now record the actual source
  (Provider or published-file fallback), hook installation, first replacement
  hit per source, and load failure as stable `typeface` timeline stages. These
  records are observational only and do not change hook selection or loading.
- 2026-08-10: Kazumi investigation confirmed that its `MI_Sans_Regular` face
  is loaded from Flutter `FontManifest.json` assets and bypasses Android
  `Typeface`/`Paint` field hooks. The active Modern diagnostic experiment keeps
  the Android Typeface route unchanged and, for a typeface-only target, installs
  a debug-gated NDK `AAssetManager` route after loading the published DPIS font
  file. Replaceable `.ttf`/`.otf`/`.ttc` assets are redirected to that file;
  Material/Cupertino/icon fonts are excluded. This route remains experimental
  until device logs prove both AssetManager callback entry and valid Flutter
  rendering of the replacement.
- 2026-08-10: Device validation of `com.predidit.kazumi` confirmed by visual
  inspection that all visible text uses the selected replacement typeface.
  The same run proved `reason=typeface`, the published font file load, and
  `libflutter.so`/`ParagraphBuilder`/`pushStyle` diagnostics, but recorded no
  Java `AssetManager.open` or NDK `AAssetManager_open` font-asset callback.
  Therefore the visible effect is accepted as real, while the exact Flutter
  font-loading boundary remains unresolved; the Java and NDK probes are
  observational and must not be treated as proof of replacement on their own.
- 2026-08-10: `com.appshub.bettbox` was added as a negative visual control.
  It uses the same `libflutter.so` build as Kazumi, receives the same
  typeface-only configuration, publishes the same replacement file, and
  installs the same Android/NDK probes, but its visual text replacement was
  reported as ineffective. Neither app produced a Java or NDK font-asset
  callback. Their Flutter manifests differ: Kazumi declares one main
  application family, `MI_Sans_Regular`, while Bettbox declares several
  families including `HarmonyOS_Sans`, `JetBrainsMono`, and icon fonts.
  This rules out treating native probe configuration as proof of the visual
  route and makes Flutter font-family selection/actual asset consumption a
  required boundary for the next experiment.
- 2026-08-10: Bettbox runtime probing confirmed that its Flutter
  `runBundleAndSnapshotFromLibrary` callback receives the expected
  `AssetManager`, but the visible default text did not request the declared
  `HarmonyOS_Sans` asset. Typeface-only Flutter setup now identifies the
  manifest root by probing the callback's asset-directory arguments, parses
  the manifest before adding a temporary asset-path overlay, and appends a
  `Roboto` family pointing to a placeholder `.ttf` only when that family is
  absent. The overlay is created only after all native asset hooks and the
  selected font have reported ready; otherwise Flutter keeps its original
  manifest and assets. Device screenshot validation showed the selected
  imported typeface on Bettbox's visible Chinese text. Emoji assets are
   excluded from the generic replacement predicate so a text replacement
   cannot corrupt Twemoji.
- 2026-08-11: A debug-only overlay visibility probe now reads
  `flutter_assets/FontManifest.json` and `flutter_assets/dpis/typeface.ttf`
  back through the same `AssetManager` immediately after `addAssetPath`.
  Fresh Modern runs for both Kazumi and Bettbox reported
  `manifestVisible=true`, `placeholderVisible=true`, and equal transformed
  versus visible manifest lengths. This proves the temporary asset overlay is
  visible to the Java-side `AssetManager` before
  `runBundleAndSnapshotFromLibrary`; neither run produced
  `Flutter typeface asset replacement hit`. The remaining unproven boundary is
  Flutter engine font-asset consumption, not DPIS configuration, native hook
  readiness, overlay registration, or JNI startup reachability.
- 2026-08-11: A reversible baseline APK from `47a635ec` was installed after a
  device reboot so LSPosed could reload the pre-overlay module code. Kazumi's
  baseline log showed Android `DPIS_FONT_STYLE` hooks ready, no overlay or
  asset callback, and no Flutter replacement hit; the visible application
  remained usable. After restoring the current Modern APK and rebooting,
  Kazumi produced one `AAssetManager` open and one replacement hit for
  `flutter_assets/assets/fonts/MiSans-Regular.ttf`, while Bettbox produced
  overlay visibility and JNI startup evidence but no asset open or replacement
  hit. This separates the two apps at the Flutter asset-consumption boundary:
  the current route is exercised by Kazumi, but not by Bettbox. The generic
  `route=NONE` / `ParagraphBuilder` / `pushStyle` probe remains unrelated
  font-size evidence and is not a negative result for the Typeface route.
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
- 2026-10-05: Chrome's tab grid is a relative-scale limit. The page snapshot
  animates from the physical width while the toolbar and card use the published
  width, so the preview sits inside the card until the animation ends. Width mode
  stays flush because it has one absolute width. Chrome 154 at 120% on 1080x2376
  never changed WindowMetrics away from 1080x2376 during the clicks, so no shared
  viewport write can reach those frames. No Chrome-only route was added.
- 2026-10-11: A system-mode preference without a current system_server result
  marker no longer suppresses the app-process fullscreen fallback. The app route
  defers only after a current marker with system_server provenance; this keeps
  AUTO effective when system hooks are enabled but their mutation route did not run.
- 2026-10-12: AUTO relative launch, including the first Activity configuration,
  is applied in system_server from physical max bounds. LaunchActivityItem runs
  that calculation before and after construction; the second pass keeps the
  first result. Explicit compat stays off that route. Applying it at launch
  stopped video-cover edges stretching on the right and bottom, because the
  process then started at the target density. App-process Display density,
  bitmap default density, and fullscreen height from max bounds did not. The
  launch write was removed: compat must not require a system-framework hook.
  Legacy launch still does not apply a compat viewport. Compat Display
  callbacks stay untouched, including density. On other modes, getRealMetrics,
  getRealSize, and DisplayInfo keep the callback geometry instead of a cached
  shorter window.
- 2026-10-15: Viewport width and font scale stay on the generic routes.
  Pack `20261015-095005` skipped the main-process configuration because a
  pixel match cannot tell `360dp` at `480dpi` from `540dp` at `320dpi`.
  The app scales a configuration that is still at the source width, and
  leaves it alone only after the published width and height are present.
- 2026-10-22: MultiApp viewport runtime properties now include the Android user
  ID in both transient and persistent keys. The system_server hook resolves
  the target user from the target app UID; missing UID evidence skips config
  selection instead of silently selecting user 0. Unit tests and Modern/Legacy
  Debug builds pass. Device validation on PJZ110 confirmed user 0 Chrome at
  80%, user 999 Chrome at 160%, and isolated runtime marker keys. MultiApp's
  system hook remains ineffective (`scopeSelected=false`); initial zero-sized
  resource callbacks were skipped, so visible 160% behavior is not yet proven.
  Follow-up: after removing only user 999 Chrome scope, a captured `u999` Chrome
  launch received system_server configuration `288x634 @ 600dpi` (user 0's 80%
  target) while user 999 properties were off. The source was falling back to the
  system_server user-0 package snapshot. Non-primary users now require their
  own enabled runtime viewport target instead of inheriting that snapshot.
  Verification remains mixed. One user-999 fresh-task run reached
  `360x792 @ 480dpi`, but subsequent fresh-task runs again received
  `288x634 @ 600dpi`. The running system_server still logs the old package-only
  marker key (`debug.dpis.vprtm.0f493ae6`), showing that the installed module's
  updated system_server code has not been consistently reloaded. Do not consider
  the source fix device-verified until after system_server reload and repeated
  fresh-task checks.

- 2026-10-21 follow-up correction: the Chrome diagnostic captured at 12:25
  showed `160% / Compat`, not System. The user confirmed this was a local
  configuration mistake: the ratio had not been switched from Compat to System
  or Auto. system_server correctly resolved that Compat config as
  `viewport=off, mode=compat`; this is intentional because Compat is the
  target-app process route and must not depend on a system-framework hook.
  After changing Chrome's viewport mode to System and Auto, the user observed
  the viewport take effect while Chrome itself remained outside LSPosed scope
  and only the `system` framework scope was enabled. This confirms on-device
  visible behavior for the System route, and AUTO when it selects the available
  System route. It supersedes the earlier statement above that user 999's
  visible 160% behavior was unproven; it does not change the separate finding
  that Compat requires target-app scope. The 12:25 diagnostic did not contain
  runtime font mutation evidence, so this correction does not claim diagnostic
  proof for its observed font effect.

- 2026-10-21 current-device per-user transport verification: using the same
  PJZ110 ADB/root log channel, Chrome was force-stopped and explicitly launched
  as user 0 and user 999 with the same launcher component. The LSPosed scope
  database showed DPIS scoped to `system` for user 0 and to `com.android.chrome`
  for user 999. system_server resolved UID `10488` to user 0 and selected
  `relative_scale:80000 / auto`, applying `288x634 @ 600dpi`; it resolved UID
  `99910488` to user 999 and selected `relative_scale:160000 / system`, applying
  `576x1267 @ 300dpi`. User 0 produced no DPIS Chrome app-process entry, while
  user 999 produced module-loaded, font-hook-ready, package-ready, and bind
  override-applied entries. This confirms current-device viewport user
  selection and the expected scope-dependent app-process entry.

  The same launch applied `fontScale=2.0` to both users. Their private archives
  contained different font values: user 0 `200%` and user 999 `60%`. Chrome's
  hash was `0f493ae6`; the shared properties
  `persist.debug.dpis.compatfont.0f493ae6=200` and
  `persist.debug.dpis.fontmode.0f493ae6=system_emulation` have no user suffix.
  `RuntimePropertyConfigPreferences` reads those package-hash-only font
  properties for both target users, while viewport properties are user-scoped.
  Therefore this run is device evidence that system-server font transport still
  selects the shared 200% font value for user 999. Bind override logs alone do
  not establish the final app-visible font size. Do not claim complete
  per-user font isolation until the font property writer, reader, and native
  consumers migrate together.

## 2026-10-22 User-scoped font transport repair

Status: implementation and unit/native transport tests pass; Modern Chrome
system-server launch mutation is verified for both Android users. Device times
below use UTC+08:00 (the check crossed midnight from October 21).

All font scale/mode/typeface, hook-domain, native font, forcefont, and Rust
binary property names now include the target user ID before the package hash,
including user 0. Mutation APIs require explicit user identity. Store-backed
UI/recovery paths use the private archive owner; system_server uses the
already-resolved target UID/user rather than its own process identity.

Legacy unscoped font properties are left untouched and ignored by new readers.
They cannot be attributed to a saved-config owner and are not migration data.
Opening each DPIS installation republishes that user's canonical archive into
its scoped transient/persistent mirrors. Clearing a user affects only its own
keys; clearing font scale preserves that user's independent typeface setting.

Native proxy consumers use the process UID's Android user, preserve the package
provided by JNI or the process-local Rust environment when available, and
otherwise use the package part of the process name. Scoped forcefont overrides
can replace JNI targets, including explicit zero; a missing scoped property
does not replace JNI state. Without JNI, process-local environment/cmdline
values precede the scoped native font property. Original Rust binary resolution
keeps environment, sibling library, then scoped property precedence. No global
or package-only forcefont fallback remains. Already deployed old proxy copies
must be refreshed before testing this native contract; an APK upgrade alone
is not proof that a target process loaded the new proxy.

Device evidence on PJZ110 after Gradle Modern Debug installation and starting
DPIS separately for users 0 and 999:

- Scoped compatfont values are 200 for user 0 and 60 for user 999, both transient
  and persistent. The old unscoped compatfont value deliberately remains 200.
- At 00:09:38, Chrome UID 10488/user 0 selected 80000/AUTO and its launch
  Configuration changed to 288x634@600dpi with fontScale=2.0.
- At 00:09:43, Chrome UID 99910488/user 999 selected 160000/System with
  snapshotOwner=0, ownerMatches=false, fallbackHit=true. Its launch Configuration
  changed to 576x1267@300dpi with fontScale=0.6, not the legacy shared 2.0.
- DisplayInfo density changed to 600 and 300 respectively. User 999 app-process
  module entry and bind override were observed; no user-0 Chrome DPIS entry was
  observed. Scope and saved configuration were not changed by this verification.

Verification: full Modern/Legacy debug unit suites, both Debug APK builds, and
Modern JaCoCo report passed. The native font property test executable passed on
PJZ110, covering user separation, persistent fallback, explicit zero, unscoped
key rejection, JNI/env/cmdline priority, and original-binary path priority.
Legacy device behavior, deployed Gallery/Weather proxy effectiveness, and new
visual/font screenshot comparison are not established by the Chrome run.

The final reviewed Modern Debug APK has SHA-256
`02389e88eb3dad4b2357b8b5acc3b3eca061369a56eba1c477f3a14c5ad3e6c3`;
the installed APK and local build hashes matched. A second run reversed startup
order: at 00:26:11 user 999 again received 576x1267@300dpi/fontScale=0.6; at
00:26:20 user 0 again received 288x634@600dpi/fontScale=2.0. The unscoped
persistent compatfont property remained 200 throughout. The debug-only restart
control was also exercised without config extras: it restarted only user 999
Chrome (PID 18214 to 19338), leaving user 0 Chrome PID 18904 unchanged. Debug
restart now delegates to RootAppProcessLauncher rather than using monkey.

The final tree passed all 1978 Modern and 1987 Legacy debug unit tests with no
failures or skips. Release shrink validation was attempted but blocked by
missing release-signing inputs. Android Studio supplemental analysis was not
available because no compatible Studio bridge instance was running. Native
transport was also rebuilt/tested with C++20, -Wall, -Wextra and -Werror; its
temporary device executable was removed. HyperOS Gallery/Weather are not
installed on this device, so their native app effects could not be tested.

## 2026-10-30 Window/display consumer boundary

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

## 2026-10-30 Generation-scoped resolution cache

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

## 2026-11-01 Resources metrics ownership before reuse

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

## 2026-11-01 Stale launch marker rejection

Diagnostic 20 showed a persisted system-server marker being treated as already
applied even though its result did not reconstruct the current physical bounds:
QQ briefly exposed `299x658@650` for a `1080x2208`/`1080x2376` surface before
the valid `299x532@578` or `299x658@578` result arrived. Launch resolution now
rejects a complete marker whose result dp and density cannot reproduce the
callback pixels within a small rounding tolerance. That stale marker no longer
gets copied into `LaunchActivityItem` and cannot trigger the first wrong
configuration dispatch.

## 2026-11-01 Window return-transition ownership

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

## 2026-11-01 Window launch mutation disabled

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

## 2026-11-01 QQ secondary window ownership

Diagnostic 2204 separates the QQ list Activity from the floating share
Activity. The list path receives the system-server result (`299x658@578`),
while the share path creates `360x640@480` resources backed by
`1080x1920` physical pixels. The process snapshot was treating the successful
system-server launch result as ownership of every later `Resources` object, so
the secondary Activity was skipped before app-process projection could run.

ResourcesImpl, ResourcesManager, and configuration reads now defer to
system-server only when the current configuration itself matches the published
system-server result. A different window-local configuration remains eligible
for the app-process density/configuration projection without publishing a new
display marker or dispatching a global configuration change. Device validation
is still required.
## 2026-11-02 Window configuration without WindowMetrics evidence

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

The app-process display-metrics hook keeps source/output reuse enabled when
system-emulation font metrics are active. The cache includes source density,
scaled density, pixels, and configuration identity, so a changed font or
inset/fullscreen source still invalidates reuse while stable reads no longer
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


### 2026-11-09: what the QQ scroll captures actually ruled out

Three separate captures on QQ 9.3.25 (Android 17, 139% font) produced a set of
measured results that contradict the first three explanations this session
produced. Recorded here so the next investigation does not restart from them.

Measured, same protocol, workload window taken from the validated markers:

- font `system_emulation`, viewport off: 1105 frames, gap p50 11.8ms,
  p95 27.7ms, p99 197ms, `viewport.gate/passed_gate: 0`.
- font `system_emulation` + viewport `relative_scale` 119%: 327 frames,
  gap p50 31.1ms, p95 85.7ms, p99 1084ms, `passed_gate: 23783`.

Ruled out:

- Viewport writes are not reachable while viewport is off; `passed_gate: 0`
  and `early_return_viewport_disabled` accounting for every hook entry. Any
  claim that viewport replay caused the viewport-off jank is unsupported.
- `ResourcesImpl#updateConfiguration` is cheap on its own: 37101 slices
  totalling 507ms across a 106s capture, about 13.7us each. It is not a
  stall source by itself.
- `generation_mismatch` was zero in every capture, and `ttl_expired` was 26
  against `decision_miss: 86097`. The metrics reuse misses are not caused by
  generation churn or TTL expiry, so tightening `bump()` cannot explain the
  miss count even though the unconditional call was a real defect.

Still open:

- `decision_miss` is dominated by `FIRST_SCOPE`, and the `entries` map is a
  `WeakHashMap` keyed by the resource scope, so a collected key is the
  current suspect. `decision_miss` has no per-reason breakdown for this case,
  which is an observability gap rather than a conclusion.
- The replay counter reads the hook argument before DPIS rewrites it. A
  capture showed `font.metrics.write/486->480: 40686` against
  `resources_impl.replay_metrics/480->480: 40373`, so a 486-dpi metrics value
  keeps reappearing between DPIS hooks while the incoming configuration stays
  at 480. DPIS derives its target from `config.densityDpi` alone and cannot
  produce 486, but no reachable producer for it exists in this checkout.
- The largest single cost in the UI-thread budget of the traced window was
  not on the DPIS path at all: `Fetching RGB` 131 slices totalling 39.7s,
  plus 5.8s in concurrent mark-compact GC and about 1.5s waiting on the
  `Resources$Theme.obtainStyledAttributes` monitor across the async inflate
  threads.

Discipline note: a shortcut that removes redundant work is still worth
taking, because the redundancy is provable without a performance claim. It
must not be reported as a jank fix. Nothing above establishes that any DPIS
write causes the frame gaps; the two configurations differ by the viewport
route being live, and that route was not isolated.

### 2026-11-09: the density values in the Perfetto-off capture

One capture with the trace disabled (`available=false`, so counts are the only
evidence), QQ 9.3.25, viewport `relative_scale` 119% + font `system_emulation`
139%, 150200ms:

- Every `resources_impl_override` record agreed on one target:
  `metricsDensityDpi=404` and `widthDp` out `=428`, 64 records, no exception.
- 404 is the *correct* result of the route, not a double application. The
  display is 1080px wide at an effective 480dpi, so the source width is
  `1080*160/480 = 360dp`; `360 * 1.19 = 428dp`; and `1080*160/428 = 404dpi`.
  `DisplayHookInstaller.derivePackageScopedOverride` produces exactly this, and
  its early return already guards the "re-derive from an already published
  target" case.
- `119%` means "target width in dp is 1.19x larger", i.e. more dp on screen and
  therefore smaller content. A first reading that 404 < 480 implies inverted
  scaling was wrong. So was the correction offered for it: 404 is *not* above a
  640-derived target, which would be 538dpi for this display. 480 is the
  density the process actually reads (`wm density` override), and 404 is the
  correct 119% result computed from that 480 baseline.
- `resources_impl.replay_metrics` records `config.densityDpi -> metrics.densityDpi`
  *before* `applyDensityOverride` runs. Its right-hand side is therefore the
  value left by the previous hook entry, never the value the current entry will
  write. `101->340`, `202->340` and `404->340` describe state inherited from an
  earlier write, not three applications in one call.
- The one path that really does write something other than 404 is the font-only
  read route: `font.metrics.write/404->340` (2), `404->240` (3), `404->10` (1),
  `404->8` (20). `applyFontOnly` sets `metrics.densityDpi` to
  `config.densityDpi`, so these are reads whose carried configuration had not
  yet reached 404. They are a separate route from the override record above.

So this capture does not show viewport being applied twice. What it does show
is that two different density values (404 and 340, a ratio of 1/1.19) exist in
the process at the same time, and that `applyFontOnly` propagates whichever
`config.densityDpi` it was handed.

#### The repeated-scaling ladder is real, and it is in the configuration

The density values in this capture are not a scatter around 404. They are a
geometric ladder. Every observed `config.densityDpi` is `404 / 1.19^k`:

    404  340  286  240  202  170  143  120  101  85  60  50  42  35  29  24  20  17  14  12  10  8

Each step is the previous value divided by 1.19, within rounding. A single
application can only produce two values (the source 480 and the target 404);
a set of 22 such values means the same ratio was applied again to an already
scaled value. This describes the set of values the process holds, not a
per-instance sequence — the second capture below shows an instance oscillating
between 404, 340 and 436 rather than stepping monotonically down.

`AppProcessDensityProjection.targetDensityDpi` has no fixed point. It returns
`sourceDensityDpi * sourceSmallestWidthDp / targetSmallestWidthDp`, and for a
relative spec `targetSmallestWidthDp = sourceSmallestWidthDp * 1.19`, so the
result is always `sourceDensityDpi / 1.19` regardless of what the source
already is. `applyConfiguration` then rescales the dp fields by
`sourceDensityDpi / targetDensityDpi` and rewrites `config.densityDpi`, which
leaves the physical pixel width unchanged. Feeding the output back in
reproduces the observed ladder exactly:

    call 0: dpi=480 swdp=360  px=1080
    call 1: dpi=404 swdp=428  px=1081
    call 2: dpi=340 swdp=509  px=1082
    call 3: dpi=286 swdp=605  px=1081
    ...

The idempotence guard that should stop this is the final rectangle invariant in
`ResourcesImplOverrideEngine`, which allows a display-shaped result only when
its physical pixels match the callback. It cannot fire here: every rung of the
ladder describes the same 1080px rectangle, so the pixel comparison matches at
every step while the dp and dpi drift. The guard protects the physical
rectangle, and the corruption is in the dp/dpi pair that the rectangle is
expressed in.

Why the relative-ownership guards do not cover it: `RelativeViewportOwnership.shouldDefer`
requires `ViewportApplyMode.SYSTEM`, and `auto` does resolve to `SYSTEM` when
`systemHooksEnabled` is true (this capture: `systemHooksEnabled: true`), so the
deferrals are eligible. Both observed selection sources are still `DERIVED`
(35) and `PUBLISHED_RECORD` (29); the `DERIVED` entries are the ones that
re-derive from the callback instead of retaining the published result.

Not established by this capture: whether the ladder is walked within one process
lifetime or re-entered across restarts, and which of the two sources is the
first rung. Answering that needs the `Resources` identity in the counter key,
which `recordMetricsProbe` already includes but this capture's counters only
expose as aggregate `A->B` totals.

### 2026-11-09: the second capture, with the trace on, corrects the ladder reading

A second QQ capture (`2.3.3-debug.r401-806559f2`, same 119% + 139% config, 31670ms)
ran with `perfetto` enabled and produced `timeline.tsv` rows carrying
`resourcesIdentity`. That field settles the question the first capture could not,
and it contradicts part of what the ladder section above infers.

What `resourcesIdentity` shows:

- Four distinct `Resources` instances in the process: `0x49bb9c1` (192 snapshots),
  `0x517008d` (44), `0x7610b99` (21), `0x65c73b0` (5).
- The density does **not** descend a ladder on any one instance. `0x49bb9c1`
  reports `metrics` at 404 (90 snapshots), 340 (94) and 436 (8), flipping between
  them many times a second: 404 at `.937`, 340 at `.939`, 404 at `.949`, 340 at
  `.958`, and so on for the whole capture.
- So the earlier "each step is the previous value divided by 1.19" reading is a
  description of the *set* of values, not of a per-instance sequence. The set is
  generated by re-deriving, but the process oscillates rather than marching
  monotonically down the ladder. The `AppProcessDensityProjection` fixed-point
  defect is still real and still produces those values; it is not, on its own,
  the thing that decides which value a given instance ends up with.

This second capture also catches the write that the first one never showed:
`metricsDensityDpi=340` appears in 7 `resources_impl_override` records (first
capture: 0 of 64). Those 7 share a signature: `mode=config`,
`scope=window`, `resolutionReason=stale-system-marker`, `selectionSource=DERIVED`,
`gateDecision=ALLOW`, config dp written to `428`, `densityDpi` target `404`, but
`metricsDensityDpi=340`. Config and metrics disagree inside a single record.

The gate that lets this through is the marker branch. `TargetViewportWidthResolver`
validates a normal marker hit against the source:

    source.sourceSignature() == markerRecord?.sourceSignature ||
        source.sourceSignature() == markerRecord?.resultSignature   // :201

The stale branch immediately below imports its record with no such check:

    } else if (systemMarkerAllowed && isStaleSystemMarker(marker)) {
        ...
        return ViewportTargetResolution.fromRecord(imported, "stale-system-marker")  // :215

`stale-system-marker` accounts for 98 of the 256 override records in this
capture, `system-marker` for 158. The stale path skipping the signature
comparison is the concrete reason a 428dp/404dpi target can be applied against a
callback whose dp still encodes a different rung.

Still not established: which producer writes 340 into `metrics` in the first
place. `applyScaledDensityIfChanged` only touches `scaledDensity`, and the
`result.densityDpi = 404` assignment at `ResourcesImplOverrideEngine:697` is the
only `metrics.densityDpi` write on that path, so the 340 has to come from another
route (`DisplayHookInstaller`, `ResourcesMetricsRead.applyFontOnly`, or the reuse
cache). The trace has no DPIS-authored slices, so it cannot attribute it.

### 2026-11-09: density writes now carry a slice

`DensityWriteTrace` emits a Perfetto slice on every `densityDpi` write, named
`DPIS.density/<writer>/<value>/from=<previous>`. Writers wired so far:

| writer label | site |
| --- | --- |
| `config_projection` | `AppProcessDensityProjection.applyConfiguration` |
| `resources_impl` | `ResourcesImplOverrideEngine` (the record that showed 340) |
| `display` | `DisplayHookInstaller` |
| `metrics_read_viewport` | `ResourcesMetricsRead` viewport read path |
| `metrics_read_window` | `ResourcesMetricsRead` window read path |
| `font_only` | `ResourcesMetricsRead.applyFontOnly` |
| `reuse_source` | `ResourcesMetricsReadReuse.applyCachedSource` |
| `reuse_configuration` | `ResourcesMetricsReadReuse.applyCachedConfiguration` |

The two reuse writers matter most for the open question: a cache replay restores
a `densityDpi` captured earlier, which is the one path that can plausibly put a
value back after something else changed it.

Guards follow `ResourcesReadHookInstaller.beginPerfettoRouteSection`: nothing is
emitted unless `RuntimeTransport.isCaptureActive`, the calling thread must be the
process main thread, and emission is sampled at stride 16 per writer with a
separate counter each. The label is built only after those checks, so an
unsampled call allocates nothing. `begin` returns `false` on every early exit
before the section opens, so a caller that pairs it with `end()` cannot leave an
unbalanced section.

What this does not do: it does not change any write, decision, or ordering. It is
observation only. The attribution still needs one capture taken with these points
present; nothing in this entry claims the 340 source has been found.

### 2026-11-10: the trace points were invisible, and the gate reading was wrong

The first capture taken with `DensityWriteTrace` installed still had zero
`DPIS.*` slices. So did the `DPIS.ResourcesRead.slow` sections that had been in
the tree for longer. The cause is the perfetto config, not the trace points:
`Trace.beginSection` is filed under the `sched` atrace category, and
`PerfettoTrace.config` requested `gfx`, `input`, `app`, `view`, `wm`, `res`,
`dalvik` and `art` but never `sched`.

The capture looked healthy, which is what made this easy to miss: 585571 slices
in total and 3019 named `Choreographer`. Those come from `gfx` and `app`, so
atrace itself was working and every DPIS-authored section was silently dropped.
`sched` is present on the device (`atrace --list_categories` lists it), so the
fix is one extra category. `PerfettoTraceTest` now pins it, because the failure
mode is invisible rather than loud.

This also corrects the previous entry's claim that the `stale-system-marker`
branch is *the* gate that lets a foreign density through. That reading came from
the r2 capture, where all 7 anomalous records carried `reason=stale-system-marker`.
The next capture, on the same config, had `reason=system-marker` on all 398
records and still produced 340 and 436. The stale branch is unchecked, which is
still true, but it is not what produces the anomalous values.

A second correction: `gateDecision=REJECT` does not mean the write was skipped.
In this capture all 398 records are REJECT yet `enteredViewportApply=false` only
for the config write. `preservesWindowOrInsetProjection` is true whenever the
selection is `DERIVED` and the callback is window-scoped, which is the case for
every record here, so the reject branch at `:426` is never entered and execution
continues to the `metrics.densityDpi` assignment at `:703`. The `detail` string is
built afterwards at `:733`, so the `metricsDensityDpi` field reports the value
that was actually written — 340 and 436 are real writes, not stale reads.

### 2026-11-10: `sched` was not the reason the slices were missing

The r420 capture, taken with the `sched` category added, still has zero `DPIS.*`
slices. The category itself is the right thing to ask for and the capture now
records it (`trace_config_pbtxt` in the trace metadata lists `atrace_categories:
"sched"`), but it did not fix the absence, so the earlier explanation was wrong.

What the same capture establishes, so the next attempt does not repeat it:

| check | result |
| --- | --- |
| `choreographer` slices | 2119 — atrace is working |
| `animation` / `inflate` / `animator` slices | present — app-level tags are captured |
| `ResourcesImpl#updateConfiguration` on the QQ main thread | 8676 |
| `DPIS.*` slices | 0 |
| QQ main thread tid vs pid | both 12224, so the main-thread guard passes |
| transport state in the target process | `connected` ×21, event path writable |
| `DPIS.density/` string in the installed dex | present in `classes17.dex` |

So the label exists in the shipped code, the guards that can be checked offline
all pass, atrace delivers app-level slices in this very process, and the sections
still do not appear. The one guard that has not been measured is
`RuntimeTransport.isCaptureActive`: it resolves a remote session and requires the
event path to be visible and writable from the target process, and the transport
logs `connected` through a different code path than the one the trace guard reads.

`DensityWriteTrace` now logs `DPIS_DENSITY_TRACE_GATE` with `captureActive`,
`mainThread`, `tid`, `pid` and `sampled` for the first four calls per writer.
That converts the remaining unknown into a single observable line instead of
another full capture spent guessing. Until that line is read, the reason the
slices are absent is not established, and this entry deliberately does not claim
one.

The earlier `sched` entry's reasoning about *why* the slices were missing should
be read as superseded: the category was worth adding, but the diagnosis was a
guess that the next capture disproved.

### 2026-11-10: the font path writes 404 back to 340

The r420 capture does answer the original question, without the slices. The
`replay_metrics` counter that `ResourcesImplOverrideEngine` carries already
records every before/after pair, and it contains:

```
font.metrics.write/404->340:2
font.metrics.write/340->8:19
```

`applyFontOnly` is the only writer behind the `font.metrics.write` prefix, so the
340 is written by the font path, not by the display hook or the config
projection. The arithmetic agrees: `404 / 1.19 = 339.5`, so 340 is 404 put through
the 119% relative scale a second time. 404 is the correct value.

Two properties of that path make the wrong value stick:

- `ResourcesMetricsRead.applyFontOnly` takes its target from the config:
  `val targetDensityDpi = if (config.densityDpi > 0) config.densityDpi else metrics.densityDpi`
  (`:400`). When the config already carries the relative result that is 404 and the
  write is harmless; when the config has been rewritten to another rung, the font
  path faithfully propagates that rung into `metrics`.
- `ResourcesMetricsReadReuse.remember` stores whatever `metrics` holds at the time
  of the call, and `applyCachedConfiguration` replays it for `REUSE_TTL_NANOS`
  (1 s) as long as source and configuration still match. `matchesSource` asks
  "does the cache agree with the current values", never "is this the value we
  want", so a 340 that is written once is re-applied for a second at a time.

The capture shows the consequence directly. Instance `0x11ff1b4` has 833
`resources_lifecycle_snapshot` records: 404 on 410 of them, 340 on 379, 436 on 43,
flipping many times per second:

```
:46.675 @340  :46.681 @404  :46.691 @340  :46.734 @436  :46.792 @404  :46.800 @340
```

All 2000 snapshot records have `density` consistent with `densityDpi` (2.525 at
404), so this is not a torn read: the process genuinely spends about half its time
at 340 and the UI is laid out against whichever value is current. That is the
scaling the user sees, and it is the same mechanism as the flicker: the value does
not converge because the font path and the viewport path disagree about which
density the config already represents.

436 is a separate value and not explained by this: `404 * 1.19 = 480`, so 436 is
not a relative-scale rung of 404. It appears 43 times on this instance and 4 times
in the override records. Its producer is still unidentified.

This gives the earlier options a concrete target. The fix is not "add a guard in
`AppProcessDensityProjection`" alone; the font path must stop reading its target
density from a config that the viewport path may already have rewritten, and the
reuse cache must stop treating "matches the current metrics" as "correct".

## 2026-11-10 Environment write surface matrix

`EnvironmentWriteSurfaceMatrixTest` exercises system-server effects beyond the top-level `Configuration`. It checks frame ownership for relayout and display-policy entries, DisplayInfo dimensions and density for display-content configuration, and propagation into direct and merged nested Configuration objects during config dispatch. Repeated calls must converge without another effective write. Android JVM tests initialize `Rect` fields explicitly because the platform stub does not implement its multi-argument constructor.

App-process projection boundaries are covered separately by `AppProcessDensityProjectionTest`: relative and absolute targets, physical-pixel preservation, system-marker non-reprojection, explicit font multiplier composition, invalid metrics, and the currently observed repeated-relative-configuration ladder. The surface matrix does not imply real framework reflection compatibility; its fake containers validate DPIS field selection and mutation semantics only. Cross-process system-property behavior, concurrent callbacks, and OEM callback ordering remain device-only evidence.

The launch-route oracle is now independently pinned by `ViewportResolverNumericOracleTest`. With a 400x880 dp source at 420 dpi and a 1050x2310 px physical rectangle, 30%, 150%, and 300% targets must resolve to 120x264@1400 dpi, 600x1320@280 dpi, and 1200x2640@140 dpi respectively, while preserving physical pixels. Absolute 600 dp has the same expected result as 150%. Invalid scales, non-positive source geometry/density, and stale incoming dp fields are exercised separately. A 1200 dpi source whose pixel-derived dp rectangle remains plausible is still accepted, matching the transient policy's requirement for corroborating geometry rather than a density-only cutoff. Ten repeated launch resolutions must retain the 150% oracle and cause no effective writes after the initial mutation.

Marker-dependent lifecycle, workload, and generated operation tests preflight JVM marker publish/read with an explicit user. This proves only the in-process test harness, not cross-process SystemProperties. The operation model can replay a failing seed and greedily remove events while the failure persists; failure output includes the minimized sequence. A 200x400 window against a 1050x2310 display is checked against the generic geometry rule. The Android JVM Configuration stub cannot provide hidden windowConfiguration evidence, so the resolver remains UNKNOWN; a local launch result is allowed, but no display baseline marker may be published. `LaunchViewportMarkerToleranceTest` exercises the marker through publish and launch resolution: at 600x1320 dp and 280 dpi, reconstructed physical-pixel deltas of 4 px in width and 6 px in height are accepted, while N+1 forces recomputation. It also pins a real quantized result: 658x1448 dp at 262 dpi reconstructs to 1077x2371 px, 3/5 px from the original 1080x2376 px rectangle; this must reuse the marker rather than compound scaling. These cases protect the integer-rounding allowance without bypassing target, user, or configuration-signature checks. Real platform reflection, OEM detection, ResourcesImpl/ResourcesManager mutation, cross-process properties, and callback timing remain device-only evidence.
