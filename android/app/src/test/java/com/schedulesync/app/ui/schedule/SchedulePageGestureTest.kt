package com.schedulesync.app.ui.schedule

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate

/**
 * T-06 档 A 整页跟手翻页的 Robolectric 手势证据（真机手感归用户清单，这里钉结构与仲裁）：
 *
 * - **邻页在场**（约束 #1）：早/当/晚三张 WeekGrid 同帧渲染、列头日期各归其周；
 * - **越阈切周**：慢滑过 25% 屏宽 → 周数翻页且三层结构不破；未越阈 → 周数不动（回弹）；
 * - **轴向仲裁**（约束 #4）：纵向滑动只归纵滚，周数不动；
 * - **手势不变式**：空格 tap 仍开建课、长按拖拽仍可建课（三手势共存不抢占）；
 * - **第一周边界**：无更早邻页（只有 2 张网格），向右滑不越界、反向可正常翻周。
 * - **条 3（翻周不卡）**：翻周提交在松手当帧（源码钉）+ 归位动画不再承载翻周 +
 *   连续两次越阈翻周不被上一次归位阻塞（手势无锁的行为证据）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SchedulePageGestureTest {
    @get:Rule
    val rule = createComposeRule()

    /** 2026-09-28 是周一；today 恒定、学期起始按用例注入。 */
    private val monday = LocalDate.of(2026, 9, 28)

    private fun setPager(
        state: AppState = AppState(),
        termStart: LocalDate = monday.minusWeeks(1),   // 默认：今天 = 第 2 周（第一周非边界 → 三层在场）
    ) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                SchedulePageImpl(
                    state = state,
                    courses = emptyList(),
                    lastUpdatedLabel = "—",
                    teachingWeek = 1,
                    today = monday,
                    clock = Clock.systemDefaultZone(),
                    termStartMonday = termStart,
                )
            }
        }
        rule.waitForIdle()
    }

    /** 组合在场的网格数 = 组合在场的周页数（WeekHeaderTag 每页一个 sticky 列头）。 */
    private fun headerCount(): Int =
        rule.onAllNodesWithTag(WeekHeaderTag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun assertWeek(num: Int) {
        rule.onNodeWithText("第 $num 周").assertExists()
    }

    /**
     * 取中页（视口内 x∈[0, root宽]）的节点——另两页在视口外，靠位置排除。
     * 用 positionInRoot + size 定位（直接来自布局坐标，不走 bounds 链）。
     */
    private fun centerCell(tag: String): SemanticsNodeInteraction {
        val rootWidth = rule.onRoot().fetchSemanticsNode().size.width
        val all = rule.onAllNodesWithTag(tag, useUnmergedTree = true)
        val nodes = all.fetchSemanticsNodes()
        val idx = nodes.indexOfFirst {
            val x = it.positionInRoot.x
            x >= -1f && x + it.size.width <= rootWidth + 1f
        }
        assertTrue(
            "中页应有 $tag rootW=$rootWidth 所有=" +
                nodes.map { "pos=" + it.positionInRoot + " size=" + it.size },
            idx >= 0,
        )
        return all[idx]
    }

    private fun cellTag(day: Int, period: Int) = "${GridCellTag}_${day}_$period"

    /** 慢速横滑（位移 [fraction] 屏宽、向左=下一周方向）。 */
    private fun slowSwipeLeft(fraction: Float = 0.5f, durationMillis: Long = 400) {
        rule.onRoot().performTouchInput {
            val y = height * 0.55f
            swipe(
                start = Offset(width - width * 0.1f, y),
                end = Offset(width - width * 0.1f - width * fraction, y),
                durationMillis = durationMillis,
            )
        }
        rule.waitForIdle()
    }

    /** 慢速右滑（位移 [fraction] 屏宽、向右=上一周方向）。 */
    private fun slowSwipeRight(fraction: Float = 0.5f, durationMillis: Long = 400) {
        rule.onRoot().performTouchInput {
            val y = height * 0.55f
            swipe(
                start = Offset(width * 0.1f, y),
                end = Offset(width * 0.1f + width * fraction, y),
                durationMillis = durationMillis,
            )
        }
        rule.waitForIdle()
    }

    /** 视口内（x∈[0, root宽]）的纵滚容器——三页各有一个，靠位置排除邻页。 */
    private fun centerScroll(): SemanticsNodeInteraction {
        val rootWidth = rule.onRoot().fetchSemanticsNode().size.width
        val all = rule.onAllNodes(hasScrollAction())
        val nodes = all.fetchSemanticsNodes()
        val idx = nodes.indexOfFirst {
            it.positionInRoot.x >= -1f && it.positionInRoot.x + it.size.width <= rootWidth + 1f
        }
        assertTrue("中页应有纵滚容器（实际=${nodes.map { it.positionInRoot }}）", idx >= 0)
        return all[idx]
    }

    /** 视口内某格子的节点数（邻页在视口外，按位置排除）。 */
    private fun centerCellCount(tag: String): Int {
        val rootWidth = rule.onRoot().fetchSemanticsNode().size.width
        return rule.onAllNodesWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .count {
                it.positionInRoot.x >= -1f && it.positionInRoot.x + it.size.width <= rootWidth + 1f
            }
    }

    // ---------- 邻页在场（档 A 三件套之二） ----------

    @Test fun `neighbor pages present - three grids with their own week dates`() {
        setPager()
        assertWeek(2)
        assertEquals("当页 + 左右两邻页 = 3 张 WeekGrid 同帧", 3, headerCount())
        // 邻页是真页面（不是副本贴图）：早一周的周一是 9/21、晚一周是 10/5
        rule.onNodeWithText("9/21", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("10/5", useUnmergedTree = true).assertExists()
        // 当页周一是 9/28
        rule.onNodeWithText("9/28", useUnmergedTree = true).assertExists()
    }

    // ---------- 越阈切周（档 A 三件套之三：位移 > 25% 屏宽） ----------

    @Test fun `slow swipe past quarter width commits week and keeps three layers`() {
        setPager()
        slowSwipeLeft(fraction = 0.5f)          // 50% > 25% → 越阈（400ms 慢速，速度远低于 800dp/s）
        assertWeek(3)
        assertEquals("翻页后仍是三层结构", 3, headerCount())
        // 左邻页跟着滚动：新晚一页 = 10/12 所在周（10/5+7）
        rule.onNodeWithText("10/12", useUnmergedTree = true).assertExists()
    }

    @Test fun `sub threshold slow swipe rebounds - week unchanged`() {
        setPager()
        slowSwipeLeft(fraction = 0.08f)          // 8% < 25%，400ms 慢滑速度也低 → 回弹
        assertWeek(2)
        assertEquals(3, headerCount())
    }

    // ---------- 轴向仲裁：纵滚不被横滑抢 ----------

    @Test fun `vertical swipe stays with the inner scroll - week unchanged`() {
        setPager()
        rule.onRoot().performTouchInput {
            swipe(
                start = Offset(width * 0.5f, height * 0.30f),
                end = Offset(width * 0.5f, height * 0.75f),
                durationMillis = 400,
            )
        }
        rule.waitForIdle()
        assertWeek(2)
        assertEquals("纵向滑动不得触发翻页", 3, headerCount())
    }

    // ---------- 手势不变式：tap / 长按拖拽仍可用 ----------

    @Test fun `tap on empty cell still opens editor - gesture layer consumes nothing at rest`() {
        val state = AppState()
        setPager(state = state)
        centerCell(cellTag(1, 1)).performClick()
        rule.waitForIdle()
        assertTrue("空格 tap 应开建课 overlay", state.overlay is Overlay.EditCourse)
    }

    @Test fun `long press drag still starts - claims gesture before the pager`() {
        val state = AppState()
        setPager(state = state)
        centerCell(cellTag(1, 1)).performTouchInput {
            val start = Offset(width / 2f, height / 2f)
            down(start)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 200)
            moveTo(Offset(start.x, start.y + height * 1.5f))
            up()
        }
        rule.waitForIdle()
        assertTrue("长按拖拽落定仍应开建课 overlay", state.overlay is Overlay.EditCourse)
        assertWeek(2)
        assertEquals("长按拖拽不得触发翻页", 3, headerCount())
    }

    // ---------- 第一周边界（M9） ----------

    @Test fun `first week has no earlier page - rightward swipe does not cross`() {
        setPager(termStart = monday)             // 今天 = 第 1 周 = 学期首页
        assertWeek(1)
        assertEquals("第一周无更早邻页：当页 + 晚一页 = 2 张", 2, headerCount())

        // 向右（更早）慢滑过 50% 屏宽：边界谓词挡住 → 周数不动、仍 2 张
        rule.onRoot().performTouchInput {
            val y = height * 0.55f
            swipe(start = Offset(width * 0.1f, y), end = Offset(width * 0.6f, y), durationMillis = 400)
        }
        rule.waitForIdle()
        assertWeek(1)
        assertEquals(2, headerCount())

        // 反方向（更晚）不受影响：可正常翻到第 2 周，且新左邻页补位 → 3 张
        rule.onRoot().performTouchInput {
            val y = height * 0.55f
            swipe(start = Offset(width * 0.9f, y), end = Offset(width * 0.4f, y), durationMillis = 400)
        }
        rule.waitForIdle()
        assertWeek(2)
        assertEquals(3, headerCount())
    }

    // ---------- 条 3：页内滚动状态「跟周走」 ----------

    /**
     * 滚动状态属于周、不属于槽位/一次性：中页（第 2 周）纵滚到深处 → 翻到第 3 周 →
     * 翻回第 2 周，第 2 周的滚动位置必须还在（首行格子仍不在视口内）。
     * 若翻周销毁重建周页节点，滚动随节点丢失，翻回后回到顶部 → 本钉红。
     */
    @Test
    fun `scroll position follows the week - survives flipping away and back`() {
        setPager()
        centerScroll().performScrollToIndex(5)
        rule.waitForIdle()
        assertEquals(
            "控制组：滚动后首行格子须已滚出视口（否则本钉空转）",
            0,
            centerCellCount(cellTag(1, 1)),
        )

        slowSwipeLeft(fraction = 0.5f)          // → 第 3 周
        assertWeek(3)
        assertTrue(
            "新到中页（第 3 周）须从顶部开始：滚动属周不属槽，不得继承第 2 周的滚动位移",
            centerCellCount(cellTag(1, 1)) > 0,
        )
        slowSwipeRight(fraction = 0.5f)         // → 翻回第 2 周
        rule.waitForIdle()
        assertWeek(2)
        assertEquals(
            "翻走再翻回后第 2 周的滚动位置须保留（滚动状态跟周走，不随节点重建丢失）",
            0,
            centerCellCount(cellTag(1, 1)),
        )
    }

    /**
     * 源码钉：周页内容体传**稳定实例**的认领回调——内容体重发时若内联新建 lambda，
     * WeekPage 参数全等跳过的前提（参数逐项相等）即被破坏（FlipTrace page body 钉的配套）。
     */
    @Test
    fun `stable claim instance - saved page content passes a single claim instance`() {
        val src = schedulePageSource()
        assertTrue(
            "内容体须传稳定实例认领回调（stableLongPressClaim）",
            src.contains("onLongPressClaim = stableLongPressClaim"),
        )
        assertFalse(
            "内容体内不得内联新建认领 lambda（参数不再全等）",
            src.contains("onLongPressClaim = { longPressDragging = true }"),
        )
    }

    // ---------- 条 3：周页内容按周保存（movableContent）不得返回陈旧课表 ----------

    /**
     * 课表数据变更（新增/编辑/删除/同步覆盖都走同一路径：新 List 实例）必须流进已保存的
     * 周页内容——内容体按周保存后若直接捕获 courses 引用，列表更新后网格仍是旧课表（陈旧红线）。
     */
    @Test
    fun `course changes flow into the saved week pages - never a stale grid`() {
        val first = course(1, "初始课")
        var courses by androidx.compose.runtime.mutableStateOf(listOf(first))
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                SchedulePageImpl(
                    state = AppState(),
                    courses = courses,
                    lastUpdatedLabel = "—",
                    teachingWeek = 1,
                    today = monday,
                    clock = Clock.systemDefaultZone(),
                    termStartMonday = monday.minusWeeks(1),
                )
            }
        }
        rule.waitForIdle()
        assertTextPresent("初始课")

        FlipTrace.reset()
        courses = courses + course(2, "新增课", day = 2, ps = 3)   // 模拟 DB 发出新列表（放另一格）
        rule.waitForIdle()
        assertTextPresent("新增课")
        assertTextPresent("初始课")
    }

    /**
     * 课块跨行 × 三页会命中多个节点，只断言「存在」。
     *
     * U8 等价改写：课块文字改 `CourseBlockCanvas` 直绘后不再产生文本语义节点，
     * 课程信息由格子 `Box` 的合并语义（contentDescription）给出 —— 断言对象从「文本节点」
     * 改为「含该课名的语义描述」，命中口径（unmerged 树、子串匹配、跨多节点取存在性）不变，
     * 仍钉死「这门课确实渲染进了网格」；且同时覆盖了语义迁移本身（描述缺失即红）。
     */
    private fun assertTextPresent(text: String) {
        assertTrue(
            "应存在语义描述含「$text」的网格内容",
            rule.onAllNodesWithContentDescription(text, substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty(),
        )
    }

    /** 课程夹具（与 VisibleInWeekTest 同构：every 周规则、当周可见）。 */
    private fun course(id: Long, name: String, day: Int = 1, ps: Int = 1) =
        com.schedulesync.app.data.CourseEntity(
        id, name, null, null, null, day, ps, ps + 1, "every", null, null,
        0, false, "2026-2", "manual", "2026-09-23T04:05:06Z",
    )

    // ---------- 条 3：翻周提交时序（周数标签即时 / 归位零重组 / 手势无锁） ----------

    /** 从测试工作目录向上找 SchedulePageImpl.kt（与 WeekGridTest.weekGridSource 同法）。 */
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

    /**
     * 条 3 ①②的源码证据：翻周提交（周数据 + 顶栏「第 x 周」标签同源 `weekOffset`）落在
     * 松手判定的 release() 当帧；M6 归位动画只负责把位移送回 0，不再承载翻周。
     * （标签与三页共用 `displayMonday`，故此钉即「标签不等数据」的行为保证；
     *  Robolectric 下无法在归位动画中途取帧断言时序，真机复测命令见任务报告。）
     */
    @Test
    fun `flip commits at release - the settle animation no longer carries the week switch`() {
        val src = schedulePageSource()
        val release = src
            .substringAfter("fun release(velocityPxPerS: Float)")
            .substringBefore("awaitEachGesture {")
        assertTrue("release() 段须存在（否则本钉空转）", release.isNotBlank())

        assertTrue(
            "翻周提交须在松手 release() 当帧（标签与周数据即时可见，不等归位动画）",
            release.contains("weekOffset += dir"),
        )
        assertTrue(
            "提交须带像素等价补偿（条 3 反函数，屏上不跳）",
            release.contains("dampedOffsetForTarget(") && release.contains("shown + dir * widthPx"),
        )
        assertTrue(
            "顶栏周数与三页同源 displayMonday（标签 = 数据，无滞后副本）",
            src.contains("val weekNumber = TeachingWeek.weekNumberOn(displayMonday, termStartMonday)"),
        )

        val settle = release.substringAfter("scope.launch {")
        assertFalse(
            "归位动画结束不得再翻周（重组已前移到松手帧，动画结束须零重组）",
            settle.contains("weekOffset"),
        )
        assertTrue(
            "M6 归位目标 = 0（翻周提交当帧已补偿到位）",
            release.contains("settled, 0f, velocityPxPerS, Motion.PageSettle"),
        )
        assertFalse(
            "动画目标不得再是 -dir×页宽（那会把翻周拖到动画结束）",
            release.contains("-dir * widthPx"),
        )

        // 手势层无锁（③）：监听循环里没有「归位进行中就拒收输入」的闸
        val gestures = src.substringAfter("awaitEachGesture {")
        assertFalse("手势层不得按 settle 状态拒收输入（条 3 ③ 手势无锁）", gestures.contains("settleJob?.isActive"))
        assertTrue("新手势接手时仍取消进行中的归位（既有仲裁不变）", gestures.contains("settleJob?.cancel()"))
    }

    /**
     * 条 3 ③的行为证据：第一次越阈翻周后**不等归位动画落定**紧接着第二次越阈横滑，
     * 两次都要生效——翻周完成不阻塞下一次滑动手势（若手势层加了任何「归位期锁」，本针必红）。
     */
    @Test
    fun `flip never locks input - the next swipe is accepted right after a commit`() {
        setPager()
        slowSwipeLeft(fraction = 0.5f, durationMillis = 400)     // → 第 3 周
        // 紧接着再来一次越阈横滑（不额外等待；拖动期会先取消进行中的归位动画）
        rule.onRoot().performTouchInput {
            val y = height * 0.55f
            swipe(
                start = Offset(width - width * 0.1f, y),
                end = Offset(width - width * 0.1f - width * 0.5f, y),
                durationMillis = 400,
            )
        }
        rule.waitForIdle()
        assertWeek(4)
        assertEquals("连续两次翻周后仍是三层结构", 3, headerCount())
        rule.onNodeWithText("10/19", useUnmergedTree = true).assertExists()   // 新晚一页补位
    }
}
