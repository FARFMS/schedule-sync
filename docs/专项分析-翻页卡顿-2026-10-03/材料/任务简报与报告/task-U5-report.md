# 任务 U5 交卷报告 — 条3 翻周卡顿三期：测量/布局与语义开销优化

- **Status**: DONE（**3 commits**：实现 2 + 交付物修复 `209b3fd` 1；全量回归 40 suites / 333 tests / 0 fail；代码面改动仅前 2 个 commit，第 3 个纯文档）
- **工作分支**: `upgrade/batch-a5`（自 `main` = `3ba9749` 新开，未 push、未碰 main、stash 为空）
- **需求权威**: `docs/REQUIREMENTS.md §10.1 条3 + §10.2 条3`
- **定位证据**: `docs/测试/真实测试文档.md`「2026-09-30 23:2x 条3 系统跟踪深度定位」段（本报告 §1 的 SQL 在该 trace 上复跑取证）

## 0. Commit 列表（各注实测 suites/tests/fail）

| commit | 内容 | 实测 |
| --- | --- | --- |
| `8b9c69e` | 诊断钉 + 时间列起止合并 + 格子双层 Box 合一 + A10/FontScale 等价改写 + 真实测试文档补录三段 | **40 suites / 332 tests / 0 fail** |
| `b3fcf73` | 预算双断言拆独立方法 + `other==1` 收紧 + 7 项突变记录 | **40 suites / 333 tests / 0 fail** |

基线（main `3ba9749`，控制器已验）：39 suites / 330 tests / 0 fail。新增 1 suite（`WeekGridSemanticsBudgetTest`）/ 3 tests。

## 1. §3.1 诊断数据（trace SQL 语句与结果）

工具：`perfetto.trace_processor.TraceProcessor` 加载 68.4MB trace（`doc_98e01662eb2c_trace-…-23-25-37.perfetto-trace`）。**口径警告沿用**：trace 录制开销使绝对值偏高，只采信结构与占比。

### Q1 — 语义/无障碍三 slice（帧外开销）

```sql
SELECT name, SUM(dur)/1e6 AS total_ms, COUNT(*) AS n, ROUND(AVG(dur)/1e6,2) AS avg_ms
FROM slice WHERE name IN ('checkForSemanticsChanges',
  'sendAccessibilitySemanticsStructureChangeEvents',
  'getAllUncoveredSemanticsNodesToIntObjectMap')
GROUP BY name ORDER BY total_ms DESC
```

| slice | 总耗时 | 次数 | 均值 |
| --- | --- | --- | --- |
| `checkForSemanticsChanges` | 416.2ms | 39 | 10.67ms |
| `sendAccessibilitySemanticsStructureChangeEvents` | 350.6ms | 39 | 8.99ms |
| `getAllUncoveredSemanticsNodesToIntObjectMap` | 230.4ms | 57 | 4.04ms |

三项合计 **997ms ≈ 12.5% 主线程**，depth=0（帧外）；Q4（`process LIKE '%accessib%'/'%talkback%'`）**空** —— 无无障碍服务进程，开销无外部消费者，与定位段结论一致。

### Q2 — `AndroidOwner:measureAndLayout` 直接子项（>40ms）

```sql
SELECT c.name, ROUND(SUM(c.dur)/1e6,1) AS total_ms, COUNT(*) AS n
FROM slice c JOIN slice p ON c.parent_id = p.id
WHERE p.name = 'AndroidOwner:measureAndLayout'
GROUP BY c.name HAVING total_ms > 40 ORDER BY total_ms DESC
```

| 子项 | 总耗时 | 次数 |
| --- | --- | --- |
| `TextStringSimpleNode::measure` | 516.2ms | 2810 |
| `Compose:recompose` | 258.2ms | 170 |
| `Compose:applyChanges` | 163.2 | 170 |

重组 1.5ms/次（非瓶颈，与定位结论一致）；其余 ~1000ms 为**无子 slice = Compose 节点遍历本身**。

#### 与定位段口径对账（按评审 Important#1 补，本报告与 `真实测试文档.md` 定位段的同名指标差异说明）

