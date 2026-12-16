# QQ ResourcesRead 卡顿收口 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this
> plan task-by-task. Steps use checkbox (- [ ]) syntax for tracking.

**Goal:** 保留 ResourcesRead 必要的缩放补全，同时停止已由 ResourcesImpl
发布的结果重复解析和重复改写，并用一轮完整设备证据决定是否保留候选修复。

**Architecture:** 保持单向责任链：source -> scope -> owner -> target -> resolution -> effects ->
publication -> observation。ResourcesImpl 是创建期 viewport 结果的主要 owner；ResourcesRead
只负责读取时的必要补全。ResourcesRead 不得把 published result 当 fresh source，也不得用关闭整条 read
route 来掩盖重复 owner。

**Tech Stack:** Kotlin、Android 17、YukiHook Modern/Legacy、Gradle、JUnit4、ADB、Perfetto
trace_processor、scripts/run_qq_viewport_regression.py。

---

## 当前边界

- 不关闭 ResourcesRead。
- 不把 441 -> 436 的必要补全改成 pass-through。
- 不以 counters 归零作为完成条件。
- 不回退工作区中其他 agent 或用户已有的大范围迁移改动。
- 当前保留的结构性改动：删除 ResourcesRead display callback 中独立的 AppProcessDensityProjection
  二次投影；保留 SettledMetricsRead 和 generic fallback。
- ALREADY_APPLIED_RESULT 实验已否定：命中后 workload window 延长到约 17 秒，不列为当前候选。
- 当前缺失：只改变 WindowScopeResolver 锁状态的独立 Perfetto，不能把 ResourcesRead A/B 归因给摘锁。

## 文件职责地图

- Modify:
  app/src/main/java/io/github/kwensiu/dpis/viewport/platform/resources/read/ResourcesReadCallbacks.kt：只负责
  ResourcesRead 回调分流，不再直接拥有第二个 display viewport resolver。
- Modify: app/src/main/java/io/github/kwensiu/dpis/viewport/state/ResourcesMetricsReadReuse.kt：区分物理
  source 与已应用 result；管理同一 Resources identity、generation、scope、configuration 下的 result
  reuse。
- Inspect/possibly modify:
  app/src/main/java/io/github/kwensiu/dpis/viewport/platform/resources/read/SettledMetricsRead.kt：保留
  441 -> 436 的必要写入，并确认 settled result 能在 display read 中被消费。
- Inspect/possibly modify:
  app/src/main/java/io/github/kwensiu/dpis/viewport/platform/resources/read/ResourcesReadFallback.kt：确保
  settled miss 不把 projected metrics 重新当作 fresh source。
- Test: app/src/test/java/io/github/kwensiu/dpis/viewport/ResourcesMetricsReadReuseTest.kt 和
  app/src/test/java/io/github/kwensiu/dpis/runtime/resources/ResourcesReadMetricsReuseTest.kt：只覆盖可调用的
  source/result 规则。
- Modify: scripts/run_qq_viewport_regression.py：保留现有 marker/ZIP 修复；仅在当前脚本缺少交互动作时增加一个短
  interaction workload，不扩大为长期自动化框架。
- Update: docs/modern-runtime-resync.md、docs/legacy-runtime-resync.md：记录候选改动、证据、停止条件和未验证项。

## Task 1: 冻结当前候选和验证输入

**Files:**

- Read:
  ResourcesReadCallbacks.kt、ResourcesMetricsReadReuse.kt、SettledMetricsRead.kt、ResourcesReadFallback.kt
- Read: docs/modern-runtime-resync.md、docs/legacy-runtime-resync.md
- Read: scripts/run_qq_viewport_regression.py

- [ ] Step 1: 建立相关 diff 清单

Run: git diff --
app/src/main/java/io/github/kwensiu/dpis/viewport/platform/resources/read/ResourcesReadCallbacks.kt
app/src/main/java/io/github/kwensiu/dpis/viewport/state/ResourcesMetricsReadReuse.kt
app/src/main/java/io/github/kwensiu/dpis/viewport/platform/resources/read/SettledMetricsRead.kt
app/src/main/java/io/github/kwensiu/dpis/viewport/platform/resources/read/ResourcesReadFallback.kt
scripts/run_qq_viewport_regression.py docs/modern-runtime-resync.md docs/legacy-runtime-resync.md

