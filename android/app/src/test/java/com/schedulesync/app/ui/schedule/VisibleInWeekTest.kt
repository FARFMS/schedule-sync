package com.schedulesync.app.ui.schedule

import com.schedulesync.app.data.CourseEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class VisibleInWeekTest {
    private fun c(id: Long, day: Int, ps: Int, kind: String, ws: Int? = null, we: Int? = null) =
        CourseEntity(id, "课$id", null, null, null, day, ps, ps + 1, kind, ws, we,
            0, false, "2026-2", "manual", "2026-09-23T04:05:06Z")

    @Test fun `filters by week rule and sorts by day then period`() {
        val all = listOf(
            c(1, 5, 5, "every"),
            c(2, 1, 3, "odd"),
            c(3, 1, 1, "range", 3, 14),
            c(4, 2, 1, "even"),
        )
        // 断言值修正（简报原值为手算错误，见 task-9-report concern 1/2）：
        // week5 原 [2,3,1] 未应用「day 后按 ps 升序」次级键——c3.ps=1 < c2.ps=3 → [3,2,1]；
        // week4 原 [4] 漏项——includes("every") 恒真必含 c1，range 3..14 含第 4 周必含 c3 → [3,4,1]。
        val week5 = visibleInWeek(all, 5)      // 第5周: every✓ odd✓ range✓ even✗ → {1,2,3}
        assertEquals(listOf(3L, 2L, 1L), week5.map { it.id })   // day1→day5，同 day 按 ps 升序
        val week4 = visibleInWeek(all, 4)      // every✓ range✓ even✓ odd✗ → {1,3,4}
        assertEquals(listOf(3L, 4L, 1L), week4.map { it.id })   // day1→day5
    }

    @Test fun `before term starts shows nothing`() {
        assertEquals(emptyList<CourseEntity>(), visibleInWeek(listOf(c(1, 1, 1, "every")), 0))
        assertEquals(emptyList<CourseEntity>(), visibleInWeek(listOf(c(1, 1, 1, "every")), -2))
    }
}
