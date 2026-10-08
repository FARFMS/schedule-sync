# 任务 U7 简报 — 翻页位移改渲染层变换（方案 A：`offset` → `graphicsLayer`）

- **派单人**：SDD 控制器
- **授权状态**：**用户已批准**（2026-10-03，原话「批准方案a，你可以开始做了」）——属**既有设计约定的例外裁定**，判定与风险见 `docs/控制器工作手记.md` §二·补
- **工作分支**：从 `main`（`0831487`）新开 `upgrade/batch-a7`；只在本分支提交，不 push、不碰 main、不动 stash、不派子代理、不碰 docs/
- **当前基线**：**45 suites / 372 tests / 0 fail**（不得低于）

---

## 一、为什么做（真机 trace 定位，10-03 手机端录制）

翻页帧（114.6ms 实例）构成：

| 成本 | 耗时 | 占比 | 判读 |
| --- | --- | --- | --- |
| **无子 slice 的布局遍历** | **42.6ms** | **90%** | **本任务靶子** |
| 文本测量 | 4.1ms（181 次） | 缓存命中 | 已解决 |
| 重组 | 0.3ms | — | 已解决 |
| 帧调度延迟 | ~40ms | — | 布局挤占下一帧所致 |

**根因**：三槽位移用 `Modifier.offset {}`（布局阶段位移）→ **每帧重跑 layout pass**，即使三页尺寸根本没变。U5 减节点把型B 从 73ms 降到 47ms，但**靠修剪到不了 16.7ms 帧预算**。

**方案**：改为 `Modifier.graphicsLayer { translationX = ... }`（渲染层平移）→ **跳过 layout pass**；`dampedOffset` 换算与所有手势判定**完全不变**；内容仍每帧实时绘制（**不是截图、不是冻结**）。GPU 现用 1.4ms，有余量吃层合成。

## 二、必须做的改动

### 2.1 改动范围（**4 处必须全改，漏一处收益归零**）
`SchedulePageImpl.kt` 中**全部随 `rawPx` 动态变化的 `offset`**：
- 行 **626** 早页槽、**635** 当页槽、**644** 晚页槽、**659** U4 预组合槽

改法：`Modifier.fillMaxSize().offset { IntOffset(...) }` → `Modifier.fillMaxSize().graphicsLayer { translationX = ...(px) }`（`dampedOffset(...)` 调用原样保留，返回值由 `IntOffset` 改为 px 浮点位移）。
- **静态 offset 不动**：停靠容器 `-1e6px`（固定值，不触发每帧 invalidate）。
- **注释同步**：`SchedulePageImpl.kt:458-461` 的「只走布局，不触发子层重组」必须改写为新机制的准确描述（原约定已被例外裁定取代），并在注释里注明「2026-10-03 用户批准的方案 A」。

### 2.2 必须验证的三项风险（每一项都要有钉或明确的验证方法）
1. **命中测试**：课表格子点进详情/长按拖拽落点/拖拽 commit 的节次计算——**位移后命中区域必须跟随内容**（graphicsLayer 的变换应作用于 hit test，但**必须实测证明**）；页内纵向滚动命中不受影响。
2. **裁剪**：翻页时邻页**不得露边/不得互相穿帮**（外层 `clipToBounds` 行442 在 layout 阶段裁剪，graphicsLayer 平移后的裁剪顺序要验证）；几何钉（三页无重叠无缝隙、`offset` 只走布局的既有断言）须同步等价改写。
3. **停靠 17 页**：`PreassembleDock` 依赖 clipToBounds 裁剪 + 命中出局保证不参与绘制/触摸——渲染路径变更后**必须复验**（停靠页仍不得出现在画面、不得接收触摸、`DockTrace.measureCalls==0` 与 `SlotTrace` 钉全绿）。

### 2.3 新增可测钉（你设计，至少覆盖）
- **位移等价钉**：同一 `rawPx` 下，改前 `offset` 的布局坐标 与 改后 `graphicsLayer` 的 `translationX` **最终屏幕位置逐像素等价**（可写成纯函数级对拍：`(shown).roundToInt()` vs `translationX`）。
- **命中等价钉**：位移非零时点击某一坐标，命中的仍是同一格子（Robolectric 可做语义节点位置断言）。
- **布局跳过钉**：想办法证明「翻页帧不因位移而重新 layout」——可用 `onGloballyPositioned` 计数、或帧内布局回调计数点（与 `SlotTrace`/`DockTrace` 同款 O(1) 计数），**做不到就明确写清做不到的原因与替代验证**（真机 trace 由控制器跑）。

## 三、红线（违者返工）

1. **档 A 手势结构零动**：`axisDecision`/`pageRelease`/`dampedOffset`/`dampedOffsetForTarget`/`FlingVelocity` 纯函数块、`PageCommit*`/`PagePrecomposeWidthFraction` 等常量、`awaitEachGesture` 监听循环、`Motion.kt` —— **逐字节不动**（本任务只改位移的**作用阶段**，不改任何换算与判定）。
2. **门五语义零动**：`AppState.kt`/`LoginOverlay.kt` 0 行、MainActivity 三处门语句逐字。
3. **U3/U4/U5/U6 成果全保绿**：`release()` 提交语义与 `FlipTrace.onCommit`、`haptics.fire` 位置次数、滚动跟周、`retainAll` 有界、`WeekCourseCache`、`PrecomposeLatch`、`WeekGrid` 语义预算钉、`StartupPrep`/`StartupSplash`/`PreassembleDock` 全部不回退。
4. **中性工程措辞**；**先提交再突变**，每断言配突变红 + 还原绿。
5. 测试不得低于 **45 suites / 372 tests / 0 fail**，新钉配新突变。
6. 构建 `unset GRADLE_USER_HOME && ./gradlew ... --max-workers=2`；后台任务不传 notify 参数，用 `process_manage(action='wait')` 等待。

## 四、交付（`.superpowers/sdd/2026-09-29-01-upgrade-wave/task-U7-report.md`）

Status + commit 列表（各注实测 suites/tests/fail）；4 处改动逐一列出与位移等价论证；**三项风险的验证证据**（命中/裁剪/停靠，含测试名与结果）；布局跳过钉的实现或做不到的原因；档A/门五 diff 证据（0 行）；突变记录表；全量回归终值 + pristine；真机复测命令与判据；顾虑清单。

**真机判据（控制器跑，你写进报告即可）**：翻页期 `gfxinfo` 近 120 帧 >100ms ≤1、99 分位 ≤50ms；Perfetto 中翻页帧 `AndroidOwner:measureAndLayout` 应**大幅下降或消失**（基线 47ms、其中布局遍历 42.6ms）；主观项「滑动过程无可感知顿挫」。
