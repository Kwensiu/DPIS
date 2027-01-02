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

### App-side per-package property publication

Save, clear, pre-launch sync, and recovery serialize property writes per Android
owner and package. Full syncs read the owner's persisted settings under the
package lock and publish Viewport, font, hook domains, and applicable WeChat DPI
in a single root command. Font-scale-only syncs leave the independent typeface
mirror intact. Restore clears recheck package membership under the same lock,
and the first-install scan takes exclusive access for its owner. A package
batch stops at the first failed property write. Local pending records preserve
whole-package, font-scale, and typeface clears independently of the configured
package list. Recovery reads current settings, acknowledges only the scope
that succeeded, and never schedules another recovery on its own failure.

Re-enabling an app from the app list, a batch action, or Quick Config queues
an immediate full sync for each successfully saved package. DPIS Start and
Restart run synchronous package publication before launching the target. A
launcher outside DPIS can still start the app before the asynchronous sync
finishes, especially when the root command is delayed or fails. HyperOS native-proxy
preparation is required before restarting a configured candidate app. A metadata
query failure is reported and cancels the restart; a confirmed non-candidate or an
app without active stored configuration does not require preparation.

Both debug configuration entry points require `android.permission.DUMP`.
Debug viewport and font-scale edits publish the committed store to remote
preferences and sync the package properties. Clearing the last property can
make module load and hot reload consult the remote snapshot. A requested
automatic restart requires a successful save and both deliveries. Failure
keeps the local edit and logs the failed stage. A restart-only request
requires no publication.

### API 102 Yuki entry migration (debug build and partial device evidence)

ModernHookEntry requests min/target API102 and AUTO reload, registers official Yuki framework
lifecycle callbacks in onInit, and delegates to `runtime.modern.ModernRuntime`/RuntimeCoordinator.
ModuleMain and API101 fallback are removed; shared installers consume framework-neutral
HookBackend/HookCapabilities. `runtime.modern.ModernRuntime` converts lifecycle events while shared
`runtime.installation` owns configuration, pure install selection, execution and package-ready
supplements. `runtime.modern.ModernReloadSession` owns saved-state conversion and old-handle handoff.
The replay owner is the last package that completed app hook installation.
A matching package-ready event can supply its missing loader and application
info even after a skipped secondary package cleared the current install attempt.
A replacement loader needs a successful install to take ownership. Reset and
replay discard the previous binding.
Typeface package-ready and hot-reload supplements publish a capture-gated attempt separate from
the flavor-resolved viewport installation intent, after their process and config gates. Modern
viewport intent records resource, read-policy, system Display/WindowMetrics, compat density, and
QQ manager-metrics supplement selection before registration. Observer-only `viewportProbe` and
`resourcesProbe` hooks are not viewport effect routes. Only synchronous native
`HookBuilder.intercept` return/throw receipts share the install attempt; callback-nested
registrations, retained backends after scope closure, and runtime callback/effect evidence remain
independent. QQ manager-metrics invocation/registration receipts remain separate actual-attempt
evidence, distinct from the pre-install intent and later viewport-owner effects.

Modern Flutter typeface candidates preserve the requested TTC face by extracting that face to a
standalone SFNT before native configuration. Early app-process installation and package-ready
replay may run before `ActivityThread.currentApplication()` is available. In that case the
Flutter typeface installer waits on the existing `Application.attach(Context)` lifecycle point,
uses the supplied target-process Context cache directory, and runs queued startup/package-ready
resolution through the same candidate resolver. Application cache remains preferred when
available; the captured Context contributes only its cache path. Hot-reload reset advances a
lifecycle generation, clears the captured path and pending actions, and prevents in-flight attach
callbacks or dispatched actions from publishing state after reset. Device verification must check
cache-file write and Typeface validation separately from native-ready, asset-hit, and rendered-face
evidence.

The r70 RustDesk capture confirmed Context cache use, TTC face 1 extraction/write (206,804 bytes),
Typeface acceptance, and an absolute-path `System.load` success before two LSPosed callback errors.
The error records identify `LspModuleClassLoader` but omit the throwing callback's stack and JNI
method; they do not prove the library was absent or that class-loader association was the cause.
Flutter JNI diagnostics now record the call stage, caller/JNI-owner classes and loader identities,
and retain full throwables. Repeat on-device to distinguish runtime-load notification from generic
status callbacks before changing library-loading strategy or declaring Flutter face/render success.
The Home Hook reload action uses the libxposed service 102 running-target query, then submits a
hot reload to each returned target. The service exposes no separate framework hot-reload bit.
Its query and per-target callback provide capability and completion evidence. After attempting
submission, DPIS posts a count-only ongoing notification and waits once for up to 30 seconds. The
notification reports each target response and is replaced with a result notification; inactive or
unsupported states are also reported there. The terminal result includes a representative failure
category (refused, unsupported, already in progress, process exited, submission failed, or
unconfirmed) without naming target packages. Android 16 promoted ongoing display is requested when
available, but system eligibility and user settings control promotion. Without notification access,
DPIS continues the operation and shows a one-time permission hint. The
`ModernHookEntry` and `ModernReloadSession` lifecycle own the runtime handoff.

