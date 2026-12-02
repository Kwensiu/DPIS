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

8. Select validation by change risk.
   - For a test-only or isolated JVM behavior change, run the affected class/method and confirm from JUnit XML that the intended test executed.
   - For a shared runtime policy, cross-flavor route, or Modern/Legacy contract change, run affected tests in both flavors first:

   ```text
   ./gradlew.bat :app:testModernDebugUnitTest :app:testLegacyDebugUnitTest --tests <affected.test.class.or.method> --no-daemon
   ```

   - Run `:app:testAllDebugUnitTests` when preparing an actual commit (required by `AGENTS.md`), when a shared change's risk requires broad regression coverage, or when the user asks for complete validation. A focused result alone must never be described as a full-suite result.
   - If Gradle reports a missing class or zero matches, verify the actual package/class and XML method count; task completion is not proof the filter matched.

9. If a suite was run and fails, read actual XML reports. Extract failing class/method, expected/actual, and count; do not infer from truncated output. Locate each source by its current package and path.

10. Classify each focused or suite failure before editing. Read the assertion and production branch, then label it production regression, test-contract drift, migration path error, or shared-state pollution. Do not call a test stale before checking behavior.

11. For a production gate regression, make the smallest behavior fix. Preserve explicit `SYSTEM` and `COMPAT` contracts while changing only the intended route/fallback. If a source-smoke failure's production source is unchanged from baseline, report it as baseline/independent unless evidence ties it to this change.

12. For a policy/predicate change, alter only the target case. Add focused assertions for unchanged `OFF`/`null`/`unknown`/other cases and run both flavors when the policy is shared or flavor-routed.

13. If an edit anchor or command fails, stop and re-read current text/state before retrying. Do not continue blind replacements or widen the change to compensate.

14. After a supported fix, rerun the exact failed tests. If the change crosses Modern/Legacy, run both flavors; if full-suite validation is required by commit scope or user request, rerun it after the final fix. Read fresh XML for remaining failures. Never use stale results.

15. Use device validation only when the changed claim depends on Android runtime/UI behavior, or a requested fixed-workload comparison requires it. After a failed measured candidate, restore the known-good implementation and verify the final workspace/build/device as required. Device blockage is a separate unverified result; it does not invalidate unrelated JVM evidence.

16. Apply the smallest sufficient verification:

   | Change | Required evidence |
   | --- | --- |
   | Isolated JVM test/policy | affected test executes; inspect XML when execution/filter is ambiguous |
   | Shared route or flavor contract | focused Modern and Legacy tests; full suite for commit or requested complete validation |
   | Shared Java/Kotlin, dependency, R8, or flavor wiring | affected tests plus both flavor builds; release shrink path when signing is available and required by `AGENTS.md` |
   | Compose/UI behavior | relevant tests, Modern Debug build, and install/visual check on active device when available |
   | Runtime/device/performance claim | matching authorized-device evidence; unit tests do not substitute |

   Report only applicable checks. Before a commit, follow `AGENTS.md` even if a narrower risk row would otherwise suffice.

17. After replacement behavior is green, remove obsolete source-smoke checks/helpers only when the new behavior test covers the same product rule. Keep one minimal source anchor for wiring that cannot be called.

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

Confirm the rules applicable to this test/change, and report skipped risk tiers as not applicable:

- Every new or touched test names one product rule; callable rules use behavior tests, with at most one minimal source anchor for uncallable wiring.
- Asynchronous fixtures stop producers, clear sinks, await in-flight writers, then drain queues; preserve the pre-capture non-delivery assertion and include leaked events in its failure output.
- Post-migration paths/packages are resolved from current source, not guessed.
- Focused tests are confirmed from reports; compilation failure, assertion failure, and pass are distinct.
- Cross-flavor tests/builds, full-suite XML attribution, device verification, and final APK/device matching are checked only when required by the risk matrix or commit/user request.
- Route fixes preserve unaffected modes such as `SYSTEM`, `COMPAT`, `OFF`, `null`, and `unknown` as applicable.
- Report focused, full-suite, build, and device status separately; never describe a blocked/unrun tier as passed.
- Remove obsolete assertions/helpers only after replacement coverage passes.
