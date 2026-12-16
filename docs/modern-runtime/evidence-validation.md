# Modern Runtime: Evidence and Validation

> Scope: device, multi-user, JVM, system_server, and inconclusive validation records.
>
> Evidence level is preserved per record. A code or JVM result does not establish device or performance verification.

## Evidence Contract

- Preserve the distinction between source/code evidence, JVM evidence, device evidence, and mixed or inconclusive evidence.
- Keep event dates separate from record/update dates.
- Retain failed and partial runs when they explain route boundaries.

Device, multi-user, JVM, system_server, and inconclusive evidence records.

### 2026-10-19 Multi-user configuration delivery probe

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

### 2026-10-19 P1 local-authority device verification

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

### 2026-10-20 P1 remote snapshot source and value verification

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

### 2026-10-20 User 999 Chrome without app-process entry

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

### 2026-10-20 Modern system_server per-user gate feasibility experiment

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

### 2026-11-12 compat fixed-point input gate

The shared app-process viewport read path now treats non-positive metrics geometry as invalid viewport input. A `DisplayMetrics` value with `widthPixels <= 0` or `heightPixels <= 0`, or non-positive/non-finite density values, is passed through without viewport projection, cache insertion, or baseline replacement. Font-only handling remains separate. This prevents an uninitialized `0x0` metrics object from becoming a compat source and causing later source-change resolution.

The diagnostic report now prints both requested and effective viewport mode. `auto` is system-first when system hooks are enabled; only an explicit `compat` capture proves the app-process fixed-point route. The new guard is covered by callable Resources/cache tests. It is not a performance claim; device A/B or Perfetto evidence is still required.

#### Compat ownership and invalid-source boundary

Compat app-process projection rejects zero or negative geometry and non-finite or
non-positive source density values without mutating the baseline or projected
cache. Invalid callbacks pass through and emit only low-volume audit evidence.
When a process snapshot freezes `APP_PROCESS + COMPAT`, `ResourcesImpl` callbacks
retain that owner without re-reading store or marker ownership; `SYSTEM_SERVER`
and `UNKNOWN` behavior is unchanged.

### 2026-11-18 QQ 9.3.80 compat Configuration projection bisection

Status: device captures plus the user's qualitative visual comparison. The user kept the
same QQ page and reported the result for each route mask. No screenshot ruler or pixel
measurement was collected, so “normal”/“about 140%” remains a visual report, not a measured
scale. These runs do not establish performance.

| Run           | Disabled compat viewport routes                                  | User observation                                                 |
|---------------|------------------------------------------------------------------|------------------------------------------------------------------|
| 1             | ResourcesManager Configuration + ResourcesImpl projection groups | Appeared normal                                                  |
| 2             | ResourcesManager Configuration projection group only             | Normal                                                           |
| 3             | ResourcesImpl writer group only                                  | About 140%, abnormal                                             |
| 4             | ResourcesKey source only                                         | About 140%, abnormal                                             |
| 5             | Broad ResourcesManager config callback group                     | Normal, about 119%                                               |
| 6             | ResourcesManager global source only                              | About 140%, abnormal                                             |
| 7             | ResourcesManagerCreate source only                               | About 140%, abnormal                                             |
| 8             | ResourcesManagerActivity source only                             | About 140%, abnormal                                             |
| Final default | r1218 compat owner policy; no probe masks                        | User said it seemed normal, with limited side-by-side comparison |

The route-mask counters confirmed each requested experiment. The package measurements
also showed the same calculated target (428dp@404dpi) and no repeated @340/@285 ladder in
the normal and abnormal runs. This rules against the target formula as the discriminating
factor; the visual change tracked whether the compat ResourcesManager Configuration
projection was allowed. The production policy now disables that projection for compat
while keeping Manager hooks installed for font, lifecycle, resource creation and framework
integration. Creation may still copy its current Configuration density into mMetrics. See
`history.md` for the decision history and `resources-windowmetrics.md` for scope details.

## 2026-11-23 QQ PJZ110 r1428 visual and workload-verified regression

Device: OPPO PJZ110, Android 17, ColorOS V17.0.0, QQ 9.3.80, DPIS Modern 2.3.3-debug.r1428
(49dd4c02), ADB 192.168.5.130:5555. The no-touch runner is scripts/run_qq_viewport_regression.py;
parser tests are in scripts/test_qq_viewport_regression.py. Each scenario uses a unique Activity
label, matching marker label, screenshots, WindowManager dumps, run-as ZIP export, and ZIP
size/SHA-256 verification.

