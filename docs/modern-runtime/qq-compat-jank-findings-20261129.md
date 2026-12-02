# DPIS QQ COMPAT 卡顿调查结论

状态：调查结论（2026-11-29）。范围：`com.tencent.mobileqq`，relative_scale 110%，`compat` 路由，Android 17 /
PJZ110。

> **Current status (2026-12-02):** The user reports QQ scaling is mostly resolved.
> Modern `2.3.3-debug.r1901` was installed on `192.168.5.130:5555`, and its package path/version
> were read back. That install check did not launch QQ or verify visible scaling or performance.
> The dated findings below are evidence snapshots; the manager-owned metrics implementation and
> latest verification are recorded at the end.

## 一、已确认的事实（全部有 Perfetto 或计数器证据）

### 1. 卡顿真实存在，且由 DPIS 读路由造成

同一设备、同一 10 次滚动 workload、同一 APK 版本对比：

| 指标                   | DPIS 读路由开启 | 读路由关闭 |
|------------------------|-----------------|------------|
| 超过 16.6ms 的帧       | 36.5%           | 6.5%       |
| 平均帧耗时             | 16.5ms          | 12.5ms     |
| QQ 主线程 slice 总耗时 | 100,836ms       | 58,202ms   |
| HeapTaskDaemon（GC）   | 38,761ms        | 22,874ms   |
| RFW_AsyncInflate       | 44,620ms        | 30,280ms   |
| RFWFileThreadPool      | 6,752ms         | 280ms      |

### 2. 直接机制：每次 View 测量都变慢

| 项                  | 开启   | 关闭   | 倍数 |
|---------------------|--------|--------|------|
| `traversal` 单次    | 15.1ms | 5.8ms  | 2.6x |
| `TextView` 平均     | 4.36ms | 1.34ms | 3.3x |
| `LinearLayout` 平均 | 2.38ms | 0.72ms | 3.3x |
| `layout` 平均       | 98ms   | 21ms   | 4.6x |

系统性变慢，不是个别 View。

### 3. 锁竞争放大

| 项                                       | 开启                | 关闭                |
|------------------------------------------|---------------------|---------------------|
| monitor contention 总量                  | 6,460 次 / 45,774ms | 3,360 次 / 13,715ms |
| `Resources$Theme.obtainStyledAttributes` | 4,583 次 / 5,473ms  | 2,162 次 / 3,083ms  |
| RFWFileThreadPool 上的 Theme 锁等待      | 334 次 / 720ms      | 0                   |

`RFW_AsyncInflate-0/1/2`（tid 4590/4623/4624）持有 Theme 锁，`RFWFileThreadPool` 与 `QQ_SUB` 在开启
DPIS 时开始排队；关闭时完全不参与。

### 4. 密度在同一 ResourcesImpl 上振荡（读路由并未真正稳定）

`113304` 与后续包中，同一 `resourcesIdentity` 的 `mMetrics.densityDpi` 观测到交替：

```
0xde1681d: 480, 480, 436, 480, 480, 480, 480, 436, 436
```

`resources_lifecycle_snapshot` 中 `metrics` 同时出现 `@480` 与 `@436`。

`read_assert/from=441_to=436` 在 30-45 秒滚动中稳定出现数万次（45,000 - 640,000 随 workload 波动），
`storedDensityBefore=441` 与之一致。

### 5. 已排除的写入者（均有计数插桩，值为 0）

对以下全部 `metrics.densityDpi = ...` 赋值点插桩 `viewport.metrics_assign`：

```
ViewportMetricsRead:231, 298      ResourcesMetricsReadReuse:294, 349
ResourceProjectionApplier:36      SettledMetricsRead:74, 289
MetricsProjection:342             FontMetricsRead:166
ResourceProjectionEffects:214, 252, 344
ResourcesImplStoredMetrics.apply / applyDecision（path=main/stableTarget/windowBorrow/deferred/decision）
```

结果：`to=441` 在所有计数中均为 0。`DisplayViewportProjection:274` 另用 `DensityWriteTrace`（只写
Perfetto slice），插桩后同样为 0，且该函数在本 workload 中未被观察到执行。

因此： **441 的写入者不在已插桩的 DPIS 写入路径上。**

### 6. 已生效的一处修复

`ResourcesImplHookInstaller.applyStoredMetricsAfterUpdate` 原先在 `decision == null && compatRoute`
时直接返回 false，导致 framework `updateConfiguration` 用调用方 scratch metrics 替换 `mMetrics`
后无人恢复。现将该分支改为用 `SettledResourceState` 的 settled target 回写（
`path=settledAfterUpdate`）。

效果：`RFWFileThreadPool` 6,752ms → 895ms（关闭态 280ms）。掉帧率 36.5% → 23.7%。

## 二、已排除的假设

| 假设                                                  | 排除依据                                                                           |
|-------------------------------------------------------|------------------------------------------------------------------------------------|
| DisplayMetrics 对象分裂（读到的不是 mMetrics）        | identity 探针 139,015 次全部 `input == stored`                                     |
| `Configuration.densityDpi` 与 mMetrics 不一致是触发器 | 把 compat 的 writeDensity 改为 true 后，`read_assert` 未归零（618,287），QQ 未自杀 |
| `resources_lifecycle_snapshot` 缺 441 说明 441 不存在 | 快照采样频率极低（29 条），计数器才是真实频率                                      |
| 图片/信息流资源加载是主因                             | 已加载区间同样卡；`LibraPicLoader` 开启 7.2s < 关闭 13.6s                          |
| `WindowScopeResolver` 锁是主因                        | resolver contention 4.4ms，占比可忽略                                              |
| DPIS 自身 CPU slice 造成卡顿                          | DPIS 全部 slice 合计 892ms，占主线程 0.9%                                          |

