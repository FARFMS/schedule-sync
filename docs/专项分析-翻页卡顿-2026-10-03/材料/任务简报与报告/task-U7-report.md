# 任务 U7 交卷报告 — 翻页位移改渲染层变换（方案 A：`offset` → `graphicsLayer`）

**Status：完成** — 4 处动态位移点全改、8 枚新钉全绿、6 轮突变各自红并还原绿、全量回归
**46 suites / 380 tests / 0 fail**（基线 45/372/0，未低于）。

- 分支 `upgrade/batch-a7`（自 `main = 0831487` 新开）；只在本分支提交，未 push、未碰 main、
  未动 stash、未改 `docs/`
- 授权：用户 2026-10-03 批准方案 A（既有设计约定的例外裁定，判定见
  `docs/控制器工作手记.md` §二·补）

---

## 一、Commit 列表（各注实测 suites/tests/fail）

| # | sha | 内容 | 实测（该提交所在工作树的全量 `--rerun-tasks`） |
|---|-----|------|------|
| 1 | `a7e0244` | 主源码：4 处 `offset {}` → `graphicsLayer { translationX }` + 3 处设计注释改写 + `PlacementTrace` 放置回调计数点 | **46 suites / 380 tests / 0 fail**（同工作树全量；新钉当时已在工作树、随 c2 入库） |
| 2 | `0fe840e` | 新增 `SchedulePageDisplacementTest`（8 枚钉） | **46 suites / 380 tests / 0 fail**（提交后复跑全量，见 §七） |

- 开工基线（`0831487`，本任务首跑）：**45 suites / 372 tests / 0 fail**
- 终值：**46 suites / 380 tests / 0 fail**（+1 suite / +8 tests）
- `.superpowers/` 为 gitignore 目录（`git check-ignore` 已验），本报告不入库、无 sha

---

## 二、4 处改动逐一列出 + 位移等价论证

改动全部在 `android/app/src/main/java/com/schedulesync/app/ui/schedule/SchedulePageImpl.kt`：

| # | 槽位 | 新文件行 | 改前（布局阶段位移） | 改后（渲染层平移） |
|---|------|---------|--------------------|------------------|
| 1 | 早页槽（`canPageEarlier`） | 629–635 | `Modifier.fillMaxSize().offset { IntOffset((shown - pageWidthPx).roundToInt(), 0) }` | `Modifier.fillMaxSize().graphicsLayer { translationX = shown - pageWidthPx }.onPlaced { … }` |
| 2 | 当页槽 | 641–647 | `offset { IntOffset(shown.roundToInt(), 0) }` | `graphicsLayer { translationX = shown }.onPlaced { … }` |
| 3 | 晚页槽（`canPageLater`） | 653–659 | `offset { IntOffset((shown + pageWidthPx).roundToInt(), 0) }` | `graphicsLayer { translationX = shown + pageWidthPx }.onPlaced { … }` |
| 4 | U4 预组合槽 | 671–682 | `offset { IntOffset((shown + shift).roundToInt(), 0) }`（`shift = ±2W`） | `graphicsLayer { translationX = if (…isAfter) shown + twoPages else shown - twoPages }.onPlaced { … }` |

- **漏一处收益归零的核对**：槽位区内 `graphicsLayer {` 恰 4 处、`.offset {` 恰 0 处
  （钉 8 源码钉计数断言）；`SchedulePageImpl.kt` 全文已无 `.offset {`。
- **静态位移不动**：`PreassembleDock.kt` 的 `.offset { IntOffset(DockOffscreenOffsetPx, 0) }`
  （-1e6px）逐字保留，钉 8 对该文件另断言（该文件 0 行改动）。
- **`dampedOffset` 调用原样保留**：槽位区 4 处 `val shown = dampedOffset(rawPx, pageWidthPx,
  canPageEarlier, canPageLater)` 逐字一致（钉 8 计数 == 4）；换算函数本体在红线块内 0 行改动（§五）。

### 位移等价论证（同一 `rawPx` 下）

旧实现屏幕位置 = 布局坐标 = `round(S)`（`S` = 该槽的 `shown + shift`）；新实现屏幕位置 =
布局坐标（0，不变）+ 层平移 `S` → **两者差 = |S − round(S)| ≤ 0.5px**，纯亚像素差，无缩放、
无旋转、无截图冻结（内容仍每帧实时绘制）。
三槽相对间距：逐槽取整误差各自 ≤0.5px，故相对间距差 ≤1px；**钉 2 实测三副本间距恰 320.0 / 320.0**（本测试环境 `pageWidthPx` 为整数像素宽，`round(x ± n·W) = round(x) ± n·W` 成立；密度换算非整数时该恒等式不保证，但此时相对间距差 ≤1px 且旧实现本身亦有取整误差，方向不变）→ **无重叠无缝隙**。

