# DPIS Context

This document records DPIS domain language for agents and maintainers. It is not
a user guide and does not replace `README.md`.

## Product Boundary

DPIS is an LSPosed/Xposed module for per-app display and font behavior. A change
should stay package-scoped unless the code is explicitly part of `system_server`
route installation, runtime property recovery, or debug tooling.

## Compose Workspace Baseline

The Compose-first shell plus native Home, Tools, and Settings workspaces are
the current product. Historical cutover notes live in
`docs/archive/specs/compose-workspace-migration.md`; those slice names are not
Material palette styles. The shell remains the only workspace-navigation owner;
`MainUiState` / `MainUiAction` remain authoritative for destination selection.

Compose presentation must call focused Java/Kotlin controller or presenter
boundaries for persistence, permissions, system operations, activity results,
and runtime-facing work. Do not recreate a hidden View tree only to render a
Compose workspace.

Compact watch and round layouts use the dedicated Wear Compose presentation
selected by `WatchUiMode`. Wear screens preserve one inset owner per surface,
reuse the same Java/Kotlin domain actions as phone/tablet, and map the active
DPIS light/dark scheme into Wear Material3 instead of hard-coding black.

Scrollable content in App and Template right-side editor panes may draw through
the bottom gesture-navigation area while scrolling. The scroll viewport must
remain edge-to-edge; apply the bottom system inset as internal scroll-content
padding so the final item can still settle fully above the gesture handle. Do
not put that inset on the outer editor viewport, which creates a hard clipping
edge above the system area.

Horizontal chip rows, dialog option lists, and marquee labels dissolve overflow
into the owning surface color (`owningSurfaceColor`). Pass the color of the
surface behind the content, such as `surfaceContainer` on a filter sheet. Do
not reuse the list-boundary occlusion shadow (`edgeOcclusionFade`), which is a
theme-independent dark edge. See `docs/ui-guidelines.md`.

Editor destination transitions inside a bottom Sheet must not clip outgoing
content to the incoming page's animated bounds; controls that were fully visible
before navigation remain drawable until their horizontal exit completes. A
list-detail right pane may clip transitions to its own bounds so content cannot
cross the pane divider.

Repeated controls with minimum touch or content heights, including workspace
navigation destinations and editor mode choices, must not shrink to fit a short
window. Preserve each item's normal minimum height and make the containing item
region vertically scrollable when the available height is insufficient.

Side workspace navigation must not consume the width required by the shared
App/Template two-pane layout. Enable a Navigation Rail or permanent Drawer only
when the window can provide both that navigation surface's explicit width and
the full minimum width of the remaining list-detail workspace.

Discrete user actions in Compose migrated surfaces use confirmation haptic
feedback through `rememberDpisConfirmAction`; disabled actions do not emit it.
Continuous controls keep their domain-specific feedback: the interface-scale
slider snaps to whole percentages and emits a clock tick only when crossing a
percentage. Do not replace slider step feedback with generic click feedback.

The Tools card for system font scale writes `Settings.System.font_scale`. It is
not an Xposed or per-app font route. Preview must not multiply the device's
current font scale into the pending target. Permission, unavailable, pending,
apply, restore, one-percent steps, and log-gate stay with that tool. Do not
fold it into `system` / `compat` / `off` in `docs/font-routing.md`.

## Appearance

The on-screen palette is generated at runtime. XML `Theme.Dpis` and a Theme
Builder export are not the UI color source.

- Preferences live in `ThemeModeStore`: light/dark/follow-system, dynamic
  color, seed color, palette style, and 2021/2025 color spec.
- `ColorSchemeFactory` is the only scheme builder (MaterialKolor). Theme-page
  swatches must use this factory, not a parallel HCT path.
- `ComposeDesignSystem` applies `MaterialExpressiveTheme` and paints the
  window from that scheme so AppCompat night mode cannot show behind dialogs.
- Wear maps the same generated scheme into Wear Material3. Do not hard-code
  black.
- XML `Theme.Dpis` (`Theme.Material3.DayNight.NoActionBar`) is window chrome
  only: transparent system bars and the Activity background. `Theme.Dpis.QuickConfig`
  and `Theme.Dpis.Ingest` stay as Activity window themes. New UI colors come
  from `MaterialTheme.colorScheme`. Roles Material 3 does not have (success,
  warning) belong in one CompositionLocal derived from that scheme, not
  `R.color.dpis_*` resources.
