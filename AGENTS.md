# DPIS Repository Guidelines

This file supplements your global `AGENTS.md` with DPIS-specific structure, routing playbooks, architectural contracts, and acceptance gates. Keep core repository hygiene (clear responsibility-aligned naming, directory boundaries, and scoped edits without unrequested refactoring) intact even when running without global instructions.

## Project Structure & Module Organization

- Main Android module: `app/` (single-module project; see `settings.gradle.kts`).
- Production code: `app/src/main/java/io/github/kwensiu/dpis/`.
- Flavor-specific code: `app/src/modern/java/` (libxposed API 102) and `app/src/legacy/java/` (legacy Xposed API).
- Resources and UI assets: `app/src/main/res/`.
- Flavor-specific resources/assets: `app/src/legacy/assets/` and `app/src/legacy/res/`.
- Unit tests: `app/src/test/java/io/github/kwensiu/dpis/`.
- Generated build outputs/logs live under `app/build/` (do not edit manually).
- Documentation:
  - Active docs: `docs/`
  - Agent collaboration config: `docs/agents/`
  - Historical/archived docs: `docs/archive/` (historical background only; treat `app/src/**` and active `docs/` as current behavioral truth)

## Domain Docs & Playbook Routing

`AGENTS.md`, `CONTEXT.md`, active `docs/`, and task-specific playbooks are binding constraints. Read `CONTEXT.md` before changing package state rules, runtime-route meaning, app-list status semantics, log page behavior, feedback diagnostic packaging, or appearance/UI colors and shared chrome.

- **Issue tracker**: GitHub Issues for `Kwensiu/DPIS` (see `docs/agents/issue-tracker.md`).
- **Domain layout**: `docs/agents/domain.md`.
- **Pre-commit & PR review**: `.agents/skills/dpis-precommit-review/SKILL.md` (mandatory before committing or opening a PR; also defines large-diff slice ownership rules for sub-agents).
- **CodeGraph**: When investigating architecture, symbol relationships, call chains, or change impact, use CodeGraph first. Treat `app/src/**` and active docs as current behavioral truth; use `docs/archive/` only as historical context.
- **Runtime route diagnosis** (runtime hooks, LSPosed logs, flicker, relaunch, viewport, font scaling, `system_server`, `ActivityThread`, `Resources`, `Display`, `WebView`, or shared route code): `docs/agents/skills/dpis-runtime-route-diagnose/SKILL.md`.
- **Hook API routing** (Legacy Xposed vs. libxposed API 101/102 capability gating, flavor hook wiring, or fallback behavior): `docs/agents/skills/dpis-hook-api-routing/SKILL.md`.
- **Localization** (translations, l10n, locale resources, `AppLocaleManager`, Crowdin, or localization review): `docs/agents/skills/dpis-localization/SKILL.md`. Do not add translation text for locales other than English and Simplified Chinese unless explicitly requested.
- **Release notes** (release notes, changelog text, 更新日志, 发布说明, or release-please output): `.agents/skills/dpis-release-notes/SKILL.md`.
- **User wiki** (any change to user-visible settings, buttons, screens, mode names, ranges, default values, or error messages): update `site/` in the same change using `.agents/skills/dpis-user-wiki/SKILL.md` (`docs/` remains developer/runtime space).
- **HyperOS smoke validation** (HyperOS Gallery/Weather or similar native/Rust/Flutter device evidence for dp/font emulation): `.agents/skills/dpis-hyperos-smoke/SKILL.md`.

## Sub-agent Collaboration

- Reuse an existing sub-agent for the same task or feature. Start a new one only when the previous one is overloaded, the task domain has changed, or shared context would pollute the result.
- For a large diff, slice by ownership and use one read-only reviewer per slice following `.agents/skills/dpis-precommit-review/SKILL.md`.

## Code Review Triage & Post-Fix Retrospective

### DPIS Review Triage Boundaries (CodeRabbit & External Reviews)

Evaluate review findings against full file context, callers, and DPIS contracts before deciding to fix or reject:

- **Conditional `Won't Fix` criteria (require concrete code or contract evidence)**:
  - Rejecting a suggestion to add extra null checks, locks, or defensive guards **only when** inspecting callers or framework lifecycle contracts demonstrates that safety is already guaranteed and no risk exists.
  - Preserving cross-version Android API compatibility branches (such as API 26–31 vs. API 32+ differences) or OEM-specific workarounds (such as HyperOS behavior) **only when** verified against actual runtime/API behavior and no logic bug is present.
  - Declining style suggestions that conflict with existing DPIS conventions or single-implementation abstractions **only when** no real maintainability or correctness issue is introduced.
