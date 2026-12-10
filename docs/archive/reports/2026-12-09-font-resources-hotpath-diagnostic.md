# 字体与 Resources 热路径聚合诊断切片

日期：2026-12-09
范围：clean-room worktree 的诊断观测改动；不改变运行时路由、配置转换或字体/Resources 写入策略。没有据此判定卡顿根因，也没有声称性能优化。

## 证据背景

本次沿用任务给出的 QQ 诊断观察：`font.resources.snapshot` / `font.resources.resolve` 每进程约 13.5k calls；主进程已有高频 `font.metrics.write` 与 density reuse aggregate；`ilink.ServiceProcess` 没有对应 aggregate。`07:20:17` 的 385 events/s 是事件行速率，不是写入量。以上是既有诊断证据，不是本次设备复测结果。

## 改动文件

实现：

- `app/src/main/java/com/dpis/module/diagnostics/DiagnosticReportText.kt`
- `app/src/main/java/com/dpis/module/diagnostics/ProcessPerformance.kt`
- `app/src/main/java/com/dpis/module/diagnostics/ProcessPerformanceCheckpoint.kt`（新增）
- `app/src/main/java/com/dpis/module/diagnostics/RuntimeHotPathEvents.kt`
- `app/src/main/java/com/dpis/module/diagnostics/RuntimeTransport.kt`
- `app/src/main/java/com/dpis/module/diagnostics/StructuredEvidenceExporter.kt`
- `app/src/main/java/com/dpis/module/runtime/font/FontScaleOverride.kt`
- `app/src/main/java/com/dpis/module/runtime/resources/FontMetricsRead.kt`
- `app/src/main/java/com/dpis/module/runtime/resources/impl/ResourcesImplHookInstaller.kt`
- `app/src/main/java/com/dpis/module/runtime/resources/impl/ResourcesImplStoredMetrics.kt`

测试：

- `app/src/test/java/com/dpis/module/diagnostics/ExportBuilderEvidenceTest.kt`
- `app/src/test/java/com/dpis/module/diagnostics/ProcessPerformanceCheckpointTest.kt`
- `app/src/test/java/com/dpis/module/diagnostics/ProcessPerformanceTest.kt`
- `app/src/test/java/com/dpis/module/diagnostics/RuntimeHotPathEventsTest.kt`
- `app/src/test/java/com/dpis/module/runtime/resources/ResourcesImplHookInstallerReplayTest.kt`
- `app/src/test/java/com/dpis/module/runtime/resources/ResourcesImplStoredMetricsTest.kt`
- `app/src/test/java/com/dpis/module/runtime/resources/ResourcesReadFontMetricsTest.kt`

另新增本报告。没有编辑 `CONTEXT.md` 或其他既有文档；没有编辑 cycle worktree。

## 观测字段与输出

共享 `ProcessPerformance` 聚合现在能区分这些进程内 route/stage：`font.resources.snapshot`、`font.resources.resolve`、`font.resources.metrics.apply`、`resources_impl.stored_metrics.deferred`、`resources_impl.stored_metrics.seed`、`resources_impl.stored_metrics.decision`、`resources_impl.replay`。每个 aggregate 行带 process、pid 和 route；同一 process 的不同 route/stage 不合并。

每个 route 汇总 `calls`、`applied`、`kept`、`skipped`、`skipReasons`、`pathCounts`、`measuredCalls`、`p50Us`、`p95Us`、`p99Us` 与 `maxUs`。路径标签将 `write_attempt`、`same_value_noop`、`changed`、`same_value_replay` 和 `skip_*` 区分开。replay 的分类和跳过原因分别保留；stored-metrics 的 deferred/seed/decision 由 route/stage 标识，实际改变、同值和 skip 仍由 outcome/path 字段表达。

Checkpoint 输出 `checkpoint/window_start_monotonic_ms`、`checkpoint/window_end_monotonic_ms`、`checkpoint/window_duration_ms`、`checkpoint/window_count`、`checkpoint/window_first`，并输出 route/counter 的 `delta/...`。route delta 包括 calls、applied、kept、skipped、skipReasons 与 pathCounts。route/counter 超过容量时设置 `checkpoint/route_deltas_truncated` 或 `checkpoint/counter_deltas_truncated`。

导出中没有观测到的 process/route 不伪装成 0；无测量样本时延迟字段为 `unknown`。checkpoint 窗口时间来自单调 `System.nanoTime()`，但只有某个 process 的第一次观测以后才有窗口基线。

## 开销与丢失边界

- Route aggregate 与 raw counter 都受 capture gate；raw counter 另检查 process-local deadline，但 coordinator 没有把 Perfetto deadline 传给 target app process，因此 target counters 会在 transport 仍活跃时继续采集。
- 回调只在已有采样点读取单调时钟、更新进程内聚合；固定 route/path/reason 不在每次 callback 拼接字符串，不逐事件写磁盘或发日志。性能快照至少间隔 500ms，且由之后进入的 callback 触发，不建立周期线程。
- 聚合器使用同步更新；耗时样本每 50 次调用采一个，`maxUs` 跟踪每次调用；每 route 最多保留 4096 个延迟样本。checkpoint 每窗最多处理 16 个 resource route 和 64 个 resource counter，并显式报告截断。replay boundary counter key 包含配置 DPI 值，采集端 map 未设 key 数上限，动态状态数量增大时会增加进程内存；本次没有设备测量。
- 这些统计属于各 app process 自己。没有 hook/transport 的进程（包括当前观察中没有 aggregate 的 `ilink.ServiceProcess`）仍是 unknown；一个进程的聚合不能代表另一个进程。
- 进程在下一次 checkpoint callback 前退出、capture/transport 结束、或 route/counter 被容量限制时，最后一段增量可能缺失；不会因此回填成 0。p50/p95/p99 来自 stride 采样，不是每次调用的分位数；`maxUs` 是 capture 窗口内观察到的上界。

