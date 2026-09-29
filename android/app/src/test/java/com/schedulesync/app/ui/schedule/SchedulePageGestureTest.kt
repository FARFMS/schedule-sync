package com.schedulesync.app.ui.schedule

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.Overlay
import org.junit.Assert.assertEquals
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
}
