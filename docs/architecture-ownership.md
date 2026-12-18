# DPIS presentation ownership

Binding short rules live in `CONTEXT.md` under **Presentation And Code
Ownership**. This document expands those rules and lists remaining migration
slices.

## Ownership

### Activity is a shell

An Activity may own lifecycle, intent, Compose/`ComposeView` install,
permission and result callbacks, and wiring into a focused host. It must not
own feature workflows, dialogs, exporters, diagnostics, or other state
machines. `MainActivity` is limited to app-shell startup and event dispatch.

### One screen, one state machine

Compose renders and dispatches. It does not write stores, choose runtime
routes, persist package config, or run long I/O. Durable work lives in a
coordinator, presenter, store, or ViewModel that the screen already uses.

Workspace destination selection stays on `MainUiState` / `MainUiAction`. Do not
replace that with a second navigation stack unless a later task explicitly
migrates the shell.

### Policy versus host

JVM-testable rules (filter, sort, restore normalization, prompt decisions,
byte formatting) stay outside feature `ui/`, root `ui/`, `runtime/`, and flavor
trees, and ship with a behavior test.

Feature UI hosts and screen glue belong under the owning feature's `ui/`
directory, not a generic presentation layer. Hook installers belong to their
runtime owner. Do not add one-off Sonar file exclusions.

Stores, codecs, and coordinators already in this repository are the domain
layer. Do not introduce a repository or use-case type per action unless the
touched feature already has that shape.

### One UI toolkit

New screens, dialogs, sheets, list rows, and controls are Compose. Do not add
XML View binders. Convert a Java host in the same change when this task
already materially edits it, unless reflection, JNI, a flavor Xposed entry, or
an externally observed JVM signature makes that unsafe.

### Where files live

Root `ui/` owns shell, appearance, scaffolds, and shared chrome only. Feature
screens belong to the actual owner under `feature/ui` (`about/ui`, `settings/ui`,
`appconfig/ui`, `fonts/ui`, and so on). Do not add feature screens under root
`ui/`.

Appearance authority is `CONTEXT.md` **Appearance**: `ThemeModeStore` →
`ColorSchemeFactory` → `ComposeDesignSystem`. Do not put a second palette,
Theme Builder snapshot, or extra `*UiTokens` object in `ui/` for values that
are already `LocalSpacing` or Material 3 defaults. Names stay short
(`SegmentedRow`, not `DpisSegmentedListItemPolicy`). Do not add
`ui/.../theme/tokens` layers; shared files stay next to the existing design
and workspace packages. Shared Compose files use the package that matches
their directory under `ui/{design,dialogs,editor,interop,wear,workspace}`
and `ui/dialog`.

Physical directory and Kotlin package must match.

### Java keep-list

Java remains only where the contract requires it: flavor Xposed entrypoints,
reflection or JNI boundaries, or another externally observed JVM signature.
Record that reason in the change.

When extracting a host, keep the Java-callable surface stable (`@JvmStatic`,
explicit `Host` interfaces, nullable types Java callers still pass).

## Architecture baseline review

The Konsist architecture test compares the recorded dependency maps with the
actual imports using exact map equality; a newly introduced edge fails the test
instead of silently expanding the baseline. The CI `unit-tests` job runs
`:architecture-tests:test` before the Modern and Legacy unit-test tasks.

The current UI-to-runtime map contains three owners (six imports):
`FontLibraryRuntimeCoordinator`, `QuickConfigRuntimeHost`, and
`QuickConfigProcessActionHost`. These are focused workflow adapters for font
library configuration/synchronization, Quick Config runtime snapshot/property
updates, and optional HyperOS restart preparation. The former direct edges from
startup, settings, Quick Config editor/diagnostic sessions, and font sessions
now delegate through callbacks or feature-owned coordinators instead of having
screen owners import runtime APIs directly.

The current feature-UI map contains ten owners (20 imports). These are retained
as composition and host boundaries: app-list/template/Quick Config editor
surfaces compose feature-owned editors and pickers; onboarding reuses settings
sections and backup UI; Quick Config diagnostic and process hosts delegate to
the corresponding feature UI; System Settings uses backup and font-debug UI;
and MainUpdate uses onboarding presentation. `FontDebugComposeSheet` and
`.show` remain valid settings-to-fonts edges. `MainUpdateSession` now requests
installed-app access through callbacks rather than importing the app-list
session. The installed-app catalog remains owned by `applist`, while the
appconfig-to-quirks help dependency stays removed through Main host injection.

The runtime-UI-to-feature-UI map has one remaining edge (1 file, 1 import): the
reload notice coordinator imports its dialog from `tools.ui`. A separate source
and test move will place that dialog under `runtime.ui` and remove the edge.

## How a change should land

Apply in this order when a file is already in the change. Do not pause a
feature PR to rewrite the whole tree.

1. **Stop growing `MainActivity`.** New workflows go to a focused class under
   the feature package. If this change already edits a nested workflow in
   `MainActivity`, extract it in the same change.
2. **Policy then host.** If a host contains a pure rule, extract the policy,
   add a behavior test, then move the UI host to the owning feature's `ui/`
   package and convert Java when the class is in the Kotlin/Compose boundary.
3. **Fix directory and package together.** Feature composables belong in
   `feature/ui` with that package. Shared scaffolds stay in root `ui/`.
4. **Do not add XML.** Convert or replace View binders when the change already
   owns them.
5. **Coverage.** Measurable policy stays outside excluded globs. Untestable
   glue goes in feature `ui/`, root `ui/`, `runtime/`, `root/`, or flavor trees.
   Never a one-off file exclusion.

## Next slices

Do these as separate, complete cuts. Do not mix a package rename with a
Compose rewrite, and do not grow `MainActivity` while extracting a host.

1. **Appearance chrome, bottom-up.** Lock `CONTEXT.md` **Appearance**, then
   shared chrome in `ui/`, then feature screens. Java `show()` dialogs and
   sheets use `ComposeOverlay` with `ModalDialog` or `ModalSheet`. XML
   `Theme.Dpis*` is window chrome only. Dialog padding is `DialogChrome`;
   scale gaps use `LocalSpacing`. Compose does not keep UI role colors or
   wizard arrows in XML.
   Do not restyle Settings or the editor to introduce the contract.
2. **Complete: About update-check ownership.** `StartupUpdateCheckCoordinator` owns
   manifest checking, `UpdateDownloadCoordinator` owns download state/work, and
   `UpdatePromptDialogCoordinator` owns the update prompt. `AboutActivity` keeps
   lifecycle-bound host callbacks, the in-progress guard, and `AboutUpdatePromptState`
   across recreation.
3. **Complete: MainActivity Host implementations.** Update/disclaimer/download hosts
   live in `MainUpdateSession`; workspace `Content` lives in
   `MainWorkspaceSession` and assembly in `MainHostWiringSession`. `MainActivity`
   forwards lifecycle and dispatch callbacks.
4. **Replace remaining XML View binders with Compose** only when that surface
   is already the change. Do not convert the whole editor in one PR.
5. **Complete: `activity_status` is no longer a coordinator assembly source.**
   Production code has no remaining reads of that inflated tree; the
   `MainActivityLayoutSmokeTest` assertion remains as a regression guard. The
   completed Compose cutover note is
   `docs/archive/specs/compose-workspace-migration.md`.
