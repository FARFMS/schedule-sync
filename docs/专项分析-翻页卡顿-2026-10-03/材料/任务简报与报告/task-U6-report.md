# 任务 U6 交卷报告 — 开场动画 + 启动期全学期预组装（需求条 11）

- **分支**：`upgrade/batch-a6`（基于 main `03c00f4`；需求文档由控制器单独提交 `0e8e034`，本报告不涉及 docs/ 改动）
- **Status：DONE（U6 主轮 + 修复环 U6-fix 均完成）** — 全量回归终值 **45 suites / 372 tests / 0 fail / 0 skipped**
  （修复环提交后强制重跑，同批 XML mtime 09:57:59；U6 主轮终值 45/367/0）；
  测试红线 40/333/0 → 45/367/0（主轮）→ **45/372/0（修复环 +5 新钉）** 均达标；
  门五零动、档 A 零动、先提交再突变、中性措辞四项红线全部满足；
  **评审 3 条 Important 全部修复并各配新钉+突变红**（处置见 §十一，突变增补见 §十三）

## 一、Commit 列表（各注实测 suites/tests/fail）

| commit | 内容 | 实测 |
|---|---|---|
| `02f0c12` 07:30:06 | 条11 U6 主源：开场遮罩 + 启动期全学期预组装（PreassembleDock / StartupPrep / StartupSplash / MainActivity / MainScreen / SchedulePageImpl，6 files +460/-2） | 提交前同内容树全量 **45/367/0**；提交后终值全量 **45/367/0** |
| `f49a998` 07:30:14 | 条11 U6 测试：新增 5 套件 34 tests（DockProbe 5 / WeekPreassemble 6 / StartupPrep 13 / StartupSplash 7 / StartupWiring 3） | 同上，终值 **45/367/0** |
| `b2e566c` 09:25:43 | **修复环主源**（I-1 挂载代分帧推进 / I-2 freshStart 遮罩门 / I-3.3 SlotTrace 槽侧探针 / M7 `degraded=` 段读数；5 files +109/−25） | 同内容树全量 **45/372/0**；提交后强制重跑 **45/372/0** |
| `9e396eb` 09:25:58 | **修复环测试**（remount 重挂载钉 / 重建遮罩两钉 + freshStart 接线钉 / flip 追加二次反向+边界回弹+passes 上界 / 提交帧槽侧对账 / M2 作用域收窄 / M7 段读数钉；4 files +286） | 同上两轮均 **45/372/0** |

提交顺序：`0e8e034`（控制器 docs）→ `02f0c12` → `f49a998`（主轮）→ **修复环** `b2e566c` → `9e396eb`；
两段突变轮次均发生在各自提交**之后**（先提交再突变：主轮 24 轮、修复环 10 轮，合计 34 轮归档）。

## 二、§3.2 核心技术难点：选型论证与「滑动布局成本不高于 U5」验证方法

**难点**：`weekPages` 内容是 movableContent lambda，只有被 invoke 才产生节点；「留着可用」= 必须有容器持续调用，而容器一旦参与每帧 measure/layout，20 页常驻会把每帧布局成本推高（违背本任务目的）；组装完即移除则内容 dispose，白做。

**探针实测（DockProbeTest，5 项全绿）**：

| 探针 | 实测读数 | 结论 |
|---|---|---|
| probe1 只组合不 measure（候选 a） | `m=0 b=1 p=2` | 子组合发生但子测量恒 0 → 子树从未测量时 LazyColumn 行/列头/格的子组合不发生，行级组合与首测退到「页首次入槽 = 松手当帧」→ **候选 (a) 覆盖不足，否决** |
| probe2 同约束触测 | `m=1 p=3` | 父策略 3 轮、子策略恒 1 次：Compose 约束缓存**跳过干净页**，常驻触测每轮成本 = O(页数) 纯检查 |
| probe3 脏子失效 | `dirty=3 clean=1 p=1` | 失效只付单页，干净兄弟与父策略不动 |
| probe4 只组合容器下的脏子 | `m=0 b=3 p=1` | 重组照常、不测量、无重排循环 → 候选 (a) 无稳定性问题，否决理由**纯属覆盖不足** |
| probe5 movableContent 迁移 | `m=1 → m2=2, b=1` | **迁移过的页同约束仍整页重测**（组合保活但布局全测）→ 若每轮触测所有停靠页，翻周提交帧会比 U5 多付一整页重测 |

**终版选型（组合 + 首测一次，此后不再调用 measure）**：
- 首帧入坞（Splash 期逐帧推进）测一次并放置到视口外；此后父策略无论轮转多少轮**不再对停靠页调用 `measure`**（含从槽离场迁入的页：槽已测过 → 标记跳过，位置保持视口外）；
- 结构约束：测量策略内**不写可观察状态**（过程事故：测量期写快照状态曾形成重组/重排循环，jstack 取证；改纯字段集合后四探针全绿）——进度上报走帧驱动协程；
- 停靠容器整体 `offset` 到视口左外侧 -1e6px（placement-only、O(1)），子树语义 `clearAndSetSemantics` 清零；`weekPages.retainAll` 并入停靠周 → 条目表总界 = `TermWeeksBudget + 4`（有界）。

