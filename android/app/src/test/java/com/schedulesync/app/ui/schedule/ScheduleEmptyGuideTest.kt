package com.schedulesync.app.ui.schedule

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate

/**
 * T-12 §3.10 课表空态（A-15）证据：
 *
 * - 空课表不只顶栏「暂无课程」：`headlineSmall`「还没有课程」+ `bodyMedium` 说明 +
 *   themeA「新建课程」按钮在场（约束 3 字面）；
 * - 网格保持渲染（三页列头 + 空格子仍在——77 空格子结构不动）；
 * - 按钮是真行动引导：点击开 `Overlay.EditCourse`（今日、第 1-2 节默认草稿）；
 * - 非空课表不出引导行；
 * - 引导文案单源：[EmptyGuideText] 字面集合逐字钉死 + 页面消费它（不散落第二处）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScheduleEmptyGuideTest {
    @get:Rule
    val rule = createComposeRule()

    /** 2026-09-28 是周一（ISO dayOfWeek = 1）。 */
    private val monday = LocalDate.of(2026, 9, 28)

    private fun course() = CourseEntity(
        1, "数据结构", null, null, null, 3, 2, 3, "every", null, null,
        0, false, "2026-2", "manual", "2026-09-23T04:05:06Z",
    )

    private fun setPage(courses: List<CourseEntity>, state: AppState = AppState()) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                SchedulePageImpl(
                    state = state,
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
    }

    private fun headerCount() =
        rule.onAllNodesWithTag(WeekHeaderTag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun cellCount(day: Int, period: Int) =
        rule.onAllNodesWithTag("${GridCellTag}_${day}_$period", useUnmergedTree = true)
            .fetchSemanticsNodes().size

    // ---------- 约束 3：空态引导在场 + 网格保持渲染 ----------

    @Test
    fun `empty schedule - guide row in grid area while the grid still renders`() {
        setPage(emptyList())
        rule.onNodeWithTag(EmptyGuideTag, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("还没有课程").assertExists()                       // §3.10 headlineSmall
        rule.onNodeWithText("点空格子新建，或长按拖出时长").assertExists()     // §3.10 bodyMedium
        rule.onNodeWithText("新建课程").assertExists()                        // §3.10 themeA 按钮
        // 网格保持渲染（用户要看到课表长什么样）
        assertEquals("三页列头同帧（WeekGrid 结构未动）", 3, headerCount())
        assertTrue("空格子仍在渲染", cellCount(1, 1) > 0)
    }

    // ---------- 约束 3：按钮是真行动引导 ----------

    @Test
    fun `empty schedule - new course button opens edit draft for today`() {
        val state = AppState()
        setPage(emptyList(), state)
        rule.onNodeWithText("新建课程").performClick()
        rule.waitForIdle()
        val overlay = state.overlay
        assertTrue("点击「新建课程」应开 EditCourse，实际=$overlay", overlay is Overlay.EditCourse)
        val draft = (overlay as Overlay.EditCourse).draft
        assertNull("新建（非编辑）", draft.id)
        assertEquals("今日（2026-09-28 周一 ISO=1）", 1, draft.day)
        assertEquals("起始第 1 节", 1, draft.ps)
        assertEquals("默认 2 节（与空格 tap 同口径）", 2, draft.pe)
    }

    // ---------- 非空课表不出引导 ----------

    @Test
    fun `non empty schedule - no guide row`() {
        setPage(listOf(course()))
        rule.onNodeWithTag(EmptyGuideTag, useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("还没有课程").assertDoesNotExist()
        rule.onNodeWithText("新建课程").assertDoesNotExist()
        assertEquals(3, headerCount())
        assertTrue(cellCount(3, 2) > 0)
    }

    // ---------- 约束 1：引导文案单源 ----------

    @Test
    fun `guide copy is pinned to the 3点10 literals - single source`() {
        val declared = EmptyGuideText::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.get(null) as String }
            .toSet()
        assertEquals(
            "EmptyGuideText 字面集合（§3.10 逐字，不发明第二来源）",
            setOf("还没有课程", "点空格子新建，或长按拖出时长", "新建课程"),
            declared,
        )
        // 页面消费单源对象，不在组合处散落同字面
        val src = sourceOf("src/main/java/com/schedulesync/app/ui/schedule/SchedulePageImpl.kt")
            .replace("\r\n", "\n")
            .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .replace(Regex("//.*"), "")
        assertTrue(src.contains("EmptyGuideText.TITLE"))
        assertTrue(src.contains("EmptyGuideText.BODY"))
        assertTrue(src.contains("EmptyGuideText.ACTION"))
    }

    // ---------- 源码读取（与 EditPageSheetTest 同法） ----------

    private fun sourceOf(relPath: String): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            listOf(java.io.File(dir, relPath), java.io.File(dir, "app/$relPath")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 $relPath（工作目录 ${java.io.File(".").absolutePath}）")
    }
}
