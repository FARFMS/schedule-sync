package com.schedulesync.app.ui.schedule

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntSize
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * U7（翻页位移改渲染层变换）的可测钉：三槽/预组合槽位移由布局阶段 `offset {}` 改为
 * `graphicsLayer { translationX = … }` 后的三面证据——
 *
 * 1. **位移等价**：同一 `rawPx` 下屏上位移与 `dampedOffset` 返回值逐像素等价（≤0.5px），
 *    且与旧 `offset` 的整数放置 `round(shown)` 等价；
 * 2. **命中等价**：位移非零时点按「视觉位置」命中同一格、点按「未位移的布局位置」不命中该格；
 *    邻页可视带上的点按落在「画在那里的那一页」（裁剪 + 命中出局的空间关系）；
 * 3. **布局跳过**：位移帧内槽位放置回调与槽测量计数均为 0（页面确已移动为前提）。
 *
 * 换算（[dampedOffset]/[pageRelease]/[dampedOffsetForTarget]）与手势结构本身未动，本类只钉位移的
 * 作用阶段；真机帧判据见 U7 任务报告。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SchedulePageDisplacementTest {
    @get:Rule
    val rule = createComposeRule()

    /** 2026-09-28 是周一；与既有手势测试同基准（今天 = 第 2 周，首周非边界 → 三槽在场）。 */
    private val monday = LocalDate.of(2026, 9, 28)

    private lateinit var state: AppState

    private fun setPager() {
        state = AppState()
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                SchedulePageImpl(
                    state = state,
                    courses = emptyList(),
                    lastUpdatedLabel = "—",
                    teachingWeek = 1,
                    today = monday,
                    clock = Clock.systemDefaultZone(),
                    termStartMonday = monday.minusWeeks(1),
                )
            }
        }
        rule.waitForIdle()
    }

    private fun rootW(): Int = rule.onRoot().fetchSemanticsNode().size.width

    private fun cellTag(day: Int, p: Int) = "${GridCellTag}_${day}_$p"

    /** 视口内某格子的 root 位置与尺寸（邻页在视口外，按位置排除）。 */
    private fun viewportCell(day: Int, p: Int): Pair<Offset, IntSize>? {
        val w = rootW()
        val nodes = rule.onAllNodesWithTag(cellTag(day, p), useUnmergedTree = true)
            .fetchSemanticsNodes()
        val n = nodes.firstOrNull {
            val x = it.positionInRoot.x
            x >= -1f && x + it.size.width <= w + 1f
        } ?: return null
        return n.positionInRoot to n.size
    }

    /** 同一 (day,p) 在各页的 root 位置（按 x 升序）。 */
    private fun allCellPositions(day: Int, p: Int): List<Offset> =
        rule.onAllNodesWithTag(cellTag(day, p), useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.positionInRoot }.sortedBy { it.x }

    /** 中页里挑一个 restX∈[0.45W,0.70W] 的格子（位移 10% 屏宽后仍在视口内）。 */
    private fun pickTarget(): Triple<Int, Int, Pair<Offset, IntSize>> {
        val w = rootW().toFloat()
        for (day in 2..6) {
            for (p in 1..2) {
                val c = viewportCell(day, p) ?: continue
                if (c.first.x in 0.45f * w..0.70f * w) return Triple(day, p, c)
            }
        }
        throw AssertionError("找不到合适目标格")
    }

    /**
     * 按住位移（不松手）：指针 0 起手后一次 moveTo，`rawPx` 1:1 累计 = 返回的位移量。
     * 起点/终点均在容器内，速度远低于 800dp/s 越阈判据。
     */
    private fun dragHold(fraction: Float): Float {
        val drag = rootW() * fraction
        rule.onRoot().performTouchInput {
            down(Offset(width * 0.15f, height * 0.55f))
            advanceEventTime(50)
            moveTo(Offset(width * 0.15f + drag, height * 0.55f))
        }
        rule.waitForIdle()
        return drag
    }

    /** 位移非零时的单指点按（指针 1，不打断按住的指针 0）。 */
    private fun tapAt(x: Float, y: Float) {
        rule.onRoot().performTouchInput {
            down(1, Offset(x, y))
            advanceEventTime(60)
            up(1)
        }
        rule.waitForIdle()
    }

    /** 松开按住的指针（亚阈位移 → M6 回弹，不提交翻周）。 */
    private fun releaseHeld() {
        rule.onRoot().performTouchInput { up(0) }
        rule.waitForIdle()
    }

    // ---------- 钉 1：位移等价 ----------

    /**
     * 同一 `rawPx` 下屏上位移 = `dampedOffset` 返回的 px 浮点位移（旧 `offset` 取
     * `round(shown)` 整数放置，两者逐像素等价，差 ≤0.5px）。
     * 取 7% 屏宽（320px 屏 → 22.4px，非整数）才有区分度：整数位移下两种实现天然同值。
     */
    @Test
    fun `displacement equivalence - the rendered shift matches the old layout offset within half a pixel`() {
        setPager()
        val w = rootW().toFloat()
        val (day, p, atRest) = pickTarget()
        val restX = atRest.first.x
        val drag = dragHold(0.07f)
        val shown = dampedOffset(drag, w, true, true)
        val moved = viewportCell(day, p)
        assertNotNull("位移后目标格须仍在视口内", moved)
        val delta = moved!!.first.x - restX
        assertTrue("位移须非零（否则本钉空转），delta=$delta", abs(delta) > 1f)
        assertEquals("屏上位移须逐像素等于 translationX=$shown", shown, delta, 0.5f)
        assertEquals(
            "与旧 offset 整数放置 round(shown)=${shown.roundToInt()} 等价（差 ≤0.5px）",
            shown.roundToInt().toFloat(),
            delta,
            0.5f,
        )
        releaseHeld()
    }

    // ---------- 钉 2：三槽几何（无重叠无缝隙） ----------

    @Test
    fun `slot geometry - the three pages stay exactly one page apart while displaced`() {
        setPager()
        val w = rootW().toFloat()
        val (day, p, _) = pickTarget()
        dragHold(0.10f)
        val xs = allCellPositions(day, p).map { it.x }
        assertEquals("三槽须同框在场（10% 位移低于 12.5% 预组合阈值 → 恰 3 个副本）", 3, xs.size)
        assertEquals("早页与当页恒差整一屏（无重叠）", w, xs[1] - xs[0], 0.5f)
        assertEquals("当页与晚页恒差整一屏（无缝隙）", w, xs[2] - xs[1], 0.5f)
        releaseHeld()
    }

    // ---------- 钉 3：命中等价（正向） ----------

    @Test
    fun `hit test follows the rendered position - a tap at the displaced cell opens that cell`() {
        setPager()
        val w = rootW().toFloat()
        val (day, p, atRest) = pickTarget()
        val drag = dragHold(0.10f)
        val shown = dampedOffset(drag, w, true, true)
        val tapX = atRest.first.x + shown + atRest.second.width / 2f
        val tapY = atRest.first.y + atRest.second.height / 2f
        tapAt(tapX, tapY)
        val overlay = state.overlay
        assertTrue(
            "点按视觉中心须命中目标格 day=$day p=$p，实际=$overlay",
            overlay is Overlay.EditCourse &&
                overlay.draft.day == day &&
                overlay.draft.ps == p,
        )
        releaseHeld()
    }

    // ---------- 钉 4：命中等价（反向对照：未位移的布局坐标） ----------

    @Test
    fun `hit test ignores the untranslated layout position - a tap there opens another cell`() {
        setPager()
        val w = rootW().toFloat()
        val (day, p, atRest) = pickTarget()
        dragHold(0.10f)
        val tapX = atRest.first.x + atRest.second.width / 2f
        val tapY = atRest.first.y + atRest.second.height / 2f
        tapAt(tapX, tapY)
        val overlay = state.overlay
        assertTrue(
            "未位移坐标不得命中目标格 day=$day p=$p（命中已随渲染层平移），实际=$overlay",
            overlay is Overlay.EditCourse &&
                !(overlay.draft.day == day && overlay.draft.ps == p),
        )
        releaseHeld()
    }

    // ---------- 钉 5：布局跳过 ----------

    /**
     * 位移帧（重组为零、周集合不变）不得触发放置回调与槽测量；前提断言先证明页面确实移动了，
     * 否则 0/0 只是「什么都没发生」。任一槽改回布局阶段位移（`offset {}`）本钉即红。
     */
    @Test
    fun `layout skipped - a displacement frame places nothing while the pages move`() {
        setPager()
        val w = rootW().toFloat()
        val (day, p, atRest) = pickTarget()
        val restX = atRest.first.x
        SlotTrace.reset()
        PlacementTrace.reset()
        DockTrace.reset()
        val drag = dragHold(0.10f)
        val shown = dampedOffset(drag, w, true, true)
        val moved = viewportCell(day, p)
        assertNotNull("位移后目标格须仍在视口内", moved)
        val delta = moved!!.first.x - restX
        assertTrue(
            "前提：位移帧内页面确已移动（delta=$delta shown=$shown）",
            abs(delta - shown) <= 0.5f && abs(delta) > 1f,
        )
        assertEquals("位移帧不得触发放置回调（不进 layout pass）", 0L, PlacementTrace.placeCalls)
        assertEquals("位移帧不得触发槽测量", 0L, SlotTrace.measureCalls)
        assertEquals("位移帧不得触发停靠容器测量", 0L, DockTrace.measureCalls)
        releaseHeld()
    }

    // ---------- 钉 6：计数点活性（防钉 5 空转） ----------

    @Test
    fun `placement counter is live - the three slots count their initial placement`() {
        PlacementTrace.reset()
        setPager()
        assertTrue(
            "计数点须活着：三槽初始放置应计 ≥3 次（实测=${PlacementTrace.placeCalls}），" +
                "否则钉 5 的 0 只是接线缺失",
            PlacementTrace.placeCalls >= 3,
        )
    }

    // ---------- 钉 7：裁剪与命中出局（邻页可视带） ----------

    /**
     * 位移 10% 屏宽时，容器左侧可视带画的是**早页**（当页被推到 shown 之后）。在该带内点按，
     * 命中的必须是「按布局坐标 + 公式位移推算出来的那一页那一格」——
     * 若命中仍按布局坐标走（层变换不作用于命中），三层槽的布局区间都是 [0,W]、最上层晚页会
     * 全盘接管命中 → 本钉红。
     */
    @Test
    fun `clipped hit test - a tap over the neighbour band lands on the page drawn there`() {
        setPager()
        val w = rootW().toFloat()
        val (day, p, atRest) = pickTarget()
        val y = atRest.first.y + atRest.second.height / 2f
        // 静止时采集当页 7 天同排格子的布局位置（静止 translation=0 → 即布局坐标）
        val restBounds = (1..7).mapNotNull { d ->
            viewportCell(d, p)?.let { d to (it.first.x to it.second.width.toFloat()) }
        }
        assertEquals("七天同排格子须齐（否则本钉空转）", 7, restBounds.size)
        val drag = dragHold(0.10f)
        val shown = dampedOffset(drag, w, true, true)
        // 早页可视带 screen = layout - W + shown；取带内落在某格中的一个布局点
        val bandLo = w - shown + 2f
        val hit = restBounds.firstOrNull { (_, b) ->
            val (left, cw) = b
            left + 2f < w && left + cw - 2f > bandLo
        } ?: throw AssertionError("可视带内找不到格子（bandLo=$bandLo）")
        val (expectedDay, b) = hit
        val layoutX = maxOf(b.first + 2f, bandLo + 1f)
        assertTrue("布局点须落在该格内", layoutX < b.first + b.second - 2f)
        val tapX = layoutX - w + shown
        assertTrue("点按点须在容器内 tapX=$tapX", tapX > 1f && tapX < w - 1f)
        tapAt(tapX, y)
        val overlay = state.overlay
        assertTrue(
            "可视带上的点按须命中「画在那里的那一页」的格子 day=$expectedDay p=$p，实际=$overlay",
            overlay is Overlay.EditCourse &&
                overlay.draft.day == expectedDay &&
                overlay.draft.ps == p,
        )
        releaseHeld()
    }

    // ---------- 钉 8：源码面（4 处全改 + 裁剪容器 + 档 A 判定块在场） ----------

    @Test
    fun `source pin - four dynamic slots translate through graphicsLayer and the container clips`() {
        val src = schedulePageSource()
        assertTrue("翻页容器须保留 clipToBounds（露边裁剪面不动）", src.contains(".clipToBounds()"))

        val region = src
            .substringAfter("三槽结构不动")
            .substringBefore("SlotPage { pageContent(precomposeTarget)")
        assertEquals("槽位区 graphicsLayer 位移点恰 4 处", 4, Regex("graphicsLayer \\{").findAll(region).count())
        assertFalse("槽位区不得再有布局阶段位移 offset（漏一处 layout pass 仍会整段执行）", region.contains(".offset {"))
        assertFalse("本文件动态位移点全部改完（静态 -1e6px 停靠位移在 PreassembleDock.kt）", src.contains(".offset {"))

        assertEquals("早页位移式", 1, src.lines().count { it.trim() == "translationX = shown - pageWidthPx" })
        assertEquals("当页位移式", 1, src.lines().count { it.trim() == "translationX = shown" })
        assertEquals("晚页位移式", 1, src.lines().count { it.trim() == "translationX = shown + pageWidthPx" })
        assertTrue(
            "预组合槽位移式（±2 屏）",
            src.contains("shown + twoPages") && src.contains("shown - twoPages"),
        )
        assertEquals(
            "dampedOffset 换算原样保留（槽位区 4 处调用参数逐字一致）",
            4,
            region.lines().count {
                it.trim() == "val shown = dampedOffset(rawPx, pageWidthPx, canPageEarlier, canPageLater)"
            },
        )

        // 档 A 手势结构/判定块在场（逐字节 diff 证据见任务报告）
        assertTrue("手势监听循环在场", src.contains("awaitEachGesture {"))
        assertTrue("release 判定在场", src.contains("val rel = pageRelease("))
        assertTrue("反解补偿在场", src.contains("dampedOffsetForTarget("))
        assertTrue("轴向判定在场", src.contains("axisDecision(totalDx, totalDy, thresholdPx)"))

        // 静态停靠位移（另文件）不动
        val dock = sourceOf("PreassembleDock.kt")
        assertTrue(
            "停靠容器静态 -1e6px 位移不动",
            dock.contains(".offset { IntOffset(DockOffscreenOffsetPx, 0) }"),
        )
    }

    // ---------- 夹具 ----------

    /** 从测试工作目录向上找 SchedulePageImpl 同目录下的源文件（与 SchedulePageGestureTest 同法）。 */
    private fun sourceOf(fileName: String): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            val rel = "src/main/java/com/schedulesync/app/ui/schedule/$fileName"
            listOf(java.io.File(dir, rel), java.io.File(dir, "app/$rel")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 $fileName（工作目录 ${java.io.File(".").absolutePath}）")
    }

    private fun schedulePageSource(): String = sourceOf("SchedulePageImpl.kt")
}
