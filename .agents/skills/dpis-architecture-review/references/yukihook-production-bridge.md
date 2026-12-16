# YukiHook Modern/Legacy 生产入口桥接与核验

本文件用于 DPIS 架构审查与用户已授权的生产入口接线。目标是在保留既有业务行为的条件下，把 metadata
生成与入口装载交给 YukiHook Compiler，再分别推进 registrar family 迁移与设备回归。它不把注解
proof、桥接构建或设备一次加载等同于全面迁移。

## 1. 证据与适用范围

已有记录证明的组合为 Gradle 9.9.1、AGP 9.5.2、Kotlin 2.4.21、KSP 2.3.12、YukiHook 1.5.1；这是一次 DPIS
工具链与双 flavor 构建的历史证据，不是要求当前分支无条件升级或回退到这些版本。

早期失败的具体限制：

- Modern 的 `javaEntries = [ModuleMain::class]` 与 wrapper 的 `hotReload = AUTO` 冲突；生成器要求该
  hot reload 模式下只有一个 generated Java entry。
- `InjectYukiHookWithXposed(entryClassName=LegacyModuleHook)` 不能把不符合 YukiHook entry
  类型的旧类变成合法入口。换名字不能修复类型约束。
- `PackageParam` 不是现有 `HookPlanRunner` 所需的 libxposed `XposedInterface`，没有被证据支持的安全转换方式。

后续成功路径是 Modern 使用 generated wrapper 加 `ModuleMain` 业务 entry，关闭冲突的 wrapper hot
reload；Legacy 使用合法 Xposed82 entry 加 `YukiXposedEvent` 转发旧 handler。编译与双 flavor
suite/assemble 均有退出码 0 的记录。历史设备连接返回 `10060`，因此当时没有完成设备入口加载或行为验收。

## 2. 建立可恢复基线

在当前 DPIS 根目录确认工作区，不使用历史绝对路径代替当前目录：

```powershell
pwd
git status --short
git diff --stat
git branch --show-current
```

记录已有生产入口链、手工 metadata 的实际内容、flavor manifest、依赖接线和当前
diff。回退对象是本轮入口试验的精确差异，不是整个工作树。旧手工文件如需移出 source
set，保存其原文或可还原补丁，不能让备份继续被资源打包。

需要代码定位时遵守主文件的 semble/CodeGraph 顺序；仓库根无 `.codegraph/` 时不运行初始化。先查当前版本库、依赖声明、entry
和 manifest，再编辑。

## 3. 依赖与 processor 接线

核查当前实际文件：

```powershell
rg -n -S 'ksp|yukihook|YukiHook|libxposed|xposed' gradle/libs.versions.toml app/build.gradle.kts
rg --files app/src | rg '(HookEntry\.kt|ModuleMain\.(kt|java)|LegacyModuleHook\.(kt|java)|AndroidManifest\.xml|java_init\.list|module\.prop|scope\.list|xposed_init)$'
```

逐项记录：

| 接线项                 | 核验内容                                                                               |
|------------------------|----------------------------------------------------------------------------------------|
| 工具链                 | 当前 Gradle wrapper、AGP、Kotlin、KSP 组合；与参考项目和历史 proof 分别比较            |
| KSP                    | 版本目录中的插件声明、app 插件应用、compiler processor 接线及受影响 variant 的实际执行 |
| YukiHook Core/Compiler | 当前版本一致性、实际依赖坐标、运行时/编译器的作用域                                    |
| Modern runtime         | 与 `YukiHookXposedModule`、libxposed、业务 `ModuleMain` 所需 API 的实际关系            |
| Legacy runtime         | Xposed82 支持、entry 接口、`YukiXposedEvent` 的实际可用 API                            |
| source set             | entry、生成代码和 metadata 分别属于哪个 flavor，是否错误泄漏至另一 flavor              |

不要只恢复版本目录里的数字就报告接线完成，也不要只加 Core 忽略 Compiler、KSP 或 flavor
runtime。依赖清理/恢复的批量替换若部分失败，重读实际 Gradle 内容与 diff，确认哪些文件确实改变。

**TODO（实施时必须从当前仓库、已解析依赖源码或对应版本文档补齐）：** 精确 artifact 坐标、Gradle
configuration 名称和现有版本目录 alias。所给证据未包含完整声明，不能凭名称猜造依赖。工具链失败按解析、版本组合、注解参数、API
能力或 metadata 分类，不直接得出 YukiHook 不适用于 DPIS。

## 4. Modern 桥接

已知入口位置为 `app/src/modern/java/io/github/kwensiu/dpis/entry/ModernHookEntry.kt`，实际存在与否以当前仓库为准。已知类型：

