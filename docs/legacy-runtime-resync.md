# Legacy Runtime Route Resync

> This is the entrypoint for the Legacy viewport/runtime route. Stable route semantics, current baseline, evidence rules, maintenance rules, and open questions remain here; detailed investigations and historical ledgers live under `docs/legacy-runtime/`.

> Original working title: `App-process density projection baseline`.

## 0. Scope and Status Contract

- Read this document before adding, changing, or removing any Legacy
  viewport/runtime route. If the change touches shared runtime code under
  `app/src/main/java/io/github/kwensiu/dpis/`, also read
  `docs/modern-runtime-resync.md`.
- For WeChat-specific investigation notes and the native target-field route,
  see `docs/private/` (not committed).
- For LSPosed log diagnostics, see `docs/lsposed-diagnostics.md`.
- Date-stamped findings go to the archive file for their topic, not below `Appendix A`;
  this entrypoint keeps only semantics, route maps, and indexes. The archive files are
  `history.md`, `system-route-evidence.md`, `resources-windowmetrics.md`,
  `density-perfetto.md`, `font-route-investigations.md`, `qq-window-ownership.md`, and
  `diagnostic-runtime.md` under `docs/legacy-runtime/`.
- Keep the current route contract, route maps, and archive links here. Put complete
  date-stamped experiments, failed attempts, and evidence limits in the linked topic
  archive; keep only a short current-state summary in this entrypoint.
- Do not delete historical route records unless they are duplicated or
  misleading. Prefer marking them `active`, `inactive`, `superseded`,
  `rejected`, or `unknown`, with a short reason and the evidence that changed
  the decision.
- Keep the tree and ledger aligned: when a route moves between active and
  inactive use, update both the route tree and the experiment ledger.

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
Debug viewport and font-scale edits sync properties from the committed store
without reopening the Legacy XML mirror. A requested automatic restart needs
a successful save and property sync. Legacy requires no Modern remote snapshot.
Sync failure keeps the local edit and logs the failed stage. A restart-only
request requires no publication.

### Imported Typeface File Fallback

Legacy Typeface hooks share the Java file fallback with Modern: after Provider
failure, try the catalog file, then published exact-ID TTF, OTF, TTC, and the
shared TTC for a face ID. A failed candidate does not stop later attempts, and
all attempts retain the selected TTC index. The shared loader uses
`Typeface.Builder` without a fallback family; if no candidate loads, keep the
app's original Typeface rather than substituting face zero. This does not add
the Modern Flutter native asset-replacement route to Legacy.

### Generated Xposed82 entry registration

LegacyHookEntry uses the real encase loadZygote/loadSystem/loadApp dispatch and delegates to
`runtime.legacy.Xposed82Runtime`; the entry FQCN remains stable.
loadZygote is publicly available but deprecated: it is retained because ZYGOTE dispatch occurs
synchronously inside Xposed82Entry.initZygote before fork and before the raw init callback;
loadSystem excludes ZYGOTE and is not timing-equivalent. No deprecated no-op event DSL or
constructed PackageParam is used.

LegacyModuleHook and old aggregate installers are removed. Focused owners handle
resource creation/read, Display, field rewrite, Typeface, system-server, Rust,
self activation, and WeChat.
One minimal `runtime.legacy.Xposed82HookRegistration` keeps native classic
before/after registration and its synchronous Unhook receipt. A public Yuki
classic migration was evaluated and rejected: YukiHook1.5.1 swallows registration
failures, so once-submitted guards could be inherited across fork and block
required loadSystem retries. Native callback protection also preserves outcome
recovery and other modules' callback order without invoking the original
through a private chain. Native API use is confined to this flavor registration
boundary, preference transport, and framework logging.

