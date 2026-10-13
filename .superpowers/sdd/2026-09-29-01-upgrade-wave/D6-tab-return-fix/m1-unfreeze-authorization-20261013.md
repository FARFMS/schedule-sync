# M-1解冻授权（2026-10-13）

## 裁定：授权

控制器审查R1报告§一.M-1、探针实证（`m1-probe/`）及SchedulePageImpl.kt:554-614冻结源码后，**授权对SchedulePageImpl.kt锁定分支做最小单点检查**。

## 授权范围（精确）

- **文件**：`android/app/src/main/java/com/schedulesync/app/ui/schedule/SchedulePageImpl.kt`
- **区域**：`awaitEachGesture`循环的锁定分支（约:608-612，`} else {`块）
- **行为**：在`rawPx = rawPx + dx`和`change.consume()`之前插入`change.isConsumed`检测：
  - 若true（宿主已对非当前页在Initial消费；Initial为根→叶序，标记已可靠写入）→ 视为"宿主收回该流"
  - 执行：取消`settleJob`、按M6同参数调回弹动画把`rawPx`归0、`break`退出循环
  - **不调用`release()`**（直接release在已过25%时仍会提交）、不COMMIT、不震动
  - 当前页或未被consume的正常流程完全不受影响

## 红线（不得突破）

1. **不改初始认领逻辑**（:556-566）：保持"消费与否都认领"设计（格子tap会先消费down，不能requireUnconsumed误杀）
2. **不改key/API**：不动`pointerInput(key = today, termStartMonday)`、不给SchedulePageImpl传"页是否当前"参数
3. **不改正常提交路径**（:582-587）：当前页的横滑完整保留
4. **不改其它档A**：WeekGrid/PreassembleDock/WeekCourseCache/档A阈值/预算零改
5. **归位动画用现有M6参数**：不新增魔数、不改回弹曲线

## 证据依据

- 探针`MainScreenM1ProbeTest.kt`真实复现：控制组（当前页）1 COMMIT绿；实验组（锁定后切走→move/up）期望0实际1判红
- 失败XML：`TEST-com.schedulesync.app.ui.MainScreenM1ProbeTest.xml`，失败消息明确"宿主层consume/fence不能止住冻结层不看isConsumed的手算位移流"
- 修复者有界排查：Compose无停止传播原语、协程在down时固定捕获路径、宿主无法在不破坏保活的前提下终止
- 替代方案被禁：改key/重建→破坏N-5身份钉；传参→API扩面触碰冻结注释设计

## 裁定理由

1. **真实合同缺口**：R7明文"隐藏期不得继续提交/震动"，探针证明现状违反
2. **宿主层确实无法封闭**：修复者排查有界且逻辑正确
3. **范围最小且语义清晰**：单点检查→收回→归位，不改初始认领或正常提交
4. **不授权则永久阻塞**：其它I-2/I-1/N-*全部完成，M-1是唯一阻塞项；整个保活修复无法交付
5. **风险可控**：改动小、不触正常流程、归位行为在下轮scoped复审中验证

## 验收补充（交scoped复审）

除原有47/390基线+R1新增测试外，M-1探针必须从红变绿：
- 控制组（当前页锁定横滑）仍必须1 COMMIT（活性对照）
- 实验组（锁定后切走→move/up）必须0 COMMIT

归位视觉行为（rawPx→0的回弹）需在复审时与正常M6归位对比，不得有明显视觉异常或抖动。

## 流程

1. 修复者按本授权执行单点修改（不得扩大范围）
2. 探针从红变绿、全量测试保持全绿、提交
3. 控制器独立复核diff与冻结blob、核探针XML
4. 派新scoped复审（范围：完整R1含M-1修复）
5. 复审通过后进入真机验证阶段

授权生效时间：2026-10-13 12:28（控制器签署）
