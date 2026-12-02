---
name: dpis-architecture-review
description: 该技能审查 DPIS 的架构重构、Viewport 资源投影、命名分层、Hook/资源投影迁移和 YukiHook Modern/Legacy 生产入口桥接，并在用户要求架构审查、目标目录、冻结规则、生成 metadata、迁移落地、崩溃恢复或安全回退时使用。
whenToUse: 当用户提到 DPIS 架构重构、Viewport source/result、跨 display episode、命名去冗余、逻辑层、文件夹结构、Hook 迁移、ResourcesImpl/ResourcesManager/ResourcesRead、资源投影分层、Modern/Legacy 入口、RuntimeCoordinator、RuntimeReplayState、HookRegistrar、YukiHook handoff、javaEntries、YukiXposedEvent、参考 Android/Xposed 仓库、Harness 崩溃恢复或架构冻结文档时使用；形成可执行的架构审查和独立决策文档，在用户要求实施时完成有边界的结构修复或入口接线，分别验收构建、入口加载、registrar family 迁移和行为回归。
---

# DPIS Architecture Review

## Steps

1. **冻结范围和行为基线。**
    - 先确认本轮是审查、文档更新，还是已授权的代码修复/生产入口接线。用户明确要求“能用就完全落地”时继续实施；默认不把
      proof 当成生产完成。若用户只要求计划或命名清单，不改生产代码、测试或目录。
    - 记录必须保持的 Hook 条件、Modern/Legacy capability 分支、资源投影目标、route
      ownership、generation、scope、display episode、诊断入口、metadata
      和设备基线。审查结论固定包含：问题、目标分层、目录/职责、迁移顺序、行为边界、未决问题、回退条件和验证状态。
    - 用户要求 Viewport 重构时，固定单向职责链：
      `source → scope → owner → target → resolution → effects → publication → observation`
      。明确每一段的唯一权威对象；原始输入、策略目标、决策结果、副作用计划、发布状态和观察数据不得互相冒充。
    - 用户只要求命名清单时不改文件；要求实施时只做最小、可回滚的结构修复。不要因 focused 测试变绿就扩大成无边界重构。

2. **恢复 Harness 状态，再开始任何写任务。**
    - 崩溃、断线或接手已有重构时，先核对存活的 agent 和任务板；不要把旧消息、旧工具返回或“可能完成”当成事实。使用当前
      Harness 提供的只读 agent/task 状态查询，并记录每项的 `id`、状态、revision、文件范围和最后结果。
    -
    若完成任务操作返回“任务已非进行中”或等价错误，不要重试完成、删除或重派该任务；改为只读读取任务状态，确认是否已经完成、取消或仍在进行，并在报告中记录操作失败及实际状态。任务板失败不等于任务完成，也不等于代码没有变化。
    - 先确认工作区和实际 diff，再恢复流程：
      ```powershell
      pwd
      git status --short
      git diff --stat
      git branch --show-current
      ```
    - 恢复后的 Viewport 重构先启动四个互不重叠的只读审查：`source/result` 边界、
      `ResourcesImpl/ResourcesManager/ResourcesRead` 三入口、状态生命周期、测试清洗与命名收尾。四份报告齐全前，不启动生产写任务，不接入
      resolver 或三条 Resources 入口。
    - 报告齐全后，生产写任务最多先拆为两个互不重叠的范围：模型/存储一组，resolver 兼容接线一组；模型闸门通过前不得开始
      resolver 接线。重构阶段不运行旧测试、不修改测试、不让旧测试约束新结构、不批量做 IDE 重命名。

3. **读取冻结文档和 handoff。**
    - 优先调用项目已有文档搜索；可用时使用
      `mnemon_document_search({query:"DPIS 架构冻结 命名 分层 目录 YukiHook 资源投影 Viewport",limit:10})`
      ，读取最新架构决策、DPIS handoff、资源投影和 Hook 路由 handoff。
    - 同时读取仓库架构文档和 `docs/` 相关文件，提取命名禁用项、职责边界、目录深度、入口关系、迁移顺序和不可改变的运行时语义。新
      handoff 优先于旧结论，但要说明改变了什么。
    - 未明确目录深度时标为未决，并在本轮明确是否采纳三段职责目录建议；不要把建议伪装成既有冻结规则。