实测（钉 1，取 7% 屏宽 = 22.4px 的非整数位移才有区分度；整数位移下两种实现天然同值）：
屏上位移与 `dampedOffset` 返回值差 ≤ 0.5px（断言通过），与 `round(shown)` 差 ≤ 0.5px（断言通过）。
静止时 `shown = 0 → translationX = 0`，语义坐标与改前完全一致（既有 12 枚手势钉全绿佐证）。

### 同步改写的既有设计注释（3 处，均注明例外裁定来源）

| 新文件行 | 原文要点 | 改后要点 |
|---------|---------|---------|
| 452–454 | 「滑动中的常规帧零重组，offset 仍只走布局」 | 「三槽/预组合槽位移走 graphicsLayer 渲染层平移，不进 layout pass —— 2026-10-03 用户批准的方案 A，原『只走布局』约定经例外裁定取代，见 docs/控制器工作手记.md §二·补」 |
| 620–623 | 「shown 在各页 offset lambda 内算 → 只走布局，不触发子层重组」 | 「shown 在各页 graphicsLayer 块内算 → 渲染层平移（translationX，px 浮点），不触发测量/放置、不触发子层重组；换算（dampedOffset）与手势判定一字未动 —— 2026-10-03 用户批准的方案 A」 |
| 700–701 | 「滑动期 `offset {}` 只走 placement、不触发测量」 | 「滑动期三槽位移走 `graphicsLayer {}`（渲染层平移，不进 layout pass，2026-10-03 方案 A）→ 常规滑动帧计数不动；『位移帧不重跑 layout』由 `PlacementTrace` 放置回调计数承担」 |

> **现场勘误**：简报 §2.1 写的「行 458-461 的既有设计注释」在 `0831487` 上是
> `latch.evaluate(…)` 代码而非注释；含「只走布局」字样的注释实际位于 **453 / 620 / 622**
> （简报行号与现场文件差 5 行），三处已全部按要求改写，未遗漏。

---

## 三、三项风险的验证证据

| 风险面 | 钉（测试名，均在 `SchedulePageDisplacementTest`） | 结果 | 补充证据 |
|--------|------------------------------------------------|------|---------|
| ① **命中测试**（格子点进详情/长按拖拽落点/页内纵滚） | `hit test follows the rendered position - a tap at the displaced cell opens that cell`（位移 10% 时点按**视觉位置** → 命中同一格 day/p）；`hit test ignores the untranslated layout position - a tap there opens another cell`（点按**未位移的布局坐标** → 不得命中该格，实际命中左邻列） | **PASS / PASS** | 既有 `SchedulePageGestureTest` 12 枚全绿（空格 tap 开建课、长按拖拽落定开建课、纵滚不被横滑抢、滚动状态跟周走、第一周边界）。**正交性代码证据**（位移态长按/节次为何无需独立钉）：`WeekGrid.kt:374-376` 节次的 `day/p` 取自**被命中格自身**（命中面已由钉3/4/7 覆盖，非按根坐标反算）；`WeekGrid.kt:380` `accPx += dragAmount.y` —— 节次**仅由 Y 增量算出，与 `translationX` 正交**；且单指位移与长按互斥（长按需静止态、横滑已认领手势）|
| ② **裁剪**（翻页不露边、不互相穿帮） | `slot geometry - the three pages stay exactly one page apart while displaced`（同帧三副本 x 间距恒 = 屏宽，误差 ≤0.5px → 无重叠无缝隙）；`clipped hit test - a tap over the neighbour band lands on the page drawn there`（位移后容器左侧可视带上的点按命中「画在那里的那一页」的格）；源码钉：外层 `.clipToBounds()` 在场、槽位区无 `offset` 位移 | **PASS ×3** | 几何上 `shown − W / shown / shown + W` 三值恒差一屏（钉 2 实测 320.0 / 320.0），可视区外内容由行 442 的 `clipToBounds` 在 draw+hit 面裁掉；**像素级露边 Robolectric 不做真实光栅化，绘制面由 §八 真机主观项覆盖** |
| ③ **停靠 17 页**（裁剪 + 命中出局） | 既有 `WeekPreassembleTest` 8 枚全绿，含：`flip after preassembly - entering an assembled week builds nothing new` 断言 **`DockTrace.measureCalls == 0`**（滑动与提交全程）+ `DockTrace.passes ∈ 1..6`；`commit frame - the slot side measures its pages while the dock measures none` 断言 **`SlotTrace.measureCalls == 3`** 与 **`DockTrace == 0`**；`preassembly - …` 断言 17 个停靠列头 `positionInRoot.x < -100000`、合并树仅 3 页 | **PASS ×8** | 新钉 `layout skipped - …` 追加断言位移帧内 **`DockTrace == 0`、`SlotTrace == 0`**（**注：本夹具未注入停靠容器（`preassemble` 默认 null），该 `DockTrace==0` 在本夹具下恒绿、不构成增量判别力——风险③ 的真实判别证据以上方 `WeekPreassembleTest` 8 枚为准，等价断言由其承担**）；停靠容器静态 -1e6px 位移 0 行改动（钉 8） |