## 三、项目文档已记录的边界与教训

### 1. 读时补偿是设计内的最后一道，不是首选

`docs/legacy-runtime-resync.md:161-189` 的路由图列出 app-process 八个入口，其中：

```
ResourcesImpl.updateConfiguration                 事件驱动
ResourcesManager.applyConfigurationToResources    事件驱动
ResourcesManager.updateResourcesForActivity       事件驱动
ResourcesManager.createResourcesImpl(ResourcesKey) 事件驱动
Resources.getConfiguration / getDisplayMetrics / getSystem   读时补偿
Display.getMetrics / getRealMetrics / getSize / getRealSize / getDisplayInfo   app-process display supplement
WindowMetrics.getBounds                            app-process window supplement
ActivityThread.handleBindApplication               事件驱动
```

只有读时补偿与两个 supplement 是每次读都执行的。

### 2. Display supplement 已被标记为冗余消费者

`DisplayViewportProjection.kt:139-141`（WHEN TO OVERTURN）：

> When compat no longer owns the app-process viewport, or when the platform routes Display density
> through the same projected Resources instance, this consumer becomes redundant and can be removed.

### 3. 删 hook 入口优于在 hook 内加快路径

`docs/modern-runtime/history.md:111`（2026-10-28）：

> A current, target-matching marker with `provenance=system_server` is treated as the ownership
> boundary during app-process hook installation. When the system route is confirmed and no Resources
> font route is enabled, DPIS **skips the app-process viewport Resources and Display supplement hooks
entirely. This removes repeated hook-entry work instead of relying only on a fast path inside the
hooks.**

### 4. compat 的语义是读时改写

`docs/modern-runtime-resync.md:172`：

> COMPAT and font FIELD_REWRITE remain app-process-owned.

`docs/modern-runtime-resync.md`（`SettledMetricsRead` 内注释引用 2026-11-18 事件）：compat 被定义为
app-process 读时改写，因此在这里纠正是其契约，而非额外一层。

### 5. `writeDensity=false` 的原始意图

`ViewportOverride.kt:287-293`：Configuration 保留进程密度、只重写 dp 尺寸，用于“会把
`Configuration.densityDpi` 与自记录值比对并自行重启”的应用。

## 四、截至 2026-11-29 的未解问题

**441 由谁写入 `ResourcesImpl.mMetrics`。**

约束条件：

- 所有 DPIS 写入路径已插桩，`to=441` 为 0；
- 读到的对象就是 `mMetrics`（identity 相同）；
- DPIS 写 436 之后、读钩子读到之前，值变为 441；
- `441 = 1080 × 160 / 392`，392 与 `VirtualDisplayPlan` 的 pixel-derived 目标宽度口径一致；
- 关闭读路由后 441 仅存 2 次写入，说明其产生依赖读路由存在。

符合全部约束的解释只有两类，尚未区分：

1. **QQ 侧自行写入**：`GlobalDisplayMetricsManager` 之类路径按自身设计宽度重算并写入
   `Resources.getDisplayMetrics()` 返回对象。读路由存在时才会反复触发。
2. **DPIS 未插桩路径写入**：例如 `DensityWriteTrace` 之外的直接字段赋值、或经 `DisplayMetrics` 复制到
   `mMetrics` 的路径（`FlutterSettingsMessage` 等复制点未覆盖）。

## 五、已落地的闭环诊断补充

本轮没有改变投影结果，只补齐 ResourcesImpl.updateConfiguration 两侧的观测边界：

- `incoming`：记录调用方传入的 scratch DisplayMetrics；
- `framework_after`：chain.proceed () 返回后，读取当前 live ResourcesImpl.mMetrics；
- `dpis_after`：applyStoredMetricsAfterUpdate 完成后，再读取一次 live mMetrics，并记录 DPIS 回写返回值。

实现位置：ResourcesImplHookInstaller.kt 的 hook 回调和 recordReplayMetricsBoundary。事件 route 为
`resources_impl.replay_metrics_boundary`，每个 package、ResourcesImpl、阶段和 density 组合只记录首次详细观察，避免把诊断
I/O 变成 QQ 滚动热路径。

每条观察包含：configDpi、incoming/stored density、incoming identity、stored
identity、sameIdentity、stage，以及 storedMetricsApplied。一次采集可以按下表判定边界：

| 观察结果                                                                  | 含义                                                                                                |
|---------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------|
| framework_after.storedDpi=441                                             | 441 在 framework 返回边界已经进入 mMetrics，优先查 QQ/framework caller；不是 DPIS after hook 产生。 |
| framework_after 为目标值，dpis_after 仍为目标值，之后 getter 才出现 441   | 441 来自 updateConfiguration 之后的 QQ 或其它外部写入。                                             |
| framework_after 为 441，dpis_after 仍为 441 且 storedMetricsApplied=false | DPIS 没有可用 decision/settled target；先查 generation、baseline 和 settled 发布，不应删除读路由。  |
| incoming 与 stored identity 相同                                          | framework 直接把 scratch 对象装入 stored metrics；这验证 scratch 替换 mMetrics 的机制。             |
| incoming 与 stored identity 不同                                          | 需要把 framework 的 stored replacement 与调用方 scratch 分开分析，不能仅凭 getter identity 归因。   |

这是诊断补充，不是卡顿修复；只有采集到对应事件并与 Perfetto 时间窗对齐后，才能改变 441 归因。

## 六、截至 2026-11-29 的原因判定

静态源码审计已排除一个额外的 DPIS 反射 writer：

