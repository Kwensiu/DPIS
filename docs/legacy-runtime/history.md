# Legacy Runtime: Historical Evidence

> Scope: Historical experiments, failed attempts, superseded interpretations, and the Legacy Update Log.
>
> This is a living investigation document linked from `docs/legacy-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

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
