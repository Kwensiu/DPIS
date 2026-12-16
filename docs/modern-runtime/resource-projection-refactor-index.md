# Resource Projection Refactor Migration Index

Date: 2026-11-23
Status: active; phase 1 contract and ResourcesImpl consumption implemented
Plan: docs/superpowers/plans/2026-11-23-resource-projection-route-refactor.md

### 2026-11-25 duplicate resource effect audit

Static comparison with the pre-consolidation path found that Legacy still installs ResourcesImpl,
ResourcesManager, and ResourcesRead callbacks as three different lifecycle boundaries. The
regression risk was not duplicate installer registration; it was ResourcesReadFallback re-deriving a
target after ResourcesImpl had already written the same resource's stored mMetrics. The diagnostic
archive showed decision_miss_source_changed=452 and repeated 480/486 to 436 corrections.

The current fallback now short-circuits when ResourcesImpl.mMetrics is available for the same
resourceScope and matches the generation-settled target. It copies the authoritative stored fields
to the getter result and returns before the legacy resolver. This preserves window/unknown scope
gates and does not disable ResourcesRead globally. Device re-validation remains required.

### 2026-11-25 strict structure review checkpoint

A read-only review found that Task 3/4 cannot be declared complete yet. AppProcessDensityProjection
still owns configuration/metrics baseline and projection maps; ResourceProjectionRegistry still
performs Resources.mResourcesImpl reflection; and ResourceProjectionCoordinator still combines route
resolution, scope transition, settled publication, diagnostics, and stored Metrics dispatch. These
are recorded structural debts in the staged plan. ResourcesRead remains under its old
runtime/resources file until the registry/coordinator boundaries are repaired. No runtime or QQ
performance claim is made.

### Structural compliance note (2026-11-25)

The ownership and naming target is mandatory for touched resource projection code. The new resource
model and applier are the first boundary correction. Remaining aggregate resource/runtime classes
must be split or rewritten when their phase is reached; they are not target architecture merely
because the current build can still reference them. Any related violation that cannot finish in one
phase must be listed in the migration plan's deferred structural debt register with an owner and
deletion condition.

## 2026-11-25 Ownership migration boundary

ADR 0005 and the staged plan under
docs/superpowers/plans/2026-11-25-dpis-hook-resource-boundary-consolidation.md freeze the next
structural migration. The target ownership is
model/policy/state/projection/hooks/fallback/diagnostics, with YukiHook limited to entry,
registration, callback conversion, reflection, and handle lifecycle. ResourceSourceBaseline is
targeted as a physical source snapshot keyed by identity/package/generation; scope remains
episode/decision state, with current behavior retained conservatively until device evidence permits
the change. ResourcesRead remains a decision consumer with a bounded fallback until its deletion
gate passes.

This phase records boundaries only; it does not claim a runtime or QQ performance fix.

## Current Owners

| Current path                                                                                     | Current responsibility                                        | Target responsibility                                        |
|--------------------------------------------------------------------------------------------------|---------------------------------------------------------------|--------------------------------------------------------------|
| app/src/main/java/io/github/kwensiu/dpis/viewport/model/ResourceProjectionDecision.kt                   | target, source, scope and effect decision contract            | single decision object for projection ownership              |
| app/src/main/java/io/github/kwensiu/dpis/viewport/state/ResourceProjectionRegistry.kt                   | Resources/ResourcesImpl identity baseline and decision lookup | sole identity baseline owner                                 |
| app/src/main/java/io/github/kwensiu/dpis/viewport/state/ScopeEpisodeCoordinator.kt                      | DISPLAY/WINDOW/UNKNOWN episode state                          | sole scope episode owner                                     |
| app/src/main/java/io/github/kwensiu/dpis/viewport/runtime/ResourceProjectionCoordinator.kt              | route resolution and effect dispatch                          | consume model/policy decisions; keep side effects explicit   |
| app/src/main/java/io/github/kwensiu/dpis/viewport/platform/resources/manager/ResourcesManagerHooker.kt  | resource creation and configuration hook boundary             | reflection/dispatch only; consume ResourceProjectionDecision |
| app/src/main/java/io/github/kwensiu/dpis/viewport/platform/resources/impl/ResourcesImplHookInstaller.kt | ResourcesImpl update hook boundary                            | reflection/dispatch only; consume ResourceProjectionDecision |
| app/src/main/java/io/github/kwensiu/dpis/viewport/platform/resources/read/ResourcesReadHooker.kt        | getter hook boundary and read fallback                        | bounded observation/compatibility consumer                   |
| app/src/main/java/io/github/kwensiu/dpis/viewport/diagnostics/ViewportRuntimeAudit.kt                   | post-decision audit and counters                              | observe decisions and scope transitions                      |