After the user confirms Restart scope, Modern reads the enabled module's current app scope once
through `XposedService.scope`. Scope changes made while it runs take effect on the next operation.
The public LSPosed scope response omits `user_id`; the API contract alone does not establish how the
framework isolates scope by Android user.
Legacy has no scope service and reports the scope as unavailable without stopping apps. The operation
skips both the `android` system framework, which
requires a cold or hot reboot, and the running DPIS package. DPIS force-stops selected apps first,
then sends `TERM` to the verified SystemUI process if selected. The batch uses the signal command's
result and returns as soon as the command completes. A preparation notification appears while DPIS
reads the scope; once targets are known, count-only progress reports processed and stopped totals and
is replaced with a success or failure notification. Notification permission does not gate process
actions; when posting is unavailable DPIS continues and gives a one-time permission hint. Hook
reload and process actions use separate single-flight gates: duplicate operations of the same type are
rejected, but a Hook reload does not block scoped stop and vice versa. Android handles the relaunch.
Stopping selected processes requires root access. Feedback diagnostics require runtime property sync
before force-stop. Restart scope revalidates each target against its captured installation identity
before attempting to stop it; pending runtime property synchronization is not a prerequisite, and a
sync failure does not prevent stopping. The notification reports counts without per-app reasons. The
ordinary Start action can still open the app through its Android launcher intent after a sync failure.
The main editor and target launch serialize pending viewport and font writes for the same package.
Waiting for another write uses the same 12-second deadline as the property commands. A newer save
tracked by `PendingRuntimePropertySync` during a write remains pending until it has synced
successfully. Template and enable/disable asynchronous writes use the same owner/package lock as
startup synchronization, while the launch path force-registers a target when no editor pending
exists and performs the bounded startup sync. Persistent `persist.debug.dpis.*` fallback writes are best-effort; a failure does not
stop synchronization, while a live property write failure or timeout still aborts a target launch or
restart before its force-stop. QuickConfig writes properties outside this tracker, so an in-flight viewport command
with older settings can overwrite its newer value.
Before issuing force-stop, `ScopeStop` checks eligibility and
compares the UID, base APK path, native library directory, and last update time with the values
captured after confirmation. It skips a target if it detects an installation change.
An installation replaced after revalidation and before `ScopeStop` starts the root command
can still be force-stopped because the command targets the package name for the selected user.
Both SystemUI entry points check the foreground user, package identity, UID and Linux process start
time before signaling. The dedicated SystemUI sheet waits for a verified replacement process.
ROMs with a different SystemUI identity or lifecycle remain unverified.

The synchronous HookBackend contract returns a handle only after framework registration succeeds.
YukiHook1.5.1 public DSL catches installation failures; onHooked/onHookingFailure are no-ops. Its
returned handle cannot satisfy installed/once/retry semantics, even after a real PackageParam
exists. Therefore current handle-based Modern registrations use one minimal native API102 backend.
Stable IDs, arbitrary numeric priority, early module/package installation without a real context and
old-generation handle adoption are additional public gaps. Yuki owns generated entry, event dispatch
and AUTO lifecycle; full registration ownership remains blocked by these upstream capabilities. No
internal bridge, constructed PackageParam, cross-package context cache, delayed registration or
second framework session is used. Remove this boundary only when public APIs preserve receipt,
timing, identity, priority and replacement contracts.

Reload must reconcile old system-server stable IDs before cleanup; only a completed install marks
the coordinator installed. Yuki AUTO freezes previous managed callbacks but does not promise to
unhook every unmatched native frame. Do not claim complete handle removal or complete Yuki
registration ownership from AUTO alone. Resource calculations, stored mMetrics writes, route
ownership and fallback gates remain the existing product contract. Final suite, APK and device
evidence are recorded separately from source implementation.

Device observation on 2026-11-26, Android 17 / LSPosed 2.2.1 API 102: the final local Modern APK
(SHA-256 `bc8ede880fac58d49a6c11a2e8b959b3387a322d89a1b53b5a6430bc9bee0e1e`) matched the installed
base APK. The final Legacy APK also matched its installed pull
(`5312d947b1a5ddda45207536bbb604b4cff6a2ad7821c7d09ec58e4d696a9d60`). Both packaged flavors contain
exactly one generated entry and no ModuleMain; Modern metadata is min/target 102, AUTO true, scope
system. The complete debug suite passed 4,543 tests without failures or skips (2,268 Modern, 2,275
Legacy), and both Debug APK builds plus metadata audit passed. A clean final Modern launch reached
QQ `onPackageReady` and `package ready`; temporary QQ configuration was removed and semantic XML
comparison found zero changed pre-run keys and zero remaining QQ keys.

