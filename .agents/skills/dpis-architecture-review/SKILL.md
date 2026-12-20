---
name: dpis-architecture-review
description: 该技能用于 DPIS 架构审查与经授权的结构实施：先界定审查/计划/实施范围，建立当前调用链与唯一 owner，再按需加载 Viewport、Legacy 命名、YukiHook 入口等专项规则。保留 Modern/Legacy 运行时差异、metadata、设备证据和可回退迁移门槛。
whenToUse: 用户要求 DPIS 架构审查、目标结构、模块/目录职责、运行时结构迁移或相关决策文档时使用。仅在任务明确涉及 Viewport source/result、Legacy 全量命名清单、Java 测试 Kotlin 化、YukiHook 生产桥接或工具链对照时，加载下文对应专项步骤/reference；未涉及的专项不执行。
---

# DPIS Architecture Review

## Workflow

1. **确认任务类型与范围。** 区分只读审查、计划/命名清单、文档更新和已授权实施。只读或计划请求不改生产代码；不要把编译 proof 当成生产迁移完成。记录受保护的 Hook 条件、Modern/Legacy capability、route ownership、配置范围、metadata 和设备基线。
2. **恢复当前状态。** 仅在会话中断、接手已有重构或使用 agent/task 时核对当前 agent/task 状态和工作区 diff；不要从旧消息推断任务仍在运行。任务板操作报告非进行中时只读核对，不重复破坏性操作。
3. **读取适用约束。** 读取 `AGENTS.md`、`CONTEXT.md` 和该子系统当前的冻结文档/handoff。新证据优先于旧结论，并说明结论变化。目录深度或建议仍未决时明确标记，不能包装成既有规则。
4. **建立依赖证据。** 使用当前可用的代码图谱/语义导航工具查调用者、被调用者、影响范围和动态/反射边界；不可用时用等价搜索并声明证据边界。仓库没有索引时不要初始化索引。
5. **按需加载专项。** Viewport 资源投影读取 `references/viewport-refactor.md`；YukiHook 生产入口读取 `references/yukihook-production-bridge.md`；Legacy 全量命名、Java 测试迁 Kotlin、工具链对照只在对应请求发生时执行下方标明的步骤。普通架构审查跳过这些检查清单。
6. **提出或实施最小有效结构变化。** 说明当前职责/依赖方向、目标 owner、迁移次序、行为不变量、未决问题和回退条件。实施只限用户授权的范围；跨 flavor 或入口的工作分阶段，前置 contract 未通过时不得接入后续入口。
7. **按本次范围验证并报告。** 只运行与变更范围匹配的检查；严格区分静态证据、测试、编译/打包、metadata、设备入口加载和可见行为。未运行或不可达的验证标为未验证。

## Conditional checks
Only run a conditional check when its trigger applies. Mark other checks `not applicable`; do not perform unrelated renames, device operations, or migrations to satisfy a checklist.

### Viewport resource projection

For changes to Viewport source/result models, baseline ownership, ResourcesImpl/ResourcesManager/ResourcesRead, or publication, read `references/viewport-refactor.md`. It owns the five-state Resolution gate, episode and result identity rules, single baseline owner, duplicate-write diagnosis, phased rollout, and Viewport-specific evidence. Do not duplicate these rules here.

### External references

Use external projects only when named by the user or required by the task. Keep each in a separate temporary directory, record URL/path/commit, and do not write its CodeGraph index. Compare actual build declarations, lifecycle, reflection, hook registration, and metadata ownership; do not copy business structure because the framework is shared. Otherwise report `not applicable`.

### Call-chain evidence

Use available code graph or semantic navigation for callers, callees, impact, and dynamic/reflective boundaries. If unavailable, use equivalent repository search and state its limits; do not infer runtime behavior from static evidence. Do not initialize a missing repository index. For runtime structure work, cover only the relevant entry, framework-neutral runtime, contract, adapter, domain, platform write, and diagnostics symbols. For Viewport work, use the reference runbook's symbol list.

### Legacy naming inventory

When the user requests a Legacy directory naming or IDE rename list, cover every Kotlin file under `app/src/legacy/java/io/github/kwensiu/dpis`. Report one row per file:

```text
file | current filename | type declaration | keep/rename | exact new filename and type | callers/reflection/source-smoke/metadata impact | reason
```

The flavor path already expresses Legacy; `runtime/legacy`, `runtime/systemserver`, and `runtime/resources` express protocol or responsibility. Do not retain or remove `Legacy` mechanically. Treat `LegacyHookEntry` as an external contract when referenced by `assets/xposed_init`, generated YukiHook names, APK metadata, or source-smoke tests. After renames, scan old production names, filenames, test names, reflection strings, and source-smoke paths; mark valid `Legacy` domain terms separately.

### Java test migration

When converting Java tests to Kotlin, read complete sources and helper types first. Preserve package, source set/flavor, methods, assertions, stubs, construction behavior, and reflection fields such as `mInfo`, `mCurConfig`, and `mOverrideConfig`. Confirm the old file is removed, the Kotlin file remains in the same source set, and callers/tests use the current package and class.

### Toolchain comparison

