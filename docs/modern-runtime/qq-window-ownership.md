# Modern Runtime: QQ and Window Ownership

> Scope: QQ floating-window evidence, missing WindowMetrics, display/window ownership, and secondary-window projection.
>
> This is a living investigation document linked from `docs/modern-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

QQ floating-window, missing WindowMetrics, display/window scope, and ownership investigation.

### 2026-11-13 QQ small-window transition capture (22:29)

Status: observation; no causal attribution.

The capture `dpis-diagnostic-com.tencent.mobileqq-20261113-222931-20261113-222939.zip`
kept the main QQ process at PID `26085`. The foreground changed to Launcher at
22:29:34.715, then the app-process ViewRoot recorded a small-window relayout:
`1080x2376 -> 1080x1920 -> 1080x2376` between 22:29:35.760 and 22:29:37.674.
The process-entry and transport records remained connected during the transition;
There is no crash, tombstone, or process-restart evidence in this package.

`WindowMetrics.getBounds` continued to report `1080x2376` while the ViewRoot
frame was `1080x1920`. The app-process `window_metrics_bounds_override`
route was skipped because the frozen owner was `SYSTEM_SERVER`; this records a
real display/window scope disagreement, but it does not prove that the skipped
override caused the foreground transition or any visible failure.

The package contains no marker publish/consume event, system-server callback,
mutation, hook-dispatch, or hook-ready evidence. The session ended with the
transport becoming unavailable and no marker stream. The Modern system-server
entrypoint and installer summary also write through the raw bridge independently
of the runtime transport, but neither appears in this package. Therefore system-server
entry or log-scope coverage is unverified, and execution and causality remain unverified. A useful next capture must prove
system-server hook installation and callback entry for `launch-activity-item`,
`config-dispatch`, and `relayout-dispatch` with target identity and before/after
configuration signatures.

### 2026-11-13 QQ small-window capture after multi-file log fix (22:49)

Status: system_server evidence available; no causal attribution.

The collection fix worked: the package contains 42 system_server-plane events and
129 correlated raw LSPosed bridge lines. System identity resolved to QQ
uid=10342/userId=0. The launch path changed the display configuration once from
`360x736@480` to `504x1109@343` for `1080x2376` target pixels and published a
display marker. Later `relayout-dispatch` entries were either one initial frame
change to `1080x2376`, unchanged writes, or `no_target`; there is no second
effective viewport configuration write in this capture.

The foreground changed to Launcher at 22:49:46.633. QQ then reported a ViewRoot
relayout to `1080x1920` at 22:49:47.783, while `WindowMetrics.getBounds` still
reported `1080x2376` and the app-process override was skipped for
`runtime_owner_SYSTEM_SERVER`. The ViewRoot returned to `1080x2376` at
22:49:50.451. The package contains no crash or process-restart evidence. This
confirms a display/window scope disagreement during the transition, but the
available system_server records do not show DPIS applying a second scale or a
configuration relaunch. No viewport behavior change is justified from the package alone.

### 2026-11-13 QQ swipe-to-recents flash captures (23:32-23:33)

Status: the flash is directly evidenced as a QQ visibility/starting-surface cycle; the DPIS trigger remains unproven because system_server callback output is missing from these packages.

Two captures of the same Modern build (`2.3.3-debug.r767-b05d2af8`) reproduced
the flash when the upward gesture was released. Both packages have viewport
`140%`, effective mode `system`, and the same diagnostic route. The first has
only app-process runtime events; the second also contains a 94.9 MB Perfetto
trace. In both, QQ remains at full-screen ViewRoot geometry `1080x2376`; there
is no `1080x1920` relayout, no app-process crash/restart evidence, and the
WindowMetrics synthetic override is skipped for `owner=SYSTEM_SERVER,
scope=window`.

The Perfetto trace attributes the transition to the Android recent-task gesture
path rather than QQ computation: it contains `window_animation:
GESTURE_ANIMATOR_BETWEEN_WINDOW_AND_LAUNCHER`, `GESTURE_TO_RECENTS`,
`appScene_ENTER_RECENTS_FROM_APP`, `view_animation: GESTURE_DRAG_RECENTS_VIEW`,
and `view_animation: HOME_TO_RECENTS`. It also contains Quickstep/SystemUI
threads (`android.anim`, `wmshell.anim`, SystemUI RenderThread) and repeated
QQ `SplashActivity`/starting-surface events, including `LAUNCH_APP_FROM_RECENTS`
and `OplusStartingSurface`. QQ main thread `tid=27140` contributed only about
7.0 ms of animation slices and was mostly sleeping; there is no evidence of a
QQ main-thread stall or a DPIS app-process write at the release moment.

Perfetto gives a direct surface-level description of the flash. The user UP event is at trace-relative `4.654292394s` (`action=UP`, seq=39962); `startExistingRecents` begins at `4.354334269s` during the preceding swipe motion. system_server then records `activityPaused` at `4.662130884s`, a QQ `relayoutWindow` at `4.833191977s`, and only later the visibility cycle. At trace-relative
`5.435834009s`, system_server emits `wm.sendAppVis_com.tencent.mobileqq/...SplashActivity
vis=false,surf=true`; at `5.447330831s` it emits the same window with
`vis=true,surf=true`. `newQuickStartingSurface` follows at `5.504654061s`, and
SurfaceFlinger begins drawing `OplusStartingSurface#2095`. This is the concrete
visibility/starting-surface cycle that can produce the reported disappearance.