**「滑动翻页每帧布局成本不高于 U5」验证方法**：
1. **结构证据**：`DockTrace.measureCalls` 在滑动与提交全程为 0（`WeekPreassembleTest.flip after preassembly` 断言 `measureCalls == 0L`）；组装完成度测试断言停靠侧恰测 17 次（20 周 − 三槽 3 周，每页恰测一次）。
2. **行为证据**：翻入已组装周 **零新建节点 / 零主体执行**（`FlipTrace` 的 PAGE_INSTANCE / PAGE_BODY 均为空；U5 现状 = 每翻一周新建 1 页，FlipTraceTest 基线不变）。
3. **体感与真机判据**（见第九节复测）：主观项「滑动无可感知顿挫」+ 真机目检停靠页无残影。

> **【修复环口径修正（评审 I-3，务必按此口径引用）】** 上述验收硬标准的成立范围 =
> **课表页持续挂载期间**（单次挂载内的慢滑、提交、边界回弹、连续反向均成立）；
> **挂载边界（切页签返回的重挂载帧）原先不在钉内**，已由修复环补齐证据链：
> ① 重挂载分帧推进钉（返回首帧停靠侧 measure ≤1、单帧增量 ≤1、500 帧内完成、终值 17/20）；
> ② 提交帧槽侧端到端对账（`SlotTrace` 恰 3 = 三槽各一次，`DockTrace` 同窗口 0）；
> ③ `passes` 上界断言（滑动全程 1..6，实测 3 = 3 次提交各一轮）；
> ④ 边界回弹 + 二次反向滑动后仍 `measureCalls==0`。
> 重挂载路径的机制与处置见 §十 顾虑 7、§十一 I-1。

## 三、Splash 与门的隔离证据（grep 对比）

- **遮罩位置**：`StartupSplash(prep = prep)` 是 MainActivity 根 Box 中 **MainScreen 之后**的最后组合节点（同 Box 后组合 = 后绘制在上，盖住登录门与课表）；遮罩只在 Initial pass 消费指针事件，**不写任何门状态**（`StartupWiringTest` 源码钉：遮罩接线点之后无 `dismissGate` / `state.open(` / `state.close(` / `loginGateShowing`）。
- **门五三处语句 main↔HEAD 逐字一致**（出现次数各 1，内容相同）：
  - `AppState(initialOverlay = initialOverlayFor(auth.session.value))`
  - `if (session == SessionState.LOGGED_OUT) state.open(Overlay.Login)`
  - `state.dismissGate()`
- **AppState.kt 整文件** `git diff main..HEAD` = **0 行**；`initialOverlayFor`/`dismissGate`/`loginGateShowing` 命中行 6 行 main↔HEAD 逐字相同。
- 以上 + `StartupWiringTest` 3 断言绿 = 门语义零动的双重证据。

## 四、学期周数常量与内存估算

- `TermWeeksBudget = 20`（`StartupPrep.kt` 硬编码字面量，KDoc 注明「条 6 学期字典落地后改为配置」）；`StartupPrepTest.week budget` 以 `assertEquals(20, TermWeeksBudget)` 字面量钉防静默放宽；窗口外周不计数、重复标记去重 → 已组装集合恒 ≤ 20。
- **内存估算（评审 M1：收敛为单值预算口径）**：20 页预算取 **13.95 MiB（14.63 MB，约 714 KB/页）**，
  **11.35 MiB（约 595 KB/页）作下界**——不再并列两个同权数字。两值均来自 `WeekPreassembleTest`
  打印的 `PREASSEMBLE heapDelta=14629864B perPage=731493B semanticsTotal=203`（13.95 轮，终值全量）
  与首作轮同读数（11.35 轮）；**差分测量成分**：`usedHeapBytes()` 为整堆差分
  （`totalMemory()-freeMemory()`，含测试栈分配、GC 收敛不确定）→ 轮间 ±23% 噪声（11.35↔13.95），
  故按「预算 13.95 + 下界 11.35」两档声明。语义节点总数 203（合并树仅三槽可见页）。
- 组装顺序 `assemblyOrder` 由近及远（当前周优先）：超时降级时**最有用的页先组装**。

## 五、超时与未登录兜底路径

- **2s 上限**：`StartupSplash` 中 `delay(SplashMaxDurationMillis /* 2_000 */)` → `prep.onDeadline()` → `TIMED_OUT` 收场进程序；已组装集合冻结（超时后 `markAssembled` 不再生效），剩余周降级为翻到时现场组合 = 现状，不劣化。守卫仅 WAITING/ASSEMBLING 生效 → 完成态不被改写（`deadline after finish is a no-op` 钉）。
- **未登录跳过**：`MainActivity` 把 session 三态折成 `prep.onSession(true/false/null)`；`false` → `SKIPPED` 即刻收场（含组装中途登出的防御分支）→ 快速进登录门，不停靠任何页。
- **本地无课表数据跳过**：复用既有 `observeAll().first()` 取首帧真值（区分 collectAsState 占位 initial），空表 → `SKIPPED`（组装空表无意义）。
- **session 未决（bootstrap 中）**：继续等待；等待期同样受 2s 上限兜底（`deadline while waiting` 钉）。两事件合取定案，任一先后到达均正确（`data before session` / `logged out arriving after data` 钉）。

