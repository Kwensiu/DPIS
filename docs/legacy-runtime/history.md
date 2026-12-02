# Legacy Runtime: Historical Evidence

> Scope: Historical experiments, failed attempts, superseded interpretations, and the Legacy Update Log.
>
> This is a living investigation document linked from `docs/legacy-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

## Experiment Ledger

| Date       | Route                                               | Change                                                                                                                                                                                                                            | Status                                     | Notes                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
|------------|-----------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 2026-10-01 | WeChat DPI                                          | Legacy getter hook returns a detached metrics copy instead of mutating the caller's object                                                                                                                                        | active / shared                            | Same ownership as Modern. The window viewport keeps Resources metrics                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| 2026-10-01 | WeChat DPI                                          | Shared static table adds WeChat 8.0.78 / versionCode 3180 on `le5.f` getters `d` and `e`                                                                                                                                          | active / shared                            | Legacy uses the same table. Bottom-tab scale stays off. Device class check was the Tinker dex on the Modern phone                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| 2026-10-01 | shared app-process font                             | Legacy SP field rewrite skips the extra multiply when scaledDensity already carries the target factor                                                                                                                             | active / shared                            | Same policy as Modern. Device confirmation is the Modern pack `20261001-003852-2`. The nested-call guard still stays set so the delegated unit hook and paint hook do not scale that call again                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| 2026-09-30 | shared app-process viewport                         | Legacy metrics override reuses a read by returned metrics and generation, without a configuration stamp                                                                                                                           | active / shared                            | Legacy calls `applyMetricsOverride` directly. A hit now returns before the font-store and virtual-display reads                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| 2026-09-30 | shared app-process viewport                         | Record reused display-metrics skips after the timed interval, every 50 hits                                                                                                                                                       | active / shared, device validation pending | Legacy inherits the shared read through `app/src/main/java`. The hit path increments a counter and emits one skipped event per 50 hits after duration is captured                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| 2026-09-29 | shared app-process viewport                         | A display-metrics hit compares returned density, pixel size, and a generation; it does not read configuration or the font store                                                                                                   | active / shared, device validation pending | Legacy inherits the shared read through `app/src/main/java`. Generation bumps on `updateConfiguration`, preference commits, and virtual-display replacement. The first reuse still read configuration and left Xiaohongshu `p50Us` at 9                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| 2026-09-29 | shared app-process viewport                         | Reuse an unchanged `Resources.getDisplayMetrics` read for one second before font observation and viewport resolution                                                                                                              | superseded                                 | First reuse still read configuration on every hit                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| 2026-06-01 | system                                              | Restore launch-activity-item config mutation                                                                                                                                                                                      | rejected                                   | Did not hold final viewport state                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| 2026-06-01 | system                                              | ActivityRecord config-dispatch hook                                                                                                                                                                                               | shared-modern evidence                     | Required for apps whose layout depends on Activity-level config, but not currently installed by legacy                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| 2026-06-01 | system                                              | DisplayManagerInfo UID-gated hook                                                                                                                                                                                                 | shared-modern evidence                     | Required for display metric consumers bypassing app-process Display, but not currently installed by legacy                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| 2026-06-01 | compat                                              | ResourcesKey empty override fill                                                                                                                                                                                                  | active                                     | Shared helper; preserves viewport in resource key path                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| 2026-06-01 | compat                                              | App-process Display / WindowMetrics supplement skipped for system mode                                                                                                                                                            | current design                             | Resources bridge still installs; the design gate only applies to display/window supplement hooks                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| 2026-06-01 | legacy                                              | FlutterJNI viewport metrics bridge                                                                                                                                                                                                | active, per-app guarded                    | Covers Flutter/mixed shells; guard scope per target                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| 2026-06-02 | legacy                                              | LaunchActivityItem post-construction object mutation                                                                                                                                                                              | active                                     | Aligns legacy launch delivery with modern                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| 2026-06-04 | WeChat target-field                                 | Keep app-specific route alongside generic hooks, share target-field runtime property handling, and add the required write-side companion route for versions that need it                                                          | superseded                                 | Detailed version-specific evidence lives in `docs/private/wechat-target-field.md`. Replaced by the WeChat DisplayMetrics DPI route; do not reintroduce target-field hooks without fresh evidence                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| 2026-06-04 | WeChat 8.0.71 target-field                          | Replace stale constructor-field route with the verified getter/setter route shape                                                                                                                                                 | superseded                                 | Shared route registry evidence lives in `docs/private/wechat-target-field.md`. Kept as locator history only                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| 2026-06-07 | font system emulation                               | Add `system_server_font` as an explicit internal domain for `Configuration.fontScale`                                                                                                                                             | active / superseded fallback               | Douyin and Bilibili repros stopped flickering when only system_server font mutation was skipped; app-process font domains still scaled text. Kept as planner/runtime diagnostic state, not a compat custom-chain switch                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| 2026-06-07 | font system emulation                               | Route `FONT_SCALE` through field-level system_server scheduling and allow it only at `launch-activity-item`                                                                                                                       | active                                     | Unit policy tests cover viewport multi-entry scheduling and font launch-only scheduling. Avoids later config-dispatch writes that can surface as `CONFIG_FONT_SCALE` relaunches                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| 2026-06-07 | shared app-process viewport                         | Relative-scale app-process borrow targets preserve small-window dp geometry while applying target density in ResourcesImpl / ResourcesRead metrics                                                                                | active                                     | Shared unit tests cover ResourcesImpl and ResourcesRead window density compensation. This is package-neutral shared behavior; legacy inherits it through `app/src/main/java`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| 2026-06-08 | WeChat DPI                                          | Replace the old target-field route with the WeKit-style DisplayMetrics post-processing route as the official WeChat independent path                                                                                              | active                                     | Runtime check confirmed property publication, hook installation, and mutation callback on `q35.f` for 8.0.71; TabIconView supplement was rejected as disproportionate at DPIS custom values; details in `docs/private/wechat-target-field.md`. DPIS now only mutates returned `DisplayMetrics`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| 2026-06-09 | WeChat DPI                                          | Move method discovery to a shared WeKit-style DexKit locator with the static version table as fallback only                                                                                                                       | active                                     | Unit/source tests cover the DexKit rule, fallback ownership, and shared runtime mutation formula. Locator matches the `MMDensityManager` / `screenResolution_target_field` signature and logs whether `dexkit` or `static-route` installed hooks                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| 2026-06-09 | WeChat DPI                                          | Shared DexKit locator now falls back to extracted module native library paths when LSPosed cannot load `libdexkit.so` from `base.apk!/lib/...`                                                                                    | active / shared                            | Modern real-device WeChat 8.0.74 / versionCode 3120 reached `hook ready`, `callback hit`, and `applied` after this shared fix; legacy has source/unit coverage but no separate device run in this note. Keep as shared locator behavior, not a compat-specific route change; 3120 / `j65.f` is also in the static fallback table                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| 2026-06-15 | shared app-process font                             | Add an event-gated `resources_font` scheduler for Resources read-path font conflicts                                                                                                                                              | active / shared                            | Bilibili `resources_font`-only repro on Modern showed base/target font-scale alternation in shared Resources read paths; unit tests cover the shared scheduler semantics and Legacy inherits the fix through `app/src/main/java`. TapTap system-font repro later showed the same shared metrics-read boundary: read-side configuration writes must stay off, while metrics should not be downgraded from the target font factor by a lower system config. Read-conflict target suppression outranks Compose base suppression; non-Compose observations must not clear an established read-conflict target state. Compat `resources_font` uses `ResourcesImpl` as a low-frequency metrics seed plus `ResourcesRead` fallback; when `ResourcesRead` is installed only for font it skips viewport target resolution and `VirtualDisplayState` reuse while keeping metrics density synchronized with configuration; system font emulation does not let `ResourcesRead(getConfiguration)` force target `fontScale` on every read, but `ResourcesRead(getDisplayMetrics)` may fill `scaledDensity` from the target factor so read-side metrics do not downgrade an already-targeted font scale; Compose diagnostics can detach after the read-conflict target event is established; `ResourcesManager` write-side hooks remain for viewport and system font emulation |
| 2026-06-26 | Chrome WebAPK owner routing                         | Shared WebAPK owner extraction exists, but Legacy does not claim Chrome content app-process carrier support                                                                                                                       | active / partial                           | Shared unit tests cover conservative owner parsing; Modern device validation proves Android Resources and Chromium Java `WindowAndroid` can see WebAPK owner scale in Chrome, but that probe is installed from Modern package-ready libxposed routing. WebAPK splash package can still receive normal package hooks; Legacy does not add a separate Chrome WebAPK carrier route or promise final renderer scaling                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| 2026-06-27 | Chrome WebAPK logging policy                        | Keep WebAPK owner evidence low-volume and gate detailed Chromium probes                                                                                                                                                           | shared logging rule                        | Modern now installs the Chromium Java viewport probe only when `debug.dpis.webapk.chromium_probe_package` explicitly matches Chrome in a debug build; shared owner bridge logs only state changes and value changes. Legacy inherits the shared owner parser/log wording but still does not claim Chrome content carrier support                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| 2026-06-28 | Legacy Chrome system marker handoff                 | Legacy `system` mode on Chrome can publish a fresh system marker, but the visible app-process effect remains metrics-only                                                                                                         | active / Chrome-specific evidence          | On `192.168.5.131:5555`, Chrome saved as `viewport.mode=system` first logged `LegacyResourcesRead(getConfiguration)` marker miss `reason=stale`, then the same launch observed `result=hit, ageMs=24` plus `LegacyResourcesManager (metrics) override`. `dumpsys activity` still showed Chrome `CurrentConfiguration` at the platform `sw462dp / 374dpi`, so this route proved marker publication/app-process handoff rather than launch-time Activity `Configuration` rewrite. Treat “Legacy Chrome system mode not effective” as “launch-time system marker is consumed by the app-process bridge, but legacy does not currently provide a stronger Chrome system viewport mutation path” rather than as a pure scope/config failure                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| 2026-06-28 | Legacy Chrome stronger launch-time system viewport  | Let legacy `launch-activity-item` commit viewport `Configuration` for resolved system-mode packages, not only publish a marker                                                                                                    | active                                     | `PerAppDisplayConfigSource` already suppresses compat/off viewport targets in system_server, so `applyConfiguration(configuration, environment)` at `launch-activity-item` strengthens only `system` / `auto->system` launches. Focused unit tests cover `system` rewriting `462x1001@374dpi` to `924x2002@187dpi` and `compat` staying unchanged. This is intentionally stronger than the earlier marker-only legacy behavior. If Chrome still ignores content scaling after this, the remaining boundary is Chromium content consumption rather than launch-time Activity `Configuration` handoff                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| 2026-06-28 | Legacy Chrome launch-item object mutation follow-up | Mirror the modern two-stage launch path in legacy by mutating constructed `LaunchActivityItem` fields (`mCurConfig`, `mOverrideConfig`) after constructor proceed, not only raw constructor args before proceed                   | active                                     | On `192.168.5.131:5555`, Chrome kept consuming fresh system markers in app-process logs while no legacy `launch-activity-item apply` evidence appeared from the constructor-args path. The likely missing boundary was post-construction object fields on platform builds where the effective launch config is held on the item instance. Keep logs low-frequency and package-scoped. This route is meant to prove whether legacy can hand the stronger launch configuration to Chrome before blaming Chromium renderer consumption                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| 2026-09-04 | shared app-process viewport                         | Reject incomplete display configurations for viewport mutation, preserve eligible font-only updates, reject non-positive font-scale writes, and derive Display fallbacks from valid physical metrics when no shared record exists | active / device validation pending         | Affected-app diagnostic showed `ResourcesImpl` / `ResourcesRead` writes against zero-valued display fields and skipped `Display` overrides with `no_package_scoped_override`. Shared behavior is inherited from `app/src/main/java`; validate on Legacy before calling the startup stall resolved                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |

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

## 2026-11-23 Legacy resource-read churn fix

The Legacy app-process entry now uses the same HookExecutionPlan/resourcesReadPolicy boundary as
Modern. ResourcesImpl/ResourcesManager creation-time projection remains enabled for viewport
configuration, while Legacy Resources.getConfiguration/getDisplayMetrics viewport replay is
installed only for COMPAT. Font-only read hooks remain available and apply only FontScaleOverride.
This removes the Legacy bypass that installed viewport getter hooks whenever viewport was
configured, which caused repeated Resources reads during QQ startup.

Legacy QQ before/after evidence on OPPO PJZ110: the supplied pre-fix package had 167 frames with 166
jank, maximum frame 4889ms, and 56 GC events totaling 9910ms; DPIS font resource calls were
259919/259918. The fixed Legacy cold-mini package had 67 frames with 10 jank, maximum frame 19.6ms,
and 23 GC events totaling 3048ms; DPIS font resource calls fell to 40702/40701 and viewport
display-metrics reads were only 2. The fixed package still passed mini entry, left-bottom
resize [759,144-1020,608] to [584,144-1021,920], and fullscreen restore. This is a marker-backed
device result; the original package had an invalid outside_session workload report, so comparison is
trace-wide rather than gesture-window causal proof.

## 2026-11-12 Frozen route and scope ownership

Legacy app-process Resources hooks use the same generation-bound route context as Modern: SYSTEM
remains system-server-owned, COMPAT remains app-process-owned, and getter callbacks do not reread
route policy or hand ownership across writers. Display source baselines are captured at process
start and are immutable for the generation; projected output is accepted only as an exact expected
result, never as a new source.

DISPLAY, WINDOW, and UNKNOWN are explicit scope states. UNKNOWN is fail-closed, metrics cache
entries require matching scope and source, and package-aware display reads cannot fall back to
another package's current state. The route behavior is covered by JVM transition tests; this does
not substitute for device A/B evidence.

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

## 2026-11-03 Shared app-process route corrections

The Legacy flavor shares the app-process Resources and window-classification
code, so four corrections from the same review apply here unchanged.

1. A display-scoped inset callback keeps one rectangle. `ResourcesImpl` derives
   from the observed pixels when `ViewportOverride.isInsetContentPixels`
   matches, and `ResourcesImplResultSelector` now ranks that result above
   `PUBLISHED_RECORD` and `TRUSTED_DISPLAY`. Previously a published record or a
   trusted display target won, so the configuration height came from max
   bounds (`2376px`) while the metrics stayed at the content height (`2208px`).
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

## 2026-11-11 Unified viewport audit and shadow evidence

Status: JVM verified; device A/B remains pending.

Shared Legacy/Modern viewport code now records one capture-gated audit model at the app-process
projection, system-server marker, and `EnvironmentWrite` boundaries. Events carry the resolved
owner, source/input fingerprint, shadow expected result, actual result, scope, and whether a
mutation occurred. Aggregate counters remain for stable reuse/rewrite, while the first effective
transition or first system-result consumption emits a `viewport_effect` event with start/end epoch
time and `durationUs`. Repeated identical writes stay aggregate-only. Confirmed `SYSTEM_SERVER`
ownership fails closed when its result is unavailable; unresolved ownership retains fallback. System
display scope and window scope are reported separately; an unknown scope is retained when no
reliable window identity is available.

This evidence does not change `system`/`compat` route selection and does not establish a performance
fix. Device A/B still needs to correlate these events with system-server display/window state and
app Resources/WindowMetrics.

## 2026-11-23 Shared resource projection route refactor

Status: shared implementation and Legacy r1424 stored-metrics route verified. Plan:
docs/superpowers/plans/2026-11-23-resource-projection-route-refactor.md.

The shared app-process route binds source baselines per ResourcesImpl identity, tracks
DISPLAY/WINDOW/UNKNOWN episodes per identity, and uses one decision for Configuration and stored
Metrics density/pixels. COMPAT preserves Configuration source density for every package and scope;
stored Metrics uses the settled target. Modern libxposed and Legacy XposedBridge adapters keep
distinct callback lifecycles while consuming the same state and decision contract.

Legacy ResourcesManager create/key hooks remain intentionally disabled by its navigation-stability
policy. Legacy r1415 device evidence verifies ResourcesImpl writes, later getter Decision hits,
Configuration density 480 and target Metrics density 404, and no QQ process death. A dedicated stale
cross-scope rejection and visual/performance validation remain open.

## 2026-11-23 ResourcesRead density shortcut correction

The shared ResourcesRead hook no longer returns solely because a process-wide density cache matches
before resolving the current Resources identity. It applies a bound identity/generation decision
first, so equal-density WINDOW and DISPLAY results can still use their distinct pixel geometry.
ResourceProjectionDecision applies only changed Metrics fields to keep repeated reads idempotent.
The focused same-density WINDOW behavior test passes in Modern Debug; both Modern and Legacy Debug
assemblies pass. Post-build adb devices was empty and adb connect 192.168.5.130:5555 timed out
(10060), so Legacy device validation remains pending. The separate Display callback density consumer
retains its own default-display semantics and leaves callback pixels unchanged.

## 7. 2026-11-27 shared resource projection correction status

The shared runtime received an identity-bound source correction after the Modern r1659 package still
showed a relative-scale source ladder. ResourceProjectionCoordinator now reuses the immutable
ResourceProjectionRegistry baseline for display-scoped ResourcesImpl callbacks with a real resource
identity and generation; window-scoped callbacks retain their current source path.
ResourcesImplHookInstaller no longer converts an unknown generation to 0L.

This shared change compiled for both Modern and Legacy. No Legacy device behavior or new diagnostic
was run in this interval. Legacy remains a required build and runtime attribution surface, but no
performance or viewport correctness claim is made until the next authorized workload evidence.

## 8. 2026-11-27 structural viewport/resource consolidation

The shared resource projection implementation now has one viewport domain root. Viewport model/state
owners are under `viewport/model` and `viewport/state`; framework-neutral projection orchestration
is under `viewport/runtime`; Android/Xposed resource and display adapters are under
`viewport/platform`. The old viewport-specific `resources/model`, `resources/state`,
`resources/projection`, `resources/hooks`, `resources/fallback`, and `runtime/display` production
directories are empty.

Legacy remains a separate Xposed contract. `ResourceReadHooks`, `ResourceWriteHooks`, and the Legacy
display bridge remain in the Legacy source set and delegate to the new shared/platform owners; no
Legacy entry was replaced by a Modern-only path. Font remains a sibling domain, while shared
`FontMetricsRead` and `ResourcesReadHookPolicy` stay in generic `runtime/resources`.

Verification: both Modern and Legacy Kotlin compilation and Debug APK assembly passed. No Legacy
device run, unit tests, APK installation, QQ diagnostic, or behavior regression was performed during
this structural phase.

## 9. 2026-11-27 shared resource-hot-path contention correction

The r1676 QQ package identified synchronized reads in shared viewport state as a measurable
cross-flavor performance concern. The affected shared code is not a Legacy fallback:
`ResourceProjectionRegistry` keeps identity baselines and decisions, `VirtualDisplayState` keeps
bounded publication records, and `WindowScopeResolver` keeps detector ordering.

An attempted immutable-snapshot optimization for these shared reads was reverted after the broader
Modern suite reported behavior failures in ResourcesImpl and resolver lookup expectations. The
shared production route still uses its original synchronized state containers; the measured
contention remains an open performance lead. Modern/Legacy compilation and focused state tests had
passed before the broader-suite failure; no Legacy device behavior claim is made.

## 10. Shared source gate correction after r1676

The shared correction keeps the ResourcesImpl path as the app-process resolution owner, requires
identity and ProcessRuntime generation for APP_PROCESS ResourcesManager configuration/key callbacks,
consumes only same-generation published display records, and passes through on display misses.
ResourcesRead display misses now pass through instead of independently deriving and publishing
viewport results; window/inset and system-owned compatibility paths remain available. Modern and
Legacy production Kotlin compilation and Debug APK assembly passed. Modern focused source-gate tests
passed; no Legacy device behavior claim is made. The authorized device was offline, so installation
and runtime validation remain pending.

## 11. Static Metrics source gate

The shared MetricsProjection path now fails closed for display-scope callbacks that lack a
same-identity baseline or prior projection. It no longer treats an unbound callback's current
density/smallest-width as a fresh physical source; window/inset behavior remains available. Modern
and Legacy production Kotlin compilation passed. Device and full-suite validation remain pending.

## 12. 2026-11-27 r1816 Modern evidence and shared read-contention correction

The r1816 package is Modern DPIS `2.3.3-debug.r1694-eb966582`. It confirms the shared source gates
are active and reports the same Perfetto evidence: display ResourcesRead misses pass through;
ResourcesManager does not independently derive/publish;
`ResourceProjectionRegistry.IdentityWeakMap.get` still contends in the old package; the shared
correction now uses concurrent reads with write-side weak-reference cleanup. This shared change
compiled for Modern and Legacy and the focused resource-projection tests passed after preserving
known-identity first-source behavior. No Legacy device behavior or performance claim is made.

## 13. 2026-11-27 final static verification

The shared runtime now rejects stale published display geometry before writing a mismatched density,
preserves same-density stable-record refresh, and keeps production ResourcesRead display misses
pass-through. The explicit ForTest ResourcesRead route is isolated for callback contract tests.
Relative-scale resolver memoization is package/target/physical-display/short-TTL bounded and returns
only an already-applied result; it does not promote a projected result to a fresh baseline.

Final verification passed: Modern report directory `testModernDebugUnitTest` contains 2,278 tests
with zero failures/skips; Legacy `testLegacyDebugUnitTest` contains 2,285 tests with zero
failures/skips. Both Debug APK assemblies and `git diff --check` passed. The authorized device
`192.168.5.130:5555` was not listed by `adb devices -l`; no installation or marker-bounded QQ
workload was run, and no jank-fix claim is made from the r1816 unbounded trace.

## 2026-11-29 shared COMPAT Configuration density candidate

A 2026-11-29 shared COMPAT Configuration-density candidate was built for both flavors and tested on
Modern. QQ stayed alive during cold-mini, restore, and in-mini resize; all three functional checks
passed, but read_assert/from=441_to=436 did not approach zero and the final same-workload result
reached 618287. The candidate was reverted. No Legacy device behavior claim was made, and no jank
fix is claimed.

## 2026-11-29 resource route ownership correction

Legacy secondary-process suppression now passes `executionPlan.viewportEnabled` through both
ResourcesImpl and ResourcesManager write hooks, so a font-only secondary process cannot re-enter
viewport projection through a hard-coded `true` route. Shared ResourcesRead registration is
capability-specific: configuration-font-only plans install `getConfiguration()`, metrics-font-only
plans install `getDisplayMetrics()`, and viewport plans install both. ResourcesManager creation
seeding requires an explicit Configuration/ResourcesKey identity and does not use manager-global
configuration for an unscoped Resources return.

Current post-fix verification: the Modern XML report directory
`app/build/test-results/testModernDebugUnitTest` contains 2,287 tests with zero failures/skips;
Legacy `app/build/test-results/testLegacyDebugUnitTest` contains 2,294 tests with zero
failures/skips. Both Debug APK assemblies passed. The current APK hashes are Modern
`7c2f2ebd08d57e9853548c65c2d5b543136253ce5c7ab6e64c78fd549f1a83e5` and Legacy
`5a0ef7e5ed4339b907577f6deb2bbce7585c21a3bdbb8d0171d3072bd0ef14d6`. No authorized `192.168.5.*`
device is online, so installation and QQ loading/scrolling/interaction performance remain
unverified.