Expected: 只识别本计划相关改动；其他迁移文件保持未触碰。

- [ ] Step 2: 固定设备属性基线

Run on 192.168.5.130:5555:

adb -s 192.168.5.130:5555 shell getprop debug.dpis.viewport.disable_resources_read_package
adb -s 192.168.5.130:5555 shell getprop debug.dpis.viewport.disable_display_read_package

Expected: 两个值都为 0 或其他明确的非匹配值。实验前后必须读回相同的恢复值。

- [ ] Step 3: 记录候选包身份

Run:

adb -s 192.168.5.130:5555 shell dumpsys package io.github.kwensiu.dpis
Get-FileHash -Algorithm SHA256 app/build/outputs/apk/modern/debug/app-modern-debug.apk

Expected: 记录 Modern APK hash、versionName、versionCode；旧安装包不能作为新证据。

## Task 2: 验证 source/result 与 scope 调用量

**Files:**

- Modify: ResourcesMetricsReadReuse.kt
- Modify: ResourcesReadCallbacks.kt
- Test: ResourcesMetricsReadReuseTest.kt
- Test: ResourcesReadMetricsReuseTest.kt

- [ ] Step 1: 记录现有 source/result 交替和 scope 计数

使用现有 marker-bounded 诊断包，记录 441 -> 436、decision_miss_source_changed、SCOPE_FLIP、ResourcesRead
实际写入和 resolve 相关事件。不要把 ALREADY_APPLIED_RESULT 作为目标。

测试必须区分 physical source、published result、borrowed display result 和 UNKNOWN scope。

- [ ] Step 2: 对照两组已有 trace

对比 `.tmp/qq-r1723-cold-mini-baseline-v2/pack/perfetto-trace.pftrace` 和
`.tmp/qq-r1723-cold-mini-read-off/pack/perfetto-trace.pftrace`。明确这是 ResourcesRead on/off
A/B，不是摘锁 A/B。

- [ ] Step 3: 只在证据充分时修改

若同一 marker workload 证明几何/scope 误判导致重复 resolve，再修改对应 owner 或 cache 条件。不得用新的
early return 吞掉必要的 441 -> 436 补全。

- [ ] Step 4: 保留必要 read 补全

SettledMetricsRead 仍必须允许 physical 441 输入写成目标 436。只有当前 metrics 已经等于已发布 result
时才短路。不要把 display read gate 改成无条件 return。

- [ ] Step 4: 运行现有 focused tests，只有在生产语义发生变化时补测试。

Run the same two Gradle test selectors.

Expected: PASS；失败时只修复 source/result 语义，不放宽测试或删除缩放行为。

## Task 3: 删除第二个 display resolver owner

**Files:**

- Modify: ResourcesReadCallbacks.kt
- Inspect: ResourcesReadFallback.kt、ViewportMetricsRead.kt、SettledMetricsRead.kt

- [ ] Step 1: 证明旧分支的责任重复

确认 ResourcesRead display callback 不再直接调用独立的
AppProcessDensityProjection.applyMetrics。保留以下顺序：

1. 已发布 result 的 exact hit。
2. SettledMetricsRead 消费已授权 target。
3. 必要的 read fallback。
4. 没有 authority 时 pass-through 或明确 NO_DECISION。

- [ ] Step 2: 检查 source publication 不变量

对每个 remember/publish 调用确认：

- source 字段只保存 callback 提供的 physical source。
- result 字段只保存本次 projection 的 output。
- published result 不会进入下一次 relative baseline。
- 不同 Resources identity、scope、generation 不共享旧 cache。

- [ ] Step 3: 运行编译和最小 focused tests

Run:

.\\gradlew.bat :app:testModernDebugUnitTest --tests
io.github.kwensiu.dpis.runtime.resources.ResourcesReadRelativeScaleTest --tests
io.github.kwensiu.dpis.runtime.resources.ResourcesReadStableDensityTest --tests
io.github.kwensiu.dpis.runtime.resources.ResourcesImplStoredMetricsTest --no-daemon
--no-configuration-cache

Expected: PASS；这些测试只证明 JVM 合约，不证明设备卡顿已修复。

## Task 4: 做一次完整但短的设备闭环

**Files:**

- Build:
  app/build/outputs/apk/modern/debug/app-modern-debug.apk、app/build/outputs/apk/legacy/debug/app-legacy-debug.apk