## 六、突变记录表（先提交再突变：24 轮，34/34 新测试各至少一轮红）

流程：每轮改一处源码 → 跑 5 个新套件（`--tests` ×5）→ 记录该轮实测红集合 → `git checkout --` 还原。
**（评审 M6：突变日志归档）** 每轮原始输出（突变串 + 完整 gradle stdout + 解析出的红集合）已归档
`.superpowers/sdd/2026-09-29-01-upgrade-wave/mutations/`：`r01-M1.log` … `r34-F10.log` 共 **34 份** + `SUMMARY.md` 汇总。
其中原 24 轮为**复跑归档**（主轮原始 stdout 未落盘，按本表逐条在修复后的源码上重现）；
复跑结果：**24/24 全红，原表 59 条红 0 缺失**（逐条前缀对齐），多出的 8 条全部是修复环新增用例命中
（M1 +2 / M5 +3 / M8 +1 / M12 +1 / M20b +1，明细见 §十三）。修复环新钉 10 轮同样先提交后突变。
**全部 24 轮均无编译错误**（红 = 断言失败，非 `e:` 编译失败）；还原绿由「紧随的下一轮运行（同组测试转绿）」+「终值全量 45/367/0（全部转绿）」双证。

| # | 突变（临时改源 → 当轮实测红） | 实测红集合（类:测试） | 还原 → 绿 |
|---|---|---|---|
| 1 | `M1` `StartupPrep` 初相 `WAITING`→`ASSEMBLING` | Prep:unknown session keeps waiting: no premature skip or assembly; Prep:initial: splash shows while the session decision is still pe; Prep:logged in with an empty local table skips: assembling an emp; Prep:data before session: the decision waits for the session; Splash:display: the splash mask is on screen while the prep decides | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 2 | `M2` `decide()` 中 `loggedIn ?: return` → `?: false` | Prep:unknown session keeps waiting: no premature skip or assembly; Prep:data before session: the decision waits for the session | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 3 | `M3` `decide()` 未登录分支去掉 `SKIPPED` 落相 | Week:skipped prep assembles nothing and the pager still works; Prep:logged out arriving after data still skips; Prep:marks after skip are ignored: skipped means no assembly; Prep:logged out skips preassembly at once: gate is reached fast; Splash:input isolation: taps during the splash never reach the laye; Splash:skip: a logged out decision drops the mask without waiting f | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 4 | `M4` 空表定案 `SKIPPED`→`ASSEMBLING` | Prep:logged in with an empty local table skips: assembling an emp | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 5 | `M5` 集满判定 `>=`→`>`（永不清 FINISHED） | Week:preassembly: the whole term window composes while the splash; Week:flip after preassembly: entering an assembled week builds no; Prep:assembly completes: the whole term window is marked and the ; Prep:deadline after finish is a no-op: a completed assembly is no; Splash:deadline: completed work ends the mask before the cap | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 6 | `M6` `TermWeeksBudget` 20→21（字面量钉） | Prep:week budget: the semester window literal and the cap hold | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 7 | `M7` `onDeadline` 守卫仅剩 WAITING（组装期不超时） | Week:deadline freezes the partial set: remaining weeks compose on; Prep:deadline mid assembly: partial set freezes and the splash de | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 8 | `M8` `onDeadline` 落相 `TIMED_OUT`→`SKIPPED` | Week:deadline freezes the partial set: remaining weeks compose on; Prep:deadline mid assembly: partial set freezes and the splash de; Prep:deadline while waiting: splash hides without any assembly; Splash:deadline: at the two second cap the mask leaves even with no | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 9 | `M9` `onDeadline` 守卫→`if (true)`（终态可被改写） | Prep:deadline after finish is a no-op: a completed assembly is no | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 10 | `M10` `markAssembled` 去掉组装期守卫（跳过态仍可标记） | Prep:deadline mid assembly: partial set freezes and the splash de; Prep:marks after skip are ignored: skipped means no assembly | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 11 | `M11` `assemblyOrder` 升序→降序 | Week:deadline freezes the partial set: remaining weeks compose on; Prep:assembly order: nearest week first, whole window, no duplica | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 12 | `M12` `splashVisible` 去掉 `WAITING`（遮罩不覆盖等待期） | Prep:unknown session keeps waiting: no premature skip or assembly; Prep:initial: splash shows while the session decision is still pe; Splash:input isolation: taps during the splash never reach the laye; Splash:startup trace: the splash segment logs under the existing St; Splash:placeholder: the image lives behind a single replacement tag; Splash:deadline: at the two second cap the mask leaves even with no; Splash:display: the splash mask is on screen while the prep decides | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 13 | `M13` `StartupSplash` 上限 `delay` ×10 | Splash:startup trace: the splash segment logs under the existing St; Splash:deadline: at the two second cap the mask leaves even with no | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 14 | `M14` `splashVisible` 追加 `FINISHED`（完成后遮罩不收） | Prep:assembly completes: the whole term window is marked and the ; Splash:deadline: completed work ends the mask before the cap | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 15 | `M15` `splashVisible` 追加 `SKIPPED`（跳过不收场） | Prep:logged out arriving after data still skips; Prep:logged out skips preassembly at once: gate is reached fast; Prep:logged in with an empty local table skips: assembling an emp; Splash:input isolation: taps during the splash never reach the laye; Splash:skip: a logged out decision drops the mask without waiting f | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 16 | `M17` `PreassembleDock` 的 `prep` 参数改接强制就绪 prep（未接线≠U5 现状） | Week:null prep keeps the on demand path: one new page per flip li | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 17 | `MP1` 探针容器 false 分支改为测量子树 | Probe:p4: dirty child under compose-only dock recomposes without m; Probe:p1: compose without measure composes the child but never mea | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 18 | `MP2` 探针容器测量约束随轮次 50→51（干净页不再被跳过） | Probe:p2: same constraints remeasure skips the clean child | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 19 | `MP5` probe5 迁移分支不调用 `content()` | Probe:p5: migrated content re-measures once while composition surv | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 20 | `GW1` `MainActivity` `state.dismissGate()` → `state.dismissGate( )` | Wire:MainActivity: the three gate statements stay verbatim | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 21 | `GW2` `StartupSplash(prep = prep)` 之后追加 `state.open(Overlay.Login)` | Wire:MainActivity: the splash layers outside the gate after MainS | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 22 | `GW3` `AppState.initialOverlayFor` LOGGED_IN 分支 `null`→`Overlay.Login` | Wire:AppState: the gate semantics bodies stay verbatim | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 23 | `MP3` probe3 中「干净兄弟」改传同参（变脏） | Probe:p3: dirty child remeasured alone: clean sibling untouched | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |
| 24 | `M20b` `retainAll` 去掉停靠周保留行 | Week:week table window: retainAll keeps the assembled dock weeks ; Week:flip after preassembly: entering an assembled week builds no; Week:deadline freezes the partial set: remaining weeks compose on | `git checkout --` 还原；下一轮运行该组转绿 + 终值全量该测试绿 |

