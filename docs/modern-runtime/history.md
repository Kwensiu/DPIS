# Modern Runtime: Historical Evidence

> Scope: historical experiments, failed attempts, superseded interpretations, and implementation change records.
>
> This file is retained as living evidence. Historical entries are not current baseline claims unless the source explicitly says so.

## Status Contract

- Preserve `inactive`, `superseded`, `rejected`, and `unknown` records.
- Keep original event dates and evidence limits.
- `Update Log` order is not an event chronology.

## 11. Historical Experiments

Historical route experiments and implementation corrections retained as evidence.

### 2026-11-18 Compat viewport writer ownership decision

The QQ 9.3.80 119% investigation first found density values consistent with repeated
projection (for example 480 -> 404 -> 340), but subsequent captures showed the target
formula itself resolving consistently from 360dp@480dpi to about 428dp@404dpi. Read-side
corrections alone did not restore the reported visual scale. Runtime packages instead
showed that Resources and Display consumers could each correct a foreign density while
multiple ResourcesManager viewport callbacks remained active.

Route bisection changed only package-scoped Debug masks. Disabling both Manager+Impl
projection groups or disabling the Manager Configuration projection group restored the
user's reported normal appearance; disabling only Impl did not. Masks limited to ResourcesKey, global,
create, or Activity source branches also remained visually oversized. The complete matrix
and package measurements are retained in [`evidence-validation.md`](evidence-validation.md).
This established that independent compat Manager Configuration projection must be
disabled as a shared route policy; it did not identify one callback as the sole cause.

The durable decision is therefore an owner rule, not a permanent per-source toggle:
compat is APP_PROCESS-owned, so ResourcesManager cannot independently project compat
Configuration in either hook family. Its hooks remain installed for fonts, lifecycle,
resource creation and framework integration. Compat projection remains at the
ResourcesImpl/app-process boundary, with read and Display consumers reusing generation-
bound results. System/system_server ownership and its Manager fallback remain unchanged.
The shared gate reads the frozen process route first and resolves the configured route
only before a snapshot exists, so Modern and Legacy use the same rule.

This supersedes earlier interpretations that treated only one Manager source tag, Display
UNKNOWN projection, numerical density tolerance, or QQ-specific hooks as the primary fix.
The current capture supports the user's report that default compat looks normal, but does
not prove a measured 119.0% scale or a jank improvement.

#### Previous projection attempts retained as route history

| Attempt                                                                                                        | Result/status                                                                                     |
|----------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------|
| Let the display projection win by keeping the configuration height when the style is already the stable target | Broke the shorter-window height contract in six tests; rejected                                   |
| Keep system density in the window scope instead of projecting it                                               | Regressed to content drawn past the window edge; rejected                                         |
| Register the source baseline at hook install time                                                              | Read `Resources.getSystem().configuration` before initialization (width 0, density 640); rejected |
| Reuse a per-identity `WindowMetrics` rectangle as the display baseline                                         | A 1081x2379 vs 1080x2376 round trip prevented exact matching; rejected                            |
| Treat a `windowScoped` callback as a display mismatch and veto the write                                       | Compat legitimately keeps display pixels; contract tests failed; rejected                         |
| Open the system read route and let app process apply the marker                                                | Reintroduced QQ jank; superseded by writing `ResourcesImpl.mMetrics`                              |
| Remove `system_owner_no_app_write` alone                                                                       | Did not reach a reader; only worked with the stored mMetrics write                                |
| Write into the `DisplayMetrics` argument to `updateConfiguration`                                              | The argument is scratch state; stored `mMetrics` remained unchanged                               |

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
### 2026-11-01 Launch configuration ownership repair

The first repair kept a smaller actual-window result in the Activity override
configuration while protecting the current/display configuration. QQ diagnostic
1144 showed that this still coincided with another QQ process entry shortly
after the window launch. The window launch write is therefore disabled in
system_server: smaller-window viewport and launch-only fontScale values are no
longer written to either LaunchActivityItem Configuration. Full-display launch
mutation remains unchanged. The app-process Resources metrics route remains the
owner of a window-local density projection and must not publish it as a display
marker. Device validation of this revised boundary remains pending.

### 2026-10-28 Compat ownership rejects stale system evidence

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

### 2026-10-28 Compat mode ignores prior system relative marker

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

### 2026-10-28 Confirmed system ownership removes redundant app-process hooks

Status: implemented; device verification requires installing the new build.

A current, target-matching marker with `provenance=system_server` is now treated
as the ownership boundary during app-process hook installation. When the system
route is confirmed and no Resources font route is enabled, DPIS skips the
app-process viewport Resources and Display supplement hooks entirely. This
removes repeated hook-entry work instead of relying only on a fast path inside
the hooks. Compat mode, font-enabled routes, and system routes without a
confirmed marker still install the app-process fallback hooks.

### 2026-10-28 QQ system startup hook-entry overhead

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

