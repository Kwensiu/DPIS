# Legacy Runtime: Density and Perfetto

> Scope: Density writes, Perfetto/capture evidence, environment write surfaces, and repeated-scaling investigations.
>
> This is a living investigation document linked from `docs/legacy-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

## 2026-11-10 Density write trace session boundaries

`DensityWriteTrace` now resets its per-writer sampling and gate-report budgets on
an inactive-to-active capture transition. Calls outside a capture do not consume
the budget, so the first four gate records describe the current capture rather
than process startup.

The shared app-process trace covers the SYSTEM window-metrics projection, the
ordinary metrics projection, and the `ResourcesImpl`/`ResourcesConfiguration`/
`ResourcesManager` stable-target configuration and metrics paths. The trace is
observation-only; no Legacy or shared viewport ownership decision changes. This
improves attribution evidence but does not by itself claim to resolve QQ jank
or the anomalous density ladder.


## Update Log

- 2026-06-21: shared feedback diagnostic LSPosed timeline semantics now keep
  same-timestamp runtime events in stage order (`begin`, `applied`/`skipped`,
  `end`), and explicit `DPIS_VIEWPORT*` evidence no longer misclassifies to the
  generic font route when the message also mentions `fontScale`. Shared
  diagnostic runtime hotpath evidence now covers selected compat
  viewport/resources boundaries including runtime marker observation,
  `ResourcesManager` override, `ResourcesImpl` observe/override/stable target,
  and `ResourcesRead` configuration/display-metrics overrides.
- 2026-06-21: shared app-process viewport diagnostics now include first-hit plus
  counted-sample `runtime.display.DisplayHookInstaller` and
  `runtime.window.WindowMetricsHookInstaller`
  runtime-hotpath evidence. Repeated callback evidence carries `hitCount` and
  `suppressedCount`, aimed at rapid-scrolling repros where callback hit versus
  skipped supplement behavior needs to be separated before drawing conclusions.
- 2026-06-21: shared diagnostic log behavior now carries
  `diagnosticLogFingerprint=diag-log-2026-06-21-counted-hotpath-v1` in the app
  hook plan and Display/WindowMetrics supplement readiness/probe evidence. Bump
  `RuntimeDiagnosticLogFingerprint.VALUE` whenever runtime diagnostic log
  semantics change.
- 2026-06-01: initial tracker created.
- 2026-06-01: shared modern route evidence confirmed auto absolute-width route
  needs ActivityRecord config-dispatch plus DisplayManagerInfo in addition to
  app-process Resources/Display supplements. legacy does not currently
  install these two shared modern system_server entries.
- 2026-06-01: added FlutterJNI viewport metrics bridge for Flutter/mixed
  shells; ViewRoot probing is inactive diagnostic evidence.
- 2026-06-02: added LaunchActivityItem post-construction object mutation to
  align legacy launch delivery with modern.
- 2026-06-03: consolidated app-process viewport policy into a domain switch
  with per-app guard configuration.
- 2026-06-04: WeChat target-field route no longer suppresses generic app-process
  hooks; shared target-field runtime property handling now writes and reads with
  persistent fallback. Legacy shares the write-side companion route support
  used by versions that need it.
- 2026-06-08: WeChat target-field hooks were superseded by the official WeChat
  DPI route. The compat app-specific route now hooks no-arg `DisplayMetrics`
  methods on the version-specific WeChat density-manager class and
  post-processes `density`, `densityDpi`, and `scaledDensity` from the
  configured DPI.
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
- 2026-06-22: shared Paint/TextPaint field-rewrite fallback now uses libxposed
  argument replacement instead of a post-call `setTextSize` rewrite. It remains
  independently selectable, but observes TextView/layout owned writes and keeps
  Paint provenance as the fallback write authority. Paint fallback provenance is
  resolved in one tracker pass per write. Active diagnostics include Paint
  fallback caller summaries so shared Legacy/Modern field-rewrite evidence can
  distinguish self-drawn fallback use from stronger TextView/layout candidates.
- 2026-06-07: updated the route map to show system font mode explicitly and to
  split the app-process Resources bridge from the Display / WindowMetrics
  supplement that is skipped when viewport resolves to system.
- 2026-06-07: shared modern system_server package selection is now
  field-aware per entry. This records shared-code behavior for 100/101 review;
  legacy still does not install the shared modern system_server entries.
- 2026-06-07: shared app-process relative-scale borrow handling now keeps
  small-window width/height dp owned by the window manager while deriving target
  density locally for `ResourcesImpl` and `ResourcesRead(getDisplayMetrics)`.
  This avoids using compat app-process routes to publish display baselines from
  a borrowed small-window result.
- 2026-06-08: shared relative-scale app-process consumers now classify matching
  local or target runtime records as borrow targets. This covers flexible-window
  mixed configurations where `smallestWidthDp` has reached the target but
  width/height and density still describe the source window.
- 2026-06-09: shared WeChat DexKit locator gained an extracted native library
  fallback for LSPosed module classloaders. This preserves DPIS legacy native
  packaging used by existing HyperOS native proxy paths while allowing DexKit
  to load from `/data/app/.../lib/<abi>/libdexkit.so` when
  `System.loadLibrary("dexkit")` cannot resolve `base.apk!/lib/...`.
- 2026-06-09: shared review follow-up tightened WeChat DPI config recovery.
  Legacy `wekit_dpi` migration no longer overwrites an official mirror value,
  3120 / `j65.f` is recorded as a static fallback, save failures no longer
  publish runtime properties, and recovery always clears the fixed WeChat
  property pair when no enabled WeChat DPI value exists.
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
- 2026-06-14: shared runtime property fallback no longer lets global debug
  mirrors mark a package as configured. This keeps boot-time app-process hooks
  able to fall back to persisted LSPosed delivery when always-running targets
  start before DPIS has replayed volatile per-package runtime mirrors.
- 2026-06-26: shared app-process Resources and Display hooks can now resolve a
  Chrome WebAPK owner only when the carrier process is `com.android.chrome` and
  launch/lifecycle evidence identifies `SameTaskWebApkActivity` with an
  `org.chromium.webapk.*` owner. The hot path reads that owner's runtime
  property store; Legacy does not add a separate WebAPK carrier route. Modern's
  Chrome package-ready Chromium Java probe is diagnostic evidence for Modern
  only and does not change Legacy support claims.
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
  Shared app-process code; Modern and Legacy see the same resource route.
- 2026-10-05: Chrome's tab grid is a shared relative-scale limit. The page snapshot
  animates from the physical width while the toolbar and card use the published
  width. The clicks do not change WindowMetrics, so the shared viewport route
  cannot see those frames. No Chrome-only route was added.
- 2026-10-11: A system-mode preference without a current system_server result
  marker no longer suppresses the app-process fullscreen fallback. The app route
  defers only after a current marker with system_server provenance; this keeps
  AUTO effective when system hooks are enabled but their mutation route did not run.
- 2026-10-12: Shared with Modern. AUTO relative launch is applied in modern
  system_server from physical max bounds. Explicit compat is stripped before
  delivery. A system_server launch write stopped the cover-edge stretch and
  was not kept, because compat must not require a system-framework hook.
  Legacy still skips a compat viewport if one arrives. Compat Display
  callbacks stay untouched, including density.
- 2026-10-15: Shared with Modern. A configuration still at the source width
  is scaled on the generic app path. It is left alone only after it shows
  the published width and height. When that width and height are already
  published but the density is still physical, the app process writes the
  published density and keeps that display result. It does not scale again.
- 2026-10-22: Shared with Modern. MultiApp viewport runtime properties and
  runtime markers now include Android user ID in transient and persistent
  namespaces. system_server resolves the target user from the target app UID
  and skips selection when UID evidence is missing, rather than defaulting to
  user 0. Unit tests and both Debug builds pass. PJZ110 confirmed distinct
  Chrome 80%/160% values and marker namespaces; MultiApp system hook remains
  ineffective (`scopeSelected=false`), and initial zero-sized resource callbacks
  Device verification remains mixed: one fresh-task run reached
  `360x792 @ 480dpi`, while subsequent fresh-task runs received
  `288x634 @ 600dpi` again. system_server still logs the old package-only
  marker key (`debug.dpis.vprtm.0f493ae6`), indicating the updated runtime has
  not been consistently reloaded. Require system_server reload and repeated
  fresh-task checks before considering the change device-verified.

- 2026-11-01: Shared with Modern. QQ diagnostic 19 showed that launch-field
  ownership was corrected, but the app process still alternated between
  fullscreen `1080x2376@578`, stale window `1080x2208`, and `650dpi`. The
  Resources display-metrics fast path could reuse raw metrics returned while
  system_server owned the relative viewport before ownership was checked, and
  it also remembered that raw result. The shared read hook now resolves
  `metricsCarryRelativeResult` before either metrics reuse check and does not
  cache raw system-owned metrics. Focused Modern Resources reuse tests pass;
  a new device run is still required for Legacy/Modern QQ visual confirmation.

- 2026-11-01: Shared with Modern. Diagnostic 20 showed a persisted
  system-server marker being treated as already applied even though its result
  did not reconstruct the current physical bounds: QQ briefly exposed
  `299x658@650` before the valid `299x532@578` or `299x658@578` result arrived.
  Launch resolution now rejects a complete marker whose result dp and density
  cannot reproduce the callback pixels within rounding tolerance, preventing a
  stale marker from being copied into `LaunchActivityItem`.
- 2026-11-01: Shared with Modern. The window return-transition boundary now
  separates retained `activeWindow` confirmation state from current resource
  ownership. A display-shaped configuration is not treated as window-scoped
  after the first fullscreen observation, while a configuration matching the
  real smaller window remains window-scoped until the episode is confirmed
  closed. This prevents the first fullscreen Resources callbacks from being
  rewritten with the old window geometry. Focused tests pass; device behavior
  remains unverified.

- 2026-11-01: Shared with Modern. Diagnostic 2204 separated QQ's list Activity
  from the floating share Activity. The list kept the system-server result
  (`299x658@578`), but the share Activity exposed `360x640@480` resources and
  `1080x1920` physical metrics. Process-wide system ownership incorrectly
  skipped that secondary configuration. ResourcesImpl, ResourcesManager, and
  configuration reads now defer only when the current configuration matches
  the published system-server result; a distinct window-local configuration
  can use the app-process projection without changing display marker ownership.
  Device validation is still required.


## 2026-11-10 Environment write surface matrix

`EnvironmentWriteSurfaceMatrixTest` exercises system-server effects beyond the top-level `Configuration`. It checks frame ownership for relayout and display-policy entries, DisplayInfo dimensions and density for display-content configuration, and propagation into direct and merged nested Configuration objects during config dispatch. Repeated calls must converge without another effective write. Android JVM tests initialize `Rect` fields explicitly because the platform stub does not implement its multi-argument constructor.

App-process projection boundaries are covered separately by `AppProcessDensityProjectionTest`: relative and absolute targets, physical-pixel preservation, system-marker non-reprojection, explicit font multiplier composition, invalid metrics, and the currently observed repeated-relative-configuration ladder. The surface matrix does not imply real framework reflection compatibility; its fake containers validate DPIS field selection and mutation semantics only. Cross-process system-property behavior, concurrent callbacks, and OEM callback ordering remain device-only evidence.

The launch-route oracle is now independently pinned by `ViewportResolverNumericOracleTest`. With a 400x880 dp source at 420 dpi and a 1050x2310 px physical rectangle, 30%, 150%, and 300% targets must resolve to 120x264@1400 dpi, 600x1320@280 dpi, and 1200x2640@140 dpi respectively, while preserving physical pixels. Absolute 600 dp has the same expected result as 150%. Invalid scales, non-positive source geometry/density, and stale incoming dp fields are exercised separately. A 1200 dpi source whose pixel-derived dp rectangle remains plausible is still accepted, matching the transient policy's requirement for corroborating geometry rather than a density-only cutoff. Ten repeated launch resolutions must retain the 150% oracle and cause no effective writes after the initial mutation.

Marker-dependent lifecycle, workload, and generated operation tests preflight JVM marker publish/read with an explicit user. This proves only the in-process test harness, not cross-process SystemProperties. The operation model can replay a failing seed and greedily remove events while the failure persists; failure output includes the minimized sequence. A 200x400 window against a 1050x2310 display is checked against the generic geometry rule. The Android JVM Configuration stub cannot provide hidden windowConfiguration evidence, so the resolver remains UNKNOWN; a local launch result is allowed, but no display baseline marker may be published. `LaunchViewportMarkerToleranceTest` exercises the marker through publish and launch resolution: at 600x1320 dp and 280 dpi, reconstructed physical-pixel deltas of 4 px in width and 6 px in height are accepted, while N+1 forces recomputation. It also pins a real quantized result: 658x1448 dp at 262 dpi reconstructs to 1077x2371 px, 3/5 px from the original 1080x2376 px rectangle; this must reuse the marker rather than compound scaling. These cases protect the integer-rounding allowance without bypassing target, user, or configuration-signature checks. Real platform reflection, OEM detection, ResourcesImpl/ResourcesManager mutation, cross-process properties, and callback timing remain device-only evidence.


## 2026-11-12 compat fixed-point input gate

The shared app-process viewport read path now treats non-positive metrics geometry as invalid viewport input. A `DisplayMetrics` value with `widthPixels <= 0` or `heightPixels <= 0`, or non-positive/non-finite density values, is passed through without viewport projection, cache insertion, or baseline replacement. Font-only handling remains separate. This prevents an uninitialized `0x0` metrics object from becoming a compat source and causing later source-change resolution.

The diagnostic report now prints both requested and effective viewport mode. `auto` is system-first when system hooks are enabled; only an explicit `compat` capture proves the app-process fixed-point route. The new guard is covered by callable Resources/cache tests. It is not a performance claim; device A/B or Perfetto evidence is still required.

### Compat ownership and invalid-source boundary

Compat app-process projection rejects zero or negative geometry and non-finite or
non-positive source density values without mutating the baseline or projected
cache. Invalid callbacks pass through and emit only low-volume audit evidence.
When a process snapshot freezes `APP_PROCESS + COMPAT`, `ResourcesImpl` callbacks
retain that owner without re-reading store or marker ownership; `SYSTEM_SERVER`
and `UNKNOWN` behavior is unchanged.