```text
com.highcapable.yukihookapi.annotation.xposed.YukiHookLibXposedEntry
com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule
io.github.kwensiu.dpis.ModuleMain
```

配置约束：

1. 使用合法的 `@YukiHookLibXposedEntry`，保留当前项目已核验的 `targetApiVersion`、scope 和模块属性。历史片段出现
   `targetApiVersion = 102`，不能仅凭历史值覆盖当前配置或补造完整 scope。
2. `javaEntries = [ModuleMain::class]` 让 Compiler 把真实 libxposed 业务 entry 纳入加载链，保留
   `ModuleMain` 所需的 `XposedInterface` 和 lifecycle。
3. 关闭 generated wrapper 的 hot reload，避免 `AUTO` 对 entry 数量的限制。 **TODO：读取 YukiHook 1.5.1
   或当前实际版本的注解声明，确认 hotReload 参数类型和禁用值。证据没有给出可直接复制的枚举常量，不猜
   `DISABLED`、`OFF` 或布尔值。**
4. 核验 entry 基类和要求实现的回调；不把 `PackageParam` 强转成 `XposedInterface`，不制造假对象给
   `HookPlanRunner`。
5. 关闭的是该 wrapper 的冲突配置；`ModuleMain` lifecycle、Runtime replay 与现有业务 hot reload
   责任分别核验，不能据此全局关闭相关行为。

历史 Modern `java_init.list` 的有效结构：

```text
io.github.kwensiu.dpis.entry.ModernHookEntry_YukiHookXposedInit
io.github.kwensiu.dpis.ModuleMain
```

这是 Compiler 设计的 wrapper 加业务 entry，两行本身不证明重复安装。核验生成 wrapper 是否只承担框架接线，以及业务
Hook 是否只沿预期链安装一次。手工列表重复打包、额外独立旧入口或相同 callback 多次安装才是真正的问题。

## 5. Legacy 桥接

已知入口位置为 `app/src/legacy/java/io/github/kwensiu/dpis/entry/LegacyHookEntry.kt`，注解类型为
`com.highcapable.yukihookapi.annotation.xposed.YukiHookXposed82Entry`。旧 `LegacyModuleHook`
保留业务生命周期实现，不直接冒充 YukiHook entry。

必须形成以下真实链路：

```text
生成的 Xposed82 wrapper
  → 合法 LegacyHookEntry
  → onHook() 中注册 YukiXposedEvent 事件转发
  → LegacyModuleHook.initZygote(实际事件参数)
  → LegacyModuleHook.handleLoadPackage(实际事件参数)
```

上图两种业务 handler 对应各自事件，不表示每次回调顺序调用两个 handler。

实施时逐项确认：

- entry 满足当前注解/Compiler 要求的类型契约；不是仅修改 `entryClassName`。
- `onHook()` 实际注册生命周期事件，不能只有空实现或日志。
- `initZygote` 与 `handleLoadPackage` 分别收到真实参数，package/process/classloader 和时序不被重造或省略。
- handler 的实例生命周期与旧实现一致；核验是否需要同一实例持有状态，不擅自为每个事件创建无状态假设下的新实例。
- 事件注册与安装保持幂等，旧 handler 不再作为另一个独立 Xposed entry 装载。
- 检查 system_server/initZygote 与 app lifecycle 各自能力，不把第一阶段 system_server family 完成写成所有
  Legacy family 完成。

**TODO：从实际版本源码补齐 `YukiXposedEvent` 的完整 import、注册方法、回调签名和 entry
基类。证据只证明使用该事件机制成功转发，不提供完整可复制 API。先读取再写，禁止臆造监听方法或 callback
转换。**

历史 Legacy `xposed_init` 预期只有该生成 wrapper 的声明：

```text
io.github.kwensiu.dpis.entry.LegacyHookEntry_YukiHookXposedInit
```

`LegacyModuleHook` 仍被桥接使用，不能因为删除手工 `xposed_init` 就顺手删除它。

## 6. metadata 所有权与生成物核验

先记录并检查手工文件，再将其冲突声明移出生产打包：

```powershell
Test-Path app/src/legacy/assets/xposed_init
Test-Path app/src/modern/resources/META-INF/xposed/java_init.list
rg --files app/src | rg '(xposed_init|java_init\.list|module\.prop|scope\.list)$'
```

前两项在已完成的历史桥接中为 False；这只是手工入口文件已移除的证据，不是生成物正确的证据。
`module.prop`、`scope.list` 及其他 source set 中同名文件也要逐项确认所有权。不要盲目删除所有同名文件，必须先理解当前
processor 如何生成/合并它们。

先编译以生成 KSP 输出：