With a temporary QQ 110% COMPAT target, the new entry reached module/package lifecycle and installed
ResourcesManager/ResourcesImpl/Resources read hooks. An actual ResourcesImpl callback projected
360dp to 396dp, kept configuration density 480, and wrote target metrics density 436; subsequent
DISPLAY generation-1 reads hit the recorded decision. Reinstalling the identical APK preserved QQ
main PID 29612 and logged hot-reload begin, 19 old handles processed, replay and end for
main/MSF/qzone. This proves observed reload completion, not absence of every unmatched frame or
duplicate callback. Already-running hosts from the pre-Yuki entry reported an unsupported
handoff-state schema; the first migration requires a host restart.

The automated cold-mini runner timed out waiting for workload_started before executing its mini
gesture, so there is no valid marker-backed scenario or performance result. A later isolated
90-second session identified the dispatch boundary: ColorOS marked the diagnostic process
DEFER_BY_OPLUS / FROZEN, including an URGENT foreground broadcast. Bringing the automation Activity
back to the foreground immediately delivered the pending workload_started marker. The diagnostic
coordinator had incorrectly tied foreground-service startup to successful optional Perfetto
preparation; skipping Perfetto therefore also skipped process retention. The service request is now
independent of Perfetto and the trace-unavailable failure exit stops it. The next rebuilt Modern
candidate confirmed isForeground=true with Perfetto disabled and delivered
workload_started/workload_ended/stop_accepted. It then exceeded the runner's 105-second packaging
deadline. The eventual ZIP was hash-verified and workload-window evidence was retained, but its
packaging-to-package_ready timestamps differ by about 179 seconds; the later foregrounding
observation does not prove that export delay was entirely a freeze. Static review also found that
Session.buildPackage released foreground retention on the export thread before main-thread result
publication. Retention now lasts through that publication, with generation checks for cancellation,
shutdown and reentrant new sessions. The final rebuilt-device export check and actual export
duration remain pending. A longer timeout or a foreground broadcast flag alone is not a remedy.
Separate manual observations after reload show a live QQ mini window resizing from
(759,144,1020,608) to (585,144,1020,919), then fullscreen restore with no mini caption and QQ
top-resumed, with the same PID throughout. This is geometry/rendering/process-survival evidence
only. The temporary configuration was removed, QQ restarted, and semantic XML comparison found zero
changed original keys, zero remaining QQ keys and zero added non-QQ keys. Evidence remains in
ignored local .tmp/yuki-* artifacts, including installed-identity, active-logcat,
hot-reload-modules-full and manual-window captures. No performance improvement or SYSTEM route
validation is claimed.

Latest controlled sample against the final Modern APK used the same process-cold launch, 1.5 s
settle, 20 alternating 350 ms vertical swipes and 1 s settle: off rendered 1,479 frames with 7 janky
(0.47%), p99 12 ms and 2 missed vsync; on rendered 1,291 with 22 janky (1.70%), p99 18 ms and 8
missed vsync. Launch wall time was 1,918 ms off versus 1,760 ms on. This is one device sample, not a
general regression verdict, but it does not prove a jank improvement; the broad performance claim
remains open. The current cold-mini run produced the mini frame (759,144,1020,608) but timed out
waiting for package_ready, and the subsequent resize attempt timed out waiting for
host_backgrounded, so those runs are geometry/diagnostic-boundary evidence only.

### 2026-12-04 authorized cold-mini baseline: route evidence incomplete

Device `192.168.5.130:5555` (PJZ110, Android 17/API 37) ran the repository
`run_qq_viewport_regression.py` cold-mini scenario from the `68212c4b` worktree
with `--no-perfetto`. The run reached `workload_started`, `workload_ended`,
`package_ready`, and `target_stopped`; the exported ZIP was 16,347 bytes with
SHA-256 `18ca93e5d22c95bbf5416a8fa8d91d0ff10c25c57350ac2e41cea69a5a59f2f1`,
and `workloadAvailable=true`. QQ reached `onPackageReady`; the saved mini
caption frame was `(759,144,1020,608)`, and the screenshot showed a visible QQ
mini window over the launcher.

This is not a ResourcesImpl projection pass. The exported `timeline.tsv` and
`module-effects.tsv` contained QQ app-process lifecycle and font-route evidence
but no `viewport`/`ResourcesImpl`/`ResourcesManager` route or stored-metrics
write event. The post-run top-resumed activity was Launcher, so the capture
does not establish same-screen QQ content state beyond the visible mini-window
control. No scale write was performed. Re-run after installing a debug APK
whose identity matches the current source and after restoring/validating the
viewport diagnostic GET path; then cover cold start, mini entry, resize, and
fullscreen restore before changing the ResourcesRead fallback.

### 2026-12-04 Modern writer boundary sample at 150% COMPAT