4. **记录仓库基线。**
   在 DPIS 根目录执行：
   ```powershell
   pwd
   git status --short
   git diff --stat
   git log -6 --oneline --decorate
   git branch --show-current
   ```
   把用户已有改动当作输入，不回滚或覆盖；入口试验前记录实际 metadata、依赖和入口配置。不要用整仓 reset
   清理试验。

5. **固定外部参考。**
    - 只有用户指定参考项目时才使用它们；每个仓库放在不同临时目录，记录 URL、绝对路径和 commit。
    - 指定 commit 时分别执行 `git -C <absolute-repo-dir> checkout --detach <COMMIT>` 后记录
      HEAD；临时仓库只读，不写 CodeGraph 索引。
    - 无外部参考时记为“不适用”，不要为了形式引入仓库。

6. **读取参考项目的构建、metadata、入口和典型 Hook。**
   对每个参考目录执行，未匹配时记录“未找到”：
   ```powershell
   rg --files <ABSOLUTE_REFERENCE_DIR> | rg '(settings\.gradle|build\.gradle|libs\.versions\.toml|module\.prop|java_init\.list|scope\.list|xposed_init)'
   rg --files <ABSOLUTE_REFERENCE_DIR> | rg '(Hook|Entry|Module|Main)\.(kt|java)$'
   rg -n -S 'YukiHook|yukihook|io\.github\.highcapable|libxposed|IXposedHook|XposedModule|ModuleApplication|YukiBaseHooker|@Hook|loadApp|onHook' <ABSOLUTE_REFERENCE_DIR>
   ```
   读取相关完整片段，比较 Gradle/KSP、metadata、生命周期、反射和 Hook 注册职责，不因同一框架就复制业务目录。

7. **建立 DPIS 调用链。**
    - 代码定位、调用链和影响面优先使用 `semble`；需要代码图谱或索引时使用
      CodeGraph。用户提到代码图谱、索引或调用链时，说明入口是“设置 → 插件配置 → Codegraph”。仓库根无
      `.codegraph/` 时不要初始化。
    - Shell：`codegraph explore "<symbols or architecture question>" --path <ABSOLUTE_DPIS_ROOT>`
      ；MCP：
      `mcp__codegraph__codegraph_explore({projectPath:"<ABSOLUTE_DPIS_ROOT>",query:"<symbols or architecture question>"})`。
    - 至少查询 `AppProcessDensityProjection`、`HookExecutionPlan`/`HookExecutionPlanner`、
      `AppProcessHookInstaller`、`ModuleMain`、`LegacyModuleHook`、`RuntimeCoordinator`、
      `RuntimeReplayState`、`HookPlanRunner`、`RuntimeHookInstallRequest`、`HookRegistrar`/
      `RuntimeHookRegistrar`、`ResourcesImpl`、`ResourcesManager`、Resources read 和反射入口；Viewport
      重构还要查询 `ViewportSourceSnapshot`、`ViewportTargetWidthResolver`、
      `ViewportTargetResolution`、`ViewportResolution`、`ViewportBaselineStore`、`VirtualDisplayState`
      、marker bridge 和所有调用者。记录调用方、被调用方和在反射/框架回调处结束的动态边界。
    - 无 CodeGraph 时使用等价搜索，但报告使用了什么替代证据；不要把静态链推断成动态运行时事实。

8. **先通过 Viewport 模型完整性闸门。**
   审查或实现 Resolution/BaselineStore 时逐项核验，任一项失败都暂停 resolver 接线、三条 Resources
   入口迁移和 publication 接入：
    - 决策状态必须互不混淆并显式表示：`FRESH_SOURCE`、`ALREADY_APPLIED_RESULT`、
      `BORROWED_DISPLAY_RESULT`、`PASS_THROUGH`、`NO_DECISION`。`PASS_THROUGH` 不得与“资料不足/无法决策”的
      `NO_DECISION` 共用一个状态，不得依靠 nullable source、reason 字符串或调用者猜测语义。
    - 未知 display episode 不得用固定 `0L` 或其他默认值伪装成真实 episode；未确认 episode 时不得建立或复用跨
      episode relative baseline。episode 的未知、已确认和失效必须是显式可检查的状态。
    - result identity 至少包含 `source signature`、`result signature`、`generation`、`scope`、`episode`
      和 `provenance`。provenance 要能区分 fresh source、已应用结果、借用 display 结果、pass-through
      等来源；identity 不得只由一个宽度、nullable source 或 reason 构成。
    - baseline 只能由明确 owner 写入和读取；不得让 marker、VirtualDisplayState、resolver 私有 map 或
      publication 各自形成第二套 baseline/state。跨 resource identity、scope、generation 或 episode
      时必须有明确拒绝/失效规则。
    - 模型通过的证据应包括类型定义、构造约束、identity 比较、episode 检查和调用链；没有这些证据时报告“模型未通过，resolver
      未接线”，不能用编译通过替代闸门。