```powershell
.\gradlew.bat :app:compileModernDebugKotlin :app:compileLegacyDebugKotlin --no-daemon --no-configuration-cache
$LASTEXITCODE
```

退出码非 0 时读取首个实际失败任务和完整相关错误；不要把旧 build
目录中的产物当成本轮成功证据。已观察到的生成文件路径如下，实际版本有变化时先搜索实际位置再读取：

```powershell
rg --files app/build/generated/ksp | rg '(java_init\.list|module\.prop|scope\.list|xposed_init|YukiHookXposedInit\.kt|YukiHook_Impl\.kt|ModuleApplication)'
Get-Content app/build/generated/ksp/modernDebug/resources/META-INF/xposed/java_init.list
Get-Content app/build/generated/ksp/modernDebug/resources/META-INF/xposed/module.prop
Get-Content app/build/generated/ksp/modernDebug/resources/META-INF/xposed/scope.list
Get-Content app/build/generated/ksp/legacyDebug/resources/assets/xposed_init
Get-Content app/build/generated/ksp/legacyDebug/kotlin/io/github/kwensiu/dpis/entry/LegacyHookEntry_YukiHookXposedInit.kt
```

历史 Legacy 正确路径包含 `resources/assets/xposed_init`，不要因为误查
`generated/ksp/legacyDebug/assets/` 未命中就断言没有生成。

核验标准：

| 产物                  | 判据                                                                      |
|-----------------------|---------------------------------------------------------------------------|
| Modern java_init.list | wrapper 加实际 `ModuleMain` 链符合 Compiler 设计；没有额外旧手工加载链    |
| Modern module.prop    | API/模块属性与注解和项目要求一致，不照搬历史或参考仓库值                  |
| Modern scope.list     | 实际 package scope 与既有行为一致；不得无意扩大范围或把进程标签当作包范围 |
| Legacy xposed_init    | 只声明预期生成 wrapper，不独立再次注册旧 handler                          |
| 生成源码              | wrapper、entry 与业务处理存在真实可达链，不是空 proof                     |
| 最终 APK              | 相应 metadata 存在且内容一致、entry 类被打包、无手工和生成配置冲突        |

APK 必须独立核验，不能只读源码和 generated 目录。按当前环境已有 APK/ZIP 检查工具列出并读取 APK 中的
Modern `META-INF/xposed/java_init.list`、`module.prop`、`scope.list` 和 Legacy `assets/xposed_init`
；同时确认所引用类存在。 **TODO：若无已知 APK
检查命令，先确定可用工具与产物路径，再记录实际命令和结果，不凭空写工具参数。**

## 7. manifest 合并与测试迁移

定位所有 source set 的相关声明：

```powershell
rg -n -S 'xposedminversion|xposedmodule|xposedsharedprefs|xposedscope|tools:replace|tools:remove' app/src --glob AndroidManifest.xml
```

历史冲突为 debug manifest 的 `xposedminversion=93` 与 YukiHook Xposed82 runtime 的 `82`。处理时读取
main、debug、legacy、modern 和依赖带来的声明与 merger 报告，明确每个属性的 owner；对冲突使用当前项目适用的
override/remove 策略，不能全局把 Modern 的 API 要求降为 82。需要 `tools` 指令时确认命名空间声明，避免为一个属性无差别覆盖其他
metadata。

assemble 后搜索并读取实际 variant 的 merged manifest 与 merger 报告：

```powershell
rg --files app/build | rg '(AndroidManifest\.xml|manifest.*report|manifest-merger)'
```

测试迁移检查：

- 历史 `app/src/test/java/io/github/kwensiu/dpis/hooks/LegacyModuleManifestMetadataTest.kt` 曾要求手工
  metadata；先读当前版本再改，不根据历史方法名盲替换。
- 把“某手工文件必须存在/等于某旧类名”改为当前稳定契约：metadata 有唯一 owner、flavor 不串线、scope/API
  正确、Modern 设计链合法、Legacy handler 有实际转发。
- 适当保留源级架构断言，但不让单测依赖未声明的 KSP 先后顺序；最终生成物与 APK 的核验单独记录。源码注解断言不能代替产物核验。
- 不直接删除失败测试来掩盖重复注册风险；不保留无意义 alias 满足旧文本锚点。需要测试语义调整时遵循项目测试语义规则，不补镜像实现的测试。
- `old_string` 未找到时重读局部和 diff，做单个明确修改；不要把部分写入当全部成功。

## 8. 双 flavor suite/build 与失败回退

完成接线、manifest 与相关断言调整后，实际执行：

