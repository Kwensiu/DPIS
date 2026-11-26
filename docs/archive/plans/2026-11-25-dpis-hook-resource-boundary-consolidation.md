# DPIS Hook and Resource Boundary Consolidation (Superseded)

> Superseded on 2026-11-26 by `docs/archive/plans/2026-11-26-yukihook-migration-cleanup.md`. This
> historical plan records the boundary decisions and deferred-debt register; its older implementation
> status is not the current source-of-truth.

> For agentic workers: execute this plan task by task with review checkpoints. Each task is an
> atomic commit candidate; do not merge phases until its stop condition passes.

**Goal:** 将 DPIS 的 YukiHook 入口、运行时规划、资源投影和 Android 平台写入边界收敛为有限、可回滚且不会继续膨胀的目标结构，同时保持现有
Modern/Legacy 路由语义。

**Architecture:** YukiHook 只负责框架入口、注册、回调和 handle 生命周期。DPIS 保留 route
ownership、generation、scope、资源投影、字体语义和诊断。共享入口位于 `runtime/entry`，Modern/Legacy 仅保留薄
flavor 入口；资源 baseline 目标上与 scope 解耦，ResourcesRead 旧 resolver 以删除为目标但必须先满足明确证据条件。

**Tech Stack:** Kotlin, Android Gradle Plugin, KSP, YukiHook 1.x, libxposed API 101/102, Xposed 82,
JUnit4, CodeGraph, Android device validation.

---

## Frozen Rules

- 本计划覆盖完整目标架构，但分阶段落地；不进行一次性全仓库重命名。
- `DpisYukiModule` 不创建。公共 YukiHook 实现使用 `HookEntry`；flavor 入口使用 `ModernHookEntry` 和
  `LegacyHookEntry`。只有真实框架转换文件才使用 `Yuki` 或 `Adapter`。
- 从 `com/dpis/module` 开始，正常逻辑路径最多两层职责目录：`resources/projection`、`viewport/policy`、
  `runtime/entry`。不新增 `runtime/resources/projection/decision` 这类逐词嵌套。
- `model` 只放值对象，`policy` 只做纯规则，`state` 只保存状态，`projection` 负责投影协调，`hooks`
  负责目标查找和回调注册，`fallback` 负责过渡兼容，`diagnostics` 只观察。
- 共享语义层不得引用 YukiHook、libxposed、Xposed 82、`PackageParam`、`XposedInterface.Chain` 或
  `XC_MethodHook`。
- 旧 `ModuleMain` / `LegacyModuleHook` 可以作为代码回滚点暂时保留，但任何 APK 不得同时拥有两个生产入口；最终删除旧
  metadata 和旧注册路径。
- 资源创建期写入、stored `ResourcesImpl.mMetrics`、Configuration/Metrics
  密度分离、identity/generation/scope 语义、COMPAT fallback 和诊断事件必须保持不变。
- 不以结构迁移宣称 QQ 卡顿修复；QQ 自身 RGB/GC/主线程证据与结构迁移分开。

## Strict Compliance Rule

The target structure is normative, not advisory. When a touched class, package, or name violates the
frozen ownership, naming, directory-depth, or dependency-direction rules, the same migration must
rename, move, split, or rewrite it. A build-compatible forwarding alias, duplicate implementation,
or extra temporary directory does not satisfy the rule.

If a directly related structural violation is too large to finish in the current phase, keep the
phase behaviorally safe but record it in the independent register below before stopping. Each
register item must name the violating file/symbol, the rule, the intended owner/path, the reason it
is deferred, the next phase that owns it, and the deletion/merge condition. A deferred item is a
known structural debt, not part of the target architecture and not a completion claim.

### Deferred Structural Debt Register

