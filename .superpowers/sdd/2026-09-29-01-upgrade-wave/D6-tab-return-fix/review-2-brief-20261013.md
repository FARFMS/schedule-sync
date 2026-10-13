# D6页签保活 R1 scoped复审合同（review-2，2026-10-13）

## 0. 角色与产出

你是**独立scoped复审者**（非实现者、非控制器）。用中文、中性工程措辞。

- **不修改**任何生产/测试/配置/文档；不 Git 写；不 ADB；不构建 App；不派子代理；不改模型。
- 允许：读仓库、读 git 历史、在 scratch 写分析脚本、跑**离线** Kotlin/Python 静态分析。禁止跑会改动工作树或 Gradle 产物的命令。
- 产出：`review-2-report-20261013.md`（同目录），必须给 **Spec Compliance** 与 **Task quality** 两裁定。

## 1. 审阅范围与入口

- 项目 `D:/code/schedule-sync`，分支 `fix/d6-tab-keepalive`。
- **完整待审范围**：`f5a41ac35a4726ce7389d7a9e98015363d623a4c..9676c116d69ad0f26697ae041efc8647327a5a49`。
- 审阅包：同目录 `review-2-package.diff`（5生产/测试文件完整 diff，53,553字节，SHA256 见 `review-2-pointer.json`）、`review-2-commits.txt`、`review-2-commit-stats.txt`。
- 5 文件 base/head blob 在 `review-2-pointer.json`；冻结 5 文件（WeekGrid/PreassembleDock/WeekCourseCache/FlipTrace/Motion）base==head 已由控制器核过，你**独立复核**。

### 必读材料（按序）

1. `review-1-controller-rulings-20261013.md` —— 控制器 R5–R9 裁定，**绑定**（其中 R5 已纠正原 review-1 的框架错误，不要重犯）。
2. `review-1-20261013.md` + `review-1-evidence-20261013.md` —— 上一轮独立评审（Needs fixes 的来源）。
3. `fix-R1-report-20261013.md` —— 修复者报告（含 §一 I-2/I-1/N-* 各节 + §M-1 完成节，共 222 行）。
4. `m1-unfreeze-authorization-20261013.md` —— 控制器对 SchedulePageImpl 单点解冻的授权（精确范围与红线）。
5. `fix-R1-brief-20261013.md` —— 原修复合同（验收与红线）。

### 证据目录

- `fix-R1-evidence/20261013T112803+0800-r1/`（I-2/I-1/N-* 的 RED/GREEN/突变 ×7）
- `fix-R1-evidence/20261013T125122+0800-r1-m1/`（M-1 红绿 XML、全量 50 XML、冻结核对、diff）
- 控制器反例/字节码审计：`controller-review-audit-20261013/`

## 2. 复审重点（逐条给结论，不要泛泛而谈）

### A. I-2 过渡期当前页命中（R6）

修复者方案：`keepalivePageLayer` helper（MainScreen.kt）—— 当前页 zIndex 0 / 非当前页 -1、非当前页 `focusProperties{canFocus=active}`、非当前页在 Initial 消费捕获流、free/settings 内容门控 `alpha>0 || active`。

- 验证：这确实让**新触摸归当前页**（不是把点击变 no-op）？突变 MUT-1（zIndex 拉平）是否真的只红"新触摸"断言、"旧控件不被触发"仍绿（两个机制分工）？
- **关键红线**：页层 zIndex 必须 ≤ 0，不得越过 DetailScrim/overlay。MUT-6（抬正 z）的红是否真实对应越过浮层的后果？
- 是否破坏保活身份（不得 key(state.page)/移动组合槽）？MUT-7（key 重建）判红形态是否有效？

### B. I-1 分通道（R5）

- **不要**重复 review-1 的错误：控制器已用真实 ui1.11.0 AAR 反汇编证明 `SemanticsOwnerKt.isHidden` 先调 `isTransparent`（alpha≤0 递归）。完整结果 `controller-review-audit-20261013/result.json`。
- 复核修复者"分通道"结论：稳态 a11y 由框架保护（谓词钉真实？还是节点存在性？）、键盘/已焦点路径已修（focusProperties 门 + RED→GREEN 证据）、非零 alpha 淡出期指针已修（归 I-2）。
- 修复者声明"淡出期 a11y 暴露为已描述边界，不加额外语义结构"——按 R5"不加无必要结构"，这个判断成立吗？若你认为仍有可正常操作通道触发旧页动作，给出具体反例。

### C. M-1 授权单点（重点）

修复（SchedulePageImpl.kt:609-622，+14 行单 hunk）：锁定分支在 `rawPx += dx` 前检测 `change.isConsumed` → 取消 settleJob → `animate(rawPx, 0f, velocity.velocityX(), Motion.PageSettle)` 归 0 → break；不 release/不 COMMIT/不震动。