## Generic Projection Contract

- COMPAT preserves the incoming Configuration density for every package and scope;
  ResourcesImpl.mMetrics carries the settled target density separately.
- SYSTEM/non-COMPAT routes continue writing their selected Configuration density.
- ResourceSourceBaseline stores Configuration and Metrics density separately; the latest
  implementation snapshots source Metrics from the same ResourcesImpl identity's stored mMetrics
  before update. The updateConfiguration Metrics argument is scratch, not a baseline source. A
  source is rejected when its dp extents exceed what the same identity's physical metrics can
  represent at either source density.
- The QQ private metrics_base_width runtime hook has been removed. Its calibration did not explain
  the crashes or abnormal scaling and is no longer part of viewport projection.

## Current Evidence

- QQ with all resource writes disabled: no self-termination, no scaling.
- QQ with resource writes enabled: GlobalDisplayMetricsManager.checkChangeOfSysDensity calls
  killProcess.
- QQ captures show mixed ResourcesImpl metrics densities and repeated WINDOW/DISPLAY scope changes.
- Closing ResourcesRead removes the high-frequency getter cost but leaves scaling incomplete.
- Closing metrics_base_width does not remove self-termination, so that calibration is not the root
  owner.

## Implementation Status

- ResourceProjectionDecision lives under viewport/model; ResourceProjectionRegistry and
  ScopeEpisodeCoordinator live under viewport/state; route/effect orchestration lives under
  viewport/runtime.
- ResourcesImpl.updateConfiguration now snapshots stored mMetrics and binds a pre-projection
  identity baseline, consumes a ResourceProjectionDecision for stored Metrics density/pixels, and
  uses pass-through when the baseline is missing or geometrically inconsistent.
- COMPAT preserves incoming Configuration density for every package; Metrics density follows the
  settled target. The QQ package branch and private metrics_base_width runtime installer were
  removed.
- Scope episodes are now weakly keyed by ResourcesImpl identity plus package/generation, so display
  and window resources in one process own independent episodes.
- Modern and Legacy ResourcesImpl adapters now share pre-bind and post-update Decision consumption;
  Legacy retains XposedBridge callback ownership and keeps its ResourcesManager create/key hooks
  disabled by the documented navigation-stability policy.
- ResourcesImpl advances DISPLAY/WINDOW/UNKNOWN episodes per identity; an unconfirmed cross-scope
  callback is skipped before viewport projection, while initial and confirmed transitions continue.
  JVM tests cover independent identities and stale transition rejection. An isolated
  stale-transition device rejection is still open.
- The first controlled scope capture was invalid because QQ was never relaunched after force-stop;
  it is excluded from behavior evidence.
- Round 4 valid capture started QQ explicitly and recorded 67 ResourcesImpl writes in the active
  window: 28 WINDOW and 39 DISPLAY. ResourcesManager and ResourcesRead remained disabled; no QQ
  process death or checkChangeOfSysDensity kill occurred. This validates the shadow path only, not
  the final write gate.
- ResourcesManager creation now binds only ResourcesKey source baselines before the configuration
  override and aliases that source to the returned Resources wrapper and underlying ResourcesImpl
  after creation. APIs without a ResourcesKey continue to fall back to the pre-projection
  updateConfiguration binding.