### Experiment Ledger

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
| 2026-06-28 | modern app-process policy | Treat hooked Modern app processes as scope-admitted and stop downgrading route planning when the UI `XposedService` is unavailable | active / focused JVM tests passed, device pending | LSPosed_20260627_152714 `full.log` showed target app processes logging `system hook resolve: desired=true, serviceAvailable=false, scopeSelected=false, effective=false` immediately before `package ready`, while the user reported WeChat, Google, and Telegram all failing after boot. The source policy preserves configured system-hook enablement in `RuntimeConfiguration.hookedPolicy` for Modern; `RuntimeConfigurationTest` covers unavailable-service policy behavior plus configured AUTO/SYSTEM route resolution, and `SystemScopeCoordinatorBehaviorTest` retains resolver and flavor-specific Legacy fallback coverage. Both focused test classes passed for Modern and Legacy debug variants under workflow `b277f07abdfe2aa4adf19a62e0f9354a` (sequence 3, `exit_status=0`). No device or rendered-route validation was run. | Keep `SystemScopeCoordinator.resolveSystemHookEffectiveEnabled(...)` for UI/effective-state observation and non-hooked contexts. Inside already-hooked runtime processes, use stored policy directly because `XposedService` availability is not a reliable capability signal there |
| 2026-12-03 | Modern app-process policy | Extend JVM regression coverage for the stored system-hook setting | active / device validation pending | `RuntimeConfigurationTest` covers stored-enabled AUTO and SYSTEM, AUTO falling back to COMPAT when system hooks are disabled, and both stored values in `system_server`. | Modern app-process callbacks use the stored setting. Legacy retains its effective-state resolver and stored-setting fallback when the service is unavailable. |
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

### 7. 2026-11-26 Modern mMetrics no-op write candidate

The r1631 marker-backed Modern cold-mini capture remains the causal baseline for this
candidate. Its valid workload window was 4.729 seconds. QQ had 944 target frames,
p50 17.540 ms, p95 25.770 ms, and a 1461.629 ms maximum FrameTimeline frame.
The long frame overlapped QQ async inflate, traversal/layout, GC, image work, and
Resources TypedArray monitor contention. No DPIS slice occupied the long frame at a
comparable duration; a single `AppProcessDensityProjection.routeSnapshot` JIT slice
was 40.568 ms. This does not establish DPIS as the primary CPU cause.

The same interval contained high-frequency `viewport_effect/effect_applied` events
for a stable window result. CodeGraph/source inspection showed that
`ResourcesImplProjectionWriter.applyMain` reached `ResourcesImplStoredMetrics.apply`
and rewrote the stored metrics fields on every call, even when the same
`ResourcesImpl` already held the target density and window pixels. The candidate now
returns without field writes for that same-object, same-target case; a changed target
still writes. It does not share state across `ResourcesImpl` identities, generations,
or scopes.

The focused `ResourcesImplStoredMetricsTest` passes. Both Modern and Legacy debug APKs
assembled and were installed, with Modern left installed as r1634. The full debug unit
suite remains red only at the pre-existing `ForceTextSizeRegressionReferenceTest`
assertion (`replacementHookKeepsCurrentPxFallbackBehindDomainPlan`, line 189); this
candidate does not touch that route.

The r1634 cold-mini attempt reached `workload_started` but remained on
`SplashActivity`, returned no mini frame, and did not emit `workload_ended` before the
runner deadline. It is an invalid performance sample and is retained as a startup/
transport failure, not evidence for or against the no-op writer. A separate explicit
`am start -W` observation kept the same r1634 process on `SplashActivity` for 60 seconds;
raw logcat showed no `checkChangeOfSysDensity`, DPIS exception, or ANR, and the later
process exit was caused by the validation force-stop. The device property cleanup was
read back empty, and the final device state was returned to Home. A same-device Legacy
r1634 interval was also tested after reboot; QQ remained on `SplashActivity` for 40 seconds
there as well. Legacy was then replaced by Modern r1634, followed by another reboot and
Home cleanup. This localizes the current startup blocker to QQ/device state rather than
the Modern-only mMetrics candidate, but it does not provide a valid performance workload.

Remaining proof: rerun a fresh r1634 Modern cold-mini/resize/restore interval after a
usable QQ startup, then compare marker-bounded frame, traversal/layout, GC, and
ResourcesImpl write evidence against r1631 or a controlled no-op baseline. The overall
QQ Modern loading/scrolling/interaction jank objective remains open.

#### 2026-11-26 relative-scale source ladder candidate

The r1634 diagnostic also contains an app-process `viewport_effect` ladder in which
relative COMPAT input advances from `360 -> 396 -> 436 -> 480 -> 528 -> 581`
within milliseconds, followed by `1137 -> 1252` and later values. This is distinct
from the valid r1631 performance window and is not itself a jank measurement, but it
is a concrete projection invariant failure: an already projected display
Configuration was accepted as another relative-scale source.

