# Modern Runtime: WeChat Route

> Scope: WeChat route adjustments and active, superseded, and rejected records.
>
> This is a living investigation document linked from `docs/modern-runtime-resync.md`. Source records, dates, statuses, measurements, and uncertainty are retained.

## Status Contract

- Per-record status and evidence wording below is authoritative for that record.
- Event dates are not treated as document update dates unless the source states that explicitly.
- Code/JVM evidence does not establish device or performance verification.

WeChat route adjustments and detailed status history, with private-note references retained.

### 2026-10-15 WeChat Relative Ownership Adjustment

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


### WeChat Route Notes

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
