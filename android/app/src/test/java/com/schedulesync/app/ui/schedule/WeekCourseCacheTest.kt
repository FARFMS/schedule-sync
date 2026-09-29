package com.schedulesync.app.ui.schedule

import com.schedulesync.app.data.CourseEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 条 3 周课表预存缓存（用户要求：提前预存前后近 n 周、严格防溢出、不占过多缓存）：
 *
 * - 命中 = 同实例直接复用（不重算）；
 * - **失效红线**：courses 列表引用一变（新增/编辑/删除/同步覆盖都发新实例）→ 整表失效，
 *   绝不返回陈旧课表；
 * - **有界**：条目恒 ≤ [WeekCourseCache.MaxCachedWeeks]，LRU 淘汰（被访问过的条目更晚淘汰）；
 * - 非正周次（开学前）不入表；
 * - warm = 当前周 ±2 的提前预存窗口；
 * - 接线源码钉：SchedulePageImpl 读缓存并调用 warm。
 */
class WeekCourseCacheTest {

    private fun c(id: Long, day: Int = 1, ps: Int = 1) = CourseEntity(
        id, "课$id", null, null, null, day, ps, ps + 1, "every", null, null,
        0, false, "2026-2", "manual", "2026-09-23T04:05:06Z",
    )

    @Before
    @After
    fun resetCache() {
        WeekCourseCache.clear()
    }

    @Test
    fun `hit - same week returns the pre-stored instance without recompute`() {
        val courses = listOf(c(1), c(2, day = 2))
        val first = WeekCourseCache.visible(courses, 3)
        val second = WeekCourseCache.visible(courses, 3)
        assertSame("同周重复读须命中预存（同实例）", first, second)
        assertEquals("命中结果与纯函数逐字一致", visibleInWeek(courses, 3), first)
    }

    @Test
    fun `invalidation - a new courses list replaces every entry - never stale`() {
        val v1 = listOf(c(1))
        val cached3 = WeekCourseCache.visible(v1, 3)
        val cached5 = WeekCourseCache.visible(v1, 5)

        val v2 = v1 + c(99, day = 3, ps = 4)   // DB 发出新列表实例（新增课程）
        val fresh3 = WeekCourseCache.visible(v2, 3)
        assertNotSame("courses 变更后不得复用旧列表", cached3, fresh3)
        assertTrue("新课必须出现在结果里（陈旧 = 正确性红线）", fresh3.any { it.id == 99L })

        val fresh5 = WeekCourseCache.visible(v2, 5)
        assertNotSame("其它周的旧条目一并失效", cached5, fresh5)
        assertTrue(fresh5.any { it.id == 99L })
    }

    @Test
    fun `bound - entries evicted at the MaxCachedWeeks hard limit`() {
        val courses = listOf(c(1))
        val week1First = WeekCourseCache.visible(courses, 1)
        for (w in 2..WeekCourseCache.MaxCachedWeeks + 1) {
            WeekCourseCache.visible(courses, w)
        }
        assertTrue(
            "条目数须封顶 ${WeekCourseCache.MaxCachedWeeks}（实际 ${WeekCourseCache.size()}）",
            WeekCourseCache.size() <= WeekCourseCache.MaxCachedWeeks,
        )
        assertNotSame(
            "最旧的第 1 周应已被逐出（再读 = 重算新实例）",
            week1First,
            WeekCourseCache.visible(courses, 1),
        )
    }

    @Test
    fun `lru - the least recently accessed entry is the one evicted`() {
        val courses = listOf(c(1))
        val w1 = WeekCourseCache.visible(courses, 1)
        val w2 = WeekCourseCache.visible(courses, 2)
        WeekCourseCache.visible(courses, 3)
        WeekCourseCache.visible(courses, 1)     // 触摸 week1 → 刷新新近度
        WeekCourseCache.visible(courses, 4)
        WeekCourseCache.visible(courses, 5)     // 恰好满员
        WeekCourseCache.visible(courses, 6)     // 触发淘汰：应逐出 week2

        assertSame("刚访问过的 week1 不得被淘汰", w1, WeekCourseCache.visible(courses, 1))
        assertNotSame("week2 是最近最少使用者（淘汰对象）", w2, WeekCourseCache.visible(courses, 2))
    }

    @Test
    fun `before term - non positive week returns empty and stores nothing`() {
        val courses = listOf(c(1))
        assertEquals(emptyList<CourseEntity>(), WeekCourseCache.visible(courses, 0))
        assertEquals(emptyList<CourseEntity>(), WeekCourseCache.visible(courses, -1))
        assertEquals("非正周次不入表", 0, WeekCourseCache.size())
    }

    @Test
    fun `warm - prefetches the current week plus minus two for fast switching`() {
        val courses = listOf(c(1))
        val n = WeekCourseCache.warm(courses, 3)
        assertEquals("窗口 = 当前周 ±2（5 档，恰为硬上限）", 5, n)
        assertEquals(5, WeekCourseCache.size())
        // 窗口下沿：第 1 周 warm 只有 1..3 三个正周次
        WeekCourseCache.clear()
        assertEquals(3, WeekCourseCache.warm(courses, 1))
        // 中心周 0（开学前）：窗口 −2..+2 中的正周次 1、2 预存（为翻入第一周做准备）
        WeekCourseCache.clear()
        assertEquals(2, WeekCourseCache.warm(courses, 0))
        assertEquals(2, WeekCourseCache.size())
    }

    // ---------- 接线源码钉：SchedulePageImpl 读缓存 + 调 warm ----------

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

    @Test
    fun `wiring - schedule page reads the cache and warms the window`() {
        val src = schedulePageSource()
        assertTrue(
            "周页取数须走缓存（WeekCourseCache.visible）",
            src.contains("WeekCourseCache.visible(courses, weekNumber)"),
        )
        assertTrue(
            "须有提前预存调用（WeekCourseCache.warm）",
            src.contains("WeekCourseCache.warm("),
        )
        assertFalse(
            "周页不得绕过缓存直调纯函数",
            src.contains("remember(courses, monday) { visibleInWeek("),
        )
    }
}