| 指标 | 定位段原值 | 本报告 Q2/Q3 | 差异成因 | **以何为准** |
| --- | --- | --- | --- | --- |
| `TextStringSimpleNode::measure` 次数 | 711 | 2810 | 定位段聚合带 `dur > 0.1ms` 过滤，Q2 为直接子**全量**计数 | 两者并存，**比较时必须注明阈值**；后续复测沿用 Q2 全量口径 |
| 文本成本占比 | 「三件套 730ms = 38%」**（错）** | 文本直接耗时 ≈480ms / **25%**（本表列头「Q2/Q3」指 Q2 全量口径则为 516ms，两者占比均≈25%） | **定位段原算法把 `TextLayout:initLayout`（`measure` 的**直接子**）与 `Constructing StaticLayout`（**孙代**，复审 javap 复核：710/711 次直挂）同 `measure` 相加，同一链路祖孙代时长嵌套重复计约 250ms** | **以 480ms/25% 为准**；`真实测试文档.md` 定位段已同步更正（见该段「口径修正」标注） |
| 「无子 slice」余量 | 「余 40%」 | 「其余 ~1000ms ≈ 53%」 | **主因是嵌套重复计**（分母同为 `measureAndLayout` 1922ms，非阈值差异）：剔除 250ms 后可归因从 60%→47%，余量 40%→53%，13pp 恰等于 250/1922 | 复测对比统一用 Q2 口径 |

> **教训**：跨文档的同名指标必须带口径（阈值/父子关系/聚合范围），否则「占比从 38% 降到 25%」这类对比会同时混淆阈值与算法两处差异。

### Q3 — 大帧分型（本次诊断新增的关键细化）

```sql
SELECT p.id AS frame, ROUND(p.dur/1e6,1) AS ml_ms,
  SUM(CASE WHEN c.name='TextStringSimpleNode::measure' THEN 1 ELSE 0 END) AS text_measure,
  SUM(CASE WHEN c.name='TextLayout:initLayout' THEN 1 ELSE 0 END) AS init_layout,
  ROUND(SUM(CASE WHEN c.name='TextStringSimpleNode::measure' THEN c.dur ELSE 0 END)/1e6,1) AS text_ms
FROM slice p LEFT JOIN slice c ON c.parent_id = p.id
WHERE p.name='AndroidOwner:measureAndLayout' AND p.dur > 50000000
GROUP BY p.id ORDER BY p.id
```

> 注（按复审更正）：`TextLayout:initLayout` 是 `TextStringSimpleNode::measure` 的**直接子**（710/711 次）、`Constructing StaticLayout` 才是孙代；Q3 的 `LEFT JOIN` 只取**直接子**，故 `init_layout` 列在直接子口径下**恒≈0**（实测仅 1 帧出现 1 次/0.2ms，非绝对恒 0）；二者构造成本已含在 `text_ms` 内、不另计。

20 个 >50ms 帧呈**两型交替**（每次翻周一对）：

| 帧型 | ml 耗时 | text_measure | text_ms | 结论 |
| --- | --- | --- | --- | --- |
| **A（新页首测）** ×10 | 90.8–150.7ms | 70 | **32.5–57.6ms** | 新邻页从零组合：70 次文本首测含 StaticLayout 构造，占该帧 35–40% |
| **B（提交后全页重测）** ×10 | 63.3–82.8ms | **211**（≈70×3=210，实测 211 系末页多 1 次，原写「=70×3」不严） | 仅 4.6–5.9ms | 三页全部文本被重新 measure 但**缓存命中**（几乎免费）；**≈73ms**（复算帧均 73.1ms，原写 76ms 系取峰值口径）花在无子 slice = **布局节点遍历** |

**回答「哪些文本节点在翻周时被重复测量」**：
1. **重复测量存在且是三页全体**（型B 211 次 = 3 页 × ~70），但 `ParagraphLayoutCache` 使复测近乎免费 → **复测不是痛点**。
2. **痛点是型A 帧的新页首测**（70 次中每次含 StaticLayout 构造，单帧 32–58ms）。
3. **跨页布局复用在应用层不可行**：字节码取证（`ui-android 1.11.0` / `foundation-android 1.11.0`）显示 `TextStringSimpleNode._layoutCache: ParagraphLayoutCache` 是**每节点自持字段**，`TextLayoutResult` 无法跨节点共享 → 应用层唯一手段是**减少单页独立文本节点数**。

#### 字节码取证（按评审 Important#2 补，支撑 §2 表第 3 行 `mergeDescendants` 否决）

