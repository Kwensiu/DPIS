# Konsist 架构检查

DPIS 将 Konsist 用作 Kotlin 源码的架构测试。测试在独立的 JVM 模块中运行，扫描 `app/src/main/java`、`app/src/debug/java`、`app/src/modern/java` 和 `app/src/legacy/java`；Konsist 不进入 APK，也不会扫描 Java 源码、Android 资源或运行时行为。

App 的 Android `namespace`、`applicationId` 和 Kotlin 源码包现统一为 `io.github.kwensiu.dpis`。Quick Settings Tile 服务也以新包 FQCN 注册。

当前依赖是 Konsist `1.0.0-beta.1`。这是 GitHub 当前最新发布版本；Kotlin/JVM 插件与 DPIS 使用同一 Kotlin 版本。升级时先读对应版本的迁移说明并运行架构测试。

架构测试由独立 JVM 模块 `:architecture-tests:test` 运行。Gradle 中，`:app:check` 和 `:app:testAllDebugUnitTests` 都依赖该任务；`.github/workflows/ci.yml` 的单测 job 也会在两个 flavor 单测前独立运行 `:architecture-tests:test`，因此新增架构边界会直接阻断 CI。不要假定其他 Gradle 聚合任务会被 workflow 间接执行。

新增边界规则前，先确认它表达的是 DPIS 已决定的职责，而不是把当前目录结构误当作目标架构。

## 当前强制规则

- Kotlin 包声明必须与源码目录一致。
- App Kotlin 生产代码必须位于 `io.github.kwensiu.dpis` 命名空间。
- shared UI（`ui/appicon`、`design`、`dialog`、`editor`、`interop`、`workspace`）禁止导入 feature UI。Wear 的跨页面装配与 root UI 的宿主职责单独审查。
- feature UI → 其他 feature UI、UI → runtime 按文件路径与完整 import 集合精确比对。新增、删除和替换都会触发检查。消除依赖时同步删除对应基线项；当前 runtime UI → feature UI 仅保留 RuntimeLaunchSession 的进程操作装配基线。
- `main`、`debug`、`modern`、`legacy` 四个物理源码集必须非空；main/debug 不得导入或声明 flavor-only runtime 适配器，modern/legacy 不得导入或声明对方的 flavor-only runtime 包或入口类。
- root `ui` 只能包含 shell 和已登记的共享 UI 直接子包（`appicon`、`design`、`dialog`、`editor`、`interop`、`wear`、`workspace`）；feature screen 必须位于所属 feature 的 `ui` 包。
- 非 `runtime.ui` 的 runtime Kotlin 代码不得导入 UI；`runtime.ui` → feature UI 依赖必须按精确文件/import 基线登记并接受审查。

测试分别从四个物理源码根目录扫描 Kotlin 文件：`app/src/main/java`、`app/src/debug/java`、`app/src/modern/java`、`app/src/legacy/java`。这已覆盖三个 Android source set 与共享的 Debug build-type source set，不依赖合并变体或 Konsist 默认 scope。Flavor 规则按 source root 判断，避免 modern/legacy 中相同包名造成误判。两个 flavor 的编译仍由现有构建 job 覆盖。Konsist 只分析 Kotlin，因此 Java flavor 入口、反射/JNI 契约、资源和实际 hook 效果继续由编译、行为测试及设备证据检查。

## 依赖治理进度

| 边界 | 初始文件数 / import 数 | 当前文件数 / import 数 | 剩余职责 |
| --- | --- | --- | --- |
| shared UI → feature UI | 3 / 3 | 0 / 0 | 已删除临时基线，直接禁止反向依赖 |
| UI → runtime | 10 / 16 | 5 / 8 | 仅保留字体库、Quick Config、进程通知与主启动会话的 runtime 入口，由专属 workflow host 持有 |
| feature UI → 其他 feature UI | 17 / 35 | 10 / 20 | 剩余为页面组合与宿主装配：app list、模板、onboarding、Quick Config、设置与更新；`WechatDpiHelp` 仍由 Main host 注入，不保留 appconfig UI → quirks UI |
| runtime UI → feature UI | 2 / 3 | 1 / 2 | `RuntimeLaunchSession` 仍负责进程操作装配；该跨边界依赖按精确文件/import 基线锁定，runtime reload notice 留在 `runtime.ui`，shell 注入显示回调 |

