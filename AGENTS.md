# DPIS Repository Guidelines

This file adds DPIS-specific rules to the global `AGENTS.md`.

## Navigation & Playbooks

- `app/` is the single Gradle module. Shared code and tests are under `app/src/main/java/io/github/kwensiu/dpis/` and `app/src/test/java/io/github/kwensiu/dpis/`. Flavor code is under `app/src/modern/java/` (libxposed API 102) and `app/src/legacy/java/` (legacy Xposed). Resources are in `app/src/main/res/` and `app/src/legacy/{assets,res}/`; `app/build/` is generated.
- Use active `docs/` and current source; `docs/archive/` is historical only. Read [`CONTEXT.md`](CONTEXT.md) before changing package state rules, app-list status semantics, runtime-route meaning/evidence/effectiveness, log page behavior, feedback packaging, or appearance colors/shared chrome.
- **Project domain / issues:** [`domain.md`](docs/agents/domain.md) and [`issue-tracker.md`](docs/agents/issue-tracker.md) (`Kwensiu/DPIS`).
- **Runtime:** use [runtime diagnosis](docs/agents/skills/dpis-runtime-route-diagnose/SKILL.md) for runtime hooks and LSPosed evidence (e.g. viewport, font scaling, flicker, relaunch); [hook API routing](docs/agents/skills/dpis-hook-api-routing/SKILL.md) for legacy/API 101/102 capability gates, flavor wiring, and fallbacks; [HyperOS smoke](.agents/skills/dpis-hyperos-smoke/SKILL.md) for native/Rust/Flutter dp/font device evidence.
- **Localization:** follow the [localization playbook](docs/agents/skills/dpis-localization/SKILL.md); add translation text only for English and Simplified Chinese unless requested otherwise.
- **User docs:** update `site/` in the same change when settings, buttons, screens, mode names, ranges, defaults, or error messages change; follow the [user wiki playbook](.agents/skills/dpis-user-wiki/SKILL.md). `docs/` is for developers/runtime. Use the [release notes playbook](.agents/skills/dpis-release-notes/SKILL.md) for changelog or release-please work.
- **Commit or PR:** follow the [pre-commit review playbook](.agents/skills/dpis-precommit-review/SKILL.md). For large diffs, slice by ownership with one read-only reviewer per slice; reuse an existing sub-agent for the same slice when its context is still appropriate.

## Android & App Contracts

- Default to Kotlin for new code and tests; keep Java 17 compatibility for existing Java and JVM bytecode. Use `PascalCase`, `camelCase`, and `UPPER_SNAKE_CASE`; follow existing formatting (multiline Kotlin trailing commas; Java four-space indentation). Do not turn focused work into a language migration. Keep Java ABI only for actual Java callers or framework, reflection, JNI, or binary contracts; Kotlin-only calls do not require `@JvmStatic` or `@JvmField`. Keep sensitive Xposed entrypoints and hooks in Java until their interoperability is verified.
- Build new UI in Compose/Kotlin; use XML/View only when an external API requires it and document why. Keep `MainActivity` to shell startup and event wiring. Standalone secondary pages use `SecondaryPageScaffold`; use `SecondaryPageTopBar` directly only for specialized scaffolds, not a hand-rolled top bar. Preserve phone, tablet, landscape, and compact/round watch layouts, cutouts, colored safe areas, and permitted scrolling behind gesture insets.
- Gate temporary debug UI with `BuildConfig.DEBUG`, prefix ids/strings/bindings with `debug_only`, and give debug rows their own dividers so release layouts keep their static separators. Decide what stays before release. Keep package-config automation (`DebugConfigBroadcastReceiver`, manifest registration, action) in the debug source set with `android.permission.DUMP` protection; never expose it in main/release.
- Do not cache update detection, version decisions, or manifest results. Release notes bodies may use per-version TTL caching, including empty bodies; never overwrite cached content on network failure.
- Preserve the defined roles of `diagnostic.txt`, `dpis-log.txt`, and `lsposed-log.txt`. When diagnostic packaging, log parsing, export names, or result-sheet file cards change, update `ExportBuilderTest` and affected source/layout smoke tests.
- Trigger release signing checks only for actual release task names, not arbitrary Gradle arguments (e.g. `--tests`). Reuse existing Modern/Legacy checks in `.github/workflows/ci.yml` instead of adding duplicate CI jobs.