The same interval has no matching `config-dispatch`, Activity relaunch, or
configuration-change slice. QQ continues drawing `DrawerFrame`; one later frame
uses a `1080x2328` content drawing area, but the app ViewRoot diagnostic records
remain `1080x2376`. Therefore the current trace proves the surface transition,
not that DPIS caused the visibility decision. DPIS remains a credible trigger
because its source permits post-proceed relayout frame mutation. The second
package log header covers `23:33:24.237–23:33:57.462`, but after filtering it
retains only five DPIS lines, all app-process lines; system_server callback output
is absent rather than proven absent. Perfetto also contains a system_server JIT
slice for `io.github.kwensiu.dpis.runtime.systemserver.diagnostics.HookLog.logConfigMiss`,
so system_server DPIS code was loaded/executed in the trace. A `mutation_result`
with before/after frame and scope is still required for causal closure. Source inspection
shows `HookLog.logMutationOutcome` includes `package`, `status`, `fields`, `before`, and
`after`, and `logDiagnosticIfChanged` sends package-qualified outcomes directly to
the system_server bridge logger. Therefore, if this exact current hook path executed and
identified QQ, the callback outcome should be visible in raw LSPosed DPIS lines; its
absence leaves two live possibilities: the callback was not installed/reached for this
window, or the packaged process loaded a different/stale system_server hook path. The
export path also explains why the raw package cannot answer it: `LsposedLogReader` reads only lines matching the DPIS module pattern, and `LsposedTimelineParser.windowRawLog` retains an entry for the requested package only when its message contains `com.tencent.mobileqq` or its process equals that package. A system_server callback can therefore be present in the source LSPosed file but disappear from the exported QQ-focused evidence if its message lacks the package identity. Do not
classify the flash as an original animation, and do not classify it as a confirmed
DPIS bug until that callback evidence is captured.

### 2026-11-14 system_server relayout mutation evidence gap and its fix

Comparing builds settles the "was the callback ever reached" question. Package
`dpis-diagnostic-com.tencent.mobileqq-20261113-224943-20261113-224956.zip` runs
build `2.3.3-debug.r759-b05d2af8` and contains 58 `(system)` lines, including a
`relayout-dispatch` `mutation_result` with `changed=true` and
`frame{widthPx=0,heightPx=0}` -> `frame{widthPx=1080,heightPx=2376}`, plus the
matching `mutation outcome` with `fields=viewport`. Packages captured after that
(`230508` on r760, `233256` and `233329` on r767) contain zero `(system)` lines
even though the same reader and filter produced 58 for r759. The reader is
therefore not the discriminator.

The discriminating condition is inside the hook. `recordCallbackEvidence` returns
early unless `RuntimeTransport.isCaptureAdvertised()` is true, and
`HookLog.logRuntimeEvidence` repeats the same gate. A marker published by the app
process is not guaranteed to be visible to the already-running system_server, so
the relayout mutation stages can be dropped precisely when a window-transition
regression needs them. That is now covered by
`RelayoutMutationEvidencePolicy`: when the marker is invisible, only
`relayout-dispatch` `mutation_attempt` and `mutation_result` are emitted, and
only while logging is enabled. Every other entry and every other stage keeps the
previous behaviour, and marker-visible sessions are unchanged. Verified with
`RelayoutMutationEvidencePolicyTest`, `MutationPolicyTest`, and
`EnvironmentWriteSurfaceMatrixTest` on both the Modern and Legacy variants. This
adds observability only; it does not change the relayout write itself, and the
frame rewrite recorded by r759 remains unvalidated on a device for the current
build.

A first device attempt on build `2.3.3-debug.r772-b05d2af8`
(`dpis-diagnostic-com.tencent.mobileqq-20261114-005903-20261114-005911.zip`)
still produced zero `(system)` lines, and Perfetto proved the hooks were live:
the trace contains `SWIPE_TO_RECENTS` and `LAUNCH_FROM_RECENTS`, and
system_server JIT-compiles `RelativeViewport.resolve`, `HookLogGate.shouldEmitLog`,
and `PackageNames.findRecursive`. The first policy version was therefore wrong:
it still required `DpisLog.isLoggingEnabled()`, but in system_server that switch
is itself derived from diagnostic capture state, so it reproduced the same
blindness. `RelayoutMutationEvidencePolicy` now ignores the global log switch for
`relayout-dispatch` `mutation_attempt`/`mutation_result`; volume stays bounded by
the per-entry interval in `HookLogGate`. Non-diagnostic cost is at most one
relayout mutation line per 1200 ms.

