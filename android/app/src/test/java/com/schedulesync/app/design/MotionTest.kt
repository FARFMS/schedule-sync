package com.schedulesync.app.design

import androidx.compose.animation.core.SpringSpec
import androidx.compose.ui.unit.IntOffset
import com.schedulesync.app.ui.TabPressAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
     * 消费形态=alpha 层：D6 保活修复后页签切换改为课表页常驻（free/settings 仍按 alpha
     * 门控）+ 透明度切换，位移不再由 tab 分支消费（原 slideInVertically(Motion.TabsSlide)
     * 消费点随保活一并移除）——token 数值断言保留，tab 消费断言改为**三页各自**的
     * animateFloatAsState 调用段钉 `animationSpec = Motion.ScreenFade`。
     * R8 N-2：全文件 contains 会被其它页/注释残留掩护——删/换任一页消费必须判红，
     * 识别器与夹具见 `guard fixtures` 测试。
     */
    @Test fun `m2 tabs slide - spring 400 stiffness and 1 0 damping`() {
        val s = Motion.TabsSlide as SpringSpec<IntOffset>
        assertEquals("M2 stiffness=400", 400f, s.stiffness, 0f)
        assertEquals("M2 dampingRatio=1.0", 1.0f, s.dampingRatio, 0f)
        val src = mainScreen()
        for (label in listOf("scheduleAlpha", "freeAlpha", "settingsAlpha")) {
            assertTrue(
                "M2 消费：$label 的 animateFloatAsState 调用段须消费 animationSpec = Motion.ScreenFade" +
                    "（按页分别钉，删/换任一页消费即红）",
                consumesScreenFade(src, label),
            )
        }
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
     * tab 过渡在 D6 保活修复后改 alpha-only（课表页常驻，free/settings 仍按 alpha 门控），
     * 不再有位移分量；tab 段断言改写为：alpha 由 animateFloatAsState + Motion.ScreenFade
     * 承担，且无位移消费。
     * R8 N-1：两锚各自唯一、存在、顺序正确——单独删除前/后锚必须判红（旧 `tab.length <
     * src.length` 只覆盖双锚齐失），夹具见 `guard fixtures` 测试。
     */
    @Test fun `m10 reduced motion - every displacement transition carries alpha`() {
        val src = mainScreen()
        val tab = sliceBetween(src, "val scheduleAlpha by animateFloatAsState", "// —— T-08")
        assertNotNull(
            "M10 tab 段两锚须各自唯一、存在、顺序正确（单独删除任一锚即红，防切片静默放大）",
            tab,
        )
        val slice = tab ?: return   // 判红分支已在上一行；此行仅为类型收窄
        assertTrue("M10 tab 过渡：alpha 由 animateFloatAsState 驱动（保活后页签不做位移）",
            slice.contains("animateFloatAsState"))
        assertTrue("M10 tab 过渡：终态取 Motion.ScreenFade", slice.contains("animationSpec = Motion.ScreenFade"))
        assertFalse("M10 tab 过渡不再消费位移（位移只剩 overlay 两分支）",
            slice.contains("slideInVertically(Motion.TabsSlide)"))
        assertFalse("M10 tab 过渡不再消费位移（出场侧同样钉住 TabsSlide）",
            slice.contains("slideOutVertically(Motion.TabsSlide)"))

        val overlay = src.substringAfter("targetState = state.overlay,").substringBefore("label = \"overlay\",")
        val vertical = overlay.substringAfter("if (verticalSheet) {").substringBefore("} else {")
        assertTrue("M10 纵向 sheet：位移伴随 fadeIn", vertical.contains("fadeIn(Motion.ScreenFade)"))
        assertTrue("M10 纵向 sheet：位移伴随 fadeOut", vertical.contains("fadeOut(Motion.ScreenFade)"))
        val horizontal = overlay.substringAfter("} else {")
        assertTrue("M10 横推：位移伴随 fadeIn", horizontal.contains("fadeIn(Motion.ScreenFade)"))
        assertTrue("M10 横推：位移伴随 fadeOut", horizontal.contains("fadeOut(Motion.ScreenFade)"))
    }

    /**
     * R8 N-1/N-2 词法级夹具：锚点切片器与按页消费识别器的判定——含合法多行正例、单独
     * 删起点锚、单独删终点锚、锚重复、锚逆序、删消费、注释诱饵、以及「其它页保留」的
     * 掩护反例。期望值独立写死（非由实现推导）；支持形态 = 当前源码的字面调用形，
     * 不冒充完整 Kotlin 解析器。
     */
    @Test fun `guard fixtures - anchor slicing and per page fade consumption recognizer`() {
        val legal = buildString {
            append("val scheduleAlpha by animateFloatAsState(\n")
            append("    targetValue = if (state.page is Page.Schedule) 1f else 0f,\n")
            append("    animationSpec = Motion.ScreenFade,\n")
            append("    label = \"scheduleAlpha\",\n")
            append(")\n")
            append("// —— T-08 §3.7.4 / §3.8 详情卡 scrim 层 ——\n")
        }
        assertNotNull(
            "合法多行正例应可切段",
            sliceBetween(legal, "val scheduleAlpha by animateFloatAsState", "// —— T-08"),
        )
        assertTrue("合法多行正例应判消费成立", consumesScreenFade(legal, "scheduleAlpha"))

        val noStart = legal.replace(
            "val scheduleAlpha by animateFloatAsState",
            "val renamedAlpha by animateFloatAsState",
        )
        assertNull(
            "单独删除起点锚须判红（返回 null）",
            sliceBetween(noStart, "val scheduleAlpha by animateFloatAsState", "// —— T-08"),
        )

        val noEnd = legal.replace("// —— T-08", "// —— other marker")
        assertNull(
            "单独删除终点锚须判红",
            sliceBetween(noEnd, "val scheduleAlpha by animateFloatAsState", "// —— T-08"),
        )

        val dupStart = legal + "val scheduleAlpha by animateFloatAsState(\n)\n"
        assertNull(
            "起点锚重复须判红",
            sliceBetween(dupStart, "val scheduleAlpha by animateFloatAsState", "// —— T-08"),
        )

        val reversed = "// —— T-08\nval scheduleAlpha by animateFloatAsState(\n)\n"
        assertNull(
            "锚逆序须判红",
            sliceBetween(reversed, "val scheduleAlpha by animateFloatAsState", "// —— T-08"),
        )

        val removed = legal.replace("    animationSpec = Motion.ScreenFade,\n", "")
        assertFalse("删除消费须判红", consumesScreenFade(removed, "scheduleAlpha"))

        val decoy = buildString {
            append("val scheduleAlpha by animateFloatAsState(\n")
            append("    targetValue = if (state.page is Page.Schedule) 1f else 0f,\n")
            append("    // animationSpec = Motion.ScreenFade,\n")
            append("    animationSpec = snap(),\n")
            append("    label = \"scheduleAlpha\",\n")
            append(")\n")
        }
        assertFalse("注释里的残留 token 不得误绿（先剥注释再判）", consumesScreenFade(decoy, "scheduleAlpha"))

        val two = buildString {
            append("val scheduleAlpha by animateFloatAsState(\n")
            append("    animationSpec = Motion.ScreenFade,\n")
            append("    label = \"scheduleAlpha\",\n")
            append(")\n")
            append("val freeAlpha by animateFloatAsState(\n")
            append("    targetValue = if (state.page is Page.Free) 1f else 0f,\n")
            append("    label = \"freeAlpha\",\n")
            append(")\n")
        }
        assertTrue("未动的页仍成立", consumesScreenFade(two, "scheduleAlpha"))
        assertFalse("被删消费的页判红（不被其它页代偿）", consumesScreenFade(two, "freeAlpha"))
    }

    /**
     * R8 N-2 识别器：在 [label] 对应的 `animateFloatAsState` 调用段（起点锚 = 声明、终点锚 =
     * 该页 label 参数；两锚须各自唯一、顺序正确）内，**先剥注释**再判是否含
     * `animationSpec = Motion.ScreenFade`。删/换该页消费、或把消费挪进注释，均判 false；
     * 其它页的消费不能代偿。支持形态 = 现有源码的字面调用形（非全 Kotlin 解析器）。
     */
    private fun consumesScreenFade(src: String, label: String): Boolean {
        val slice = sliceBetween(
            src,
            "val $label by animateFloatAsState",
            "label = \"$label\"",
        ) ?: return false
        val code = slice.replace(Regex("/\\*[\\s\\S]*?\\*/"), "").replace(Regex("//.*"), "")
        return code.contains("animationSpec = Motion.ScreenFade")
    }

    /** 锚点切片：两锚各自唯一、存在、顺序正确才返回两锚之间的文本；否则 null（调用方判红）。 */
    private fun sliceBetween(src: String, startAnchor: String, endAnchor: String): String? {
        if (countOccurrences(src, startAnchor) != 1) return null
        if (countOccurrences(src, endAnchor) != 1) return null
        val start = src.indexOf(startAnchor)
        val end = src.indexOf(endAnchor)
        if (start < 0 || end < 0 || start >= end) return null
        return src.substring(start + startAnchor.length, end)
    }

    private fun countOccurrences(src: String, needle: String): Int {
        var count = 0
        var idx = src.indexOf(needle)
        while (idx >= 0) {
            count++
            idx = src.indexOf(needle, idx + needle.length)
        }
        return count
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