For a requested reference-toolchain comparison, build a sourced table for Gradle, AGP, Kotlin, KSP, and YukiHook Core/Compiler. Separate current DPIS values, historical proof values, and reference values. Read `gradle/libs.versions.toml`, `app/build.gradle.kts`, the wrapper, and reference declarations. Attribute failures to resolution, version combinations, API, annotations, or metadata before attributing them to YukiHook.

### YukiHook production bridge

When changing Modern/Legacy production entrypoints or registrar families, read `references/yukihook-production-bridge.md` and verify against current source:

1. Shared coordinators and registrars receive framework-neutral events only; a compiling contract does not prove framework executability.
2. Never cast or fabricate `PackageParam` as the libxposed `XposedInterface` required by another family. Record missing capability at the owning family.
3. Modern uses the valid `@YukiHookLibXposedEntry` contract and real `javaEntries = [ModuleMain::class]` business entry; verify wrapper hot reload from current annotations/source, not guessed enum names.
4. Legacy uses the valid `@YukiHookXposed82Entry` contract and forwards real `YukiXposedEvent` lifecycle events from `onHook()` to `LegacyModuleHook`; no empty entry or entry-name-only change.
5. Track entry bridge, registrar-family migration, device loading, and behavior regression as separate states.

### Generated metadata and rollback

When entry, manifest, dependency, or hook wiring changes, inspect source and generated metadata separately:

```powershell
rg -n -S 'ksp|yukihook|YukiHook|libxposed|xposed' gradle/libs.versions.toml app/build.gradle.kts
rg --files app/src | rg '(xposed_init|java_init\.list|module\.prop|scope\.list|AndroidManifest\.xml)$'
rg -n -S 'xposedminversion|xposedmodule|xposedsharedprefs|xposedscope|tools:replace|tools:remove' app/src --glob AndroidManifest.xml
```

After building, locate actual generated paths and inspect Modern `java_init.list`, `module.prop`, `scope.list`, Legacy `xposed_init`, generated wrappers, merged manifests, and final APK entries. A compiler wrapper plus `ModuleMain` is not automatically duplicate; duplicate means competing metadata, independently declared old handlers, or repeated callback installation. On failure, restore only the last known valid entry for this change and retain verified runtime/contract work; never reset the whole repository.

### Responsibility and directory review

For module/package layout changes, document dependency direction and one owner per concern:

- Hook infrastructure registers framework callbacks and handles reflection; it does not own projection, route, generation, or product state.
- Entry/integration selects flavor lifecycle; it does not calculate resource targets or own durable state.
- Framework-neutral runtime coordinates events, replay, installation attempts, classloader identity, package-ready, hot reload, and capability fallback without framework callback types.
- Contracts express package/process/scope/capability/install intent; they do not own framework parameters or recompute domain rules.
- Domain owns viewport/font/resource policy; runtime owns configuration, route, generation, settled target, and timing; platform owns Android reads/writes; diagnostics owns markers and snapshots.

Use `Module`, `Adapter`, and `Coordinator` only for real roles. Avoid `Manager`, `Helper`, `Utils`, and `Common` buckets and redundant `Dpis`/`Yuki` prefixes. Keep paths from `io/github/kwensiu/dpis` within three responsibility segments unless the new owner, dependency direction, and removal/merge condition are explicit. Temporary compatibility layers need a deletion condition and no permanent alias.

### Architecture document

When the user requests an independent architecture decision document, search for duplicates first. Include evidence, decision, target layout, migration order, unique owners, blockers, rollback, unresolved questions, and validation plan. Write and read back the actual document; if the document tool fails, preserve the complete equivalent text and report the actual save state.

## Verification and report

Report only evidence relevant to triggered checks: scope and changed files; current dependency/call-chain evidence; target owner/layout and behavior invariants; migration order, blockers, unresolved questions, and rollback; applicable focused/full tests and Modern/Legacy builds; generated/APK metadata for entry/packaging work; authorized-device loading and visible behavior separately from build/tests; rename/reflection/source-set evidence when relevant; and exact command exit codes. Never call a compile proof a production migration, a focused pass a full-suite pass, a build device evidence, or an unavailable device a verified runtime result.

## Pitfalls

- Do not start a structural write before confirming task type, worktree, applicable documents, and dependency evidence.
- Do not run Viewport, Legacy naming, YukiHook, toolchain, or device-specific checks when their triggers do not apply.
- Do not treat Modern and Legacy as interchangeable; preserve lifecycle, capability, metadata, and transport differences.
- Do not infer runtime route from an earlier log stage, successful compile, or a generated file that was not inspected.
- Do not hide incomplete migration behind aliases, duplicate entries, empty handlers, broad exclusions, or stale source-smoke assertions.
- After a partial tool/edit failure, stop and inspect actual state before proceeding.

## Verification checklist

- Applicable project rules and current handoffs were read; stale conclusions were identified.
- Worktree and call-chain evidence were captured without reverting user changes.
- Only triggered conditional checks were performed; skipped checks are marked `not applicable`.
- Modern/Legacy differences, metadata ownership, and rollback status remain explicit.
- Tests, builds, APK/metadata inspection, device loading, and visible behavior are reported separately with real exit codes.
- Architecture documents were deduplicated and read back when requested.