## Runtime Hooks & Evidence

- Read the relevant living route doc before changing a flavor-specific viewport/runtime hook: [Modern](docs/modern-runtime-resync.md) or [Legacy](docs/legacy-runtime-resync.md). Read **both** only when a shared change affects runtime hook routing, route evidence, or Modern/Legacy runtime behavior. Record lasting route findings and changes in the relevant living doc.
- Use LSPosed module and verbose logs as primary evidence; absence from plain `logcat` is not proof a hook failed (see [LSPosed diagnostics](docs/lsposed-diagnostics.md)). Frida can supply read-only app-process evidence, not replace `system_server` evidence (`ActivityRecord`, `WindowManager`, `DisplayManager`). Do not commit probe artifacts or document machine-specific paths; gate high-volume probes for debug use or remove them before release.
- If a fix involves state desynchronization, config rollback, stale runtime mirrors, or lifecycle attach/reset races, trace the root cause and check both flavors and startup vs. hot-reload/re-enable paths. Treat missing optional SDK/vendor classes and linkage failures alike as an unavailable route. Keep native Flutter font-scale config separate from typeface asset replacement; asset-only callbacks must not write scale target or enabled state. Preserve the reentrancy/depth guard through original-method calls that may forward to another hooked overload.
- Reject review suggestions for guards, API/OEM branch removal, or style changes only with concrete caller, lifecycle, runtime, or DPIS contract evidence. Capture durable fixes as short rules in the nearest module guideline or living route doc, broad checks in the pre-commit playbook or here, and recurring false positives in `.coderabbit.yaml` `path_instructions`. Merge overlaps; do not add bug diaries.

## Verification Gates

| Trigger | After final edits |
| --- | --- |
| Routine development or review fix | Run targeted checks for the change and affected callers. Outside a requested commit, run the full suite only if narrower checks cannot cover the behavior; explain why first. |
| Compose UI | Relevant unit/source smoke tests, `./gradlew :app:assembleModernDebug`, and install/verify on the active device. |
| Shared Java/Kotlin interop, dependency, R8, or flavor change | Validate Modern and Legacy; run `./gradlew :app:assembleRelease` for the release shrink path when signing is available. Use `./gradlew :app:assembleModernDebug :app:assembleLegacyDebug` when building both debug APKs. |
| `SourceSmokeTest` cleanup | Run `./gradlew :app:testModernDebugUnitTest :app:testLegacyDebugUnitTest`. |
| Explicitly requested commit | Confirm intended worktree changes and run `./gradlew :app:testAllDebugUnitTests` along with applicable pre-commit checks. |

Use the matching Gradle install task and disable Android Studio deployment optimization to avoid stale LSPosed paths or code. Do not use `monkey` to launch apps (it can enable auto-rotation); use an explicit launcher intent/resolved component and `adb shell am start` for ADB checks.

## Test & Coverage Contracts

- Use JUnit4 (`libs.junit4`), package-mirrored `*Test.kt` / `*Test.java`, and behavior-describing method names. No mocking frameworks; use real logic or in-memory fakes honoring production contracts. Isolate system, hardware, or third-party boundaries only as needed.
- Put stores, parsers, codecs, and policy classes in measurable domain packages with behavior tests. Use `**/ui/**`, `runtime/**`, `root/**`, or flavor trees for JVM-untestable code. Do not move core logic to bypass coverage gates. Keep measured class sets and per-flavor thresholds in `app/kover.gradle.kts`; only Android framework entrypoints (`*Activity`, `*Service`, `*Receiver`, `Application`) qualify for suffix-based exclusions.
- Update existing source smoke tests when UI structure, resource IDs, shared binders, navigation, or layout ownership changes. When cleaning them up: remove assertions already covered by behavior tests; add a minimal JVM behavior test before removing assertions for untested but JVM-testable logic; retain only meaningful Hook registration, process entry, or reflection checks with no JVM substitute and document the device/integration evidence needed to replace them. Delete `SourceSmokeTestPaths.java` only after the last reference is gone.