The current candidate changes `TargetViewportWidthResolver` so a display-scoped
source that exactly matches the process-local first relative result reuses that
canonical target before mutable marker/record candidates are consulted. Window and
inset sources keep their existing ownership/borrow path. A regression test models a
published `432 -> 518` compounding record and requires the original `432` target to
remain stable. The focused Modern resolver command reached Gradle configuration but
could not execute because AGP `9.5.2` was unavailable from the configured plugin
repositories; no compile or test pass is claimed. Dual-flavor/device validation of
this unbuilt candidate remains pending. Existing startup and workload evidence does
not prove loading, scrolling, interaction, or overall jank recovery.

#### 2026-11-26 r1645 runtime evidence: minimum fix did not close the source boundary

The r1645 Modern build was installed on the authorized `192.168.5.130:5555` device and exercised
through the QQ diagnostic automation interval. The package identifies QQ 9.3.80, DPIS
`2.3.3-debug.r1645`, Modern flavor, and the configured 110% COMPAT viewport route. The local and
installed APK hashes matched before this interval.

The minimum resolver change did not establish a process-wide source/result boundary. The exported
LSPosed log still contains app-process `viewport_effect` ladders such as
`360 -> 396 -> 436 -> 480 -> 528 -> 581`, and later `396 -> 436 -> 480` in
`com.tencent.mobileqq:wxa_container1`. This is cross-process evidence that a process-local baseline
and a shortcut-order change cannot be the sole owner of the projection identity. The same published
display result can still be accepted by another process or resource identity as the next relative
source. This is a structural failure, not a reason to add another resolver condition.

The trace package is intact, but it has no exported workload marker stream: `state=unavailable`,
`reason=no_marker_stream`. Therefore its frame statistics cover the full capture and cannot prove a
bounded loading, scrolling, or interaction comparison. The full-trace target process statistics
report 1009 frames, p50 16.219 ms, p95 23.282 ms, p99 36.850 ms, max 2020.861 ms, 452 frames over 16
ms, 14 over 33 ms, 6 over 100 ms, and 5 over 500 ms. The longest FrameTimeline frame is
`SplashActivity`, 2020.861 ms, with App Deadline Missed/App Resynced Jitter.

The long-frame overlap points primarily to QQ-side work: the QQ main thread has 2007 ms
`Choreographer#doFrame`, 2007 ms traversal, and 1984 ms layout; asynchronous inflate reaches 912 ms;
`HeapTaskDaemon` reaches 620 ms; and the report counts 274 GC overlaps totaling 6589.584 ms, 858
lock overlaps totaling 2878.559 ms, and 1173 image overlaps totaling 1264.929 ms. This supports QQ
main-thread layout/inflate/GC/lock pressure as the direct cause of the observed long frames in this
capture. DPIS remains responsible for a confirmed projection invariant failure, but this package
does not establish that DPIS caused the entire two-second frame.

Decision: stop adding minimum resolver shortcuts. Keep the current behavior candidate only as a
regression guard, then execute the responsibility-boundary plan. First make the source/result
identity explicit across process, resource identity, route generation, scope episode, and
publication; then make every entry consume one resolution and one effect set. Preserve cold-mini,
first window resize, in-window resize, restore, Modern/Legacy attribution, and marker-backed
workload validation. Do not claim QQ jank improvement until a new package contains a valid
marker-bounded loading, scrolling, and interaction interval.

### 8. 2026-11-27 r1659 evidence and immutable identity baseline correction

The user-provided dpis-diagnostic-com.tencent.mobileqq-20261127-0255.zip records QQ 9.3.80, Android
17, Modern DPIS 2.3.3-debug.r1659-eb966582, 110% COMPAT, and a 28.690-second capture. It has no
usable workload marker stream: runtime transport reports AccessDeniedException and automation
reports state=unavailable/no_marker_stream. The trace is evidence for route invariants and
whole-capture jank only, not a bounded loading, scrolling, or interaction A/B.

The source ladder remains present: 360 -> 396 -> 436 -> 480 -> 528 -> 581 -> 640 -> 705 -> 776 ->
854 -> 938 -> 1033 -> 1137. ResourcesImpl entries show 360 -> 396 and later 396 -> 436. The package
contains zero already_applied_display_result events. The main process reports STABLE_REUSE=614079,
APPLIED=441746, STABLE_REWRITE=1048, and SOURCE_INVARIANT_FAILURE=509; these are audit
classifications, not physical mMetrics write counts.

Perfetto reports 783 target frames, 451 over 16.67 ms, 32 over 33.3 ms, p50 17.304 ms, p95 30.925
ms, p99 114.614 ms, and a 2114.813 ms maximum. QQ main-thread traversal, layout, inflate, and QQ GC
overlap the longest frames. No DPIS CPU slice is available that attributes the whole jank to DPIS.
The direct QQ workload bottleneck remains open, while the source ladder is a confirmed DPIS
projection invariant failure.