After the 150% COMPAT cold-mini run, `diagnostic.txt` (not `timeline.tsv`)
contained repeated `resources_impl.replay_metrics_boundary` records for QQ:
the incoming Configuration density was 480, the stored metrics density before
DPIS was 320, `dpis_after` reported `storedMetricsApplied=true` and storedDpi
320, and `framework_after` reported storedDpi 480. This confirms the centralized
writer ran at the DPIS callback boundary and the framework subsequently rewrote
the stored metrics. It does not establish visible content scale: the captured
activity dump was QQ `SplashActivity`, so this is route/callback evidence only.
The archive SHA-256 is `0a2301133bd83f267157474c8ea2aebaec7d6f3150d3e5e8937e6a910f46c2b4`;
its manifest reports a valid workload and mini caption frame.

The device's pre-run `dpi_config.xml` exposed a legacy QQ scale key at 150%
with no owner-scoped QQ viewport keys; the config GET returned mode `off` and
omitted scale. The debug setter migrated/saved owner-scoped values for the
capture. Restoring `off` through that setter clears viewport values by design.
The final GET verifies effective/stored mode `off`, but the old legacy-key
storage shape is not restored. No further viewport write was made. Treat the
runtime policy as restored to off; exact legacy storage-shape restoration is
unverified and must not be described as lossless. Before more device scenarios,
use a complete configuration backup/restore or extend the debug GET contract to
return absolute width, explicit scale presence, owner identity, and package
membership; do not infer those from the current GET response.

### Hooked Modern app-process policy preserves the configured system route

When Modern app-process hook installation is already executing, that callback is
evidence that the target process was admitted by the framework scope. The route
policy must not re-query the UI's `XposedService` handle and downgrade the
app-process plan merely because the handle is unavailable in that process. The
bounded `RuntimeConfiguration.hookedPolicy` path therefore preserves the stored
system-hook enablement for Modern while leaving `SystemScopeCoordinator`'s UI
and effective-state resolver, and all Legacy behavior, unchanged.

Status: `RuntimeConfigurationTest` and `SystemScopeCoordinatorBehaviorTest` passed
for Modern and Legacy debug variants under Gradle workflow
`b277f07abdfe2aa4adf19a62e0f9354a` (sequence 3, `exit_status=0`). This is
source/JVM evidence only; no device validation or rendered-route claim is made.

Stable or candidate route rules. Source status and verification limits remain inside each record.

### Frozen owner, baseline, and scope contract

The Resources getter hooks now capture one immutable viewport route context at installation:
package, process generation, owner, requested mode, mode, and target. Established callbacks no
longer resolve owner or compatibility mode from the store, probe system ownership, or switch writer
after a callback. SYSTEM is system-server-owned and explicit SYSTEM remains fail-closed; COMPAT is
app-process-owned. AUTO may retain an unresolved app-process compat candidate until a matching
system marker proves system ownership. The resolver follows the frozen `autoFallbackAllowed` bit for
that fallback instead of re-evaluating marker state. A new process generation installs a new context.

A display-scoped system record may resolve an unresolved SYSTEM owner for the callback that consumes
it. ResourcesImpl and ResourcesManager authorize that write from the validated record or manager
route and do not republish it as APP_PROCESS provenance; without a matching record, explicit SYSTEM
remains fail-closed.

Process-start display seeding registers an immutable source baseline bound to that generation and target. The projection accepts the baseline or the exact expected target output; a density/geometry input that is only a prior projected output is rejected instead of being used to reconstruct a source. Metrics reuse entries carry DISPLAY/WINDOW scope and strict source/generation checks; UNKNOWN never reuses or writes. Package-aware virtual-display reads no longer consume another package's global current result.

Near-fullscreen or inset-shaped geometry requires independent window evidence to establish
WINDOW ownership. Callbacks without that evidence retain a matching DISPLAY scope or remain UNKNOWN.

`WindowScopeKind.UNKNOWN` is preserved through `ViewportSourceSnapshot`; system mutation gates allow DISPLAY configuration/DisplayInfo fields, WINDOW frame fields, and no viewport mutation for UNKNOWN. JVM transition tests cover target freezing, projected-output rejection, package isolation, and DISPLAY/WINDOW/UNKNOWN cache transitions. These tests establish state-machine invariants only; device A/B remains required for any performance claim.
For an app-process viewport callback, a rejected rectangle gate is terminal for the viewport effect:
it does not publish a marker, settle a target, write `ResourcesImpl.mMetrics`, or mutate callback
metrics. Font-only scaled-density work may still complete. QQ COMPAT keeps viewport ownership in
`ResourcesImpl`; its package-aware plan disables the viewport `ResourcesRead` hook.
The rejected state must still reach the `ResourcesImpl.updateConfiguration` after-hook when a
system-marker mismatch clears the selected result; otherwise a cached decision can restore viewport
metrics after the framework update.
When COMPAT has a generation-bound settled target but a ResourcesManager creation callback has no
resource identity, the manager may apply that settled target to Configuration for non-window
callbacks. Without the settled target it remains fail-closed.
The rectangle gate decision is authoritative: `REJECT` never enters viewport apply, even when the
callback can be reshaped as inset content. Diagnostic host plan evidence uses the effective
system-scope state, so AUTO with system scope unavailable reports COMPAT and does not advertise the
QQ viewport `ResourcesRead` hook.