对象与关键行（反编译自 `ui-android 1.11.0`）：
1. `androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat#checkForSemanticsChanges()`（**按复审更正**：1.11.0 无 `.accessibility` 子包） → 内部调用 `SemanticsOwner.getUnmergedRootSemanticsNode()`（热点 `checkForSemanticsChanges` slice 的实现体）；
2. `androidx.compose.ui.semantics.SemanticsOwnerKt#getAllUncoveredSemanticsNodesToIntObjectMap()` 第 15 行 `invokevirtual …SemanticsOwner.getUnmergedRootSemanticsNode()`；
3. 附：`androidx.compose.foundation.text.modifiers.TextStringSimpleNode#_layoutCache` 为**实例私有字段**（**按复审更正**：该类在 **foundation-android**、非 ui-android）（`private ParagraphLayoutCache _layoutCache`），无静态/共享入口。

**推论**：三个热点函数（`checkForSemanticsChanges` / `sendAccessibilitySemanticsStructureChangeEvents` / `getAllUncoveredSemanticsNodesToIntObjectMap`）全部从 **unmerged 树**起步，而 `mergeDescendants` 只改变 **merged 树** → 降低 merged 节点数对这 997ms **无效**；同理 `clearAndSetSemantics` 虽能裁 unmerged 节点，但会移除被断言钉住的格锚/列头节点，违「不削弱断言」→ 两路否决成立。
（`WeekGridSemanticsBudgetTest.kt:27` 所指「字节码取证」即本节。）

### Q4 — 无障碍进程
```sql
SELECT name, pid FROM process WHERE name LIKE '%accessib%' OR name LIKE '%talkback%'
```
结果：**空**。

### 语义节点构成（Robolectric unmerged 树普查，诊断钉输出）

优化前（空页 / 带 2 课）：**total 91/94，text 36/39，testTag 53，scroll 1，无锚点 1**。

构成清单（优化前，空页 91 节点）：`49 × grid_cell_*` 格锚 + 4 个结构 testTag（`week_header`/`today_column`/`today_underline`/`break_row`）+ `1 × scroll` + `1 × 无锚点(语义根)` + 36 文本（列头 14 = 7×(周X+M/d)、时间列每行 3 段 ×7 行 = 21、通栏 1）。

**预期收益排序（含风险）**：

| 序 | 手段 | 靶向 | 预期收益 | 风险 |
| --- | --- | --- | --- | --- |
| 1 | **时间列起/止文本合并**（同字阶两行 → 单 Text） | 型A 首测文本数 −7/页（39→32）；unmerged 语义 −7/页（94→87，−7.4%）→ 语义三 slice 下降（**口径：−7.4% 是单页 unmerged 节点口径；全树/全帧的降幅更小且未量化，复测须以同一口径对比**） | 文本测量与语义检查双降 | A10/FontScale 需等价改写（已做，见 §3）；**无障碍影响（按评审 Minor 6 补）**：两行合为单节点后 TalkBack 会一次朗读「08:00 换行 08:45」，信息不丢、属节点合并的常规形态；现网 trace 查无无障碍服务进程，无实时消费者 |
| 2 | **格子双层装饰 Box 合一** | 型B ≈73ms 的布局遍历：每格 −1 纯布局节点（视口 49/页，三页 ~147） | 纯布局节点，不进语义树 → 语义计数不变，专打无子 slice | 几何等价需保（weight+height+Row 顶对齐，实测位置尺寸不变，全部几何断言绿） |
| 3 | `mergeDescendants` / `clearAndSetSemantics` | — | **否决**：热点三函数从 `unmergedRoot` 起走（字节码取证），`mergeDescendants` 只动 merged 树，**对热点无效**；`clearAndSetSemantics` 会裁掉 49 格锚/列头文本等被断言钉死的节点 → 违「不削弱断言」 | — |
| 4 | 合并列头文本（周X+M/d 合一） | 文本 −7/页 | **否决**：`styleOf("9/28")` 等条2/条3 样式断言按独立文本节点读 `layoutInput.style`，合并即改断言结构 | — |
| 5 | 跨页 `TextLayoutResult` 复用 | 型A 70 次首测的大头 | **不可行**：缓存每节点自持（见 Q3 结论 3），应用层无共享入口 | — |

## 2. 优化方案与收益/风险论证

### 优化 1：时间列起/止两行合并单 Text（`WeekGrid.kt`）

