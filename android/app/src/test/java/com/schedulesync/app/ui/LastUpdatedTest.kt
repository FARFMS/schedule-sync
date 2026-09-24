package com.schedulesync.app.ui

import com.schedulesync.app.data.CourseEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class LastUpdatedTest {
    private val clock = Clock.fixed(Instant.parse("2026-09-23T15:00:00Z"), ZoneOffset.UTC)

    private fun c(lm: String) = CourseEntity(1, "课", null, null, null, 1, 1, 2, "every",
        null, null, 0, false, "2026-2", "manual", lm)

    @Test fun `same day shows hour minute only`() {
        // 固定时钟 15:00 UTC，课程 04:05 同日 → "最近更新于 04:05"（UTC 口径，展示层用同一 clock）
        assertEquals("最近更新于 04:05", lastUpdatedLabel(listOf(c("2026-09-23T04:05:06Z")), clock))
    }

    @Test fun `older course shows date plus time`() {
        assertEquals("最近更新于 09-20 04:05",
            lastUpdatedLabel(listOf(c("2026-09-20T04:05:06Z"), c("2026-09-19T10:00:00Z")), clock))
    }

    @Test fun `empty schedule shows placeholder`() {
        assertEquals("暂无课程", lastUpdatedLabel(emptyList(), clock))
    }

    @Test fun `picks the max lastModified across courses`() {
        val label = lastUpdatedLabel(
            listOf(c("2026-09-21T01:00:00Z"), c("2026-09-23T09:30:00Z")), clock)
        assertEquals("最近更新于 09:30", label)
    }
}