- Java `show()` dialogs and sheets attach a `ComposeOverlay` composition owner
  and render through `ModalDialog` or `ModalSheet`. Do not add
  `MaterialAlertDialogBuilder`, `BottomSheetDialog`, or `DialogWindowSizer`.
- Dialog padding lives in `DialogChrome`. Scale gaps use `LocalSpacing`.
  Feature-only measured gaps stay next to that dialog. Do not add XML
  `dimens.xml` for Compose dialogs. Wear and phone Compose own round/wide
  geometry; do not restore `values-round` or `values-w720dp` layout bags.
- Compose does not read `R.color` for UI. Hook-domain risk dots live next to
  that editor page. The editor wizard tooltip (arrow and bubble) mixes
  `inverseSurface` one step toward `surface`. Do not restore XML role
  colors or wizard drawables.

Do not add another Material 3 component library or freeze a static `Color.kt`.

Keep token depth shallow:

- Shared spacing is `LocalSpacing` (4/8/12/16/24/32). Do not add numeric
  aliases such as `space_16`.
- Page chrome that several workspaces share (search height, content inset)
  lives in `PageChromeTokens` only.
- Measured feature geometry (editor sheet peek, drag handle) stays in that
  feature. Do not copy it into `ui/` as another 16.dp bag.
- Typography and shapes are Material 3 Expressive defaults from
  `MaterialExpressiveTheme`. Do not add alias wrappers for the stock values.

Shared chrome belongs in `ui/` under short names (`SegmentedRow`,
`FeedbackButton`, `ModalDialog`, `SecondaryPageScaffold`). Do not nest
`theme/contract/tokens` packages. Shared Compose files use the package that
matches their directory under `ui/ui/{design,dialogs,editor,interop,wear,workspace}`
and `ui/dialog`.

Appearance work is bottom-up: lock this contract first, then shared chrome in
`ui/`, then feature screens. Do not restyle Settings or the editor to
"introduce" the contract. How-to for new UI is `docs/ui-guidelines.md`.

## Feature UI And Code Ownership

These rules are binding for new work and for any change that already touches
the relevant host. See `docs/architecture-ownership.md` for the expanded
rules and remaining migration slices.

1. An Activity is a shell. It may own lifecycle, intent, `setContent` /
   `ComposeView` install, permission/result callbacks, and wiring into a
   focused host. It must not grow feature workflows, dialogs, exporters,
   diagnostics, or other state machines. Keep `MainActivity` limited to
   app-shell startup and event dispatch.
2. One screen has one state machine. Compose renders and dispatches. It does
   not write stores, choose runtime routes, persist package config, or run
   long I/O. Durable work lives in a coordinator, presenter, store, or
   ViewModel that the screen already uses.
3. Split policy from host. JVM-testable rules (filter, sort, restore
   normalization, prompt decisions, byte formatting) stay outside
   `ui/`, `runtime/`, and flavor trees, and ship with a behavior test. Feature UI
   hosts and screen glue belong under the owning feature's `ui/` package;
   runtime installers stay with their runtime owner.
4. One UI toolkit. New screens, dialogs, sheets, list rows, and controls are
   Compose. Do not add XML View binders. Convert a Java host in the same
   change when this task already materially edits it, unless reflection, JNI,
   a flavor Xposed entry, or an externally observed JVM signature makes that
   unsafe.
5. Root `ui/` owns shell, appearance, scaffolds, and shared chrome only. Feature
   screens belong to the actual owner under `feature/ui` (`about/ui`,
   `appconfig/ui`, `fonts/ui`, `settings/ui`, and so on). Do not add feature
   screens under root `ui/`. Physical directory and Kotlin package must match.
6. Java remains only where the contract requires it: flavor Xposed entrypoints,
   reflection or JNI boundaries, or another externally observed JVM signature.
   Record that reason in the change.

When extracting a host, keep the Java-callable surface stable (`@JvmStatic`,
explicit `Host` interfaces, nullable types Java callers still pass). Prefer
`MainUiState` / `MainUiAction` for workspace destination selection. Do not
introduce a repository/use-case stack unless the touched feature already has
that shape.