### Reuse the resolved Resources viewport route

After replay, an attached Activity can keep its Configuration without another
resource creation callback. On a settled DISPLAY miss with density drift,
a relative SYSTEM route may recover a fresh system-server DISPLAY marker
for the current target and generation. Recovery stays local to the getter
binding. Each reuse checks the live stored object, configuration dimensions,
density and pixel geometry, preserving the resource's own pixels. Independently
published targets retain their existing precedence and compatibility rules.
Marker reads are rate limited per binding. Removing app hooks does not
retroactively replace an Activity's system-delivered Configuration.

For a current DISPLAY projection, `DisplayMetricsReadIsolation` tracks repairs
by weak identity of the live stored metrics. The first correction returns the
original. A second correction from the same foreign DPI, or the same float
`density` at unchanged DPI, enables fresh copies while the target, generation,
scope and pixel dimensions remain valid. Later writes with another density
and stable reads keep that isolation. Font and pixel corrections alone never
establish it. If an invalid scratch result falls
back to current stored metrics, preserve their existing isolation without
counting a repair. System resources, windows, unknown scopes and font-only routes
are excluded. A new binding starts with no repair history.

The Modern `getSystem` callback disables viewport handling for its explicit
configuration and metrics reads even when the app has a viewport target.
With that gate closed, the metrics fallback skips app window bounds, stored
and published display projections, and generation target lookups. During
capture the configuration detector still reports window-scope misses and
lifecycle diagnostics can read display state. Owner resolution, transient
input checks and font scheduling remain active, including per-Resources
suppression when no target font override is selected.

ResourcesMetricsRead already obtains the process viewport snapshot before checking a system-server
relative-result marker. Marker-probe eligibility now comes from that same immutable route decision;
only callbacks before snapshot publication resolve the route from the backing store. This removes a
repeated store/mode lookup on established Resources reads while preserving SYSTEM ownership, the
guarded AUTO unresolved fallback, and keeping COMPAT out of system-marker ownership.

The marker still has to match target DPI and physical pixel dimensions before metrics are left untouched. ResourcesReadMetricsReuseTest continues to cover a system-owned window result winning over stale cached projection and an inset window rejecting display-scoped marker pixels. ProcessRuntimeSnapshotTest pins the SYSTEM/COMPAT/unresolved route eligibility matrix. This narrows one hot-path decision; it does not change viewport scaling semantics or establish a QQ performance improvement. Device A/B remains required.

### Generated launch lifecycle state machine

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

### App-process relative projection uses a stable source baseline

Status: Modern JVM behavior tests pass. Post-fix QQ device A/B is recorded below; it does not show a
material scrolling regression or improvement.

`AppProcessDensityProjection` records the source and result for Configuration and DisplayMetrics projections. When the same projected result is read again, the route returns without scaling it a second time. A changed Configuration geometry that still carries the prior projected density is converted back to the recorded source-density basis before calculating the new window result. DisplayMetrics uses the recorded source density with current physical pixel dimensions, so a changed pixel rectangle is recalculated while repeated reads remain at the same target density.

System-owned metrics that match the published relative result continue to stop at the existing ownership check. The source records survive in-process hot reload because framework objects may still contain the old projection; a process restart naturally establishes a fresh baseline. This prevents the observed app-process `404 -> 340 -> 286` ladder for repeated inputs, but does not prove a QQ performance improvement or replace system-server source/marker validation.

### Compat mode requires target app scope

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
  XposedService context. The API exposes no explicit target-user argument; its
  effective scope belongs to the calling DPIS Android user. Compat hooks in a
  clone therefore require the target package scope to be enabled through that
  user context (or another explicitly verified framework-supported mechanism).
  The primary-space instance cannot request user-999 scope through the current API.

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

Each call evaluates current evidence against one snapshot of detector order.
New custom detectors take priority. Re-registering a detector keeps its place.
If custom detectors and actual bounds are inconclusive, the same snapshot
runs in full (custom, ColorOS, generic), with `UNKNOWN` as the final fallback.

### Modern API 102 baseline

The former API 101/102 coexistence plan is superseded by the user's API 102-only Modern baseline.
The generated Modern entry declares min/target 102 and AUTO reload. API 101 is not a supported
fallback, and shared business routes do not get separate version-specific copies.

Stable IDs, replacement, previous-generation handles and reload remain API 102 framework
capabilities. They are used only where the real backend provides them; Legacy does not inherit them
by implementing the shared Hook contract. YukiHook public API gaps remain confined to the Modern
framework boundary, with actual callback and reload evidence required before declaring a route
effective.

The libxposed service dependency version is a separate publication/configuration API and must not be
mistaken for the minimum Hook framework API.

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
  +-- app/src/modern/java/io/github/kwensiu/dpis/entry/ModernHookEntry.kt
  +-- libxposed XposedModule lifecycle
  +-- runtime.systemserver.HookInstaller installation through XposedInterface
  +-- API 102 target enhancements are optional: stable hook ids and hot-reload
      callbacks run only when the host framework exposes the API 102 lifecycle