- Cold launch to first mini passed visually and in WindowManager evidence. The screenshot
  .tmp/qq-runner-cold-mini-2/mini-after-cold-launch.png shows QQ in the Oplus mini window;
  Embedded{FlexibleTaskCaptionView} is [759,144 - 1020,608] (261x464). The marker-backed ZIP is
  valid; manifest: .tmp/qq-runner-cold-mini-2/manifest.json.
- Mini to fullscreen restore passed independently. The mini screenshot
  .tmp/qq-runner-restore-2/mini-before-restore.png and fullscreen screenshot
  .tmp/qq-runner-restore-2/full-after-restore.png show content continuity. The bottom bar returns to
  the bottom because mini and fullscreen have different window aspect/visible regions; this is not
  evidence of content rescaling or a requirement that outer frames match. WindowManager reported
  qqTopResumed=true, mWindowingMode=fullscreen, and no FlexibleTaskCaptionView; manifest:
  .tmp/qq-runner-restore-2/manifest.json.
- Mini resize is now visually and geometrically verified. Using the user-specified left-bottom
  gesture, a longer drag from (759,608) to (450,950) changed the stable Oplus frame
  from [759,144 - 1020,608] (261x464) to [580,144 - 1020,926] (440x782); three delayed WindowManager
  samples agreed on the enlarged frame, and the before/after screenshots are
  .tmp/qq-r1428-resize-left-bottom-more/before.png and
  .tmp/qq-r1428-resize-left-bottom-more/after-0.png. The marker-backed session was
  `9ede621a-bf97-4cb6-b030-7a64ddf3ee5f`. Earlier shorter gestures were insufficient or hit
  transition paths; they are retained as rejected attempts, not contradictory results. This is
  visual/bounds evidence, not a route-log or density-only claim.
- Same-mini-frame visual A/B remains the scale evidence: r1424 physical and 110% screenshots use the
  same Oplus mini bounds and show different content density; .tmp/qq-channel-mini-physical-r1424.png
  and .tmp/qq-channel-mini-110-r1424.png. Mini/full row counts are not compared because their
  visible window aspect/region differs.
- Marker-backed Perfetto analysis found the QQ cold-start first Choreographer frame at +1.776s after
  process start. A 1.832s frame had about 1.495s main-thread Running, 278ms Sleeping, 29ms runnable,
  and 25ms uninterruptible I/O-wait overlap; its named slice was Choreographer#doFrame ->
  traversal -> layout, with 32.9ms Resources theme monitor contention. The mini-to-full workload
  contained 266 frames and 10 deadline misses/jank frames, maximum overrun 16.7ms; its main thread
  was about 3.74s Sleeping, 1.01s Running, and 178ms Runnable. This identifies startup/UI scheduling
  cost and a short restore transition gap, but not a proven DPIS root cause.

Status: Modern cold-mini, user-specified mini resize, and restore are visually and marker verified.
Legacy cold-mini and restore are also device-verified; the shared runner/build path is covered.
Perfetto identifies startup/main-thread and restore transition costs but does not prove a DPIS root
cause, so no additional shared viewport code change is justified by these captures alone.

## 2026-11-24 QQ 110% COMPAT full-screen scroll package

The user supplied `dpis-diagnostic-com.tencent.mobileqq-20261124-1116.zip`, an explicit Modern 110%
COMPAT cold-start/full-screen channel-scroll capture. The archive contains `diagnostic.txt`,
`timeline.tsv`, `module-effects.tsv`, `dpis-log.txt`, and `lsposed-log.txt`, but no Perfetto trace.
Its `[automation-workload]` section says `state=unavailable`, `reason=no_marker_stream`; the
app-process transport log shows `AccessDeniedException` on its first attempt to append
`/data/local/tmp/dpis-feedback-diagnostic/<session>-runtime-events.jsonl`. Although early
process-entry telemetry saw the marker/property, the runtime event stream could not be written, so
the later aggregate is not strict marker-bounded evidence.

The package reports QQ main-process font resource snapshot/resolve calls at 127 each; only two calls
per font route were timed, with sampled p95 of 2us and 7us and resolve max 224us.
`resources_read_display_metrics_override` reports 15 calls, all skipped, with no measured call
duration. The audit counters include 25,711 `viewport.read_assert/from=441_to=436`, 503
`metrics_source_changed`, 39 `INVALID_SOURCE`, and 3 `rejected_geometry`; target projection settles
from the initial invalid 0x0 configuration to the 110% display result (436 dpi). These counts
identify repeated QQ source-Metrics changes and startup geometry that DPIS rejects, but do not give
per-frame CPU time or prove a scroll-jank cause. No FATAL, ANR, OOM, or target-process death entry
was found in the supplied logs.