- 备份恢复由 `ConfigBackupFactory` 为 Settings 与 Onboarding 组装。提交成功后清理同一用户已删除的包属性，恢复失败或回滚时禁止发布快照。Settings 继续处理待授权 scope，安全模式和日志调试的同步独立治理。
- 批量配置由 `AppListBatchConfigOperations` 负责存储、属性同步与快照发布。`AppListBatchActionCoordinator` 负责选择状态与结果展示，宿主只负责装配。
- 编辑器的共享尺寸和形状由 `ui/editor/EditorUiTokens` 提供。应用配置和模板各自保留专属样式。主题存储和 Wear 页面聚合按各自职责治理。
- app-process 安装策略已内联到 `RuntimeInstallPlanner`，行为测试由 app JVM 测试覆盖。`app/displaytool` 分支的 `HookRuntimePolicy` / `AppProcessHookInstaller` 属于独立显示工具，与 DPIS 策略无关。

## 重构如何完整推进与查看进度

架构治理分阶段跟踪，不要求分支先发布才能开 Issue。总 Issue 用来记录长期路线图；具体切片只有进入近期可执行范围时才开独立 Issue，较大边界可拆成子 Issue。Issue 表示工作状态，不表示代码已经发布：未开始时保持待办；本地开始后标为进行中，并注明分支/改动尚未发布；创建 PR 后补 PR 链接。若还没有可执行切片，不预先创建一批空 Issue，也不把未发布的本地改动描述成已交付。

具体切片的 Issue checklist 是进度账本，聊天记录和临时 todo 不作为完成凭据。开始时写清边界与调用方、预期消除/保留的依赖、受影响的测试、Konsist 基线变化和完成条件。进行中只勾已验证的步骤，并记录当前阻塞和下一动作；分支尚未发布时直接说明“本地进行中，PR/提交链接待补”。

切片只有满足以下条件才标记完成：

1. 目标调用链和状态所有权已核对，调用方没有把依赖简单搬家。
2. 实现、直接调用方、相关行为/source smoke 测试和开发文档已同步；没有临时 shim、重复实现或过时基线。
3. 相关行为测试、`:architecture-tests:test` 和受影响 flavor 的最小构建/测试通过；设备行为涉及运行时 hook 时，补上项目要求的真实设备证据。
4. Issue 记录实际执行的检查和结果，变更按范围提交；之后才关闭切片并更新总路线图。

总 Issue 用开放/进行中/完成状态和未完成 checklist 表达进度。每个完成项应指向对应 PR/commit 与验证结果；每个未完成项标出下一动作或阻塞者。这样可直接回答“已完成什么、还差什么、卡在哪里”。架构债务基线数量只作为辅助指标：删掉 import 必须确认职责迁移真实完成，不能单独用数字下降代表重构完成。

## 中途插曲如何处理

发现的额外问题先写成一条简短记录：现象与证据、是否阻塞当前切片、建议处理者/下一步。若它不是当前切片完成所必需的工作，单独开关联 issue（若属于现有总 Issue 范围则作为子项），记录后回到当前 checklist；不要临时扩大代码改动。若插曲阻塞当前验收，则标记“阻塞”，写明依赖的决定或任务，并暂停受影响部分，不要把它记成已完成。

解决插曲时在其 issue 中记录决策、代码/文档链接、验证命令与结果，再关闭它，并在主线 issue 的对应 checklist 留链接。若调查后确认无需修复，也记录证据和理由后关闭。这样旁支有清晰起点和关闭条件，主线进度不会被聊天上下文或记忆取代。

### 维护 flavor 和 CI 门禁

Flavor 规则按 main、debug、modern、legacy 四个 source root 独立执行，同时约束声明归属和 import 方向：禁止 main/debug 声明或依赖 flavor-only runtime 适配器，并禁止 modern/legacy 声明或依赖对方的 flavor-only runtime 包或入口类。声明归属按源码包和入口声明判断，不依赖工作区绝对路径或入口文件名。新增 flavor 适配器时，应先判断它是否真的属于对应 source set；不要为了通过规则把公共契约复制到两个 flavor。