命中/裁剪/停靠三项均未发现回退；U3/U4/U5/U6 面的 `FlipTraceTest` 12 枚、`WeekPagerTest` 16 枚、
`WeekGridSemanticsBudgetTest` 3 枚亦全绿（§七）。

---

## 四、布局跳过钉（实现 + 证据）

**做法**：新增 `PlacementTrace`（`SlotTrace`/`DockTrace` 同款 O(1) 计数：`@Volatile` 只读快照、
主线程单写），在 4 个位移点的修改链上挂 `.onPlaced { PlacementTrace.onPlaced() }`。
`onPlaced` 是 `LayoutAwareModifierNode` 回调，**只在布局 pass 放置该节点时触发**——渲染层平移
不触发放置，故位移帧计数恒 0；任一槽改回布局阶段位移即逐帧递增。

**证据（钉 5 `layout skipped - a displacement frame places nothing while the pages move`）**：

1. 前提断言先证明页面确已移动：`|delta − shown| ≤ 0.5px` 且 `|delta| > 1px`
   （10% 屏宽 320px → 位移 32.0px，断言通过，实测 delta ≈ shown = 32.0）——避免 0/0 只是
   「什么都没发生」；
2. `PlacementTrace.placeCalls == 0`、`SlotTrace.measureCalls == 0`、`DockTrace.measureCalls == 0`；
3. **防空转**（钉 6 `placement counter is live - the three slots count their initial placement`）：
   复位后三槽初始放置 `placeCalls ≥ 3`（实测 3），证明计数点接线有效；
4. **突变红**：把当页槽改回 `offset { IntOffset(shown.roundToInt(), 0) }` → 钉 5 红
   （`placeCalls expected 0 but was 1`），还原绿（§六 M-D）。
   过程中另实测：同一改法下滑动帧 `placeCalls` 每帧递增（回弹动画 35 次、翻周 41 次），
   graphicsLayer 改法下同场景恒 0 —— 两态可区分。

**做不到的部分**：本钉只覆盖**位移**这一个失效源（JVM/Robolectric 层）。真正的「翻页帧
`AndroidOwner:measureAndLayout` 时长」只能真机 Perfetto 测，判据已写入 §八 交控制器执行。

---

## 五、档 A / 门五 diff 证据（0 行）

基线 `0831487` → `HEAD 0fe840e`：

1. **改动文件清单（仅 2 个）**：
   `android/.../ui/schedule/SchedulePageImpl.kt`、
   `android/.../ui/schedule/SchedulePageDisplacementTest.kt`（新增）。
2. **`git diff --stat 0831487..HEAD -- AppState.kt LoginOverlay.kt Motion.kt MainActivity.kt` → 空（0 行）**；
   `Motion.kt` 双 ref 摘要一致：`00cff8a1830736f8f4f1b0e126414113`（base）=（HEAD）。
3. **档 A 冻结块字节级比对**（两 ref 各自抽取、sha256 前 16 位）：

   | 冻结块 | 抽取范围 | base `0831487` | `HEAD 0fe840e` |
   |--------|---------|----------------|----------------|
   | 手势层（`fun release(…)` → `// 中层` 前，含 `awaitEachGesture` 监听循环） | 7163 字节 | `cac469a5c49dd7c9` | `cac469a5c49dd7c9` ✅ 逐字节相同 |
   | 纯函数与常量（`internal enum class SwipeAxis` → `internal class PrecomposeLatch` 前，含 `axisDecision`/`pageRelease`/`dampedOffset`/`dampedOffsetForTarget`/`FlingVelocity`/`PageCommit*`/`PagePrecomposeWidthFraction`） | 6973 字节 | `c1b84e0a0c49e73a` | `c1b84e0a0c49e73a` ✅ 逐字节相同 |

