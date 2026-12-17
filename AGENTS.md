# Repository Guidelines

## Execution Tier (Fast Path vs. Full Flow)

- **Small, localized edits** (single file, isolated logic/copy fix, no shared/contract/route/UI-structure impact): read only the directly relevant source/tests and run the minimal covering check.
- **Cross-cutting changes** (shared code under `app/src/main/`, runtime routes, hook API wiring, Compose shell/navigation, localization, user-visible behavior, or commits/PRs): follow the applicable domain docs, CodeGraph impact check, and project-local playbooks below before editing and auditing the full diff.

## Project Structure & Module Organization

- Main Android module: `app/` (single-module project; see `settings.gradle.kts`).
- Production code: `app/src/main/java/com/dpis/module/`.
- Flavor-specific code: `app/src/modern/java/` (libxposed API 102) and `app/src/legacy/java/` (legacy Xposed API).
- Resources and UI assets: `app/src/main/res/` and `app/src/main/resources/`.
- Flavor-specific assets: `app/src/legacy/assets/` and `app/src/modern/resources/`.
- Unit tests: `app/src/test/java/com/dpis/module/`.
- Build outputs/logs under `app/build/` are generated and must not be edited manually.
- Documentation: `docs/` (active), `docs/agents/` (agent collaboration config), `docs/archive/` (historical reference only).

## Communication & Collaboration

- Act as an equal planning and engineering partner, not a passive command executor. When spotting flawed assumptions, logic conflicts, edge-case gaps, cross-flavor/runtime risks, or incorrect judgments, call them out directly with cause, impact, and concrete alternatives or verification steps.
- Separate review from edits: flag out-of-scope issues as optional follow-ups, but keep edits strictly within the requested scope unless confirmed.
- Follow the user's language preference in conversation while preserving DPIS domain terms and standard technical names. Keep code identifiers, comments, logs, commits, and PRs aligned with repository conventions.
- Keep comments focused on non-obvious constraints, framework limits, or lifecycle reasons; put design trade-offs and verification evidence in the reply.
- Pause for clarification only for public contract/interface changes, compatibility breaks, data deletion/migration, new dependencies, architecture conflicts, or choices unresolvable from repo context and tools. Proceed autonomously on routine implementation details and state assumptions briefly.
- State verification limits once when environment/device access blocks full checks (e.g., `Verified: ...; Not verified: ... (reason: ...)`). Do not repeat disclaimers throughout the reply.

## Agent Skills & Domain Docs

### Project-level compliance

- `AGENTS.md`, `CONTEXT.md`, active documents under `docs/`, and task-specific project playbooks are binding constraints. For touched scope, audit the diff against them and fix violations introduced or exposed in the same change without hiding them behind compatibility aliases, duplicated paths, or stale tests.
- Keep physical directories aligned with responsibility. Do not place new presentation code in a catch-all package when an existing feature/design, editor, workspace, dialog, interop, or Wear boundary applies. Keep Kotlin packages stable during pure physical reorganizations unless package changes are required and all callers/tests are updated.

### Domain Docs & Issue Tracker

- Issues are tracked in GitHub Issues for `Kwensiu/DPIS` (see `docs/agents/issue-tracker.md`).
- DPIS uses a single-context documentation layout (see `docs/agents/domain.md`). Read `CONTEXT.md` before changing package state rules, runtime-route meaning, app-list status semantics, log page behavior, feedback diagnostic packaging, or UI colors and shared chrome.

### CodeGraph

- Before editing shared code, use CodeGraph for callers, callees, and impact. Treat `app/src/**` as the behavioral source; `docs/archive/` is historical only.
- When resolving optional SDK or vendor classes, treat both missing classes and linkage failures as an unavailable optional route so missing transitive dependencies cannot abort unrelated hook installation.

### Code Review Triage & Post-Fix Retrospective

- For each external review finding, record it as actionable, not applicable, or unresolved, with concise evidence from the current contract, call chain, affected flavor/version, or runtime observation. Missing evidence means unresolved, not Won't Fix.
- For confirmed defects, verify the root cause and check sibling paths and affected flavors before closing the finding; add a behavior-level regression test when feasible.
- After a confirmed review finding or non-trivial bug fix, preserve reusable lessons in the most appropriate rule source in the same change. If no durable rule is warranted, briefly say why; consolidate overlapping guidance instead of duplicating it.