- **Mandatory root-cause & sibling sweep (`Fix`)**:
  - When a finding exposes state desynchronization, config rollback failure, stale runtime mirror writes, or lifecycle attach/reset races, trace the underlying root cause and audit all sibling paths (Modern/Legacy flavors, startup vs. hot-reload/re-enable) in the same change.
  - When resolving optional SDK or vendor classes, treat both missing classes and linkage failures as an unavailable optional route so missing transitive dependencies cannot abort unrelated hook installation.
  - Keep native Flutter font-scale configuration independent from typeface asset replacement; asset-only callbacks must not rewrite the scale target or enabled state.
  - For hooks on overloads that may forward into another hooked overload, preserve the reentrancy/depth guard across every pass-through call to the original method.

### Post-Fix Rule Consolidation

After fixing a confirmed review finding or non-trivial bug, do not rely solely on ephemeral memory—codify the takeaway in the same PR when applicable:

1. **Module-specific framework pitfall or concurrency/lifecycle constraint** -> Add 1–2 concise imperative rules to the relevant module `AGENTS.md` (or living route doc).
2. **General DPIS validation or coding blind spot** -> Add a concrete check item to this `AGENTS.md` or `.agents/skills/dpis-precommit-review/SKILL.md`.
3. **Recurring review false positive** -> Clarify the architectural boundary in `.coderabbit.yaml` (`path_instructions`).
- *Constraint*: Never write chronological bug logs or PR diaries; write timeless, actionable rules and merge overlapping entries.

## Build, Test, and Development Commands

Full pre-commit sequence lives in `.agents/skills/dpis-precommit-review/SKILL.md`. Core commands:

- `./gradlew :app:testAllDebugUnitTests`
- `./gradlew :app:assembleModernDebug :app:assembleLegacyDebug`
- `./gradlew :app:assembleRelease`

Before adding CI jobs for unit tests, debug lint, or Debug APK builds, check `.github/workflows/ci.yml` and reuse its existing Modern/Legacy checks rather than creating duplicate jobs.

When installing the module/APK to a test device, use the corresponding Gradle install task and disable Android Studio deployment optimization so LSPosed does not retain stale module paths or optimized code.

## DPIS Architecture & Coding Constraints

- **Languages, Naming & Scope**: Write new code and tests in Kotlin by default (Java 17 remains the compatibility target for existing Java sources and JVM bytecode). Use `PascalCase` for classes, `camelCase` for methods/fields, and `UPPER_SNAKE_CASE` for constants with clear, non-redundant names; keep edits scoped to the task without turning focused changes into broad rewrites or unrelated refactoring. Kotlin uses existing project formatting with trailing commas for multiline declarations/calls; Java uses 4-space indentation and surrounding brace/wrapping style.
- **Java/Kotlin Interoperability**: When converting Java code to Kotlin, preserve Java-callable signatures only when required by existing Java callers or an explicit framework, reflection, JNI, or external binary contract. Kotlin-internal calls alone do not justify `@JvmStatic` or `@JvmField`; remove unused Java ABI surface. Flavor-specific Xposed entrypoints, reflection-sensitive hooks, JNI-facing code, and classes with externally observed JVM signatures may remain Java until their interoperability contract is verified.
- **File Encoding**: Keep all source and Markdown files in UTF-8 without a BOM.
- **Jetpack Compose & UI Architecture**:
  - Build new screens, dialogs, sheets, list rows, navigation surfaces, and reusable controls in Jetpack Compose and Kotlin; do not add new XML/View UI unless an external API makes Compose impractical and the exception is documented in the change.
  - Keep `MainActivity` limited to essential app-shell startup and event wiring; place feature workflows, dialogs, coordinators, exporters, diagnostics, and state machines in focused classes under `app/src/main/java/io/github/kwensiu/dpis/`.
  - Standalone Compose secondary pages must use `SecondaryPageScaffold` (use `SecondaryPageTopBar` directly only when a specialized scaffold is required; never hand-roll a plain `TopAppBar` or `CenterAlignedTopAppBar`).
  - Preserve adaptive Compose support across phone, tablet, landscape, and compact/round watch layouts; handle cutouts and colored safe areas explicitly while allowing scroll content beneath gesture insets where the shell permits.
- **Debug-only UI Entrypoints**:
  - Gate temporary debug-only UI rows with `BuildConfig.DEBUG`, prefix ids/strings/binding methods with `debug_only`, group them with their own dividers so release layouts keep static separators, and explicitly decide whether to keep or remove them before release commits.
  - Package-config automation is debug-only. Keep the exported `DebugConfigBroadcastReceiver`, its manifest entry, and the configuration action in the debug source set; retain its `android.permission.DUMP` protection and do not expose it in `main` or release variants.