- 直接取得并写入 ResourcesImpl.mMetrics 的路径集中在 ResourcesImplStoredMetrics.apply/applyDecision；
- Flutter metrics 是 clone 后传给 Flutter；
- ResourcesManager hook 改的是 Configuration，资源创建后的 seed 仍转发到 StoredMetrics；
- app/src 没有 ActivityThread.handleConfigurationChanged 的 mMetrics hook；
- 441 只作为 SettledMetricsRead.kt:319 的诊断比较值出现，392 与 1080x160 没有硬编码写入点。

因此当前最强解释仍是 QQ/framework 外部路径按照 1080 × 160 / 392 产生 441。这个判断在新的 boundary
事件没有采集到之前仍标为“静态倾向”，不能称为运行时闭环结论。

## 七、截至 2026-11-29 的当时下一步

1. 构建并安装含 boundary 事件的 Modern Debug 包，在 QQ 上只采集一次 cold start → 10
   次滚动；使用诊断自动化广播启动/结束采集，不手动点击保存。
2. 导出诊断包后先检查 resources_impl.replay_metrics_boundary 的三个阶段，再与同一时间窗的 Perfetto
   对齐；不要把 aggregate 累积快照当成第二次采集。
3. 若 framework_after 首次看到 441，下一动作只追 framework/QQ 写入边界；若 dpis_after 仍是目标值，下一动作只追
   getter 之后的外部写入。
4. 只有当 cold start、首次小窗、小窗内调整尺寸、滚动和交互均证明 mMetrics 在创建/更新后稳定，才分别 A/B
   关闭 ResourcesRead 和 Display supplement；不能同时删除两个入口。
5. 若 boundary 事件显示全局 cachedSettledTarget 跨 generation/package 命中，再单独修复缓存 identity
   约束；这与 441 writer 归因是两个问题，不能混在一个修复中。

## 八、结论

1. settledAfterUpdate 的回写机制有效，但文档此前把 predicate 写窄了；当前代码会在 compatRoute 判断前消费
   settled target。
2. fastPath 的 global-first cached target 仍有 package/generation/几何校验缺口。
3. 441 没有对应的 DPIS 未插桩反射 writer；当前静态证据倾向 QQ/framework 外部写入。
4. 新增 boundary 事件后，下一次设备采集可以把 framework 已写入、DPIS 回写失败、DPIS 回写后 QQ
   再写入三种情况区分开。
5. 在完成该采集前，不删除当前 compat 的 ResourcesRead 或 Display supplement，也不把短路优化宣称为卡顿根治。

## 2026-11-26 QQ reflection-ANR recovery and jank boundary

Status: the measured reflection hot path is fixed and the remaining broad jank question is open.

Two pre-fix QQ API 102 captures recorded real 5-second input-dispatch ANRs while
`ResourcesImplStoredMetrics` repeatedly resolved absent `mMetrics`/`mResourcesImpl` fields and
constructed `NoSuchFieldException` objects. The fix adds bounded metadata-only field caches:
successful fields and only fully confirmed missing fields are memoized; access/lookup failures
retry; the current `ResourcesImpl` and metrics instances are still fetched on every read.
`FieldLookupCacheTest` has 7/7 passing cases and `ResourcesImplStoredMetricsTest` has 2/2 passing
cases in both Modern and Legacy test tasks.

The rebuilt Modern APK (`897fbfc77917ED373CE9BD6ECF7850DEF4AEA42DE9F1BB5B566AB495AF2481EA`) was
installed and byte-for-byte verified on `192.168.5.130:5555`. With QQ at 110% COMPAT, explicit
`SplashActivity` cold launch completed in 1460 ms; the process remained alive for 15 seconds, the QQ
channel feed was visible, and no new ANR appeared in `dumpsys activity exit-info`. A matched
20-swipe sample then completed with the process alive.

The matched post-fix control was QQ adjustment off versus on at 110% COMPAT, both using the same
APK, explicit cold launch, 1.5 s settle, 20 alternating 350 ms vertical swipes, 1 s settle,
foreground screenshot, `gfxinfo`, and Perfetto trace. Off: 1506 frames, 20 janky (1.33%), p95/p99
17/17 ms, 4 missed vsync. On: 1447 frames, 19 janky (1.31%), p95/p99 17/17 ms, 3 missed vsync.
FrameTimeline metrics were comparable but not identical (off 1393 process frames/8 missed app
frames; on 1409/15). These are single controlled samples, so they establish ANR recovery and no
obvious post-fix regression, not a general claim that QQ or DPIS is now smooth. A custom main-thread
state query also showed a trace-edge 12.253 s runnable interval in the on trace with no waker,
inconsistent with the 1460 ms launch timing; that evidence is treated as inconclusive rather than
attributed to DPIS.

## 2026-11-27 r1723 Modern QQ ResourcesRead A/B

On authorized device 192.168.5.130:5555 (Android 17, QQ 9.3.80, Modern 2.3.3-debug.r1723, 110%
COMPAT), a marker-bounded cold-mini A/B kept ResourcesImpl enabled and changed only
`debug.dpis.viewport.disable_resources_read_package`: baseline read-back was `0`; ResourcesRead-off
read-back was `com.tencent.mobileqq`. Both reached the same mini frame `[759,144,1020,608]` with
workload windows 5195 ms and 4800 ms.

The baseline package recorded `SOURCE_INVARIANT_FAILURE/metrics_source_changed=5558`,
`SCOPE_FLIP=8`, `read_assert/from=441_to=436=9872`, and seven ResourcesImpl applications.
ResourcesRead-off recorded no source-change invariant failures or 441-to-436 read asserts, four
scope flips, and four ResourcesImpl applications. The result identifies ResourcesRead/source
observation as a high-confidence structural amplifier; it does not justify deleting the entire route
because existing Legacy evidence shows whole-route disable can break explicit COMPAT.

