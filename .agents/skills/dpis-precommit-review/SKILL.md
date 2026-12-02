---
name: dpis-precommit-review
description: This skill reviews DPIS changes before commit, merge, or pull request and validates scope, migrations, tests, Android evidence, metadata, documentation, SonarQube results, and Git hygiene.
---

# DPIS Pre-Commit Review

Use this skill when a DPIS change is ready for commit, when the user asks for a
review before merging, or when a pull request check needs local validation. It
is a project workflow, not a replacement for `AGENTS.md`, `CONTEXT.md`, or the
runtime/localization playbooks. Read those documents first when their scope
applies.

## Commit-path decision

Run this decision once for each logical change, after the local review and
required validation are complete and before pushing the commit. Do not ask the
user again for every intermediate commit in the same change.

Ask the user to choose one of these paths:

- **Pull request**: push the current branch and create or update a PR. Let the
  PR workflows provide the authoritative PR checks and Sonar PR analysis.
- **Sonar-only validation**: push the current branch without opening a PR,
  manually run the Sonar workflow for that branch, and inspect the uploaded
  branch analysis through SonarQube MCP. Use this path for small changes when
  a user wants Sonar feedback but does not need PR review or merge blocking.

Cloud Sonar cannot analyze uncommitted local files. The Sonar-only path still
requires a commit and push before analysis. It does not grant permission to
merge or push `main`; those actions still require an explicit user request. If
the user chooses neither path, finish the local review and report that cloud
Sonar was not run.

For the Sonar-only path, after the commit is pushed:

```powershell
gh workflow run sonarqube.yml --ref <current-branch>
```

Wait for the workflow to finish, then query SonarQube MCP using the branch name.
Use `list_branches` and pass `branch`, not `pullRequest`, to the measures, issue,
coverage, and quality-gate queries described below. Report New Code issues,
new-code coverage, and actionable Bugs, Vulnerabilities, or Code Smells.

## Review order

1. Establish the change boundary.
   - Run `git status --short`, `git diff --stat`, and `git diff --check`.
   - Inspect `git diff HEAD` and confirm every changed or untracked file belongs
     to the user's request. Never absorb unrelated work or reset it away.
   - Check the current branch and merge base when the review is for a PR.
   - Use `semble` for semantic discovery before `rg`; use `rg` only when every
     literal occurrence must be audited. When a repository has a `.codegraph/`
     index, use CodeGraph before grep/read for symbol or call-chain questions;
     the user can enable it at 设置 → 插件配置 → Codegraph. Do not run
     `codegraph init`.
   - For large command output, use context-mode batch/filter tools and surface
     only derived evidence.

1b. Slice large diffs before reviewing them as one blob.

- Do not feed an entire feature migration or Activity-extraction branch into
  one reviewer pass. A saturated context misses leftover call sites.
   - Split the diff by ownership first: Compose dialog state, a feature
     Activity session, process/quirk adapters, tests/smoke anchors, then any
     remaining `MainActivity` wiring.
   - For each slice, prove behavior, state ownership, and every old API call
     site before looking at naming taste.
   - When the user asks for sub-agent review, or when two or more slices are
     independent, dispatch one read-only reviewer per slice in parallel. Reuse
     the same reviewer for follow-ups on that slice. Do not spawn a new
     reviewer for a one-line clarification.
   - Report only merge-blocking issues as blockers: behavior regressions,
     ownership violations, missed call sites, tests that pin stale
     implementation, or an unfinished migration presented as complete.
     Optional structure notes stay non-blocking unless they violate
     `AGENTS.md`, especially MainActivity slim-down and package ownership.
- After slices return, merge findings, check that reviewers do not
  contradict each other on shared files, and do not treat “could split
  further” as a required follow-up.

