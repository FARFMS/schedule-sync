# 任务 U4 报告 — 条3 翻周卡顿二期：新邻页组合提前（松手帧减负）

- **Status**: 实现完成，待评审。分支 `upgrade/batch-a4`（自 `main`=`1c4fd73` 开出），**4 个 commit、未 push、main/stash 未动、未派子代理、真机零要求**。
- **提交**：

| # | 内容 | commit | 该点实测 suites/tests/fail |
|---|---|---|---|
| 1 | docs：回填 2026-09-30 真机帧复测证据（工作区既有内容随分支收录，保树净） | `dfa34d3` | 38 / 318 / 0（开工基线同轮） |
| 2 | 捎带修评审 Minor×3（FlipTraceTest 字面量断言、probe 计数断言、warm KDoc） | `1a36260` | 38 / 318 / 0 |
| 3 | 预组合闩 `PrecomposeLatch` + 触发点常量（TDD：先 RED 编译红→GREEN） | `140a83b` | 39 / 326 / 0 |
| 4 | 主修接线：derivedStateOf 预触发判定 + 第 4 预组合槽 + retainAll 同源裁剪（TDD：先 RED→GREEN）+ FlipTrace 4 钉 | `6f1640f` | 39 / 330 / 0 |

- 开工基线实测：**38 suites / 318 tests / 0 fail / 0 skipped**（`1c4fd73`，`--rerun-tasks`），与简报 §四.3 口径一致。
- 全量回归终值见 §五（**39 / 330 / 0**，`--rerun-tasks` + XML 聚合 + pristine）；`assembleDebug` BUILD SUCCESSFUL。

## 一、方案选择理由与代价

### 1.1 选定：滑动中预组合（简报 §3.1 推荐方向）

**机制**（全在 `SchedulePageImpl.kt`，档 A 手势字节零动，见 §四）：

1. **判定**：翻页容器作用域新增 `derivedStateOf`——读 `dampedOffset(rawPx,…)`（与 `pageRelease` **同一换算口径**的阻尼后显示位移），经纯状态机 `PrecomposeLatch` 折成 `{目标周|null}`；越过预触发点（12.5% 屏宽）即锁定「提交后展示周 ∓2」的远页。
2. **落地**：新增**第 4 个预组合槽**（视口外 2 页位移、`clipToBounds` 不可见）调用 `pageContent(目标周)`——远页在**滑动前段的某一帧**从零组合（该帧基线仅 ~6ms）。
3. **松手帧**：`release()` 一字未动；提交当周集合平移一格，预组合槽内容经 `movableContent` **整棵平移进标准槽位**（与既有三槽跨位移动同一机制），新闩在提交帧因 `remember` 键（displayMonday）变化而重建、`armed=false` 创建即静默 → **松手当帧零从零组合**，只剩既有「提交 + 补偿 + 振动 + 三页平移」≈5~7ms（FlipTrace `commit→page instance` 实测段）。
4. **回弹**：位移跌回阈值下方 → 目标归 null → 槽撤销、条目裁剪；表恒有界。

**TDD 证据**：闩测试先行——未实现时编译红（`Unresolved reference 'PrecomposeLatch'` ×14 行）→ 实现后 8/8 绿；接线先行——实现前 `precompose - the entering page builds…` 红（`实际=[] expected=<[2026-10-12]>`）、`…data swap and a rebound` 红 → 接线后绿。**先提交（4 个 commit 全绿）再突变**（§三）。

### 1.2 备选「占位槽」为何不选（无需控制器裁定）

| 方案 | 松手/归位帧成本 | 可见代价 | 判定 |
|---|---|---|---|
| **选定：滑动中预组合** | 松手帧 ≈0 组合（只剩既有提交链 ~5~7ms）；组合落在滑动前段单帧（6ms 基线 + ~37ms ≈ 43ms，掉 ~2 帧，发生时手指在移动、远离松手与归位） | 预组合页在视口外 2 页，**不可见**；回弹时该页随槽撤销（同样不可见） | 选中 |
| 备选：占位槽（远页延迟至归位结束组合） | 松手帧仍要把占位换成真页 → 起点晚、组合仍可能压在归位后段 | **归位期（~400ms）远页空白直接暴露在视口内**（用户正看着新页滑入），且快速连翻会反复触发占位/实页切换 | 不选：空白可见性是硬体验回退，且松手帧减负不如预组合彻底 |