Home Hook hot reload requires the Modern service lifecycle. The Legacy build reports that
requirement directly. Reboot and SystemUI actions use the same root/Android paths in both flavors.
Restart scope reads the active app scope from `XposedService.scope` in Modern. Legacy has no scope
service, so the action reports the scope as unavailable and does not stop apps. Scope changes made
while a Modern operation runs take effect on the next operation. The operation skips both the
`android` system framework, which
requires a cold or hot reboot, and the running DPIS package. DPIS force-stops selected apps first,
then sends `TERM` to the verified SystemUI process if selected. The batch uses the signal command's
result. A preparation notification appears while DPIS reads the scope; once targets are known,
count-only progress reports processed and stopped totals and is replaced with a success or failure
notification. Notification permission does not gate process actions; when posting is unavailable
DPIS continues and gives a one-time permission hint. The dedicated SystemUI action waits for the
replacement process.
Feedback diagnostics abort before restarting a target if pending runtime properties fail to sync.
Restart scope revalidates each target against its captured installation identity before attempting to
stop it. Pending runtime property synchronization is not a prerequisite, so a sync failure does not
prevent stopping. The notification reports counts but no per-app reason. The ordinary Start action
can still use the Android launcher intent after a sync failure.
The main editor and target launch serialize pending viewport and font writes for the same package
under one 12-second deadline, including time spent waiting for a write in progress. Template and
enable/disable publication paths register the target in the same pending tracker before asynchronous
writes. The launch path force-registers a target when no editor pending exists and performs the
bounded startup sync under the same owner/package lock. Persistent
`persist.debug.dpis.*` fallback writes are best-effort; a failure does not stop synchronization,
while a live property write failure or timeout still aborts before force-stop. QuickConfig
writes properties outside `PendingRuntimePropertySync`, so an in-flight viewport command with older
settings can overwrite its newer value.
Before issuing force-stop, `ScopeStop` checks eligibility and
compares the UID, base APK path, native library directory, and last update time with the values
captured after confirmation. It skips a target if it detects an installation change.
An installation replaced after revalidation and before `ScopeStop` starts the root command
can still be force-stopped because the command targets the package name for the selected user.

Status: source implementation and static review are complete. The 2026-11-26 baseline dual-flavor
suite had 2,275 Legacy tests with zero failures/skips, and the APK metadata audit passed. A clean post-reboot Legacy install matched the
local APK and QQ launched cold, but the captured LSPosed interval did not contain a DPIS QQ callback
record; it did contain the Legacy self-activation registration boundary. Flavor switching also
produced stale Modern AUTO-restore resource errors before reboot, so those entries are excluded from
Legacy behavior conclusions. Full registration ownership cannot be claimed until a public Yuki API
preserves synchronous failure/retry and callback contracts.

### Window Semantics

The shared `viewport/window` layer keeps four meanings separate:

- capability: whether a vendor/framework exposes flexible-window support;
- policy: whether an app or ratio is allowed by that framework;
- state: whether the current task is fullscreen, freeform, split-screen, or
  unknown;
- geometry: the current bounds, app bounds, and maximum bounds.

Near-fullscreen or inset-shaped geometry requires independent window evidence to establish
WINDOW ownership. Use an independently window-owned callback or recorded window evidence.
Otherwise use a matching display result or keep the callback scope `UNKNOWN`.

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

```text
Viewport mode
  auto
    -> system hooks enabled  => system
    -> system hooks unavailable or ineffective => compat

  system
    -> system_server mutation route
    -> app-process Resources bridge remains installed for resource sync/fallback
    -> app-process Display / WindowMetrics supplement is skipped by design

  compat
    -> app-process resource/display/window route
    -> explicit app-process route when selected


Font mode
  system
    -> internal system_server_font domain
    -> legacy system_server launch-activity-item writes
       Configuration.fontScale only
    -> internal app-process semantic supplements:
       activity_thread_font, resources_font, webview_text_zoom

  compat
    -> app-process field-rewrite route
    -> automatic defaults exclude resources_font
    -> resources_font remains manually selectable for read-path value rewrite
    -> custom hook-chain UI controls this mode only
```
Legacy WebView text zoom uses the shared `HookPlanRunner` route when `webview_text_zoom` is
selected. `WebView.getSettings()` corrects its returned object and registers the concrete runtime
`setTextZoom(int)` method once by `Method`; the concrete base setter is retained when available.
Callbacks preserve original-write-then-target-write behavior under `INTERNAL_UPDATE`. Legacy API 82
has no stable hook IDs or hot-reload callback, so registration is process-scoped; X5 remains on its
independent route.

The app-process pre-install diagnostic records the flavor-resolved viewport intent: Legacy
SYSTEM leaves the Display/WindowMetrics supplement unselected, while COMPAT selects the local
resource/display/window routes. This is selection evidence only; synchronous Xposed registration
receipts report actual call outcomes, and later callbacks/mutations remain independent runtime
evidence.