9. **执行一次完整的命名/文件清单审查。**
   当用户要求 Legacy 目录命名或 IDE 重命名清单时，必须覆盖 `app/src/legacy/java/com/dpis/module` 下
   **每一个 Kotlin 文件**，不能用“其他文件”或示例代替。先用 `semble`/CodeGraph 列出文件、声明、调用方、Modern
   对照和生成/metadata 依赖，再逐行输出如下字段：
   ```text
   文件路径 | 当前文件名 | 类型声明 | 决定（保留不改/应改名） | 精确新文件名和新类型名 | 调用方/生成文件影响 | 原因
   ```
    - `app/src/legacy/...` 已表达 flavor；`runtime/legacy`、`runtime/systemserver`、`runtime/resources`
      已表达协议/职责。内部实现不因所在 flavor 自动保留 `Legacy`。
    - `LegacyHookEntry` 是外部生成入口。若它被 `assets/xposed_init`、YukiHook 生成类名、APK metadata 或
      source-smoke 引用，默认“保留不改”，并明确这些契约必须同步检查；不要按普通职责类机械改名。
    - 已知改名示例必须在实际文件存在且声明一致时逐项列出，不能只写“相关类”：
      `LegacyResourceReadHooks.kt → ResourceReadHooks.kt`、
      `LegacyResourceWriteHooks.kt → ResourceWriteHooks.kt`、
      `LegacyDisplayHooks.kt → DisplayHooks.kt`、`LegacyFieldRewriteHooks.kt → FieldRewriteHooks.kt`、
      `LegacyTypefaceHooks.kt → TypefaceHooks.kt`、`LegacyRustProcessHooks.kt → RustProcessHooks.kt`、
      `LegacyWechatDpiHooks.kt → WechatDpiHooks.kt`。实际仓库文件不同则以当前枚举为准。
    - 每个应改名类型都必须给出精确新名、所有调用方、反射字符串、source-smoke
      路径、测试类名和生成文件影响；不得把多个类合并成一条笼统建议。每个保留项也要给出原因，例如外部入口、跨
      flavor 消歧或真实领域语义。
    - 改名后扫描旧生产类型名、旧文件名和旧测试类名；合法的 `Legacy` 语义词（如 `withLegacy`
      或外部入口契约）单独标注，不能把它们当过时类型名。

10. **Viewport 重构的职责和阶段边界。**
    - Source 只描述 Android 当前提供的事实；Scope/Owner 判定适用范围和唯一写入者；Target
      只表示策略计算出的目标；Resolution 只表示一次 source-to-result 决策及其 identity；Effects
      只描述待执行副作用；Publication 只负责一次发布；Observation/diagnostics 只记录事实和 marker。
    - 分别审查 `ResourcesImpl`、`ResourcesManager`、ResourcesRead
      三条入口，列出每条入口的读取、决策、写入、发布和短路边界。不能让三入口分别重算同一策略、分别持有
      baseline、分别发布同一结果。
    - 分别审查状态生命周期：generation 创建/递增/失效、resource identity、scope episode、display
      episode、settled target、marker import/export 和跨进程恢复。每个长期状态必须有唯一 owner 和清晰失效条件。
    - 第一阶段只建立模型和状态 owner；第二阶段再迁移 coordinator/resolver；第三阶段才迁移 Resources
      三入口和 publication；每阶段先静态审查和 `git diff --check`，必要时只做编译，不运行旧测试。
    - 新建类型遵循包上下文下的短命名，例如 `SourceSnapshot`、`TargetSpec`、`Resolution`、
      `RuntimeRecord`、`BaselineStore`、`DisplayState`；不要继续制造 `ViewportViewport...` 或重复
      flavor/包路径的长名。既有类型的大规模 IDE 重命名放在实机验证后统一收尾，并输出旧名到新名清单。
    - 结构重构阶段不运行旧测试、不修改测试实现，也不让旧测试反向定义新结构。先完成双 flavor
      构建、授权设备实机验证及 QQ 冷启动/首次小窗/小窗内调整尺寸等相关行为验证，再清洗、合并或删除测试。

