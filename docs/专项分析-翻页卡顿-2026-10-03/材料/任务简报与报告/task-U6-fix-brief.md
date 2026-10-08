# 任务 U6-fix 简报 — 开场动画与预组装的修复环（评审 Needs fixes）

- **派单人**：SDD 控制器（修复环，基于独立评审 `deleg_29a2ef47` 的评审单）
- **分支**：继续在 `upgrade/batch-a6`（HEAD=`f49a998`）提交；不 push、不碰 main、不动 stash、不派子代理
- **当前基线**：**45 suites / 367 tests / 0 fail**（不得低于）
- **评审单全文**：评审者已逐条给出 file:line 与改法，本简报是控制器裁定后的执行清单

---

## 一、必须修（评审 Important 3 条，逐条照做）

### I-1 停靠容器重挂载：切页签返回时单帧 20 页重组 + 17 页整测
- **评审证据**：`PreassembleDock.kt:69`（`parked = prep.assembled` 一次成型）+ `:74-90`（驱动仅 `ASSEMBLING` 渐进，`:76` 遇终态立即 return）+ `:67`（`measuredOnce = remember{}` 随容器重建）；`MainScreen.kt:146-191`（AnimatedContent 非当前页签 dispose）。
- **现象**：切到空闲/设置页签再切回 → `SchedulePageImpl` 整树销毁重建，而 `prep.assembled` 仍=20 → **返回帧内 20 页同帧组合、17 页同一轮全部 measure**（每个页的 LazyColumn 子组合随之发生），phase 已 FINISHED 无渐进机制 → 预计数百 ms 停顿，**严格劣于 U5 同路径**（U5 只组合 3 槽页），位于最常用导航路径。
- **改法（评审建议，你可论证等价方案）**：把「逐帧渐进」的键从 phase 改为**挂载代**——prep 内另维护快照态 `mounted` 集，停靠容器每次挂载后按帧把 `parked → mounted` 推进（FINISHED 只代表组装完成、不代表挂载完成）；或把 `measuredOnce`/已组合节点生命周期提到 `SchedulePageImpl` 之外。
- **补钉**：新增「切页签返回」用例，断言**挂载帧的 measure 上限与分帧推进**（不得单帧全量）。

### I-2 Activity 重建会重播开场遮罩 1–2s
- **评审证据**：`MainActivity.kt:202` `remember { StartupPrep(...) }` **无跨重建键**；`AndroidManifest.xml:11-19` 未声明 `configChanges` → 旋转/字号/系统深色必然重建 → prep 回 WAITING → 遮罩重现并整学期重组装；本仓 R1 正是为「重建首帧门闪现」修过，方向相反。
- **改法**：**仅首次进入时显示遮罩**（`savedInstanceState == null` 传入 freshStart，或进程级首入标志）；重建时 prep 直接逐帧重组**但不显示遮罩**，或干脆跳过组装（= U5 现状，不劣化）。**不得改门五语义**。
- **补钉**：「重建后 `splashVisible=false`」用例。

### I-3 验收硬标准的证据链不完整（口径过宽）
- **评审证据**：`WeekPreassembleTest.kt:186-210` 只有「reset → 一次前向慢滑 → `measureCalls==0`」一条；`DockTrace.passes` **全库无断言**；回弹/边界阻尼/连续快滑无用例；提交帧「槽侧迁移重测恰一次」只有 probe5 合成实验、无端到端；重挂载帧完全在钉外。
- **改法**：
  1. 同一用例追加**边界回弹 + 二次反向滑动**后仍断 `measureCalls==0`；
  2. 为 `passes` 增加**上界断言**（滑动全程 ≤K，K 你定并写理由）；
  3. 为**提交帧**增加槽侧测量计数（与 `FlipTrace` 同款 O(1) 计数点）+ 端到端断言；
  4. 与 I-1 合并补**挂载帧**用例；
  5. **报告结论改口径**：「验收硬标准在**课表页持续挂载期间**成立 + 重挂载路径见 I-1」。

## 二、顺带修（评审指定的 Minor，成本低）

- **M1 内存数字收敛**：报告两处 11.35 / 13.95 MiB 并存 → **收敛为单值预算口径 13.95 MiB（714KB/页）为准、11.35 作下界**，并注明差分测量成分（`usedHeapBytes()` 整堆差分含测试栈分配、GC 收敛不确定 → 轮间 ±23% 噪声）。
- **M2 `StartupWiringTest.kt:53-64` 断言作用域过宽**：尾串基本只有右括号 → 三条否定断言近乎恒真 → 断言范围改为 U6 新增块（从「条 11 预处理」注释到 MainScreen 调用前），或对 `git diff main..HEAD` 新增行做白名单断言。
- **M6 突变红集合原始日志归档**：24 轮每轮输出归档到 `.superpowers/sdd/2026-09-29-01-upgrade-wave/mutations/`。
- **M7 `prep.degraded` 主源无消费点**：并入 `StartupTrace` 段读数（如显式带 `degraded=`），或标注测试专用。

（M3 `remember(termStartMonday)`、M4 遮罩无障碍语义、M5 登录门入场动画——你评估成本后决定是否一并做，做与不做都在报告说明理由。）

## 三、报告必须补的两条顾虑（评审裁定 19）
1. 页签切回单帧全量重挂载（I-1 的根因与你的处置）；
2. Activity 重建重播遮罩（I-2 的根因与你的处置）。

## 四、红线（全部继续有效）

1. **门五语义零动**（`initialOverlayFor`/`dismissGate`/`loginGateShowing`/MainActivity 三处语句）；**档 A 手势结构零动**；U3/U4/U5 成果全保绿。
2. **中性工程措辞**；**先提交再突变**，每断言配突变红 + 还原绿。
3. 测试不得低于 **45 suites / 367 tests / 0 fail**，新钉配新突变。
4. 构建 `unset GRADLE_USER_HOME && ./gradlew ... --max-workers=2`；后台任务不传 notify 参数，用 `process_manage(action='wait')` 等待。
5. **不得动 docs/**（需求与测试文档由控制器管）。

## 五、交付

1. 修复 commit（分组合理，注明实测 suites/tests/fail）；
2. **更新交卷报告** `task-U6-report.md`：I-1/I-2/I-3 的处置与证据、M1/M2/M6/M7 完成情况、两条新顾虑、硬标准结论口径修正、突变表增补；
3. 最终回复 ≤15 行：commit 列表（各注实测值）、三条 Important 的处置一句话、全量回归终值、报告路径。