| Item                                                                                                                                                  | Rule violated                                                                                                                                                         | Target correction                                                                                                                                                                                                                                                                                                                                                                                                              | Deferred until                                                                        | Exit condition                                                                                                                              |
|-------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------|
| Existing aggregate runtime classes not yet split                                                                                                      | one owner per behavior; no mixed Engine/Installer responsibilities                                                                                                    | split by model/policy/state/projection/hooks/fallback                                                                                                                                                                                                                                                                                                                                                                          | the phase that owns the class                                                         | old aggregate file deleted, no alias remains                                                                                                |
| ResourceSourceBaseline still includes scope, and ResourceProjectionState and Registry retain different baseline records                               | baseline source values must be separate from episode/binding scope, with a single compatible source owner                                                             | AppProcess maps have moved to ResourceProjectionState, and binding scope has moved from ResourceSourceBaseline to Registry.Entry.boundScope; true record unification is not behavior-preserving: equals-based nullable scope keys/partial projection inputs/targetSpec and replacement history differ from paired-valid, first-bound weak identity records; retain both contracts until those semantics are explicitly changed | Task 4 ResourcesImpl projection coordination                                          | ResourceSourceBaseline has no scope field; projection outputs and rejected memo remain separate from a single proven source-baseline owner  |
| ResourceProjectionRegistry still resolves Resources.mResourcesImpl reflectively                                                                       | state layer owns Android platform identity discovery                                                                                                                  | pass both identities from Resources hooks; keep Registry identity-only                                                                                                                                                                                                                                                                                                                                                         | Resolved in Task 3 repair                                                             | no Class/Field reflection remains in resources/state                                                                                        |
| ResourceProjectionCoordinator still owns route resolution and scope transitions                                                                       | coordinator remains oversized and mixes route/episode selection                                                                                                       | writer/publication/diagnostics side effects now delegate to ResourcesImplProjectionWriter, ResourceProjectionPublication and ResourceProjectionDiagnostics; next bound route/episode decisions without changing gates                                                                                                                                                                                                          | Task 4 coordinator boundary repair                                                    | coordinator consumes explicit inputs and delegates effects to single owners                                                                 |
| ResourcesMetricsRead fallback path relocation                                                                                                         | former fallback lived under runtime/resources                                                                                                                         | moved to resources/fallback/ResourcesReadFallback; old file deleted and callers updated                                                                                                                                                                                                                                                                                                                                        | Resolved during resource package migration; final runtime validation remains required | no old ResourcesMetricsRead class/path or compatibility alias                                                                               |
| Existing unconnected package names outside the touched route                                                                                          | directory and naming freeze                                                                                                                                           | migrate only when the route is touched, unless it blocks the current owner boundary                                                                                                                                                                                                                                                                                                                                            | the owning route phase                                                                | callers/tests and metadata use the target path                                                                                              |
| Existing unrelated UI, diagnostics, or utility structure                                                                                              | this plan is not a whole-repository cleanup                                                                                                                           | record separately; do not widen the current phase                                                                                                                                                                                                                                                                                                                                                                              | a separate approved task                                                              | explicit scope approval and independent plan                                                                                                |
| ModernHookBackend stable-ID registration/replacement and previous-generation adoption use native API 102                                              | YukiHook 1.5.1 exposes no public current bridge getter or caller-supplied stable ID in its public DSL; YukiHookBridge is Kotlin internal, despite public JVM bytecode | ordinary unlabelled hooks use the public Yuki chain DSL; keep native stable-ID and handoff operations confined to the Modern flavor adapter, with the same original-call guard                                                                                                                                                                                                                                                 | an upstream public stable-ID/handle adoption API or a reviewed library extension      | native exception removed only after stable identity, priority, original-call and reload behavior remain equivalent through public Yuki APIs |
| ModernHookBackend early lifecycle fallback and public registration observability                                                                      | Yuki PackageParam has an internal constructor and is first publicly dispatched after early module/package events; deprecated hook registration listeners are no-ops   | preserve native early installation timing; after real encase context arrives, use public chain DSL for eligible new registrations and require actual callback evidence                                                                                                                                                                                                                                                         | upstream early context and truthful registration-result API                           | all early hooks register through public Yuki APIs at the original lifecycle point, and registration failure is observable                   |
| LegacyHookEntry still forwards to LegacyModuleHook and its native XC_MethodHook families                                                              | YukiHook should own registration as well as the single entry                                                                                                          | migrate Legacy hook families to HookBackend through the Xposed82 Yuki runtime                                                                                                                                                                                                                                                                                                                                                  | Legacy backend migration following Modern API 102 validation                          | LegacyModuleHook and direct native registration deleted after equivalent Legacy device evidence                                             |
| ModernRuntime still contains configuration/route helper logic, and systemserver hook/mutation packages remain deeper than two responsibility segments | flavor code should contain framework conversion, with shared planning owning product rules; directory freeze                                                          | move reusable route decisions to shared planning and flatten the touched systemserver hook/mutation owners with callers                                                                                                                                                                                                                                                                                                        | coordinator integration followed by boundary consolidation                            | flavor runtime contains conversion/dispatch only and all touched logical paths satisfy the frozen depth                                     |

The register must be updated whenever a phase discovers a related violation. The phase cannot be
marked complete while a violation introduced or exposed by its own edits is left unrecorded.

## Target File Shape

```text
app/src/main/java/com/dpis/module/
├── config/
├── hooks/
│   ├── HookExecutionPlan.kt
│   └── HookExecutionPlanner.kt
├── viewport/
│   ├── model/
│   ├── policy/
│   └── state/
├── resources/
│   ├── model/
│   ├── policy/
│   ├── state/
│   ├── projection/
│   ├── hooks/
│   └── fallback/
├── font/
│   ├── policy/
│   └── hooks/
├── runtime/
│   ├── entry/
│   ├── generation/
│   ├── planning/
│   ├── display/
│   ├── window/
│   ├── systemserver/
│   └── diagnostics/
└── diagnostics/

app/src/modern/java/com/dpis/module/entry/
└── ModernHookEntry.kt

app/src/legacy/java/com/dpis/module/entry/
└── LegacyHookEntry.kt
```

`runtime/entry/HookEntry.kt` is the shared YukiHook module implementation. It is not a second
business coordinator. It converts framework lifecycle into DPIS runtime events and delegates to the
coordinator.

## Current-to-Target Ownership Map