The process snapshot can remain `UNRESOLVED` until a display-scoped system marker is observed.
ResourcesImpl and ResourcesManager may then consume that record for an effective SYSTEM route;
they must preserve its system provenance instead of republishing it as APP_PROCESS. Without it,
explicit SYSTEM remains fail-closed. AUTO fallback follows the frozen route's `autoFallbackAllowed` bit, while COMPAT remains app-process-owned.

### Preference Boundary (LSPosed 2.3)

Status: active compatibility boundary.

Legacy remains the only hook family that owns the classic
`XSharedPreferencesAdapter`. It is implemented in the Legacy source set as a
Kotlin snapshot adapter and is used only when the runtime-property bridge or a
Modern remote-preferences service is not available. The Legacy APK retains the
classic Xposed metadata for hosts that still expose that API. Do not move this
adapter back into shared code or add it to Modern fallback paths: LSPosed 2.3
may remove the class and Modern must remain remote-preferences-only.


## 2. Route Map and Ownership Model

Route tree, resolved decisions, and the safety rules that constrain them.

### Full Tree

```text
DPIS viewport target package
  |
  +-- flavor boundary
  |     |
  |     +-- modern
  |     |     |
  |     |     +-- entry: app/src/modern/java/io/github/kwensiu/dpis/entry/ModernHookEntry.kt
  |     |     +-- lifecycle owner: runtime.modern.ModernRuntime
  |     |     +-- reload handoff: runtime.modern.ModernReloadSession
  |     |     +-- system_server route:
  |     |     |     runtime.systemserver.HookInstaller
  |     |     +-- app-process route:
  |     |           runtime.application.AppProcessHookInstaller
  |     |           runtime.resources.manager.ResourcesManagerHooker
  |     |           runtime.resources.impl.ResourcesImplHookInstaller
  |     |           runtime.resources.read.ResourcesReadHooker
  |     |           viewport.platform.display.DisplayHookInstaller / runtime.window.WindowMetricsHookInstaller
  |     |
  |     +-- legacy
  |           |
  |           +-- entry: app/src/legacy/java/io/github/kwensiu/dpis/entry/LegacyHookEntry.kt
  |           +-- runtime owner: runtime.legacy.Xposed82Runtime
  |           +-- registration: runtime.legacy.Xposed82HookRegistration
  |           +-- system_server route:
  |           |     LegacySystemServerHookInstaller
  |           |       |
  |           |       +-- launch-activity-item
  |           |       |     status: applies FONT_SCALE only for system font mode
  |           |       |
  |           |       +-- rust-process
  |           |       |     status: HyperOS native font environment route;
  |           |       |             unrelated to viewport
  |           |
  |           +-- app-process route:
  |                 |
  |                 +-- ResourcesImpl.updateConfiguration
  |                 |     writes Configuration / DisplayMetrics
  |                 |
  |                 +-- ResourcesManager.applyConfigurationToResources
  |                 |     writes process resource configuration
  |                 |
  |                 +-- ResourcesManager.updateResourcesForActivity
  |                 |     status: active for navigation refresh
  |                 |
  |                 +-- ResourcesManager.createResourcesImpl(ResourcesKey)
  |                 |     status: active for key override fill
  |                 |
  |                 +-- Resources.getConfiguration / getDisplayMetrics / getSystem
  |                 |     read-time compensation
  |                 |     configuration: runtime.resources.read.ResourcesConfigurationRead
  |                 |     display metrics: runtime.resources.read.ResourcesReadCallbacks.metrics
  |                 |
  |                 +-- Display.getMetrics / getRealMetrics / getSize / getRealSize / getDisplayInfo
  |                 |     app-process display supplement
  |                 |
  |                 +-- WindowMetrics.getBounds
  |                 |     app-process window supplement
  |                 |
  |                 +-- ActivityThread.handleBindApplication
  |                 |     system-font semantic bind-time supplement
  |                 |
  |                 +-- Resources / WebView semantic font routes
  |                 |     resources_font and webview_text_zoom for system font mode
  |                 |
  |                 +-- TextView / Paint / WebView field-rewrite routes
  |                 |     custom hook-chain UI controls these in compat font mode;
  |                 |     resources_font is manual, not automatic
  |                 |
  |                 +-- FlutterJNI.setViewportMetrics
  |                 |     status: active for Flutter/mixed shells
  |                 |     aligns Flutter devicePixelRatio to DPIS target density
  |                 |
  |                 +-- WebView / XWeb / TBS layout JS supplement
  |                       status: per-app configurable; disabled for unstable targets
  |
  +-- requested mode
        |
        +-- system
        |     +-- EffectiveModeResolver => system
        |     +-- system_server hooks required
        |     +-- app-process Resources bridge remains installed
        |     +-- app-process Display / WindowMetrics supplement skipped
        |
        +-- compat
        |     +-- EffectiveModeResolver => compat
        |     +-- app-process hooks required
        |
        +-- auto
              +-- system hooks enabled
              |     +-- EffectiveModeResolver => system
              +-- system hooks disabled
                    +-- EffectiveModeResolver => compat
```