**覆盖核对（34/34，无遗漏）**：

- StartupPrepTest`initial - splash shows while the session decision is still pending` ← M1,M12
- StartupPrepTest`unknown session keeps waiting - no premature skip or assembly` ← M1,M2,M12
- StartupPrepTest`logged out skips preassembly at once - gate is reached fast` ← M3,M15
- StartupPrepTest`logged in with an empty local table skips - assembling an empty grid is pointless` ← M1,M4,M15
- StartupPrepTest`data before session - the decision waits for the session` ← M1,M2
- StartupPrepTest`logged out arriving after data still skips` ← M3,M15
- StartupPrepTest`assembly completes - the whole term window is marked and the splash ends undegraded` ← M5,M14
- StartupPrepTest`week budget - the semester window literal and the cap hold` ← M6
- StartupPrepTest`deadline mid assembly - partial set freezes and the splash degrades out` ← M7,M8,M10
- StartupPrepTest`deadline while waiting - splash hides without any assembly` ← M8
- StartupPrepTest`deadline after finish is a no-op - a completed assembly is not degraded` ← M5,M9
- StartupPrepTest`marks after skip are ignored - skipped means no assembly` ← M3,M10
- StartupPrepTest`assembly order - nearest week first, whole window, no duplicates` ← M11
- StartupSplashTest`display - the splash mask is on screen while the prep decides` ← M1,M12
- StartupSplashTest`placeholder - the image lives behind a single replacement tag` ← M12
- StartupSplashTest`deadline - at the two second cap the mask leaves even with nothing assembled` ← M8,M12,M13
- StartupSplashTest`deadline - completed work ends the mask before the cap` ← M5,M14
- StartupSplashTest`skip - a logged out decision drops the mask without waiting for the cap` ← M3,M15
- StartupSplashTest`input isolation - taps during the splash never reach the layer below` ← M3,M12,M15
- StartupSplashTest`startup trace - the splash segment logs under the existing StartupTrace tag` ← M12,M13
- WeekPreassembleTest`preassembly - the whole term window composes while the splash phase runs` ← M5
- WeekPreassembleTest`flip after preassembly - entering an assembled week builds nothing new` ← M5,M20b
- WeekPreassembleTest`null prep keeps the on demand path - one new page per flip like U5` ← M17
- WeekPreassembleTest`skipped prep assembles nothing and the pager still works` ← M3
- WeekPreassembleTest`deadline freezes the partial set - remaining weeks compose on demand` ← M7,M8,M11,M20b
- WeekPreassembleTest`week table window - retainAll keeps the assembled dock weeks bounded` ← M20b
- DockProbeTest`probe1 - compose without measure composes the child but never measures it` ← MP1
- DockProbeTest`probe2 - same constraints remeasure skips the clean child` ← MP2
- DockProbeTest`probe3 - dirty child remeasured alone - clean sibling untouched` ← MP3
- DockProbeTest`probe4 - dirty child under compose-only dock recomposes without measuring or looping` ← MP1
- DockProbeTest`probe5 - migrated content re-measures once while composition survives` ← MP5
- StartupWiringTest`MainActivity - the three gate statements stay verbatim` ← GW1
- StartupWiringTest`MainActivity - the splash layers outside the gate after MainScreen` ← GW2
- StartupWiringTest`AppState - the gate semantics bodies stay verbatim` ← GW3