100-only
  |
  +-- app/src/legacy/java/io/github/kwensiu/dpis/entry/LegacyHookEntry.kt
  +-- legacy IXposedHookLoadPackage / IXposedHookZygoteInit lifecycle
  +-- LegacySystemServerHookInstaller
  +-- Legacy-specific WebView layout JS supplement

shared
  |
  +-- runtime.application.AppProcessHookInstaller
  +-- HookExecutionPlanner
  +-- runtime.resources.manager.ResourcesManagerHooker
  +-- runtime.resources.impl.ResourcesImplHookInstaller
  +-- runtime.resources.read.ResourcesReadHooker
  +-- viewport.platform.display.DisplayHookInstaller / runtime.window.WindowMetricsHookInstaller
  +-- ViewportModePolicy / EffectiveModeResolver
```

System-server route implementation classes now live under `runtime.systemserver`, split into stable
entry protocols and focused `hook`, `selection`, `mutation`, `viewport`, `diagnostics`,
`reflection`, and `process` responsibilities. The HyperOS Rust-process installer lives under the
existing `runtime.hyperos` package. Flavor entry points still use the same protocols; this is
package classification only, not a route behavior change.

## 2. Route Map and Ownership Model

Route trees, mode maps, hook boundaries, and cross-route matrices.

### Route Map

```text
Viewport mode
  auto
    -> system hooks enabled  => system-first candidate plus guarded compat fallback
    -> system hooks unavailable or ineffective => compat candidate owns the app result
    -> a matching system marker keeps system_server ownership; an unresolved route may
       project through the app process without publishing a system marker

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

WebView text zoom is installed by `HookPlanRunner` only when the planned `webview_text_zoom`
route is enabled. Android `WebView.getSettings()` still corrects the returned settings immediately;
it also resolves the concrete public `setTextZoom(int)` method from the returned runtime class and
registers that `Method` once. The base `WebSettings` setter remains hooked when concrete. Each
setter callback runs the original write first, then reapplies the current target under
`INTERNAL_UPDATE`; registration diagnostics include the runtime settings class and method declaring
class. Stable IDs are derived from the declaring method signature. During app-process hot reload,
old-generation handles are unhooked before `ResetAppProcessHooks`. The registry clears active targets
but retains successfully discovered concrete setter methods and their runtime settings classes;
replay re-registers each known setter, then installs the base setter and WebView getter hooks.
Preserve this discovery metadata across reset because applications may keep a `WebSettings` instance
without calling `getSettings()` again. A failed setter registration is isolated from the remaining
known setters. Legacy API 82 remains process-scoped and has no hot-reload callback. X5 remains on its
independent getter/setter route.

### Write-Entry Map (viewport)

Three independent app-process code paths can write a viewport projection. They are
installed and gated separately, so a change that opens one does not open the others.

