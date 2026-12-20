# QQ viewport 几何基准错位与 inflate 串行化：历史发现记录

日期：2026-11-28
分支：work/per-user-config-runtime
状态：历史发现记录；不是当前待执行的修复清单
证据来源：

- .tmp/qq-current-cold-mini-read-on 诊断包（6175 行，Modern r1725 之前的候选包）
- .tmp/qq-r1723-cold-mini-baseline-v2（Perfetto，DPIS 正常）
- .tmp/qq-r1723-cold-mini-read-off（Perfetto，关闭 ResourcesRead）

## 结论（2026-11-28 修订）

用户目标是对症卡顿，不是缩放。前一版文档只分析了缩放一致性，方向不完整，本节修订。

ResourcesRead 开启与关闭的 A/B 显示：ResourcesRead 开启时 QQ inflate 和长帧更重。这个结果证明
ResourcesRead 路径与卡顿存在强相关，但不能单独区分几何误判、重复 resolve、锁竞争或 QQ 自身资源锁的贡献。

文档还记录了 WindowScopeResolver contention 和三处几何基准风险。它们是待验证的因果假设，不是已完成的摘锁实验结论。

## 卡顿量化对比

两条 trace 各一次采集，同一设备、同一 QQ 版本、同一 mini frame [759,144,1020,608]。

| 指标             | baseline v2（DPIS 正常） | read-off（关闭 ResourcesRead） | 倍率     |
|------------------|--------------------------|--------------------------------|----------|
| inflate 次数     | 92                       | 96                             | 基本相同 |
| inflate 总耗时   | 8810 ms                  | 4075 ms                        | 2.16 倍  |
| inflate 单次平均 | 95.8 ms                  | 42.4 ms                        | 2.26 倍  |
| inflate 单次最大 | 1034.9 ms                | 397.3 ms                       | 2.60 倍  |
| traversal 总耗时 | 8756 ms                  | 4692 ms                        | 1.87 倍  |
| 长帧最大         | 1579 ms                  | 431 ms                         | 3.66 倍  |

inflate 次数几乎相同，单次耗时却翻倍。这排除了“QQ 加载了更多内容”，指向执行环境被拖慢。

## 锁竞争定位（未完成归因）

baseline v2 中按线程统计 monitor lock 等待：

| 线程                     | 等待次数 | 总等待 |
|--------------------------|----------|--------|
| RFW_AsyncInflate-1       | 494      | 939 ms |
| RFW_AsyncInflate-2       | 457      | 865 ms |
| RFW_AsyncInflate-3       | 504      | 707 ms |
| DefaultDispatcher-worker | 306      | 519 ms |
| QQ 主线程                | 648      | 226 ms |

三个 RFW_AsyncInflate 的等待与 QQ 资源加载同步出现。read-off 中同类等待更少，但该 A/B 同时改变了
ResourcesRead 开关，不能把差值归因于 WindowScopeResolver 摘锁。

Perfetto 明确记录过一类等待方与持有方：

    monitor contention with owner RFW_AsyncInflate-1-156 (26937)
      at WindowScopeResolver.resolve(WindowScopeResolver.kt:40) waiters=2

持有锁的方法就是 DPIS 的 WindowScopeResolver.resolve。

## 锁状态（当前代码)

当前文件：app/src/main/java/io/github/kwensiu/dpis/viewport/window/WindowScopeResolver.kt:28-55

当前 resolve 没有外层 @Synchronized。第 40 行的 synchronized (this) 只复制 detectors 快照；反射和
detector 链在锁外执行。@Synchronized 仍用于 register 与 resetForTest。

因此本文旧版“删除 resolve 外层 @Synchronized”的建议已经完成或与当前代码不对应。本文没有摘锁后的独立
Perfetto，不能报告摘锁收益。

## 前一版结论的修正说明

前一版曾记录“DPIS 在 1579ms 长帧中仅占 66ms，因此删掉也救不回该帧”。该计算只统计了 DPIS 自身切片耗时，遗漏了
DPIS 对 QQ 执行效率的拖累。修正后的结论：

- DPIS 自身 CPU 切片确实小（110 个切片 66ms）
- DPIS 造成的 QQ 等待时间大（inflate 单次翻倍，合计多出约 4.7 秒）
- 卡顿体感来自后者