**代价（诚实列账）**：
1. **组合仍是「单帧 37ms」，不是字面「分摊到多帧」**——Compose 一次组合不可拆帧；本方案把它从松手帧挪到滑动前段的一个滑动帧（6ms 基线 → ~43ms）。滑动过程有多帧这一事实的意义是：**它有多帧预算、且该帧远离松手/归位**，不是把 37ms 切成 5×7.4ms。若真机显示该滑动内单帧仍可感知，下一杠杆是降阈值或占位槽（见 §七.2）。
2. **速度甩动盲区**：位移 <12.5% 即靠 800dp/s 速度提交的甩动，越过不了预触发点 → 仍按现状松手当帧组合。速度样本在档 A 冻结的监听循环内（不可外读），本方案无法覆盖；此类松手成本 = U3 现状，不劣化。
3. **瞬时四页组合**：滑动过阈期间组合树有 4 页（静止仍 3 页，`headerCount` 钉全绿）；`weekPages` 静止 3 条、活跃至多 4 条（三周窗口 + 活跃预组合目标，跌下即裁回 3 条）——有界性未破。
4. **方向试探浪费**：越过 12.5% 后反向（须先跌回阈值下）会再触发反向远页，最坏一次手势组合两页（74ms，均落在滑动帧）。阈值取 12.5%（而非刚锁轴）正是为了让方向先由位移自证，压低此概率。

### 1.3 滑动期成本估算（以真机复测数据为基线）

- 滑动帧实测基线 **~6ms**（复测文档「滑动帧仅 6ms」）→ 预组合帧 = 6 + 25~61（均值 37）≈ **31~67ms（均值 ~43ms）**，掉 ~2 帧，发生在**滑动前段**（越过 12.5% 那一帧）。
- 时序余量：慢滑 400ms / 50% 屏宽 → 12.5% 处约在第 100ms（**距松手尚剩 ~300ms ≈ 18 帧**）；200ms 快滑剩 150ms ≈ **9 帧**。**边界口径（原「组合帧仍先于松手帧（FlipTrace 次序可证）」表述过强，按评审 Important#2 更正）**：该结论只覆盖「跨阈后 ≥1 帧才松手」——**跨阈 MOVE 与 UP 必须之间存在至少一个帧边界**；若二者落在同一 vsync 输入批次（0 帧边界），`release()` 先执行、闩按 `displayMonday` 当帧重建且 `armed=false`，第 4 槽当帧不出现 → 组合随提交**退化为 U3 现状**（不劣化）。Robolectric 钉用 `moveTo`+`waitForIdle`+`up` 天然保证帧边界，故 4 个 FlipTrace 钉不覆盖此情形——真机同帧情形按判据 1 豁免条款计。
- 松手帧：组合移走后 = `weekOffset` 提交 + `dampedOffsetForTarget` 补偿 + `haptics.fire(LIGHT)` + 三页 movableContent 平移（0 重建）≈ **≤10ms < 16.7ms 预算**（原 `commit→page instance` 5~7ms 中的大头「开始组合」已被前移）。

## 二、突变记录表（先提交再突变；每轮 `git checkout --` 还原后目标套件复跑绿）

