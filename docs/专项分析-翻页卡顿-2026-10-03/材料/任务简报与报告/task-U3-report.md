# 任务 U3 报告 — 条3 翻周卡顿重设计（根因修复 movableContent + 周数据预存缓存 + 翻周打点）

- **Status**: 实现完成，待评审。分支 `upgrade/batch-a3`（自 `ecb0b12` 开出），**2 个独立 commit、未 push、main/stash 未动、未派子代理**。
- **提交**：

| # | 内容 | commit | 该点实测 suites/tests/fail |
|---|---|---|---|
| 1 | 根因修复（movableContent 周内容表）+ FlipTrace 打点 + 4 钉 | `bbd2f35` | 37 / 310 / 0（`--rerun-tasks`） |
| 2 | WeekCourseCache 预存缓存 + 7 钉 + 认领回调源码钉 + 滚动钉强化 | `95513c6` | 38 / 318 / 0（`--rerun-tasks`） |

- 开工基线实测：**36 suites / 300 tests / 0 fail / 0 skipped**（`ecb0b12`，`--rerun-tasks`）。
- 全量回归终值见 §5（38/318/0，`--rerun-tasks` + XML 聚合 + pristine）。

## 一、逐项改动：方案选择理由与代价分析

### 1.1 根因实测（不推翻、只加证：控制器取证 + 本次打点实测双重坐实）

控制器取证（gfxinfo）已定位 UI 线程 CPU 侧长帧与 `SchedulePageImpl.kt:465/481/497` 三处 key。本次先落 FlipTrace 打点，改前实测（Robolectric，一次越阈翻周，`FlipTraceTest` 探针输出）：

```
PROBE commits=[(1, 2026-10-05)] instances=[2026-09-28, 2026-10-05, 2026-10-12] bodies=[2026-09-28, 2026-10-05, 2026-10-12]
```

- **一次翻周 = 3 个周页节点从零组合 + 3 次主体全跑**（三页销毁重建，与控制器代码落点一致）；
- **附带实测出简报未记的事实**：翻周时页内滚动状态**并不**跟周走——`scroll position follows the week` 钉在开工原状为**自然红**（expected 0 / was 1，翻走再翻回滚动已回顶）。原注释「key(周一) 让滚动位置属于周」是意图而非实际行为（见 §7 顾虑 2）。
- **key 跨位探针**（探索性测试 `KeyMoveProbeTest`，已删、输出留档）：键序列 `[A,B,C] → [B,C,D]` 的状态保持实测 `KEYPROBE after=[B, C, D]`——**本运行时（Compose runtime 1.11.0）`key()` 跨位移动不保留节点状态**。即：原结构的三 key 在翻周时三个位置的键值全变 → 三页全重建；把 key 提到同层（曾实现过一版）同样全重建。**「固定槽位 key / 同层 key」在本运行时救不了复用**，这是方案选择的关键证据。

### 1.2 方案对比与选择

| 方案 | 翻周当帧成本 | 判定 |
|---|---|---|
| 原结构（key 随周，三 key 同位全变） | 3 页销毁 + 3 页从零组合 + 3 页渲染树重建 | 即卡顿根因（实测） |
| **固定槽位 key**（简报示例之一） | 0 销毁 0 新建，但三页参数全变 → **3 页主体重跑 + 3 页内容全变 → 渲染树 3 页重录（D 段不降）**，且滚动改挂槽位需另建按周状态表 | 否决：D 段（实测 134ms 段）几乎不受益，还要外挂滚动状态管理 |
| **选定：movableContent 周内容表**（`weekPages: Map<LocalDate, @Composable ()->Unit>`） | 2 页承载周内容**整棵平移**（参数全等 → 主体整段跳过 → 渲染树不重建，只剩布局平移）+ **恰 1 页新邻页从零组合** + 离场周条目即弃 | 选中：把「3 页从零组合」降到「1 页」，且把 2 页的 D 段重录降为平移 |

**改后实测**（钉 `page instance` / `page body`）：一次翻周 instances=[2026-10-12]、bodies=[2026-10-12]——**新邻页恰 1 页组合、复用页主体 0 跑**。