这也是“不开诊断也卡顿”的原因：锁在正常路径上，与诊断开关无关。RuntimeHotPathEvidenceSampler 的锁竞争约
22ms，量级远小于前者，不是主因。

## 证据

同一个 Resources 实例 0x7e53b18 出现 4532 次快照，其中一行为：

    config=396x705/sw396@480
    configPixels=1188x2115
    activeWindow=PhysicalBounds(width=1080, height=1920)
    metricsPixels=1080x1920
    publishedDisplay=1080x2208@436
    pixelsAgree=false
    scope=unknown
    bounds=unknown, maxBounds=unknown, windowingMode=unknown

主实例出现过的密度只有 392、441、480，436 从未出现。整个包里 @436 只有 30 条，全在像素为 1080x2208 或
1080x2376 的边缘实例上。

441 是 QQ 自己的计算结果：1080px / (392dp / 160) = 440.8。396dp 是 DPIS 的目标，1080px / (396dp /
160) = 436.4。两个 dp 假设互相推翻。代码中没有写 441 的地方。

## 三处根因

### 1. pixelsAgree 的语义只对 display scope 成立

文件：app/src/main/java/io/github/kwensiu/dpis/viewport/platform/resources/ResourcesLifecycleEvidence.kt:
109-135

实现把 config 的 dp 按 config 自己声明的 densityDpi 折算成像素，再和 metrics 的实际像素比较：

    density = config.densityDpi / 160f      // 480/160 = 3.0
    configPixels = round(396 * 3.0)         // 1188
    abs(1188 - metrics.widthPixels) <= 2    // vs 1080 -> false

这两个量不在同一坐标系。config 表达的是按基准 dpi 铺开的宽度，metrics
表达的是当前窗口的实际宽度。小窗场景下二者永不相等，pixelsAgree 恒为 false。

该判据在注释中声明为 display-scoped mutation 的证据，但现在被当作通用健康判据使用。

### 2. publishedDisplay 用全屏几何发布小窗结果

文件：app/src/main/java/io/github/kwensiu/dpis/viewport/policy/RelativeViewportOwnership.kt:456-473

    widthPx  = pixelsFor(record.resultWidthDp,  record.resultDensityDpi)
    heightPx = pixelsFor(record.resultHeightDp, record.resultDensityDpi)

record 是进程级 display 结果，不含窗口信息。QQ 小窗活动窗口为 1080x1920，发布出去的是
1080x2208@436。读取层拿 1920 的 metrics 去比 2208 的发布记录，canSkipSettledDisplayMetricsRead
永不命中，于是每次读取都重算一次。

### 3. scope 判定在反射拿不到 WindowConfiguration 时退化为 UNKNOWN

文件：app/src/main/java/io/github/kwensiu/dpis/viewport/window/GenericWindowScopeDetector.kt:27

    val windowConfiguration = readWindowConfiguration(input.configuration) ?: return null

读取 Configuration 上的隐藏字段 windowConfiguration。失败即返回 null，detector
不产出结论。WindowScopeResolver 的兜底是 WindowScopeDecision (WindowScopeKind.UNKNOWN)。

诊断包中 bounds / maxBounds / windowingMode 三连 unknown 正是这条 null 路径的指纹。

字段名正确，所以失败只可能来自三种原因：字段不存在、访问抛异常、或字段存在但值为 null。QQ 的
Configuration 若是 DPIS 合成或拷贝构造的，mWindowConfiguration 子对象通常为空。

## 因果链（待验证）

    合成 Configuration（windowConfiguration 为空）
          |
    scope = UNKNOWN，所有权判定可能退化
          |
    published display 几何可能与小窗 metrics 不同
          |
    settled 复用可能减少
          |
    ResourcesRead 可能重复解析并修正 441 -> 436
          |
    QQ 与 DPIS 之间可能形成 source/result 往返
          |
    需要独立候选包实测 resolve、inflate、锁等待和长帧

这条链不能写成“每次重算都进入全局锁”，因为当前 resolve 没有外层同步。

## 已做改动

GenericWindowScopeDetector.readWindowConfiguration 增加失败原因分类日志，不改变判定行为：

