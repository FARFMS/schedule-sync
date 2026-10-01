package com.schedulesync.app.ui.schedule

import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import com.schedulesync.app.ui.splash.SplashPhase
import com.schedulesync.app.ui.splash.StartupPrep
import com.schedulesync.app.ui.splash.assemblyOrder
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/**
 * 条 11 U6 **全学期预组装停靠容器**（简报 §3.2 核心难点的选型落点；选型论证与探针数据
 * 见任务报告 §3.2）：
 *
 * `weekPages` 的 movableContent 只有被调用才产生节点 → 「留着可用」= 本容器常驻调用
 * 已组装周（扣除三槽/预组合槽的重叠）。四个实测约束（DockProbeTest 探针）：
 *
 * 1. **只组合不 measure 不可取**（probe1：子组合发生、子测量恒 0）——子树从未测量时
 *    LazyColumn 子组合（行/列头/格）不发生，行级组合与首测退到「页首次入槽」= 松手当帧，
 *    预组装覆盖不到主要成本 → 候选 (a) 否决；
 * 2. **同约束触测会被跳过**（probe2：父策略 3 轮、子策略恒 1 次）——但这只省「子策略」，
 *    迁移过的页会整页重测（probe5：迁移后 measure +1、bodies 不变 = 组合保活但布局全测）
 *    → 若每轮触测所有停靠页，翻周提交帧会比 U5 多付一整页重测；
 * 3. **终版结构：每页至多测一次**——首帧入坞（Splash 期逐帧新增）测一次并放置到视口外；
 *    此后无论父策略轮转多少轮**不再调用 measure**（含从槽离场迁入的页：槽已测过 → 标记跳过，
 *    位置保持视口外）→ 翻周提交帧停靠容器 [DockTrace.measureCalls] = 0（验收硬标准的结构证据）；
 * 4. **脏页不循环**（probe4：只组合容器下脏子重组照常、不测量、不产生重排循环）——被跳过的
 *    页保持待布局状态是安全的；其后无论迁回槽（槽负责测量）还是留在坞内都正确。
 *
 * 结构细节：
 * - 容器整体 `offset` 到视口左外侧 1e6px（placement-only，O(1)）：子树绘制被父级
 *   `clipToBounds` 裁剪、命中测试与语义坐标一并出局——**停靠页永不参与绘制/触摸**；
 * - 容器自身报告 0×0 不占布局；停靠周按日期排序迭代（顺序稳定 → 组装期间位置不抖动）；
 * - **测量策略内不写可观察状态**（探针事故轮实测：测量期写快照状态会形成重组/重排循环）——
 *   已测标记是纯字段集合（有界 ≤ 学期预算 + 4），进度上报走上方帧驱动协程。
 *
 * @param prep 协调状态；null = 未接线（U5 现状，既有测试零影响）。
 * @param excludedWeeks 当前由三槽/预组合槽承载的周（同周不得在两处同时调用 movableContent；
 *   这些周必然已被槽测量过 → 入坞标记为已测，跳过重复测量）。
 */
