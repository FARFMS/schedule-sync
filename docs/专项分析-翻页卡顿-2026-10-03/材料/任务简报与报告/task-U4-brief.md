# 任务 U4 简报 — 条3 翻周卡顿二期：新邻页组合提前（松手帧减负）

- **派单人**：SDD 控制器
- **需求权威**：`docs/REQUIREMENTS.md §10.1 条3`（含两段追加）+ `§10.2 条3`
- **真机证据（必读）**：`docs/测试/真实测试文档.md` 「2026-09-30 条3 修复包真机帧复测」段
- **工作分支**：从 `main`（`1c4fd73`）新开 `upgrade/batch-a4`；只在本分支提交，不 push、不碰 main、不动 stash、不派子代理

---

## 一、当前状态（U3 成果已合入 main `eda0a7b`，须保持）

U3 已完成并真机复测：movableContent 周内容表使翻周**仅新邻页 1 页从零组合**（FlipTrace 14 次翻周全部 `commit`×1 + `page instance`×1 + `page body`×1），长帧 10→3、250ms 级 10→0、95 分位 350→16.9ms。**但仍未达丝滑。**

## 二、本轮实测数据（真机小米13，翻页 14 次，你必须以此为基线）

| 指标 | U3 后实测 | 本轮目标 |
| --- | --- | --- |
| 近 120 帧 >100ms 长帧 | **3 帧**（249 / 208 / 104ms） | **≤1 帧** |
| 95 分位 | 16.9ms（但 99 分位 207ms） | **≤20ms 且 99 分位 ≤50ms** |
| A 段 `Vsync→HandleInput`（长帧均值） | 110ms | 显著下降 |
| D 段 `DrawStart→SyncQueued`（长帧均值） | 59ms | 显著下降 |
| `page instance → page body` | **25~61ms（均值 ~37ms）** | 该成本**不得落在松手当帧** |

**已确认的根因（H1）**：新邻页从零组合 37ms 是 16.7ms 帧预算的 2~4 倍，压在松手当帧 → 掉 1~3 帧；A 段 110ms 是该任务溢出后挤压下一帧启动。
**已排除（H2）**：`commit → page instance` 仅 5~7ms，**振动调用不是成因**，`haptics.fire` 一行都不要动。

## 三、必须完成的事

### 3.1 主修：把新邻页组合挪出松手帧
推荐方向（你可论证等价或更优方案，须给理由与代价）：
- **预组合**：滑动位移越过预触发点（建议取提交阈值 25% 的一半或可调常量，写 KDoc 说明取值理由）时，提前组合即将翻入的邻页——把 37ms 分摊到滑动过程的多帧里（滑动帧实测仅 6ms，余量充足）；若位移未达提交阈值而回弹，已预组合的页可留在 `weekPages` 表内（表本就有 `retainAll` 三周窗口约束，不得突破）。
- **备选**：占位槽（远页延迟至归位结束组合，代价=归位期远页空白）——若你选此项，必须说明空白可见性与体验权衡，交控制器裁定。

### 3.2 必须保住（U3/U2/A 批成果，逐条保绿）
- **档 A 手势结构逐字节零动**：`axisDecision`/`pageRelease`/`dampedOffset`/`dampedOffsetForTarget`/`FlingVelocity` 纯函数块、`PageCommit*`/`AxialLockThresholdDp`/`PageEdgeResistanceFraction`/`VelocityWindowMillis` 常量、`awaitEachGesture` 监听循环（main 上 62 行）、`Motion.kt`。
- **门五语义零动**：`AppState.kt`/`LoginOverlay.kt` 0 行。
- **松手当帧提交周数据与标签 + 位移补偿**（A 批成果）：提交时序钉、补偿往返钉、手势源码钉全部保绿——**预组合只允许增加「提前准备」，不得改变松手时的提交语义**。
- **`haptics.fire(HapticLevel.LIGHT)` 位置与次数不动**（§2.5 震动点约束）。
- **页内滚动跟周走**、周内容表 `retainAll` 三周窗口、`WeekCourseCache` 硬上限 5 / LRU / 引用失效（陈旧课表红线）全部保持。
- FlipTrace 打点保留（本轮仍需它对比），`commit → page body` 的新分布要能在报告中给出。

### 3.3 捎带修（评审 `deleg_8b141c99` 的 3 个 Minor，均小改动）
1. `FlipTraceTest.kt:172-184`：补 `assertEquals(64, FlipTrace.MaxRecords)` 字面量断言，注入次数改为与常量无关的数值（如 88）。
2. `FlipTraceTest.kt:82-97`：补 `assertEquals(1, instances.size)` 类断言，或改名使其与断言相符。
3. `WeekCourseCache.kt:56` `warm` 的 KDoc「返回实际入表的周数」与实现不符（命中也计数）→ 改 KDoc 措辞。

## 四、硬约束（违者返工）

1. **中性工程措辞**（视觉/布局/手势/数值/测试类词汇）。
2. **先提交再突变**，每断言配突变红 + 还原绿。
3. 测试基线：开工实测应为 **38 suites / 318 tests / 0 fail**，交卷不得低于此数，新能力配新钉。
4. 构建 `unset GRADLE_USER_HOME && ./gradlew ... --max-workers=2`；后台任务不传 notify 参数，用 `process_manage(action='wait')` 等待。
5. **不得要求真机操作**——真机复测由控制器与用户完成；报告里给出 `FlipTrace`/`gfxinfo` 复测命令与判据。

## 五、交付格式（`.superpowers/sdd/2026-09-29-01-upgrade-wave/task-U4-report.md`）

Status + commit 列表（每条注明实测 suites/tests/fail）；方案选择理由与代价；§3.2 逐条保绿自查；§3.3 三项捎带修的证据；突变记录表；档A/门五 diff 证据（须 0 行）；全量回归终值 + pristine 证明；**预组合触发点的选择理由与滑动期成本估算**；复测命令与判据；顾虑清单。