| # | 突变 | 被测钉 | 结果 |
|---|---|---|---|
| M1 | 闩 `armed` 初值 `false → true`（创建即在阈值上方会触发 → 预组合落回松手帧） | PrecomposeLatchTest `a latch created above the threshold…` | FAILED（1 红）→ 还原绿 |
| M2 | `PagePrecomposeWidthFraction = …/2f → PageCommitWidthFraction`（触发点抬到 25%） | `crossing…`（驻留断言）+ `positive…`+`dropping…`+`blocked…`+`pretrigger constant is half…` | FAILED（6 红）→ 还原绿 |
| M3 | 阈值下方分支删除 `armed = true`（不再重新武装） | `crossing…`+`dropping……re-arms…`+`blocked…recovery`+`positive…`+`created above…` | FAILED（5 红）→ 还原绿 |
| M4 | 阈值下方返回 `fired`（不清空已触发目标） | `dropping below…clears…` 的 `assertNull` | FAILED（1 红）→ 还原绿 |
| M5 | 预组合槽 `if (precomposeTarget != null)` → `… && false`（槽关闭） | FlipTraceTest `precompose - the entering page builds…` + `…stays in the week table…` | FAILED（2 红）→ 还原绿 |
| M6 | 更早方向边界闸移除（`if (canPageEarlier)…else null` → 无条件目标） | `precompose - the blocked earlier direction at week one…` | FAILED（1 红）→ 还原绿 |
| M7 | `retainAll` 窗口去掉 `precomposeWeek`（目标不入窗） | `precompose - …across a data swap and a rebound…`（数据换表重建节点被抓） | FAILED（1 红）→ 还原绿 |
| M8 | `FlipTrace.MaxRecords 64 → 63`（放宽环形上限） | FlipTraceTest `records bounded…` **新增字面量断言** | FAILED（1 红，正是新断言杀的）→ 还原绿 |
| M9 | `pageContent` 的 `getOrPut` → 每次新建（表缓存失效） | **probe 新断言** `instances.size==1`/`bodies.size==1` + 既有 `page instance…`/`page body…` + 2 个 precompose 钉 | FAILED（5 红）→ 还原绿 |
| M10 | 触发点降到 `…/8f`（3.125%，阈值过低） | `sub pretrigger displacement never fires` + FlipTrace `precompose - a sub pretrigger drag composes nothing at all` + `constant is half` | FAILED（6 红）→ 还原绿 |
| M11 | 目标方向对调（`shown>0 → laterTarget`） | `blocked…`+`positive…`+`crossing…` + FlipTrace T1/T3/T4 | FAILED（8 红）→ 还原绿 |
| M12 | 页宽守卫 `return null → return laterTarget` | `degenerate width never fires` | FAILED（1 红）→ 还原绿 |

**12/12 全被杀（无存活突变）**；Minor#3（warm KDoc 措辞）为文档项、无断言可杀，以 diff 与 warm 返回值既有钉（`warm(3)=5 / warm(1)=3`，本 commit 实测绿）列账。每轮还原后目标套件 `BUILD SUCCESSFUL`；4 个 commit 前均为全量绿。

## 三、捎带修（简报 §3.3）三项证据

1. **FlipTraceTest 上限字面量断言**：`records bounded` 内新增 `assertEquals("环形缓冲上限字面量 = 64", 64, FlipTrace.MaxRecords)`，注入次数改 `val total = 88`（与常量脱钩）。→ 突变 M8（64→63）仅此断言红。
2. **probe 名实相符**：`probe - composition counts for one crossing flip` 补 `assertEquals(1, instances.size)` / `assertEquals(1, bodies.size)` / `instances.map == [2026-10-12]`。→ 突变 M9 红（5 红含本 probe）。探针输出（现值）：`PROBE commits=[(1, 2026-10-05)] instances=[2026-10-12] bodies=[2026-10-12]`。
3. **WeekCourseCache.warm KDoc**：`返回实际入表的周数` → `返回本次处理的正周次数量——已命中预存的周同样计数、非正周次（开学前）跳过不计（与实现逐行同口径）`。实现与返回值测试未动（本 commit 实测 38/318/0）。

## 四、档 A / 门五 对比证据（diff 须 0 行）

