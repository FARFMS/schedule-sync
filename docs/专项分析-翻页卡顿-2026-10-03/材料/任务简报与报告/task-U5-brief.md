# 任务 U5 简报 — 条3 翻周卡顿三期：测量/布局与语义开销（系统跟踪定位后的底层优化）

- **派单人**：SDD 控制器
- **需求权威**：`docs/REQUIREMENTS.md §10.1 条3`（两段追加）+ `§10.2 条3`
- **定位证据（必读）**：`docs/测试/真实测试文档.md`「2026-09-30 23:2x 条3 系统跟踪深度定位」段——Perfetto trace 68.4MB 的 SQL 分析结果
- **工作分支**：从 `main`（`3ba9749`）新开 `upgrade/batch-a5`；只在本分支提交，不 push、不碰 main、不动 stash、不派子代理

---

## 一、前两期已完成、必须保持的成果

- **U3**：`movableContent` 周内容表（翻周仅新邻页 1 页组合）+ `WeekCourseCache`（硬上限 5/LRU/引用失效）
- **U4**：滑动中预组合（`PagePrecomposeWidthFraction = 12.5%`）+ `PrecomposeLatch` + 第 4 预组合槽
- 真机实测（gfxinfo）：近 120 帧 **>100ms 长帧 = 0**、95 分位 14.2ms、**99 分位 79ms（判据要 ≤50ms，未达）**

## 二、系统跟踪定位结论（你必须以此为依据，不要重新假设瓶颈）

对 trace 的 SQL 分析显示**瓶颈已经转移**：

1. **`AndroidOwner:measureAndLayout`（Compose 测量+布局）是翻页帧主干**：>50ms 的 20 次**均 96ms**；其内部：
   - **文本测量三件套合计 730ms = 该阶段的 38%**（`TextStringSimpleNode::measure` 711 次 / `TextLayout:initLayout` 699 次 / `Constructing StaticLayout` 539 次）→ 新邻页全部文本节点逐个首测、**文本布局缓存未跨页复用**
   - `Compose:recompose` 均仅 **1.5ms/次**（重组不是瓶颈）
   - 剩余 40% 无子 slice = Compose layout 节点遍历本身
2. **语义/无障碍开销 992ms ≈ 主线程 7.9s 的 12.5%，且发生在帧外**（`checkForSemanticsChanges` 39 次均 10.7ms、`sendAccessibilitySemanticsStructureChangeEvents` 38 次均 9.2ms、`getAllUncoveredSemanticsNodesToIntObjectMap` 57 次均 4.0ms）——**trace 中查无任何无障碍服务进程**，这部分开销大概率是白白付出的，且会挤压下一帧启动（与 framestats 的 A 段 60~75ms 延迟吻合）。
3. GPU 全程 1.4ms、组合主体 2ms（FlipTrace 实测）→ **都不要动**。

> 口径：trace 录制本身有开销，**绝对值不可直接采信，结构与占比可信**；判据仍以 gfxinfo/framestats 为准。

## 三、必须完成的事

### 3.1 先诊断（不许跳过，产出写进报告）
用 `perfetto.trace_processor`（已 `pip install perfetto`，trace 在 `C:\Users\Administrator\AppData\Local\hermes\cache\documents\doc_98e01662eb2c_trace-*.perfetto-trace`）+ 读源码，回答：
- **课表页语义节点的构成**：`WeekGrid`/`WeekPage` 里哪些组合产生了语义节点（`Text`、`Modifier.semantics`、`testTag`、可点击/可滚动节点各多少、是否重复）
- **哪些文本节点在翻周时被重复测量**：三页同时在场 → 每页的列头/时间列/课程块文本是否各自测量
- 每项给出**预期收益排序**与**风险**（会不会影响 UI 测试断言、无障碍基本可用性）

### 3.2 再优化（按诊断结果选，方案须在报告中论证）
优先级（依据 trace 占比）：
1. **语义精简**：合并/裁剪不必要的语义节点——候选手段 `Modifier.clearAndSetSemantics {}`（对纯展示容器）、`semantics(mergeDescendants = true)`、去除重复 `contentDescription`。**目标：降低帧外语义检查耗时**。
2. **文本测量降本**：候选手段——格子内多文本节点合并、对静态文本用缓存/`TextLayoutResult` 复用、减少每页独立文本节点数。
3. 若诊断显示 layout 节点遍历本身占比最高，则给出**节点树精简**方案（如减少嵌套层级、合并装饰 Box）。
**不做的事**：不碰重组策略（已证明非瓶颈）、不碰 GPU/绘制、不为了数字好看而删除功能或削弱断言。

### 3.3 保绿（U2/U3/U4 与更早的全部成果，逐条自查）
- **档 A 手势结构逐字节零动**：`axisDecision`/`pageRelease`/`dampedOffset`/`dampedOffsetForTarget`/`FlingVelocity` 纯函数块、`PageCommit*`/`PagePrecomposeWidthFraction` 等常量、`awaitEachGesture`、`Motion.kt`
- **门五语义零动**：`AppState.kt`/`LoginOverlay.kt` 0 行
- `release()` 既有提交语义（含 `FlipTrace.onCommit`）不动；**`haptics.fire` 位置与次数不动**
- 页内滚动跟周走、`retainAll` 有界窗口、`WeekCourseCache` 上限 5/LRU/引用失效、`PrecomposeLatch` 全部行为不变
- **测试不得低于 39 suites / 330 tests / 0 fail**；语义改动后 UI 测试若需同步，必须**证明是语义等价改写**，不得删除断言强度（`testTag`/`hasScrollAction`/计数钉等）

## 四、硬约束
1. 中性工程措辞（视觉/布局/手势/数值/测试类词汇）。
2. 先提交再突变；每断言配突变红 + 还原绿。
3. 构建 `unset GRADLE_USER_HOME && ./gradlew ... --max-workers=2`；后台任务不传 notify 参数，用 `process_manage(action='wait')` 等待。
4. 不得要求真机操作；报告给出复测命令与判据。

## 五、交付（`.superpowers/sdd/2026-09-29-01-upgrade-wave/task-U5-report.md`）
Status + commit 列表（各注实测 suites/tests/fail）；**§3.1 诊断数据（含 trace SQL 语句与结果）**；优化方案与收益/风险论证；§3.3 逐条保绿自查；突变记录表；档A/门五 diff 证据（0 行）；全量回归终值 + pristine；复测判据；顾虑清单。
