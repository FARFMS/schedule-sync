package com.schedulesync.app.design

import androidx.compose.animation.core.TweenSpec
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

    // ---------- T-06 §2.4：本任务唯一动效授权 M6 / M9 ----------

    /** M6 横滑切周：spring(400, 0.8f)——越阈带释放初速、未越阈同参回弹。 */
    @Test fun `m6 page settle spring - 400 stiffness and 8 tenths damping`() {
        val s = Motion.PageSettle
        assertEquals("M6 stiffness=400", 400f, s.stiffness, 0f)
        assertEquals("M6 dampingRatio=0.8", 0.8f, s.dampingRatio, 0f)
    }

    /** M9 边界阻尼归位：spring(400, 1.0f)——临界阻尼不过冲。 */
    @Test fun `m9 edge settle spring - 400 stiffness and full damping`() {
        val s = Motion.PageEdgeSettle
        assertEquals("M9 stiffness=400", 400f, s.stiffness, 0f)
        assertEquals("M9 dampingRatio=1.0", 1.0f, s.dampingRatio, 0f)
    }

    /**
     * 范围守护：Motion.kt 只许动 M6/M9——TabsSlide（Tab 切换，MainScreen 消费）必须仍是
     * tween(260)，一旦有人「顺手」把它也改成 spring 就红。
     */
    @Test fun `tabs slide stays tween 260 - motion edits limited to m6 and m9`() {
        assertTrue("TabsSlide 应仍是 TweenSpec", Motion.TabsSlide is TweenSpec<*>)
        assertEquals(260, (Motion.TabsSlide as TweenSpec<*>).durationMillis)
    }
}