## 七、门五 / 档 A 改前后证据（0 行或可解释）

`git diff --numstat main..HEAD`（提交后实测）：

```
27	0	android/app/src/main/java/com/schedulesync/app/MainActivity.kt
3	0	android/app/src/main/java/com/schedulesync/app/ui/MainScreen.kt
154	0	android/app/src/main/java/com/schedulesync/app/ui/schedule/PreassembleDock.kt
25	2	android/app/src/main/java/com/schedulesync/app/ui/schedule/SchedulePageImpl.kt
144	0	android/app/src/main/java/com/schedulesync/app/ui/splash/StartupPrep.kt
107	0	android/app/src/main/java/com/schedulesync/app/ui/splash/StartupSplash.kt
225	0	android/app/src/test/java/com/schedulesync/app/ui/schedule/DockProbeTest.kt
336	0	android/app/src/test/java/com/schedulesync/app/ui/schedule/WeekPreassembleTest.kt
202	0	android/app/src/test/java/com/schedulesync/app/ui/splash/StartupPrepTest.kt
196	0	android/app/src/test/java/com/schedulesync/app/ui/splash/StartupSplashTest.kt
92	0	android/app/src/test/java/com/schedulesync/app/ui/splash/StartupWiringTest.kt
6	0	docs/REQUIREMENTS.md        ← 控制器提交 0e8e034（非本轮）
```

- **门五**：`AppState.kt` **0 行**（未入 numstat）；`initialOverlayFor`/`dismissGate`/`loginGateShowing` 命中行 6 行逐字一致；MainActivity 三处门语句 main↔HEAD 各 1 次逐字一致（另含 LOGGED_OUT→Login）。MainActivity 的 27 行为**新增**（prep 接线 + 遮罩组合），三处语句未改。
- **档 A**：`design/Motion.kt` **0 行**（未入 numstat）；`axisDecision`/`pageRelease`/`dampedOffset*`/`PageCommit*`/`awaitEachGesture`/`PagePrecomposeWidthFraction` 命中行 —— MainScreen.kt 2 行、SchedulePageImpl.kt 32 行，main↔HEAD **逐字相同（差分行数 = 0）**。SchedulePageImpl 的 25/2 行为新增 dock 接线与 retainAll 窗口扩充，档 A 手势块未触碰。
- U3/U4/U5 成果：全量 45/367/0 中 FlipTraceTest / WeekPagerTest / PrecomposeLatchTest / WeekGrid* / WeekCourseCacheTest / SchedulePageGestureTest / VisibleInWeekTest / DragCalcTest 等既有套件全绿（0 fail）。

## 八、全量回归终值 + pristine

- 命令：`cd /d/code/schedule-sync/android && unset GRADLE_USER_HOME && ./gradlew :app:testDebugUnitTest --rerun-tasks --max-workers=2 --console=plain`
- 结果：`BUILD SUCCESSFUL in 43s`，33 actionable tasks **全部 executed**（非 UP-TO-DATE）
- XML 聚合（同轮读取 45 个 XML 头部 attributes 派生）：**suites=45 tests=367 skipped=0 failures=0 errors=0**；XML mtime 07:53:48（U6 主轮）
- **修复环终值（同命令，两提交后强制重跑）**：`BUILD SUCCESSFUL`，33 actionable tasks 全部 executed，
  XML 聚合 **suites=45 tests=372 skipped=0 failures=0 errors=0**，同批 mtime 09:57:59。
  过程注记：突变轮次后首跑曾因 Gradle 守护进程持有 `test-results/…/binary/output-events.bin` 句柄
  而在输出清理步失败（未执行测试、沿用旧 XML）→ `./gradlew --stop` 解锁后重跑即得上述终值。
- 警告归属：`w:` 共 3 条，均在 `ColorPickerTest.kt`(2) 与 `SyncEngineTest.kt`(1) —— 既有文件、不在本轮 diff。
- pristine：`git status --short` 空、`git stash list` 空、`git diff HEAD` 空；分支上为 `0e8e034`（控制器）+ `02f0c12` + `f49a998`（主轮）+ **`b2e566c` + `9e396eb`（修复环）** 共五个提交，未 push、未动 main；门五/档 A 复核（修复环后重跑）：`AppState.kt`/`Motion.kt` 对 main **0 行**，三处门语句与档 A 标识 main↔HEAD 逐行相同。

## 九、复测命令与判据