原：`Text(start)` + `Text(end)` 两个单行节点；改为单 Text `"$start\n$end"` + `textAlign = TextAlign.End`。

**视觉等价论证**：
- 字阶：两行均 `labelSmall`/`textSecondary`/16sp —— 合并前后同一 style，行高 16sp×2 不变（`TimeColumnContentSp = 20+16+16` 字阶钉不动）；
- 对齐：原 Column `horizontalAlignment = End` 逐节点右缘；合并后单节点内 `textAlign = End` 行级右缘 —— **右缘基线逐行一致**；
- 行数：两行不变（FontScale 断言 `lineCount == 2` 钉死，见 §3）。

**收益**：每行文本节点 3→2；单页 unmerged 语义 **94→87**、文本 **39→32**；型A 首测文本数与型B 重测数同比例下降（真机预期型A 70→**~63**、型B 211→**~190**（按 −7/页、3 页 −21 计，原写 ~64/~192 系取整不齐已更正），**结构性预期，绝对值以复测为准**）。

### 优化 2：格子双层装饰 Box 合一（`WeekGrid.kt`）

原：外层 `Box(weight(1f).fillMaxHeight())` 仅承重 + 内层 `Box(fillMaxWidth().height(cellHeight)…)` 承视觉与手势；改为单层 `Box(weight(1f).fillMaxWidth().height(cellHeight)…)`。

**等价论证**：weight 给宽、`height(cellHeight)` 定高、Row 默认顶对齐 → 内容盒位置与尺寸逐项不变（行内 4dp gap 段仍留白）；`testTag`、clip/background、两组 `pointerInput`、nowLine/课程文本子树原样保留在同一节点上。

**收益**：每格 −1 **纯布局节点**（无 semantics modifier，不进语义树 → 语义计数不变）；视口 49 格/页 × 3 页在场 ≈ −147 LayoutNode（**口径：49 格取自 Robolectric 视口（7 行×7 列），真机行数不同，实际节点数以复测为准**），专打 Q2/Q3 指出的「无子 slice = 布局遍历」（型B 帧 ≈73ms 的主体）。风险=几何漂移 → 由全部既有几何/手势/FlipTrace 断言守护，实测绿。

### 未做但已在报告论证的手段
- **重组策略 / GPU / 绘制**：简报明令不碰，且 Q2 证明重组 1.5ms/次非瓶颈。
- **删除 49 个格锚 testTag**：语义节点最大单项，但为断言强度（简报硬约束）不可删。
- **关闭帧外语义检查**：Compose 框架行为，应用层无开关；只能减节点（已做）。
- **`LazyColumn items(rows)` 补 `key`（按评审 Minor 8 补入本清单）**：`WeekGrid.kt:288` 确无 `key`，但**对本任务靶点无收益**——翻周的新邻页是**从零组合**，无既有身份可复用（`key` 的作用是让 Compose 在列表变更时识别既有节点、避免重建，只对「已在场节点的增删改」有效，对首测无帮助）；故不属 U5 范围，若日后做行级局部刷新再议。
- **Baseline Profile / release 包**：构建层，用户已授权但倾向 U5 修完后再看 → 留顾虑清单。

## 3. UI 测试同步（语义等价改写证明）

| 测试 | 原断言 | 新断言 | 等价性/强度 |
| --- | --- | --- | --- |
| `时间列给出节次与起止时间 - A10` | `onNodeWithText("08:00")` + `("08:45")` 各自存在 | `onNodeWithText("08:00\n08:45")` 存在 | 精确匹配整串 —— 同时钉死两段文本**同节点同顺序**，信息量不减 |
| `字体放大1点5倍… - FontScale` | 三个节点 `size.height > 0` | 节号节点 height>0 + 合并节点 height>0 + **`TextLayoutResult.lineCount==2` 且逐行 `getLineBottom-getLineTop > 0`** | **更强**：原断言只能证「节点非零」，新断言证「两行各自渲染出高度、未被行高压扁」（正对评审 Important #2 的 0px 压扁场景） |

`testTag`/`hasScrollAction`/计数钉/`styleOf`/`cellTag` 定位断言**全部未动**。

## 4. §3.3 保绿逐条自查