| Current file                                                                           | Current mixed responsibilities                                                                                 | Target owner                                                                         | Action                                                                                                |
|----------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------|
| `app/src/main/java/com/dpis/module/viewport/runtime/AppProcessDensityProjection.kt`    | route fallback, target calculation, resource baselines, projection caches, rejected memo, writes, audit, reset | `viewport/policy`, `resources/state`, `resources/projection`, `runtime/diagnostics`  | split only the touched responsibilities, then delete the aggregate type; no compatibility alias       |
| `app/src/main/java/com/dpis/module/viewport/runtime/ResourceProjectionDecision.kt`     | model plus Android `Configuration`/`DisplayMetrics` writes                                                     | `resources/model` plus `resources/projection`                                        | keep decision data; move writes to `ResourceProjectionApplier`                                        |
| `app/src/main/java/com/dpis/module/viewport/runtime/ResourceProjectionRegistry.kt`     | identity maps, baseline, decision cache, scope episodes, reflection lookup                                     | `resources/state`                                                                    | keep state lookup; move reflection to platform hook boundary and decision construction to coordinator |
| `app/src/main/java/com/dpis/module/viewport/runtime/ScopeEpisodeCoordinator.kt`        | scope episode state machine                                                                                    | `resources/state`                                                                    | move without changing transition semantics                                                            |
| `app/src/main/java/com/dpis/module/runtime/resources/ResourcesImplOverrideEngine.kt`   | route resolution, font overlay, projection, writes, audit                                                      | `resources/projection` plus `resources/fallback`                                     | reduce to orchestration; no `Engine` replacement mega-class                                           |
| `app/src/main/java/com/dpis/module/runtime/resources/ResourcesImplHookInstaller.kt`    | reflection, callback, baseline binding, projection dispatch, stored metrics replay                             | `resources/hooks` and `resources/projection`                                         | retain only registration/input extraction in hooker; coordinator owns projection                      |
| `app/src/main/java/com/dpis/module/runtime/resources/ResourcesManagerHookInstaller.kt` | creation hooks, ResourcesKey matching, route checks, resource seeding                                          | `resources/hooks` and `resources/state`                                              | keep Android creation adapter; bind registry through a narrow contract                                |
| `app/src/main/java/com/dpis/module/runtime/resources/ResourcesReadHookInstaller.kt`    | hook registration, decision lookup, COMPAT fallback, font fallback, cache reuse, diagnostics                   | `resources/hooks` and `resources/fallback`                                           | make decision hit O(1); retain fallback only until deletion gate passes                               |
| `app/src/main/java/com/dpis/module/runtime/resources/ResourcesMetricsRead.kt`          | large legacy read resolver and cache path                                                                      | `resources/fallback`                                                                 | rename only when the remaining behavior is explicitly fallback; delete after evidence gate            |
| `app/src/main/java/com/dpis/module/runtime/resources/ResourcesMetricsReadReuse.kt`     | read cache state                                                                                               | `resources/state` or `resources/fallback`                                            | place with its owner; do not leave it under viewport solely for historical reasons                    |
| `app/src/main/java/com/dpis/module/runtime/application/AppProcessHookInstaller.kt`     | app lifecycle, plan interpretation, concrete installer calls                                                   | `runtime/entry`, `runtime/planning`                                                  | reduce to coordinator/plan runner; preserve install order and debug gates                             |
| `app/src/modern/java/com/dpis/module/ModuleMain.kt`                                    | libxposed lifecycle plus DPIS system/app orchestration                                                         | `app/src/modern/.../entry/ModernHookEntry.kt` plus shared `runtime/entry`            | thin flavor adapter, then remove old metadata                                                         |
| `app/src/legacy/java/com/dpis/module/LegacyModuleHook.kt`                              | Legacy entry, Xposed callbacks, resource/font/display implementation                                           | `app/src/legacy/.../entry/LegacyHookEntry.kt` plus shared runtime and Legacy adapter | keep Legacy callback semantics; do not make it Modern fallback                                        |

## Task 1: Freeze Baseline and Migration Inventory

**Files:**

- Create: `docs/adr/0005-dpis-hook-resource-boundaries.md`
- Modify: `docs/modern-runtime/resource-projection-refactor-index.md`
- Modify: `docs/modern-runtime-resync.md`
- Modify: `docs/legacy-runtime-resync.md`
- Read/verify: `AGENTS.md`, `CONTEXT.md`, `E:/System/Cache/Temp/dpis-handoff-2026-11-24.md`,
  `E:/System/Cache/Temp/dpis-yukihook-architecture-handoff-2026-11-25.md`

- [ ] Record the current branch, dirty files, commit `496b1f58`, existing CodeGraph index, and the
  fixed reference repositories: LuckyTool `E:/System/Cache/Temp/luckytool-analysis` at `8b5f5b4`;
  ColorOSNotifyIcon `E:/System/Cache/Temp/colorosnotifyicon-analysis` at `ecd4865`.
- [ ] Add a migration table for every touched file with current owner, target owner, behavior to
  preserve, and deletion condition. Do not list unrelated UI, docs, scripts, CI, or diagnostic
  artifacts as migration scope.
- [ ] Record the five user decisions: complete architecture in phases; `runtime/entry`;
  scope-independent baseline target with conservative current behavior; ResourcesRead deletion
  target; old entries retained only as rollback code and never as dual production entries.
