# DPIS 首次引导与 Root 能力检测实施记录

## 目标

DPIS 首次进入主界面前显示一个完整的全屏三步流程：

1. 欢迎使用。
2. 使用条款，必须明确同意。
3. 权限与能力说明，展示 Root 当前是否可用。

条款是唯一阻塞主界面的条件。Root 是可选能力，不是用户必须作出的授权决定。

## Root 语义

KernelSU、Magisk、APatch 等 Root 管理器通常要求用户在管理器内手动允许应用。DPIS 不能替管理器授予
Root。因此页面不再使用“授权 Root”按钮，也不保存 Root 的 `AUTHORIZED` / `SKIPPED` 决策。

页面上的 Root 操作只有“重新检测”：它执行实际的 `su` 探测，显示 `UNKNOWN`、`AVAILABLE` 或 `UNAVAILABLE`
，不会改变 onboarding 完成状态。用户在 Root 管理器中允许 DPIS 后，返回 DPIS 会自动重新检测；也可以手动点击重新检测。

Root 不可用时，用户仍可以点击“继续进入 DPIS”。需要 Root 的具体功能自行处理能力不可用；不需要 Root
的配置和页面不应被全局拦截。

## 持久化与启动

`OnboardingStore` 只保存当前 Android 用户的条款版本、条款同意和 onboarding 完成标志。旧免责声明同意只作为一次性迁移来源。

若进程在条款接受后、引导完成前退出，下一次从条款页重新开始。完成 onboarding 后，DPIS 可以发布 Xposed
runtime 配置；只有 Root probe 显示可用时，才执行 runtime property 清理和恢复。普通应用启动和主页面
resume 不主动探测 Root。

跨用户应用列表等明确 Root 功能不依赖应用进程的 onboarding 单例，避免 `system_server`
或其他进程误判；它们在自己的功能边界内执行 Root 操作并处理失败。

## 代码责任

- `app/src/main/java/io/github/kwensiu/dpis/onboarding/`: onboarding 状态、SharedPreferences store 和
  coordinator。
- `app/src/main/java/io/github/kwensiu/dpis/onboarding/presentation/`: 全屏 Compose 引导页面和 presenter
  gate。
- `app/src/main/java/io/github/kwensiu/dpis/root/RootAccessProbe.kt`: 可重试、合并并发请求的 Root 探测器。
- `app/src/main/java/io/github/kwensiu/dpis/DpisApplication.kt`: onboarding 完成后的 runtime 配置发布，以及检测到
  Root 后的恢复。
- `app/src/main/java/io/github/kwensiu/dpis/root/RootInstalledPackageResolver.kt`: 明确跨用户应用列表功能的
  Root 查询。

## 测试与验证

JVM 测试锁定：

- fresh state 从欢迎页开始。
- 条款接受后进入能力说明页。
- 条款版本变化和引导中断会重新要求条款。
- Root 可用、不可用或未知都不阻止完成 onboarding。
- Root 管理器授权后，下一次 probe 能看到能力变化，但不会自动替用户完成引导。

Compose instrumentation 测试锁定三步导航、条款勾选、Root 重新检测和无 Root 继续进入 DPIS 的行为。

当前验证已完成 Modern/Legacy 定向编译和相关 JVM 测试；完整回归待本轮最终改动后执行。ADB
当前没有连接设备，因此未完成真实 KSU 管理器往返和 UI 截图验证。