- **验收（授权 §验收补充）**：探针红→绿（控制组仍 1 COMMIT、实验组 0 COMMIT）——核 XML `red-m1-xml/`（2/1failed）、`green-m1-xml/`（2/0failed），**独立复算**数字，不只信报告。
- **红线核对**：初始认领 :556-566、`pointerInput(today, termStartMonday)` key、正常提交路径 :582-587、其它档 A 文件 —— diff 是否零改？冻结 blob 是否 base==head？
- **归位视觉（授权明确留给你）**：`animate(rawPx, 0f, velocity.velocityX(), Motion.PageSettle)` 归位与正常 M6 `release()` 回弹是否同参、有无明显视觉差异风险（读 Motion.PageSettle 定义与 release 实现对比）。
- **修复者披露的相邻边界**（报告 §M-1 边界）：「手势自非当前页起手、首个移动事件即锁定、无后续移动事件直接抬手」为**相邻通道，维持原状**。请你裁定：这个通道真实存在吗？严重性（是否违反 R7"隐藏期不得提交/震动"）？若真实且违反，是 Important 还是可接受边界？给出具体事件序列推理。

### D. N-1..N-5 守卫强度（R8）

对上轮 review-1 发现的 4 个守卫弱点，逐个验证修复者是否**真的**补强（不是换个锚继续弱）：

- N-1：M10 双锚切段 —— 单删起点/终点锚是否判红？fixture 覆盖是否真实？MUT-4（改终点锚）红是否指向目标断言？
- N-2：M2 按页消费（`consumesScreenFade` 识别器，先剥注释）—— 换任一页 spec 是否判红？MUT-3 红消息是否指向被改页？
- N-3：层序真实调用位 + "z 实参不得正数" —— 把页层移到 scrim 后（MUT-5）是否源钉+运行钉双红？z 抬正（MUT-6）红是否真实？
- N-5：FlipTrace 身份钉 —— 是否**先证初始非零、窗口未环形覆盖、再 reset**？MUT-7（key 重建）判红是否有效？这条钉能否抓住"保活身份破坏"的主要方向？
- N-4：KDoc 措辞是否与实际一致（仅课表常驻、不笼统保证 fade 点击）？

### E. 测试与构建证据真实性

- 全量 **48 suites / 403 tests / 0 failed / 0 error / 0 skipped**：独立复算 `fix-R1-evidence/20261013T125122+0800-r1-m1/m1-full-xml/` 的 XML 聚合，核 mtime/SHA、确认非旧文件复用。
- 种子 RED（修复前 12 项中 7 红）→ GREEN 的 XML 是否真实存在且数字对得上？
- 修复者披露的**命令偏差**（原合同单发 `--rerun-tasks` 内存不够 → 改强制编译+分开跑全量+assemble）：这是否影响全量测试的真实性（是否可能 UP-TO-DATE 假绿）？核 XML mtime 与任务输入变化。
- 修复者披露的**环境处置**（清理 Gradle daemon 疑波及并行会话）：是否构成本轮质量风险？
- 探针 `MainScreenM1ProbeTest` 是否**未提交**（合同要求）？

### F. 冻结面与整体 diff

- 生产 diff 只应含 MainScreen.kt + SchedulePageImpl.kt（单授权 hunk）；测试 diff 含 MotionTest/CourseDetailSheetTest/MainScreenKeepaliveTest。
- `git diff f5a41ac..HEAD --name-only` 中不得出现任何冻结文件（WeekGrid/PreassembleDock/WeekCourseCache/FlipTrace/Motion/AppState/servers/冻结交接）。
- 4 个生产提交的 scope 是否与各自标题相符？有无越界改动藏在里面？

## 3. 裁定标准

- **Spec Compliance**：修复是否满足 R5–R9 裁定 + fix-R1 合同 + M-1 授权的全部明文要求？任一 Important 缺口 → ⚠️ 或 ❌。
- **Task quality**：代码质量、测试是否非空洞（突变真的打在承重断言上）、证据是否可复算、披露是否诚实。
- 给出 **Approved / Needs fixes** 明确结论；若 Needs fixes，列具体 file:line + 为什么合同要求没满足。
- 不要把"报告说全绿"当全绿——**你必须自己复算关键数字**。
- 不要重犯 review-1 的框架错误（alpha 不参与无障碍隐藏 —— 已被字节码反证）。

## 4. 交卷

写 `review-2-report-20261013.md`，最后回复仅：两裁定 + 报告绝对路径 + 最重要的 1-3 条发现。控制器会读你的报告并决定下一步（通过→构建/安装；需修复→派 R2）。