Perfetto process joins show baseline QQ main-process frames: 866, max 92.55 ms, average 10.35 ms;
ResourcesRead-off: 969, max 34.56 ms, average 6.77 ms. QQ main-thread traversal was 8756 ms total
with a 1578.87 ms maximum baseline versus 4692 ms total and 430.54 ms maximum off; inflate was
419.04 ms/14 slices versus 61.84 ms/6 slices. GC was also lower off (young concurrent mark compact
2045 ms versus 572 ms), while ImageDecoder remained present on both sides. These are one short
cold-mini A/B pair and require repeated loading, scrolling, and interaction captures before a
production claim.

Baseline restore verified QQ top-resumed/fullscreen/no mini caption. Baseline resize v2 verified
`[759,144,1020,608]` to `[583,144,1020,921]` with the historical `(759,608)->(450,950)` gesture. The
ResourcesRead-off restore attempt entered mini but did not produce a valid workload marker/package;
it is inconclusive, not a behavior regression. The diagnostic runner was corrected to tolerate
startup status-file creation and to fall back from receiver stop to Activity stop/package export;
its four existing tests pass. The experiment property was restored to `0` and QQ/DPIS were stopped.

Next experiment: split ResourcesRead configuration and display-metrics paths, then compare
ResourcesImpl-only, configuration-only, and metrics-only masks. Preserve COMPAT, cold-mini, resize,
and restore behavior. Do not claim QQ jank fixed from this single A/B.

## 九、设备闭环结果（2026-11-29）

本轮在授权设备 PJZ110、QQ compat、目标密度 436 上完成了三次采集：

- r1 只验证了 aggregate route，证明 boundary route 触发，但 detail 没有进入 timeline，不能用于归因。
- r2 修复 timeline detail 后，观测到 updateConfiguration 的典型顺序：framework_after 的
  storedDpi=480，dpis_after 的 storedDpi=436，storedMetricsApplied=true。没有看到 framework_after 首次产生
  441。
- r3 增加 stored_441 首次事件后，首次 441 读到发生在单独 ResourcesImpl episode，且早于该 episode 的
  updateConfiguration boundary；这排除了“同一 updateConfiguration after hook 把 441 写入 mMetrics”。
- r4 增加 ResourcesManager creation boundary 后，捕获到同一 ResourcesImpl 的完整顺序：before_seed 为
  storedDpi=480、targetDpi=436；随后 stored_441 读到同一 impl；随后 after_seed 为 storedDpi=436。DPIS
  seed 的返回值为 true 或 false，但目标始终是 436，从未以 441 为 target。

关键原始事件来自 r4 的 timeline：

-
resources_manager_creation_boundary/before_seed：createdIdentity=227637846、storedIdentity=247167703、configDpi=480、targetDpi=436、storedDpi=480；
- viewport.identity_probe/stored_441：input=247167703、impl=227637846、target=436；
- resources_manager_creation_boundary/after_seed：同一 createdIdentity/storedIdentity，storedDpi=436。

因此当前原因可以闭环到：

1. 441 在 DPIS 的 updateConfiguration after 回写和 ResourcesManager seed 之后仍会被重新观察到；
2. 所有 DPIS 写入事件的 target 都是 436，DPIS 没有 441 的写入目标或反射 writer；
3. 441 是 framework/QQ 外部并发写入或 framework 创建流程中的输入值，现有证据还不能在这两个外部 caller
   之间继续区分；
4. 读路由的 441→436 是修复/放大路径，不是 441 的源头。它解释了为什么读路由关闭后卡顿显著下降，但不能解释
   QQ 为什么会产生 441。

本轮验证结果：Modern 聚焦单测通过，Modern Debug APK 构建成功并安装到 192.168.5.130；Legacy Debug APK
也已构建成功；r4 诊断包 self-check 通过，session 完成 stop_accepted→package_ready。

## 十、下一步建议

只做一个下一动作：在同一 ResourcesImpl 的 480/436→441 变化窗口增加临时字段级写入捕获，记录 Java/ART
调用栈和写入线程；优先覆盖 ResourcesImpl.updateConfiguration、ResourcesManager createResources* 以及
QQ 进程中已知的 GlobalDisplayMetricsManager 路径。

该动作的判定标准是：捕获到第一条将同一 mMetrics.densityDpi 改为 441 的栈；若栈落在 QQ，才修 QQ
侧输入/重算；若栈落在 framework create/update，则修 DPIS 的入口时序或输入拦截。没有这条栈证据前，不删除
ResourcesRead，不删除 Display supplement，也不把 441→436 的短路优化当作根治。

## 十一、字段级写入捕获的可达性结论（2026-11-29 08:51）

按上一节建议尝试了真正的 JVMTI DisplayMetrics.densityDpi 字段修改监听：在主机用 Android 35 arm64 NDK
编译临时 agent，并在授权设备 PJZ110 上测试两种挂载方式。

- cmd activity attach-agent <QQ pid> /data/local/tmp/libdensitywatch.so 被 ActivityManagerService
  拒绝：SecurityException: Process not debuggable: com.tencent.mobileqq。
- 在 QQ 已注入的 DPIS hook 内调用 android.os.Debug.attachJvmtiAgent (...)，ART 返回同样的
  SecurityException: Can't attach agent, process is not debuggable。
- am set-debug-app --persistent com.tencent.mobileqq 不改变上述限制，测试后已执行 am clear-debug-app。
- 临时 property debug.dpis.density_watch_agent 已恢复为 none，设备未保留启用状态；self-attach
  入口也已从生产代码移除。