| 简报要求 | 自查结果 |
| --- | --- |
| 档 A 手势结构逐字节零动（`axisDecision`/`pageRelease`/`dampedOffset*`/`FlingVelocity`/`PageCommit*`/`PagePrecomposeWidthFraction`/`awaitEachGesture`/`Motion.kt`） | ✅ `SchedulePageImpl.kt`、`Motion.kt` **0 行 diff**（vs main） |
| 门五语义零动（`AppState.kt`/`LoginOverlay.kt` 0 行） | ✅ 0 行 diff |
| `release()` 提交语义（含 `FlipTrace.onCommit`）不动 | ✅ 所在文件 0 行 diff |
| `haptics.fire` 位置与次数不动 | ✅ 同上 |
| 页内滚动跟周走 / `retainAll` 有界 / `WeekCourseCache` 上限·LRU·失效 / `PrecomposeLatch` | ✅ 全部位于 `SchedulePageImpl.kt`，0 行 diff；FlipTrace 8 钉 + 滚动跟周测试全绿 |
| 测试 ≥ 39 suites / 330 tests / 0 fail | ✅ **40 / 333 / 0** |
| 语义改动同步须等价、不削弱 | ✅ 见 §3（FontScale 为加强） |
| 中性措辞 | ✅ |

**diff 证据**（`git diff main --numstat`）：仅 4 文件 —— `WeekGrid.kt` 70+/73−、`WeekGridSemanticsBudgetTest.kt` 204+/0−（新增）、`WeekGridTest.kt` 20+/6−、`真实测试文档.md` 90+/0−。档A/门五/release/haptics 相关文件**不在 diff 中 = 0 行**。

## 5. 突变记录表（先提交 `8b9c69e`/`b3fcf73` 再突变；全部红→还原→绿）

| # | 目标断言 | 突变 | 红证据（失败消息实测） | 还原 |
| --- | --- | --- | --- | --- |
| 1 | 预算 total≤88 / text≤34 + A10 + FontScale | 撤销起止合并（改回两 Text） | `单页语义节点预算 FAILED`（**`8b9c69e` 版合并方法名；`b3fcf73` 已拆为 total/text 两个独立方法**，故该轮红证取自前一 commit——按评审 Minor 1 标注轮次）、`A10 FAILED`、`FontScale FAILED`（94>88、39>34） | checkout → 绿（budget+WeekGridTest 全过） |
| 2 | `cells % 7 == 0` | 删 `(day==7,p==3)` 格锚 | `构成诊断 FAILED`（48%7≠0） | checkout → 绿（紧接跑过） |
| 3 | `other == 1` | 根 Column 加空 `semantics {}` | `无语义锚点的纯布局节点恰为语义根 1 个…：2/85` | checkout → 绿 |
| 4 | `cells/7 in 6..11` | 跳过 p≤2 的格锚 | `视口内至少 6 个节次行的格子（实际 5 行）` | checkout → 绿 |
| 5 | `scroll == 1` | 时间列加 `horizontalScroll` | `滚动容器恰 1 个（A-03/T4 纵滚钉） expected:<1> but was:<8>` | checkout → 绿 |
| 6 | `text ≤ 34`（拆分后单点） | 撤销起止合并 | 实测失败文案 `单页文本语义节点 39 须 ≤ 34`（`WeekGridSemanticsBudgetTest.kt:189`，`b3fcf73` 版；同轮 total 94>88 双红，恰证明两断言独立方法化）——**原稿引文「单页文本节点总数」在源码不存在，按评审 Minor 1 更正** | checkout → 绿 |
| 7 | `text ≥ 25` | 删除列头日期 Text | `文本节点须 ≥ 25…：22` | checkout → 绿 |

全部还原后**最终全量回归 40/333/0**（终态即提交态，`git status` clean），统一覆盖所有还原绿。

> 过程记录：突变 5 曾先试「根 Column 加 verticalScroll」→ 以 `IllegalStateException`（无限约束）方式红，非目标断言命中，已弃用该变体、改用时间列横向滚动使**断言本身**红，弃用变体未入库。

## 6. 全量回归终值 + pristine

- **终值**：`unset GRADLE_USER_HOME && ./gradlew --max-workers=2 testDebugUnitTest` → **40 suites / 333 tests / 0 failures / 0 errors**（XML 全量解析核对）。
- **pristine**：`git status` 空（工作树与 `b3fcf73` 一致）；`git stash list` 空；`main` 仍为 `3ba9749` 未动；未 push。
- 档A/门五 diff = 0 行（见 §4 表）。

## 7. 复测判据（真机，命令给控制器）