1. **全量回归**（判据）：上面的命令 → 从 XML 聚合得 **45 suites / 372 tests / 0 fail**（修复环终值；不得少于 45/367/0）；确认 XML mtime 为本轮、任务行无 UP-TO-DATE。
2. **门五 / 档 A 零动**：`git diff --numstat main..HEAD` → `AppState.kt`、`Motion.kt` 0 行；`git show main:...` vs `git show HEAD:...` 对 `initialOverlayFor|dismissGate|loginGateShowing` 与 `axisDecision|pageRelease|dampedOffset|PageCommit|awaitEachGesture|PagePrecomposeWidthFraction` 做 grep，差分行数须为 0。
3. **打点对比（条 1 后续读数）**：`adb logcat -s StartupTrace` → 应见 `splash end phase=… visible=…ms assembled=…/20 degraded=…` 与 `preassemble x/20 phase=… in …ms` 两段，tag 与命令不变（修复环：`splash end` 行新增 `degraded=` 字段；页签切回重挂载会各记一条 `preassemble 20/20`，只在确有推进时打印）。
4. **真机主观判据**：连续左右翻周两圈 → **滑动无可感知顿挫**（红线：任何一次滑动中出现可感知卡顿即本任务验收失败）。
5. **真机目检（停靠页无残影）**：翻周提交帧与快速折返时，**视口边缘/全屏不得出现任何停靠页残影或闪烁**（停靠页置于 -1e6px 视口外，依赖父级 `clipToBounds` 裁剪——此项为本报告顾虑 1 的复测项）。
6. **内存复测**：跑 `WeekPreassembleTest`（`preassembly - the whole term window…`）读 stdout `PREASSEMBLE heapDelta/perPage`，真机口径需另行在 ART 上取数。
7. **修复环新增真机判据（对应顾虑 7/8）**：① 课表 ↔ 空闲 ↔ 设置页签来回切 3 次 → **切回无卡顿**（本钉的自动化面 = 返回首帧 measure ≤1、分帧完成）；② 旋转 / 字号 / 系统深色切换后 → **开场遮罩不得重现**（直接进课表或门，无 1–2s 图片页）。

## 十、顾虑清单

1. **停靠页视口外放置依赖 `clipToBounds` 裁剪**（前一位遗留风险）：若真机上某层未裁剪，-1e6px 内容可能在翻周提交帧露出残影 → **列为真机复测项（判据见九.5）**。
2. **内存估算为 Robolectric JVM 口径**（20 页 ≈ 13.95 MiB，~714 KB/页，含 GC 噪声）；ART 上每页成本可能不同，真机需另行取数。
3. **学期周数 20 为硬编码**：条 6 学期字典落地后须改为配置（KDoc 已注明）；字面量被 `StartupPrepTest` 钉死，改动需同步改钉。
4. **组装为逐帧推进一格**（约 20+ 帧）：若真机单页组合耗时明显高于 Robolectric，可能在 2s 内组装不完 → 走 TIMED_OUT 降级（行为已兜底、不劣化），需读 `StartupTrace` 段读数确认真机完成度。
5. **debug 构建无 Baseline Profile**：体感与帧数据以真机 release+profile 为准；本报告的结构证据（measureCalls=0）不替代体感判据。
6. **占位图为程序绘制占位**（`SplashImage` 单点替换位 + `startup_splash_image` tag）：用户后期提供真图，替换只动该 composable，遮罩结构/时长/测试不动。
7. **【评审 I-1，已修】页签切回单帧全量重挂载**——**根因**：渐进驱动只在 `ASSEMBLING` 相位生效，且 `parked`/`measuredOnce` 都随 `SchedulePageImpl` 容器重建（`remember`），而 `prep.assembled` 跨切页签保留（=20）；切回时 phase 已 FINISHED、无渐进机制 → 返回帧 20 页同帧组合 + 17 页同轮整测（修复环 RED 实测首帧 measure=17），严格劣于 U5 同路径且位于最常用导航路径。**处置**：渐进的键从 phase 换成**挂载代**——`PreassembleDock` 内 `mounted` 快照态（remember 实例即挂载代，容器重建自动清零），双驱动每帧至多推进一格（组装段仅 ASSEMBLING、挂载段与相位解耦，FINISHED 只代表组装完成不代表挂载完成）。**证据**：`remount` 用例（返回首帧 measure ≤1、单帧增量 ≤1、500 帧内完成、终值 17/20 + 20 节点）+ 突变 F1/F2 红；真机复测见 §九.7①。残余风险：切回后约 22 帧内停靠侧逐帧 1 页（与 U5 单页同量级）。
8. **【评审 I-2，已修】Activity 重建重播开场遮罩**——**根因**：`remember { StartupPrep(...) }` 无跨重建键 + `AndroidManifest` 未声明 `configChanges` → 旋转/字号/系统深色切换必然重建 Activity → prep 回 `WAITING` → 遮罩重现 1–2s 并整学期重组装，偏离「刚进入 APP」时点（与本仓 R1「重建首帧免门」方向相反）。**处置**：仅首次进入放行遮罩——`savedInstanceState == null` → `freshStart` → `StartupPrep(maskEnabled = freshStart)`，开关只门住 `splashVisible`（状态机推进、完成度口径、门五语义逐项零动）；重建时照常重组与逐帧预组装但**不显遮罩**。**证据**：`recreated prep`（WAITING/ASSEMBLING/FINISHED/超时四相 splashVisible 恒 false + 首入对照）+ `recreation`（遮罩节点不在场、下层输入直达）+ 接线源码钉 `freshStart` + 突变 F3/F4 红；真机复测见 §九.7②。选型说明：未走「跳过组装」支路——保留重组装使重建后仍优于 U5，且遮罩开关与状态机解耦改动面最小。

