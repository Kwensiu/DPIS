---
name: dpis-test-semantics
description: Reviews, writes, and diagnoses DPIS tests so they pin callable product rules, isolate asynchronous state, locate post-migration real paths, classify focused and full-suite failures, and report Modern/Legacy focused, build, and device results separately when adding, reviewing, cleaning, or validating DPIS tests.
whenToUse: Use when adding, reviewing, cleaning, or validating DPIS unit tests or fixtures; when a DPIS focused or full-suite test fails after a migration or shared-state change; when a Modern/Legacy route or policy change needs focused, full-suite, build and device validation; or when deciding whether a source-smoke assertion is a real product rule.
---

# DPIS test semantics

Each test must name the product rule it pins, in one sentence. Prefer a callable behavior test whose
result would remain correct after an implementation rename or rewrite. Delete or rewrite a test that
fails only because a line, method name, literal, file spelling, or other implementation detail
changed. Do not add a test that has no product rule.

Call the behavior when it can be called. A source read is allowed only when the contract is wiring
that cannot be called, and only for that contract. One wiring contract keeps one minimal anchor that
cannot be called. A set of method names, local variables, or string literals is still a source pin.
A comment does not change that.

## Steps

1. State the rule before editing each new or touched test. Write one sentence describing the
   externally meaningful behavior, including the relevant precondition and observable result. If no
   such sentence is possible, remove the test or replace it with a behavior test; do not preserve a
   meaningless assertion for coverage or line count.

2. Locate the behavior and its callers with the repository's code-navigation tools. If the
   repository has a `.codegraph/` index, use `mcp__codegraph__codegraph_explore` with the absolute
   `projectPath` and a query containing the test class, production symbol, or behavior. Otherwise
   use the repository's normal search. Read source text only to understand wiring that cannot be
   exercised through a callable API.

3. For source-based checks, prove that the contract cannot be called, keep one minimal wiring
   anchor, and explain the reason in the test or review. Do not add more source-text checks to make
   a line-pin suite green. When replacing or removing an existing rule test, use this order:
    1. Identify the product rule the test names.
    2. Add an equivalent callable behavior test, or document why the rule cannot be called and keep
       one minimal wiring anchor.
    3. Run the replacement test successfully.
    4. Only then remove or reduce the old source-based assertions.

4. When a test uses asynchronous producers, transport writers, a bridge queue, or a mutable sink,
   treat the fixture as shared process state. Isolate it both before the test and during teardown in
   this order:
    1. Stop or cancel every producer that can emit the event.
    2. Clear the test sink and its collected lines.
    3. Wait for transport work already in flight, including writer callbacks that can still publish
       an event.
    4. Drain or flush the bridge queue only after the preceding work has stopped and settled.
    5. Install the test sink or enable capture only after the fixture is clean; during teardown
       restore the neutral sink and capture state after the queue has been drained according to the
       existing fixture contract.

   Use the existing fixture controls and names; do not invent production synchronization solely to
   make a test deterministic. This ordering is required because an asynchronous bridge may read the
   current sink at delivery time, so an old queued event can otherwise be delivered to the next
   test's new sink.

5. Preserve the product assertion that events are not delivered before capture is enabled. When that
   assertion fails, include the received event or bridge-line contents in the failure message so the
   leaked value and its timing can be diagnosed. Do not weaken the assertion, ignore a failure by
   rerunning it, or make the test pass by changing production delivery semantics without evidence
   that production behavior is wrong.

6. Resolve every post-migration path before reading or editing. Do not trust a guessed directory,
   extension, or old package name from a report or an earlier branch. Use `glob`/search to find the
   real test and production files, then read each file's `package` declaration to get the actual
   package, and confirm the class name before editing. When a migration renamed owners (for example
   `FieldLookupCache`, `ResourcesConfigurationReadReuse`, `VirtualDisplayState`), fix the minimal
   necessary `import`/API reference to the real new package instead of copying the old one.

7. Confirm a focused run actually executed the tests. A failure during test-source or production
   compilation is a compile failure, not an assertion result; a run that never reached test
   execution cannot prove the fix. Read the JUnit XML under `app/build/test-results` for the run to
   confirm the test count and that the specific methods ran. Distinguish compile failure, assertion
   failure, and pass, and never report a config-phase or static-check success as a test pass.