4. **`git diff -U0` hunk 范围**（`SchedulePageImpl.kt`）：
   `-12 / -33,+33 / -38,+39 / -42 / -61 / -453 / -618,3 / -622 / -626,4 / -635,4 / -644,4 /
   -659,7 / -667,2 / -686 / -701,0` —— 全部落在「imports / 453 注释 / 618–686 位移区 /
   686 注释 / 701 计数点插入」，**与冻结块（§五.3 口径：`fun release(` → `// 中层` 前 = 7163 字节；`SwipeAxis` → `PrecomposeLatch` 前 = 6973 字节，base=HEAD 逐字节）无任何重叠**（§五.3 的起止标记口径为准；此处旧写法的行号为估算区间，不予复算依据）。
5. 门五语义面：`AppState.kt` / `LoginOverlay.kt` 0 行，MainActivity 三处门语句未触碰（其文件 0 行）。

---

## 六、突变记录表（先提交再突变：6 轮，8/8 新钉各至少一轮红）

每轮：施加突变 → 跑 `*SchedulePageDisplacementTest*` 记红 → `git checkout --` 还原 → 复跑记绿。
（全部在 `a7e0244` + `0fe840e` 提交之后执行。）

| # | 突变（对 `SchedulePageImpl.kt`） | 转红的钉（断言实录） | 还原绿 |
|---|--------------------------------|---------------------|--------|
| M-A | 当页槽 `translationX = shown + 4f` | 钉8 源码钉「当页位移式 expected 1 but was 0」；钉2 几何「早页与当页恒差整一屏 expected 320.0 but was 324.0」（2 枚红） | 8/8 PASS ✅ |
| M-B | 当页槽 `translationX = shown + pageWidthPx / 7f` | 钉7 命中出局（期望 day7 实得 day6）；钉8 源码钉；钉2 几何（365.7143）（3 枚红） | 8/8 PASS ✅ |
| M-C | 当页槽 `translationX = 0f`（位移丢失） | 钉1 位移等价（delta=0.0）；钉3 命中正向（实得 day5）；钉4 命中反向（实得目标 day4 → 反向对照失效）；钉5 布局跳过（前提 delta=0）；钉8；钉2（288.0）（6 枚红） | 8/8 PASS ✅ |
| M-D | 当页槽改回 `offset { IntOffset(shown.roundToInt(), 0) }`（原实现，随补 3 个 import） | 钉5 布局跳过「placeCalls expected 0 but was 1」；钉8「graphicsLayer 恰 4 处 expected 4 but was 3」（2 枚红） | 8/8 PASS ✅ |
| M-E | 摘掉 4 处 `.onPlaced { PlacementTrace.onPlaced() }` 接线 | 钉6 计数点活性「应计 ≥3 次（实测=0），否则钉 5 的 0 只是接线缺失」（1 枚红） | 8/8 PASS ✅ |
| M-F | 早页槽 `translationX = shown - pageWidthPx + 40f` | 钉7 命中出局（期望 day7 实得 day6）；钉8 源码钉「早页位移式」；钉2 几何（280.0）（3 枚红） | 8/8 PASS ✅ |

**新钉 ↔ 突变覆盖核对（8 枚钉各 ≥1 轮红）**：钉1←M-C；钉2←M-A/M-B/M-C/M-F；钉3←M-C；
钉4←M-C；钉5←M-D/M-C；钉6←M-E；钉8←M-A/M-B/M-C/M-D/M-F；钉7(命中出局)←M-B/M-F。
说明：钉1/钉3/钉4 以「静止位移为 0」的相对量取数，故对**常量平移**（M-A/M-B）天然不敏感——
该类错误由钉2（三槽间距）与钉8（位移表达式源码钉）兜住；M-D 下钉1/钉3/钉4 保持绿正是
「等价（≤0.5px）」的应有之义，作用阶段由钉5/钉8 在 M-D 下转红钉住。

过程记录：M-D 首轮因突变脚本的 import 插入未按 CRLF 匹配而**编译失败**（非断言红，不计），
修正脚本后复跑得到上表有效结果；两轮之间工作树均已 `git checkout --` 还原。

---

## 七、全量回归终值 + pristine

- 命令：`cd /d/code/schedule-sync/android && unset GRADLE_USER_HOME &&
  ./gradlew :app:testDebugUnitTest :app:assembleDebug --rerun-tasks --console=plain --max-workers=2`
  → `BUILD SUCCESSFUL`（exit 0）
- **终值（从 46 个 XML 聚合，全部带本轮时间戳 19:04:44）**：
  **tests = 380，skipped = 0，failures = 0，errors = 0；suite 文件数 = 46**
