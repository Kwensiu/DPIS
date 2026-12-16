---
name: dpis-precommit-review
description: This skill reviews DPIS changes before commit, merge, or pull request and validates scope, migrations, tests, Android evidence, metadata, documentation, SonarQube results, and Git hygiene.
---

# DPIS Pre-Commit Review

Use this skill for a DPIS change being prepared for commit, merge, or PR, or when the user requests a pre-commit review. It orchestrates scope, project rules, risk-matched validation, and Git hygiene; `dpis-test-semantics` owns detailed test design and failure diagnosis. Read `AGENTS.md`, `CONTEXT.md`, and applicable runtime/localization playbooks first. The default path is local review only; push, PR, and cloud Sonar actions require an explicit user request.

## Validation path

Local review is the default and requires no commit-path choice. Complete the applicable review and report any cloud checks not run.

Only when the user requests a PR or Sonar-only validation, use the corresponding path:

- **Pull request**: push the requested branch and create/update a PR only when asked. PR workflows provide authoritative PR checks and Sonar analysis.
- **Sonar-only**: requires an explicit request to commit/push, then run `gh workflow run sonarqube.yml --ref <current-branch>` and inspect the completed branch analysis through SonarQube MCP.

Neither path grants permission to push `main`, merge, or perform another unrequested GitHub action. Cloud Sonar cannot analyze uncommitted local files; if no cloud path is requested, finish locally and report that cloud Sonar was not run.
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
     machines into focused classes under `app/src/main/java/io/github/kwensiu/dpis/`.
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
  `app/src/modern/java/io/github/kwensiu/dpis/entry/` or
  `app/src/legacy/java/io/github/kwensiu/dpis/entry/`, delete or isolate them from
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
  `app/src/main/java/io/github/kwensiu/dpis/runtime`,
  `app/src/main/java/io/github/kwensiu/dpis/hooks`,
  `app/src/main/java/io/github/kwensiu/dpis/diagnostics`,
  `app/src/legacy/java/io/github/kwensiu/dpis`, and
  `app/src/modern/java/io/github/kwensiu/dpis`. Report every file at or above 1000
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

3. Validate at the smallest useful level, then apply gates matching the change and requested path.
   - `dpis-test-semantics` owns test behavior rules, fixture isolation, focused-test execution, XML interpretation, and changed-vs-baseline failure classification. Do not duplicate that procedure here.
   - Run narrow checks while iterating. Before an actual commit, `AGENTS.md` requires `:app:testAllDebugUnitTests`; run it after the final edit and report its result. A local review with no commit request does not require the full suite unless the change risk or user request does.
   - For coverage/Sonar changes, also run `:app:jacocoModernDebugUnitTestReport`; it creates local XML and does not itself run cloud Sonar.
   - Build both debug flavors for shared runtime, flavor, dependency, R8, or hook changes. For entry/manifest changes inspect generated metadata and final APK.
   - For Compose changes, run relevant UI/source checks and build the Modern debug APK. Install and validate the affected flow on an active authorized device when available. Never use `monkey`; launch explicitly.
   - Device/install/runtime checks are required for claims or changes that depend on them. Record unavailable checks as unverified without blocking an unrelated local static review.
   - Android CLI supplemental checks are optional diagnostics, not project gates. Run only when relevant and available.

3a. When a validation run executes both Modern and Legacy unit tests, count its final XML reports from disk.
   - Use the actual flavor report directories and sum root `tests`, `failures`, and `skipped` attributes without double-counting nested suites.
   - Report totals with the run that produced them; do not require APK hashes or XML parsing for changes that did not build/test those flavors.

- If the report layout differs, inspect one XML root and adapt the parser;
  do not silently fall back to stale totals. Report Modern and Legacy on
  separate lines and state the report directory used.

3b. Attribute build, APK, installation, and device evidence separately.

- Separate targeted tests, full-suite status, Modern/Legacy builds, APK existence/hash, installation, and runtime behavior in the report. A successful build does not imply device validation.
- Only run device/install checks when the change or requested claim depends on Android runtime/UI behavior. Otherwise mark device validation `not applicable`.
- For a required device check, use only authorized `192.168.5.*` devices in `device` state; do not silently substitute another device. Use the project Gradle install task for the intended flavor. If unavailable, report device validation incomplete.
- After installing, verify the final package with `dumpsys package` and `pm path`; record serial, flavor/order, version, package path, and device hash when available. A failed install is not a successful build/hash check.
- A device script that exits nonzero, times out, or captures only a partial sample is not a successful runtime result; report what it observed and what remains unknown.


4. Cloud Sonar review is conditional on a requested and completed cloud analysis.
   - Project key: `Kwensiu_DPIS`. MCP reads an uploaded analysis; it does not run the scanner.
   - On a PR, discover the Sonar PR key and use `pullRequest`. Off a PR, use the branch name with `branch`. Never set both or pass a branch name as `pullRequest`.
   - Distinguish `sonar.exclusions` from `sonar.coverage.exclusions`. Keep deterministic domain logic measurable; do not add one-off exclusions after a gate failure. Decide coverage ownership before creating a file, following `AGENTS.md`.
   - Inspect quality gate and new-code issues/measures when analysis is available. If cloud analysis was not requested or has not completed, state that; do not query stale results as current evidence.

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

Summarize only the requested review path and applicable evidence:

- reviewed diff boundary, included/excluded files, and merge-blocking findings;
- tests/builds actually run with exit codes; for a real commit, include the required full unit-suite result;
- Modern/Legacy, metadata/APK, installation, device, or runtime evidence only when applicable, reported separately;
- Sonar results only for a requested, completed cloud analysis; otherwise state it was not run;
- requested commit/push/PR state and checks, if any;
- anything not run, tool failure, and its exact boundary.

Never present a stale log, successful compile, single device-script exit, or edited document as proof of migration/runtime behavior. An unavailable device is not a device pass.