11. **Java 测试转 Kotlin 的收尾规则。**
    若本轮触及 `.java` 测试，转换前读取完整文件和末尾辅助类型，保持包名、测试 source
    set/flavor、测试方法、断言、stub、构造行为和反射字段名。特别保留 `mInfo`、`mCurConfig`、
    `mOverrideConfig` 等字段名；不要把反射覆盖改成 Kotlin 属性猜测，也不要改变测试行为。转换后确认旧
    `.java` 已移除、`.kt` 位于同一 source set，并扫描包名和类名引用。

12. **分别审查重复安装、重复改写和正常多 identity。**
    先用调用链/CodeGraph，再看实现、旧 commit 和测试：
    - 同一 flavor/入口注册两次是“重复安装”；同一 Resources identity 已写入 `ResourcesImpl.mMetrics`
      /stored settled state 后被 ResourcesRead decision miss 二次改写是“同一回调二次改写”；不同
      identity、scope 或 generation 的正常处理不是重复。
    - 明确 `AppProcessDensityProjection` 的 baseline/projection/rejected memo 唯一 owner；
      `ResourceProjectionRegistry` 不得反射 `mResourcesImpl`；publication 不得成为第二套 state/route
      owner；所有 stored `mMetrics` 写入路径通过唯一 writer；coordinator 只编排顺序。
    - 最小修复优先消费已有 `ResourcesImpl.mMetrics`、`ResourcesImplStoredMetrics` 或 settled
      state；一致时短路并返回同步对象，不能因为一次 miss 关闭整个 ResourcesRead 或从 getter
      参数重算已确定目标。保留创建期写入、读取 fallback、window/display scope、generation 和 marker。
    - 报告必须分别记录 focused 测试、source-smoke/结构残留检查、完整双 flavor suite 和设备行为；不要以
      focused 绿色替代其余证据。检查旧包名、旧 owner、旧反射入口、旧类型名、调用者和 source-smoke 锚点。

13. **核对 DPIS 与参考工具链。**
    逐项形成版本表：Gradle、AGP、Kotlin、KSP、YukiHook Core/Compiler。列出当前 DPIS 值、历史 proof
    值、参考仓库值、来源文件/commit、差异和影响。证据中的历史组合为 Gradle 9.9.1、AGP 9.5.2、Kotlin
    2.4.21、KSP 2.3.12、YukiHook 1.5.1，但不能把历史值写成当前值。检查 `gradle/libs.versions.toml`、
    `app/build.gradle.kts`、wrapper 和参考项目实际声明；失败归因到解析、版本组合、API、注解或
    metadata，不直接归因于 YukiHook 本身。

14. **审查 YukiHook contract、入口桥接和 family 边界。**
    读取 `references/yukihook-production-bridge.md`，再按实际源码核验：
    1. Shared coordinator/registrar 只接收 framework-neutral event；contract 可编译不代表 API 能执行。
    2. `PackageParam` 不能强转或伪造成现有 `HookPlanRunner` 所需的 libxposed `XposedInterface`；缺口按具体
       family 登记。
    3. Modern 使用合法 `@YukiHookLibXposedEntry`，用 `javaEntries = [ModuleMain::class]` 承载真实业务
       entry，处理 wrapper `hotReload=AUTO` 冲突；禁用值必须从当前注解声明或源码读取，不猜枚举名。
    4. Legacy 使用合法 `@YukiHookXposed82Entry`，在实际 `onHook()` 中通过 `YukiXposedEvent` 分别转发
       `initZygote` 和 `handleLoadPackage` 到既有 `LegacyModuleHook`；不能空实现，不能只改
       `entryClassName`。逐项记录 handler 实例、参数、时序和幂等性。
    5. 入口桥接、registrar family 迁移、设备加载和行为回归是四个状态，不互相替代。桥接成功不表示所有
       family 已迁移。