```bash
adb logcat -c && adb shell dumpsys gfxinfo com.schedulesync.app.debug reset
# 翻页操作（三类各 12~15 次）后：
adb shell dumpsys gfxinfo com.schedulesync.app.debug framestats > frame.txt
adb logcat -d -s Choreographer | grep "Skipped" > flip.txt
```

| # | 判据 | 阈值 | 备注 |
| --- | --- | --- | --- |
| 1 | 近 120 帧 >100ms 长帧 | ≤1 | U4 后为 0，须保持 |
| 2 | 近 120 帧 99 分位 | **≤50ms** | U4 后 79ms 未达，本任务主攻项 |
| 3 | FlipTrace `page instance/body` 时间戳早于 `commit` | 全部为负 | U4 已达标，须保持 |
| 4 | **主观：滑动过程无可感知顿挫** | 用户验收 | **最终验收项**（数字为辅）——含滑动中（非仅松手）手感，U4「手感更重」教训的直接对冲 |
| 5 | 翻周手感对比 U4 | 不重于 U4 | 用户逐轮对比口径 |

## 8. 预组合时机备选方案（控制器 2026-10-01 steer 补充）

前提共识：U4 把 ~43ms 从松手挪进滑动 = 「挪位置 ≠ 改善体感」，滑动是连续动作、滑动中顿挫更易被感知。**本任务 U5 的降本是治本**（型A 新页首测 −文本节点、型B 遍历 −布局节点），预组合时机是降本不够时的补充旋钮。

### (a) 按下（ACTION_DOWN）时双向预组合 D±2
- **预期体感收益**：最大 —— 静止时三页已在场（D−1/D/D+1），按下即预组合 D+2 与 D−2，滑动全程**零新组合**，型A 帧从滑动中彻底消失。
- **代价**：① DOWN 帧付 2 次组合（~74ms），但 DOWN 后手指尚未移动、帧预算压力小（与滑动中不同）；② **双向 = 50% 概率白付一次组合**（只翻一个方向），且表条目多进一次；③ D±2 组合后若用户按住不动，两页常驻内存。
- **与档 A 兼容性**：**需谨慎** —— `down` 无条件认领的逻辑在档 A 冻结的 `awaitEachGesture` 块内（`SchedulePageImpl.kt:529`），**不能改档 A**；可行路径是在档 A `pointerInput` **之外**再叠一层独立 `pointerInput` 专听 ACTION_DOWN 驱动预组合状态（档 A 代码 0 改动），但两层认领顺序需专门测试守护，属中等结构侵入。

### (b) 降低 `PagePrecomposeWidthFraction`（12.5% → 更低）
- **预期收益**：更早启动预组合，慢滑时命中窗口更宽（现在 12.5% 处离松手还有 ≥12.5% 屏宽 ~6 帧，再降则更多帧）。
- **代价**：方向未稳期变长 —— 手指「先一侧试探再反向」会组合错页并反向再付一次 ~37ms（最坏 74ms），表条目反复进出；阈值越低白付率越高。
- **⚠️ 冻结面例外（按评审 Important#3 更正原「档 A 0 改动」表述）**：`PagePrecomposeWidthFraction` 位于 `SchedulePageImpl.kt:248`，**在简报 §3.3「逐字节零动」清单内** —— 改值即改动冻结块的一行字节，**必须由控制器作出例外裁定后方可执行**，不是「档 A 兼容性最好、0 改动」。准确表述：**档 A 结构与 `PrecomposeLatch` 逻辑 0 改动，但冻结常量值属需例外裁定项**；`PrecomposeLatchTest` 的「阈值对偶/12.5%」钉需同步（常量口径钉，等价改写）。
- **⚠️ 体感风险闸门（按评审裁定 6 补）**：降阈值**不减少滑动中的单次组合尖峰**，只是把尖峰挪得更早并**提高白付率**（方向未稳期变长，最坏 ~74ms）—— 按 U4 教训「滑动中顿挫更易感知」，**该项对主观判据可能不升反降**。
  - **回退闸门**：真机复测若「滑动无可感知顿挫」变差，**立即回退该值**；
  - **它的真实价值**：缓解 `SchedulePageImpl.kt:244-246` 所记「慢滑时组合来不及、退化回松手当帧」的命中窗口问题（数字闸门），**不是体感闸门**。