- 关键面：`SchedulePageDisplacementTest` 8/0、`SchedulePageGestureTest` 12/0、
  `WeekPreassembleTest` 8/0、`WeekPagerTest` 16/0、`FlipTraceTest` 12/0、
  `WeekGridSemanticsBudgetTest` 3/0（后者为失败数）
- 输出洁净：`./gradlew :app:compileDebugKotlin --rerun --no-build-cache` → **0 条源码 `w:`/`e:`**
  ；`./gradlew :app:compileDebugUnitTestKotlin --rerun --no-build-cache` → 仅 3 条既有
  `w:`（`ColorPickerTest.kt`×2、`SyncEngineTest.kt`×1，均不在本任务 diff 内）
- 树状态（**截至交卷时点 2026-10-03 19:04，控制器后续补交 docs 后 HEAD=a276e62、树净**）：`git diff HEAD`（我的两文件）为空、`git stash list` 为空、HEAD = `0fe840e`、
  分支 = `upgrade/batch-a7`；工作树仅剩 `docs/控制器工作手记.md` 的**开工前既有修改**
  （+12 行，非本任务产物，未提交、未改动——本任务不碰 docs/）
- 产物：`android/app/build/outputs/apk/debug/app-debug.apk`，19:04:45，15,685,466 B，
  sha256 前缀 `ffaec65e65b41cad`
- 基线复核：开工首跑（`0831487`，`--rerun-tasks`）= 45 suites / 372 tests / 0 fail

---

## 八、真机复测命令与判据（控制器执行）

```bash
# 1) 帧判据（gfxinfo 为主门）
adb shell dumpsys gfxinfo com.schedulesync.app.debug reset
#    → 用户在课表页左右翻页 10 次（含慢滑与快速甩动各若干）
adb shell dumpsys gfxinfo com.schedulesync.app.debug framestats > flip_after_u7.txt

# 2) 布局切片判据（Perfetto 系统跟踪：view/gfx/input/sched，「跟踪可调试的应用」ON，Winscope OFF）
pip install perfetto
trace_processor_shell -q q.sql flip.perfetto-trace
#    q.sql:
#    SELECT s.name, s.dur/1e6 AS ms FROM slice s
#      JOIN thread_track t ON s.track_id=t.id JOIN thread th ON t.utid=th.utid
#     WHERE th.name='AndroidOwner' AND s.name LIKE '%measureAndLayout%';
```

**判据**

1. 翻页期近 120 帧：`>100ms` 帧数 **≤ 1**、**99 分位 ≤ 50ms**（基线：翻页帧 114.6ms 实例）；
2. Perfetto 中翻页帧 `AndroidOwner:measureAndLayout` **大幅下降或消失**
   （基线 47ms，其中无子 slice 的布局遍历 42.6ms = 90%）；
3. 主观项：**滑动过程无可感知顿挫**（数字过、体感不过即视为未过）。

---

## 九、顾虑清单

1. **绘制面无法在 JVM 验证**：Robolectric 不做真实光栅化，「露边」的像素级表现与层合成的 GPU
   成本只能真机确认（§八 判据 1/3 承接）。裁剪的结构面（`clipToBounds` 在场 + 三槽几何恒差
   一屏 + 邻页可视带命中归属）已在 JVM 钉住。
2. **每槽一个渲染层**：graphicsLayer 会让三槽（+预组合槽）各持一层，层合成/内存开销上升；
   简报称 GPU 现 1.4ms 有余量，但 4 层同帧合成的实测仍以真机 gfxinfo 为准。
3. **亚像素平移**：新实现按浮点平移（旧为整数取整），差 ≤0.5px；文字/描边在低 DPI 设备上可能
   落在半像素上。等价钉把差值钉在 0.5px 内，若真机出现边缘发糊，可回退为
   `translationX = shown.roundToInt().toFloat()`（纯取整、不改作用阶段），改动 4 行。
4. **钉 1/钉 3/钉 4 对常量平移不敏感**（取相对量所致），已由钉 2/钉 8 兜住（见 §六 说明）；
   若后续有人给四槽同加同一个常量偏移，需靠真机「静止时页面是否偏移」的主观项发现。
5. **布局跳过钉只覆盖位移这一个失效源**：预组合槽在越过 12.5% 阈值当帧进入时会触发一次合法的
   组合 + 放置（计数点当帧 >0），这是预期行为，故钉 5 取 10% 位移（低于预触发阈值）作为口径；
   真正的帧预算结论仍以 §八 的 Perfetto 判据为准。
6. **U4 既有顾虑沿用**：速度越阈的甩动（位移 < 12.5% 即提交）本方案覆盖不到，仍按现状在松手
   当帧组合（U5 报告已记，本任务未改变）。