## 十一、修复环处置：三条 Important（评审 `deleg_29a2ef47` → 控制器裁定）

### I-1 停靠容器重挂载（分帧推进）
- **改法**：`PreassembleDock.kt` 增 `mounted = remember { mutableStateOf<Set<LocalDate>>(emptySet()) }`（挂载代）；`parked = mounted - excludedWeeks`（原 `prep.assembled`）；驱动循环改双段——组装段（仅 ASSEMBLING）每帧标一周 + 挂载段（任何相位）每帧入坞一周，等待期仍在 `snapshotFlow` 挂起；段读数只在本轮确有推进时打印（避免页签切回空转刷屏）。
- **RED→GREEN 证据**：新钉在改源前实测 `返回首帧停靠侧至多测 1 页 … 实测=17`（正是评审预测的 17 页同轮整测）→ 改源后 45/372/0 全绿；突变 F1（parked 改回 assembled 一次成型）、F2（挂载一次全量）各红 1（`remount` 用例）。
- **文件**：`PreassembleDock.kt`（+46/−22 计入 b2e566c）；钉在 `WeekPreassembleTest.remount - the dock refills frame by frame after the container is rebuilt`。

### I-2 Activity 重建不重播遮罩
- **改法**：`StartupPrep` 增构造参数 `maskEnabled: Boolean = true`（KDoc 注明只管遮罩）；`splashVisible = maskEnabled && (WAITING || ASSEMBLING)`；`MainActivity` U6 块内 `val freshStart = savedInstanceState == null` → `remember { StartupPrep(termStartMonday, maskEnabled = freshStart) }`。**门五语义零动**：AppState.kt 对 main 0 行、三处门语句 main↔HEAD 逐字相同（§三/§七口径不变，修复环后复核一次）。
- **RED 证据**：钉先于 API 落地 → 编译期 RED（`No parameter with name 'maskEnabled'`）= 缺失 API 的正确 RED；改源后绿；突变 F3（去 maskEnabled 门）红 2、F4（freshStart 恒 true）红 1。
- **文件**：`StartupPrep.kt` / `MainActivity.kt`；钉在 `StartupPrepTest.recreated prep…`、`StartupSplashTest.recreation…`、`StartupWiringTest.MainActivity - the mask is gated by the fresh start flag`。

### I-3 硬标准证据链补齐（4 项子改法）
1. **边界回弹 + 二次反向**：`flip after preassembly` 同一用例追加 `slowSwipeRight ×2`（10/5→9/28→9/21，落学期首周撞界位）+ `boundarySwipeRight`（阻尼 + M9 归位不提交）→ 断言全程 3 次提交、零新建节点、**`DockTrace.measureCalls == 0`**、未合并树恒 20 / 合并树撞周后 2。
2. **passes 上界**：同用例断言 `DockTrace.passes in 1..6`——理由：每次停靠集失效至多一轮，3 次提交实测 3，上界 2×提交数（覆盖组合失效+布局失效两轮拆分），下界 1 钉计数点接线；突变 F6（去 `onPass`）红 1。
3. **提交帧槽侧端到端**：`SchedulePageImpl` 增 `SlotTrace`（FlipTrace 同款 O(1)）+ `SlotPage` 透传探针（三槽/预组合槽周页测量计数，约束/尺寸/放置逐项透传 → 三槽结构与手势层零动）；新用例 `commit frame - …` 断言提交帧 `SlotTrace==3`（三槽各一次 = U5 同款提交帧成本）+ 同窗口 `DockTrace==0`；突变 F7（去计数点）/F8（双计）各红 1。
4. **挂载帧用例**：与 I-1 合并，即 `remount` 用例（见 I-1）。
- **RED 证据**：`SlotTrace` 未实现期编译 RED（`Unresolved reference 'SlotTrace'`）→ 实现后 `SLOT_MEASURES=3` 与断言一致；口径修正见 §二「修复环口径修正」框。

## 十二、Minor 处置（M1/M2/M6/M7 完成；M3/M4/M5 评估后不做）

