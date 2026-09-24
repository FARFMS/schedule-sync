package com.schedulesync.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PeriodsTest {
    @Test fun `five segments exactly partition periods 1 to 11`() {
        assertEquals(5, Periods.Segments.size)
        val covered = Periods.Segments.flatMap { (it.from..it.to).toList() }
        assertEquals((1..11).toList(), covered)          // 无缝无叠
        assertEquals("上午第一节", Periods.Segments[0].title)
        assertEquals("晚课", Periods.Segments[4].title)   // spec 用词
        for (s in Periods.Segments) assertTrue(s.from in 1..11 && s.to >= s.from)
    }
    @Test fun `timeOf is monotonically increasing and inside one day`() {
        var prevEnd = java.time.LocalTime.MIN
        for (n in 1..Periods.MAX_PERIOD) {
            val (s, e) = Periods.timeOf(n)
            assertTrue("start<end for $n", s.isBefore(e))
            assertTrue("order for $n", s >= prevEnd)
            prevEnd = e
        }
        assertTrue(prevEnd.isBefore(java.time.LocalTime.of(22, 30)))   // 晚课不超 22:30
    }
}
