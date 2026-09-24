package com.schedulesync.app.ui.free

import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreePageTest {
    @Test fun `free text source contains ONLY neutral wording`() {
        // Review Focus #6：空闲文案中性是硬规则——文案常量集合逐一断言，出现任何归属词即红
        // （自审注记 P7 收敛：只钉静态常量集合 + summary 单测 + 禁词扫 declared+summary）
        val declared = FreeText::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.get(null) as String }
            .toSet()
        assertEquals(setOf("空闲", "有课"), declared)
        assertEquals("今天空闲 2 段", FreeText.summary(2))
        for (forbidden in listOf("我们的时光", "二人", "专属", "约会", "情侣")) {
            for (s in declared + FreeText.summary(2)) assertTrue("[$s] 含禁词 $forbidden", !s.contains(forbidden))
        }
    }

    @Test fun `segment busy when any visible course intersects its periods`() {
        val todayCourses = listOf(
            CourseEntity(1, "数据结构", null, null, null, 3, 2, 3, "every", null, null,
                0, false, "2026-2", "manual", "2026-09-23T04:05:06Z"))
        val st = segmentStatus(Periods.Segments, todayCourses, teachingWeek = 5, dow = 3)
        assertEquals(5, st.size)
        // [C1 收敛] 原 assertFalse 与本行注记结论、Interfaces「段内任一节课可见=有课」、
        // Step3 实现片段（交集判定）、REQUIREMENTS:46「展示今天哪些时间段没课」四处矛盾 → 修正为 assertTrue（详见报告 C1）
        assertTrue(st[0].second)     // 段1(1-2节): 课在2-3节 → 交集节2 → 有课
        assertTrue(st[1].second)     // 段2(3-4节): 课2-3 交节3 → 有课
        // 其余段空闲
        assertFalse(st[2].second); assertFalse(st[3].second); assertFalse(st[4].second)
    }

    @Test fun `odd-week course does not make segment busy in even week`() {
        val c = CourseEntity(1, "单双周课", null, null, null, 3, 1, 2, "odd", null, null,
            0, false, "2026-2", "manual", "2026-09-23T04:05:06Z")
        val evenWeek = segmentStatus(Periods.Segments, listOf(c), teachingWeek = 4, dow = 3)
        assertTrue(evenWeek.all { !it.second })          // week_rule 先判定（spec 5.4 同规则）
        val oddWeek = segmentStatus(Periods.Segments, listOf(c), teachingWeek = 5, dow = 3)
        assertTrue(oddWeek[0].second)
    }
}