- ResourcesRead now has a transition path that looks up the last identity Decision through
  Resources/ResourcesImpl and can consume it without owner/marker/lane resolution; the old
  ResourcesMetricsRead path remains as fallback. Round 10 valid cold-start capture proved early
  misses become stable DISPLAY Decision hits after ResourcesImpl projection; no QQ death or
  checkChangeOfSysDensity was observed in the 01:54 window.

## Target Boundaries

- ResourceProjectionDecision is the only object allowed to decide Configuration density, stored
  Metrics density, and pixel ownership for an identity.
- ScopeEpisodeCoordinator is the only object allowed to advance DISPLAY/WINDOW/UNKNOWN episode
  state.
- ResourceProjectionRegistry is the only object allowed to establish an identity source baseline.
- Hook installers do reflection and dispatch; they do not independently resolve route ownership.
- QQ and WeChat evidence must not become package-specific branches in the shared projection engine.

## Final Verification Snapshot

- git diff --check passed.
- :app:testAllDebugUnitTests passed for Modern and Legacy; :app:assembleModernDebug and :app:
  assembleLegacyDebug passed from the latest source.
- Prior r1415 Modern/Legacy device captures showed Configuration source density 480 and target
  Metrics density 404 with DISPLAY/WINDOW writes and no QQ process death. Legacy getter probes
  progressed from initial misses to shared DISPLAY Decision hits for both getter paths.
- Final r1424 Modern/Legacy device recaptures verified the stored-mMetrics source baseline: Modern
  had 23 ResourcesImpl writes and Legacy had 15, both with Configuration 480 -> 480 and target
  Metrics 404; neither showed QQ process death. Modern createHooks=9/keyHooks=1; Legacy create/key
  hooks stayed intentionally disabled.
- The final Modern APK was restored after Legacy validation; isolation properties were restored to
  the QQ package.
- Dedicated stale cross-scope device rejection, rendered-scale screenshots, and quantitative
  performance evidence remain open; no performance claim is made.

## Validation Order

1. Pure decision and scope state JVM behavior.
2. Resource identity registry JVM behavior.
3. ResourcesManager and ResourcesImpl integration with reads disabled.
4. QQ cold start, first small window, resize, fullscreen restore, repeated transitions.
5. Re-enable ResourcesRead only after the write route is stable.
6. Legacy device validation after shared behavior is stable.

## 2026-11-23 Shared resource projection route refactor

Status: shared density contract and stored-mMetrics source baseline verified on r1424 for Modern and
Legacy. Plan: docs/superpowers/plans/2026-11-23-resource-projection-route-refactor.md.

Current contract: one ResourceProjectionDecision separates source Configuration density from stored
Metrics density and pixel ownership. The source baseline snapshots ResourcesImpl.mMetrics before the
framework update; the incoming DisplayMetrics argument is scratch only. COMPAT preserves the
incoming Configuration density for every package and scope; stored mMetrics receives the settled
target density. The post-update callback reapplies the same identity decision after the framework
replaces the stored Metrics object. Invalid or missing source baselines fail closed. The QQ-private
metrics_base_width runtime hook and package-specific density branch are removed.

Final r1424 device captures: Modern recorded 23 ResourcesImpl writes and Legacy recorded 15; both
showed Configuration 480 -> 480 with target Metrics 404 across DISPLAY/WINDOW and no QQ process
death. Modern hooks reported ResourcesManager createHooks=9/keyHooks=1; Legacy retained its
intentional create/key hook count of zero. Getter probes showed early misses followed by DISPLAY
Decision hits for the main resource identities; other identities without a recorded update decision
retain the fallback. The final source baseline was read from stored mMetrics, not the scratch
callback argument.