| # | 处置 | 证据 |
|---|---|---|
| M1 | **完成**：内存数字收敛为单值预算 **13.95 MiB（714 KB/页）+ 11.35 作下界**，注明整堆差分的测试栈分配/GC 收敛成分 → 轮间 ±23% 噪声 | §四 已改写 |
| M2 | **完成**：`StartupWiringTest` 三条否定断言作用域从「遮罩调用→文件尾（只剩右括号）」收窄到 **U6 接线块（「条 11 预处理」注释 → MainScreen 调用前）**，并保留尾串作次级防线；补块标记非空守卫 | 突变 F9（块内插 `state.dismissGate()`）红 1 |
| M6 | **完成**：34 轮突变原始输出归档 `mutations/rNN-<id>.log` + `SUMMARY.md`（原 24 轮复跑，24/24 红、原表 59 条 0 缺失；新钉 10 轮见 §十三） | 归档文件已落盘 |
| M7 | **完成**：`prep.degraded` 并入 `StartupTrace` 段读数（`splash end … degraded=`） | 钉 `StartupSplashTest startup trace …`；突变 F10 红 1 |
| M3 | **不做（评估）**：`remember(termStartMonday)` 改键会连带遮罩预算——prep 中途重建（改学期起始日）时若 `freshStart` 仍为 true 会把遮罩再放一次，必须再引入「一次性旗标」机制，改动面外扩到 MainActivity 记忆结构且需再配钉+突变；而窗口陈旧的后果**有界**（retainAll 恒 ≤20+4、新窗口周翻到时现场组合 = U5 不劣化）。建议与条 6 学期字典落地一并处理（列后续项） |
| M4 | **不做（评估）**：遮罩期间屏蔽下层无障碍语义，Compose 语义 API 只能清**自身子树**（`clearAndSetSemantics`），屏蔽兄弟需给 MainScreen 外包一层条件语义容器 → 改组合结构 + 新 a11y 钉 + 突变，成本高于收益（遮罩 ≤2s 瞬态、期间输入已被 Initial pass 拦截、合并树仅三槽可见面）。列为后续无障碍项 |
| M5 | **不做（评估）**：登录门入场动画属视觉改动，按批次 scope 纪律归其他批次（视觉面非条 11 需求），且动门呈现层需追加门语义回归；门五红线只要求语义零动，本任务不引入视觉面变更 |

## 十三、突变表增补（修复环 10 轮 + 原 24 轮复跑核对）

修复环 10 轮（先 `b2e566c`/`9e396eb` 提交、后突变；日志 `mutations/r25-F1.log` … `r34-F10.log`）：

| # | id | 突变（临时改源 → 当轮实测红） | 实测红集合 | 还原 → 绿 |
|---|---|---|---|---|
| 25 | F1 | I-1 `parked` 改回 `prep.assembled`（相位一次成型） | WeekPreassemble:`remount …` | `git checkout --`；终值全量 45/372/0 |
| 26 | F2 | I-1 挂载改一次全量（`mounted = 全部已组装`） | WeekPreassemble:`remount …` | 同上 |
| 27 | F3 | I-2 `splashVisible` 去掉 `maskEnabled` 门 | Prep:`recreated prep …`；Splash:`recreation …` | 同上 |
| 28 | F4 | I-2 `freshStart = savedInstanceState == null` → `true` | Wire:`MainActivity - the mask is gated …` | 同上 |
| 29 | F5 | I-3.1 去掉槽周入坞即标记（`measuredOnce.add(excluded)`） | WeekPreassemble:`flip after preassembly …`；`commit frame …` | 同上 |
| 30 | F6 | I-3.2 去掉 `DockTrace.onPass()` 计数点 | WeekPreassemble:`flip after preassembly …`（passes 下界） | 同上 |
| 31 | F7 | I-3.3 去掉 `SlotTrace.onMeasure()` | WeekPreassemble:`commit frame …` | 同上 |
| 32 | F8 | I-3.3 `SlotTrace.onMeasure()` 双计（上界） | WeekPreassemble:`commit frame …` | 同上 |
| 33 | F9 | M2 U6 接线块内插 `state.dismissGate()` | Wire:`MainActivity - the splash layers …` | 同上 |
| 34 | F10 | M7 去掉 ` degraded=${prep.degraded}` | Splash:`startup trace …` | 同上 |

**原 24 轮复跑核对（M6）**：逐条按 §六 突变表在修复后的源码上重现 → **24/24 全红**；
用「类缩写 + 测试名前缀」对齐后，原表 **59 条红 0 缺失**；复跑合计 67 条，多出的 8 条全部为修复环新增用例命中
（M1 +2 = `recreated prep`/`recreation`；M5 +3 = `commit frame`/`remount`/`recreated prep`；M8 +1 = `recreated prep`；
M12 +1 = `recreated prep`；M20b +1 = `commit frame`），无任何原表条目在现源下失红。
**覆盖核对（修复环 5 枚新测试 + 2 枚改写断言 → 10 枚新突变一一对应，无遗漏）**：
`remount` ← F1,F2；`recreated prep` ← F3；`recreation` ← F3；`freshStart 接线钉` ← F4；
`flip after preassembly`（回弹/反向/passes 上界）← F5,F6；`commit frame` ← F5,F7,F8；
`M2 作用域钉` ← F9；`startup trace degraded=` ← F10。
