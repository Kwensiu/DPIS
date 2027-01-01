# Modern Runtime: Diagnostic Runtime

> Scope: Diagnostic workload markers, runtime timeline, and structured/raw evidence boundaries.
>
> This is a living investigation document linked from `docs/modern-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

## Feedback recording and transport ownership

The shared DPIS coordinator arms the configured timer at capture start. An
unconfirmed launch at the deadline fails startup. If an earlier stop wins
while the target is starting, collection stops before the worker waits for
the launch result. Only a successful launch can trigger the automatic report
notice or hand a result to the ZIP builder. On failure the worker deletes
the exported trace. A cancelled attempt delivers neither outcome.

The debug automation host records `start_unavailable` before releasing the
session and screen wake lock. To verify on a device, stop a capture while
the target is launching, let the launch fail, then start another capture
in the same DPIS process. The second run must get a new session ID.

Snapshot and cancellation both check the transport path from startup before
detaching. A stale snapshot returns unavailable without reading or deleting
the replacement file. Cancellation queues root cleanup after detaching. Within
the DPIS process, `RuntimeTransport` serializes publication with the entire
snapshot or cancellation shell command. This prevents a new publication
between an ownership check and the corresponding removal. Cleanup targets
the old event path and clears `active-session` and `debug.dpis.diag.session`
only when the path and session ID respectively still match. The next
background start may wait for that command. This is a process-local
guarantee. Verify cross-process visibility and root latency on a device.

## 2026-11-29 QQ desktop cold-start lifecycle repair

Status: active route correction; Modern device evidence is complete for startup/resource projection,
while workload/performance evidence remains unverified.

The shared RuntimeCoordinator previously treated an app-process install requested during
MODULE_LOADED as complete even when that event had no app class loader. Modern PACKAGE_READY then
suppressed the only install decision that had the target class loader, so an ordinary QQ desktop
cold start could reach the target process without a complete ResourcesManager/ResourcesImpl route.
The coordinator now records whether the completed app-process install had a class loader. A later
package-ready event may perform exactly one class-loader-bound补装 when the earlier install lacked
one; once a class-loader-bound install completes, duplicate package-ready installs remain
suppressed. HOT_RELOADED also clears this marker with the app-process retry state.

JVM RuntimeCoordinatorTest covers the product rule: an early class-loader-free install is retried
once at package-ready with a class loader, and a subsequent package-ready event does not duplicate
it. Modern and Legacy focused tests passed, followed by the complete unit suite and both Debug APK
assemblies.

On authorized PJZ110 / Android 17, installed Modern 2.3.3-debug.r1801 matched the local APK SHA-256
608ccdc...9ee09 (full hash retained in the run log). After stale debug transport cleanup
(debug.dpis.diag.session=none, active marker removed), the real path force-stop QQ -> HOME -> tap
desktop icon created QQ PID 15239. The fresh log shows onPackageLoaded, onPackageReady, target app
matched, ResourcesManager hook ready (createHooks=9, keyHooks=1), ResourcesImpl hook ready, and
hooks installed (full). The same main process then applied ResourcesImpl projection with
targetMetricsDensityDpi=436, metricsDensityDpi=436, and 360dp -> 396dp / 736dp -> 810dp
configuration. The main activity was still SplashActivity at the 20-second sample; after an
additional wait it reached the QQ message list, captured at
`.tmp/qq-desktop-click-20261129-r1801-clean/screen-after-wait.png`. This proves the route and
usable-main-UI startup on the user path, but not loading, scrolling, interaction, or performance
equivalence.

The diagnostic marker/property was cleaned after capture; the device property read back as the
deliberate nonmatching value none. Evidence: .tmp/qq-desktop-click-20261129-r1801-clean/

## 2026-11-29 Relative-scale source normalization

Status: code fix and Modern route evidence complete; loading/scrolling/interaction/performance
equivalence remains unverified.

The width-mode observation is consistent with the route design: a fixed target width is resolved
once and then reused by ResourcesManager/ResourcesImpl creation. Relative-scale mode previously
re-read the already projected Resources source during app-process seeding. On QQ 9.3.80 this
produced a compound inverse result: the first projection was 360dp -> 396dp at 436dpi, then the next
seed treated 396dp at 436dpi as physical input and produced 436dp at 396dpi. The seeder now
recognizes only the matching projected-input signature (configuration density divided by the
requested scale equals the observed metrics density, with pixel consistency), normalizes it back to
the physical 360dp/480dpi source, and computes the same 396dp/436dpi target as width-mode. Normal
physical input is left unchanged.

The regression test covers 396dp/436dpi projected input and asserts that it remains 396dp/436dpi
instead of compounding. Modern and Legacy complete suites after this change passed: 2289 and 2296
tests, zero failures/errors/skips; both Debug assemblies passed. On PJZ110/Android 17, with
isKeyguardShowing=false and mDreamingLockscreen=false, the real QQ launcher cold start on Modern
2.3.3-debug.r1808 logged sourceNormalization=projected-input->physical and
result=wDp=396,hDp=810,swDp=396,dpi=436; no 436dp/396dpi result was observed. The run still ended at
SplashActivity, so this confirms route math and lifecycle behavior, not the full main-screen
workload or performance claim. Evidence: .tmp/qq-desktop-click-20261129-r1808-seeded-fix/

A later user reproduction showed that opening the hook-chain page, selecting Compat again, and
saving made the next QQ launch apply the viewport. This exercises the save-time local snapshot
reload and runtime publication path, but did not by itself prove an ordinary-restart replay defect.

Follow-up on PJZ110/Android 17 with Modern 2.3.3-debug.r1813: after the user saved Compat, a normal
force-stop -> HOME -> explicit QQ launcher start was captured with isKeyguardShowing=false and
mDreamingLockscreen=false. The fresh cold-start log contained MODULE_LOADED and PACKAGE_READY
matches, ResourcesManager hook ready, ResourcesImpl hook ready, full hook installation, and an
app-process seed normalized from 360dp/480dpi to 396dp/810dp/436dpi. No 436dp/396dpi reverse result
occurred. This run does not reproduce the ordinary restart route failure, so no separate replay code
change is justified from current evidence. QQ remained at SplashActivity at the 30-second sample;
full loading, scroll, interaction, and matched performance remain unverified. Evidence:
.tmp/qq-after-compat-resave-20261129-final/

## 2026-11-30 QQ 109% cold-start route confirmation

Status: 109% route startup and viewport math confirmed; the claim that 111% is the minimum effective
value is not supported by this capture. Loading, scrolling, interaction, and performance equivalence
remain unverified.

After explicitly starting the installed DPIS module launcher, the authorized PJZ110 / Android 17
device was checked with isKeyguardShowing=false and mDreamingLockscreen=false. QQ 9.3.80 was
force-stopped and launched through com.tencent.mobileqq/.activity.SplashActivity. Persisted
configuration read back as scale_milli_percent=109000, scale_permille=1090,
target_type=relative_scale, and mode=compat. The fresh QQ process then emitted target matching for
both MODULE_LOADED and PACKAGE_READY, ResourcesManager/ResourcesImpl readiness, full hook
installation, and the app-process seed:

source=wDp=392,hDp=801,swDp=392,dpi=441 -> result=wDp=427,hDp=873,swDp=427,dpi=405

This is direct evidence that 109% can enter the complete route and produce a non-identity result. A
prior 109% attempt without restarting the DPIS module had no DPIS target/hook events and is invalid
as negative evidence; plain logcat absence alone is not treated as a route failure. Evidence:
.tmp/qq-scale-109-after-module-restart-20261130/

Diagnostic markers, workload evidence, runtime timeline, and structured versus raw logs.

### 2026-11-09 Diagnostic workload markers

The debug-only `DiagnosticAutomationMarkerReceiver` records external workload
boundaries in `diagnostic-automation-status.txt`. Codeg/ADB automation owns the
actual gesture injection and sends `AUTOMATION_WORKLOAD_START` immediately
before the fixed scroll window and `AUTOMATION_WORKLOAD_END` immediately after
it. The receiver does not touch runtime hooks, resources, font settings, or
viewport behavior; it only makes the frame-analysis window explicit.

#### 2026-11-09 A window must be validated against its own capture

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

### Feedback Diagnostic Runtime Timeline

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
`MutationScheduler` decision boundary. Paint/TextPaint fallback and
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

### 2026-11-13 QQ controlled capture: restore API 37 layout observability

The controlled QQ capture reached the app route and resolved
`relative_scale:119000` to `SYSTEM_SERVER`, but the app-process ViewRoot probe
failed before installation because the device's Android 17/API 37 framework
exposes `ViewRootImpl.performTraversals(long)`, while the resolver requested the
legacy no-argument signature. Other app probes installed, so this was an
observability gap rather than proof that the viewport route failed. The resolver
now accepts both signatures and prefers the legacy overload when both exist.

The same capture showed `markerVisible=false`, `propertyVisible=true`, and an
empty runtime event path. The manual collector set the session property but did
not publish `active-session`, so app-process structured events could not be
correlated. The collector now creates a session-specific event file, publishes
the marker, and removes marker/property state only when they still belong to its
session. This remains diagnostic tooling behavior; it does not change viewport
ownership or mutation policy.

## 2026-11-24 Debug automation component boundary

After an OPPO PJZ110 reboot, the device PackageManager stopped resolving
DiagnosticAutomationActivity even though the local Modern APK, pulled device base.apk, and merged
binary manifest all contained the Activity and its class. The marker receiver remained resolvable.
Full uninstall/reinstall, Modern/Legacy comparison, an explicit debug action intent-filter, and root
component-enable attempts did not restore Activity launch; both flavors showed the same device-side
failure. The device was left with the Modern APK installed. This is a
diagnostic-entry/PackageManager blocker, not evidence about viewport behavior; no Modern performance
conclusion is drawn from the failed post-reboot runs.
## 2026-12-07 App-process viewport intent and registration receipt evidence

The selected app-process viewport intent is resolved by the Modern adapter and records the
effective resource, display, and compat routes before registration; observer hooks such as
`viewportProbe` and `resourcesProbe` are not viewport effect routes. The intent carries an
immutable capture-attempt identity. Modern `registration/receipt` events are emitted only for
native `HookBuilder.intercept` calls made directly on the selected-intent installation thread
while `HookPlanRunner.run` is synchronously active. Reentrant registrations from hook callbacks,
including calls through a captured backend after the plan scope closes, do not inherit that
parent attempt identity. Eligible direct calls preserve the existing `handle_returned` or
`intercept_threw` outcome and executable identity. A returned handle proves only that the native
registration call returned. Later callback and mutation events remain independent runtime-effect
evidence grouped by their own session, package, and process fields; they are not attributed to a
specific receipt. Zygote and system-server registrations are not labeled as target app attempts.
