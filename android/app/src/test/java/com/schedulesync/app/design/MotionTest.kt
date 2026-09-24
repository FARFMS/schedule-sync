package com.schedulesync.app.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test fun `screen push duration matches spec hard-coded table`() {
        assertEquals(320, Motion.DurationScreenMs)
        assertEquals(260, Motion.DurationTabMs)
        assertEquals(300, Motion.DurationSheetMs)
    }

    @Test fun `all easing curves are apple-style deceleration - start fast end slow`() {
        // ease-out 曲线族：t=0.25 时输出必须已过半（快起慢收 = iOS 观感）
        val curves = listOf(
            Motion.easeOutApple(),
            Motion.easeOutAppleSoft(),
        )
        for (e in curves) {
            assertTrue("curve at 0.25 should be > 0.5", e.transform(0.25f) > 0.5f)
            assertTrue("curve must end at 1", kotlin.math.abs(e.transform(1f) - 1f) < 1e-4)
            assertTrue("curve must start at 0", kotlin.math.abs(e.transform(0f)) < 1e-4)
        }
    }

    @Test fun `haptic levels map to distinct vibration patterns`() {
        val pats = HapticLevel.entries.map { Haptics.patternFor(it) }
        assertEquals(HapticLevel.entries.size, pats.toSet().size)   // 四级互异
        assertTrue(HapticLevel.entries.first().let { Haptics.patternFor(it).isNotEmpty() })
    }
}