`.github/workflows/ci.yml` 的单测 job 已独立运行 `:architecture-tests:test`，使基线比较成为 CI 阻断项。保留现有 Modern/Legacy 单测调用；`testAllDebugUnitTests` 仍是本地聚合入口，不是 CI 依赖前提。

## 完整规则路线图

### 立即强制

1. Kotlin 包路径与物理目录一致。
2. Kotlin 生产代码位于 `io.github.kwensiu.dpis` namespace。
3. 四个生产 Kotlin source root（main、debug、modern、legacy）非空。
4. flavor-only runtime 适配器只在所属 source set 声明和引用。
5. 禁止 shared UI、runtime UI 导入 feature UI；feature UI → 其他 feature UI 和 UI → runtime 按精确基线检查。
6. root `ui` 直接子包仅承载已登记的共享职责；允许其内部嵌套包和 root shell，不允许借新增 feature 子包绕过所有权规则。
7. 非 UI 的 runtime 代码禁止导入 root UI 或 feature UI；`runtime.ui` 可以使用共享 UI。

### 先重构、后强制

1. 对跨 feature UI 引用逐项确定共享组件、工作流和装配位置，保留确有需要的 feature API。
2. 通过窄接口和装配边界迁移 UI 中的 runtime 工作，检查实际调用者及行为测试后再删除基线项。

### 暂缓规则

1. `config`、`domain`、`policy` 的全面框架纯度或单向分层。当前 config 同时包含 stores/codecs，policy 分布在多个 package，宽泛命名规则会制造误报。
2. root `ui` 对所有 feature 的对称禁止。root `ui` 同时包含 shell、shared chrome 和 Wear 装配；应按具体子包和职责治理。
3. Java、资源、Compose scaffold 使用和实际 hook 效果的 Konsist 规则。它们应由 Java/资源/source smoke/行为/设备检查覆盖。


## 当前落地进度