15. **核验生成物、metadata、manifest 和回退。**
    - 先读取当前实际入口与手工 metadata：
      ```powershell
      rg -n -S 'ksp|yukihook|YukiHook|libxposed|xposed' gradle/libs.versions.toml app/build.gradle.kts
      rg --files app/src | rg '(xposed_init|java_init\.list|module\.prop|scope\.list|AndroidManifest\.xml)$'
      rg -n -S 'xposedminversion|xposedmodule|xposedsharedprefs|xposedscope|tools:replace|tools:remove' app/src --glob AndroidManifest.xml
      ```
    - 编译生成物后用
      `rg --files app/build/generated/ksp app/build | rg '(java_init\.list|module\.prop|scope\.list|xposed_init|YukiHookXposedInit|AndroidManifest\.xml|manifest.*report)'`
      找实际路径，再逐个读取 Modern `java_init.list`、`module.prop`、`scope.list`、Legacy `xposed_init`
      、生成 wrapper、merged manifest 和最终 APK 中的对应文件。不能因旧路径未命中就说生成物正确，也不能说“无法读取”后仍宣布完成。
    - 允许 Compiler 设计的 Modern wrapper 加 `ModuleMain` 两项链；重复判据是手工与生成 metadata 并存、旧
      handler 被独立再次声明或同一 callback 多次安装，不是 metadata 行数。
    - 处理 manifest 合并和旧手工 metadata 测试断言：将断言迁移到唯一
      owner、scope/API、真实接线和生成物契约，不删除安全断言掩盖风险。APK 核验独立于源码和 generated 目录。
    - 接线/manifest 变更后实际执行并保存真实退出码：
      ```powershell
      .\\gradlew.bat :app:compileModernDebugKotlin :app:compileLegacyDebugKotlin --no-daemon --no-configuration-cache
      .\\gradlew.bat :app:testAllDebugUnitTests :app:assembleModernDebug :app:assembleLegacyDebug --no-daemon --no-configuration-cache
      ```
      失败时读取首个失败任务和完整错误；恢复本轮相关的唯一已知可用入口，保留已验证的 Runtime/contract
      改动，不整仓回滚。

16. **按职责分类并控制目录深度。**
    - Hook 基础设施只负责框架注册、反射、回调转换和 handle；不拥有 projection、route、generation 或业务状态。
    - Entry/Integration 只负责框架生命周期和 flavor 选择；不计算资源目标或持有长期业务状态。
    - Framework-neutral Runtime 的 `RuntimeCoordinator`/`RuntimeReplayState`
      负责事件、重放、system-server/app-process 安装尝试、classloader identity、package-ready、hot reload
      和 capability fallback，不引用框架回调类型。
    - Registrar contract 只表达 package/process/scope/capability/安装意图；不持有 `PackageParam`、不重算
      Domain 规则、不伪装入口。
    - Domain 负责 viewport/font/resource projection 规则、目标和 mutation policy；Runtime
      负责配置、route、generation、settled target 和时序；platform 负责 `ResourcesImpl`、
      `ResourcesManager`、`Configuration`、`DisplayMetrics` 的读写/反射；diagnostics 只负责 marker 和快照。
    - `Module`、`Adapter`、`Coordinator` 必须对应真实职责；避免 `Manager`、`Helper`、`Utils`、`Common`
      桶名和重复 `Dpis`/`Yuki` 前缀。
    - 目录从 `com/dpis/module` 起建议不超过三个职责目录段，source set 不计入；超限需说明新
      owner、依赖方向和删除/合并条件。临时兼容层写出删除条件，不为命名永久新增 alias 或空目录。

17. **写入独立架构文档。**
    创建前用 `mnemon_document_search` 查重；文档应包含证据、决策、目标目录、迁移顺序、唯一 owner、具体
    blocker、回退、未决问题和验证计划。可用时调用：
    ```text
    mnemon_document_create({title:"DPIS 目标结构：命名与逻辑层冻结规则",description:"记录命名去冗余、目录深度、职责边界、Viewport source/result 模型闸门、生产入口桥接、分阶段验收和回退条件。",sourcePaths:["<ACTUAL_SOURCE_PATH_1>"],content:"<COMPLETE_PLAIN_TEXT_DOCUMENT>"})
    ```
    失败时用同一完整正文改为纯文本/缩进格式重试，报告原始错误和真实保存状态；不要删减证据或整体回滚。

