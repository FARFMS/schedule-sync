package com.schedulesync.app.ui.free

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.ScheduleSyncTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T-12 §3.4 空闲页的组合证据（结构层）：
 *
 * - **双线索圆点在场**（约束 4）：有课段=实心 themeA 点、空闲段=空心点——数量按段状态对账；
 * - **文案仍出自 FreeText / Periods.Segments**（约束 1）：徽标「空闲/有课」、摘要
 *   「今天空闲 N 段」、5 个段标题逐字可查，不引入第二文案源。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FreePageComposeTest {
    @get:Rule
    val rule = createComposeRule()

    /** 段 1（1-2 节）落在周三的教学周内 → 该段有课、其余 4 段空闲。 */
    private fun busyCourse() = CourseEntity(
        1, "数据结构", null, null, null, 3, 1, 2, "every", null, null,
        0, false, "2026-2", "manual", "2026-09-23T04:05:06Z",
    )

    private fun page(courses: List<CourseEntity>) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                FreePageImpl(courses = courses, teachingWeek = 5, dow = 3)
            }
        }
        rule.waitForIdle()
    }

    private fun dots(tag: String) =
        rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun texts(text: String) =
        rule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun `dual cue - busy segment gets solid dot and free segments get hollow dots`() {
        page(listOf(busyCourse()))
        assertEquals("有课段 1 个实心点", 1, dots(FreeDotBusyTag))
        assertEquals("空闲段 4 个空心点", 4, dots(FreeDotFreeTag))
        assertEquals("徽标「有课」1 处（FreeText.BUSY）", 1, texts("有课"))
        assertEquals("徽标「空闲」4 处（FreeText.FREE）", 4, texts("空闲"))
        rule.onNodeWithText("今天空闲 4 段").assertExists()   // FreeText.summary(4)
    }

    @Test
    fun `all free - five segment titles from Periods and five hollow dots`() {
        page(emptyList())
        assertEquals("无有课段 → 无实心点", 0, dots(FreeDotBusyTag))
        assertEquals("5 段全空闲 → 5 个空心点", 5, dots(FreeDotFreeTag))
        // 段标题逐字出自 Periods.Segments（§3.4 第 4 点：不发明第二文案源）
        Periods.Segments.forEach { rule.onNodeWithText(it.title).assertExists() }
        assertEquals("徽标「空闲」5 处", 5, texts("空闲"))
        rule.onNodeWithText("今天空闲 5 段").assertExists()
    }
}