2. Apply project and domain rules.
   - Read `AGENTS.md` and `CONTEXT.md`; read the relevant active document under
     `docs/` for runtime routes, diagnostics, or other named boundaries.
   - Check package/file ownership, Kotlin/Java boundaries, Compose state
     ownership, naming, comments, UTF-8 without BOM, and stale source-smoke
     anchors.
   - Java-to-Kotlin on the touched set: if the diff materially changes an
     existing Java class whose responsibility sits in the Kotlin/Compose
     ownership boundary, migrate that class to Kotlin in the same change.
     Skip only files unsafe or too complex to convert here: reflection, JNI,
     flavor Xposed entrypoints, externally observed JVM signatures, or a
     conversion that expands far beyond the current ownership boundary.
     Record that reason; do not leave a convertible Java file for later
     cleanup when this review already touched it.
   - MainActivity.java slim-down: if it is in the diff, audit newly touched or
     exposed workspace/feature logic nested in it. Extract editor sessions,
     dialogs, coordinators, exporters, diagnostics, and other feature state
     machines into focused classes under `app/src/main/java/com/dpis/module/`.
     Keep MainActivity limited to app-shell startup and event wiring.
   - For runtime hooks, prove or preserve the route in order: entry, guard,
     dependency, install, callback, package resolution, mutation, visible
     effect. Do not infer a later stage from an earlier log.
   - For UI changes, trace the active rendering layer and validate the actual
     flavor/device path; a source edit alone is not proof of a visible change.

2a. Gate unfinished entry migrations and proof cleanup.

- Treat a shared `RuntimeCoordinator`, registrar contract,
  framework-neutral adapter, or compile-only proof as intermediate work. It
  does not prove that production entry routing has migrated.
- Inspect both source metadata and generated metadata before staging:
  `app/src/legacy/assets/xposed_init`,
  `app/src/modern/resources/META-INF/xposed/java_init.list`,
  `app/src/modern/resources/META-INF/xposed/module.prop`,
  `app/src/modern/resources/META-INF/xposed/scope.list`, and
  `app/build/generated/` outputs. Confirm the production metadata points to
  the working entry and is not empty. Do not submit both old and generated
  entry declarations for the same flavor.
- Inspect the final APK ZIP entries as well as source files. For each APK,
  extract or list `assets/xposed_init`,
  `META-INF/xposed/java_init.list`, `META-INF/xposed/module.prop`, and
  `META-INF/xposed/scope.list` when present, then record the actual entry,
  YukiHook API declaration, min/target declarations, and scope. Do not infer
  APK metadata from a Kotlin class name or from a successful compilation.
  A PowerShell check can use `Expand-Archive -LiteralPath <apk> -DestinationPath
     <temporary-directory> -Force` followed by `Get-Content` on the relevant
  entries; keep the extraction directory temporary and out of Git.
- If Modern/Legacy YukiHook proof entry classes exist under
  `app/src/modern/java/com/dpis/module/entry/` or
  `app/src/legacy/java/com/dpis/module/entry/`, delete or isolate them from
  production metadata unless the adapter, registrar, lifecycle mapping,
  and runtime effect are complete and verified. A duplicate generated entry
  class name is a blocking failure, not a reason to rename entries blindly.
- Preserve the known working production metadata when the new API cannot
  express the required lifecycle or install behavior. Record the exact
  YukiHook API limitation as a follow-up registrar/adapter blocker; do not
  mark the migration complete, enable an empty metadata file, or claim a
  proof class is production code.
- Run literal audits such as:
  `rg -n "YukiHook|ksp|xposed_init|java_init|HookEntry|RuntimeCoordinator|Registrar" app gradle settings.gradle.kts build.gradle.kts`.
  If a multi-path search fails because a path is absent, rerun one existing
  path at a time and continue. Do not treat a search-tool failure as proof
  that no reference exists. For names containing regex punctuation, use
  fixed-string matching (`rg -F`) or escape the punctuation, for example
  `PackageParam\(`; never allow an unclosed regex to end the audit.

2b. Audit handoff scope and repository noise.

- If the user requests a handoff update, add only the latest logical fixes,
  verification results, unresolved blockers, and explicitly excluded scope.
  Do not turn future refactor recommendations into completed work.
- Separate three categories with file evidence: temporary diagnostic
  entrypoints or probes; code unrelated to the reviewed resource/runtime
  ownership; and tests or comments that do not express a product rule.
  For each, state whether it is retained for a demonstrated reason or
  removed as noise. Do not remove or recommend reverting another session's
  unrelated work merely because it is outside this commit.