- [ ] Stop after the documents state the boundaries. Do not move source files in this task.

**Verification:** `git diff --check`; inspect the document diff; no Kotlin/Gradle changes.
**Commit:** `docs: freeze hook and resource ownership boundaries`. **Stop condition:** The plan has
a finite touched-file list and no task says to clean up the whole repository.

## Task 2: Extract Pure Resource Projection Contract

**Files:**

- Create: `app/src/main/java/com/dpis/module/resources/model/ResourceProjectionDecision.kt`
- Create: `app/src/main/java/com/dpis/module/resources/model/ResourceProjectionTarget.kt`
- Create: `app/src/main/java/com/dpis/module/resources/model/ResourceSourceBaseline.kt`
- Create: `app/src/main/java/com/dpis/module/resources/policy/ResourceProjectionPolicy.kt`
- Create: `app/src/main/java/com/dpis/module/resources/projection/ResourceProjectionApplier.kt`
- Modify: `app/src/main/java/com/dpis/module/viewport/runtime/ResourceProjectionDecision.kt`
- Test: `app/src/test/java/com/dpis/module/viewport/runtime/ResourceProjectionDecisionTest.kt`

- [ ] Move the decision data and policy enums without changing public behavior.
  `ResourceSourceBaseline` should no longer gain new scope fields; scope remains episode/decision
  data. Preserve the current source Configuration density, stored Metrics density, pixel policy,
  generation, and pass-through reason.
- [ ] Move `applyConfiguration` and `applyMetrics` into `ResourceProjectionApplier` or an equally
  specific projection writer. The applier receives a decision and Android objects; it must not
  resolve route, read stores, or inspect YukiHook types.
- [ ] Keep tests focused on behavior: COMPAT source Configuration density plus target Metrics
  density; WINDOW pixel geometry; pass-through for UNKNOWN/missing source; idempotent application;
  settled target density.
- [ ] Delete the old decision implementation after all callers use the new model. Do not add a
  deprecated forwarding alias.

**Verification:**
`./gradlew.bat :app:testModernDebugUnitTest --tests com.dpis.module.viewport.runtime.ResourceProjectionDecisionTest --no-daemon`.
**Commit:** `refactor: separate resource projection model from writes`. **Stop condition:** The
decision model has no Hook, reflection, store, audit, or lifecycle dependency.

## Task 3: Consolidate Resource Identity and Scope State

**Files:**

- Create: `app/src/main/java/com/dpis/module/resources/state/ResourceProjectionRegistry.kt`
- Create: `app/src/main/java/com/dpis/module/resources/state/ScopeEpisodeCoordinator.kt`
- Create: `app/src/main/java/com/dpis/module/resources/state/SettledResourceState.kt`
- Modify: `app/src/main/java/com/dpis/module/viewport/runtime/ResourceProjectionRegistry.kt`
- Modify: `app/src/main/java/com/dpis/module/viewport/runtime/ScopeEpisodeCoordinator.kt`
- Modify: `app/src/main/java/com/dpis/module/viewport/runtime/AppProcessDensityProjection.kt`
- Test: `app/src/test/java/com/dpis/module/viewport/runtime/ResourceProjectionDecisionTest.kt`
- Test: `app/src/test/java/com/dpis/module/viewport/AppProcessDensityProjectionTest.kt`

- [ ] Move identity weak-map state, baseline lookup, decision lookup, and invalidation behind the
  new registry. Preserve strict object identity, package, generation, UNKNOWN-to-confirmed upgrade,
  rejected memo qualification, and hot reload clearing.
- [ ] Make `ScopeEpisodeCoordinator` the sole owner of DISPLAY/WINDOW/UNKNOWN episode transitions.
  Keep refused-transition invalidation behavior unchanged.
- [ ] Move settled target and generation-bound route state out of resource identity state. A
  resource baseline is a physical source snapshot keyed by identity/package/generation; scope
  belongs to episode and decision. During this task, retain conservative behavior where existing
  callers still require scope qualification and record that it is transitional.
- [ ] Remove the corresponding maps and reset code from `AppProcessDensityProjection`. Keep only
  route-aware target calculation and route snapshot behavior that has active callers.
- [ ] Delete the old registry/coordinator files after callers migrate; do not leave aliases.

**Verification:** run the focused registry, projection, and resource scenario tests; inspect that
all reset paths clear the same owner. Do not add tests solely for renamed symbols. **Commit:**
`refactor: centralize resource identity and scope state`. **Stop condition:** exactly one owner
exists for identity baseline, scope episodes, decisions, settled target, and hot reload reset.

## Task 4: Reduce ResourcesImpl to Projection Coordination

**Files:**

- Create: `app/src/main/java/com/dpis/module/resources/projection/ResourceProjectionCoordinator.kt`
- Modify: `app/src/main/java/com/dpis/module/runtime/resources/ResourcesImplOverrideEngine.kt`
- Modify: `app/src/main/java/com/dpis/module/runtime/resources/ResourcesImplHookInstaller.kt`
- Modify: `app/src/main/java/com/dpis/module/runtime/resources/ResourcesImplStoredMetrics.kt`
- Test: `app/src/test/java/com/dpis/module/runtime/resources/ResourcesImplHookInstallerTest.kt`
- Test: `app/src/test/java/com/dpis/module/runtime/resources/ResourcesImplRouteScenarioTest.kt`