### 2026-11-14 warm-start flash root cause: split configuration planes

The post-proceed change removed the repeated `changed=true`, but the flash
remained because two system_server objects kept different configurations for the
same app:

```text
config-dispatch (ActivityRecord)  after cfg = 428x942@404   projected
relayout-dispatch (WindowState)   after cfg = 360x792@480   base value
```

`EnvironmentWrite` gated the configuration write on `applyDisplayViewport`
(`SCOPE_DISPLAY` only), so a window-scoped relayout wrote the frame but never
the dp/density. On each warm start the framework compared the projected
ActivityRecord against the base-valued WindowState, concluded the configuration
had changed, and replayed the starting window. That replay is the mask the user
sees.

`applyWindowViewport` now allows `SCOPE_WINDOW` entries to write dp/density as
well. Window geometry ownership is unchanged: relayout still writes the frame,
and the configuration now travels with it instead of staying at the base value.
Verified by `relayoutWindowCarriesProjectedConfigurationWithoutChangingItsFrame`
plus the existing surface matrix and mutation policy suites.

The QQ capture on build `2.3.3-debug.r789-b05d2af8`
(`dpis-diagnostic-com.tencent.mobileqq-20261114-2130.zip`) confirms the fix on a
real target: `relayout-dispatch` now reports `cfg=504x1109@343` instead of the
base `360x792@480`, so both planes carry the projected value.

That capture also exposed the next defect. Two of its three `changed=true`
relayouts started from `cfg=0x0@0`, a transient empty configuration belonging to
a window being rebuilt. Projecting that state turns an invalid configuration into
a valid one, which the framework reports as a change and answers with another
starting-window replay. `applyConfiguration` now refuses to project when
screen width, screen height, or density is non-positive; the next real dispatch
carries the target. Verified by `emptyTransitionConfigurationIsNotProjected`.

### 2026-11-14 warm-start reload: the Configuration write itself is the cause

The user clarified the symptom: on every warm start the app appears to reload
its page, and a browser reloads the whole site. That is an Activity recreation,
not a starting-window replay.

`config-dispatch` is `ActivityRecord.updateReportedConfigurationAndSend`, the
authoritative path that delivers configuration to a running app. DPIS wrote
`screenWidthDp`, `screenHeightDp`, `smallestScreenWidthDp`, and `densityDpi`
there. The last two flip `CONFIG_SMALLEST_SCREEN_SIZE_CHANGED` and
`CONFIG_DENSITY_CHANGED`; an app that does not declare them in
`android:configChanges` must be destroyed and recreated, which is exactly what
reloads a WebView.

`docs/font-routing.md` already documents this mechanism for `fontScale` and made
`FONT_SCALE` launch-only for that reason. The viewport projection had never been
given the same treatment, so it kept forcing recreation.

The projection now follows the font rule:

- `EnvironmentWrite` writes the framework Configuration only for
  `launch-activity-item`/display-content entries, never for
  `config-dispatch` or `relayout-dispatch`;
- `relayout-dispatch` still owns frame geometry, which does not drive
  recreation;
- `HookExecutionPlanner` enables the app-process Resources read route for every
  enabled viewport mode, not just `compat`, so the app still reads the projected
  dp/density;
- `ResourcesImplOverrideEngine` only defers to system_server when the
  configuration already carries the published result, so the projection always
  has an applier.

Accepted tradeoff, identical to the documented font tradeoff: the framework
`Configuration` keeps the system base values, while the app reads the projected
values through Resources. Avoiding recreation is worth more than config/metrics
consistency, and the two are now aligned rather than split across planes.

### 2026-11-15 projection must ride ResourcesImpl, not the read route

The first device run exposed the cost of that change. The QQ capture
(`dpis-diagnostic-com.tencent.mobileqq-20261115-0002.zip`, build r810) showed
scroll and click jank with these counters:

```text
resources_lifecycle_snapshot          up to 20 per second, 56 distinct Resources identities
resources_read_display_metrics_override  applied=0
ResourcesImpl records in lsposed-log   0
```

The read route was doing all the work and applying nothing. Its reuse cache sat
behind `resolveContext` (cross-process marker read) and
`ViewportLaneResolver.resolve`, so even a cache hit paid both first. With a 1 s
TTL it never settled during scrolling.

An attempt to move the cache ahead of ownership resolution broke
`systemOwnedMetricsAreResolvedBeforeAnyCachedProjectionIsReused`: when metrics
already carry the published system_server result, ownership must win over a stale
cached projection. That ordering is correct and was restored.