因此当前设备和 QQ APK 的安全边界不允许字段级 JVMTI 写栈捕获。不能把未捕获到 writer 解释成没有
writer；本调查继续以 r4 的 creation/update/read identity 边界为有效证据。下一步若必须取得裸字段写栈，需要使用可调试
QQ 构建或在启动前由 root 注入 native tracer；这已超出当前 DPIS hook 的安全改动范围，不在本轮擅自实现。

## 十二、ResourcesRead live mMetrics 与 441 上游归因（2026-11-29 10:07）

r7/r8 增加了一个此前缺失的边界：`ResourcesReadCallbacks.metrics` 中 `chain.proceed()` 返回对象与
`ResourcesImpl.mMetrics` 的 identity。

- r7 共记录 228 条 live writer 事件，`resultIdentity == storedIdentity` 为 228/228；因此 ResourcesRead
  不是只改临时副本，而是直接改写应用正在使用的 `mMetrics`。
- r7 的 target 只有 436：`392 -> 436` 4 次、`441 -> 436` 14 次、`436 -> 436` 210 次；`targetDpi=441` 为
  0。
- r8 在 11 条 `beforeDpi=441` 记录中，Configuration 始终为 `396x810/sw396@480`，metrics 始终为
  `1080x2208`，target 始终为 436；其中同时出现 `beforeDpi=392` 和 `beforeDpi=441`。

这组数据把因果关系进一步收窄为：

1. DPIS 发布的目标几何是 `396dp + 1080px + 436dpi`，并且确实把 436 写入 live `mMetrics`。
2. 441 不是 DPIS 的 target，也不是 ResourcesRead callback 计算出来的值；它在同一个 `ResourcesImpl`
   上作为外部输入出现。
3. `441 = round(1080 * 160 / 392)`，而 `436 = round(1080 * 160 / 396)`。这里的 392 和 441 都是
   `DisplayMetrics.densityDpi`，不是 dp 宽度。r8 同时观测到 `Configuration=396@480`，所以 392 不是 DPIS
   当前发布的 Configuration 值，而是同一个 live `mMetrics` 上游输入的另一种 densityDpi。
4. DPIS 的真实问题不是“写出了 441”，而是把 `mMetrics` 改成 436，同时允许 QQ/framework 继续在同一 live
   对象上写入另一套 densityDpi，形成同一 ResourcesImpl 内的密度竞争：`Configuration=396@480`、
   `mMetrics=392/441/436` 交替出现。ResourcesRead 再把 441 修回 436，形成 `392/441 -> 436` 往返。

因此当前可以把“由 DPIS 引起”的根因表述为： **DPIS 的 COMPAT 资源投影只统一了 `mMetrics` 的目标值，没有统一
QQ 用来重算系统密度的 392dp 基线；同时 ResourcesRead 直接修改 live `mMetrics`，把这套冲突放大成高频的外部重写与
DPIS 修正循环。** 这解释了 441→436 的来源关系和卡顿相关性，但还没有字段写栈，不能声称已经证明 QQ 的具体
setter 或 framework 具体调用者。

字段级 JVMTI 捕获仍受 QQ production 进程不可调试限制；下一步若要把“QQ 内部 setter”与“framework 入口传入的
scratch metrics”二选一，必须取得可调试 QQ 构建或在进程启动前注入 native field-write tracer。

## 十三、r9 捕获到 QQ 的 DisplayMetrics 复制调用方（2026-11-29 10:19）

r9 在 QQ 进程内临时 hook 了 `DisplayMetrics.setTo` 和 `setToDefaults`。hook 不改字段，只在采集开启且前后密度包含
392 或 441 时记录调用方。

实际捕获 27 条 `display_metrics_copy_writer` 事件，关键顺序如下：

- `GlobalDisplayMetricsManager#adjustDisplayMetrics:67` 的 `setTo` 调用中，source 的
  `densityDpi=392`；
- `FontSettingManager#setCustomDensity:107` 的 `setTo` 调用中，source 的 `densityDpi=441`；
- 因此 r9 的 `setTo` 是复制边界，不应被表述为“setTo 直接写出 392/441”；字段赋值发生在这些方法内部、或发生在它们调用
  `setTo` 之前；
- 同一调用链在 `com.tencent.mobileqq`、`com.tencent.mobileqq:MSF` 和 `com.tencent.mobileqq:qzone`
  中均出现；
- 随后 ResourcesRead live writer 继续把 `441 -> 436`，其 target 仍为 436。

r15 进一步记录了 source 和 receiver identity。典型序列是：`FontSettingManager#setCustomDensity` 的
source identity 与 ResourcesRead 同一时刻的 live `ResourcesImpl.mMetrics` identity 相同，但 receiver
是另一个对象。也就是说，QQ manager 确实读到了已经处于 392/441 状态的 live metrics，并把它复制到 QQ 的其他
metrics 对象；r15 不能单独证明具体字段赋值语句的位置。

这已经把 441 的来源从“framework 或 QQ 未知外部 writer”收窄为 QQ 自己的字体/显示密度链；但准确的字段
setter 仍未捕获。可以确认 441 不是 DPIS 写入值，不能把 `setTo` 本身称为 441 的直接写入点。

当前 ownership 判断：DPIS COMPAT 将 live `mMetrics` 投影到 436，而 QQ 的 `FontSettingManager` /
`GlobalDisplayMetricsManager` 在同一个 live source 上继续维护自己的 392/441 状态；DPIS 的
ResourcesRead 回调再修回 436。最小正确方案不是在 `setTo` 上拦截，也不是简单禁用 QQ manager，而是继续确认
manager 内部字段赋值/调用条件，然后把“viewport density=436”和“字体缩放”拆成两个 owner。若 QQ 字体链必须改
live `densityDpi`，DPIS 应在 manager 边界适配其字体意图，而不是在 ResourcesRead 中与它争写。