- Use: scripts/run_qq_viewport_regression.py
- Evidence: .tmp/qq-closeout-*

- [ ] Step 1: 构建双 flavor

Run:

.\\gradlew.bat :app:assembleModernDebug :app:assembleLegacyDebug --no-daemon
--no-configuration-cache

Expected: both assemble tasks succeed。记录 exact APK hashes before installation。

- [ ] Step 2: 安装并确认 Modern

Run:

adb -s 192.168.5.130:5555 install -r app/build/outputs/apk/modern/debug/app-modern-debug.apk

Then force-stop DPIS and QQ, set both debug route properties to 0, read them back, and confirm
installed version/hash.

Expected: install returns Success；evidence interval contains Modern only。

- [ ] Step 3: Run cold-mini

Run:

python scripts/run_qq_viewport_regression.py --device 192.168.5.130:5555 --scenario cold-mini
--output .tmp/qq-closeout-cold-mini

Expected: same mini frame [759,144,1020,608]；status has
workload_started、workload_ended、package_ready；ZIP reports automation-workload state=available。

- [ ] Step 4: Run restore and resize

Run restore with a fresh output directory, then resize with the known effective gesture (759,608)->
(450,950) and another fresh output directory。

Expected: restore reports fullscreen/top-resumed/no mini caption；resize reports a changed stable
frame across three samples。Any missing marker invalidates performance conclusions but does not erase
the functional window evidence。

- [ ] Step 5: Add one short interaction workload if the runner lacks it

Use the existing explicit Activity/marker contract。The workload must contain one content swipe and
one stable-content tap after the QQ main UI is visible。Do not use monkey、UI 保存并开始、or an
unbounded stress loop。

Expected: one valid marker-bounded interaction session with screenshot、window dump、ZIP and trace。

- [ ] Step 6: Analyze only marker-bounded Perfetto

Compare current candidate with baseline v2 and ResourcesRead-off only for：

- QQ main-process frame count and maximum/average frame duration。
- Main-thread traversal and inflate。
- GC and image decode。
- DPIS ResourcesImpl writes、ResourcesRead writes、resolve 调用量、scope 计数和 source/result
  transitions。

Expected: no claim from counters alone。Attribute QQ GC/image decode separately from DPIS route work。

## Task 5: Go/no-go decision and documentation

**Files:**

- Update: docs/modern-runtime-resync.md
- Update: docs/legacy-runtime-resync.md
- Optional modify: only the files proven by Task 4

- [ ] Step 1: Keep the candidate only if all hard gates pass

Keep only changes that pass the source/result and functional gates：

- full scaling remains correct;
- cold-mini、restore and resize remain functional;
- interaction workload has valid markers and ZIP;
- no reproducible new long-frame regression versus the same candidate baseline;
- source/result identity remains valid。

- [ ] Step 2: Revert only the failing candidate layer when a gate fails

ALREADY_APPLIED_RESULT 已有反例，不得重新保留为修复。若几何或 owner 改动破坏缩放，恢复该候选分支并冻结证据；不得关闭
ResourcesRead。

- [ ] Step 3: Record exact evidence

Append package hash、version、device、property readbacks、labels、marker states、ZIP
hashes、frame/thread/GC results、functional screenshots and unresolved limits。State explicitly whether
the result is candidate retained、candidate rejected、or inconclusive。

- [ ] Step 4: Run final checks only after a decision

Run:

git diff --check
.\\gradlew.bat :app:assembleModernDebug :app:assembleLegacyDebug --no-daemon
--no-configuration-cache

Run :app:testAllDebugUnitTests only after the production candidate is declared stable。Do not
repeatedly run the full suite during diagnosis。

## Stop Conditions

Stop this investigation and report the result when one of these conditions occurs：

1. 结构性候选通过功能和短交互门槛，并且没有可复现的新长帧回归。
2. 候选在新 session 中两次破坏缩放、resize、restore 或 marker integrity。
3. 剩余问题通过同一 workload 隔离为 QQ GC/image decode，而不是 DPIS route work。
4. 剩余差异只有必要的 441 -> 436 read-time correction，且 marker-bounded 用户操作没有回归。

Do not report QQ 卡顿已修复 unless the marker-bounded loading、scrolling and interaction evidence
supports it。