Full-screen visual comparison (r1424, QQ message-list page, 192.168.5.130:5555): the physical
baseline disabled ResourcesManager, ResourcesImpl, ResourcesRead, and the COMPAT Display-density
supplement. Its 1080x2376 screenshot shows fewer, larger rows; 119% shows more rows and smaller
content. The first visible conversation avatar is approximately 155-160 px at physical baseline and
128-132 px at relative_scale:119000, a 16-18% reduction. The official DPIS per-app editor then saved
QQ at 110%; cold start reported relative_scale:110000, projected 360dp -> 396dp and Metrics 480 ->
436dpi. At 110%, the same full-screen avatar is approximately 140-144 px. For the small-window
visual acceptance, physical and 110% captures now show the same QQ message-list page in the Oplus
mini window at the same visible bounds (about 261x464 px). The physical mini shows fewer
conversation rows; the 110% mini visibly fits additional rows, so the projection remains effective
in the mini window as well as fullscreen. Evidence files are under
.tmp/qq-channel-mini-physical-r1424.png and .tmp/qq-channel-mini-110-r1424.png. UIAutomator returned
“null root node” on this feed, so comparison uses screenshots, not accessibility hierarchy. A prior
DebugConfigBroadcastReceiver attempt did not change the next cold start from 119000; it is not a
successful write. The official app editor is the confirmed 110% write path.

The properties debug.dpis.viewport.disable_resources_manager_package,
debug.dpis.viewport.disable_resources_impl_package,
debug.dpis.viewport.disable_resources_read_package, and
debug.dpis.compat_display_density_off_package are disable lists/supplements; setting
com.tencent.mobileqq disables their QQ behavior. Earlier mini captures with those properties set and
the capture that had no user action are invalid runtime behavior evidence. A later live run used the
user-specified bottom-edge-to-upper-right gesture and the reverse bottom-edge drag, with all four
properties empty, QQ main PID 19468 alive, and target relative_scale:110000. Oplus reported
key_flexible_task_state=2, VisualBounds=Rect (759,144 - 1020,608), RealBounds=Rect (759,144 -
1839,2064), LaunchScale=0.24166666; the restore reported toFullScreen=true,
key_flexible_task_state=0 and LaunchScale=1.0. DPIS emitted WINDOW Metrics target 396x705dp/436dpi
then DISPLAY Configuration target 396x810dp/436dpi at mini entry; restore emitted WINDOW and DISPLAY
callbacks. Physical-vs-110% mini screenshots of the same QQ message-list page at the same visible
mini bounds show more rows at 110%, visually confirming mini projection.

The synchronized 110% Perfetto capture maps Oplus mini state to trace ts 149672059150134ns and
restore to 149678499150134ns using clock_snapshot. Oplus explicitly set QQ's mini FPS policy to 30
FPS and cleared it to 0.0 on fullscreen restore. Raw QQ actual FrameTimeline intervals: pre-mini
full median gap 16.60ms (1,947 frames); mini median 32.99ms (241 frames); post-restore median 9.78ms
(168 frames, only 3.318s captured). This strongly supports Oplus's 30 FPS mini cap as the reason the
mini itself looks less fluid and why restore feels smoother; it does not attribute that cap to DPIS.
Some long frame gaps also occur in fullscreen (pre max 1,019.88ms; post max 251.80ms), and the post
sample is short. During the longest mini gap, QQ's main thread was Running for most of the interval
while RenderThread slept; there was no meaningful uninterruptible or I/O wait, but the trace lacks
CPU sampling and exposes no long named QQ slice to identify that work. Thus the capture does not
prove the user-reported general startup stall root cause, and no DPIS code fix is justified by this
evidence. A synchronized Perfetto-before-launch trace captured the first 7.778s after QQ main PID
28373 started: first actual frame was at +2.048s; the longest gap was 2.9195s from +3.768s to
+6.688s. During that gap the QQ main thread was Running 2.710s and RenderThread was Sleeping 2.885s,
with no I/O wait or blocked function recorded. Short file_record slices mention fonts, DEX/APK, ICU,
and assets, but no named slice explains the whole gap and CPU sampling was not enabled. The 2s
screenshot still showed a loading skeleton and the 10s screenshot showed channel content, but the
latter is outside the trace window. This narrows startup jank to QQ main-thread work during loading
without identifying the exact function or excluding a DPIS contribution. The same gap also contained
diagnostic/system screencap activity (243.2ms CPU), kswapd0 activity (501.2ms CPU), and
system/vendor RGB waits; none has a verified causal dependency on QQ main. Therefore this is not a
clean standalone startup benchmark and does not justify a DPIS code change. A clean capture without
periodic screenshots, with CPU frequency and memory-reclaim sources enabled, is required to separate
QQ startup work from measurement/system contention. The separate 20s frame window and a longer
controlled post-restore frame sample remain open; a second startup capture attempt stopped before
force-stop because the device went offline. The app was force-stopped and relaunched after restoring
all four properties; all read back empty, and QQ again loaded relative_scale:110000. Source review
of the current shared Metrics route confirms the historical font_off bug is no longer the
unconditional path: ResourcesMetricsRead only enters font-only when viewportHandlingEnabled is
false, or when a generation has no settled target and the callback scope is UNKNOWN; otherwise it
either applies the settled identity-linked target or continues into the local viewport resolver. The
remaining unverified risk is an identity/generation miss that produces no_settled_target and then
skips viewport Metrics projection. That condition requires a device capture of ResourcesRead
decision hit/miss plus identity/generation evidence; the existing visual 110% mini/full screenshots
prove the tested path works, but do not prove every Resources identity or cold-start callback works.
The existing Legacy ResourcesManager create/key hook policy remains disabled because its
per-activity configuration replay can perturb navigation; Legacy uses its XposedBridge ResourcesImpl
and getter adapters instead.