18. **完成验证并分层报告。**
    - **构建与打包**：命令、真实退出码、失败任务、生成 metadata、manifest 和 APK 结论。
    - **设备入口加载**：当前设备、flavor、实际加载链、重复执行检查；设备不可达时明确未验证。ADB
      设备验证按仓库授权流程执行，不沿用历史在线假设。
    - **registrar family 迁移**：逐 family 列已迁移、仍由旧 handler 桥接、底层 API、失败语义和未完成原因。
    - **行为回归**：创建期/读取期资源、Modern/Legacy、system_server/app、window/display
      scope，以及必要的加载/滚动/交互过程；Viewport 至少区分冷启动→首次小窗和小窗内调整尺寸，单次成功不能覆盖所有路径。
    - **命名收尾**：完整文件清单、旧类型/文件/测试名扫描、source-smoke 路径、`git diff --check`
      真实退出码；Java→Kotlin 的包名、source set、反射字段和测试行为保持证据。
    - **回退状态**：当前实际生效入口、是否恢复手工 metadata、临时桥接删除条件。
    - **模型闸门**：明确列出五种 Resolution 状态、未知 episode 处理、完整 result identity 和 resolver
      接线是否获准。若模型未通过，只能报告阻塞，不能宣称入口迁移完成。
    - 只有用户请求范围内的必要层次均有证据，才能宣称完成；构建通过但未实测时写“已构建并打包，入口加载/行为待验证”。

## Pitfalls

- 先改目录后读冻结文档；应先固定规则和调用链。
- Harness 崩溃后把旧 agent 消息当成当前状态；必须先读 agent/task 状态和工作区 diff。
- 任务板提示任务已非进行中后重复提交完成或删除；应停止破坏性操作，只读确认实际状态并记录失败。
- 四个只读审查未完成就启动生产写任务，或在模型闸门未通过时接入 resolver/Resources
  三入口；必须先收齐报告、再分离模型/存储与 resolver 接线范围。
- 把 `PASS_THROUGH` 和 `NO_DECISION` 合并，依赖 nullable source 或 reason 字符串猜状态；模型必须有五个互不混淆的显式状态。
- 把未知 display episode 写成 `0L` 或其他默认值；这会把未知状态伪装成真实 episode 并污染跨 episode
  baseline。
- 只用宽度或 generation 作为 result identity；identity 必须同时覆盖 source/result
  signature、generation、scope、episode 和 provenance。
- 把 flavor 目录信息、runtime/协议职责信息和类名信息混为一谈；不要所有 `Legacy` 前缀一概保留或一概删除。
- 只说“其他类改名”而不列每个文件、声明、精确新名、调用方和生成影响；IDE 清单必须逐项可执行。
- 把 `LegacyHookEntry` 当普通内部类改名；它可能是 `assets/xposed_init`、生成类名、APK metadata 和
  source-smoke 的外部契约。
- 改名后只跑编译，不修 source-smoke 路径、测试类名、反射字符串和归档引用；必须区分生产残留、测试契约、文档历史和合法入口名。
- Java→Kotlin 时改变包名/source set、丢失 stub/断言或重命名 `mInfo`、`mCurConfig`、`mOverrideConfig`
  ；反射字段是测试覆盖 system-server 行为的一部分。
- 重构阶段运行旧测试、修改测试或让旧测试定义新结构；先做生产边界、构建和授权设备实测，实测通过后再按行为不变量清洗测试。
- Gradle warning 截断输出后凭工具 `ok` 宣布通过；必须保存日志、读取尾部和测试
  XML，并报告真实退出码、测试计数、失败任务/测试。
- 把 generated Modern wrapper 加 `ModuleMain` 直接判成重复；先查 metadata 所有权、callback 链和 Hook
  安装次数。
- 把 `PackageParam` 伪装成 `XposedInterface`，或用空 `onHook`/空对象吞掉请求；缺口按 family
  记录并保留唯一有效入口。