**代价（诚实列账）**：
1. 每翻周仍有 **1 页（新邻页）从零组合**落在松手当帧——新周内容不可预知方向、必须组合，属数据下限；若真机复测该帧仍 >100ms，下一杠杆是「远页延迟到归位结束再组合」（占位槽方案，有快速连翻/空页权衡），本次未做，见 §7 顾虑 4。
2. 内容体参数经 `rememberUpdatedState` 间接读取（6 个 latest 值），多一层状态读——换「内容体永不捕获过期数据」的正确性保证（钉 `course changes flow…` 住）。
3. 快速来回翻动时每次进入的仍是新周（每次 1 页组合），**不比改前更差**（改前是 3 页）。
4. `weekPages` 表条目离场即弃、恒 ≤3 条（当前窗口三周），无界增长不可能。

### 1.3 行为回退自查（对照简报 §3.1 每一条）

| §3.1 要求 | 自查结果 |
|---|---|
| 档 A 手势结构逐字节零动（axisDecision/pageRelease/dampedOffset/dampedOffsetForTarget 本体、PageCommit*/AxialLockThresholdDp/PageEdgeResistanceFraction/VelocityWindowMillis 常量、awaitEachGesture、Motion.kt） | **零动**，diff 证据见 §4（纯函数块 164 行逐字节相同、awaitEachGesture 块 62 行逐字节相同、Motion.kt 0 行）。唯一例外：`release()` 内 **+2 行**（注释 + `FlipTrace.onCommit(dir, mondayNext)`）——这是简报 §3.3「在翻周提交处加耗时打点」的唯一落点，`release()` 不在冻结枚举内，既有提交时序源码钉全绿（§4 注） |
| 松手当帧提交周数据与「第 x 周」标签 + 位移补偿（A 批成果钉保绿） | 未动：`weekOffset += dir`、`dampedOffsetForTarget(`、`shown + dir * widthPx`、`settled, 0f, … PageSettle` 全保留，`SchedulePageGestureTest` 提交时序钉 + `WeekPagerTest` 补偿往返 3 钉全绿 |
| 页内滚动状态「跟周走」不得无说明回退 | **实测原状即不跟周（自然红取证）**；本方案使滚动状态随周内容整棵平移 = 真·跟周走（钉 `scroll position follows the week…` 绿 + 中段断言抓「挂槽位」，突变 M6 红）。属修复、非回退，见 §7 顾虑 2 |
| 三页无重叠无缝隙、offset 只走布局不触发子层重组 | 三槽 Box + 逐页 `offset {…}` 结构原样（改动仅槽内从 `key(…){WeekPage}` 换成 `pageContent(周)()`，Box/offset 一字未动）；三页/两页语义计数钉全绿 |
| 时间红线、今日列头样式（条2 成果）不受影响 | `WeekGrid.kt` diff = 0 行，`WeekGridTest`/`WeekGridStructureTest` 全绿 |
| 第一周边界（更早槽不入网格） | 槽级 `if (canPageEarlier)` 保留，`first week has no earlier page…` 钉绿（第一周 2 页、翻过后补位 3 页） |
| 门五语义零动 | `AppState.kt`/`LoginOverlay.kt` diff = 0 行（§4） |

### 1.4 缓存设计（WeekCourseCache，简报 §3.2 / 用户硬约束）

- **上限（防溢出）**：`MaxCachedWeeks = 5`（硬编码常量 + KDoc 理由：覆盖翻页三页窗口「当前周±1」+ 前后各一档预取「±2」，再大只增占用——翻页跨度永远是邻页）。**LRU**：access-order `LinkedHashMap` + `removeEldestEntry = size > MaxCachedWeeks`，超限当次插入即逐出最旧，条目恒 ≤5。
- **失效（正确性红线）**：以 **courses 列表引用身份**为版本锚——`courses !== source` → 整表清空重算。Room `observeAll().collectAsState`、编辑/删除/配对同步覆盖任何变更都发出**新 List 实例** → 必然失效，**绝不返回陈旧课表**（钉 `invalidation…` 红线突变 Mc2）。
- **提前预存**：`LaunchedEffect(courses, displayMonday, termStartMonday) { WeekCourseCache.warm(courses, weekNumber) }` 预热当前周±2（恰=5 档上限）；周页取数 `WeekCourseCache.visible(courses, weekNumber)` 命中直接返回预存引用（钉 `wiring…` 源码钉）。
- **占用估算**：只存**已过滤结果的引用**、不复制 `CourseEntity`——5 条 ×（列表头 ≈40B + 每周可见课引用 4~8B × N）。典型课表（学期 ~100 课 / 16 周 → 每周可见 ≤12，含双周课叠加极端 ~30）：**5×(40 + 12×8) ≈ 640B，极端 <1.5KB；含 LRU 条目开销 <2KB**。课表对象共享既有内存，零复制。
- **成本**：命中/写入/淘汰/失效均 O(1)（`synchronized` 防御锁）；数据侧本就是微秒级 filter+sort（控制器取证），本项按用户要求实现，对卡顿贡献预期很小（简报已声明）。
- `weekPages`（周内容表）另计：恒 ≤3 条 `LocalDate → lambda`，与课表数据无关。