## 十五、静态字节码确认 QQ 的两个 metrics owner（2026-11-29 12:03）

对设备上的 QQ base APK 使用 Android `apkanalyzer dex code` 做定向反汇编，未依赖完整 APK JADX。静态结果：

- `FontSettingManager` 定义了 `customMetrics: DisplayMetrics` 和 `systemMetrics: DisplayMetrics`；
- `setCustomDensity(Context, float, boolean)` 先取 `context.getResources().getDisplayMetrics()`，再把
  `systemMetrics` 作为基线，写入返回对象的 `density`、`scaledDensity`、`densityDpi`，最后在启用分支执行
  `customMetrics.setTo(v3)`；
- 其 `densityDpi` 计算是 `(int)(systemMetrics.densityDpi * (fontLevel / 16f))`，因此 441 是 QQ
  字体缩放链的计算结果；
- `GlobalDisplayMetricsManager.adjustDisplayMetrics(Context, float, boolean, boolean)` 同样先取
  `Resources.getDisplayMetrics()`，直接写入该对象的 `density`、`densityDpi`、`scaledDensity`，然后复制到
  QQ 的 `sQQDisplayMetrics`；
- `GlobalDisplayMetricsManager.checkDensity(Resources)` 会比较返回 metrics 与
  `FontSettingManager.customMetrics` 的 identity；identity 不同时会构造 Configuration 并调用
  `Resources.updateConfiguration(..., customMetrics)`。这解释了 r16 “每次返回临时 clone”后出现
  Configuration 441 的副作用。

静态部分标记为 **seen**（字节码指令和字段签名已见），没有把混淆类之外的调用者推断成已证实事实。

## 十六、r17/r18 ownership 实验（2026-11-29 12:29）

r17 使用稳定 owner 方案但没有解析到 QQ field，行为等同基线；r18 加入 app/context/currentApplication
ClassLoader fallback 后成功解析：

- 主进程、`com.tencent.mobileqq:MSF`、`:qzone`、`:wxa_container0` 均记录
  `qq_manager_metrics_owner_lookup=resolved`；
- QQ manager 的 `Resources.getDisplayMetrics()` 返回 QQ 自己稳定的
  `FontSettingManager.customMetrics`，不再返回 DPIS live `ResourcesImpl.mMetrics`；
- r18 共 6,929 条 owner 路径事件，`resources_read.metrics_live_writer` 的 106 个密度迁移全部为
  `436 -> 436`；`392 -> 436` 与 `441 -> 436` 均为 0；
- `display_metrics_copy_writer` 为 0，`config=396x810/sw396@441` 为 0，`metrics=1080x2208@441` 为 0；
- r18 诊断包 self-check 通过，QQ target 正常退出，未见 FATAL EXCEPTION 或 ANR；analyzer 的 viewport
  section 保持 `config=396x810/sw396@480` + `metrics=1080x2208@436`；
- 性能结论仍未闭环：包末尾为 `reason=no_marker_stream`，因此只能确认 density ownership 和资源一致性，不能据此宣称
  startup/scroll/click jank 已修复。

实验开关是 debug-only property：
`debug.dpis.viewport.qq_manager_metrics_owner_package=com.tencent.mobileqq`。未设置或设为其他值时不启用；实验结束已恢复为
`none`。当前实现仍是候选诊断适配，不应在没有完整 marker-bounded workload 和 jank 对照前改成默认行为。

## 十七、r19 marker-bounded scroll 验证（2026-11-29 12:37）

使用仓库正式脚本 `scripts/run_qq_viewport_regression.py --scenario scroll`，10 次 swipe，
`workloadAvailable=true`，诊断 trace 46.45 秒。结果：

- analyzer self-check 通过；viewport section 保持 `config=396x810/sw396@480` +
  `metrics=1080x2208@436`；
- r19 的 `qq_manager_metrics_owner_lookup` 解析成功，`qq_manager_metrics_isolation` 事件被限制在
  debug 诊断上限内；
- `config=396x810/sw396@441`、`metrics=1080x2208@441`、`display_metrics_copy_writer` 均为 0；
- workload marker 可用，滚动场景完成，但 trace 的 `[performance-summary] entries=0`，没有可报告的 frame
  p95/p99。因此只能确认稳定 owner 在正式 scroll 路径中没有引入密度/配置回归，不能声称 jank 已修复。

r20 使用最终改名后的 property 做 3 次 scroll smoke，`workloadAvailable=true`，owner lookup=8，owner
isolation=252，Configuration/metrics 441 仍为 0；property 已恢复为 `none`。

## 十八、QQ 启动卡顿与 read-route 修复（2026-11-29）

用户提供的 QQ 9.3.80 诊断包显示 319 个 frame，其中 138 个超过 16.67ms，p99=101.96ms，最大 2.003s。两个最长
frame 都是 SplashActivity 的 Choreographer#doFrame -> traversal -> layout，内部包含大量 inflate。同时有
Resources.Theme.obtainStyledAttributes 锁竞争、RFW_AsyncInflate 等待和最长 1.29s 的并发 GC。

该包的 automation-workload 为 state=unavailable, reason=outside_session，因此只证明启动阶段，不证明滚动/点击卡顿。DPIS
route 的 measured duration 没有超过微秒级，不能把长帧直接归因于 DPIS 写入。

但现有 HookExecutionPlanner 的历史设备对照注释记录：DPIS compat read route 开启时，QQ async inflater 的
192 次 inflate 中 147 次被推回主线程；关闭 DPIS 后 208 次仍保持异步，TextView 构造从 7.9ms 降到
1.4ms。基于这条已存在的设备证据，新增 QqCompatReadRoutePolicy：QQ 在 COMPAT 模式不再安装 viewport
ResourcesRead hook，仍保留 ResourcesManager 和 ResourcesImpl 的目标投影。