- 只看源码不核验 KSP 生成物、merged manifest 和 APK；“无法读取产物”不能与“已完成桥接”同时成立。
- 参考仓库能编译就复制版本；必须逐项核对 DPIS 当前 Gradle/AGP/Kotlin/KSP/YukiHook，并说明差异。
- 把构建、入口加载、registrar family 和行为回归混成一个完成状态；focused 测试或一次设备成功都不足以证明全部迁移。
- 资源审查只写“可能重复”而不区分重复安装、同 identity 二次改写和不同 identity 正常写入；必须引用迁移前后代码和调用链。
- 因一次 decision miss 关闭整个 ResourcesRead；优先消费 `mMetrics`/stored settled state，保留必要
  fallback。
- 改名或 focused 测试通过后忽略重复 owner、平台反射越界、混合 coordinator、旧包名和 source-smoke
  残留；这些必须登记为债务或阻塞。
- 编辑、依赖或文档操作部分失败后假设全部成功；重读实际 diff，精确撤销未验证试验，保留已验证改动。

## Verification

1. 已读取最新冻结文档和 handoff，并说明旧结论是否被新证据改变。
2. Harness 崩溃恢复先有 agent/task 状态和工作区基线；任务板失败时没有重复破坏性操作，并报告了实际任务状态。
3. Viewport 四个只读切片分别覆盖 source/result、三条 Resources 入口、状态生命周期和测试/命名收尾；生产任务拆为模型/存储与
   resolver 接线两个不重叠范围，且在审查完成前未接入入口。
4. Resolution 明确包含 `FRESH_SOURCE`、`ALREADY_APPLIED_RESULT`、`BORROWED_DISPLAY_RESULT`、
   `PASS_THROUGH`、`NO_DECISION`，状态没有依赖 nullable source 或 reason 字符串猜测。
5. 未知 display episode 未被默认值伪装；没有在未知 episode 上建立或复用跨 episode baseline。
6. result identity 实际包含 source signature、result signature、generation、scope、episode 和
   provenance；模型未通过前没有 resolver/Resources 接线。
7. 使用 semble 或 CodeGraph 建立了调用链；CodeGraph 配置提示为“设置 → 插件配置 → Codegraph”，无索引时未初始化。
8. 明确基础设施、Entry、framework-neutral Runtime、contract、adapter、Domain、platform write 和
   diagnostics 的依赖方向及唯一 owner。
9. Legacy 命名审查逐一覆盖目录内全部 Kotlin 文件；每项都有保留/改名、精确名称、原因、调用方和生成/metadata
   影响。外部 `LegacyHookEntry` 与 `xposed_init` 契约已单独保护。
10. Java→Kotlin 收尾保留包名、source set、测试行为和 `mInfo/mCurConfig/mOverrideConfig`
    等反射字段；source-smoke、测试类名、旧生产类型名和旧文件名扫描均有实际结果。
11. `git diff --check`、Modern/Legacy 焦点测试和完整日志均有真实退出码；报告包含 Gradle
    最终摘要、测试计数、失败任务/测试，未依据 warning 截断输出下结论。
12. 资源审查明确区分三类重复/正常写入，引用重构前后代码；focused、source-smoke/结构残留、完整双 flavor
    suite 和设备行为分开记录。
13. DPIS 与参考项目的 Gradle、AGP、Kotlin、KSP、YukiHook 版本逐项核对，差异和影响有来源；未把 proof 失败泛化为
    YukiHook 不兼容。
14. Modern 使用 `javaEntries = [ModuleMain::class]` 并处理 wrapper hot reload；Legacy 使用合法
    Xposed82 entry 和真实 `YukiXposedEvent` lifecycle 转发；没有伪造 `PackageParam` 或空入口。
15. 实际读取 KSP 的 `java_init.list`、`module.prop`、`scope.list`、Legacy `xposed_init`、生成源码、merged
    manifest 和 APK；区分设计中的 wrapper+业务 entry 与真正重复 metadata。
16. 实际运行 `:app:testAllDebugUnitTests :app:assembleModernDebug :app:assembleLegacyDebug`
    （若涉及桥接），记录退出码；失败时恢复唯一有效生产入口并保留已验证结构改动。
17. 构建与打包、设备入口加载、registrar family 迁移、行为回归和回退状态分别有通过/部分完成/未验证/失败结论；未验证项没有被宣称完成。
18. 独立架构文档已查重、写入并回读；写入失败时保留完整等价正文并报告真实状态。