The plan-driven Manager/Impl/Read dispatch and package-scoped debug gates are owned by
`runtime.resources.ResourcesHookPlanInstaller`; the existing route installers retain
their hook behavior and per-Resources state ownership.

The shared app-process resource route uses the same terminal gate: a rejected viewport rectangle
cannot publish or write a viewport result, while font-only work remains independent. QQ COMPAT is
package-aware and keeps the viewport `ResourcesRead` hook disabled because `ResourcesImpl` owns the
projection.
Legacy keeps repeated-write isolation on the current `ReadRoute` binding.
Its Xposed82 after-hook replaces the getter result only after a repeated
correction of the same live stored metrics under a current DISPLAY decision
or a confirmed settled or published target. Either the same foreign DPI or
the same float `density` at unchanged DPI must recur. Font and pixel changes
alone do not count. Eligible stable reads and later corrections from other
densities then return fresh copies while the generation, target and geometry
remain valid. System resources, windows, unknown scopes and font-only routes
retain their original objects. Rebinding drops the repair history while the
process registration remains installed. Modern reload and marker recovery
stay outside this callback.

The Legacy `getSystem` after-hook handles a disabled viewport directly
through its font policy. When viewport handling is enabled it still uses
the shared viewport-enabled metrics path. The Modern callback's explicit
viewport opt-out for system resources does not change this Legacy choice.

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

### Current Route Decision

The legacy absolute-width viewport route is this coverage model when the
resolved route is `system` or `compat`:

```text
legacy auto/system absolute viewport
  |
  +-- app-process Resources bridge
  |     -> covers Java resource reads and ResourcesKey creation during navigation
  |
  +-- app-process Display / WindowMetrics supplements
  |     -> covers app-local display metric reads when resolved mode is compat;
  |        skipped when resolved mode is system
  |
  +-- app-process FlutterJNI viewport metrics bridge
        -> covers Flutter/mixed shells that consume engine viewport DPR
```

Legacy main-process auto treats any enabled viewport target as an app-process
compat projection candidate. The shared route still preserves AUTO as system-first when a
system result is published, but Legacy's Xposed82 entry and narrow system_server route do not
use Modern API 102 capability as proof of installation. This keeps relative-scale targets
from falling back to off when system hooks are unavailable.

legacy does not currently install the shared modern
`runtime.systemserver.HookInstaller`, so `config-dispatch` and
`display-manager-info` are not active legacy system_server routes. The
legacy system_server installer keeps only the launch-time Configuration
route and the HyperOS Rust process environment route.

Per-app guards (splash startup filter, Display/WindowMetrics disable,
Flutter activity scope) are configured independently per target package.
See `docs/private/` for app-specific investigation notes.

### System Font Route Decision

```text
legacy system font mode
  |
  +-- system_server launch-activity-item
  |     -> writes Configuration.fontScale only at launch time
  |
  +-- app-process ActivityThread bind supplement
  |     -> rewrites AppBindData.config.fontScale before app bind proceeds
  |
  +-- app-process Resources / WebView semantic supplements
  |     -> preserve fontScale reads and WebView text zoom without TextView field rewrite
  |
  +-- optional Flutter/HyperOS native supplements
        -> remain package/config gated
```

`system_server_font` and `activity_thread_font` are internal scheduler domains.
They are not saved in the custom hook-chain override, and restoring the hook
chain returns only to the compat/field-rewrite recommended template.

System-server route implementation classes now live under `runtime.systemserver`, split into stable
entry protocols and focused `hook`, `selection`, `mutation`, `viewport`, `diagnostics`,
`reflection`, and `process` responsibilities. The HyperOS Rust-process installer lives under the
existing `runtime.hyperos` package. Flavor entry points still use the same protocols; this is
package classification only, not a route behavior change.