| 切片 | 当前状态 | 验收与剩余事项 |
| --- | --- | --- |
| 包名与目录统一 | 源码迁移完成 | App、baselineprofile、架构测试和 JNI 同步到 `io.github.kwensiu.dpis`；旧 Tile 兼容类已删除。Modern、Legacy Debug 构建通过；Release 收缩构建因缺少 `DPIS_RELEASE_STORE_FILE`、`DPIS_RELEASE_STORE_PASSWORD`、`DPIS_RELEASE_KEY_ALIAS`、`DPIS_RELEASE_KEY_PASSWORD` 未能执行，设备加载仍待验证 |
| Konsist 架构门禁 | 已接入 | 包路径、生产命名空间、source set 导入与声明隔离、root UI 所有权、runtime/UI 方向和精确依赖基线；正反例回归测试验证规则的拦截边界 |
| InstalledAppCatalog 所有权迁移 | 本地提交完成，发布数据待刷新 | 核心与数据来源位于 `applist`；UI session 和模板调用方已迁移，旧 coordinator 测试已清理。相关架构测试、双 flavor 全量单测和 Debug 构建通过。四个跟踪的 Release baseline profile 仍含旧描述符，刷新阻塞项见下表。 |
| AppConfig 对 WeChat DPI help 的依赖反转 | 本地提交完成 | Gateway 改为接收 host action，去除 appconfig UI 到 quirks UI 的直接依赖；Konsist feature-UI 基线同步减少 1 个文件 / 1 条 import。Modern 与 Legacy 定向测试、架构测试及双 flavor 完整单测通过。 |
| Settings、引导、备份与批量配置所有权 | 本批职责迁移完成 | 恢复发布、排队 readiness、回滚和批量操作由对应 coordinator 持有；相关行为测试随双 flavor 单测通过 |
| 编译器警告清理与回归覆盖 | 本地验证通过，待评审及提交 | 双 flavor 单测全部通过；修复严格编译暴露的问题，并恢复 `VirtualDisplayOverrideTest` 中三处 scaled-density 断言。YukiHook 生成源码仍产生已记录的冗余可见性 warning |
| Android Debug Lint 存量治理 | 本地门禁已通过 | 2026-12-19 最终双 flavor 检查中，Modern 与 Legacy Debug Lint 均为 0 issues；此前发现的资源、存储、runtime、Compose/API 问题已按边界修复。不得新增宽泛 suppress 或 baseline 来掩盖 |
| Konsist UI 架构依赖治理 | 本轮 owner 迁移完成并通过验收 | 同步了启动通知、设置同步、Quick Config 运行时/进程动作、字体库与更新权限流程的归属；当前精确基线为 shared UI → feature UI 0/0、UI → runtime 3/6、feature UI → feature UI 10/20、runtime UI → feature UI 0/0。`architecture-tests:test`、`:app:testAllDebugUnitTests`、`:app:assembleModernDebug` 与 `:app:assembleLegacyDebug` 均通过。验收备注：复用 Gradle daemon 的首轮 KSP 编译报 `lookups.tab is already registered`；单独 KSP task 与最终全量检查在单次 daemon 模式通过，根因未确认，未增加生产代码抑制或缓存绕过 |
| `runtime-install-policy` 删除 | 已完成：策略并入 `RuntimeInstallPlanner` | 独立模块仅有 app 一个消费者；策略和行为测试已归入 app，删除了 settings include、Gradle 依赖和子模块。`app/displaytool` 不承载该策略，未将其误作替代实现。 |
| `runtime-probe` 合并 | 由 `app/displaytool` 承载 | 使用 Companion Display Tool 现有的 Runtime probe 面板；主工程不再构建独立探针 APK。测试目标改为 `io.github.kwensiu.dpis.displaytool`，迁移步骤见 [Runtime Probe](runtime-probe-apk.md)。 |
| 共享对话框包合并 | 统一到 `ui.dialog` | 文本输入、消息与确认对话框共用一个目录；调用方、Compose 仪器测试和字体库源码冒烟测试使用同一路径。 |
| InstalledAppCatalog 重构后 baseline profile 刷新 | 阻塞：需合规 API 33+ AOSP/Google APIs 模拟器 | Modern、Legacy 的 `baseline-prof.txt` 与 `startup-prof.txt` 均为跟踪的 Release 输入，仍包含旧 `InstalledAppCatalogCoordinator` 描述符。使用 dedicated API 33+ AOSP/Google APIs emulator（normal non-root shell/adbd）执行 `:app:generateModernReleaseBaselineProfile` 与 `:app:generateLegacyReleaseBaselineProfile`，再验证 Release；禁止手改生成文件。当前唯一 ADB 设备为 API 37 的 PJZ110（`100.73.133.83:5555`），既不是要求的专用模拟器，也不在授权 `192.168.5.*` 网段；上述两个命令均未执行，四个跟踪 profile 文件未改。 |

2026-12-17 当前工作树验证：Legacy Debug 2,522 项单测、Modern Debug 2,531 项单测全部通过；8 项架构测试及两个 flavor 的 `ConfigBackupCodecSourceSmokeTest` 通过；双 flavor 的 `VirtualDisplayOverrideTest` 定向测试通过。Modern Debug Lint 失败（423 errors、72 hints），Legacy Debug Lint 失败（426 errors、72 hints）；两者均包括 AndroidX lifecycle 自定义 lint API 不兼容问题及存量源码/资源问题。新增的 `DpisLogParserTest` 9 项定向测试通过，解析器保留 ASCII 控制字符清理语义。Release 签名构建、安装升级、框架入口加载和 native 回调的设备验证仍未完成。

2026-12-19 进度快照：`compileModernDebugKotlin` 与 `compileLegacyDebugKotlin` 通过；`StringResourceParityTest`、`BatchScopeRequestCoordinatorTest`、`QuickConfigSourceSmokeTest` 在两个 flavor 的定向测试通过。最终双 flavor 检查中，Legacy Debug 2,527 项、Modern Debug 2,536 项单测全部通过，Modern 与 Legacy Debug Lint 均为 0 issues。

## 质量工具的职责与接入顺序

工具提供可执行的约束，具体架构仍需由真实调用链、状态所有权和项目契约决定。官方默认配置可作为起点；DPIS 的例外必须有具体理由，不把所有建议都升级成强制规则。