```bash
cd /d/code/schedule-sync
F=android/app/src/main/java/com/schedulesync/app/ui/schedule/SchedulePageImpl.kt
# ① 档A 纯函数块 + 全部常量（SwipeAxis → 文件分隔线）
git show 1c4fd73:$F | awk '/internal enum class SwipeAxis/,/^\/\/ ={10,}$/' > A_base.txt
git show HEAD:$F    | awk '/internal enum class SwipeAxis/,/^\/\/ ={10,}$/' > A_head.txt
diff A_base.txt A_head.txt | wc -l
# ② awaitEachGesture 监听循环（main 上 62 行）
git show 1c4fd73:$F | awk '/awaitEachGesture \{/,/^ {20}\},$/' > B_base.txt
git show HEAD:$F    | awk '/awaitEachGesture \{/,/^ {20}\},$/' > B_head.txt
diff B_base.txt B_head.txt | wc -l
# ③ Motion.kt + 门五两文件
git diff 1c4fd73..HEAD -- …/design/Motion.kt …/ui/AppState.kt …/ui/LoginOverlay.kt | wc -l
```

**实测输出**：① `A base=164 head=164 diff=0`；② `B base=62 head=62 diff=0`；③ Motion.kt=0、AppState.kt=0、LoginOverlay.kt=0（三项各自单独 diff 亦为 0）。
`release()` 段 **0 行改动**（`git diff` 无该 hunk）；`PageCommit*`/`AxialLockThresholdDp`/`PageEdgeResistanceFraction`/`VelocityWindowMillis` 全在 ① 范围内逐字节相同。

**§3.2 逐条保绿自查**：

| §3.2 要求 | 自查 |
|---|---|
| 档 A 手势结构逐字节零动（纯函数块/常量/监听循环/Motion.kt） | ①②③ 全 0 行（上表）；新代码全落组合侧（`PagePrecomposeWidthFraction`/`PrecomposeLatch` 置于分隔线之后的 U4 段） |
| 门五语义零动（AppState/LoginOverlay 0 行） | ③ = 0 |
| 松手当帧提交周数据与标签 + 位移补偿（A 批钉） | `release()` 0 行；`SchedulePageGestureTest` 提交时序钉（`weekOffset += dir`/`dampedOffsetForTarget`/`settled, 0f…`/settle 段无 weekOffset/手势无锁）+ `WeekPagerTest` 补偿往返 3 钉 + 手势源码钉全绿（39/330 轮）；预组合只在组合侧加「提前准备」，提交语义字节未动 |
| `haptics.fire(HapticLevel.LIGHT)` 位置次数不动 | `HapticAuditTest` 三触点钉绿（MEDIUM/SUCCESS/LIGHT 各恰 1 处），主源未增删任何 fire |
| 页内滚动跟周走 | `scroll position follows the week…` 绿（预组合页从零组合时在顶部，与既有新邻页语义一致，未触碰已滚动周的内容） |
| 周内容表 `retainAll` 三周窗口 | 保留且同源化：窗口 = 当前三周 ∪ **活跃预组合目标**（静止恰 3 条；跌下阈值即回 3 条）；见 §七.3/§七.4 口径说明与突变 M7 |
| `WeekCourseCache` 上限 5/LRU/引用失效 | `WeekCourseCacheTest` 7 钉全绿（源码未动，仅 KDoc 措辞） |
| FlipTrace 打点保留 + 新分布可读 | 事件三类与 `enabled` 开关未动；**新分布 = `page instance/page body` 次序先于 `commit`**（次序钉 `precompose - …before commit` 断言 `listOf(PAGE_INSTANCE, PAGE_BODY, COMMIT)`），真机时间戳分布见 §六判据 |

## 五、全量回归终值 + pristine