8. For a cross-flavor routing or policy change, validate in two phases. First run the affected tests
   for both Modern and Legacy using the repository's existing Gradle test task and affected test
   class or method, for example:

   ```text
   ./gradlew.bat :app:testModernDebugUnitTest :app:testLegacyDebugUnitTest --tests <affected.test.class.or.method> --no-daemon
   ```

   Then run the complete Debug unit suite before treating the change as validated:

   ```text
   ./gradlew.bat :app:testAllDebugUnitTests --no-daemon
   ```

   If Gradle reports the test class is not found or zero tests matched, verify the test's real
   package and class name and confirm from the report that the methods ran; a completed task is not
   proof the filter matched. A focused pass is only evidence for those tests. The complete suite's
   final exit code is authoritative for the full-suite result, and a nonzero exit code must be
   reported even when every focused route test passes.

9. If the complete suite fails, read the generated XML test reports under `app/build/test-results`
   (including the Modern and Legacy reports). Extract from the actual `test-results` directory each
   failing class, method, `expected`/`actual`, and the failure count. Do not infer the failure list
   from truncated Gradle output. Locate each reported test by its real path and filename per step 6.

10. Classify each focused and full-suite failure against the change before editing. Read the failing
    assertion and the relevant production branch or wiring, then say which category it is:
- **production behavior regression**: the production gate or branch really changed the observable
  behavior;
- **test-contract drift**: the test still asserts a pre-migration owner, package, or API that no
  longer exists;
- **migration path error**: wrong file path, filename, or import;
- **shared-state pollution**: an earlier test leaked process state into this one.

Do not label a test "wrong" before reading its assertion and the production branch, and do not label
a production regression as a stale test. Check the real package/path, teardown, and shared-state
cleanup when failures cluster around resource state.

11. For a production gate regression, make the minimal behavior fix. For example, restore a
    system-owned or window-scoped compatibility branch that the change over-narrowed, without
    changing target mathematics or unrelated paths. Then rerun only the corresponding focused cases
    first. For a route regression, reproduce the failing behavior in the affected Modern and Legacy
    tests, inspect the route's evidence and owner selection, and preserve explicit `SYSTEM` and
    `COMPAT` contracts while fixing only the changed `AUTO` or fallback behavior. For a source-smoke
    failure whose source file has no diff from the relevant baseline, label it as a baseline or
    independent issue and do not modify unrelated production code to make the current change appear
    green.

12. For a policy or predicate change, express the minimal condition that changes only the target
    case. Do not substitute an expression such as `normalize(mode) != OFF` that silently changes
    `null`, `unknown`, `OFF`, or other modes when only `COMPAT` should change. Add a focused
    contract assertion that locks the unchanged cases (`OFF`/`null`/`unknown`/other modes) as well
    as the changed case, and run the Modern and Legacy focused tests for it.

13. When a batch edit reports `old_string was not found`, or a script or quoted command fails to
    parse, stop and re-read the actual current text (or fix the quoting) before editing again. Use
    `grep`/`read`/`glob` to find the real anchor, then make one precise edit. Do not keep applying
    blind replacements or widen the change to compensate for a missed match.

14. After a supported fix, rerun the exact failed tests in both flavors, then rerun
    `./gradlew.bat :app:testAllDebugUnitTests --no-daemon`. Read XML again if it remains nonzero and
    update the attribution from the latest reports. If a focused regression shows a production
    optimization (for example an unverified lock-free snapshot) changed source/generation behavior,
    revert that optimization, rerun a clean complete suite, and report the final pass/fail counts
    and the invariants that still need fixing. Do not claim the full suite passes from an earlier
    focused result or a stale report.

15. Validate on the device and revert a failed candidate. If a candidate passes focused and
    functional checks but the fixed-workload device measurement does not improve (or worsens),
    revert the production change, rebuild both flavors, reinstall the device, and rerun the
    final-version focused tests so the final workspace, built APK, and installed device all match
    the reverted code. Do not keep an unverified candidate or report a single A/B run as a fix.
    Never use unit tests as a substitute for device conclusions.

16. Run the relevant verification. For the complete DPIS unit-test and build check, run exactly:

    ```text
    ./gradlew.bat :app:testAllDebugUnitTests :app:assembleModernDebug :app:assembleLegacyDebug --no-daemon --no-configuration-cache
    ```

    For a narrower check, use the repository's existing Gradle test task and the affected test class
    or method, then run the complete command above before reporting the change as verified. Record
    the exact test/build result, including failures, errors, and skipped tests. If a command cannot
    run (for example the device is unreachable), report that limitation as its own status instead of
    claiming success. The final statement must report focused source-gate status,
    complete-unit-suite exit code, dual-flavor build/assemble status, and device verification status
    separately.