当前编译链为 Kotlin 2.4.21、AGP 9.5.3，Konsist 为 1.0.0-beta.1。独立架构测试、双 flavor 单测和 App Lint 仍是当前质量门禁；此前接入的 JaCoCo/Sonar 已退役，不再作为当前任务、CI 或发布验收要求。App 与架构测试模块已启用 `allWarningsAsErrors` 和 `extraWarnings`，App Lint 已配置 `abortOnError` 和 `warningsAsErrors`。CI 同时运行 Modern 与 Legacy Debug Lint；2026-12-17 两者的本地检查均报告存量错误，当前错误数量应以最新任务或 CI 日志为准。其余门禁按下表逐项推进，并核对实际 task 依赖和 workflow 触发条件。

YukiHook 生成的 KotlinPoet 源码带有显式 `public`，会触发 `REDUNDANT_VISIBILITY_MODIFIER`。当前生成器没有对应配置入口，App 模块通过 `-Xwarning-level=REDUNDANT_VISIBILITY_MODIFIER:warning` 保留该诊断输出。此例外按诊断类型作用于整个 App 模块，也会覆盖手写代码中的同类警告。生成器支持额外警告或停止生成冗余修饰符后，应移除该选项并重新验证双 flavor。现有运行时逻辑对 `DisplayMetrics.scaledDensity` 的必要读写使用局部弃用抑制，并在源码中说明字体比例推导、投影或恢复的用途。

| 工具或机制 | DPIS 中的职责与决定 | 验收重点 |
| --- | --- | --- |
| Kotlin 编译器 | App 与架构测试模块已开启 `allWarningsAsErrors` 和 `extraWarnings`，按实际编译任务覆盖生产代码、flavor 和测试代码 | 修正实际诊断；生成代码例外必须记录来源、作用范围和移除条件 |
| 返回值检查 | 与额外警告分开评估 `-Xreturn-value-checker` 及 `@MustUseReturnValues` / `@IgnorableReturnValue` 契约 | `-Wextra` 本身不能承诺拦截所有遗漏的 `Result`、`Flow` 或构建结果；在小范围验证适用性，再决定标注与范围 |
| Android Lint | Modern 与 Legacy Debug 均由 CI 显式检查，启用 `abortOnError` 和 `warningsAsErrors`；历史检查两者均有存量错误 | 分清 Debug 与 Release 证据；以当前 CI/任务日志判断门禁状态；保留有依据的 MissingTranslation 策略，不全局忽略新问题 |
| ktlint | 用官方规则与 `.editorconfig` 统一格式，作为唯一格式规则来源 | 一次性格式调整独立成切片，避免与行为重构混合；若采用 detekt 的 ktlint wrapper，不再重复安装另一套同职责门禁 |
| detekt | 用官方推荐配置检查复杂度和代码异味，结合 Compose 与 runtime 边界评估规则 | 核对实际版本与 Kotlin/AGP 的兼容矩阵；存量问题分类治理，必要的精确基线只能收敛，不能用全局阈值放宽掩盖复杂度 |
| Konsist | 继续约束 Kotlin 包、source set 和已定义的依赖边界 | 先完成职责迁移，再清除精确债务基线；规则通过不能单独证明解耦完成 |
| ABI 校验 | 暂不为整个 Android app 冻结所有 public 符号；若抽出真正对外发布的 JVM 库，优先评估 Kotlin 内建 ABI 校验 | Android Manifest、Xposed 元数据、反射、R8 和 JNI 契约单独验收；`.api` 快照不能取代它们 |
| 覆盖率 | 不设已退役的 JaCoCo/Sonar 接入要求；按目录契约保护可测领域逻辑，后续如需覆盖率方案再单独评估 | 覆盖率工具不等于 PR 差异覆盖率方案；需要另行确认改动行映射、报告与 CI 集成，不能直接宣称已有差异门禁 |
| PIT | 后续选一个纯 JVM 解析器或策略做小范围变异测试试点 | 人工判断 surviving mutant 的业务意义，再决定阈值；不立即扫描全部 Android/runtime 代码 |
| ArchUnit 与人工审查 | 混编边界确有 Konsist 覆盖缺口时再评估字节码规则，人工审查继续负责生命周期、所有权和跨进程契约 | 不同时引入两套表达同一架构规则的检查；AI review 不代替构建、行为测试或设备证据 |