### Safety Rules

- Changes under `app/src/modern/java/` should not be described as legacy
  behavior.
- Changes under `app/src/main/java/` are shared and must be reviewed for both
  100 and 101.
- For legacy system route, require system_server install evidence plus
  callback/mutation evidence. `hook ready` alone is not enough.
- Per-app stability guards (e.g., splash filter, Display/WindowMetrics disable,
  WebView supplement skip, Flutter activity scope) are configured per target
  package. Do not change default boundaries without per-target evidence.
- Treat Bilibili/Douyin flicker findings as evidence for the generic
  `FONT_SCALE` field policy, not as package-name recommendations. Hook-chain
  restore default clears the compat custom override and returns to the compat
  recommended template; it must not grow a Bilibili/Douyin default list.

## 3. Active Investigation Index

Detailed Legacy investigation records are split by technical problem so each file can retain complete evidence without making this entrypoint unwieldy.

| Topic | Document | Primary evidence boundary |
| --- | --- | --- |
| QQ/window ownership | [qq-window-ownership.md](legacy-runtime/qq-window-ownership.md) | QQ floating windows, display/window scope, WindowMetrics, dual rectangles |
| Resources/WindowMetrics | [resources-windowmetrics.md](legacy-runtime/resources-windowmetrics.md) | snapshots, cache, generation, stale markers, configuration and metrics |
| Density/Perfetto | [density-perfetto.md](legacy-runtime/density-perfetto.md) | density writes, captures, environment write surfaces |
| Font route | [font-route-investigations.md](legacy-runtime/font-route-investigations.md) | font ownership, font-only projection, scoped transport |
| System route evidence | [system-route-evidence.md](legacy-runtime/system-route-evidence.md) | Legacy system_server transaction and target-user evidence |
| Diagnostic runtime | [diagnostic-runtime.md](legacy-runtime/diagnostic-runtime.md) | runtime timeline and structured/raw evidence |
| Historical evidence | [history.md](legacy-runtime/history.md) | experiments, failed attempts, superseded interpretations, Update Log |

Stable semantics that already have dedicated documents remain linked rather than duplicated:

- [Font Routing Semantics](font-routing.md)
- [Diagnostic Performance Architecture](diagnostic-performance-architecture.md)
- [Runtime Configuration Delivery Decisions](runtime-configuration-delivery-roadmap.md)
- [MultiApp User Investigation](multiapp-user-investigation.md)
- [Dedicated Density Write Ownership](density-write-ownership.md)

## 4. Shared COMPAT density contract

The 2026-11-19 COMPAT + WINDOW-only trial was superseded. The current shared rule preserves
Configuration density for every COMPAT resource identity and scope, while storing the settled target
density in ResourcesImpl.mMetrics. SYSTEM and other non-COMPAT projections write their selected
target Configuration density. ResourcesImpl post-update callbacks reapply the same stored identity
Decision after Android replaces mMetrics.

Prior Final r1424 Modern and Legacy device captures both recorded Configuration density 480 -> 480
and target Metrics density 404 across DISPLAY and WINDOW writes; neither capture showed a QQ process
death. Legacy getter evidence showed early identity misses becoming DISPLAY Decision hits after
ResourcesImpl projection. The source baseline is now read from stored mMetrics, not the scratch
update argument. Legacy ResourcesManager create/key hooks remain disabled by the Legacy
navigation-stability policy.

The QQ-private metrics_base_width runtime hook and QQ density branch have been removed; the existing
captures had kept the calibration disabled, and the shared decision now owns the density split.
Source geometry is rejected when its dp extents cannot fit the same identity's pixel baseline. A
dedicated stale cross-scope device rejection remains unverified. Captures have no screenshots,
Perfetto, or workload markers, so visual scale and quantitative performance are not claimed.

## 6. Open Questions

- A dedicated stale cross-scope ResourcesImpl write rejection still needs an isolated device
  callback result.
- Device captures verify source/target density fields and process stability, but not rendered-scale
  correctness or quantitative jank/performance.

## Appendix A. Migration Invariants

- Historical experiments and failed attempts remain available in `docs/legacy-runtime/history.md`.
- `active`, `inactive`, `superseded`, `rejected`, and `unknown` statuses remain distinct.
- Code/JVM evidence does not establish device or performance verification.
- Shared runtime changes continue to require Modern and Legacy review where applicable.