## Viewport Model

`ViewportTargetSpec` is the authoritative viewport target representation.

- `relative_scale`: interface scale, stored as permille. User-facing range is
  30-300%.
- `absolute_dp`: fixed smallest-width target in dp.
- `off`: no viewport target.

Do not treat `width_dp` as the universal source of truth. It is a legacy value
and an adapter value for fixed-width targets.

Viewport target type and viewport apply strategy are separate concepts:

- Target type answers what to apply: relative scale or fixed width.
- Apply strategy answers where to apply it: auto, system, compat, or off.

## Apply Strategies

Viewport apply strategies:

- `auto`: use the system route when system hooks are available; otherwise
  fall back to the compat route.
- `system`: system-server route only.
- `compat`: app-process compatibility route only.
- `off`: disabled.

Legacy persisted values still exist:

- `system_emulation` normalizes to `system`.
- `field_rewrite` normalizes to `compat`.

New code should use `ViewportApplyMode.AUTO`, `SYSTEM`, `COMPAT`, and `OFF`
unless it is explicitly testing legacy compatibility.

## Runtime Routes

- `docs/modern-runtime-resync.md` and `docs/legacy-runtime-resync.md`
  are the DPIS living route documents for viewport/runtime hook routes.
- `docs/private/` contains app-specific investigation notes (not committed).

Before changing viewport/runtime hook routes, read the relevant document.
For shared code under `app/src/main/java/io/github/kwensiu/dpis/`, read both. Any new
route exploration, route detail adjustment, failed attempt, or runtime finding
must be recorded in the appropriate document. Do not delete historical
experiments unless they are duplicated or misleading; mark them as inactive,
superseded, or rejected with evidence.

System route:

- Runs in `system_server`.
- Mutates package-scoped launch/config/display data.
- Is the first choice for `auto` when system hooks are available.
- In safe mode, keep only package-gated low-risk entries. `launch-activity-item`
  is needed for apps whose activity-start path does not expose a mutable
  configuration.

Compat route:

- Runs inside the target app process.
- Uses Resources/DisplayMetrics compatibility hooks.
- Can fix apps not reached by system route, but has higher risk of layout or
  process instability.

If `auto` falls back to compat, verify whether the system route is unavailable
or ineffective before treating the compat path as a regression.

## Runtime Properties

Runtime properties mirror per-app configuration for cross-process readers and
Legacy runtime fallback.

Viewport properties carry target type, active target value, compat config value,
and apply mode. Relative scale may legitimately have `vp=0` or `vpcfg=0`; check
`vptype` and `vpscale` before assuming the target is off.

Persistent `persist.debug.dpis.*` properties are fallbacks. Network, update, and
manifest decisions must not depend on cached runtime properties.

## Font Model

Font scale, typeface replacement, and hook domains are distinct concerns.

- Font scale changes `Configuration.fontScale` or app-process text-size paths.
- Typeface replacement changes font files or system-family selection.
- Hook domains select which font compatibility hooks are enabled per app.

Imported TTF, OTF, and TTC files are standard font-library formats. TTC import
inspects the collection and registers every loadable face; the app configuration
sheet owns the later face selection. Each face's saved `ttcIndex` is part of its
identity and must be preserved through catalog recovery, archive import/export,
and runtime loading. TTC support is not an experimental preference or a runtime
gate. Catalog labels should use the face's embedded family/style name, with an
index-based label only as a parsing fallback.

A TTC collection alias is independent from its face labels. The font-library
list, collection detail title, rename action, and archive metadata use the
alias; the app configuration sheet uses embedded face labels when selecting a
typeface. Renaming a collection must not rewrite its individual face labels.

Do not fold typeface replacement into font scale mode. Do not reintroduce old
global Flutter/HyperOS font switches; per-app hook domains own that decision.
Custom font hook-chain overrides apply only to compat/field-rewrite font mode.
`system_server_font` and `activity_thread_font` are internal scheduler domains,
not user-customizable chain switches. See `docs/font-routing.md`.

### Font Storage Ownership

The font catalog and imported font files are local-only user data. The catalog
is stored in the dedicated `font_library` preference store and is owned solely
by `LibraryStore`; imported files are owned by that same store under the
app-private font directory.