The follow-up production correction changes ResourceProjectionCoordinator so a display-scoped
ResourcesImpl callback with a real resource identity and generation constructs its source from the
immutable ResourceProjectionRegistry baseline. Window-scoped callbacks retain their current source
path. Unknown generations no longer become 0L in ResourcesImplHookInstaller; the identity baseline
is absent and the route passes through instead. Both Modern and Legacy Kotlin compilation passed
after this correction. No tests or new device diagnostic were run, per the current investigation
constraint.

Status: source-boundary correction is code-compiled but not device-verified; QQ jank improvement is
not claimed. The next required evidence is an explicitly authorized valid marker-bounded workload
covering cold-mini, in-mini resize, restore, loading, scrolling, and interaction.

### 9. 2026-11-27 structural viewport/resource consolidation

The production tree now uses one viewport domain root for viewport-specific model, policy, state,
runtime orchestration, and Android platform adapters. ResourceProjection model/state owners moved
from `resources/model` and `resources/state` into `viewport/model` and `viewport/state`; projection
orchestration moved from `resources/projection` into `viewport/runtime`; ResourcesImpl,
ResourcesManager, ResourcesRead, and display adapters moved into `viewport/platform/resources` and
`viewport/platform/display`. The old viewport-specific `resources/model`, `resources/state`,
`resources/projection`, `resources/hooks`, `resources/fallback`, and `runtime/display` production
directories are empty.

Font remains a sibling feature domain. `runtime/font` was not made a child of viewport. Shared
resource-read components that serve both font and viewport, `FontMetricsRead` and
`ResourcesReadHookPolicy`, remain under generic `runtime/resources`. Legacy `ResourceReadHooks` and
`ResourceWriteHooks` remain flavor bridges and delegate to the shared/platform adapters; they are
not treated as Modern fallback. Mixed generic application/planning classes remain under generic
`runtime/application` and `runtime/planning` because they also install font, Flutter, WebView, or
other non-viewport hooks.

Verification: `:app:compileModernDebugKotlin` and `:app:compileLegacyDebugKotlin` passed, followed
by `:app:assembleModernDebug` and `:app:assembleLegacyDebug`. No unit tests, device installation, QQ
diagnostic, or runtime behavior validation was run in this structural phase. The APK metadata was
inspected from generated KSP output and both APKs; this proves build/metadata integrity only, not
hook loading or viewport behavior.

### 10. 2026-11-27 r1676 workload and resource-hot-path contention

The user-provided `dpis-diagnostic-com.tencent.mobileqq-20261127-1402.zip` records QQ 9.3.80 with
Modern DPIS `2.3.3-debug.r1676-eb966582`, 110% COMPAT, viewport and both `ResourcesImpl`/
`ResourcesRead` routes enabled, and no system-server mutation. The package still has no
marker-bounded workload stream, so its trace is whole-capture evidence rather than a valid
cold-mini, resize, restore, loading, scrolling, or interaction A/B.

Perfetto provides a direct attribution boundary. QQ `SplashActivity` has 800 actual frames, 280 late
frames, and a maximum frame duration of 2011.402 ms. In the longest frame, QQ's main thread is
Running for about 1904.946 ms; `Choreographer#doFrame`/traversal/layout occupy about
1999.658/1999.505/1973.856 ms. QQ's `HeapTaskDaemon` runs about 705.840 ms, including concurrent
mark-compact GC slices totaling about 8340 ms across the capture. The same window contains QQ
inflate and image decoding work. This is QQ-side layout/inflate/GC pressure and is not evidence that
the DPIS projection body consumed the two-second frame.

The trace also exposes a DPIS performance boundary that the previous structural migration did not
address: resource callbacks contend on synchronized shared-state reads.
`ResourceProjectionRegistry.IdentityWeakMap.get` contributes about 29 ms of lock contention,
`VirtualDisplayState` reads about 27 ms, and `WindowScopeResolver.resolve` about 20 ms. Additional
DPIS-related slices include `ResourcesManager#getResources` and first-use JIT compilation. These are
hot-path costs worth removing, but they do not justify claiming that DPIS caused all observed QQ
jank.

A targeted attempt to remove these read locks with immutable snapshots was reverted. The focused
state/scope tests passed in isolation, but the broader Modern suite reported 30 behavior failures,
including ResourcesImpl and resolver expectations; the snapshot timing changed existing
publication/lookup semantics. No unvalidated hot-path optimization remains in production. The
measured lock contention is therefore an open performance lead, not a completed fix. The next
runtime evidence must use an authorized marker-bounded workload and include loading, scrolling,
interaction, cold-mini, resize, restore, and the full QQ main-thread/GC workload.

### 11. Source gate correction after r1676

