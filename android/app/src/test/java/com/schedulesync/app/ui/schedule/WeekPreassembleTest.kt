package com.schedulesync.app.ui.schedule

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.splash.SplashPhase
import com.schedulesync.app.ui.splash.StartupPrep
import com.schedulesync.app.ui.splash.TermWeeksBudget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate

/**
 * 条 11 U6 全学期预组装的 Robolectric 证据（简报 §3.2/验收硬标准）：
 *
 * - **完成度**：登录 + 本地有数据时，停靠容器逐帧组装整个学期窗口（[TermWeeksBudget] 周）
 *   → 全部周页节点在组合树上（视口外、被裁剪）；
 * - **消除（对比 U5）**：预组装完成后翻入已组装周 **零新建节点 / 零主体执行**
 *   （U5 现状 = 每次翻周新建 1 页，FlipTraceTest「probe - composition counts」基线）；
 * - **跳过 / 超时降级**：未登录跳过（停靠容器空、三槽照常、翻周现场组合 = 现状）；
 *   到上限部分组装 → 集合冻结，未组装周翻到时现场组合；
 * - **表窗口**：retainAll 并入停靠周（源码钉），表恒有界（≤ TermWeeksBudget + 4）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WeekPreassembleTest {
    @get:Rule
    val rule = createComposeRule()

    /** 2026-09-28 是周一；与既有手势测试同基准（今天 = 第 2 周）。 */
    private val monday = LocalDate.of(2026, 9, 28)
    private val termStart = monday.minusWeeks(1)

    @Before
    fun clearTrace() {
        FlipTrace.reset()
        DockTrace.reset()
    }

    /** 登录 + 本地有课表数据的就绪组合（预组装前置）。 */
    private fun readyPrep(): StartupPrep {
        val p = StartupPrep(termStartMonday = termStart)
        p.onSession(loggedIn = true)
        p.onLocalCourses(hasData = true)
        return p
    }

    private fun setPager(prep: StartupPrep?) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                SchedulePageImpl(
                    state = AppState(),
                    courses = listOf(course(1, "预装课")),
                    lastUpdatedLabel = "—",
                    teachingWeek = 1,
                    today = monday,
                    clock = Clock.systemDefaultZone(),
                    termStartMonday = termStart,
                    preassemble = prep,
                )
            }
        }
        rule.waitForIdle()
    }

    /** 组合在场的网格数 = 组合在场的周页数（每页恰一个 sticky 列头）。 */
    private fun headerCount(): Int =
        rule.onAllNodesWithTag(WeekHeaderTag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun headerCountMerged(): Int =
        rule.onAllNodesWithTag(WeekHeaderTag, useUnmergedTree = false).fetchSemanticsNodes().size

    private fun recordsOf(kind: FlipTrace.Kind): List<FlipTrace.Record> =
        FlipTrace.snapshot().filter { it.kind == kind }

    private fun instanceMondays(): List<LocalDate> =
        recordsOf(FlipTrace.Kind.PAGE_INSTANCE).map { it.monday }

    /** 慢速横滑（50% 屏宽 > 25% 阈值 → 必提交）。 */
    private fun slowSwipeLeft() {
        rule.onRoot().performTouchInput {
            val y = height * 0.55f
            swipe(
                start = Offset(width - width * 0.1f, y),
                end = Offset(width - width * 0.1f - width * 0.5f, y),
                durationMillis = 400,
            )
        }
        rule.waitForIdle()
    }

    private fun semesterWindow(): Set<LocalDate> =
        (0 until TermWeeksBudget).map { termStart.plusWeeks(it.toLong()) }.toSet()

    private fun usedHeapBytes(): Long {
        System.gc()
        Thread.sleep(50)
        val rt = Runtime.getRuntime()
        return rt.totalMemory() - rt.freeMemory()
    }

    // ---------- 完成度：整个学期全部周 ----------

    @Test
    fun `preassembly - the whole term window composes while the splash phase runs`() {
        val p = readyPrep()
        val heapBefore = usedHeapBytes()
        setPager(p)
        rule.waitForIdle()
        assertEquals("组装完成 → FINISHED（遮罩即收场）", SplashPhase.FINISHED, p.phase)
        assertEquals("完成度 = 学期预算全量", TermWeeksBudget, p.assembled.size)
        assertEquals("组装集合不得超页数上限", semesterWindow(), p.assembled)
        val instances = instanceMondays().toSet()
        assertTrue(
            "学期窗口内每周都应有节点实例，缺=${semesterWindow() - instances}",
            instances.containsAll(semesterWindow()),
        )
        assertEquals(
            "节点实例总数恒 ≤ 学期页数上限（窗口外不得组合）",
            TermWeeksBudget,
            instances.size,
        )
        // 语义双树口径（停靠子树处置证据）：
        // ① 未合并树含全部 20 页（组合在场的直接证据）；
        // ② 合并树（服务侧可见面）只含三槽可见页——停靠子树 clearAndSetSemantics 清零；
        // ③ 17 个停靠列头位于视口外 1e6px → 帧外语义热点（getAllUncoveredSemanticsNodes，
        //    字节码取证：isPlaced/区域相交剪枝）不遍历停靠子树，成本不随学期页数膨胀。
        val headers = rule.onAllNodesWithTag(WeekHeaderTag, useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(
            "未合并树含整个学期 20 页（组合在场证据）",
            TermWeeksBudget,
            headers.size,
        )
        assertEquals(
            "合并树只含三槽可见页（停靠子树语义清零）",
            3,
            headerCountMerged(),
        )
        assertEquals(
            "17 个停靠列头全部位于视口外（帧外语义热点按区域相交剪枝）",
            TermWeeksBudget - 3,
            headers.count { it.positionInRoot.x < DockOffscreenGuardX },
        )
        assertEquals(
            "停靠页每页恰测一次（三槽周由槽测量 → 停靠侧 20-3=17 次）",
            TermWeeksBudget - 3,
            DockTrace.measureCalls.toInt(),
        )
        // 报告用读数（信息打印，不断言）：20 页预组装的堆增量与语义节点规模
        val heapDelta = usedHeapBytes() - heapBefore
        println(
            "PREASSEMBLE heapDelta=${heapDelta}B perPage=${heapDelta / TermWeeksBudget}B" +
                " semanticsTotal=${countSemantics()}",
        )
    }

    /** 递归统计语义节点总数（报告内存估算用）。 */
    private fun countSemantics(): Int {
        val root = rule.onRoot().fetchSemanticsNode()
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode): Int =
            1 + n.children.sumOf { walk(it) }
        return walk(root)
    }

    // ---------- 验收硬标准的行为面：翻入已组装周 = 零成本 ----------

    @Test
    fun `flip after preassembly - entering an assembled week builds nothing new`() {
        val p = readyPrep()
        setPager(p)
        rule.waitForIdle()
        assertEquals(SplashPhase.FINISHED, p.phase)
        FlipTrace.reset()
        DockTrace.reset()
        slowSwipeLeft()                       // 第 2 周 → 第 3 周（10/05，已在停靠中组装）
        assertEquals("翻周提交照常（松手当帧）", 1, recordsOf(FlipTrace.Kind.COMMIT).size)
        assertEquals(
            "已预组装周翻入：零新建节点（U5 现状 = 每翻一周新建 1 页）",
            emptyList<LocalDate>(),
            instanceMondays(),
        )
        assertEquals(
            "已预组装周翻入：零主体执行（参数全等整段跳过）",
            emptyList<LocalDate>(),
            recordsOf(FlipTrace.Kind.PAGE_BODY).map { it.monday },
        )
        assertEquals(
            "翻周后合并树仍只含三槽可见页（停靠页不进服务侧语义面）",
            3,
            headerCountMerged(),
        )
        assertEquals("翻周后未合并树页数不增不减", TermWeeksBudget, headerCount())
        assertEquals(
            "滑动与提交全程停靠容器零 measure 调用（每帧布局成本不高于 U5 的结构证据）",
            0L,
            DockTrace.measureCalls,
        )
    }

    // ---------- 未接线 / 跳过 = U5 现状（默认关、不劣化） ----------

    @Test
    fun `null prep keeps the on demand path - one new page per flip like U5`() {
        setPager(prep = null)
        FlipTrace.reset()
        slowSwipeLeft()
        assertEquals(
            "未接线时翻周按需组合 1 页（= U5 现状，不劣化）",
            listOf(LocalDate.of(2026, 10, 12)),
            instanceMondays(),
        )
        assertEquals(3, headerCount())
    }

    @Test
    fun `skipped prep assembles nothing and the pager still works`() {
        val p = StartupPrep(termStartMonday = termStart)
        p.onSession(loggedIn = false)          // 未登录 → 跳过
        setPager(p)
        rule.waitForIdle()
        assertEquals(SplashPhase.SKIPPED, p.phase)
        assertTrue("跳过不得组装任何页", p.assembled.isEmpty())
        assertEquals("停靠容器为空 → 只有三槽周页在场", 3, headerCount())
        FlipTrace.reset()
        slowSwipeLeft()
        assertEquals(
            "跳过后面翻周现场组合（= 现状）",
            listOf(LocalDate.of(2026, 10, 12)),
            instanceMondays(),
        )
    }

    // ---------- 超时降级：部分组装冻结，剩余周翻到时现场组合 ----------

    @Test
    fun `deadline freezes the partial set - remaining weeks compose on demand`() {
        val p = readyPrep()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                SchedulePageImpl(
                    state = AppState(),
                    courses = listOf(course(1, "预装课")),
                    lastUpdatedLabel = "—",
                    teachingWeek = 1,
                    today = monday,
                    clock = Clock.systemDefaultZone(),
                    termStartMonday = termStart,
                    preassemble = p,
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()    // 首帧组合
        // 逐帧推进组装驱动，直到至少 3 周已标记（有界保护）
        var guard = 0
        while (p.assembled.size < 3 && guard++ < 500) rule.mainClock.advanceTimeByFrame()
        assertTrue("部分组装应已推进（实际=${p.assembled.size}）", p.assembled.size >= 3)
        p.onDeadline()                          // 到 2s 上限
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("到上限未完成 → TIMED_OUT", SplashPhase.TIMED_OUT, p.phase)
        val frozen = p.assembled.size
        assertTrue("冻结值应在 3..预算-1（实际=$frozen）", frozen in 3 until TermWeeksBudget)
        repeat(10) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("超时后集合必须冻结", frozen, p.assembled.size)

        // 降级面：恢复自动时钟后翻页——组装区内翻入零成本，越出冻结集的周现场组合。
        // （向更早翻 = 组装区方向：9/28 → 9/21，三页均为已组装周，不新建任何节点）
        rule.mainClock.autoAdvance = true
        FlipTrace.reset()
        rule.onRoot().performTouchInput {
            val y = height * 0.55f
            swipe(
                start = Offset(width * 0.1f, y),
                end = Offset(width * 0.1f + width * 0.5f, y),
                durationMillis = 400,
            )
        }
        rule.waitForIdle()
        assertEquals("已组装区翻入：零新建节点", emptyList<LocalDate>(), instanceMondays())
        // 折返两次：9/21 → 9/28（已组装）→ 10/05（已组装），再 → 10/12（冻结外）
        slowSwipeLeft()
        assertEquals("折返途中仍全在组装区：零新建节点", emptyList<LocalDate>(), instanceMondays())
        slowSwipeLeft()
        assertEquals(
            "未组装周翻到时现场组合（降级 = 现状，不劣化）",
            listOf(LocalDate.of(2026, 10, 12)),
            instanceMondays(),
        )
    }

    // ---------- 表窗口：retainAll 并入停靠周（有界源码钉） ----------

    @Test
    fun `week table window - retainAll keeps the assembled dock weeks bounded`() {
        val src = schedulePageSource()
        assertTrue(
            "retainAll 窗口须并入已组装的停靠周（否则组装完即被裁掉重建）",
            src.contains("preassemble?.assembled"),
        )
        assertTrue("窗口构造须走有界集合（buildSet 汇集）", src.contains("buildSet {"))
    }

    /** 从测试工作目录向上找 SchedulePageImpl.kt（与 SchedulePageGestureTest 同法）。 */
    private fun schedulePageSource(): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            val rel = "src/main/java/com/schedulesync/app/ui/schedule/SchedulePageImpl.kt"
            listOf(java.io.File(dir, rel), java.io.File(dir, "app/$rel")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 SchedulePageImpl.kt（工作目录 ${java.io.File(".").absolutePath}）")
    }

    /** 课程夹具（与 FlipTraceTest 同构：every 周规则、当周可见）。 */
    private fun course(id: Long, name: String, day: Int = 1, ps: Int = 1) =
        CourseEntity(
            id, name, null, null, null, day, ps, ps + 1, "every", null, null,
            0, false, "2026-2", "manual", "2026-09-23T04:05:06Z",
        )
}