- Use `git diff --name-only`, `git ls-files --others --exclude-standard`,
  and staged-file inspection to identify CI/workflow files, `README.md`,
  `docs/`, `scripts/`, `tools/`, generated artifacts, and temporary files.
  Exclude them from a logic-only commit unless the user gives a clear
  product reason. A handoff document may be updated for context while still
  remaining outside the logic commit.
- If a long replacement or multi-path read fails, split the operation into
  short, verifiable reads/edits. Re-read the resulting section and continue
  the audit; never report a partial edit as complete. If an edit reports
  that `old_string` and `new_string` are identical, first read the actual
  file tail and make a smaller edit only when a real difference is needed.
  Avoid variable shadowing or referencing a read result before it is
  initialized. If a marker is absent, read the current document, locate the
  actual section, and insert relative to that exact text instead of using a
  stale marker.

2c. Audit migration residue, file size, and runtime documentation.

- Search old entry and capability names one literal at a time across every
  existing relevant source path. Include old hook registrations, generated
  entry names, `ModuleMain`, `PackageParam`, and prior capability class names.
  Missing paths are not evidence of a clean audit; report them and continue
  with paths that exist.
- Count lines in touched migration roots, including
  `app/src/main/java/com/dpis/module/runtime`,
  `app/src/main/java/com/dpis/module/resources`,
  `app/src/main/java/com/dpis/module/viewport/runtime`,
  `app/src/legacy/java/com/dpis/module`, and
  `app/src/modern/java/com/dpis/module`. Report every file at or above 1000
  lines. A PowerShell pattern is:
  `Get-ChildItem <existing-root> -Recurse -File | ForEach-Object { [pscustomobject]@{Path=$_.FullName; Lines=(Get-Content $_.FullName | Measure-Object -Line).Lines} } | Where-Object Lines -ge 1000`.
  Review an exception as a real complexity risk; do not claim the split is
  complete solely because names changed.
- Read the active runtime documents after all verification. Compare their
  stated APK version, API/framework version, test totals, date, device/OS
  boundary, and performance caveat with current evidence. Update stale
  numbers or old status text, then re-read the exact resulting paragraphs.
  Do not use a failed document marker replacement as evidence that the
  document is current.

3. Validate behavior at the smallest useful level, then at CI level.
   - Run targeted tests while iterating, then always run the full pre-commit
     suite before a real commit:
     `./gradlew :app:testAllDebugUnitTests`.
   - For Sonar/coverage changes, also run:
     `./gradlew :app:jacocoModernDebugUnitTestReport`.
     That is only the local coverage XML CI uploads. After PR Check publishes
     an analysis, read the Cloud result through SonarQube MCP.
   - Build both debug flavors for shared, flavor, dependency, R8, or hook
     changes:
     `./gradlew :app:assembleModernDebug :app:assembleLegacyDebug`.
   - For Compose changes, install the successful Modern debug APK on the active
     device when available and validate the affected flow. Never use `monkey`;
     use an explicit launcher component with `adb shell am start`.
   - Run Android CLI supplemental checks sequentially: `android studio check`,
     then `android studio analyze-file --project=<reported-name> <path>` for
     touched Java/Kotlin files. Treat findings as optimization leads, not as a
     replacement for Gradle, tests, lint, or runtime evidence. Record when the
     bridge/project is unavailable.

3a. Count the final dual-flavor XML reports from disk.

- Use the actual Gradle report directories, not an old handoff total or
  console log. The expected directories are
  `app/build/test-results/testModernDebugUnitTest` and
  `app/build/test-results/testLegacyDebugUnitTest`; first locate them with:
  `Get-ChildItem app/build/test-results -Recurse -Filter '*.xml'`.
- Parse every XML file in each flavor directory and sum its root report
  attributes `tests`, `failures`, and `skipped`. Do not sum nested suites
  twice. A rerunnable PowerShell check is:

```powershell
foreach ($flavor in @('testModernDebugUnitTest','testLegacyDebugUnitTest')) {
  $root = "app/build/test-results/$flavor"
  if (-not (Test-Path $root)) { Write-Output "$flavor MISSING"; continue }
  $tests = 0; $failed = 0; $skipped = 0; $files = 0
  foreach ($file in Get-ChildItem $root -Recurse -Filter '*.xml') {
    $xml = [xml](Get-Content -LiteralPath $file.FullName -Raw)
    $node = $xml.DocumentElement
    $tests += [int]($node.tests -as [int])
    $failed += [int]($node.failures -as [int])
    $skipped += [int]($node.skipped -as [int])
    $files++
  }
  Write-Output "$flavor files=$files tests=$tests failed=$failed skipped=$skipped"
}
```

- If the report layout differs, inspect one XML root and adapt the parser;
  do not silently fall back to stale totals. Report Modern and Legacy on
  separate lines and state the report directory used.

3b. Attribute build, APK, installation, and device evidence separately.

- Report targeted tests, full tests, Modern/Legacy compilation or assemble,
  APK existence, APK metadata, local APK hash, installation, package
  version/path, and runtime behavior as separate results. A passing build
  does not imply a passing device test.
- After successful builds, hash both final APK files independently, for
  example:

```powershell
foreach ($apk in @(
  'app/build/outputs/apk/modern/debug/app-modern-debug.apk',
  'app/build/outputs/apk/legacy/debug/app-legacy-debug.apk'
)) {
  if (Test-Path $apk) { Get-FileHash -Algorithm SHA256 $apk }
  else { Write-Output "MISSING $apk" }
}
```

     Record the exact path and SHA-256. Do not substitute an older APK or call
     a failed install a successful hash check.

- For the required authorized-device check, run after a successful build:
  `adb devices` and filter only `192.168.5.*` serials whose state is
  `device`; do not install on other serials. A PowerShell probe may use:
  `$devices = @(adb devices | Select-String '^192\.168\.5\.\d+:\d+\s+device$')`.
- If automatic filtering misses a known authorized device that is confirmed
  online, use its explicit `192.168.5.*:5555` serial as a fallback and
  install in this order:
  `adb -s <serial> install -r app\build\outputs\apk\legacy\debug\app-legacy-debug.apk`
  followed by
  `adb -s <serial> install -r app\build\outputs\apk\modern\debug\app-modern-debug.apk`.
  Do not silently substitute another device. If the device is unreachable,
  report the connection failure and leave device validation incomplete.
- Verify the final installed package independently, for example:
  `adb -s <serial> shell dumpsys package io.github.kwensiu.dpis`,
  `adb -s <serial> shell pm path io.github.kwensiu.dpis`, and, when the
  device exposes it, `adb -s <serial> shell sha256sum <reported-apk-path>`.
  Report the device serial, installed flavor/order, versionName, package
  path, and installed SHA-256 when available. Keep a device-install failure
  separate from a successful build and from unrelated `git diff --check` or
  documentation EOF failures.
- A device automation script that exits 1, times out, or records only a
  partial sample is not a successful runtime fix. Report the exact script
  result and boundary, including what was and was not observed; do not
  convert one failed or incomplete run into a green device-validation claim.

4. Read Sonar through MCP; audit boundaries instead of gaming metrics.
   - Project key: `Kwensiu_DPIS`. MCP talks to the already-uploaded Cloud
     analysis. It does not run the scanner.
   - On a PR: `list_pull_requests`, then pass that Sonar PR key to
     `get_project_quality_gate_status`, `get_component_measures`
     (`new_coverage`, `new_violations`),
     `search_sonar_issues_in_projects` (`inNewCodePeriod`), and
     `search_files_by_coverage` / `get_file_coverage_details`. Never pass a
     git branch name as `pullRequest`. Do not set both `branch` and
     `pullRequest`.
   - Off a PR: `list_branches` (`LONG` for main) and use `branch`.
   - `sonar.exclusions` removes files from analysis;
     `sonar.coverage.exclusions` removes only coverage accounting. Do not
     confuse them.
   - Keep portable stores, parsers, codecs, policy, and other deterministic
     domain logic measurable. Exclude only framework-bound UI, lifecycle,
     Xposed/hooked-process, root, or other code the active JVM harness cannot
     execute.
   - Decide coverage ownership before writing the file. Untestable
     Activity/Compose/dialog/session hosts go in `**/presentation/**` (or
     `ui/**` / `runtime/**` / `root/**` / flavor trees). Measurable policy stays
     outside those trees and ships with a behavior test. Do not add a path to
     `sonar.coverage.exclusions` after the quality gate fails. Do not add a
     one-off file exclusion; move the file into an excluded directory or
     extract the policy. `runtime/**` remains a review item: new pure policy
     there should be lifted out, not used as a dump.
   - Treat a broad glob such as `app/src/main/java/**/runtime/**` as a review
     item. New pure policy code under an excluded directory should be audited
     for extraction or a narrower rule; do not widen exclusions to make the
     percentage pass.
   - After a merged PR changes the baseline, wait for the main-branch analysis (`list_branches` /
     quality gate on `main`) before opening a boundary-audit
     PR. Keep that audit separate from feature or migration changes.