### Project-local Playbooks

- Pre-commit / PR review: `.agents/skills/dpis-precommit-review/SKILL.md` (also defines sub-agent slicing rules for large diffs).
- Runtime routes (LSPosed logs, flicker, relaunch, viewport, font scaling, `system_server`, ActivityThread, Resources, Display, WebView, shared route code): `docs/agents/skills/dpis-runtime-route-diagnose/SKILL.md`.
- Hook API routing (Legacy/libxposed hooks, API 101/102 capability gating, modern/legacy flavor wiring/fallbacks): `docs/agents/skills/dpis-hook-api-routing/SKILL.md`.
- Localization (`AppLocaleManager`, Crowdin, locale resources, language selector): `docs/agents/skills/dpis-localization/SKILL.md`. Do not add translations for locales other than English and Simplified Chinese unless explicitly requested.
- Release notes / changelog / 更新日志 / 发布说明: `.agents/skills/dpis-release-notes/SKILL.md`.
- User wiki (`site/` — update in the same change for user-visible settings, buttons, screens, mode names, ranges, defaults, or errors; `docs/` remains developer/runtime-route space): `.agents/skills/dpis-user-wiki/SKILL.md`.
- HyperOS native/Rust/Flutter device smoke evidence: `.agents/skills/dpis-hyperos-smoke/SKILL.md`.

### Sub-agent Usage

- Reuse an existing sub-agent for the same task or feature. Start a new one only when overloaded, the task domain changes, or shared context would pollute the result. For large diffs, slice by ownership with one read-only reviewer per slice per `.agents/skills/dpis-precommit-review/SKILL.md`.

## Build, Test, and Development Commands

Full pre-commit sequence is in `.agents/skills/dpis-precommit-review/SKILL.md`. Quick commands:

- `./gradlew :app:testAllDebugUnitTests`
- `./gradlew :app:assembleModernDebug :app:assembleLegacyDebug`
- `./gradlew :app:assembleRelease`

For device/module installation, use the corresponding Gradle install task and disable Android Studio deployment optimization so LSPosed does not retain stale module paths or optimized code.

## Coding Style & Naming Conventions

- Create new code and test files in Kotlin by default. Java 17 remains the compatibility target for existing Java sources and JVM bytecode.
- Build new screens, dialogs, sheets, list rows, navigation surfaces, and reusable controls with Jetpack Compose and Kotlin; do not add new XML/View UI unless an external API makes Compose impractical and the exception is documented.
- When converting Java to Kotlin, keep Java-callable signatures stable only where existing Java callers or explicit framework/reflection/JNI/external binary contracts require them. Avoid unused `@JvmStatic` or `@JvmField` for Kotlin-internal calls. Do not expand a focused change into a repository-wide language migration; flavor entrypoints, reflection-sensitive hooks, JNI-facing code, or externally observed JVM signatures may remain Java until interop is verified.
- Kotlin uses existing project formatting conventions and trailing commas for multiline declarations/calls. Java uses 4-space indentation and surrounding brace/wrapping style.
- Naming: `PascalCase` classes, `camelCase` methods/fields, `UPPER_SNAKE_CASE` constants. Names must state responsibility and semantic role without repeating context or blurring layout/inset/clipping/interaction ownership.
- Keep `MainActivity` limited to essential app-shell startup and event wiring; place workflows, dialogs, coordinators, exporters, diagnostics, and state machines in focused classes under `app/src/main/java/com/dpis/module/`.
- Keep Compose as presentation/interaction only; hoist durable state and business/runtime work into focused coordinators, presenters, stores, or ViewModels.
- Standalone Compose secondary pages must use `SecondaryPageScaffold` (use `SecondaryPageTopBar` directly only when a specialized scaffold is required; do not hand-roll `TopAppBar` / `CenterAlignedTopAppBar`).
- Preserve adaptive Compose baseline across phone, tablet, landscape, and compact/round watch layouts; handle cutouts and colored safe areas explicitly while letting scroll content render beneath gesture insets where permitted.
- Follow KISS/YAGNI; avoid unnecessary abstractions.

## Testing Guidelines