## Cycle 只读对照与语义

只读查看了 cycle 的共享 `RuntimeHotPathEvents`、`FontScaleOverride`、`ResourcesFontScheduler` 及 Modern/Legacy route 文档。cycle 已有进程内 route 聚合、stride 50 延迟采样和每 route 4096 个样本上限；snapshot/resolve 采样本身不能表达本切片增加的 apply/replay outcome、skip reason 与 checkpoint delta。新增字段复用同一 capture/transport/export 流，不新增 hook route。

`FontScaleOverride` 仍优先读进程 snapshot；没有 snapshot 时仍使用 store fallback。scheduler owner reuse 仍只适用于具体 resource owner 与稳定 process route，store-backed fallback 不缓存。Modern 与 Legacy 的框架 entry/注册边界仍各自独立，共享诊断不合并两者的安装语义，也没有改动 `ProcessRuntimeSnapshotRegistry` 的 route owner 选择或写入计算。

配置语义保持原样：当目标百分比存在但 mode key 缺失时，读取端默认 `SYSTEM_EMULATION`；写入 `OFF` 会清理 mode key。因此 off 测试使用无目标百分比的配置，并另装一个不匹配的 process route，避免把现有配置转换误写成诊断结果。

当前 cycle checkout 的 `ResourcesImplStoredMetrics` 路径无法通过该 checkout 的文件读取/CodeGraph 索引重新定位；因此没有对其 writer 内部实现作额外推断。cycle 文件未被改动。

## 验证

最后一次代码改动后，以下七个测试类分别在 Modern、Legacy 过滤运行；每个 flavor 的 JUnit XML 均为 74 tests、0 failures、0 errors、0 skipped：

```powershell
$testClasses = @(
  'com.dpis.module.runtime.resources.ResourcesReadFontMetricsTest',
  'com.dpis.module.runtime.resources.ResourcesImplStoredMetricsTest',
  'com.dpis.module.runtime.resources.ResourcesImplHookInstallerReplayTest',
  'com.dpis.module.diagnostics.RuntimeHotPathEventsTest',
  'com.dpis.module.diagnostics.ProcessPerformanceCheckpointTest',
  'com.dpis.module.diagnostics.ProcessPerformanceTest',
  'com.dpis.module.diagnostics.ExportBuilderEvidenceTest'
)
# 分别以 :app:testModernDebugUnitTest 和 :app:testLegacyDebugUnitTest 为任务，
# 对每个 class 重复传入 --tests <class>，使用 --console=plain。
```

覆盖包括 viewport off 时的 font-only 同值 replay、off 且 process route 不匹配、font-only 486→480、640→480 creation seed、same-value/no-op/changed/applied/skip 输出、checkpoint delta/截断以及 TSV/文本 unknown 语义。

执行偏差：最初把两个 flavor test task 放在同一次 Gradle invocation 时，Modern 忽略了 CLI test filter，意外执行了 2,402 个 Modern tests，并在当时尚未修正的 Android `SystemClock` JVM stub 路径及 off 测试 fixture 上失败。之后将 checkpoint 时钟改为单调 `System.nanoTime()`、按现有配置语义修正 off fixture，并将 flavor 分开运行；最终上述过滤测试均通过。没有主动运行全套测试、assemble/build、设备操作、commit 或 PR。

## 未知项与设备验证建议

本次没有设备证据证明这些 process 会在目标 capture 中产生聚合，也没有测量新增同步计数对真实滑动延迟/GC 的影响。建议在授权设备上复现同一 QQ 英文生效场景，同时从 LSPosed/诊断导出读取主进程与 `ilink.ServiceProcess` 的 process/pid 行；比较各 route 的调用增量、同值/no-op/changed/skip、checkpoint 窗口与 Perfetto/工作负载标记。把事件行速率与 route calls 分开看；只有在多进程 aggregate 实际齐备后，再判断卡顿是否与某个 route 或写入阶段相关。

## QQ r55 计数口径复核

任务给出的最新 QQ r55 数值为 `resources_impl.stored_metrics.deferred` 的 `pathCounts.changed=16842`，以及 `font.metrics.write/486_to_480=16712`，两者差 130。源码中，前者由 `ResourcesImplStoredMetrics.applyInternal` 对 `resources_impl.stored_metrics.deferred` 的 changed outcome 计数；后者由 `FontMetricsRead.recordMetricsProbe` 在 densityDpi、density 或 scaledDensity 与目标不同时计入 `RuntimeHotPathEvents.countRouteOnce`。transition key 的 from/to 是原始与目标 densityDpi 值，不标识被写入的 metrics 字段，也没有把它关联到 deferred route 的事件键。

两者的观察总体不同：route 值是各进程最新的 session-lifetime aggregate；`font.metrics.write` 是进程本地计数，仅在诊断 transport 活跃期间采集，target process 没有 Perfetto 截止时间门控；checkpoint delta 只累计已发出的窗口。deferred route 的 changed 判定还会考虑可选的 width/height 像素匹配，而 transition counter 的触发条件只检查三个 density 值。r55 当前可见的聚合数没有逐次关联信息，因此差值 130 的具体来源为 `unknown`，不能分配给某个 field 或 transition。

`probeHooksEnabledConfigured=false` 来自诊断配置快照；此前的 `probeHooksEnabledObserved=true` 实际由捕获事件中 `stage=probe` 的存在性推导，不是 hook 配置或安装状态的读回。输出已改为 `probeStageEventsObserved` 并标注该事件范围。