The real defect was the injection point. `resourcesImpl` was enabled only for
font work (`resourcesWrite || hasResourcesFont`), so `system` viewport never
installed `ResourcesImplHookInstaller` and every read re-resolved ownership and
lane. Now:

- `resourcesImplHookEnabled` includes enabled viewport, so `ResourcesImpl`
  carries the projection with its per-identity configuration cache;
- the read route keeps viewport handling only for `compat`, whose contract is a
  read-time rewrite, and no longer duplicates resolution for `system`;
- `REUSE_TTL_NANOS` widened to 10 s as a safety net only, since correctness comes
  from the generation/configuration/source signatures in the cache key.

The tradeoff stays the same and so does the anti-recreation guarantee; this only
moves the work to the layer that can cache it.

### 2026-11-15 scope evidence must be identical on both sides

The QQ capture on build `2.3.3-debug.r823-b05d2af8`
(`dpis-diagnostic-com.tencent.mobileqq-20261115-0758.zip`) showed projection
writes that disagreed with the window they described. Measured values:

```text
2376px / 404dpi = 941dp   the real ViewRoot frame, unchanged for the whole capture
2379px / 404dpi = 942dp   the published VirtualDisplayState rectangle
2208px / 404dpi = 874dp   the content area after system bars
1920px / 404dpi = 760dp   a smaller window
```

Two separate scope decisions read the same configuration differently:
`ViewportSourceSnapshot.fromConfiguration` classified it from dp values alone and
saw a display, while `WindowScopeResolver` on the write side also had the bounds
and saw a window. The display verdict then satisfied
`matchesCurrentVirtualDisplay`, so the resolve path returned
`current-virtual-display-target` before ever reading the system marker, and the
window height was recomputed from content-area pixels (942 -> 874).

Both are now fixed at their own layer:

- `fromConfiguration` accepts the recorded window bounds, so the read side uses
  the same evidence as the write side. The three-argument overload is kept because
  Java callers cannot use the Kotlin default.
- `sourceCoversVirtualDisplayPixels` rejects the display shortcut when the source
  reports a smaller rectangle. Unknown source pixels (0x0) are treated as absent
  evidence rather than a contradiction.

A third change that made `deriveWindowScoped` keep the configuration height was
implemented, measured, and reverted. The capture shows the real frame never left
1080x2376, so `874` was not a shrinking window: it was the projection of a
different measurement plane. The existing contract that a shorter window keeps its
own height is correct and was preserved.

### 2026-11-13 Visual post-fullscreen scale regression

The user supplied two QQ screenshots at the same `1080x2376` canvas size: an
initial-launch reference (`Screenshot_2026-11-13-22-55-11-57`) and a post-small-window
fullscreen result (`Screenshot_2026-11-13-22-55-21-28`). The second image visibly
uses a larger UI scale: the header/search controls and conversation rows occupy more
vertical space, so fewer conversations fit before the bottom navigation. This is
user-visible evidence of a post-transition scale regression, not merely a crop or
orientation difference.

The screenshots were taken several minutes after the `22:49` diagnostic capture,
so they cannot by themselves identify which callback caused the change. They do
match the observed class of transition: a small ViewRoot frame followed by a
full-screen frame while `WindowMetrics.getBounds` remains display-sized. The next
minimal validation should capture a before/after screenshot pair in the same
diagnostic session and correlate it with the exact `Configuration`/density source,
marker consume state, and `relayout-dispatch` result.

For comparison, the earlier 09:25 package contained one launch-activity-item
mutation from `360x736@480` to `428x942@404` with `1080x2376` target pixels,
but its two system-server mutation records had no session, correlation, or plane
fields. It also recorded `uid_missing` for activity-start, config-dispatch, and
relayout-dispatch. That older record is a useful route baseline, not causal proof
for the 22:29 transition.

Collection follow-up: the app-side LSPosed reader now scans the four most recent
module files and four most recent verbose files of each type instead of only the
newest file. This is intended to keep system_server evidence when target-app logs
rotate into newer files; it changes evidence coverage only and does not establish
route effectiveness. The focused Modern JVM reader test passes.

### 2026-11-02 QQ diagnostic 2036 display-pixel ownership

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

### 2026-11-02 QQ floating-window resource route remains installed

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

### 2026-11-02 QQ floating-window evidence enrichment

Status: pending-confirmation; the source entry contained no body.

### 2026-11-02 QQ dual-rectangle callback boundary

Status: pending-confirmation; the source entry contained no body.

### 2026-11-01 Floating-window configuration projection correction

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

### 2026-10-28 QQ font route window metrics re-projection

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

### 2026-11-01 QQ secondary window ownership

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

### 2026-11-02 Window configuration without WindowMetrics evidence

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