The user reports that initialization is somewhat slow but later full-screen scrolling is acceptable.
No code change is justified from this package alone: keep COMPAT scope/baseline behavior intact, and
do not treat `APPLIED` or high audit counters as elapsed time. A useful next optimization test is to
isolate whether the repeated 441-to-436 correction occurs on QQ's main thread during cold
initialization, then compare COMPAT with the already-supported SYSTEM resource-creation route while
checking cold-mini, resize, and restore. First repair the diagnostic transport write permission so
the next package has an available marker stream and include the Perfetto trace; without those, no
causal performance comparison is available.

Source review explains why the writability report can disagree with the actual append:
`RuntimeTransport.isWritableEventPath` accepts `File.isFile && File.canWrite()` and caches the
result for one second, while the writer later performs `Files.write(..., APPEND)` and only then sees
`AccessDeniedException`. The session setup creates the file as root with mode 0666, so this is
consistent with a mandatory-access-control denial, but device SELinux labels/status were not
available to prove that. Do not replace the preflight with a filesystem write on each hook callback;
any diagnostic transport change must keep probing off the QQ callback and be validated on-device.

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

The app-process viewport uses `AppProcessDensityProjection` as its projection
boundary. It resolves the configured result from the frozen process generation and an
immutable DISPLAY baseline, then projects Configuration and `ResourcesImpl.mMetrics`.

Compat and system have distinct viewport owners:

- `compat` is APP_PROCESS-owned in Modern and Legacy. ResourcesManager hooks remain
  installed for font handling, lifecycle observation, resource creation and framework
  compatibility, but the shared callback gate disables their independent viewport
  Configuration projection. A resource-creation callback may still copy the current
  Configuration density into a new ResourcesImpl.mMetrics; it does not resolve a new target.
  ResourcesImpl is the primary projection boundary, while Resources read and default
  Display consumers preserve the same published density. Display density synchronization
  does not change physical pixel dimensions, and window geometry remains a separate scope.
- `system` and effective `auto` remain system_server-owned. ResourcesManager and
  ResourcesImpl app-process behavior are fallbacks subject to the frozen owner, marker,
  scope and settled-result gates.
- Planner flags decide which hook families are installed. The shared Manager owner gate
  decides whether a callback may project Configuration; this is a route-level ownership
  decision, not a global callback lock. Compat remains APP_PROCESS-owned and has one
  configuration projection boundary; Manager font/lifecycle/resource-creation integration
  stays installed.
- Display density is consumed only from a generation-bound DISPLAY result. UNKNOWN
  callbacks do not derive a viewport, and WINDOW callbacks do not inherit display density.

The dated route matrix, package counters, and qualitative device reports are archived in
[`history.md`](modern-runtime/history.md) and
[`evidence-validation.md`](modern-runtime/evidence-validation.md). They support the current
owner choice but do not establish a measured 119% ratio or a performance improvement.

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

## 2026-12-02 r1924 dual-flavor static verification

The final local run of `:app:testAllDebugUnitTests :app:assembleModernDebug :app:assembleLegacyDebug`
passed. The Modern XML report directory `app/build/test-results/testModernDebugUnitTest` contains
2,313 tests with zero failures, errors, or skips. The Legacy directory
`app/build/test-results/testLegacyDebugUnitTest` contains 2,320 tests with zero failures, errors,
or skips.

Both APKs are version `2.3.3-debug.r1924`: Modern
`app/build/outputs/apk/modern/debug/app-modern-debug.apk` (SHA-256
`b3a41806e0b271ef8c68dbc595f8c793074f4ed3db4af5d77705d57b7766d9ba`) and Legacy
`app/build/outputs/apk/legacy/debug/app-legacy-debug.apk` (SHA-256
`654223cc77798ca446060a11e59cee77774f601a100fa00f23bf43326de27175`). The packaged Modern entry is
`io.github.kwensiu.dpis.entry.ModernHookEntry_YukiHookXposedInit`, with YukiHook min/target API 102,
`autoHotReload=true`, and scope `system`. The packaged Legacy entry is
`io.github.kwensiu.dpis.entry.LegacyHookEntry_YukiHookXposedInit`.

No authorized `192.168.5.*` device was online after the build. These results establish JVM, APK build,
and package-metadata validation only; installation and runtime behavior were not verified.