- **建议**：U5 复测后若仍不达标，作为**低成本实验项**先试，**但须与 (d1) 并列评估**（(d1) 才是体感闸门），并遵守上述回退闸门。

### (c) 占位槽（组合挪到归位期）
- **预期收益**：滑动中零组合。
- **代价**：归位期远页空白 —— 把成本挪到用户**正注视新页**的归位帧，比 U4 的滑动中顿挫更易感知（**按评审裁定 7 更正**：归位是**动画帧 = 运动中**，非「静止单次动作」；准确理由是——归位帧用户正注视新页，空白/跳变直接可见，且同样属于**运动期成本**，只是换到更敏感的时机）。
- **档 A 兼容性**：结构兼容（仍走 movableContent 槽位），但体感方向与 (4) 判据冲突。
- **结论**：**不推荐** —— 与 U4 教训同型（挪位置不等于改善），且挪向更敏感的时机。

### (d) 其他方案（论证更优者）
- **(d1) 按住静止期双向预组合**：按下后**停留 ~100ms 未滑动**才双向预组合 —— 把 DOWN 帧的组合成本移到「手指按住不动」的空闲帧（此时帧预算充裕、用户无滑动感），避免 (a) 的 DOWN 帧尖峰，又保住「滑动全程零新组合」的体感收益；代价是「按下立即滑」的手势来不及，仍退化为 U4 现状（不劣于现状）。档 A 兼容性同 (a)（叠层 pointerInput，0 改档 A）。**论证为 (a) 的改进型，收益接近、尖峰风险显著低**。
- **(d2) 单向启发式预组合**：按上一次翻周方向只预组合一侧，白付率从 50% 降到取决于方向惯性；收益减半、代价减半。可与 (b) 叠加。

**推荐顺序（按评审裁定 9 调整表述——两类闸门分开标注）**：
1. **U5 降本**（本任务，治本：减文本节点 + 减布局节点）；
2. **(d1) 按住静止期双向预组合** ← **体感闸门**，唯一直接消灭「滑动中尖峰」的结构类方案，须叠层 `pointerInput`（档 A 0 改动）；
3. **(b) 降阈值** ← **数字闸门**（命中窗口/白付率），需控制器对冻结常量的例外裁定 + 体感回退闸门（见 (b) 节）；
4. (a) DOWN 双向（收益最大但 DOWN 帧尖峰 + 中等结构侵入）；
5. **否决 (c)** 占位槽（挪向更敏感时机，与 U4 教训同型）。
> **已按体感优先排序**（原稿 U5→(b)→(d1) 已改为 U5→(d1)→(b)）：体感闸门 (d1) 先于数字闸门 (b)。整体仍是「先治本降本、再逐级上结构」——(b) 虽是低成本实验项，但其收益落在数字闸门而非体感，故列于 (d1) 之后。

## 9. 顾虑清单

1. **速度越阈甩动**（位移 <12.5% 即以速度提交）：手势层速度样本在档 A 冻结、不可外读，该类松手仍按现状在松手当帧组合 —— U4 遗留，本次未解（档 A 红线）。
2. **型B 帧 ≈73ms 布局遍历未根除**：本次 −147 LayoutNode/轮（~17% 视口节点），剩余遍历需 Baseline Profile（release 化）或进一步节点树手术；建议 U5 复测数据出来后再决定是否需要第四期。
3. **语义 997ms 帧外开销无无障碍服务仍在付**：应用层无关闭开关，只能减节点（本次 −7.4%/页）；若复测占比仍 >10%，需评估是否向 Compose 框架侧提 issue（应用层手段已穷尽）。
4. **trace 绝对值不可采信**：所有收益数字为结构性预期，**判据以 gfxinfo + 主观体感为准**（§7）。
5. **Baseline Profile 未做**：构建层、用户已授权但倾向后置；若 (b)/(d1) 后 99 分位仍 >50ms，应升级为必做。
6. **预算断言基线敏感**：`≤88/≤34` 按当前 Robolectric 视口（49 格 = 7 行可见）标定；若未来改视口配置需同步复核（测试注释已注明）。
7. **`textAlign = End` 依赖**：起止合并后的行级右缘由它保证；若有人移除该参数，A10 断言不红（文本串仍在）但视觉右缘会退化 —— 已由 FontScale `lineCount==2` 部分守护，纯对齐漂移属不可断言项，列入真机目检项。