## 二、突变记录表（先提交再突变；每轮 `git checkout --` 还原后复跑绿）

| # | 突变 | 被测钉 | 结果 |
|---|---|---|---|
| M1 | `FlipTrace.onCommit` 入口即返回（提交打点失效） | FlipTraceTest `commit record - crossing…` | FAILED（同轮 crossing/bounded/disabled/probe 4 红） |
| M2 | `release()` 入口无条件记提交（未越阈也记） | FlipTraceTest `commit record - sub threshold…` | FAILED（sub threshold/edge/crossing/probe 4 红） |
| M3 | `MaxRecords = 64 → Int.MAX_VALUE`（环形上限移除） | FlipTraceTest `records bounded…` | FAILED（1 红） |
| M4 | `onCommit` 的 `enabled` 闸 → `if (false)` | FlipTraceTest `records disabled…` | FAILED（1 红） |
| M5 | 内容体认领回调 `stableLongPressClaim → { longPressDragging = true }` 内联 | SchedulePageGestureTest `stable claim instance…`（源码钉） | FAILED（1 红） |
| M6 | 槽位直建 `pageContent(周)() → WeekPage(周)`（周内容表退化，节点不平移） | FlipTraceTest `page instance…` + `page body…`；SchedulePageGestureTest `scroll position follows the week…` | 2 红 + 1 红（滚动钉中段断言抓到「滚动挂槽位」） |
| M7 | 内容体 `courses = latestCourses → courses`（直捕过期引用） | SchedulePageGestureTest `course changes flow into the saved week pages…` | FAILED（1 红） |
| Mc1 | `entries[周]?.let { return it }` 命中复用移除 | WeekCourseCacheTest `hit…` | FAILED（hit + lru 2 红） |
| Mc2 | `if (courses !== source)` 失效判定 → `if (false)` | WeekCourseCacheTest `invalidation…` | FAILED（1 红） |
| Mc3 | `size > MaxCachedWeeks → false`（硬上限失效） | WeekCourseCacheTest `bound…` | FAILED（bound + lru 2 红） |
| Mc4 | LinkedHashMap access-order `true → false`（LRU 退化 FIFO） | WeekCourseCacheTest `lru…` | FAILED（1 红） |
| Mc5 | `WeekCourseCache.warm(…)` 接线移除 | WeekCourseCacheTest `wiring…` | FAILED（1 红） |
| Mc6 | 周页 `WeekCourseCache.visible → visibleInWeek`（绕过缓存） | WeekCourseCacheTest `wiring…` | FAILED（1 红） |
| Mc7 | `if (weekNumber <= 0) return emptyList()` 守卫移除 | WeekCourseCacheTest `before term…` | FAILED（1 红） |

**14/14 全被杀**（无存活突变；M5 初轮存活 → 补源码钉后杀掉，见 §7 顾虑 5）。另：滚动钉 `scroll position follows the week…` 在开工原状即**自然红**（修复缺失即红），改后绿。每轮还原后目标套件复跑绿；两 commit 前均为全量绿（§1 commit 表）。

## 三、档 A / 门五 对比证据（diff 命令与结果，须为 0 行）