- **Update Flow**:
  - Do not cache update detection, version decisions, or manifest results.
  - Release notes body may be cached by version with TTL without affecting update availability; network failure must not overwrite existing release notes content; empty release notes body should remain cacheable.
- **Log Page & Feedback Diagnostics**:
  - Read `CONTEXT.md` before changing log page behavior, feedback diagnostic flow, or the roles of `diagnostic.txt`, `dpis-log.txt`, and `lsposed-log.txt`.
  - Update `ExportBuilderTest` and related source/layout smoke tests whenever changing diagnostic package structure, log parsing, export file names, or result sheet file cards.
- **Gradle Task Detection**:
  - Build scripts must not infer release tasks by scanning arbitrary Gradle arguments (such as `--tests`); trigger release signing checks only for actual release task names.

## Testing & Verification Gates

- **Verification Scope**: For routine development and review fixes, run only targeted tests that cover the changes and their affected callers. Reserve the full suite for explicitly requested commits. If verifying a specific behavior genuinely requires the full suite outside a commit, explain why targeted tests are insufficient before running it.
- **Framework & Naming**: JUnit4 (`libs.junit4`), mirroring production package structure, named `*Test.kt` / `*Test.java` with behavior-describing method names (e.g., `usesObservedDefaultDensityWhenNoUserValueExists`).
- **Test Doubles**: Do not use mocking frameworks. Test pure business logic with JUnit4 and real implementations or in-memory fakes; fakes must follow the same contracts as the production storage interfaces. Use minimal isolation only at system framework, hardware, or third-party service boundaries.
- **JVM Coverage Directory Contract**:
  - Decide coverage exclusions at file creation time by directory placement, never by appending files to `sonar.coverage.exclusions` to pass gates.
  - When enabled, Kover gates core-logic coverage separately for Modern and Legacy Debug. Keep the measured class set and per-flavor thresholds in `app/kover.gradle.kts`; do not weaken coverage by moving core logic outside that set.
  - Place JVM-untestable code under `**/ui/**`, `runtime/**`, `root/**`, or flavor trees (`legacy/**`, `modern/**`). Place stores, parsers, codecs, and policy classes in measurable domain packages with behavior tests in the same change.
  - Only Android framework entrypoints (`*Activity`, `*Service`, `*Receiver`, `Application`) may be excluded by suffix; do not invent extra suffix globs (`*Session`, `*Confirm`, `*Handler`, `*Binder`, `*Shell`) to hide coupling.
- **Source Smoke Tests**:
  - When changing UI structure, resource ids, shared binders, navigation, or layout ownership, update affected `*SourceSmokeTest` files (`MainActivitySourceSmokeTest`, `MainActivityLayoutSmokeTest`, `AppConfigDialogBinderSourceSmokeTest`).
- **Device & Flavor Verification**:
  - Do not use `monkey` to launch target apps in ADB automation or DPIS runtime logic; it can unexpectedly enable auto-rotation. Use an explicit launcher intent or resolved launcher component. For ADB validation, use `adb shell am start` with the target package/component.
  - Compose UI changes: run relevant unit/source smoke tests, build Modern Debug APK, and install/verify on the active device.
  - Shared Java/Kotlin interop, dependency, R8, or flavor changes: validate both `modern` and `legacy` flavors and run the release shrink path when signing configuration is available.
- **Pre-commit Gate**: When explicitly asked to commit, confirm the worktree diff is intentional and run the full `:app:testAllDebugUnitTests` after final edits before committing.

## Runtime Hook & Diagnostics Discipline

- Read `CONTEXT.md` before changing runtime-route meaning, evidence rules, or route-effectiveness criteria.
- `docs/legacy-runtime-resync.md` and `docs/modern-runtime-resync.md` are the living route documents: read the relevant one before adding, modifying, or removing a flavor-specific viewport/runtime hook route, and read both when touching shared code under `app/src/main/java/io/github/kwensiu/dpis/`. Record route findings, adjustments, and exploration outcomes with lasting reference value in the relevant living document.
- Follow `docs/agents/skills/dpis-runtime-route-diagnose/SKILL.md` for diagnosis order.
- For LSPosed diagnostics, treat the framework's module and verbose logs as primary evidence; absence in plain `logcat` is not a reliable negative signal (see `docs/lsposed-diagnostics.md`).
- **Frida probes**: May be used as read-only app-process probes when an Xposed rebuild is slow, but never commit Frida artifacts, encode machine-specific paths in docs, or treat Frida as a replacement for `system_server` evidence (`ActivityRecord`, `WindowManager`, `DisplayManager`). Keep high-volume probes debug-only or remove before release cleanup.
