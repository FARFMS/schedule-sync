package com.schedulesync.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeekRulesTest {
    @Test fun `every includes any week`() {
        assertTrue(WeekRules.includes("every", null, null, 1))
        assertTrue(WeekRules.includes("every", null, null, 30))
    }
    @Test fun `odd uses odd week numbers`() {
        assertTrue(WeekRules.includes("odd", null, null, 3))
        assertFalse(WeekRules.includes("odd", null, null, 4))
        assertFalse(WeekRules.includes("odd", null, null, 0))
    }
    @Test fun `even uses even week numbers`() {
        assertTrue(WeekRules.includes("even", null, null, 4))
        assertFalse(WeekRules.includes("even", null, null, 5))
    }
    @Test fun `range includes both endpoints and excludes outside`() {
        assertTrue(WeekRules.includes("range", 3, 14, 3))
        assertTrue(WeekRules.includes("range", 3, 14, 14))
        assertFalse(WeekRules.includes("range", 3, 14, 2))
        assertFalse(WeekRules.includes("range", 3, 14, 15))
    }
    @Test fun `range with missing bounds is safe false`() {
        assertFalse(WeekRules.includes("range", null, 14, 5))
        assertFalse(WeekRules.includes("range", 3, null, 5))
    }

    @Test fun `monday of date is the monday of its own week`() {
        // 2026-09-23 是周三 → 该周周一是 09-21；周日 09-27 也归属 09-21 那周（周环绕归属正确）
        assertEquals(LocalDate.of(2026, 9, 21), TeachingWeek.mondayOf(LocalDate.of(2026, 9, 23)))
        assertEquals(LocalDate.of(2026, 9, 21), TeachingWeek.mondayOf(LocalDate.of(2026, 9, 27)))
        assertEquals(LocalDate.of(2026, 9, 21), TeachingWeek.mondayOf(LocalDate.of(2026, 9, 21)))
    }
    @Test fun `teaching week counts from start monday inclusive`() {
        val start = LocalDate.of(2026, 8, 31)   // 某学期起始周一
        assertEquals(1, TeachingWeek.weekNumberOn(start, start))
        assertEquals(2, TeachingWeek.weekNumberOn(start.plusDays(7), start))
        assertEquals(1, TeachingWeek.weekNumberOn(start.plusDays(6), start))   // 起始周周日仍是第 1 周
        assertEquals(0, TeachingWeek.weekNumberOn(start.minusDays(1), start))  // 开学前=第 0 周（不含）
        assertEquals(4, TeachingWeek.weekNumberOn(LocalDate.of(2026, 9, 23), start))
    }
}