17. After the behavioral replacement is green, promptly remove obsolete source smoke checks,
    duplicate assertions, stale helpers, and tests that no longer exercise a distinct product rule.
    Keep the remaining test small and readable; optimize the fixture setup when that removes real
    shared-state risk, but do not collapse separate rules into an assertion whose purpose is
    unclear.

## Pitfalls

- Flushing the bridge before stopping producers is not isolation: a producer or transport writer can
  enqueue an event immediately afterward.
- Stopping producers and flushing the bridge is still incomplete when a transport writer is already
  in flight. Wait for that work to settle before draining the bridge.
- A bridge that reads the sink when it dispatches can route an old event into a newly installed
  sink. Clean the sink and queue around the test boundary; do not assume the sink that existed when
  the event was created is used at delivery.
- A non-empty `bridgeLines` collection before capture is enabled is evidence of fixture
  contamination until the event path proves otherwise. Keep the pre-capture non-delivery assertion
  and show the received lines in its failure output.
- Do not fix cross-test contamination by allowing pre-capture delivery, widening expected output,
  adding retries, or repeatedly rerunning a flaky test.
- Do not change production event delivery merely to hide test pollution. First establish the queue,
  sink, producer, and in-flight-writer ordering; change production semantics only when independent
  product evidence shows they are wrong.
- A passing source-smoke test does not prove a product rule. Replace it with a callable behavior
  test before deleting it, unless the rule is genuinely uncallable and has one documented wiring
  anchor.
- Avoid meaningless assertions such as checking that a method name, literal, local variable, or file
  spelling exists when no user-visible or contract-level behavior depends on it.
- Do not leave old tests and helpers behind after a semantic replacement. Redundant tests increase
  maintenance cost and can preserve the implementation coupling that caused the failure.
- Do not treat a Modern/Legacy focused pass as a full validation result. Read XML reports for the
  complete suite, separate changed-file regressions from unchanged-file baseline failures, and
  report the final complete-suite exit code.
- Do not repair a guessed or stale test path. Use the exact class and method from the XML report,
  then locate the real source file with repository search before reading or editing it.
- Do not copy a failed quoted command or PowerShell expression verbatim; a Markdown-backtick or
  quoting failure is a script error, so fix the string and re-read before rerunning.
- Do not keep applying a batch of edits after one `old_string` misses; re-read each file's current
  text first.
- Do not change a policy predicate with an expression that also alters `OFF`/`null`/`unknown`
  behavior when only one mode should change.
- Do not report "tests pass" while the device is blocked or while the final APK differs from the
  verified build; device and final-version status are their own lines.

## Verification

Confirm all of the following before reporting completion:

- Every new or touched test has a one-sentence product rule.
- Callable behavior covers each rule that can be exercised; source inspection is limited to one
  necessary wiring anchor per uncallable contract.
- Asynchronous fixtures stop producers, clear the sink, wait for in-flight transport writers, and
  then drain the bridge before both the next test and fixture teardown complete.
- The pre-capture non-delivery assertion remains, and its failure message includes the events or
  bridge lines received.
- Post-migration test and production classes were located by `glob`/search and their `package`
  declarations read, not guessed.
- Each focused run was confirmed to have executed (JUnit XML shows the methods and counts); compile
  failure, assertion failure, and pass are reported distinctly.
- For a cross-flavor route or policy change, affected Modern and Legacy tests were run before the
  complete Debug suite, and a "class not found" result was checked against the real package before
  being trusted.
- Every complete-suite failure was taken from XML reports with its exact test name, `expected`/
  `actual`, and count, and classified as production regression, test-contract drift, migration path
  error, or state pollution.
- Route-caused resource regressions were fixed without weakening explicit `SYSTEM` or `COMPAT`
  behavior; unchanged-source failures were identified as baseline or independent issues.
- A policy change alters only the intended mode; unchanged `OFF`/`null`/`unknown`/other behavior has
  an explicit focused assertion and both flavors pass.
- Any reverted optimization or candidate has final workspace, built APK, and installed device all
  matching the reverted code, with the final-version focused tests rerun.
- The final complete-unit-suite exit code, dual-flavor build/assemble status, and device
  verification status are each reported separately, and no focused pass or device blockage is
  described as a full or device pass.
- Obsolete, duplicate, and meaningless assertions or helpers were removed after replacement coverage
  passed.
- The affected validation was actually run, the complete DPIS unit-test/build command was run when
  reporting the change as verified, and the result states test counts plus any failures, errors,
  skips, or inability to run.