同时增加 stable metrics fast path：当 read result 已满足 decision 的 density、scaledDensity 和 pixel
policy 时，不再读取 stored metrics 或重复 apply。该改动已通过 focused unit test；设备 A/B
尚未完成，因为授权设备当前不在 ADB 列表。

## 2026-11-29 COMPAT Configuration density candidate

A 2026-11-29 candidate changed COMPAT to write the settled target density into Configuration.
Modern/Legacy Debug assembly and focused policy tests passed, and the Modern device runs kept QQ
alive while cold-mini, restore, and in-mini resize remained functionally correct. The candidate did
not close the performance invariant: the first runs reported 31626 cold-mini, 3704 restore, 61631
in-mini resize, and 4054 in the 10-swipe scroll package; a final same-workload run on the final APK
reported 618287 read_assert/from=441_to=436. Because the result was not near zero and was not
stable, the candidate was reverted to the original COMPAT policy. No jank fix is claimed. Evidence
packages remain under .tmp/qq-compat-density-* and copied ZIPs under E:\System\Downloads.

## 十九、2026-12-01 r1886 QQ 110% COMPAT cold-restart replay

Modern `2.3.3-debug.r1886-eb1c19df` 的 `qq-scale-110-restart-after-api/diagnostic.zip`（SHA-256
`c74b518f07cd33cee5b05652e2df1d143812e91b857718049fcb555d1a705242`）记录 QQ 冷停止后以 110%、AUTO
请求、COMPAT 生效启动。`resourcesReadRouteEnabled=false`；ResourcesImpl 五次投影到 396x810、metrics
density 436，Configuration density 保持 480；ResourcesManager 配置投影 applied 8 次、skipped 14
次，viewport audit violations 为 none。

`resources_impl.replay_metrics_boundary` 记录 26 次 `framework_after`，stored density 均为 480。随后
`applyStoredMetricsAfterUpdate` 在 23 次 `dpis_after` 成功恢复到 436（`storedMetricsApplied=true`）；另外
3 次 post-hook 记录的 `configDpi=0`、`storedMetricsApplied=false`，stored density 保持 480。包中没有
`read_assert/from=441_to=436`、`SOURCE_INVARIANT_FAILURE` 或 `gateDecision=REJECT`。因此这次记录显示
framework 回放会短暂替换 metrics，但 DPIS 随后重申 target；不支持“每次 replay 后 target 都丢失”的判断。

Configuration density 480 仍是 COMPAT 既有行为。此前将 target density 写入 Configuration 的候选因
read-assert churn 已撤回（见本目录 2026-11-29 COMPAT Configuration density candidate）。本包验证路由状态，不验证可见
UI 尺寸。离线对比旧 110% 与本次重启后的 QQ 主界面截图，布局观感一致，且两次 mini frame 都是
`[759,144,1020,608]`；100% 截图停留在启动页，不能作为同屏视觉基线。测试结束后已恢复 QQ 100%，另一次 DPIS
automation GET 确认 scale 100%、stored AUTO、effective COMPAT。

## 2026-12-01 r1886 QQ scale 95–120 route sweep

The authorized `192.168.5.130:5555` sweep used six fresh, marker-bounded cold-mini captures at 95%,
96%, 110%, 116%, 117%, and 120%, all with Modern `2.3.3-debug.r1886-eb1c19df`, AUTO→COMPAT,
ResourcesRead disabled, non-null mini frame `[759,144,1020,608]`, and workload marker available. No
Perfetto data was inspected. The DPIS API independently read back each configured scale before
capture.

| Scale | Display target width×height | Target metrics density |               DPIS post-hook stored density |
|------:|----------------------------:|-----------------------:|--------------------------------------------:|
|   95% |                  342×700 dp |                505 dpi | 505 dpi (24 applied; 3 `configDpi=0` skips) |
|   96% |                  346×708 dp |                499 dpi |               499 dpi (23 applied; 3 skips) |
|  110% |                  396×810 dp |                436 dpi |               436 dpi (22 applied; 3 skips) |
|  116% |                  418×855 dp |                413 dpi |                413 dpi (6 applied; 3 skips) |
|  117% |                  421×862 dp |                410 dpi |               410 dpi (24 applied; 3 skips) |
|  120% |                  432×883 dp |                400 dpi |               400 dpi (24 applied; 3 skips) |

Every capture had zero `SOURCE_INVARIANT_FAILURE`, `gateDecision=REJECT`, and
`read_assert/from=441_to=436` occurrences. The target is therefore not clamped or lost in the DPIS
configuration-to-projection path for the reported interval. The equal mini-window frame is shell
geometry, not proof that QQ's rendered content changes or remains unchanged. These captures do not
reveal which QQ resource/layout branch was selected, so they do not establish that a `sw420dp`
breakpoint explains the perceived boundary. The user's visual report remains compatible with QQ-side
resource/layout behavior, but that cause is not yet proven. The sweep restored the original 115%
AUTO/COMPAT setting and an independent GET confirmed it.

## 2026-12-01 r1886 QQ owner-metrics isolation A/B

At the restored 115% AUTO→COMPAT configuration, two sequential marker-bounded `cold-mini` captures
used the same r1886 runner with `--no-perfetto`. Baseline had `qq_manager_metrics_owner_lookup=0`
and `qq_manager_metrics_isolation=0`. With only
`debug.dpis.viewport.qq_manager_metrics_owner_package=com.tencent.mobileqq` enabled before the
experiment, the owner lookup resolved in the main, `:MSF`, and `:qzone` processes, and 99
`qq_manager_metrics_isolation` events returned `FontSettingManager.customMetrics` instead of the
live ResourcesImpl metrics.