`dpi_config` is for package configuration and its Legacy XML mirror only. Do
not add `font.library.*` keys to `DpisConfigStore`, remote preference snapshots,
backup payloads, runtime delivery, or whole-store mirror/replace logic. The
only permitted cross-store operation is the one-time upgrade migration from the
old `dpi_config` catalog into `font_library`, after which the old catalog key is
removed.

When adding persistent state, first state its owner, authoritative source, and
whether it may cross a process boundary. A writer must only replace data in its
own store; cross-store migration must be explicit, one-way, and regression
tested against unrelated-store loss.

## App Config Sheet

The app config sheet stores viewport scale and width drafts independently. The
active target type decides which draft is effective; the inactive draft must not
be cleared by saving the other mode.

UI labels may intentionally hide internal route names. For example, app-list
status uses one `Interface` segment for both relative scale and fixed width, with
the value showing `%` or `dp`.

## Log Page And Feedback Diagnostics

The log page and feedback diagnostic flow are user-facing support tools, not
temporary debug-only surfaces. They exist to collect enough DPIS-specific
evidence for support without asking users to export unrelated LSPosed logs.

Diagnostic performance evidence is owned by the process where the runtime route
executes. The DPIS UI process owns the diagnostic session boundary and export,
but must not be treated as proof of target-process hook execution. A diagnostic
session starts runtime evidence and Perfetto together and ends both when the
user returns to DPIS; no second continuation or stop action is required.

Runtime evidence distinguishes hook installation, callback entry, route
decision, and actual mutation. Missing cross-process snapshots are transport
incompleteness until proven otherwise, not evidence that the route did not run.

App-process `selected/pre-install` evidence is the flavor-resolved viewport install intent:
the already-selected Modern or Legacy resource, read-policy, display, and compat routes. It
records selection, not successful hook registration. A `registration/receipt` records an actual
native registration call outcome; callback/effect evidence records runtime execution and mutation.
Keep observer-only `viewportProbe` and `resourcesProbe` hooks outside viewport effect routes, and
keep font-only Resources hooks distinct from viewport handling.
Performance correlation may classify evidence as observed, correlated, likely
contributor, or not supported; it must not infer causation from a mutation log
alone. Background collection accuracy remains an explicit open investigation
question.

App-specific runtime routes are first-class diagnostic evidence for their target
apps. For example, WeChat DPI belongs to `route=wechat_dpi`; diagnostics should
expose hook install evidence, callback evidence, mutation evidence, and skipped
or failed locator evidence for WeChat. A configured WeChat DPI target makes
callback and mutation evidence expected; without that config, callback or
mutation hits are treated as unexpected route activity.

Global log output is the feature gate for both the log page and feedback
diagnostics. If log output is disabled, the UI should offer an enable path
instead of silently producing empty diagnostics.

Feedback diagnostics prepare capture before opening the target app. The primary
start action follows the global **Restart the app before recording** setting,
which is on by default: when enabled, it force-stops and starts the target app;
when disabled, it launches the target without force-stopping its existing
process. Target launch strategy and capture finish policy are independent
session inputs. The default return policy ends collection when the user comes
back to DPIS after leaving it. A configured recording duration also ends
collection after its selected interval, including when the return policy is
manual. Keep the duration deadline active across target launch dispatch, and
bind delayed failure delivery and foreground-service cleanup to the owning
capture attempt so a canceled attempt cannot interfere with a replacement.
Packaging happens at the finish point, before the result appears. Save and share
actions use the already-built package bytes instead of rebuilding.

Serialize diagnostic ZIP copying and deletion in the app process. At cold
start, apply the configured retention to the original ZIP and its matching
shared copy. Keep both until both have expired. A retention change saves the
setting for the next cold start, and explicit cache cleanup can still remove
the files immediately. Order cache page snapshots after queued maintenance.
When feedback diagnostics return to the foreground, check the completed ZIP
after queued deletions and discard the result if its ZIP is gone.

Diagnostic package file roles are distinct:

- `diagnostic.txt` is the DPIS semantic analysis entry point. It should include
  the manifest, DPIS archive-owner `dpisUserId`, installed target package
  `targetUserId` (or `unknown` when it cannot be established), app config,
  diagnostic plan, runtime summary, runtime density, runtime anomalies, the
  complete `runtime-timeline`, runtime self-test status, and raw-log file references.