The next correction closes the three measured write-side bypasses without changing target
mathematics. The Modern `ResourcesImpl` path remains the only app-process resolution/publication
owner; its after-update path reasserts the recorded decision instead of resolving a second target.
`ResourcesManager` APP_PROCESS configuration and ResourcesKey callbacks now require a bound resource
identity and non-null ProcessRuntime generation, consume only a same-generation published display
record, and pass through on a display miss. Window/inset and system-owned compatibility paths remain
active; a focused ownership regression passed after the gate was narrowed to display callbacks.
`ResourcesRead` display configuration/metrics misses now pass through (font-only work may remain),
while window/inset callbacks retain their compatibility path; display fallback no longer derives or
publishes a new viewport result without a decision/settled authority.

Verification completed: Modern and Legacy production Kotlin compilation passed; Modern and Legacy
Debug APK assembly passed; the Modern focused source-gate tests passed (12 tests, including
ResourcesRead display pass-through, selector precedence, and Manager ownership). The authorized
device `192.168.5.130:5555` was offline and reconnect timed out, so the new Modern APK was not
installed and no QQ runtime validation was performed. Per the validation order, full-suite testing
remains deferred until device validation is available.

The three resolver tests that expect standalone canonical baseline reuse still expose the unresolved
model gap: `TargetViewportWidthResolver` has no confirmed display episode/context at its direct call
boundary, while `ViewportBaselineStore` intentionally rejects unknown episodes. They remain evidence
for the next episode-aware route-context change, not tests to silence by changing expected values.

### 12. Static metrics source gate

The static follow-up closes the remaining package-level MetricsProjection fallback identified by
r1676. When a display-scope metrics callback has no same-identity baseline and no prior projection,
it now records `metrics_display_baseline_missing` and returns without deriving a target from the
callback's current density/smallest-width values. Window and inset scopes retain their existing
geometry path. This specifically prevents an unbound `441/392` callback from becoming a new source
for a `356` result.

The post-change Modern and Legacy production Kotlin compilation passed, and `git diff --check`
passed. Device installation, QQ workload validation, focused test execution after this final Metrics
gate, and the full suite remain intentionally deferred until the user resumes device validation.

### 13. 2026-11-27 r1816 Modern evidence and read-contention correction

The user-provided `dpis-diagnostic-com.tencent.mobileqq-20261127-1816.zip` contains Modern DPIS
`2.3.3-debug.r1694-eb966582`, QQ 9.3.80, 110% COMPAT, and a complete available diagnostic interval
from `18:16:42.800` to `18:17:23.411`. The runtime evidence confirms the source gates are active:
`ResourcesRead(getConfiguration)` and `ResourcesRead(getDisplayMetrics)` both record
`display_decision_miss_passthrough`; `ResourcesManager` records no-configuration/observation paths
rather than an APP_PROCESS derive/publish; the primary `ResourcesImpl` result is `360->396` with
target metrics density `436`.

The package still shows 52 `viewport.display_density` corrections from 480 to 436 and 228
`viewport.read_assert` corrections from 441/392/480 to 436. These are repeated
Display/settled-result consumers, not the old ResourcesRead/ResourcesManager source ladder. Perfetto
identifies a direct DPIS hot-path cost: `ResourceProjectionRegistry.IdentityWeakMap.get` monitor
contention appears repeatedly, with individual waits up to about 16.9 ms and many waits across async
inflate/resource threads. `ResourcesImpl#updateConfiguration` totals about 3.3 ms in the trace. The
longest visible frame is 1.614 s and is dominated by QQ `Choreographer#doFrame`, traversal/layout
and inflate; QQ GC and image work remain independent major load: 6.25 s young concurrent
mark-compact GC, 2.405 s native-allocation GC suppression, and 405.8 ms ImageDecoder work across the
trace. The diagnostic is not a marker-bounded loading/scroll/interaction A/B, so it does not prove
overall jank recovery.

The next shared correction changes only `ResourceProjectionRegistry.IdentityWeakMap`: reads use a
read lock and no longer perform weak-reference queue cleanup under the reader lock;
writes/removes/clear use the write lock and perform cleanup there. This preserves identity lookup,
weak-key lifetime, generation checks and publication ordering while allowing concurrent hot-path
reads. The first implementation was compiled for Modern and Legacy; focused resource-projection
tests passed after narrowing the display no-baseline gate to reject only unknown display identity
while preserving known-identity first physical source establishment. Device validation after this
correction remains pending.

### 14. 2026-11-27 final static verification

The final shared corrections are complete in the JVM contract: stale published display geometry is
rejected before it can write a mismatched density; stable same-density records may refresh their
current physical pixels; `ResourcesRead` production display misses remain pass-through, while the
explicit ForTest entry is isolated to test orchestration. Relative-scale resolver memoization reuses
only a same-package, same-target, short-lived canonical display result when the projected source dp
and physical display rectangle agree; it never publishes the projected source as a fresh baseline.

