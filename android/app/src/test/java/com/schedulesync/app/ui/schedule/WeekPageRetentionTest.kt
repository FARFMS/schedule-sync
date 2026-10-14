package com.schedulesync.app.ui.schedule

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.splash.SplashPhase
import com.schedulesync.app.ui.splash.StartupPrep
import com.schedulesync.app.ui.splash.TermWeeksBudget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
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
 * D6 翻周候选：**真实 [SchedulePageImpl] 接线**下的周页工厂保留/淘汰表（Robolectric 组合）。
 *
 * 与纯 JVM 单元测试分工：本文件证明真实接线——三槽与停靠工厂共用**同一缓存实例**、
 * 每个日期恰创建一次（不双建）、容量 10 在按需路径生效、已组装周不被淘汰（10 不叠加到 24）、
 * 以及数据换新仍流入被保留的工厂对象（最新值红线）。
 *
 * 明确不主张：本文件不断言「未被调用期间 Compose 节点/remember 状态存活」——本版只保留
 * 工厂对象身份；节点保活与真机起手尖峰均未实测（见实现报告）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WeekPageRetentionTest {

    @get:Rule
    val rule = createComposeRule()

    /** 2026-09-28 是周一；与既有手势/预组装测试同基准（今天 = 第 2 周）。 */
    private val monday = LocalDate.of(2026, 9, 28)
    private val termStart = monday.minusWeeks(1)

    private var courses by mutableStateOf(listOf(course(1, "预装课")))

    @Before
    fun reset() {
        FlipTrace.reset()
        DockTrace.reset()
        SlotTrace.reset()
        WeekPageContentCache.lastCreated = null
    }

    private fun readyPrep(): StartupPrep {
        val p = StartupPrep(termStartMonday = termStart)
        p.onSession(loggedIn = true)
        p.onLocalCourses(hasData = true)
        return p
    }

    private fun setPager(prep: StartupPrep? = null) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                SchedulePageImpl(
                    state = AppState(),
                    courses = courses,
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

    /** 慢速横滑（50% 屏宽 > 25% 阈值 → 必提交，展示周 +1）。 */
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

    /** 课块经格子合并语义（contentDescription）呈现，与既有测试同口径。 */
    private fun assertCourseVisible(text: String) {
        assertTrue(
            "应存在语义描述含「$text」的网格内容",
            rule.onAllNodesWithContentDescription(text, substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty(),
        )
    }

    // ---------- 三槽：按需路径进同一实例 ----------

    @Test
    fun `three slots - the on demand pages enter one shared week page cache`() {
        setPager()
        val cache = WeekPageContentCache.lastCreated
        assertNotNull("真实组合须实例化周页工厂表", cache)
        val expected = setOf(termStart, monday, monday.plusWeeks(1))
        assertEquals("三槽周须全部经同一实例建表", expected, cache!!.cachedWeeks())
        assertEquals("每个日期恰创建一次", expected.size, cache.creationCount())
        assertNotNull(cache.peek(monday))
        assertSame("同周重复探测须是同一工厂对象", cache.peek(monday), cache.peek(monday))
    }

    // ---------- 停靠：全学期已组装周进同一实例 ----------

    @Test
    fun `dock - the assembled weeks enter the same cache instance`() {
        val p = readyPrep()
        setPager(p)
        assertEquals(SplashPhase.FINISHED, p.phase)
        val cache = WeekPageContentCache.lastCreated!!
        assertEquals("停靠全学期须走同一实例（20 周）", semesterWindow(), cache.cachedWeeks())
        assertEquals(
            "每个学期周恰创建一次（三槽与停靠不双建工厂）",
            TermWeeksBudget,
            cache.creationCount(),
        )
        assertTrue(
            "条目数须 ≤ TermWeeksBudget + 4（实际 ${cache.size()}）",
            cache.size() <= TermWeeksBudget + 4,
        )
    }

    // ---------- 容量 10 在按需路径生效 ----------

    @Test
    fun `cap - the on demand path stays within ten weeks`() {
        setPager()
        val cache = WeekPageContentCache.lastCreated!!
        repeat(12) { slowSwipeLeft() }
        assertTrue("容量 10 须生效（实际条目 ${cache.size()}）", cache.size() <= 10)
        assertEquals(10, cache.size())
        assertTrue("最新展示周须在表内", cache.contains(monday.plusWeeks(13)))
    }

    // ---------- 数据换新：保留工厂对象仍读最新值 ----------

    @Test
    fun `freshness - a course change flows into the retained factory object`() {
        setPager()
        val cache = WeekPageContentCache.lastCreated!!
        slowSwipeLeft()                                  // 展示周 → 10/05
        val displayed = monday.plusWeeks(1)
        val before = cache.peek(displayed)
        assertNotNull("展示周须在表内", before)
        courses = courses + course(2, "新增课", day = 2, ps = 3)
        rule.waitForIdle()
        assertCourseVisible("新增课")
        assertCourseVisible("预装课")
        assertSame("保留的是原工厂对象（最新值须经 rememberUpdatedState 流入）", before, cache.peek(displayed))
    }

    // ---------- 满预算：已组装周不被淘汰，10 不叠加到 24 ----------

    @Test
    fun `protected - assembled weeks are not evicted when the on demand path overflows`() {
        val p = readyPrep()
        setPager(p)
        val cache = WeekPageContentCache.lastCreated!!
        val early = cache.peek(termStart)
        assertNotNull("学期首周（最早停靠周）须在表内", early)
        repeat(14) { slowSwipeLeft() }
        assertTrue(
            "总条目须 ≤ TermWeeksBudget + 4 = 24（实际 ${cache.size()}）",
            cache.size() <= TermWeeksBudget + 4,
        )
        assertSame("已组装周不得被淘汰", early, cache.peek(termStart))
        assertEquals(
            "停靠全学期仍全在表内",
            TermWeeksBudget,
            cache.cachedWeeks().count { it in semesterWindow() },
        )
    }

    /** 课程夹具（与既有翻周/预组装测试同构：every 周规则）。 */
    private fun course(id: Long, name: String, day: Int = 1, ps: Int = 1) =
        CourseEntity(
            id, name, null, null, null, day, ps, ps + 1, "every", null, null,
            0, false, "2026-2", "manual", "2026-09-23T04:05:06Z",
        )
}