```text
1. Configuration and stored-metrics writer
   runtime.resources.impl.ResourcesImplHookInstaller.applyDensityOverride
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
   runtime.resources.manager.ResourcesManagerHooker
     entry   ResourcesManager creation callbacks, plus ActivityThread seeding
     writes  Configuration, then mMetrics on the created Resources
     gate    HookExecutionPlanner: resourcesWrite = emulationEnabled || viewportEnabledBase
     note    this is what keeps one process from holding two densities

3. Metrics reader
   runtime.resources.read.ResourcesReadCallbacks.metrics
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

The following paragraphs preserve historical probe names from before the viewport migration. The
current owners are `ResourcesImplHookInstaller`, `ResourcesManagerHooker`, and
`ResourcesReadCallbacks`.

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
  +-- entry/runtime owners
  |     |
  |     +-- framework entry: app/src/modern/java/io/github/kwensiu/dpis/entry/ModernHookEntry.kt
  |     +-- lifecycle coordinator: runtime.modern.ModernRuntime
  |     +-- reload/handoff owner: runtime.modern.ModernReloadSession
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
                +-- runtime.resources.ResourcesHookPlanInstaller
                |     plan-based dispatch and debug gates for the ResourcesManager,
                |     ResourcesImpl, and ResourcesRead route handlers
                +-- runtime.resources.manager.ResourcesManagerHooker
                |     ResourcesManager.applyConfigurationToResources
                |     ResourcesManager.updateResourcesForActivity
                |     ResourcesManager create/get resource methods
                |     ResourcesKey override fill
                |
                +-- runtime.resources.impl.ResourcesImplHookInstaller
                |     ResourcesImpl.updateConfiguration
                |
                +-- runtime.resources.read.ResourcesReadHooker
                |     Resources.getConfiguration -> ResourcesConfigurationRead
                |     Resources.getDisplayMetrics -> ResourcesMetricsRead
                |     Resources.getSystem
                |
                +-- viewport.platform.display.DisplayHookInstaller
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
                |     runtime.resources.manager.ResourcesManagerHooker
                |     runtime.resources.impl.ResourcesImplHookInstaller
                |     runtime.resources.read.ResourcesReadHooker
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

### Imported Typeface File Fallback

After the font Provider fails, the app-process typeface installer tries the
catalog file and each published candidate until one loads. Published order is
exact-ID TTF, OTF, TTC, then the shared TTC for a face ID. Unreadable or unloadable
files do not stop later candidates. Every attempt preserves the selected TTC
index; failure of every candidate leaves the app's original Typeface unchanged.
The shared file loader uses `Typeface.Builder` without a fallback family. The Flutter native route uses the same catalog-then-published candidate order
and validates each candidate with `Typeface.Builder`. TTC candidates are
extracted to the requested standalone SFNT face before native configuration,
so the native Flutter asset path (which has no face-index parameter) receives
the requested face rather than implicitly using face 0. Startup and package-ready
both resolve through `FlutterTypefaceAssetResolver`; unusable candidates continue
to the next file. If none loads, the native replacement bytes are cleared so the
application's original asset remains active. A failed candidate does not leave a
stale native replacement active. Device validation on Flutter/RustDesk is still
required for native asset hits, rendered face selection, and package-ready
reconfiguration.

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


### Environment write surface matrix

`EnvironmentWriteSurfaceMatrixTest` exercises system-server effects beyond the top-level `Configuration`. It checks frame ownership for relayout and display-policy entries, DisplayInfo dimensions and density for display-content configuration, and propagation into direct and merged nested Configuration objects during config dispatch. Repeated calls must converge without another effective write. Android JVM tests initialize `Rect` fields explicitly because the platform stub does not implement its multi-argument constructor.

App-process projection boundaries are covered separately by `AppProcessDensityProjectionTest`: relative and absolute targets, physical-pixel preservation, system-marker non-reprojection, explicit font multiplier composition, invalid metrics, and the currently observed repeated-relative-configuration ladder. The surface matrix does not imply real framework reflection compatibility; its fake containers validate DPIS field selection and mutation semantics only. Cross-process system-property behavior, concurrent callbacks, and OEM callback ordering remain device-only evidence.

The launch-route oracle is now independently pinned by `ViewportResolverNumericOracleTest`. With a 400x880 dp source at 420 dpi and a 1050x2310 px physical rectangle, 30%, 150%, and 300% targets must resolve to 120x264@1400 dpi, 600x1320@280 dpi, and 1200x2640@140 dpi respectively, while preserving physical pixels. Absolute 600 dp has the same expected result as 150%. Invalid scales, non-positive source geometry/density, and stale incoming dp fields are exercised separately. A 1200 dpi source whose pixel-derived dp rectangle remains plausible is still accepted, matching the transient policy's requirement for corroborating geometry rather than a density-only cutoff. Ten repeated launch resolutions must retain the 150% oracle and cause no effective writes after the initial mutation.

Marker-dependent lifecycle, workload, and generated operation tests preflight JVM marker publish/read with an explicit user. This proves only the in-process test harness, not cross-process SystemProperties. The operation model can replay a failing seed and greedily remove events while the failure persists; failure output includes the minimized sequence. A 200x400 window against a 1050x2310 display is checked against the generic geometry rule. The Android JVM Configuration stub cannot provide hidden windowConfiguration evidence, so the resolver remains UNKNOWN; a local launch result is allowed, but no display baseline marker may be published. `LaunchViewportMarkerToleranceTest` exercises the marker through publish and launch resolution: at 600x1320 dp and 280 dpi, reconstructed physical-pixel deltas of 4 px in width and 6 px in height are accepted, while N+1 forces recomputation. It also pins a real quantized result: 658x1448 dp at 262 dpi reconstructs to 1077x2371 px, 3/5 px from the original 1080x2376 px rectangle; this must reuse the marker rather than compound scaling. These cases protect the integer-rounding allowance without bypassing target, user, or configuration-signature checks. Real platform reflection, OEM detection, ResourcesImpl/ResourcesManager mutation, cross-process properties, and callback timing remain device-only evidence.


## 3. Active Investigation Index

Detailed investigation records are split by technical problem so that each file can retain complete evidence without making the route entrypoint unwieldy. The linked files remain part of the Modern living route record.

| Topic                        | Document                                                                                      | Primary evidence boundary                                                               |
|------------------------------|-----------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------|
| QQ/window ownership          | [qq-window-ownership.md](modern-runtime/qq-window-ownership.md)                               | QQ floating windows, missing WindowMetrics, display/window scope                        |
| Resources/WindowMetrics      | [resources-windowmetrics.md](modern-runtime/resources-windowmetrics.md)                       | snapshots, cache, generation, stale markers, configuration and metrics                  |
| Density/Perfetto             | [density-perfetto.md](modern-runtime/density-perfetto.md)                                     | density writes, captures, slices, repeated-scaling interpretation                       |
| Font route                   | [font-route-investigations.md](modern-runtime/font-route-investigations.md)                   | font ownership, font-only projection, scoped transport                                  |
| WeChat                       | [wechat-route.md](modern-runtime/wechat-route.md)                                             | active, superseded, rejected WeChat records                                             |
| Diagnostic runtime           | [diagnostic-runtime.md](modern-runtime/diagnostic-runtime.md)                                 | workload markers, runtime timeline, raw/structured evidence                             |
| Evidence and validation      | [evidence-validation.md](modern-runtime/evidence-validation.md)                               | device, multi-user, JVM, system_server, and inconclusive validation                     |
| Historical evidence          | [history.md](modern-runtime/history.md)                                                       | experiments, failed attempts, superseded interpretations, Update Log                    |
| Resource projection refactor | [resource-projection-refactor-index.md](modern-runtime/resource-projection-refactor-index.md) | 2026-11-23 shared projection route, identity-first metrics decision, scope invalidation |

Stable semantics that already have dedicated documents remain linked rather than duplicated:

- [Font Routing Semantics](font-routing.md)
- [Diagnostic Performance Architecture](diagnostic-performance-architecture.md)
- [Runtime Configuration Delivery Decisions](runtime-configuration-delivery-roadmap.md)
- [MultiApp User Investigation](multiapp-user-investigation.md)
- [Dedicated Density Write Ownership](density-write-ownership.md)

## 4. Evidence and Validation Index

Detailed validation records are kept
in [evidence-validation.md](modern-runtime/evidence-validation.md). It covers multi-user delivery,
device checks, per-user gates, the compat fixed-point input boundary, the 2px display-baseline
boundary (2026-10-28), and the 110% full-screen scroll package (2026-11-24).

## 5. Maintenance and Agent Rules

Living-document, safety, status transition, and shared Modern/Legacy review rules.

### Living Document Rules

- Read this document before adding, changing, or removing any Modern
  viewport/runtime route. If the change touches shared runtime code under
  `app/src/main/java/io/github/kwensiu/dpis/`, also read
  `docs/legacy-runtime-resync.md`. See `docs/private/` for
  app-specific investigation notes (not committed).
- Date-stamped findings go to the archive file for their topic, not below `Appendix A`;
  this entrypoint keeps only semantics, route maps, and indexes.
- Keep the current route contract, route maps, and archive links here. Put complete
  date-stamped experiments, failed attempts, and evidence limits in the linked topic
  archive; keep only a short current-state summary in this entrypoint.
- Do not delete historical route records unless they are duplicated or
  misleading. Prefer marking them `active`, `inactive`, `superseded`,
  `rejected`, or `unknown`, with a short reason and the evidence that changed
  the decision.
- Keep the tree and ledger aligned: when a route moves between active and
  inactive use, update both the route tree and the experiment ledger.

### Safety Rules

- Changes under `app/src/main/java/` are shared and must be reviewed for both
  100 and 101.
- Any change to `runtime.resources.manager.ResourcesManagerHooker`,
  `runtime.resources.impl.ResourcesImplHookInstaller`,
  `runtime.resources.read.ResourcesReadHooker`,
  `viewport.platform.display.DisplayHookInstaller`,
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

AUTO fallback is intentionally evidence-gated rather than scope-gated. Module scope and
libxposed API 102 prove entry/capability boundaries, not that a system_server hook installed
or produced a viewport mutation. The shared route therefore keeps system first, retains a
compat candidate for an unresolved AUTO owner, and treats a matching system marker as the
only display-owner proof. Explicit SYSTEM remains fail-closed.

How can a target app keep the Modern Xposed service and scope effective long enough
to capture system_server hook installation, callback/mutation evidence, and a
matching provenance=s marker? Until then, system-route effectiveness remains unverified.

### Compat investigation records

Dated scope and read-fallback findings are retained in
[`resources-windowmetrics.md`](modern-runtime/resources-windowmetrics.md). Device route-mask
comparisons and visual-report limits are in
[`evidence-validation.md`](modern-runtime/evidence-validation.md). The ownership decision,
superseded attempts, and the COMPAT window-density and
r1292 scroll-lag records are in [`history.md`](modern-runtime/history.md).

Compat behavior is considered visually normal for the tested QQ path based on the user's
qualitative comparison. The evidence does not establish an exact 119% result or a jank
improvement.

### Drag-resize limitation

Dragging a freeform window changes the window on screen while `Configuration`
and `WindowMetrics` keep reporting the last settled rectangle
(`1080x1920` while the surface grew). The application itself does not learn the
new size, so any projection that follows the application is already consistent
with what the application measured. Recorded as a platform limitation, not a
DPIS defect.

## Appendix A. Migration Invariants

- Every original H2 record and split investigation subsection remains exactly once across this entrypoint and its linked modern-runtime archive.
- Original technical details, dates, measurements, and uncertainty remain available.
- Historical records are retained even when later evidence supersedes their interpretation.
- `Experiment Ledger` remains distinct from `Update Log`.
- JVM marker harnesses do not prove cross-process system properties.
- Device A/B or Perfetto evidence remains required for runtime/performance claims.
- Shared runtime changes continue to require Modern and Legacy review where applicable.