Final verification passed: `:app:testAllDebugUnitTests` completed 2,278 Modern tests and 2,285
Legacy tests with zero failures/skips; `:app:assembleModernDebug :app:assembleLegacyDebug` passed;
`git diff --check` returned no actionable whitespace errors. The authorized device
`192.168.5.130:5555` remained absent from `adb devices -l`, so install, marker-bounded QQ
loading/scrolling/interaction, and runtime A/B remain unverified. The r1816 trace therefore still
does not support a claim that QQ jank is fixed.

### 2026-11-29 settled target identity cleanup

The recent resource/viewport directory migration and Legacy prefix cleanup are already established
by commits `af6f827e` and `eb966582`; this pass does not rename or move those files again.

The first logic-only cleanup removes the process-wide `SettledResourceState.cachedSettledTarget`
fallback. `ResourcesImplHookInstaller` now accepts only `settledTargetFor(packageName, generation)`.
`SettledMetricsRead` uses the same keyed lookup and refuses to record display density when the
current package generation is unknown; unknown generation is no longer represented as `0L`. The
global display-density fast path remains separate and is unchanged.
`ResourcesReadHooker.projectionDecisionFor` now also requires the current package generation before
querying `ResourceProjectionRegistry`; the package-only overload is no longer used by this read
path.
The same generation-bound fast path now copies `ResourcesImpl.mMetrics` owner pixels when it
normalizes getter density/font fields; this preserves the stored resource rectangle instead of
leaving a framework scratch metrics object at `0x0`. The corresponding Modern/Legacy resource-read
tests establish a real snapshot generation and no longer use `0L` as an unknown-generation
placeholder.

This preserves the existing ResourcesImpl/ResourcesManager/ResourcesRead call structure while
preventing a settled target from crossing package or resource generation boundaries. Device behavior
was not run in this structural pass; Modern/Legacy assembly remains the required validation after
the code change.

The follow-up route correction separates ResourcesRead hook registration by capability:
configuration-font-only plans register `getConfiguration()`, metrics-font-only plans register
`getDisplayMetrics()`, and viewport plans register both. Legacy secondary-process suppression now
passes `executionPlan.viewportEnabled` through both ResourcesImpl and ResourcesManager write hooks.
ResourcesManager creation hooks retain named creation methods and ResourcesKey/Configuration-bearing
return methods, but no longer seed a returned Resources object from manager-global configuration
when no creation identity is available.

Current post-fix verification: the Modern XML report directory
`app/build/test-results/testModernDebugUnitTest` contains 2,287 tests with zero failures/skips;
Legacy contains 2,294 tests with zero failures/skips. Both Debug APK assemblies passed. The current
APK hashes are Modern `7c2f2ebd08d57e9853548c65c2d5b543136253ce5c7ab6e64c78fd549f1a83e5` and Legacy
`5a0ef7e5ed4339b907577f6deb2bbce7585c21a3bdbb8d0171d3072bd0ef14d6`. No authorized `192.168.5.*`
device is online, so installation and QQ loading/scrolling/interaction performance remain
unverified.
## Appendix A. Change Log

Historical implementation changes. Entry order is not an event chronology.

### Update Log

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

- 2026-07-02: `DebugStatsReporter` hot-path entry points gated so the
  per-event String allocation is skipped when diagnostics logging is off, and
  the application `Context` is now resolved once and cached. The
  `text-size-unit` call site (the only chain key built with a runtime
  concatenation, `"text-size-unit-" + unit`) now calls
  `DebugStatsReporter.recordUnit(int, String, Context)`, which only builds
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

### 2026-11-19 COMPAT window density compatibility (historical trial, superseded)

The QQ capture and separate LogFox log recorded two app-process self exits with signal 9 shortly
after small-window transitions. Before each exit, a window Configuration was projected from
360x640@480 to 428x760@404. The capture has no QQ kill stack, so this matched the known
GlobalDisplayMetricsManager density-check failure but did not prove that exact call site.

The initial trial limited Configuration source-density preservation to COMPAT + WINDOW. That
package/scope exception is superseded by the shared all-scope COMPAT contract recorded in the
2026-11-23 refactor section below. The historical crash evidence remains; the trial's scope
limitation is not current behavior.

The r1292 and r1300 captures remain historical performance evidence. Current captures have no
Perfetto/workload markers, so they do not establish a quantitative performance result.

### 2026-11-19 r1292 scroll-lag follow-up

The user reports severe scroll lag with the r1292 capture. Perfetto was not requested and workload
markers are unavailable. In the primary QQ process, the Resources.getDisplayMetrics probe advanced
in 2,048-call steps to 186,368 over about 37 seconds (about 5,000 hook entries/s); this is entry
volume, not resolver executions or CPU time. The aggregate route had 10 calls, all skipped, with no
timing samples. Audit snapshots also showed +103,319 configuration_source_changed, +880,120
STABLE_REUSE, and +778,341 APPLIED; these are decision/audit counts, not writes.