- [ ] Define the coordinator input as package, generation, resource identity, source Configuration,
  stored Metrics snapshot, current scope, route snapshot, and font overlay input. The coordinator
  returns a decision/result; it does not register a Hook.
- [ ] Keep `ResourcesImplHookInstaller` limited to reflection, callback extraction, baseline
  snapshot binding, coordinator invocation, `chain.proceed()`, and post-update stored Metrics
  reapplication.
- [ ] Preserve the Android 17 rule that the callback Metrics argument is scratch and stored
  `ResourcesImpl.mMetrics` is the applied object. Preserve all four stored Metrics write paths.
- [ ] Keep font scale as an overlay step with a named owner. It must not become part of viewport
  target calculation or route ownership.
- [ ] Remove route fallback and target derivation from the old engine only after all coordinator
  callers are active. Do not rename the old engine and leave its mixed responsibilities intact.

**Verification:** run
`./gradlew.bat :app:testModernDebugUnitTest --tests com.dpis.module.runtime.resources.ResourcesImplHookInstallerTest --tests com.dpis.module.runtime.resources.ResourcesImplRouteScenarioTest --no-daemon`;
then assemble both Debug flavors. Device validation for this task is the existing authorized QQ
path, reported separately from JVM results. **Commit:**
`refactor: coordinate ResourcesImpl projection through one boundary`. **Stop condition:**
ResourcesImpl has one projection decision path, one stored Metrics writer, and no independent route
resolver.

## Task 5: Separate ResourcesManager Creation from Read Fallback

**Files:**

- Create: `app/src/main/java/com/dpis/module/resources/hooks/ResourcesManagerHooker.kt`
- Create: `app/src/main/java/com/dpis/module/resources/hooks/ResourcesImplHooker.kt`
- Create: `app/src/main/java/com/dpis/module/resources/hooks/ResourcesReadHooker.kt`
- Create: `app/src/main/java/com/dpis/module/resources/fallback/CompatResourcesReadFallback.kt`
- Create: `app/src/main/java/com/dpis/module/resources/fallback/FontResourcesReadFallback.kt`
- Modify: `app/src/main/java/com/dpis/module/runtime/resources/ResourcesManagerHookInstaller.kt`
- Modify: `app/src/main/java/com/dpis/module/runtime/resources/ResourcesReadHookInstaller.kt`
- Modify: `app/src/main/java/com/dpis/module/runtime/resources/ResourcesMetricsRead.kt`
- Modify: `app/src/main/java/com/dpis/module/viewport/runtime/ResourcesMetricsReadReuse.kt`
- Test: `app/src/test/java/com/dpis/module/runtime/resources/ResourcesManagerHookInstallerTest.kt`
- Test: `app/src/test/java/com/dpis/module/runtime/resources/ResourcesReadStableDensityTest.kt`
- Test: `app/src/test/java/com/dpis/module/runtime/resources/ResourcesReadRelativeScaleTest.kt`

- [ ] Make creation and ResourcesKey matching a hook adapter concern. It must bind source identity
  and seed the same projection state used by ResourcesImpl; it must not create a second target
  algorithm.
- [ ] Make `ResourcesReadHooker` perform identity-linked decision lookup first. On a hit it applies
  the decision and returns; it must not resolve owner, lane, marker, or store route per getter.
- [ ] Move remaining COMPAT and font-only behavior into explicitly named fallback files. Fallback
  must preserve misses, unknown scope pass-through, cache reuse, and existing skip diagnostics.
- [ ] Keep `ResourcesMetricsReadReuse` with the cache owner rather than the viewport policy package.
  Preserve TTL, generation, configuration signature, and source geometry checks.
- [ ] Define the deletion gate for `ResourcesMetricsRead`: resource creation and ResourcesImpl
  update paths must establish identity-linked decisions; later ResourcesRead probes must show hits
  for the active identities; misses must preserve fallback; Modern and Legacy must both pass the
  route scenarios; authorized device cold-mini, resize, and restore must show scaling with the
  viewport read path disabled. Until all conditions hold, retain only the named fallback and do not
  call the old resolver the primary route.

**Verification:** run focused resource-read tests and both Debug assemblies. Record the deletion
gate status; do not delete the fallback based only on JVM tests. **Commit:**
`refactor: make ResourcesRead a decision consumer with explicit fallback`. **Stop condition:** read
hooks have one decision-hit path and one clearly bounded fallback path; no new read-time resolver is
introduced.

## Task 6: Make HookExecutionPlan the Installation Owner

**Files:**

- Create: `app/src/main/java/com/dpis/module/runtime/planning/HookPlanRunner.kt`
- Create: `app/src/main/java/com/dpis/module/runtime/entry/HookEntry.kt`
- Modify: `app/src/main/java/com/dpis/module/runtime/application/AppProcessHookInstaller.kt`
- Modify: `app/src/main/java/com/dpis/module/hooks/HookExecutionPlan.kt`
- Modify: `app/src/main/java/com/dpis/module/hooks/HookExecutionPlanner.kt`
- Test: `app/src/test/java/com/dpis/module/runtime/application/AppProcessHookInstallerTest.kt`
- Test: `app/src/test/java/com/dpis/module/hooks/HookExecutionPlannerTest.kt`