```powershell
.\gradlew.bat :app:testAllDebugUnitTests :app:assembleModernDebug :app:assembleLegacyDebug --no-daemon --no-configuration-cache
$LASTEXITCODE
```

记录完整任务命令、真实退出码和失败原因。工具调用状态 `ok` 可能只表示执行工具成功，子进程仍可能返回
`exitCode=1`。失败时按错误修复并重新运行受影响验证；通过后仅因新变更、失败或未解决疑点才重复，不无故循环全量测试。

| 失败位置                        | 动作与状态                                                                          |
|---------------------------------|-------------------------------------------------------------------------------------|
| 注解参数/entry 类型不合法       | 核对实际 API，修复 wrapper hot reload 或合法 entry；无可行接线时恢复旧生产 metadata |
| PackageParam 无 installer 能力  | 登记具体 family 缺口，验证保留 handler 的入口桥接；不伪造 XposedInterface           |
| 空转发或 install request 被吞掉 | 不激活新入口，恢复唯一可用入口后补真实接线                                          |
| duplicate metadata/业务链       | 清理冲突所有权；未解决前恢复唯一已知可用生产配置                                    |
| manifest 冲突                   | 修复 flavor/debug/runtime 属性归属，检查 merged manifest，再执行必要构建            |
| 旧手工 metadata 测试失败        | 迁移到真实契约并保留安全目标，再跑必要 suite，不用删除断言掩盖风险                  |
| 依赖或编辑部分失败              | 检查所有受影响文件 diff，精确撤销未验证部分，保留已验证结构改动                     |
| 构建/打包正确，设备超时         | 保留已构建桥接结果；标记入口加载和行为未验证，不声称全面完成或必须重写所有 family   |

“恢复旧入口”只恢复本轮相关配置，不能让手工 metadata 与仍启用的生成 metadata 同时装载旧业务。必要时同时停用冲突
processor/注解接线，核验恢复后只有一个有效生产链。保留已验证的 coordinator/contract
改动，不整仓回滚。删除旧业务类必须等不再有调用且其替代 family、加载与行为验证均达标。

## 9. 四层验收与报告

| 层次                  | 完成判据                                                                                                     | 不能推导出的结论                                            |
|-----------------------|--------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------|
| 构建与打包            | compile、完整双 flavor suite/assemble 退出码 0；manifest、KSP、APK 和 entry 业务接线已核验                   | 设备已加载、family 全迁移、行为无回归                       |
| 设备入口加载          | 在当前授权设备安装正确 flavor，框架激活/作用域与重载条件正确，有真实入口及 handler/Hook 安装证据，无重复执行 | 全部资源与窗口行为正确、所有 registrar 完成                 |
| Registrar family 迁移 | 逐 family 列明实际底层 API、contract 消费、安装/失败语义和验证；所有范围内 family 达到约定退出条件           | 仅凭编译推导设备行为，或将仍桥接旧 API 的 family 标为已迁移 |
| 行为回归              | 实测受影响 Hook 条件、配置生命周期、scope/generation、资源创建/读取、窗口等用户行为，并检查相关性能风险      | 超出本次实际覆盖范围的全面正确性                            |

设备工作开始先运行 `adb devices`，按当前授权选择目标与已有设备流程。已有授权覆盖的安装继续执行，不额外询问例行确认；不能从历史记录猜测设备在线、扩大到未授权设备或臆造
IP。连接失败记录实际错误和未完成阶段；历史 `192.168.5.130:5555`/`10060` 只说明当次连接失败，不是当前目标或当前状态。

行为实测按相应专用技能执行，不在架构技能里复制整套设备诊断。资源投影需覆盖创建期目标与读取
fallback、Modern/Legacy 差异、system_server/app 相关路径及 window/display
scope。窗口相关风险不能用一次成功下结论；有既定冷启动/后台热启动/窗口内调整尺寸基线时按基线回归。用户关注性能时包含加载、滚动与交互，不只检查缩放生效。

推荐报告写法：

```text
构建与打包：通过/失败/未验证；列命令、退出码、生成物及 APK 结论。
设备入口加载：通过/失败/未验证；列实际设备、flavor、加载链与重复安装检查。
Registrar family 迁移：完成/部分完成；列已迁移 family、仍经旧 handler 的 family 和具体缺口。
行为回归：通过/部分完成/未验证；列覆盖路径、结果、性能观察与剩余风险。
回退状态：当前实际生效的配置；是否恢复旧 metadata；临时桥接的删除条件与后续任务。
```

构建成功但未连接设备时，结论可为“YukiHook 生成生产入口桥接已构建并打包；设备入口加载和行为回归未验证，family
迁移状态另列”。只有范围内所有必要层次都有证据，才能宣称该范围完成。