- `dpis-log.txt` is DPIS app-process log storage from `DpisAppLogStore`. Prefer
  entries from the diagnostic window. If none match but recent DPIS app logs
  exist, use a small, clearly labeled recent fallback instead of exporting days
  of history.
- `lsposed-log.txt` is raw LSPosed evidence from `modules_*.log` and
  `verbose_*.log`. It is for parser and hook-evidence cross-checking, not the
  primary user-facing summary.

`diagnostic.txt` also carries an `[automation-workload]` section for every
capture. It states `state=available` with the validated workload bounds, or
`state=unavailable` with a reason token such as `no_marker_stream` or
`outside_session`. A workload boundary counts only when it falls inside the
exported capture, so a window left behind by another run is reported as
unavailable instead of being attached to the wrong run. The separate
`workload-window.txt` entry exists only for a validated window; its absence
means "no workload recorded", never "unknown".

High-frequency runtime events are not noise by default. For jank, crash, and
hook-loop analysis, the complete runtime flow is evidence for what DPIS actually
did. Add summary, density, and anomaly sections before the full flow; do not
replace the full timeline with summaries unless the timeline becomes too large
to handle safely.

## Template And Prefill Summaries

Global prefill and quick templates summarize saved custom defaults. Editor
defaults must not be shown explicitly unless a rule below says they are part of
a saved custom value.

- Empty defaults show only the empty state text.
- Saved numeric values always show, even when the value is close to a platform
  default.
- Default target type `relative_scale`, default viewport strategy `auto`, and
  default font route `system_emulation` do not show by themselves.
- Fixed-width target type is custom. Fixed-width empty values show
  `Interface No value · Min width` / `界面 空数值 · 宽度`.
- Explicit viewport `system` or `compat` strategy is custom and may show with or
  without a numeric viewport value. `auto` does not add `Auto` to a summary.
- Explicit font `field_rewrite` route is custom and may show with or without a
  numeric font value. `system_emulation` does not show by itself.
- Independent capabilities such as custom hook-chain state and typeface
  selection should appear as their own summary chip/part instead of being folded
  into default mode text.

## Package Config State

`configured` is overloaded and must not be used as a single canonical concept
for package state.

When discussing package state, qualify which meaning is intended. At minimum,
separate user-visible configuration from other stored package state such as
draft-only values, runtime-target state, or preserved package-local preferences.

`User-visible configured package` is the package state represented by the home
workspace configured-apps card and by the Configured Apps list. These two UI
surfaces must use the same inclusion rule.

A **user-configured package** has saved user-preserved package-level state.
This includes numeric viewport or font values, mode-only state, target-type-only
state, hook-domain-only state, app-specific config such as WeChat DPI, explicit
per-package `dpisEnabled=false` overrides, and saved configuration for apps that
are no longer installed.

A **scope-injected package** is installed for the current Android user and is
in the known active LSPosed scope. This is injection status, not saved package
configuration. The home configured-apps card and Configured Apps list include
the union of user-configured packages and scope-injected packages. Scope-only
entries must be presented as injected without saved values and must not create
stored package config. Unknown scope state, such as Legacy builds without a
scope service, must not be inferred as injected.

Draft-only state is transient app-config-sheet state. It is not a
user-configured package unless the user saves it as package-level state.

Long-term package configuration storage should converge on one sparse,
user-scoped package source of truth. Package UI, backup/restore, runtime
snapshots, and counting rules should read from that model rather than from
scattered per-key indexes.

The package identity is `(packageName, userId)`, where `userId` is the Android
user that owns the installed app instance and its DPIS configuration. The same
package installed for different users represents separate configuration
identities. Each DPIS installation's UI shows only its current Android user's
installation and configuration. Cross-user centralized editing is deferred as
a separate experiment, not represented by read-only duplicate rows.

Runtime package properties use the target Android user and package hash:
viewport, WeChat DPI, font scale/mode/typeface, font hook-domain, and HyperOS
native font/binary properties are user-scoped. system_server must pass the
target app's UID-derived user; app-process native consumers use their own UID.
Unscoped legacy font properties are not a fallback, even for user 0: their
writer's user cannot be established. On upgrade, each DPIS installation
re-publishes its own canonical private archive; never infer saved configuration
from legacy properties or clear another user's mirrors. JNI and process-local
Rust environment delivery remain distinct from shared property transport.
Existing deployed native proxies must be refreshed from the upgraded module
before claiming the new property contract for those native processes.