@Composable
internal fun PreassembleDock(
    prep: StartupPrep?,
    termStartMonday: LocalDate,
    currentMonday: LocalDate,
    excludedWeeks: Set<LocalDate>,
    pageContent: (LocalDate) -> @Composable () -> Unit,
) {
    if (prep == null) return
    val order = remember(termStartMonday, currentMonday) {
        assemblyOrder(termStartMonday, currentMonday)
    }
    // 已测标记（纯字段、有界：组装窗口 ∪ 槽窗口 ≤ TermWeeksBudget + 4）：
    // 三槽内的周必然已被槽测量 → 入坞即标记；停靠周首帧入坞测一次后标记。
    val measuredOnce = remember { HashSet<LocalDate>() }
    // 评审 I-1「挂载代」：本次挂载已入坞的周——remember 实例即挂载代，容器重建（切页签返回
    // → SchedulePageImpl 整树销毁重建）自动清空 → 重挂载从 0 起按帧推进。FINISHED 只代表
    // 组装完成、不代表挂载完成：渐进的键从 phase 换成本集合（评审改法的等价落点）。
    val mounted = remember { mutableStateOf<Set<LocalDate>>(emptySet()) }
    // 停靠周（日期序稳定；与测量策略同源同序 → measurables[i] ↔ parked[i] 对齐）
    val parked = mounted.value.sorted().filter { it !in excludedWeeks }
    for (w in excludedWeeks) measuredOnce.add(w)

    // 组装 + 挂载双驱动（评审 I-1：分帧推进与相位解耦）：每帧至多推进一格——
    // ① 组装段（仅 ASSEMBLING）：标记一周；② 挂载段（任何相位）：把「已组装但尚未入坞」的
    // 周推进一格（该页组合 + 首测落在随后的帧）。等待期在 snapshotFlow 上挂起（不占帧）——
    // 跳过或终态且全部入坞 → 立即退出，空转为零。
    LaunchedEffect(prep, order) {
        if (prep.phase == SplashPhase.WAITING) {
            snapshotFlow { prep.phase }.first { it != SplashPhase.WAITING }
        }
        val startedAt = SystemClock.elapsedRealtime()
        var progressed = false
        while (true) {
            val nextAssembly =
                if (prep.phase == SplashPhase.ASSEMBLING) {
                    order.firstOrNull { it !in prep.assembled }
                } else {
                    null
                }
            val nextMount = order.firstOrNull { it in prep.assembled && it !in mounted.value }
            if (nextAssembly == null && nextMount == null) break
            withFrameNanos { }   // 上一推进格在本帧完成组合+首测；本帧再推进一格
            // 相位在帧间可能变（到上限/登出 → 集合冻结）：组装标记只在组装期落，
            // 挂载候选取自冻结前已组装集（只增不减 → 帧间仍有效）
            if (nextAssembly != null && prep.phase == SplashPhase.ASSEMBLING) {
                prep.markAssembled(nextAssembly)
                progressed = true
            }
            if (nextMount != null) {
                mounted.value = mounted.value + nextMount
                progressed = true
            }
        }
        // StartupTrace 段读数（tag 不变；与遮罩收场行互为对账）。只在本轮确有推进时记：
        // 页签切回的重挂载也各记一条（assembled 已满 → 20/20，可作挂载读数），空转不记。
        if (progressed) {
            Log.d(
                "StartupTrace",
                "preassemble ${prep.assembled.size}/${prep.totalWeeks}" +
                    " phase=${prep.phase} in ${SystemClock.elapsedRealtime() - startedAt}ms",
            )
        }
    }

    Layout(
        // 视口外固定偏移（placement-only）：绘制被裁剪、命中测试出局、O(1)；
        // 语义清零：停靠子树不进无障碍语义树——帧外语义检查（U5 定位的 997ms 热点）成本
        // 只随「三槽可见页」规模走，不随学期页数 ×20 膨胀；页迁回槽时其自身语义自动恢复。
        modifier = Modifier
            .offset { IntOffset(DockOffscreenOffsetPx, 0) }
            .clearAndSetSemantics { },
        content = {
            for (week in parked) pageContent(week).invoke()
        },
        measurePolicy = MeasurePolicy { measurables, constraints ->
            DockTrace.onPass()
            val fresh = ArrayList<Placeable>(2)
            for (i in parked.indices) {
                val week = parked[i]
                if (measuredOnce.add(week)) {   // 首次入坞：测一次并放到视口外；此后永不触测
                    DockTrace.onMeasure()
                    fresh.add(measurables[i].measure(constraints))
                }
            }
            // 放到视口外（父级 -1e6 偏移 + 局部负坐标 → 视口外 1e6px 级）：
            // 绘制被 clipToBounds 裁剪、命中测试出局；帧外语义热点按
            // isPlaced/区域相交剪枝（SemanticsOwnerKt 字节码取证）不会遍历停靠子树
            layout(0, 0) {
                for (p in fresh) p.place(-p.width, -p.height)
            }
        },
    )
}

/** 停靠容器视口外偏移（px，负值 = 左侧；父级 clipToBounds 裁剪、命中测试出局）。 */
internal const val DockOffscreenOffsetPx: Int = -1_000_000

/** 视口外判定护栏（px）：停靠列头 positionInRoot.x 必须小于该值（WeekPreassembleTest 消费）。 */
internal const val DockOffscreenGuardX: Float = -100_000f

/**
 * 停靠容器打点（FlipTrace 同款 O(1) 计数，测试读取；volatile 只读快照、主线程单写）：
 *
 * - [passes]：测量策略轮转次数（父级失效才轮转；滑动常规帧应为 0）；
 * - [measureCalls]：策略实际对停靠页发起的 `measure` 调用数——
 *   **翻周提交帧必须为 0**（每页至多测一次；验收硬标准「布局成本不高于 U5」的结构证据）。
 */
internal object DockTrace {
    @Volatile var passes: Long = 0
        private set
    @Volatile var measureCalls: Long = 0
        private set

    fun onPass() {
        passes += 1
    }

    fun onMeasure() {
        measureCalls += 1
    }

    /** 测试隔离。 */
    fun reset() {
        passes = 0
        measureCalls = 0
    }
}