```bash
cd /d/code/schedule-sync
# ① 档A 纯函数块（axisDecision/pageRelease/dampedOffset/dampedOffsetForTarget/edgeResistance/
#    FlingVelocity/PageRelease + PageCommit*/AxialLockThresholdDp/PageEdgeResistanceFraction/
#    VelocityWindowMillis 全部常量）
git show ecb0b12:android/app/src/main/java/com/schedulesync/app/ui/schedule/SchedulePageImpl.kt \
  | awk '/internal enum class SwipeAxis/,/^\/\/ ={10,}$/' > A_base.txt
git show HEAD:android/app/src/main/java/com/schedulesync/app/ui/schedule/SchedulePageImpl.kt \
  | awk '/internal enum class SwipeAxis/,/^\/\/ ={10,}$/' > A_head.txt
diff A_base.txt A_head.txt | wc -l            # → 0   （两版各 164 行，逐字节相同）
# ② awaitEachGesture 监听循环
git show ecb0b12:…/SchedulePageImpl.kt | awk '/awaitEachGesture \{/,/^ {20}\},$/' > B_base.txt
git show HEAD:…/SchedulePageImpl.kt    | awk '/awaitEachGesture \{/,/^ {20}\},$/' > B_head.txt
diff B_base.txt B_head.txt | wc -l            # → 0   （两版各 62 行）
# ③ Motion.kt（M6 400f/0.8f、M9 400f/1.0f）+ 门五两文件
git diff ecb0b12..HEAD -- \
  android/app/src/main/java/com/schedulesync/app/design/Motion.kt \
  android/app/src/main/java/com/schedulesync/app/ui/AppState.kt \
  android/app/src/main/java/com/schedulesync/app/ui/LoginOverlay.kt | wc -l   # → 0
# ④ 门五 grep 口径（与 UA 报告同法）
git diff ecb0b12..HEAD -- android/app/src/main/java/com/schedulesync/app/ui/AppState.kt | wc -l  # → 0
```

实测输出：`A=164/164 行 diff 0`、`B=62/62 行 diff 0`、③ `0`、④ `0`。

**release() 唯一改动（档A枚举外、§3.3 打点落点）**：
```bash
git diff ecb0b12..HEAD -- …/SchedulePageImpl.kt | grep -A2 '@@ -368'
+# 条 3 翻周打点：与提交同一轮记时间戳（FlipTrace，O(1) 可关闭）
+ FlipTrace.onCommit(dir, mondayNext)
```
提交时序源码钉（`weekOffset += dir` 位置、`dampedOffsetForTarget` 补偿、归位目标 `settled, 0f…`、settle 段无 `weekOffset`、手势段无锁）全部保绿，未改判定/补偿/归位任何字节。

改动面总账：`git diff --stat ecb0b12..HEAD` = **6 files, +733/−41**，全在简报范围（`SchedulePageImpl.kt`、新增 `FlipTrace.kt`/`WeekCourseCache.kt` + 3 个测试文件）。未碰 WeekGrid/DragCalc/Motion/AppState/LoginOverlay/MainScreen/MainActivity/server。

## 四、全量回归终值 + pristine

- 命令：`cd /d/code/schedule-sync/android && unset GRADLE_USER_HOME && ./gradlew :app:testDebugUnitTest --rerun-tasks --console=plain --max-workers=2`
- 结果：`BUILD SUCCESSFUL in 44s`（33 tasks executed）；XML 聚合（`app/build/test-results/testDebugUnitTest/*.xml`）：
  **终值 = 38 suites / 318 tests / 0 fail / 0 errors / 0 skipped**（开工基线 36/300/0 → +2 suites / +18 tests，0 新增失败）。
- 附：`./gradlew :app:assembleDebug` **BUILD SUCCESSFUL**（`--max-workers=2`，39 tasks，无新增告警面）。
- pristine：`git status --short` **空**；`git stash list` **空**；`git branch --show-current` = `upgrade/batch-a3`；`git log` = `95513c6 → bbd2f35 → ecb0b12`（未 push，main 未动）。构建全程 `unset GRADLE_USER_HOME` + `--max-workers=2`。

## 五、打点读取命令 + 修复前后对比方法