`target_packages` is legacy migration evidence only. New package storage should
not keep writing `target_packages` as a live index or source of truth.

Legacy migration should preserve contradictory or incomplete old per-key state
as explicit package-local residual or draft-only state instead of silently
dropping it. Preserved residual state is evidence for cleanup and diagnostics;
it must not automatically become a runtime target.

The existing `dpi_config` SharedPreferences file is private to the Android user
that owns that DPIS installation. During package-identity migration, assign
package-only records in that file to that same owner `userId`; do not copy a
record to other users that have the same package installed. Runtime property
mirrors are not a source for reconstructing missing saved package config.
Portable backup import binds package-only entries to the importing DPIS user's
identity. Remote runtime snapshots follow the calling Android user's Xposed
preference endpoint and must retain the same owner identity.

Mode-only, target-type-only, and hook-domain-only package state are
user-preserved package preferences, not residual state. This includes viewport
target type only, viewport apply mode only, font mode only, and hook-domain-only
package state.

Configured-app list status should show concrete effective values when present.
If a package is configured only by mode or target-type preferences and has no
displayable viewport, font, typeface, hook-domain, app-specific, or disabled
value, show the configured/injected scope state plus an empty-value status.
When one dimension has an effective value and another dimension only has a
mode preference, show the effective value and omit the no-value mode-only
dimension from the compact status text.
Use `已注入 | 空数值` / `Injected | No value` for configured installed entries
with no displayable numeric value.

Configured packages that are not currently installed should still appear in the
Configured Apps list. They should be visually distinguished from installed apps
with an unavailable/uninstalled state, remain fully editable, and remain
clearable. They should not appear in the All Apps list.
For configured but uninstalled packages, prefer expressing the uninstalled
state directly in the compact status text instead of adding a separate badge:
`未安装 | 空数值` / `Not installed | No value` when there is no displayable
numeric value.

The package-aggregated model may store minimal display metadata such as the
last known app label so uninstalled configured packages remain understandable.
Current install state should still be derived from the package manager when
available, not treated as a cached storage fact.

Optional package-specific config blocks should only exist when the package has
that config. For example, WeChat DPI belongs in an optional app-specific block;
packages without app-specific settings should not store or show an empty
app-specific section.

The package-aggregated model should be sparse: store only blocks and values
that are present for a package. Do not create fixed empty viewport, font,
hook-domain, app-specific, or metadata blocks for every package.

## Debugging Checklist

Before changing route logic:

- Confirm the exact package name and Java hash used by runtime properties.
- Check target type, target value, and apply mode separately.
- Check whether system hooks and system safe mode are enabled.
- Confirm whether the target app process is in LSPosed scope before expecting
  compat hooks to load.
- Treat `hook ready` as installation evidence only; require an apply log,
  callback, mutation, process metric, or visible result before calling a route
  effective.

Runtime evidence rules:

- For LSPosed diagnostics, `/data/adb/lspd/log/modules_*.log` and
  `verbose_*.log` are the primary evidence for module entry and hook execution.
  Plain `logcat` can cross-check forwarded `LSPosedFramework` lines, but absence
  in plain `logcat` is not a reliable negative signal.
- `docs/private/` may contain app-specific investigation notes, but public route
  documents should record reusable conclusions and safe reproduction boundaries,
  not private device paths, tokens, screenshots, or app-specific raw logs.
- Failed route experiments are evidence. Do not delete them unless they are
  duplicated or misleading; mark them inactive, superseded, or rejected with the
  evidence that changed the conclusion.
- Do not add reproduction-target-specific runtime behavior unless a general
  route, scheduler, or field-policy fix has been ruled out. Package lists are a
  late fallback; independent hook routes are later still.

When a system-route app does not respond:

- Inspect `system_server` load time after installing a new module build.
- Reboot or restart `system_server` before judging changes to hook installation.
- Look for launch/config/display apply evidence, not only app-process logs.
- Avoid package-specific runtime exceptions unless a general route fix is ruled
  out.