- [ ] Keep `HookExecutionPlanner` pure: configuration, capability, package and process inputs
  produce a plan; it must not call YukiHook or Xposed APIs.
- [ ] Move concrete install ordering, debug property gates, duplicate-install protection, and reset
  dispatch into `HookPlanRunner`. Preserve the current ResourcesManager → ResourcesImpl →
  ResourcesRead order and all four debug disable properties.
- [ ] Define `HookEntry` as the shared YukiHook module boundary. It delegates lifecycle events to a
  runtime coordinator and never computes viewport/font/resource targets.
- [ ] Keep shared plan types free of framework callback types. If a plan needs framework data, pass
  a capability-neutral value object.
- [ ] Reduce `AppProcessHookInstaller` to runtime coordination and compatibility entry points.
  Delete duplicate assembly paths only after all callers use `HookPlanRunner`.

**Verification:** focused planner/installer tests, then both Debug assemblies. Confirm source smoke
tests assert plan behavior and stable wiring contracts rather than old installer names. **Commit:**
`refactor: make hook execution plan the install owner`. **Stop condition:** each runtime Hook is
installed from one plan runner; Modern and Legacy no longer independently assemble shared behavior.

## Task 7: Add Thin Modern and Legacy YukiHook Entries

**Files:**

- Create: `app/src/modern/java/com/dpis/module/entry/ModernHookEntry.kt`
- Create: `app/src/legacy/java/com/dpis/module/entry/LegacyHookEntry.kt`
- Modify: `app/src/modern/resources/META-INF/xposed/module.prop`
- Modify: `app/src/modern/resources/META-INF/xposed/java_init.list`
- Modify: `app/src/modern/resources/META-INF/xposed/scope.list`
- Modify: `app/src/legacy/assets/xposed_init`
- Modify: `app/src/legacy/AndroidManifest.xml` only if Compiler metadata requires it
- Modify: `app/src/modern/java/com/dpis/module/ModuleMain.kt`
- Modify: `app/src/legacy/java/com/dpis/module/LegacyModuleHook.kt`
- Modify: `gradle/libs.versions.toml` and `app/build.gradle.kts` only after the dependency/compiler
  proof is complete
- Test: Modern/Legacy entry and hook wiring source tests

- [ ] Add YukiHook Core/Compiler and flavor-specific runtimes using the verified version catalog
  coordinates. Do not change the existing production entry metadata until a generated APK can be
  inspected.
- [ ] Implement `ModernHookEntry` and `LegacyHookEntry` as thin flavor boundaries. Modern requires
  API 102 (min/target 102), retaining stable-ID replacement and AUTO reload; Legacy retains Xposed
  82 timing and exception semantics. The user's API 102 baseline supersedes the earlier API 101
  compatibility proposal.
- [ ] Route both entries into the shared `HookEntry`/runtime coordinator. Do not copy the DPIS
  business tree into either flavor.
- [ ] Build and inspect merged APK metadata/dex to prove each flavor has exactly one effective
  production entry. Keep old source files as rollback code only; do not leave their metadata active.
- [ ] Delete old entry metadata and old entry registration after the generated entry and runtime
  load evidence pass. Do not maintain long-term dual production entries.

**Verification:** `./gradlew.bat :app:assembleModernDebug :app:assembleLegacyDebug --no-daemon`;
inspect merged manifests/assets/dex; install each APK once on every eligible `192.168.5.*` device
after the build; verify module load and hook entry logs. Do not use a non-authorized device.
**Commit:** `refactor: route Modern and Legacy through YukiHook entries`. **Stop condition:**
exactly one effective entry per flavor, one shared DPIS runtime coordinator, and no duplicate
production metadata.

## Task 8: Delete Transitional Paths Only After Evidence

**Files:**

- Delete only files whose deletion gates from Tasks 3–7 are satisfied
- Modify: relevant source smoke tests and `docs/modern-runtime-resync.md`
- Modify: `docs/legacy-runtime-resync.md`

- [ ] Re-run CodeGraph on `HookEntry`, `HookExecutionPlan`, resource hookers,
  `ResourceProjectionRegistry`, `ModuleMain`, and `LegacyModuleHook`; confirm no production callers
  remain on deleted paths.
- [ ] Delete old aggregate projection state, old duplicate installers, old entry metadata, and
  `ResourcesMetricsRead` only when their individual gates pass. Do not delete multiple unresolved
  fallbacks in one commit.
- [ ] Update Modern and Legacy living route documents with the new ownership map, retained fallback
  reason, evidence paths, and known unverified device boundaries.
- [ ] Run the final pre-commit review after the last production edit; do not commit if the required
  full debug unit suite is failing unless the user explicitly accepts the risk.