## 2026-11-23 Identity-first Resources Metrics decision

The Resources.getDisplayMetrics hook previously returned when a process-wide cached density matched,
before looking up the current Resources identity. That is not a scope-safe shortcut: WINDOW and
DISPLAY can share 436dpi while having different pixel geometry. The shortcut is removed; a bound
ResourceProjectionDecision is now applied first. Its Metrics application compares fields and writes
only changed values, preserving idempotent reads without bypassing identity or generation.

ResourceProjectionDecisionTest.windowMetricsApplyTheirOwnPixelGeometryWhenDensityAlreadyMatches
passes in the Modern Debug unit-test task. Both Modern and Legacy Debug assemblies passed. The
remaining Display API density shortcut is separate: its COMPAT consumer reads the generation-bound
DISPLAY density and changes density/scaledDensity only, retaining callback pixel geometry.

The r1424 screenshot pair still verifies one successful small-window path only. Cold launch to first
mini-window and resize while already mini remain required because the behavior is path-dependent.
Post-build adb devices was empty and adb connect 192.168.5.130:5555 timed out (10060), so neither
APK could be installed and those runtime paths remain unverified.

## 2026-11-24 Projection decision scope invalidation

A read-only review of the shared ResourceProjectionDecision fast path found that its cached decision
was keyed by ResourcesImpl identity, package, and generation, but not invalidated when
ScopeEpisodeCoordinator refused an unconfirmed DISPLAY/WINDOW transition. The engine now invalidates
that identity's decision whenever an accepted scope changes or a requested transition is refused;
the callback still fails closed and returns before projecting a rejected scope. The next Resources
getter therefore falls back to its existing scope-aware resolver rather than consuming the stale
decision. A focused registry test covers DISPLAY decision -> refused WINDOW transition -> no cached
decision.

The same review found the APPLIED audit input signature was constructed after writing target
Metrics, which made the input appear to equal the target. The source values are now captured before
mutation and used for the audit input field. The package-level rejected-density memo remains: it
only short-circuits when this identity still has no baseline, and when a baseline exists execution
proceeds to the immutable-baseline projection path. This change does not suppress an authorized
441->436 correction.

The focused
`:app:testModernDebugUnitTest --tests io.github.kwensiu.dpis.viewport.runtime.ResourceProjectionDecisionTest`
passed. Both Debug flavors built before these two final edits; a post-edit dual-flavor build and
device validation are pending. The authorized device `192.168.5.130:5555` still timed out with
`10060` during this round, so cold-mini, mini resize, restore, and a marker-backed Perfetto capture
are not verified for this revision.