5. Finish Git safely.
    - Re-read the final diff after all fixes. For a logic-only change, compare
      `git status --short`, `git diff --name-only`, and
      `git diff --cached --name-only`; stage named files only. Never use
     `git add .` or `git add -A` for a scoped change.
    - Before committing, run `git diff --cached --check` and inspect
      `git diff --cached`. Confirm the staged set contains only the requested
      `app/src` logic and corresponding tests when that is the declared scope;
      keep CI, README, docs, scripts, tools, generated, and temporary files out.
   - Use a Conventional Commit subject (`fix:`, `refactor:`, `test:`, etc.)
     that states the outcome. Keep related code, tests, and necessary handoff
     context together only when the user explicitly includes that context in
     the commit; unrelated changes stay out.
   - Do not commit if the required full suite is failing unless the user
     explicitly accepts that risk. Do not push, merge, or open a PR unless the
     user asks for it.
   - After a requested push, report the commit hash, branch, verification
     commands, and current GitHub check state. A pending check is not a pass.

## Tool habits

- In Codex, call `rtk` explicitly for compact output when useful; do not assume
  its shell hook is active.
- Use `apply_patch` for manual edits. Preserve UTF-8 without BOM and avoid
  shell/Python write tricks for source files.
- Keep raw logs, reports, credentials, scanner state, APKs, Frida artifacts,
  and temporary probes out of the repository unless intentionally promoted.
- When a check reports only a percentage or a generic failure, inspect the
  local test/coverage report and the SonarQube MCP result before proposing
  exclusions or small blind patches.
- For `git diff --check`, preserve and inspect the complete output and exit
  status. A CRLF conversion warning such as `warning: in the working copy of`
  is not the same as an added-line whitespace error. Treat only actionable
  added-line diagnostics (for example trailing whitespace, space before tab,
  or extra blank lines at EOF) as whitespace failures. Remove only the actual
  offending whitespace, then rerun the check; do not hide the warning or call
  a nonzero result clean without explaining its cause.

## Completion report

End with a concise, auditable record of:

- files and behavior changed;
- files intentionally excluded, including CI, README, docs, scripts, tools,
  generated files, temporary probes, and other sessions' work;
- the three noise categories from the handoff audit, with file evidence and
  the retain/remove decision;
- whether unfinished entry migration, proof cleanup, duplicate metadata, or an
  API registrar/adapter blocker remains;
- Modern and Legacy XML report directories and separate `tests`, `failed`, and
  `skipped` totals from the final reports;
- both APK paths, source/generated/APK YukiHook metadata and API declarations,
  local SHA-256 values, installed package path/version, and installed hash when
  available;
- tests/builds/Android CLI/device checks run and their result, with build,
  installation, and runtime evidence attributed separately;
- SonarQube MCP quality-gate / new-code measures, plus any exclusion changes;
- the selected commit path (PR, Sonar-only validation, or local-only review);
- commit hash and push/PR/check status, if those actions were requested;
- anything not run, any script/tool failure and its exact boundary, and why.

Never claim that a stale log, a successful compile, a single device script exit,
or an edited document alone proves the final migration or runtime behavior.