- Framework: JUnit4 (`testImplementation(libs.junit4)`), mirroring production packages, class names ending in `Test`, behavior-focused method names, matching `.kt`/`.java` extension.
- Prefer behavior tests for parsers, caches, and policy classes. Keep source smoke tests sparse and focused on wiring/contracts; when changing UI structure, resource ids, shared binders, navigation, or layout ownership, update affected `*SourceSmokeTest` files (`MainActivitySourceSmokeTest`, `MainActivityLayoutSmokeTest`, `AppConfigDialogBinderSourceSmokeTest`) and assert current `.kt` semantics after Java-to-Kotlin conversions.
- JVM coverage exclusions are a **directory contract**, decided at file creation: put JVM-untestable code under `**/ui/**`, `runtime/**`, `root/**`, or flavor trees (`legacy/**`, `modern/**`). Put stores, parsers, codecs, and policy with measurable domain code and add a behavior test in the same change. Do not append files to `sonar.coverage.exclusions` or invent extra suffix globs (`*Session`, `*Confirm`, `*Handler`, `*Binder`, `*Shell`). Only Android framework types (`*Activity`, `*Service`, `*Receiver`, `Application`) may be excluded by suffix.
- For Compose UI changes, run relevant unit/source smoke tests, build Modern Debug, and install on the active device after a successful build. For shared Java/Kotlin interop, dependency, R8, or flavor changes, validate both flavors and run the release shrink path when signing configuration is available.
- Required suite, flavor builds, and Sonar checks are in `.agents/skills/dpis-precommit-review/SKILL.md`.

## Module-Specific Rules

### Update Flow

- Do not cache update detection, version decisions, or manifest results.
- Release notes body may be cached by version with TTL, must not affect update availability, must not be overwritten by network failure, and empty bodies should remain cacheable to reduce repeated fetches.

### Debug-only UI Entrypoints

- Gate temporary debug-only UI rows with `BuildConfig.DEBUG`, name ids/strings/binding methods with `debug_only`, group them with their own dividers, and explicitly decide keep vs. remove before release-related commits.

### Log Page & Feedback Diagnostics

- Read `CONTEXT.md` before changing log page behavior, feedback diagnostic flow, or the roles of `diagnostic.txt`, `dpis-log.txt`, and `lsposed-log.txt`.
- When changing diagnostic package structure, log parsing, export file names, or result sheet file cards, update `ExportBuilderTest` and related source/layout smoke tests.

### Gradle Task Detection

- Do not infer release tasks by scanning arbitrary Gradle arguments such as `--tests`. Release signing checks should only trigger for actual release task names.

## Runtime Validation & Hook Debugging Discipline

- **No `monkey`**: never use `monkey` to launch target apps (from ADB or runtime logic) because it can unexpectedly enable automatic rotation. Use an explicit launcher intent or `adb shell am start` with the target package/component.
- **Frida probes**: may be used as read-only app-process probes when an Xposed rebuild is too slow. Do not commit Frida artifacts or encode machine-specific paths in project docs. Frida does not replace `system_server` evidence from `ActivityRecord`, WindowManager, or DisplayManager.
- **Living route docs**: `docs/legacy-runtime-resync.md` and `docs/modern-runtime-resync.md` are living route docs. Read the relevant one before changing a viewport/runtime hook route, and read both when touching shared code under `app/src/main/java/com/dpis/module/`. Record new exploration, adjustments, abandoned attempts, and runtime findings there.
- **Diagnosis & LSPosed logs**: follow `docs/agents/skills/dpis-runtime-route-diagnose/SKILL.md`. Framework module and verbose logs are the primary source; absence in plain `logcat` is not a reliable negative signal (see `docs/lsposed-diagnostics.md`).
- Keep temporary high-volume probes debug-only or remove them before release cleanup.

## Commit & Pull Request Guidelines

- Follow Conventional Commit style (`feat:`, `fix:`, `chore:`, `docs:`).
- Keep commits scoped and atomic (code + related tests/docs together).
- Before committing, confirm the worktree diff is intentional and full `:app:testAllDebugUnitTests` has passed after the final edits. Do not commit with remaining full-test failures unless the user explicitly accepts the risk.
- Never claim unrun checks passed or fabricate logs/screenshots.
- PRs should include what changed and why, verification commands/results, relevant UI/runtime evidence (screenshots or logs), and linked issue/task if available.