**Verification:** `./gradlew.bat :app:testAllDebugUnitTests --no-daemon`;
`./gradlew.bat :app:assembleModernDebug :app:assembleLegacyDebug --no-daemon`; run the authorized
device validation required by the touched route: cold launch to first mini, resize inside mini,
fullscreen restore, Modern/Legacy module load, and property cleanup. Use the diagnostic automation
receiver, not manual “保存并开始”. **Commit:**
`refactor: remove superseded hook and projection paths`. **Stop condition:** no duplicate owner, no
duplicate production entry, no unbounded fallback, and no remaining file exists only as a
compatibility alias.

### Toolchain upgrade checkpoint

The user authorized toolchain upgrade. DPIS now uses Gradle 9.9.1, AGP 9.5.2, Kotlin 2.4.21, KSP
2.3.12, and YukiHook 1.5.1 BOM/Core/Compiler/flavor runtimes, with Aliyun mirrors for dependencies
that are blocked by Maven Central/Gradle Portal 403 in this environment.
`:app:compileModernDebugKotlin` and `:app:compileLegacyDebugKotlin` passed with KSP/YukiHook
processors active.

This proves the build foundation only. The generated-entry experiment below changed packaged
metadata, but did not complete the single-entry production migration or preserve Modern hot reload.

### Production migration boundary

`PackageParam` cannot be cast to `XposedInterface`. Official Yuki framework-event callbacks supply
the real Modern interface as their extension receiver. Shared installers now consume `HookBackend`;
ordinary registration uses the public `PackageParam` chain DSL. The lower-level `YukiHookBridge` is
Kotlin internal and cannot be treated as a public module API. Public DSL has no caller-supplied
stable-ID API, so API 102 stable-ID registration/replacement remains a documented flavor-boundary
exception until an upstream public extension can preserve those semantics.

Modern `javaEntries=[ModuleMain::class]` creates an additional framework entry, and prevents AUTO
hot reload. It is an incomplete experiment. The target is one generated YukiHook entry, real DPIS
lifecycle dispatch, and YukiHook-owned hook registration and handle lifetime. On 2026-11-25 the user
selected API 102 as the primary Modern target and stated that the API 101 baseline is being prepared
for retirement. Preserve stable IDs and hot reload; do not extend the migration with new API 101
compatibility machinery.

### Superseded two-entry experiment evidence

This section records the earlier experiment only; the current single-entry implementation and
validation are recorded below. Both flavors assembled and the complete debug suite passed for the
generated-entry experiment. Modern was installed last on 192.168.5.130:5555; LSPosed module and
verbose logs confirm ModuleMain module-loaded and package-ready callbacks in QQ processes. The APK
still contains two Java entries and autoHotReload=false, so this is not a completed YukiHook
migration and does not meet the frozen entry contract. Legacy event forwarding still needs
lifecycle-timing verification.

Device access has recovered. Cold-mini reached frame [759,144-1020,608] and rendered QQ content.
Marker delivery timed out; a resize attempt produced no valid resize evidence. These are incomplete
runtime checks, not proof of effective resource projection or performance improvement. The framework
log puller had remote-shell quoting errors; its corrected version now retrieves the actual modules
and verbose logs.

### API 102 implementation checkpoint, 2026-11-26

The source now has a single Modern Yuki entry with min/target API 102 and AUTO hot reload.
ModuleMain is deleted; ModernRuntime consumes RuntimeCoordinator decisions and reports install
outcomes. Shared resource/window/font/system installers depend on HookBackend rather than raw
framework types. The former unconnected registrar prototypes and their scaffolding-only tests were
removed; HookPlanRunner remains the product installation owner. The final complete debug suite
passed on 2026-11-26: Legacy 2257 tests and Modern 2248 tests, with zero failures/errors/skips. Both
debug APKs assembled. Packaged metadata/dex audit confirmed one generated entry per flavor, no
ModuleMain, Modern min/target 102, AUTO true and scope system. The first APK audit caught Legacy
assets/xposed_init being filtered by the broad Java-resource exclusion; the exact merge allowlist
was corrected and both APKs rebuilt/audited successfully. Modern r1581 was installed with a matching
device/local APK hash and reached enabled QQ COMPAT ResourcesImpl projection (360→396dp, metrics
density 480→436), followed by same-PID AUTO reload with 19 old handles processed and a logged end.
Manual mini/resize/fullscreen geometry and process survival were observed; the automated
marker-backed cold-mini run timed out before its gesture and supplies no valid scenario/performance
conclusion. Temporary QQ config was restored with zero semantic original-key changes. The later
baseline/scope split passed another full suite and both builds, and final Modern r1582 was installed
with a matching hash. Detailed route observations remain attributed to r1581. Pre-Yuki resident
hosts require restart because their handoff schema is incompatible. Install and runtime checks
remain distinct gates; previous experiment evidence is not attributed to the new entry.

Legacy now registers the effective Xposed82 events in onInit and shares one LegacyModuleHook
instance. Bytecode inspection confirms deprecated YukiXposedEvent methods are no-ops. Corrected
Legacy Kotlin and Java compilation passed. Its existing native hook families remain registered in
the structural debt register.