- null_configuration
- field_unavailable / 异常类名
- field_inaccessible / 异常类名
- read_failed / 异常类名
- field_value_null

通过 RuntimeHotPathEvents.countRouteOnce 记录，键为 viewport.window_scope，每种原因只记一条。已通过 :
app:compileModernDebugKotlin。

## 待验证

一次 cold-mini 采集即可确认属于三种原因中的哪一种。命令：

    python scripts/run_qq_viewport_regression.py --device 192.168.5.130:5555 --scenario cold-mini --output .tmp/qq-window-scope-probe

然后在诊断包里查 viewport.window_scope 计数。

## 建议的修复顺序（2026-11-28 修订）

按“先摘锁、再减调用、后修语义”排序。前两步直接针对卡顿，第三步处理缩放一致性。

### 第一步：摘锁状态已完成，收益未测

当前代码已经没有 resolve 外层 @Synchronized，只保留第 40 行的 detector 快照局部同步。这里不再有可执行的“删除外层锁”改动。

缺失证据：没有只改变该锁、保持 ResourcesRead 开关和其他代码不变的设备 Perfetto。因此不能把 8810 -> 4075
ms 的 A/B 差值称为摘锁收益。

### 第二步：验证并减少 resolve 调用次数

scope=UNKNOWN、published display 几何和 settled miss 可能让每次读取重新进入 resolve。需要在同一 marker
workload 中记录 resolve 次数、scope、source/result、实际写入和 cache 命中，再决定是否修改。

### 第三步：修正三处几何基准

三处都是删除错误的基准假设，不是增加保护层：

1. ResourcesLifecycleEvidence.pixelsAgree：只对 display scope 使用；window scope 改为比较 config dp 与
   metrics 是否自洽。
2. RelativeViewportOwnership.publishedDisplay：有活动窗口时用活动窗口几何，不得用 display 记录推导。
3. GenericWindowScopeDetector：反射失败时用 config.screenWidthDp / HeightDp 与已知 bounds
   的比例做退化判定，不要直接落到 UNKNOWN。

### 第四步：诊断采样器的锁

RuntimeHotPathEvidenceSampler.setHitCount 存在 monitor contention，约 22ms。量级远小于第一步，但在
release 路径属纯亏，可在摘锁之后单独处理。

## 已否定的方向

- 关闭 ResourcesRead：用户确认缩放不完整，不可作为最终修复。但它可作为诊断对照，本文件的卡顿量化正来自该对照。
- 关闭 display-metrics read：同样导致缩放不完整。
- ALREADY_APPLIED_RESULT 缓存（ResourcesMetricsReadReuse）：命中后状态仍未落地，只减少重复计算。设备样本中该分支命中
  1338 次而 workload window 延长到 17 秒，不能作为修复保留。
- 以 counters 归零为完成判据：441 -> 436 计数本身就是本循环的产物。
- 只统计 DPIS 自身切片耗时来评估卡顿：遗漏对 QQ 执行效率的拖累，会得出“DPIS 只占 66ms”的错误结论。

## 未验证项

- 卡顿量化基于 baseline v2 与 read-off 各一条 trace。inflate 从 8810 ms 降到 4075 ms，长帧最大从 1579
  ms 降到 431 ms；这是强 A/B 证据，但只隔离了 ResourcesRead 开关。
- 没有摘锁后的独立 Perfetto，因此摘锁收益未知。
- 我额外查询 baseline 原始 trace 得到 WindowScopeResolver contention 4.416978 ms；查询条件是 name
  LIKE '%monitor contention%' AND name LIKE '%WindowScopeResolver.resolve%'。这个数字不在本文原始证据表中。
- 我额外查询同一 baseline trace 得到 TypedArray/Theme.obtainStyledAttributes contention 3430.736119
  ms；查询条件是 name LIKE '%monitor contention%' AND name LIKE
  '%TypedArray%obtainStyledAttributes%'。这个数字也不在本文原始证据表中，不能替代本文的 A/B 数字。
- 三个 RFW_AsyncInflate 线程是否全部在等 DPIS 同一把锁，仍需逐次核对 waiting slice 的持有者。
- GenericWindowScopeDetector 三种反射失败原因中的哪一种成立仍未知。