Configuration source-change rejects are memoized as primitive
width/height/smallest-width/density/scope fields inside the existing per-resource projection entry.
Matching occurs before diagnostic signature construction; changed input, a baseline, route change,
or recovered output still follows normal resolution. Capture-active JVM tests cover repeated
Configuration and Metrics rejection counters.

The r1300 ZIP was built with SHA-256
0f747795601eb04101755ab17eba1a0a73d8eb20238568bcb49defb91c88fe73, matching the local APK before the
route-wide Metrics memo follow-up. It records configuration_source_changed delta 3 but
metrics_source_changed delta 7,971. The follow-up now memoizes an exact foreign density across
Resources identities only after each identity is confirmed to have no baseline and the density is
neither its source nor an exact output geometry. Pixel extent jitter therefore does not defeat the
fast reject; a different density, route, generation, scope, valid baseline, or source/output case
still follows normal logic. A focused counter test covers two identities with differing pixel
extents and changed-density retry. Full flavor verification and device performance after this
revision remain pending.

The r1300 ZIP includes observed small-window callbacks. One ResourcesRead snapshot reports active
physical bounds 1080x1441, Configuration 428x570/sw428@480, and DisplayMetrics 1080x1441@404; resize
callbacks report about 428x571dp at 1080x1441 and 428x761dp at 1081x1922. These values are
consistent with the 404dpi target while retaining Configuration density. The user reports the small
window is usable but cannot visually judge scaling. Perfetto/workload markers are absent and
window/display callbacks remain interleaved, so rendered scale and scroll performance are not proven
by this capture.

### 2026-12-13 F4 Flutter resolver diagnosis

A read-only RustDesk capture for `font_adfc4a93af84b624_ttc_1` reported
`no-valid-font-candidate` during startup and again in the package-ready supplement,
before JNI typeface configuration. The catalog and shared published TTC were both
readable by the app UID and had the same SHA-256; per-face published files were
absent, while the resolver's shared-TTC fallback existed. An in-memory check of
that exact TTC's face 1 produced a checksum-valid standalone SFNT that FontTools
parsed as Source Code Pro Bold. These checks narrow the unresolved boundary to
TTC extraction/runtime temporary-file handling or Android Typeface validation;
they do not identify which stage failed. The resolver now records candidate
source/path/face index, TTC extraction, temporary-file creation/write, and
Typeface validation results with exception types. Rebuild and cold-start RustDesk
before using the new records; native-ready, asset-hit, rendered face, and
package-ready consistency remain device checks.

### 2026-12-13 F4 Flutter device diagnostic retest

Installed `2.3.3-debug.r58` on PJZ110 (serial `aeec529f`); the installed APK
SHA-256 matched the local Modern Debug APK. RustDesk remained configured for
`font_adfc4a93af84b624_ttc_1`. The `dpi_config.xml` and `font_library.xml`
SHA-256 values were identical before and after installation.

A cold-start process (PID 24249) loaded DPIS and reached `onPackageReady`. Two
resolver attempts used the same published shared TTC path
`/data/local/tmp/dpis_font_adfc4a93af84b624.ttc` and face index 1. Both passed
file readability checks, read all 377284 bytes, and extracted face 1 to a
206804-byte standalone SFNT. Both then failed at `temp-create` with
`java.io.IOException`; temporary-file writing and Typeface validation were not
reached. The configured replacement was cleared and package-ready reported
`no-valid-font-candidate`. The previous log did not include the IOException message. The resolver now
creates extracted faces under the target process's application cache directory,
logs exception messages, and records cleanup outcomes. JUnit covers cache
placement, creation and write failures, validation failure cleanup, and
fallback; ktlint 2.0.0, detekt 1.23.8, the full Modern/Legacy JVM tests, and
both Debug builds pass. This is local verification only; device acceptance
remains pending until the updated APK is tested for successful write, Typeface
validation, native readiness, asset hits, and a rendered face.

No Flutter typeface replacement configure/ready or asset-hit record followed
in this run. The generic Flutter probe reported `route=NONE` and
`status=detected-not-hooked`. RustDesk did not remain foreground for a reliable
render capture, and the failed temporary-file stage prevented face 1 from
reaching native configuration; rendered face is therefore unverified. Startup
and package-ready attempted the same candidate/index and failed at the same
stage.

### 2026-12-15 PJZ110 post-reboot runtime verification

After a device reboot, PJZ110 (serial `192.168.5.130:5555`, Android 17 / SDK 37,
LSPosed Manager 2.2.1, KernelSU) reported boot ID
`d7a2e1d6-f643-4346-9cb2-4fb0cb5619a6`. Modern Debug `2.3.3-debug.r80` was
installed with `:app:installModernDebug`; the installed APK SHA-256 matched the
local APK. DPIS restarted as PID 11810. Kazumi 2.4.9 was explicitly launched
and ran as PID 27130.