The earlier r1570 QQ diagnostic had viewport=off and font=off. Its screenshots and lifecycle logs
are not resource-projection evidence. Perfetto polling delayed completion by about 100 seconds; the
debug automation endpoint now accepts an optional perfettoEnabled flag (default true), exposed as
--no-perfetto in the regression runner for focused route validation. The unsuccessful
foreground-broadcast experiment was reverted.

## 2026-11-25 Execution Checkpoint

Completed in this workspace:

- Tasks 1-6: baseline/ADR freeze, pure resource model and applier, resources/state extraction,
  ResourcesImpl coordinator rename, ResourcesManager/ResourcesRead hook and fallback package
  boundaries, HookPlanRunner install ownership.
- ResourceProjectionState now owns AppProcess configuration/metrics baseline/projection maps and
  rejected metrics memo; AppProcessDensityProjection remains the route/target facade.
- ResourceProjectionRegistry no longer discovers mResourcesImpl reflectively;
  ResourcesImplStoredMetrics supplies explicit implementation identity at the platform boundary.
- ResourceProjectionPublication owns settled target/density, marker, VirtualDisplay, and decision
  publication delegation; ResourcesImplProjectionWriter owns the four reader-facing stored Metrics
  path adapters while ResourcesImplStoredMetrics remains the low-level reflection writer.
- Source-smoke tests were updated to the current resources/hooks, resources/fallback,
  resources/projection, and runtime/planning paths.

Verification completed:

- :app:testAllDebugUnitTests passed for Modern and Legacy.
- :app:assembleModernDebug and :app:assembleLegacyDebug passed after the final structural edits.
- Both APKs installed successfully on authorized device 192.168.5.130:5555.
- QQ automation produced cold-mini and restore window evidence. Cold-mini reached
  frame [759,144-1020,608]; restore reported qqTopResumed=true, fullscreenWindowingMode=true, and
  miniCaptionAbsent=true.

Still open:

- YukiHook production entry migration remains incomplete: the Modern experiment has two framework
  entries and disables auto hot reload. API 102 is now the primary target. Complete the real
  registration/lifecycle migration before claiming entry compliance; restored device access is not
  the remaining implementation blocker.
- QQ resize automation did not reach host_backgrounded; no resize screenshot/window dump exists.
  Cold-mini and restore had marker timeouts, so their window evidence is useful but not a complete
  diagnostic pass.
- ResourceProjectionCoordinator now delegates observation, markers, trace, audit and log
  deduplication to ResourceProjectionDiagnostics; its four stored Metrics paths and publication
  sequence remain explicit and passed an independent static timing/effect review. The coordinator
  shrank from 1322 to about 1060 lines, so route/episode coordination remains debt; extraction is
  not whole-task completion.
- The supplied QQ diagnostic archive had no Perfetto trace and its runtime event transport hit
  AccessDeniedException; it cannot prove frame-time root cause. See the archive scratchpad under E:
  /System/Downloads/Localsend.

## Validation Matrix

| Boundary        | Required proof                                                                              | Not sufficient                                 |
|-----------------|---------------------------------------------------------------------------------------------|------------------------------------------------|
| Pure projection | behavior tests for density/pixel/source invariants                                          | source-text assertions or renamed test methods |
| Identity/scope  | equal-distinct identity, UNKNOWN upgrade, refused transition invalidation, generation reset | one successful callback                        |
| Hook planning   | plan inputs, capability gating, install order, debug gates                                  | compilation only                               |
| Modern/Legacy   | both flavors compile, assemble, load and preserve fallback                                  | Modern-only build                              |
| ResourcesImpl   | creation/update stored Metrics and Configuration/Metrics split                              | callback argument inspection alone             |
| ResourcesRead   | decision hits, preserved fallback misses, deletion gate evidence                            | one getter hit                                 |
| Device viewport | cold-mini, resize, restore as separate paths with paired evidence                           | one gesture or one screenshot                  |
| Performance     | separate DPIS evidence from QQ RGB/GC/main-thread work                                      | audit counts or build time                     |

## Explicit Non-Goals

- 不重写 Compose UI、配置页面或无关 Java 工具。
- 不在本计划内解决 QQ 自身 Fetching RGB、GC 或未归因主线程卡顿。
- 不把 WeChat、HyperOS、Rust、Flutter 路线提前并入资源投影阶段；它们只在共享 Hook 底座稳定后迁移。
- 不为了目录整齐迁移所有现有文件；未触及的结构问题单独记录。
- 不以永久兼容别名、双入口或 `legacy/temporary` 目录延长迁移。

## Final Review Checklist

- [ ] 每个新文件只有一个行为 owner，名称没有重复产品/框架/flavor 前缀。
- [ ] 逻辑目录没有超过冻结深度；新增深度有明确 owner 和删除条件。
- [ ] shared DPIS 语义层没有 YukiHook/Xposed 类型。
- [ ] Modern/Legacy 只保留入口和框架适配差异。
- [ ] Resource baseline、scope episode、decision、applier、fallback 各有唯一 owner。
- [ ] ResourcesRead 删除条件被证据满足，或明确保留为过渡 fallback。
- [ ] 每个阶段有独立构建/测试/设备门和原子 commit。
- [ ] 最终报告区分结构完成、行为验证、设备验证和未决风险。