- 命令：`cd /d/code/schedule-sync/android && unset GRADLE_USER_HOME && ./gradlew :app:testDebugUnitTest --rerun-tasks --console=plain --max-workers=2`
- 结果：`BUILD SUCCESSFUL`；XML 聚合（`app/build/test-results/testDebugUnitTest/*.xml`）：**终值 = 39 suites / 330 tests / 0 fail / 0 errors / 0 skipped**（开工基线 38/318/0 → +1 suite / +12 tests，0 新增失败；交卷 ≥ 38/318 底线）。
- 附：`./gradlew :app:assembleDebug` **BUILD SUCCESSFUL**（`--max-workers=2`）。
- pristine：`git status --short` **空**；`git stash list` **空**；`git branch --show-current` = `upgrade/batch-a4`；`git log 1c4fd73..HEAD` = `6f1640f → 140a83b → 1a36260 → dfa34d3`（未 push）；`git rev-parse --short main` = **`1c4fd73` 未动**。构建全程 `unset GRADLE_USER_HOME` + `--max-workers=2`；后台任务未传 notify、以 `process_manage(wait)`/前台等待。
- 改动面：`git diff --shortstat 1c4fd73..HEAD` = **5 files, +452/−6**（主源 2：`SchedulePageImpl.kt`、`WeekCourseCache.kt` 仅 KDoc；测试 2：`FlipTraceTest.kt`、新增 `PrecomposeLatchTest.kt`；docs 1 = 证据文档）。未碰 WeekGrid/DragCalc/Motion/AppState/LoginOverlay/MainScreen/server。

## 六、复测命令与判据（真机归控制器/用户，实现者无真机）

```bash
# 1) 清缓冲与帧计数 → 用户左右翻页 10~15 次，样本须覆盖三类：慢滑、快速甩动、
#    **快速来回翻（含归位期 ~140ms 内反向起手）**——缺第三类则判据 1 的②类盲区在数据上不可见 → 回读
adb logcat -c
adb shell dumpsys gfxinfo com.schedulesync.app.debug reset
# …翻页…
adb logcat -d -s FlipTrace
adb shell dumpsys gfxinfo com.schedulesync.app.debug
adb shell dumpsys gfxinfo com.schedulesync.app.debug framestats
```

**判据**：
1. **FlipTrace（本任务主判据）**：每次翻周仍恰 **1 commit + 1 page instance + 1 page body**；且 **`page instance`/`page body` 的 `at=` 时间戳严格早于同次 `commit` 的 `at=`**（U3 后三者同帧、`commit→page instance` 5~7ms；预组合生效后该段应为**负值**，即组合发生在松手前的滑动帧）。松手当帧不应再出现 `page body`。
   **豁免条款（按评审 Important#1/#2 与疑问 1、9 要求补，三类翻页按 U3 现状计，不计入本判据失败）**：
   - **① 速度甩动**：位移 <12.5% 屏宽、靠 **> 800dp/s**（源码 `PageCommitVelocityDpPerS=800f`，严格大于）速度提交（未越过预触发点）；
   - **② 归位期回翻**：提交后归位 spring 使 `|shown|` 衰减到阈下需约 **110~140ms**（`Motion.kt:67` spring(400,0.8)），此窗口内朝增大 `|shown|` 方向起手，闩尚未重新武装 → 该翻按现状组合（概率中低：须 140ms 内反向起手）；
   - **③ 跨阈与松手同帧**（0 帧边界，见 §1.3 边界口径）。
   三类后果一致 = **U3 现状组合（实测均值 37ms、14 翻仅 3 个 >100ms 长帧 ≈ 每翻 0.21 个），不劣化**。
   **回退判据**：若复测显示三类盲区翻占比过高（>1/3）且长帧仍 >1 → 降触发点常量 `PagePrecomposeWidthFraction`（一行，KDoc 权衡已写），或启用占位槽（需裁定空白可见性）。
2. **gfxinfo（对照简报 §二目标）**：近 120 帧 >100ms 长帧 **≤1**（基线 3）；95 分位 **≤20ms 且 99 分位 ≤50ms**（基线 p95 16.9 / p99 207）；A 段 `Vsync→HandleInput` 长帧均值（基线 110ms）与 D 段 `DrawStart→SyncQueued`（基线 59ms）显著下降。
3. **滑动期预期形态**：越过预触发点的滑动前段允许出现**一个** ~40ms 量级帧（预组合帧，手指移动中）；若它出现在松手/归位段，即预组合未生效——回查判据 1 的时间戳。
4. 快速甩动（位移 <12.5% 靠速度提交）仍属 §七.1 盲区，其松手帧表现按 U3 现状预期。

## 七、顾虑清单（交控制器裁定，红线外未擅动）