落地顺序为编译器警告与双 flavor Lint、格式与静态分析、逐个架构债务切片、覆盖率方案（如重新引入）和变异测试分别评估。将耗时可控且稳定的检查接入本地聚合任务，并在 CI 显式调用相同任务。不要假定已有 `:app:check` 会执行所有独立模块测试、所有 flavor 或设备验收。

官方依据见 [Kotlin 编译选项](https://kotlinlang.org/docs/gradle-compiler-options.html)、[返回值检查](https://kotlinlang.org/docs/unused-return-value-checker.html)、[内建 ABI 校验](https://kotlinlang.org/docs/gradle-binary-compatibility-validation.html)、[ktlint](https://pinterest.github.io/ktlint/latest/)、[detekt](https://detekt.dev/)、[Android Lint](https://developer.android.com/studio/write/lint)、[Kover](https://github.com/Kotlin/kotlinx-kover) 和 [PIT](https://pitest.org/)。接入版本的文档与实际构建结果共同决定配置，不能直接照搬其他版本的示例。

## 长期重构的发布收尾边界

架构治理与正式版验收分别跟踪。每个切片应有独立交付价值；尚未清零的架构债务不自动阻塞发布，已知正确性缺陷也不能因为架构测试通过而跳过。是否达到发布条件，要对照该版承诺的功能和真实产物证据判断。

### JNI 包迁移契约

`HyperOsFlutterFontHookInstaller` 的五个静态 native 声明与 C++ 导出必须属于同一个 JVM owner。`configure` 显式传入 `DpisLog` 的类引用，R8 保留日志回调 `i(String)`，自激活入口保留 `DpisApplication.markXposedSelfLoaded()`。`HyperOsFlutterFontHookConfigTest` 检查声明与导出的一致性。发布验收还需核对两个 flavor 的实际原生产物、Release 收缩结果和受支持设备上的 native 调用及日志回调。

### 其他发布验收项

1. **安装与升级契约**。`applicationId` 保持 `io.github.kwensiu.dpis`；旧 Tile FQCN 已按产品决定移除，接受快捷设置项丢失，不再为它保留兼容类。正式版升级仍应验证签名、私有配置导入、备份恢复和失败回滚，不能从包目录一致推断升级成功。
2. **两个 flavor 的最终产物**。检查注解生成入口、Xposed 元数据、R8 后入口加载、反射和 JNI 回调。源码入口名与生成入口名不同本身不构成缺陷；Debug 通过不能证明 Release 入口可用。
3. **多用户运行时边界**。以 [身份迁移矩阵](package-identity-migration-matrix.md) 和 [配置交付路线图](runtime-configuration-delivery-roadmap.md) 为准。完整 `system_server` snapshot 构造和设备有效性仍未关闭，Legacy `XSharedPreferences` 目标用户可读性属于 P4。分别取得证据或明确该版支持范围，不能将部分完成写成全面完成，也不因此按 Modern 方案重写 Legacy。
4. **保留已有行为保障**。迁移、owner 隔离、portable backup、恢复回滚和模板失败测试继续保护各自契约。删除只固定旧实现的测试，保留仍有效的用户行为与兼容边界，不以统一写法或增加测试数量为目标。
5. **先完成 DPIS app/runtime 策略迁移，再删旧模块**。已对照的 `app/displaytool` 分支没有承接 DPIS 当前策略：其相关类负责独立显示工具的 hook/probe。只有在 DPIS app/runtime 完成策略迁移、切换全部生产调用并保留安装结果协调后，才能移除本模块、Gradle 依赖和对应测试。剩余 XML/Compose 和 Java 清理按实际职责切片推进，不额外要求全仓库清零才能发布。

## 能力边界

Konsist 根据 Kotlin 源码结构和 import 检查规则，不会证明规则本身是“最佳架构”，也不能验证 hook 执行结果、Android 生命周期、Java 引用、XML/资源布局或跨进程行为。新增强制规则应有 DPIS 文档或明确架构决定作为依据；发现的存量问题先记录其真实边界，再按功能切片治理，避免用宽泛分层规则给所有旧结构背书。