The LSPosed module log recorded `DPIS module loaded`, `onPackageLoaded`, and
`onPackageReady` for `com.predidit.kazumi`. `/proc/27130/maps` did not contain
`libdpis_native.so`. No Flutter typeface replacement configure/ready or asset-hit
record appeared in the current boot logs. The app's persisted Kazumi config had
no font replacement setting, so no content/font refresh capable of exercising
the native replacement path was available without changing user configuration.
The Kazumi update prompt was dismissed with its visible Later action; no update
was started. Consequently, this run confirms module loading only, not native
font loading, asset replacement, or rendered typeface. The current checkout
also has no `NativeFontReloadGate` implementation, so no gate-rejection claim
was tested.

The production `LsposedScopeReader` was first queried during startup and
returned an empty list; after LSPosed initialization it exited 0 for user 0 and
returned 16 packages, including Kazumi and System UI. The DPIS scoped-stop
confirmation was opened and cancelled without executing the stop. It displayed
the expected text that selected regular apps will be stopped and System UI will
be rebuilt by Android. No scope database was modified and no scoped process was
stopped.

A volatile `debug.dpis.timeout_probe` property was used to check the device's
KernelSU behavior. A normal delayed `setprop` control succeeded. With the
originating ADB shell kept open, the device's `su` client PID was killed before a
second delayed `setprop`; the property remained absent. `resetprop -d` removed
the probe, `getprop` confirmed it was empty, and a subsequent root command
succeeded. This did not reproduce a late property write on this KernelSU build;
it does not establish process-tree behavior for Magisk or other `su`
implementations, nor does it exercise DPIS's internal timeout branch.

### 2026-12-16 PJZ110 Kazumi property-sync and restart retest

On the same PJZ110 boot (`d7a2e1d6-f643-4346-9cb2-4fb0cb5619a6`), Modern Debug
`2.3.3-debug.r84` was installed at 00:19:54. Kazumi `2.4.9` retained the
configured `Source Code Pro Bold` typeface (`font_adfc4a93af84b624_ttc_1`).
Saving that existing configuration displayed `已保存` without the reported
property-sync error. The live `debug.dpis.typeface.0.42a35ca7` property matched
the configured typeface; its `persist.debug.dpis.*` mirror remained empty.

The subsequent Kazumi restart emitted `已执行重启：Kazumi`. KernelSU audit
records show the package property command, including the live typeface write,
completed its command sequence before `am force-stop --user 0
com.predidit.kazumi`. Kazumi then returned to its MainActivity as PID 31036.
Its maps contained the installed `libdpis_native.so` without a `(deleted)`
entry. The current LSPosed module log records DPIS module loading and
`DPIS_FONT_STYLE hook ready`; a delayed Flutter maps probe saw `libapp`,
`libflutter`, and `libdpis_native`. No Flutter typeface asset replacement hit was observed. The user subsequently opened Kazumi content and visually reported that the expected text appeared
replaced after the restart. This observation does not prove Flutter consumed a
replacement asset; capture a matching replacement-hit log during a fresh render
to confirm that route.

### 2026-12-16 PJZ110 fresh-process Flutter and DisplayTool evidence

After the device address changed, the device reconnected as PJZ110 and was
unlocked. DisplayTool Debug was installed and its `show_scene ime_host_probe`
probe was opened visibly. The dialog displayed `host=864x717 px` and reported
visible IME insets; `dumpsys input_method` reported `mInputShown=true` and
`mImeWindowVis=3`. Tapping Close returned to the gallery and the same service
reported `mInputShown=false` and `mImeWindowVis=0`.

The DisplayTool `font_render_probe` displayed the multilingual sample on the
device. A new measured `run_scene` record reported
`run_id=1797384073734_4`, `font_scale=1.15`, `density_dpi=480`,
`rendered_scale=0.96`, `line_count=2`, and `suspicious=false`. The available
paint observation record reported requested and observed Typeface identities
with `same_instance=false`.

Kazumi was then explicitly brought to the foreground as PID 4931. Its native
font setup logged `DPIS_FONT_STYLE target typeface loaded through fallback` and
`Flutter typeface asset replacement configure ... loaded=1` for a 5,565,980-byte
font file. A normal Kazumi title detail page was opened and fully rendered. No
`Flutter typeface asset open observed` or `replacement hit` was emitted for
PID 4931; the native hook status remained open/buffer/length/remaining/read/
seek/close all zero. `/proc/4931/maps` was inaccessible to the shell with
`Permission denied`, so this run does not establish a current native library
mapping. The user confirmed that the configured font file itself was visibly effective
in the rendered Kazumi content, so configured-font application is verified on
device. This is a user visual confirmation; the native Flutter asset open and
replacement-hit route was not independently recorded in this run.