1. **速度甩动盲区**：位移不过 12.5% 的甩动仍松手当帧组合（速度样本在档 A 冻结的监听循环内，不可外读）。若复测中甩动占比高且仍掉帧，可选：降低触发点（常量一行，KDoc 权衡已写）、或启用占位槽（需裁定空白可见性）。
2. **「分摊到多帧」的字面口径**：单次组合不可拆帧——实际是「挪到滑动前段的单帧」（6ms 基线帧 → ~43ms），非 37ms÷N。若该滑动内单帧仍可感知，下一杠杆为更低阈值（更早触发、滑动段更长）或占位槽；请裁定是否接受本口径。
3. **表窗口 = 三周 ∪ 活跃预组合目标**：简报「已预组合页可留在表内（retainAll 三周窗口不得突破）」按**有界**口径落实——静止恰 3 条，活跃期至多 4 条，跌下阈值/回弹即裁回 3 条（无 sticky 残留）。若要求字面恒 3 条，则预组合条目须在过阈当帧即被裁 → 与槽位冲突（会触发重建），不可行；请确认该口径。
4. **`retainAll` 位置下移**：从组合体移至翻页容器作用域，与预组合判定**同作用域同帧读取**（否则裁剪读到旧目标，存在错帧逐出窗口期）。裁剪触发时机覆盖面不变（任何使本作用域重组的变更都会先裁后渲染）；若评审要求物理位置不动，替代方案 = 组合体读镜像状态（多一个状态源、晚一帧），二者择一。
5. **docs commit `dfa34d3`**：2026-09-30 复测段系工作区既有（控制器写入）内容，随分支收录以保树净；若控制器另行入 main，合并时同内容冲突取任一侧即可。
6. **测试口径**：Robolectric 下完整 `swipe()` 事件批量处理，预组合钉采用「down → moveTo → waitForIdle → up（抬手前 `advanceEventTime(600)` 归零速度）」分步注入，语义与真机逐帧等价；真机逐帧行为以 §六时间戳判据为准。
7. **回弹期预组合页被裁**：跌回阈值下方即出槽（该页全程视口外，无可见影响）；简报「可留」为允许项，本次取「跌下即裁」以保 §七.3 的窗口口径。若要求回弹后仍驻留表内，加一档 sticky 位即可（上限 4 不变）——请裁定。
8. **`FlipTrace.enabled` 默认 true（代码级开关，无 UI）**：U3 既有口径未改；如需发行版默认关，改一行即可。
9. **真机手感归用户/控制器复测**：慢滑预组合生效、甩动盲区表现、滑动前段 ~43ms 单帧的可感知度、连翻不阻塞，均以 §六回读为准。
10. **归位期回翻盲区（按评审 Important#1 补录，原清单遗漏）**：提交当帧闩以 `armed=false` 重建（`SchedulePageImpl.kt:265`），显示位移经 `dampedOffsetForTarget` 反解为 `|target| = w − |shown_drag|`（位移提交类：拖 0.25w→0.75w、0.5w→0.5w、0.9w→0.1w，即 **0~0.75w**；仅位移 <25% 靠速度提交才落 (0.75w, 1.0w]；像素等价由 `WeekPagerTest` 补偿往返钉保证，该文件未钉量值），须待归位 spring 把 `|shown|` 衰减到 12.5% 以下才重新武装——按 `Motion.kt:67` spring(400, 0.8) 数值解：初值 0.5w→**113ms**、0.75w→**130ms**、1.0w→**141ms**，故窗口**上限约 140ms（速度甩动提交类），位移提交类约 ≤130ms，深拖初值更小则更短**。该窗口内朝增大 `|shown|`（回翻上一周）方向起手 → 闩不触发 → 回翻当帧需组合已被 `retainAll` 逐出的隔周（如 D+1→D 时 D-1 不在窗口 `{D, D+1, D+2}`）→ 37ms 落回松手当帧。**概率中低**（须在窗口上限约 140ms 内反向起手），**后果 = U3 现状、不劣化**；已并入 §六判据 1 豁免②，复测样本须含此类（见 §六 采集命令第 1 步）。