tag = `FlipTrace`（与 `StartupTrace` 分开），事件三类：`commit dir=±1 monday=… at=…ms`（松手越阈提交当帧）、`page instance monday=… at=…ms`（周页节点从零组合）、`page body monday=… at=…ms`（周页主体执行）。每条 O(1)，环形缓冲 64 条，`FlipTrace.enabled=false` 可整体关闭（代码级开关，见 §7 顾虑 6）。

```bash
# 1) 清缓冲 → 用户左右翻周 10~15 次 → 读取（实时或导出）
adb logcat -c
# …用户翻周…
adb logcat -d -s FlipTrace              # 或实时: adb logcat -s FlipTrace

# 2) 帧分布前后对比（与基线同口径：1012 帧 50 分位 6ms / 95 分位 350ms / >250ms 84 帧；
#    近 120 帧中 >100ms 长帧 10 帧）
adb shell dumpsys gfxinfo com.schedulesync.app.debug reset
# …用户翻页 10~15 次…
adb shell dumpsys gfxinfo com.schedulesync.app.debug
adb shell dumpsys gfxinfo com.schedulesync.app.debug framestats
```

**对比判据（供控制器真机复测）**：
1. `FlipTrace`：每次翻周应恰 **1 条 commit + 1 条 page instance + 1 条 page body**（修复前各页事件 **3 条**）；`page instance` 与 `commit` 时间戳同帧（新邻页仍在提交帧组合，属 §1.2 列明的残留下限）。
2. `gfxinfo`：95 分位、>250ms 帧数、近 120 帧 >100ms 长帧数（基线 10 帧）应显著下降；A 段（`IntendedVsync→HandleInput`，基线 161ms）与 D 段（`DrawStart→SyncQueued`，基线 134ms）同口径回读——本方案直接削减两段（少 2 页组合 + 少 2 页渲染树重建）。

## 六、顾虑清单（交控制器裁定，红线外未擅动）

1. **`release()` +2 行**：简报档A冻结枚举未含 `release()`，且 §3.3 明确要求「翻周提交处」打点（唯一落点）；既有提交时序钉全绿。请裁定是否接受该 +2 行口径。
2. **「现状滚动跟周走」与实测不符**：简报 §3.1 称现状滚动属周，实测（钉自然红 + 三页全重建探针）为**每翻周即丢**。本任务把注释意图变成真实行为并钉住；报告按「修复」而非「回退」陈述，若控制器复核有据可翻。
3. **key 跨位不保状态属本运行时口径**（Compose 1.11.0 / Robolectric）：证据探针 `KeyMoveProbeTest` 为探索件已删（输出留档 §1.1）。如需入库留档可恢复（其断言不依赖业务代码，无法做生产突变，故未成正式钉）。
4. **翻周当帧仍有 1 页新组合**（新邻页，方向不可预知）：若真机复测该帧仍构成 >100ms 长帧，建议下一迭代做「远页延迟至归位结束组合」（占位槽）；其代价=归位期间远页为空、快速连翻时提前触发组合，属体验权衡，本次未擅做。
5. **M5 初轮存活后补源码钉**：「认领回调稳定实例」在 movableContent 下的行为路径与数据参数变更恒同现（内容体重发必伴随某 latest* 变化），行为钉无法单独归因 → 以源码钉覆盖（突变红已验）。该行本身仍有必要（维持「参数全等即跳过」前提），但属结构性保障而非行为可测项。
6. **打点开关为代码级**：`FlipTrace.enabled`（`@Volatile`，默认 true）无 UI 入口；每翻周 ~3 行 log、O(1)。若要求发行版默认关闭，改默认值一行即可——请裁定默认值口径。
7. **缓存失效依赖「列表变更=新实例」**：当前代码库所有路径（Room Flow / 编辑 / 同步覆盖）均发新 `List` 实例，KDoc 已声明；若未来出现原地修改同一列表实例的路径，引用身份锚将失守——已在 KDoc 标注为前提。
8. **真机手感归用户复测**（实现者无真机）：翻周顺滑度、连翻不阻塞、首周边界手感、缓存对切换的体感差异，均以 §5 命令回读为准。
9. **`warm(center=0)` 语义**：开学前中心周的窗口内正周次（1、2）仍入表（为翻入第一周预存），测试按此钉；如要求「开学前零预存」可加一行中心周判定。
