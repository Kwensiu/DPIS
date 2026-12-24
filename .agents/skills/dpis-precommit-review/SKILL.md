---
name: dpis-precommit-review
description: Pre-commit, merge, and PR review for DPIS changes covering scope, migrations, tests, Android/APK evidence, SonarQube, and Git hygiene.
---

# DPIS Pre-Commit Review

Review DPIS changes before commit, merge, or PR. Coordinate with `dpis-test-semantics` for test design and failure diagnosis. Read `AGENTS.md`, `CONTEXT.md`, and relevant `docs/` playbooks first. Default to local review only; push, PR, and cloud Sonar actions require explicit user requests.

## Validation Paths

- **Local (default)**: Run local review and report any unrun cloud checks. Do not push, merge, or open a PR unless asked.
- **PR**: Push the requested branch and create/update a PR only when asked; rely on PR workflows for authoritative checks and Sonar analysis.
- **Sonar-only**: Only when commit/push is explicitly requested, run `gh workflow run sonarqube.yml --ref <current-branch>` and check results via SonarQube MCP (`Kwensiu_DPIS`, using `pullRequest` on a PR or `branch` off a PR, never both). Cloud Sonar cannot scan uncommitted local files.

## Review Order

1. **Change Boundary & Diff Slicing**
   - Check `git status --short`, `git diff --stat`, `git diff --check`, `git diff HEAD`, and branch/merge-base when relevant. Never absorb or reset unrelated work.
   - Use `semble` before `rg` (use `rg` for exact literal sweeps; if `.codegraph/` exists, use CodeGraph before grep/read without running `codegraph init`), and filter large outputs cleanly.
   - For large diffs (feature migrations, Activity extractions), split by ownership (Compose dialog state, feature Activity session, process/quirk adapters, tests/smoke anchors, `MainActivity` wiring). Verify behavior, state ownership, and all old call sites per slice; run parallel read-only slice reviewers only when independent or requested, and report only merge-blocking issues.

2. **Project, Hook & Migration Rules**
   - Enforce `AGENTS.md`, `CONTEXT.md`, package/file ownership, Kotlin/Java boundaries, Compose state ownership, UTF-8 without BOM, and source-smoke anchors.
   - Migrate materially modified Java classes in Kotlin/Compose ownership to Kotlin in the same change unless blocked by reflection, JNI, flavor Xposed entrypoints, external JVM signatures, or excessive scope (document the reason).
   - Keep `MainActivity.kt` slim (app shell and event wiring only); extract feature state machines and coordinators under `app/src/main/java/io/github/kwensiu/dpis/`.
   - For hooks, trace and preserve `entry -> guard -> dependency -> install -> callback -> package resolution -> mutation -> visible effect`. For UI changes, verify the active rendering layer and flavor/device path.
   - **Entry metadata & APKs**: Do not treat intermediate `RuntimeCoordinator`/registrar/compile-only proofs as production routing. Check both source (`xposed_init`, `java_init.list`, `module.prop`, `scope.list`) and generated/APK entries (`app/build/generated/` and final APK ZIP contents). Remove or isolate unverified Modern/Legacy YukiHook proof entry classes under `app/src/modern/java/io/github/kwensiu/dpis/entry/` or `app/src/legacy/java/io/github/kwensiu/dpis/entry/`; never duplicate generated entry names or enable empty metadata.
   - **Handoff, noise & residue**: Keep handoff updates strictly factual and scoped. Separate temporary probes, unrelated code, and non-rule tests/comments; exclude non-logic files (`CI`, `README.md`, `docs/`, `scripts/`, `tools/`, generated/temp artifacts) from logic-only commits unless requested. Audit old symbol residue, count lines in touched roots (`runtime`, `hooks`, `diagnostics`, `legacy`, `modern`) and flag files `>= 1000` lines, and sync active docs with verified evidence.

3. **Validation & Evidence Attribution**
   - Follow `dpis-test-semantics` for targeted tests, fixtures, and failure triage. Run `:app:testAllDebugUnitTests` after final edits before committing.
   - For coverage or Sonar changes, enable Kover with `-PenableKover=true`, run `:app:testModernDebugUnitTest :app:testLegacyDebugUnitTest :app:koverVerifyModernDebug :app:koverVerifyLegacyDebug`, and generate the relevant XML/HTML reports. Do not use filtered test runs as coverage-gate evidence.
   - Build both Debug flavors for shared runtime, flavor, dependency, R8, or hook changes; build Modern Debug and inspect the affected flow on an authorized `192.168.5.*` device (explicit launch only, never `monkey`) for Compose/UI changes.
   - Count Modern and Legacy unit test totals from their final XML reports (`tests`, `failures`, `skipped` without double-counting) and report them separately with the report path.
   - Report build, APK hash, install (`dumpsys package` / `pm path`), and runtime results separately; mark unrun/unavailable device checks as unverified or not applicable.

4. **Git & Output Hygiene**
   - Re-read the final diff, include only named files in the repository's selective commit workflow, and check the selected commit content for whitespace errors (distinguish actionable added whitespace from CRLF warnings).
   - Use Conventional Commits (`fix:`, `refactor:`, `test:`, etc.). Do not commit with a failing required full suite unless explicitly accepted. Keep logs, APKs, and temp artifacts out of Git.

## External Review Triage

Follow the root `AGENTS.md` section **Code Review Triage & Post-Fix Retrospective** for the authoritative Won't Fix criteria, mandatory root-cause/sibling-path sweep, and rule-consolidation policy. For each external finding, record a disposition (actionable, not applicable, or unresolved) with concise evidence from the current call chain, contract, affected version/flavor, or runtime observation. Keep unresolved findings explicit; do not turn missing evidence into a Won't Fix decision.

Operationalize the root policy during review: inspect the actual owner and cleanup path for lifecycle findings, verify compatibility behavior on the affected route before preserving a branch, and add a behavior-level regression test for confirmed defects when feasible. Avoid restating the root criteria here; update the root policy if its general requirements need to change.

## Post-Fix Retrospective

After fixing a confirmed review finding or non-trivial bug, apply the root `AGENTS.md` retrospective policy. When the root cause yields a reusable lesson, update the appropriate rule source in the same PR; otherwise state briefly in the review result why no durable rule was warranted. Merge overlapping guidance rather than maintaining duplicate rules in this skill.

## Report Format

Keep output concise and include only what applies to the current run: diff scope and blockers; commands/tests run with exit codes and Modern/Legacy XML totals; separate build/APK/install/device/runtime evidence; Sonar status (or not run); commit/push/PR state; unrun checks or tool limits; external finding dispositions with brief evidence; and whether/where a durable rule was added under the root retrospective policy (or why not). Never treat compilation, stale logs, or doc edits alone as runtime proof.