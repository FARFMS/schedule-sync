# M-1 扩展授权（R2，三处防点，2026-10-13）

## 裁定：授权

控制器独立读 `SchedulePageImpl.kt:495-625` 核实 review-2 的 F1 后，**授权扩展 SchedulePageImpl.kt 手势循环的三处单点防护**。这是 M-1 单点授权（`m1-unfreeze-authorization-20261013.md`）的**直接延续**——同一意图、同族路径。

## 为什么授权（不是重划 R7 口径）

- review-1 判定 M-1 的原话是「松手可提交翻周 **+LIGHT 震动**」；上一轮授权只关了「继续 move」半边。
- 控制器实读确认：`release()` :514-516 在 `rel.direction != 0` 时 `haptics.fire(HapticLevel.LIGHT)` + `weekOffset += dir` + `FlipTrace.onCommit`（提交+震动）；而抬手分支 :582-588 与锁定转移 :598-604 **均无 `isConsumed` 检查**。
- M-1 已完成的单点在 `else` 块（:608-622），S1 序列（无 move 直接抬手）**走不到该分支**——所以不是「已修好」，是「半边」。
- 修复者披露的边界句方向正确但窄于实况；review-2 澄清「手势自非当前页起手」不可达，真实前提是 down 发生在课表当前时。**不接受静默降级为可接受边界**（既定原则：捕获流少见不能豁免明文契约）。

## 授权范围（精确，三处）

均在 `SchedulePageImpl.kt` 的 `awaitEachGesture` 循环内：

**① 抬手/失压分支（:582-588，`if (!change.pressed)` 块）**
在调用 `release(velocity.velocityX())` **之前**检测 `change.isConsumed`：
- true（宿主已对非当前页在 Initial 全量消费）→ 走与 M-1 同款「无提交归位」：取消 `settleJob`、按 M6 同参 `animate(rawPx, 0f, velocity.velocityX(), Motion.PageSettle)` 归 0、`break`；**不调用 `release()`、不 COMMIT、不震动**。
- false → 现行 `release()` 路径完全不变。

**② 锁定转移分支（:598-604，`SwipeAxis.HORIZONTAL` 块）**
在 `locked = true` / `rawPx = rawPx + totalDx` **之前**检测 `change.isConsumed`：
- true → 不锁定、不推进 `rawPx`；走同款无提交归位（或等价地归位后 `break`），不 COMMIT、不震动。
- false → 现行锁定逻辑完全不变。
- **顺序关键**：先检测宿主消费，再决定是否锁定；本层自己的 `change.consume()` 不得被误判为宿主消费（当前页 `isConsumed` 在检测点应为 false，正常横滑不受影响）。

**③ 中断路径（:578-581，`change == null` 块）**
现为 `if (locked) release(0f)`。同族防护：若 `locked` 且此前事件表明已被宿主收回（或该分支可观察到等价消费信号）→ 走无提交归位，不 `release(0f)`（`release(0f)` 在 shown>25% 时按位移判据仍可能提交）。
- 若静态分析确认 `change == null` 时无法观察消费状态、且该路径可达性显著低于 ①②，允许**如实说明并保持原状**——但必须在报告中给出具体推理，不得笼统跳过。

## 红线（不得突破）

1. **不改初始认领**（:556-566，保持「消费与否都认领」）。
2. **不改 `pointerInput(today, termStartMonday)` key**。
3. **不改正常提交路径**：当前页/未被消费的 `release()` 完整保留（含 LIGHT 震动、`weekOffset += dir`、FlipTrace 打点）。
4. **不改其它档 A**：WeekGrid/PreassembleDock/WeekCourseCache/FlipTrace/Motion/AppState/预算/阈值零改。
5. **不新增魔数、不改动画曲线**：归位一律复用 `Motion.PageSettle` 同参。
6. **不新增震动点**（约束 #3 原文）。
7. SchedulePageImpl 的**初始认领、正常提交、`release()` 函数本体**均不得改动——只加三处消费检测护栏。

## 验收

1. **探针补用例红→绿**（同 `MainScreenM1ProbeTest` 形态，可作为新行为钉纳入提交）：
   - `S1`：已锁定 + 位移过 25% → `state.go(Page.Free)` 切页 → **无任何 moveTo，直接 up** → 断言 0 COMMIT、无 LIGHT 震动。修复前必须判红（复现 `release()` 按位移判据提交）。
   - 保留既有两例：控制组仍 1 COMMIT（活性对照）、原实验组仍 0 COMMIT。
   - 可选：`S2`（切页后才锁定 + 直接抬手）→ 断言 0 COMMIT 且 `rawPx` 已归位。
2. **全量测试保持全绿**（当前 48 套件/403 项基线；新增用例相应增加，XML 独立聚合可复算）。
3. **冻结核对**：除 SchedulePageImpl 授权三处外，冻结文件 blob 不变；工作树除既有 `android/.kotlin/` 外干净。
4. **F2 随轮同步**：`MainScreen.kt:324-325` KDoc 仍写「横滑循环不看 isConsumed（M-1…另行处置）」，M-1 已落地 → 更新为与实际一致的表述。
5. **F3/F4 随轮修正**：R1 报告补 MUT-2/MUT-5 运行口径说明（内存崩溃中止、覆盖已完成子集）与全量 XML 时间戳表述（以 inventory/内部 ts 为准）。
6. **F5 可选**：`DetailScrim(` 锚唯一性加固；若实现成本低则做，否则说明理由。

## 流程

1. 独立实现者按本授权执行（三处 + 探针用例 + F2/F3/F4）。
2. 探针红→绿、全量全绿、提交（message 带 F1/M-1 扩展标识）。
3. 控制器独立复核 diff、探针 XML、冻结 blob。
4. 派 review-3 scoped 复审（范围：R1 全部 + 本轮 R2）。
5. 通过后进入构建/真机阶段。

授权生效：2026-10-13 13:55（控制器签署，接 `m1-unfreeze-authorization-20261013.md`）