Both captures reached the same mini frame `[759,144,1020,608]`, had available workload markers, and
projected the same 115% display target `414x847` with metrics density 417. Baseline recorded 9
replay boundaries; isolation recorded 25 and had the same DPIS target. Both had zero
`SOURCE_INVARIANT_FAILURE`, `gateDecision=REJECT`, and `read_assert/from=441_to=436`. The
screenshots showed different QQ list content and both activity dumps still identified
`SplashActivity`; therefore this A/B proves the isolation hook executed and separates the QQ owner
from the live DPIS metrics, but it does not prove visible scale repair. The debug property was
cleared to `none`, and a final DPIS GET confirmed 115% AUTO/COMPAT.

## 2026-12-02 r1886 QQ 110% owner-isolation startup trace

The user-provided `dpis-diagnostic-com.tencent.mobileqq-20261201-235552-20261201-235624.zip`
(SHA-256 `cc4b4ced82c0769a88f2a4fa147ec82067546663bcc66d31b7dac1f42f0ceee2`) records 110%
AUTO→COMPAT with `systemHooksEnabled=false`, ResourcesRead disabled, and the QQ metrics-owner
isolation property active. Owner lookup resolved in QQ main, `:MSF`, and `:qzone`; 104 isolation
events returned QQ `FontSettingManager.customMetrics`. ResourcesImpl applied 396x810 at 436dpi three
times. Of nine replay callbacks, six had `configDpi=480` and DPIS re-applied stored 436; three
`configDpi=0` callbacks skipped. There were no source invariant failures, viewport rejects, or
441→436 read assertions.

The 31.724-second trace has `automation-workload=unavailable/outside_session` and
`performance-summary entries=0`, so it cannot be bound to the user's exact startup interval or used
as a matched isolation/no-isolation performance A/B. It nevertheless records 1,713 QQ frames: mean
16.856ms, p50 12.572ms, p95 23.743ms, p99 32.493ms, max 2.022s; 359 exceeded 16.67ms and 17 exceeded
33.3ms. The longest frame was on `SplashActivity`; its 2.022s interval overlaps 1.997s main-thread
Running. Main-thread traversal/layout reached 2.013s/1.998s. This is direct evidence of heavy QQ UI
work in the captured interval, not DPIS attribution.

The same trace records 8,177 `Resources$Theme.obtainStyledAttributes` monitor-contention slices
totaling 7.251s waiter time, led by `RFW_AsyncInflate` waiting on itself (3.167s) and waiting on
main (0.915s). It also directly records about 14ms aggregate monitor wait at
`VMStack.getThreadStackTrace`, plus JIT compilation of the owner-check methods. The current debug
hook scans the caller stack on QQ `Resources.getDisplayMetrics()` calls while isolation is enabled;
this is a real optimization target, but its observed wait is far below the multi-second frames and
is not their sole cause. No-isolation Perfetto control is unavailable, so do not claim the switch
improved or caused measured performance.

The user's observation that scaling now responds, together with the resolved owner events and prior
QQ writer captures, supports making the ownership boundary the production target: QQ density
managers operate on QQ-owned `customMetrics`, while DPIS owns live ResourcesImpl viewport metrics.
Do not promote this stack-scanning debug switch unchanged. Replace caller discovery with a narrowly
scoped QQ manager boundary, preserve font behavior, then compare marker-bounded same-screen
cold/warm startup and interaction traces before judging performance. Full SQL, schema, and evidence
limits are in [
`dpis-diagnostic-com.tencent.mobileqq-20261201-235552-20261201-235624.zip_analysis.md`](E:/System/Downloads/Localsend/dpis-diagnostic-com.tencent.mobileqq-20261201-235552-20261201-235624.zip_analysis.md).

## 2026-12-02 QQ manager-owned metrics implementation

The owner bridge hooks QQ 9.3.80 `FontSettingManager.setCustomDensity(Context,float,boolean)`,
`needToSet(Resources)`, and `doFontLevelSetting(Context,boolean,boolean)`, plus
`GlobalDisplayMetricsManager.adjustDisplayMetrics(Context)`, its private four-argument density
overload, `densityResourceSetToOrigin(Context)`, and `checkDensity(Resources)`. During those
synchronous calls, `Resources.getDisplayMetrics()` returns `customMetrics` inside a lazy ThreadLocal
scope, cleared in `finally` across nesting and exceptions. The bridge installs only when the QQ
app-process plan has viewport emulation and resource hooks enabled; it does not depend on global
logging. Probe logging, configuration interception, and metrics-copy probes remain behind global
logging. Handles are retained for hot-reload cleanup; Modern package-ready replay retries with the
app classloader, and unknown method signatures fail closed.

This replaces the experimental per-read stack scan, not QQ font behavior. The user's report is not a
matched route or performance measurement; the prior trace supports the ownership target but does not
prove this implementation fixes visible scale or jank.

Verification in this worktree: the focused Modern scope, package-ready wiring, probe, and hot-reload
tests passed (21 tests, zero failures). Full Modern Debug ran 2,311 tests and Legacy Debug ran
2,318; each flavor has the same five failing `ResourcesImpl` route assertions (`432!=360`,
`320!=360`, `299!=248`, `288!=230`, `432!=360`). The changed QQ owner hook path is not exercised by
those failing route tests; their failures remain unresolved and are not counted as passes. Modern
and Legacy Debug APK assemblies both succeeded. Device verification was not completed: the
previously authorized `192.168.5.130:5555` reconnected, then returned `device offline` during
read-only inspection. No APK was installed, no QQ runner was started, and no QQ configuration or
property was changed.
