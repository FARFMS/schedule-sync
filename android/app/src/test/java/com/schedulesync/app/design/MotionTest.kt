package com.schedulesync.app.design

import androidx.compose.animation.core.SpringSpec
import androidx.compose.ui.unit.IntOffset
import com.schedulesync.app.ui.TabPressAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // ---------- T-13 §2.4：M1–M10 全表字面钉（表字面为唯一权威；A-13/P28 spring 为终态） ----------

    /** M1 overlay 页面推入/退出：`spring(400, 1.0f)`（原 0.92，统一到默认不过冲）。 */
    @Test fun `m1 screen push - spring 400 stiffness and 1 0 damping`() {
        val s = Motion.ScreenPush as SpringSpec<IntOffset>
        assertEquals("M1 stiffness=400", 400f, s.stiffness, 0f)
        assertEquals("M1 dampingRatio=1.0", 1.0f, s.dampingRatio, 0f)
        assertTrue(
            "M1 消费：overlay 横推分支仍是 slideInHorizontally(Motion.ScreenPush)",
            mainScreen().contains("slideInHorizontally(Motion.ScreenPush)"),
        )
    }

    /**
     * M2 Tab 内容切换（原 tween(260)）：`spring(400, 1.0f)`。
     * 消费形态=alpha 层：D6 保活修复后页签切换改为三页常驻 + 透明度切换，位移不再由
     * tab 分支消费（原 slideInVertically(Motion.TabsSlide) 消费点随保活一并移除）——
     * token 数值断言保留，tab 消费断言改为钉 animationSpec = Motion.ScreenFade。
     */
    @Test fun `m2 tabs slide - spring 400 stiffness and 1 0 damping`() {
        val s = Motion.TabsSlide as SpringSpec<IntOffset>
        assertEquals("M2 stiffness=400", 400f, s.stiffness, 0f)
        assertEquals("M2 dampingRatio=1.0", 1.0f, s.dampingRatio, 0f)
        assertTrue(
            "M2 消费：页签 alpha 过渡 animationSpec = Motion.ScreenFade",
            mainScreen().contains("animationSpec = Motion.ScreenFade"),
        )
    }

    /** M3 登录/注册胶囊滑块（原 tween(260)）：`spring(400, 1.0f)`，消费于 LoginOverlay。 */
    @Test fun `m3 tab morph - spring 400 stiffness and 1 0 damping`() {
        val s = Motion.TabMorph as SpringSpec<Float>
        assertEquals("M3 stiffness=400", 400f, s.stiffness, 0f)
        assertEquals("M3 dampingRatio=1.0", 1.0f, s.dampingRatio, 0f)
        assertTrue(
            "M3 消费：animationSpec = Motion.TabMorph",
            loginOverlay().contains("animationSpec = Motion.TabMorph"),
        )
    }

    /** M4 弹层开合：SheetSpring(Float) 与 SheetSpringOffset(IntOffset) 均 `spring(400, 1.0f)`。 */
    @Test fun `m4 sheet springs - both specs are spring 400 with 1 0 damping`() {
        val f = Motion.SheetSpring as SpringSpec<Float>
        val o = Motion.SheetSpringOffset as SpringSpec<IntOffset>
        assertEquals("M4 Float 版 stiffness=400（原 StiffnessMedium 1500）", 400f, f.stiffness, 0f)
        assertEquals("M4 Float 版 dampingRatio=1.0", 1.0f, f.dampingRatio, 0f)
        assertEquals("M4 IntOffset 版 stiffness=400（原 StiffnessMedium 1500）", 400f, o.stiffness, 0f)
        assertEquals("M4 IntOffset 版 dampingRatio=1.0", 1.0f, o.dampingRatio, 0f)
    }

    /** M5 详情卡开合：开/关/回弹/scrim 四处同一参数（下滑镜像的参数同源钉）。 */
    @Test fun `m5 detail sheet - open and settle share the same spring parameters`() {
        val settle = Motion.SheetSpring as SpringSpec<Float>
        val slide = Motion.SheetSpringOffset as SpringSpec<IntOffset>
        assertEquals("M5 开与关同一 stiffness", slide.stiffness, settle.stiffness, 0f)
        assertEquals("M5 开与关同一 dampingRatio", slide.dampingRatio, settle.dampingRatio, 0f)
        val src = mainScreen()
        assertTrue(
            "M5 开 = slideInVertically(Motion.SheetSpringOffset)（上滑入）",
            src.contains("slideInVertically(Motion.SheetSpringOffset)"),
        )
        assertTrue(
            "M5 关 = slideOutVertically(Motion.SheetSpringOffset)（同参下滑镜像）",
            src.contains("slideOutVertically(Motion.SheetSpringOffset)"),
        )
    }

    /** M7 色块淡入/空态出现（原 tween(180)）：alpha 同样走 `spring(400, 1.0f)`。 */
    @Test fun `m7 screen fade - spring 400 stiffness and 1 0 damping`() {
        val s = Motion.ScreenFade as SpringSpec<Float>
        assertEquals("M7 stiffness=400", 400f, s.stiffness, 0f)
        assertEquals("M7 dampingRatio=1.0", 1.0f, s.dampingRatio, 0f)
        assertTrue(
            "M7 消费：fadeIn(Motion.ScreenFade)",
            mainScreen().contains("fadeIn(Motion.ScreenFade)"),
        )
    }

    /** M8 按下态：TabBar 内 `tween(100, easeOutApple)` + 8% 叠层（即时反馈允许 tween）。 */
    @Test fun `m8 pressed state - tween 100 with apple easing in the tab bar`() {
        assertTrue(
            "M8 字面：tween(100, easing = Motion.easeOutApple())",
            mainScreen().contains("tween(100, easing = Motion.easeOutApple())"),
        )
        assertEquals("M8 叠层终值 8%", 0.08f, TabPressAlpha, 0f)
    }

    /**
     * M10 减弱动画：位移型过渡一律伴随 alpha——overlay 两分支（纵向 sheet / 横推）
     * 都须 fadeIn+fadeOut 与 slide 成对出现。
     * tab 过渡在 D6 保活修复后改 alpha-only（三页常驻、切页只切透明度），不再有位移分量；
     * tab 段断言改写为：alpha 由 animateFloatAsState + Motion.ScreenFade 承担，且无位移消费。
     */
    @Test fun `m10 reduced motion - every displacement transition carries alpha`() {
        val src = mainScreen()
        val tab = src.substringAfter("val scheduleAlpha by animateFloatAsState").substringBefore("// —— T-08")
        assertTrue("M10 tab 段锚点须命中（防锚点漂移后切片静默放大）", tab.length < src.length)
        assertTrue("M10 tab 过渡：alpha 由 animateFloatAsState 驱动（保活后页签不做位移）",
            tab.contains("animateFloatAsState"))
        assertTrue("M10 tab 过渡：终态取 Motion.ScreenFade", tab.contains("animationSpec = Motion.ScreenFade"))
        assertFalse("M10 tab 过渡不再消费位移（位移只剩 overlay 两分支）",
            tab.contains("slideInVertically(Motion.TabsSlide)"))

        val overlay = src.substringAfter("targetState = state.overlay,").substringBefore("label = \"overlay\",")
        val vertical = overlay.substringAfter("if (verticalSheet) {").substringBefore("} else {")
        assertTrue("M10 纵向 sheet：位移伴随 fadeIn", vertical.contains("fadeIn(Motion.ScreenFade)"))
        assertTrue("M10 纵向 sheet：位移伴随 fadeOut", vertical.contains("fadeOut(Motion.ScreenFade)"))
        val horizontal = overlay.substringAfter("} else {")
        assertTrue("M10 横推：位移伴随 fadeIn", horizontal.contains("fadeIn(Motion.ScreenFade)"))
        assertTrue("M10 横推：位移伴随 fadeOut", horizontal.contains("fadeOut(Motion.ScreenFade)"))
    }

    /** 从测试工作目录向上找主源码（与 TabBarTest 同法）。 */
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

    private fun mainScreen(): String =
        sourceOf("src/main/java/com/schedulesync/app/ui/MainScreen.kt")

    private fun loginOverlay(): String =
        sourceOf("src/main/java/com/schedulesync/app/ui/LoginOverlay.kt")
}
