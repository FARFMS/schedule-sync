package com.schedulesync.app.ui.schedule

import android.graphics.Typeface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.design.ScheduleSyncTypography
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.design.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs

/**
 * U8（11 号方案阶段1）新钉：课块文字由 `Text` 改为 `CourseBlockCanvas` 直绘后的
 * 四项控制器修正与语义迁移的 JVM 侧证据。
 *
 * - **C1**：`StaticLayout` 缓存（构造只在组合期、同键只建一次、重组/重绘不增）；
 * - **C2**：字号/行距取自 `MaterialTheme.typography.labelSmall`（随字阶与 fontScale 走，非硬编码）；
 * - **C3**：空块不加 Canvas（源码钉：格内 Canvas 调用恰一处）；
 * - **C4**：排版与原 `Text` 等价（可用宽、行数、逐行行高/基线/行宽、省略号）；
 * - **语义**：课程格由格子 `Box` 合并语义给出课程名 + 地点，空格语义在场。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CourseBlockCanvasTest {
    @get:Rule
    val rule = createComposeRule()

    // ---------- 组合期捕获（读主题字阶 / density / 字体解析结果） ----------

    private var capturedStyle: TextStyle? = null
    private var capturedDensity: Density? = null
    private var capturedTypeface: Typeface? = null

    /** 与组件同一条 resolver 路径解析平台字体（字重/字族/字形合成同源）。 */
    @androidx.compose.runtime.Composable
    private fun resolveTypeface(style: TextStyle): Typeface? = LocalFontFamilyResolver.current
        .resolve(
            style.fontFamily,
            style.fontWeight ?: FontWeight.Normal,
            style.fontStyle ?: FontStyle.Normal,
            style.fontSynthesis ?: FontSynthesis.All,
        ).value as? Typeface

    // ---------- 钉1 · C2 视觉参数钉：字号来自字阶，随字阶与 fontScale 变 ----------

    /**
     * 字号不写死 `11.sp`（11 号参考代码的缺陷）：把主题 `labelSmall.fontSize` 改成 21sp、
     * 并把 fontScale 注成 1.5 —— 两者任一被硬编码吞掉即红。
     */
    @Test
    fun `字号取自labelSmall字阶并随fontScale缩放 - C2视觉参数钉`() {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density, 1.5f)) {
                    MaterialTheme(
                        typography = ScheduleSyncTypography.copy(
                            labelSmall = ScheduleSyncTypography.labelSmall.copy(fontSize = 21.sp),
                        ),
                    ) {
                        capturedStyle = MaterialTheme.typography.labelSmall
                        capturedDensity = LocalDensity.current
                        capturedTypeface = resolveTypeface(capturedStyle!!)
                    }
                }
            }
        }
        rule.waitForIdle()

        val style = capturedStyle!!
        val density = capturedDensity!!
        assertEquals("夹具须生效（否则本钉空转）", 21f, style.fontSize.value, 0.01f)
        assertEquals("夹具须生效（fontScale=1.5）", 1.5f, density.fontScale, 0.001f)

        val paint = courseBlockTextPaint(style, Color.Black, density, capturedTypeface)
        // 期望值独立取数：字面 21sp 经同一 LocalDensity 换算（含 Android 非线性字号缩放），
        // 不复用被测函数 —— 写死 11.sp 或不走 fontScale 都会落到别的值上
        val expected = with(density) { 21.sp.toPx() }
        val hardcoded = with(density) { 11.sp.toPx() }
        val noScale = with(Density(density.density, 1f)) { 21.sp.toPx() }
        println(
            "[U8字号] fontSize=${style.fontSize}(type=${style.fontSize.type}) density.density=${density.density} " +
                "fontScale=${density.fontScale} 期望=$expected 硬编码11sp=$hardcoded 不缩放=$noScale " +
                "paint.textSize=${paint.textSize}",
        )
        assertEquals(
            "textSize 必须 = 主题 labelSmall 字号（21sp）经 LocalDensity 换算的结果",
            expected, paint.textSize, 0.01f,
        )
        assertNotEquals(
            "不得写死 11.sp（写死即拿不到主题字阶）",
            hardcoded, paint.textSize, 0.01f,
        )
        assertNotEquals(
            "字号必须随 fontScale 缩放（忽略 fontScale 即拿不到缩放值）",
            noScale, paint.textSize, 0.01f,
        )
        assertTrue("夹具判别力：三种取值必须互不相同", expected != hardcoded && expected != noScale)
        // 源码钉：接线取字阶、文件内无 11.sp 字面量
        val src = courseBlockSource()
        assertTrue(
            "组件必须从 MaterialTheme.typography.labelSmall 取字号（C2）",
            src.contains("MaterialTheme.typography.labelSmall"),
        )
        assertFalse(
            "CourseBlockCanvas.kt 内不得出现任何 sp 字面量（字号必须取字阶）",
            Regex("""\d+\.sp""").containsMatchIn(src),
        )
        assertTrue("组件须调用同一 paint 工厂（防测试与实现分叉）", src.contains("courseBlockTextPaint("))
    }

    // ---------- 钉2 · C1 缓存钉：同键只构建一次，改键才重建 ----------

    @Test
    fun `StaticLayout同键反复取用只构建一次改键才重建 - C1缓存钉`() {
        val density = Density(2.75f)
        val style = ScheduleSyncTypography.labelSmall
        val lineHeightPx = with(density) { style.lineHeight.toPx() }
        val paint = courseBlockTextPaint(style, Color.Black, density, null)
        val cache = CourseBlockLayoutCache()
        CourseBlockCanvasTrace.reset()

        val first = cache.layoutFor("高等数学\n教301", 240, lineHeightPx, paint)
        assertEquals("首次取用构建 1 次", 1, CourseBlockCanvasTrace.builds)
        repeat(100) {
            assertSame(
                "同键（文本/宽度/行高/Paint）必须复用同一 StaticLayout 实例",
                first, cache.layoutFor("高等数学\n教301", 240, lineHeightPx, paint),
            )
        }
        assertEquals("同键 100 次取用仍只构建 1 次（不得每帧重建）", 1, CourseBlockCanvasTrace.builds)

        cache.layoutFor("大学英语", 240, lineHeightPx, paint)
        assertEquals("换文本 → 重建 1 次", 2, CourseBlockCanvasTrace.builds)
        cache.layoutFor("大学英语", 260, lineHeightPx, paint)
        assertEquals("换可用宽度 → 重建 1 次", 3, CourseBlockCanvasTrace.builds)
        cache.layoutFor("大学英语", 260, lineHeightPx + 4f, paint)
        assertEquals("换行高 → 重建 1 次", 4, CourseBlockCanvasTrace.builds)
        val other = courseBlockTextPaint(style, Color.White, density, null)
        cache.layoutFor("大学英语", 260, lineHeightPx + 4f, other)
        assertEquals("换 Paint（颜色/字号来源变了）→ 重建 1 次", 5, CourseBlockCanvasTrace.builds)
    }

    // ---------- 钉3 · C1 组件钉：重组时组合体重复执行，但构建数不增 ----------

    private val useAltModifier = mutableStateOf(false)
    private val blockColor = mutableStateOf(Color.Black)

    @Test
    fun `重组时组合体重复执行而StaticLayout不重建 - C1组件钉`() {
        CourseBlockCanvasTrace.reset()
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                // 读一个只影响外层布局参数的状态：切换 modifier 类型 → 组合体必然重跑，
                // 但课块的缓存键（文本/宽度/行高/Paint）一个都不变 —— 正是 C1 要钉的场景
                val alt = useAltModifier.value
                Box(Modifier.size(140.dp, 52.dp)) {
                    CourseBlockCanvas(
                        courseName = "高等数学",
                        location = "教301",
                        textColor = blockColor.value,
                        modifier = if (alt) Modifier.fillMaxWidth().height(52.dp)
                        else Modifier.fillMaxSize(),
                    )
                }
            }
        }
        rule.waitForIdle()

        val runs0 = CourseBlockCanvasTrace.bodyRuns
        val builds0 = CourseBlockCanvasTrace.builds
        assertTrue(
            "接线活性：须已组合并构建（bodyRuns=$runs0, builds=$builds0）",
            runs0 >= 1 && builds0 >= 1,
        )

        useAltModifier.value = true
        rule.waitForIdle()
        assertTrue(
            "重组确已发生（bodyRuns 须增长，否则本钉空转）：$runs0 → ${CourseBlockCanvasTrace.bodyRuns}",
            CourseBlockCanvasTrace.bodyRuns > runs0,
        )
        assertEquals(
            "无键变化的重组不得重建 StaticLayout（C1：禁止每帧重建）",
            builds0, CourseBlockCanvasTrace.builds,
        )

        blockColor.value = Color.White
        rule.waitForIdle()
        assertTrue(
            "键（颜色）变化须重建——证明构建计数有判别力（builds $builds0 → ${CourseBlockCanvasTrace.builds}）",
            CourseBlockCanvasTrace.builds > builds0,
        )
    }

    // ---------- 钉4 · 源码钉：构造点不在 draw lambda 内 / 空块不加 Canvas ----------

    @Test
    fun `StaticLayout构造不在draw lambda内且空块不加Canvas - 源码钉`() {
        val src = courseBlockSource()
        assertEquals(
            "StaticLayout 构造点全文件恰 1 处",
            1, src.split("StaticLayout.Builder").size - 1,
        )
        val builderAt = src.indexOf("StaticLayout.Builder")
        assertTrue(
            "构造点须在组件函数之前（即组合期缓存里，不在 Canvas {} 绘制 lambda 内）",
            builderAt in 0 until src.indexOf("fun CourseBlockCanvas("),
        )
        assertTrue("组件须用 remember 持有缓存", src.contains("remember { CourseBlockLayoutCache() }"))
        val layoutForAt = src.indexOf("cache.layoutFor(")
        val canvasAt = src.indexOf("Canvas(modifier.onSizeChanged")
        assertTrue("组件须在组合期经缓存取布局（layoutFor 接线必须存在）", layoutForAt >= 0)
        assertTrue(
            "layoutFor 调用须在 Canvas 绘制 lambda 之前（构造只在组合期）",
            layoutForAt in 0 until canvasAt,
        )
        // 行距接线：字阶 lineHeight 折进 StaticLayout 的 lineSpacing（只补足不压缩）
        assertTrue(
            "行距接线：以 lineSpacingExtra(...) 喂 setLineSpacing",
            src.contains(".setLineSpacing(lineSpacingExtra(lineHeightPx, paint), 1f)"),
        )
        assertTrue(
            "行距增量 = 字阶行高 − 字体自然行高（且不为负）",
            src.contains("lineHeightPx - (fm.descent - fm.ascent)") &&
                src.contains("coerceAtLeast(0f)"),
        )
        val drawRegion = src.substringAfter("Canvas(modifier.onSizeChanged", missingDelimiterValue = "")
        assertFalse("draw lambda 内不得出现构造/测量字样", drawRegion.contains("StaticLayout.Builder"))
        assertFalse(
            "draw lambda 内也不得调用布局构造函数（只允许读缓存）",
            drawRegion.contains("buildCourseBlockLayout("),
        )
        assertTrue("draw lambda 只做直绘", drawRegion.contains("layout.draw(") || drawRegion.contains(".draw(this)"))
        // C4 起笔几何：左缘 6dp（原 padding(horizontal = 6.dp)）+ 垂直居中（原 Alignment.CenterStart）
        assertTrue("draw 内按 6dp 起笔（水平内距与原 Text 一致）", drawRegion.contains("translate(hPadPx"))
        assertTrue("draw 内按行盒高垂直居中（与原 CenterStart 观感一致）", drawRegion.contains("size.height - textLayout.height"))

        // C3：空块不加 Canvas（77 格大多为空，空 Canvas 节点纯增成本）
        val grid = weekGridSourceForU8()
        assertEquals(
            "格内 Canvas 调用恰 1 处（只在课程块分支；空格保持 Box 背景，C3 选 (a)）",
            1, grid.split("Canvas(").size - 1,
        )
        assertFalse("不得引入 11 号的 EmptyCourseBlockCanvas（空格不建节点）", grid.contains("EmptyCourseBlockCanvas"))
    }

    // ---------- 钉11 · R1/I-1 行高换算：与上游 resolveLineHeightInPx 同口径 ----------

    /**
     * 独立转写：Compose ui-text-android 1.11.0 `SpannableExtensions.android.kt:225-250`
     * 的 `resolveLineHeightInPx` —— 按上游原始行逐分支转写（Sp 线性/非线性、Em、Unspecified→NaN），
     * **不调用被测生产函数**，作为行高请求值的对拍基准。
     */
    private fun upstreamResolveLineHeightInPx(
        lineHeight: TextUnit,
        contextFontSize: Float,
        density: Density,
    ): Float = when (lineHeight.type) {
        TextUnitType.Sp ->
            if (!(density.fontScale > 1.05f)) {
                with(density) { lineHeight.toPx() }
            } else {
                val fontSizeSp = with(density) { contextFontSize.toSp() }
                lineHeight.value / fontSizeSp.value * contextFontSize
            }
        TextUnitType.Em -> lineHeight.value * contextFontSize
        else -> Float.NaN
    }

    /**
     * R1/I-1：行高换算对拍 —— fontScale 1.0/1.5/2.0 × 默认字阶与主题字号变更，
     * 逐格与上游算法独立转写对拍；非线性区另设「不得退化为直换 toPx」的单点判别断言
     * （旧口径 = 直换 toPx，在此判红）；非法输入防除零/NaN。
     */
    @Test
    fun `行高换算与上游resolveLineHeightInPx同口径且非线性区不退化 - 钉11`() {
        val styleCases = listOf(
            "默认labelSmall" to ScheduleSyncTypography.labelSmall,
            "主题字号变更21/30" to ScheduleSyncTypography.labelSmall
                .copy(fontSize = 21.sp, lineHeight = 30.sp),
        )
        val mismatches = mutableListOf<String>()
        for (fontScale in listOf(1.0f, 1.5f, 2.0f)) {
            for ((label, style) in styleCases) {
                val density = Density(2.75f, fontScale)
                val ctxPx = with(density) { style.fontSize.toPx() }
                val expected = upstreamResolveLineHeightInPx(style.lineHeight, ctxPx, density)
                val actual = courseBlockLineHeightPx(style, density)
                val direct = with(density) { style.lineHeight.toPx() }
                println(
                    "[U8行高] fontScale=$fontScale $label ctxPx=$ctxPx " +
                        "上游=$expected 实测=$actual 直换toPx=$direct",
                )
                if (expected.isNaN()) {
                    if (actual != 0f) {
                        mismatches += "$fontScale/$label：上游 NaN（非法输入）须落 0f，实测=$actual"
                    }
                } else if (abs(expected - actual) > 0.01f) {
                    mismatches += "$fontScale/$label：与上游算法分歧 上游=$expected 实测=$actual"
                }
                // 单点判别力：非线性区（fontScale>1.05）不得退化为旧口径「直换 toPx」
                if (fontScale > 1.05f && abs(actual - direct) <= 0.01f) {
                    mismatches += "$fontScale/$label：非线性区退化为直换 toPx=$direct（I-1 旧口径）"
                }
            }
        }
        // Em 分支：上游 = lineHeight.value × contextFontSize
        run {
            val density = Density(2.75f, 1.5f)
            val style = ScheduleSyncTypography.labelSmall.copy(lineHeight = 1.2.em)
            val ctxPx = with(density) { style.fontSize.toPx() }
            val expected = upstreamResolveLineHeightInPx(style.lineHeight, ctxPx, density)
            val actual = courseBlockLineHeightPx(style, density)
            println("[U8行高] Em分支 ctxPx=$ctxPx 上游=$expected 实测=$actual")
            if (abs(expected - actual) > 0.01f) {
                mismatches += "Em 分支：上游=$expected 实测=$actual"
            }
        }
        // 防除零/非法值：未指定与字号 0 都不得产出 NaN/Inf/负值
        val guardCases = listOf(
            "lineHeight未指定" to ScheduleSyncTypography.labelSmall
                .copy(lineHeight = TextUnit.Unspecified),
            "fontSize未指定" to ScheduleSyncTypography.labelSmall
                .copy(fontSize = TextUnit.Unspecified),
            "fontSize=0" to ScheduleSyncTypography.labelSmall.copy(fontSize = 0.sp),
        )
        for ((label, style) in guardCases) {
            val v = courseBlockLineHeightPx(style, Density(2.75f, 2.0f))
            if (!v.isFinite() || v < 0f) {
                mismatches += "$label：非法输入须落非负有限值，实测=$v"
            }
        }
        assertTrue("钉11 差项（0 项为过）：\n" + mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    // ---------- 钉12 · R1/I-1 组件接线：组件实际请求的行高与参考 Text 同环境对拍 ----------

    /**
     * 真实组合生产组件 [CourseBlockCanvas] + 参考 `Text`（原实现）于同一环境，
     * 在 fontScale 1.5/2.0 与主题字号变更三步下，读取组件在真实构建边界记录的
     * 行高请求值（[CourseBlockCanvasTrace.lastBuildLineHeightPx]），与参考 Text 的
     * 实测基线距、上游算法独立转写三方对拍；非线性区同时断言不退化为直换 toPx。
     */
    @Test
    fun `组件行距请求与参考Text同环境对拍1_5与2_0与主题字号 - 钉12`() {
        CourseBlockCanvasTrace.reset()
        val fontScaleState = mutableStateOf(1.5f)
        val bigTypeState = mutableStateOf(false)
        val refText = "高等数学\n教301"
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, fontScaleState.value),
                ) {
                    val typo = if (bigTypeState.value) {
                        ScheduleSyncTypography.copy(
                            labelSmall = ScheduleSyncTypography.labelSmall
                                .copy(fontSize = 21.sp, lineHeight = 30.sp),
                        )
                    } else {
                        ScheduleSyncTypography
                    }
                    MaterialTheme(typography = typo) {
                        capturedStyle = MaterialTheme.typography.labelSmall
                        capturedDensity = LocalDensity.current
                        Column {
                            // 参考侧：原实现的真实 Text（同一密度/字阶/环境）。
                            // 注：本环境字体度量失真（单行行盒 ≈36-38px，远超字阶 24px），
                            // 若盒子高 52px 会被环境按可用高度吞掉第二行 —— 参考盒给足高度，
                            // 只取基线距（行距），不取盒高。
                            Box(Modifier.size(140.dp, 200.dp)) {
                                Text(
                                    refText,
                                    Modifier
                                        .align(Alignment.CenterStart)
                                        .padding(horizontal = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.Black,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            // 被测侧：真实生产组件
                            Box(Modifier.size(140.dp, 52.dp)) {
                                CourseBlockCanvas(
                                    courseName = "高等数学",
                                    location = "教301",
                                    textColor = Color.Black,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }

        val mismatches = mutableListOf<String>()
        fun step(name: String) {
            rule.waitForIdle()
            val style = capturedStyle!!
            val density = capturedDensity!!
            val node = rule.onNodeWithText(refText, useUnmergedTree = true).fetchSemanticsNode()
            val action = node.config[SemanticsActions.GetTextLayoutResult].action
            assertNotNull("参考 Text 须挂 GetTextLayoutResult", action)
            val results = mutableListOf<TextLayoutResult>()
            action!!.invoke(results)
            assertTrue("参考 Text 须取到布局结果", results.isNotEmpty())
            val ref = results.first()
            val refLines: Int = ref.lineCount
            val refSpacing: Float =
                if (refLines >= 2) (ref.getLineBaseline(1) - ref.getLineBaseline(0)).toFloat() else -1f
            val ours = CourseBlockCanvasTrace.lastBuildLineHeightPx
            val ctxPx = with(density) { style.fontSize.toPx() }
            val upstream = upstreamResolveLineHeightInPx(style.lineHeight, ctxPx, density)
            val direct = with(density) { style.lineHeight.toPx() }
            println(
                "[U8组件行高] $name refLines=$refLines ref基线距=$refSpacing 组件请求=$ours 上游=$upstream " +
                    "直换toPx=$direct builds=${CourseBlockCanvasTrace.builds} " +
                    "refSize=${ref.size} textLen=${ref.layoutInput.text.length} " +
                    "maxLines=${ref.layoutInput.maxLines} " +
                    "constraints=${ref.layoutInput.constraints} " +
                    "inDensity=${ref.layoutInput.density} " +
                    "codes=${ref.layoutInput.text.map { it.code }}",
            )
            // 平台 StaticLayout 直探：同一字符串/字号/宽度下平台侧行数（判别 Compose 段落 vs 环境）
            val probePaint = android.text.TextPaint().apply { textSize = ctxPx }
            val probeLayout = android.text.StaticLayout.Builder
                .obtain(ref.layoutInput.text, 0, ref.layoutInput.text.length, probePaint, 128)
                .build()
            println(
                "[U8组件行高] $name 平台probeLines=${probeLayout.lineCount} " +
                    "probeH=${probeLayout.height} ctxPx=$ctxPx",
            )
            if (refLines < 2) mismatches += "$name：参考行数=$refLines（显式换行应≥2）"
            if (ours == 0f) mismatches += "$name：组件未构建布局（快照未写入）"
            if (abs(ours - upstream) > 0.01f) {
                mismatches += "$name：组件请求≠上游 上游=$upstream 实测=$ours"
            }
            if (refLines >= 2 && abs(refSpacing - ours) > 0.5f) {
                mismatches += "$name：与参考 Text 基线距分歧 ref=$refSpacing 组件=$ours"
            }
            if (density.fontScale > 1.05f && abs(ours - direct) <= 0.01f) {
                mismatches += "$name：非线性区退化为直换 toPx=$direct（I-1 旧口径）"
            }
        }

        step("fontScale=1.5 默认字阶")
        fontScaleState.value = 2.0f
        step("fontScale=2.0 默认字阶")
        fontScaleState.value = 1.5f
        bigTypeState.value = true
        step("fontScale=1.5 主题字号21/30")

        // 组件接线源码钉：组件组合期必须调用生产换算函数（最后一跳的源码面）
        assertTrue(
            "组件必须以 courseBlockLineHeightPx(style, density) 接线行高（I-1）",
            courseBlockSource().contains("courseBlockLineHeightPx(style, density)"),
        )
        assertTrue("钉12 差项（0 项为过）：\n" + mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    // ---------- 钉13 · R1/I-2 fallback 行距开关：API 守卫 + 启用值接线（源码钉） ----------

    /**
     * I-2：`useLineSpacingFromFallbacks` 原实现未设置（Builder 默认 false），与原 `Text` 侧
     * （Compose `TextLayout.android.kt` fallbackLineSpacing=true 实传 true）确定性相反。
     * minSdk=26 → 调用必须有 `Build.VERSION.SDK_INT >= 28` 守卫（运行时行为面由
     * [CourseBlockFallbackGuardTest] 在 SDK26 沙箱取证）；此处钉「启用值 true + 守卫存在 + 守卫先于调用」。
     */
    @Test
    fun `fallback行距开关API28守卫且启用true - 钉13`() {
        val src = courseBlockSource()
        val callIdx = src.indexOf("setUseLineSpacingFromFallbacks")
        assertTrue("须调用 setUseLineSpacingFromFallbacks（原实现缺失该开关）", callIdx >= 0)
        assertTrue(
            "启用值须为 true（与 Compose fallbackLineSpacing=true 同口径）",
            src.contains("setUseLineSpacingFromFallbacks(true)"),
        )
        assertFalse(
            "不得启用 false（与原 Text 的 true 口径相反）",
            src.contains("setUseLineSpacingFromFallbacks(false)"),
        )
        val guardIdx = src.indexOf("Build.VERSION.SDK_INT >= 28")
        assertTrue("API28 守卫须存在（minSdk26 不得调用不可用 API）", guardIdx >= 0)
        assertTrue("守卫须先于 fallback 开关调用（守卫包住调用）", guardIdx < callIdx)
    }

    // ---------- 钉15 · R1/I-3 组件色源最后一跳：传入 textColor → 真正创建的画笔 ----------

    /**
     * I-3：钉6/钉8/钉7 只钉住「纯函数本体 + WeekGrid 色源接线 + 工厂吃色」，
     * 组件内部把哪个值喂给工厂此前无钉（实参换成固定错误色不会红任何既有钉）。
     * 本钉真实组合生产组件 [CourseBlockCanvas]，读取构建边界快照（最近构建所用画笔颜色）：
     * 期望色在此独立给定（非黑非白），把组件实参换成任何固定色都会分歧 → 判红。
     */
    @Test
    fun `组件传入textColor落进真正创建的画笔 - 组件色源最后一跳钉`() {
        CourseBlockCanvasTrace.reset()
        val given = Color(0xFF123456)
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                Box(Modifier.size(140.dp, 52.dp)) {
                    CourseBlockCanvas(
                        courseName = "高等数学",
                        location = "教301",
                        textColor = given,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        rule.waitForIdle()
        assertTrue(
            "接线活性：组件须已构建布局（builds=${CourseBlockCanvasTrace.builds}）",
            CourseBlockCanvasTrace.builds >= 1,
        )
        assertEquals(
            "组件实际传入的 textColor 必须落进真正创建并用于布局的画笔（I-3 最后一跳）",
            given.toArgb(), CourseBlockCanvasTrace.lastBuildColor,
        )
    }

    // ---------- 钉16 · R1/I-4 组件宽度接线：测量宽 → 布局可用宽（扣两侧 6dp） ----------

    /**
     * I-4：钉5 的可用宽在测试内自算喂给工厂，组件自身 `widthPx - 2*hPadPx` 接线曾无钉。
     * 本钉真实组合生产组件，读取构建边界快照（最近构建的布局宽度）—— 少扣一侧（如
     * `widthPx - hPadPx`）会使快照与规格值（格宽 − 2×6dp，独立取数、不喂被测组件）分歧 → 判红。
     */
    @Test
    fun `组件测量宽扣两侧6dp后进入布局构建 - 组件宽度接线钉`() {
        CourseBlockCanvasTrace.reset()
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                capturedDensity = LocalDensity.current
                Box(Modifier.size(140.dp, 52.dp)) {
                    CourseBlockCanvas(
                        courseName = "高等数学",
                        location = "教301",
                        textColor = Color.Black,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        rule.waitForIdle()
        val density = capturedDensity!!
        // 期望按 C4 规格独立取数：格宽 − 2×6dp（实际值来自组件真实构建边界，非测试自算喂入）
        val cellPx = with(density) { 140.dp.roundToPx() }
        val expected = cellPx - 2 * with(density) { CourseBlockHPad.roundToPx() }
        assertTrue(
            "接线活性：组件须已构建布局（builds=${CourseBlockCanvasTrace.builds}）",
            CourseBlockCanvasTrace.builds >= 1,
        )
        assertEquals(
            "组件实测宽必须扣两侧 6dp 后进入布局构建（少扣一侧即红，I-4）",
            expected, CourseBlockCanvasTrace.lastBuildWidthPx,
        )
    }

    // ---------- 钉5 · C4 排版等价：与原 Text 的约束/行数/行高/行宽/省略号逐项对齐 ----------

    private data class Case(val label: String, val text: String, val expectEllipsis: Boolean = false)

    private val cases = listOf(
        Case("单行课名", "高等数学"),
        Case("课名+地点两行", "高等数学\n教301"),
        // R1/M-2：本环境文本不换行（度量被模拟），本用例为「同环境长文本对拍」，
        // 不声称已验证真实两行省略；expectEllipsis 语义见 checkCase —— 环境可触发时
        // 断言两侧同样省略，不可触发时走显式降级断言（省略语义由钉10 参数钉 + 真机承接）
        Case("长文本同环境对拍（JVM不换行）", "高等数学与基础分析综合课程进阶专题".repeat(30), expectEllipsis = true),
    )

    /** 取参考 `Text` 的布局结果（原实现的排版口径）。 */
    private fun referenceLayout(text: String, cellW: Dp, cellH: Dp): Pair<TextLayoutResult, Density> {
        var density: Density? = null
        var style: TextStyle? = null
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                density = LocalDensity.current
                style = MaterialTheme.typography.labelSmall
                Box(Modifier.size(cellW, cellH)) {
                    Text(
                        text,
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(horizontal = 6.dp),
                        style = style!!,
                        color = Color.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        rule.waitForIdle()
        val node = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val action = node.config[SemanticsActions.GetTextLayoutResult].action
        assertNotNull("参考 Text 须挂 GetTextLayoutResult", action)
        val results = mutableListOf<TextLayoutResult>()
        action!!.invoke(results)
        assertTrue("参考 Text 须取到布局结果", results.isNotEmpty())
        return results.first() to density!!
    }

    /**
     * C4 排版等价：与原 `Text` 的排版口径逐项对照（同一 Robolectric 文本测量环境下取参考值）。
     *
     * 先收集全部差项再一次性断言（保证每个用例都跑到、诊断输出完整），比对项：
     * 测量约束（格宽 − 2×6dp）、行数（maxLines=2）、逐行行顶/行底/行宽/基线/左缘、省略号行为。
     */
    /**
     * 逐用例执行（每个 @Test 只跑一个用例：Compose 测试规则只允许一次 setContent，
     * 参考 `Text` 与 Canvas 布局必须在同一次组合里取值才是同一环境）。
     */
    private fun checkCase(c: Case) {
        val mismatches = mutableListOf<String>()
        fun diff(label: String, expected: Any?, actual: Any?) {
            if (expected != actual) mismatches += "$label：ref=$expected ours=$actual"
        }

            val (ref, density) = referenceLayout(c.text, cellW = 140.dp, cellH = 52.dp)
            val style = ScheduleSyncTypography.labelSmall
            val paint = courseBlockTextPaint(style, Color.Black, density, null)
            val hPadPx = with(density) { CourseBlockHPad.roundToPx() }
            val cellPx = with(density) { 140.dp.roundToPx() }
            val available = cellPx - 2 * hPadPx
            val lineHeightPx = with(density) { style.lineHeight.toPx() }
            val ours = buildCourseBlockLayout(c.text, available, lineHeightPx, paint)

            diff(
                "[${c.label}] 测量约束 = 格宽 − 2×6dp",
                ref.layoutInput.constraints.maxWidth, available,
            )
            diff("[${c.label}] 行数（maxLines=2 口径）", ref.lineCount, ours.lineCount)
            diff("[${c.label}] 布局宽 = 可用宽", available, ours.width)
            // 首行起点：左对齐（左缘 0）+ 行顶 0 + 首行基线与参考一致
            diff("[${c.label}] 首行行顶 = 0", 0f, ref.getLineTop(0))
            diff("[${c.label}] 首行行顶 = 0（Canvas 侧）", 0f, ours.getLineTop(0).toFloat())
            diff(
                "[${c.label}] 首行基线（行盒内文字位置）",
                ref.getLineBaseline(0), ours.getLineBaseline(0).toFloat(),
            )
            for (i in 0 until minOf(ref.lineCount, ours.lineCount)) {
                diff(
                    "[${c.label}] 第 $i 行行宽（字号/字距/字重同源）",
                    ref.getLineRight(i) - ref.getLineLeft(i),
                    ours.getLineRight(i) - ours.getLineLeft(i),
                )
                diff("[${c.label}] 第 $i 行左缘 = 0（左对齐）", 0f, ours.getLineLeft(i))
                // 行高下界不变式：任何一侧的行盒都不得低于字阶行高（16sp）
                if (ref.getLineBottom(i) - ref.getLineTop(i) < lineHeightPx) {
                    mismatches += "[${c.label}] 参考第 $i 行行盒低于字阶行高：" +
                        "${ref.getLineBottom(i) - ref.getLineTop(i)} < $lineHeightPx"
                }
                if (ours.getLineBottom(i) - ours.getLineTop(i) < lineHeightPx) {
                    mismatches += "[${c.label}] Canvas 第 $i 行行盒低于字阶行高：" +
                        "${ours.getLineBottom(i) - ours.getLineTop(i)} < $lineHeightPx"
                }
            }
            // 参考侧行距钉：多行时基线间距必须 = 字阶行高（证明参考 Text 确实按 lineHeight 排）
            if (ref.lineCount >= 2) {
                diff(
                    "[${c.label}] 参考行距 = 字阶行高（基线间距）",
                    lineHeightPx, ref.getLineBaseline(1) - ref.getLineBaseline(0),
                )
                // Canvas 侧行距 ≥ 字阶行高（下界）；与参考逐像素相等在 Robolectric 不可比：
                // 本环境 Paint.fontMetrics 全 0、单字符 1px，Compose 与 StaticLayout 各自的
                // 行高推导路径都会拿到失真的字体度量 —— 逐像素等价由真机目检承接（报告 §C4）。
                if (ours.getLineBaseline(1).toFloat() - ours.getLineBaseline(0) < lineHeightPx) {
                    mismatches += "[${c.label}] Canvas 行距低于字阶行高"
                }
            }
            val refEllipsized = ref.lineCount >= 2 && ref.isLineEllipsized(ref.lineCount - 1)
            val ourEllipsized =
                ours.lineCount >= 2 && ours.getEllipsisCount(ours.lineCount - 1) > 0
            diff("[${c.label}] 省略号行为", refEllipsized, ourEllipsized)
            if (c.expectEllipsis) {
                // R1/M-2：expectEllipsis 接到断言上（原先只进 println）
                if (refEllipsized) {
                    // 环境可触发省略：参考已省略 → 本实现必须同样省略
                    diff("[${c.label}] expectEllipsis：参考已省略须同省略", true, ourEllipsized)
                } else {
                    // 显式降级：本环境不换行（[U8省略] 打印可复核），两侧须同为未省略
                    // （不得出现幽灵省略号）；截断语义由钉10 参数钉 + 真机目检承接
                    diff("[${c.label}] expectEllipsis 环境降级：两侧均未省略", false, ourEllipsized)
                }
            }
            println(
                "[U8省略] ${c.label}: ref(lineCount=${ref.lineCount} ell=" +
                    "${if (ref.lineCount >= 2) ref.isLineEllipsized(ref.lineCount - 1) else null}) " +
                    "ours(lineCount=${ours.lineCount} ell=${ours.getEllipsisCount(ours.lineCount - 1)}) " +
                    "chars=${c.text.length} avail=$available" +
                    if (c.expectEllipsis && !refEllipsized) {
                        " —— 本环境文本不换行（度量被模拟），省略号用例在 JVM 不可触发，" +
                            "由源码钉（setMaxLines + TruncateAt.END）与真机目检承接"
                    } else "",
            )

            val fm = paint.fontMetrics
            val probeNoPad = android.text.StaticLayout.Builder
                .obtain(c.text, 0, c.text.length, paint, available)
                .setIncludePad(false).build()
            val probePad = android.text.StaticLayout.Builder
                .obtain(c.text, 0, c.text.length, paint, available)
                .setIncludePad(true).build()
            val probeNoSpacing = android.text.StaticLayout.Builder
                .obtain(c.text, 0, c.text.length, paint, available)
                .setLineSpacing(0f, 1f).build()
            println(
                "[U8字体度量] ${c.label}: textSize=${paint.textSize} fm(ascent=${fm.ascent} " +
                    "descent=${fm.descent} top=${fm.top} bottom=${fm.bottom}) " +
                    "probeNoPadH=${probeNoPad.height} probePadH=${probePad.height} " +
                    "probeNoSpacingH=${probeNoSpacing.height} lineH=$lineHeightPx oursH=${ours.height}",
            )
            println(
                "[U8排版] ${c.label}: density=${density.density}/${density.fontScale} avail=$available " +
                    "ref(lines=${ref.lineCount}, top0=${ref.getLineTop(0)}, bottom0=${ref.getLineBottom(0)}, " +
                    "base0=${ref.getLineBaseline(0)}, w0=${ref.getLineRight(0) - ref.getLineLeft(0)}) " +
                    "ours(lines=${ours.lineCount}, top0=${ours.getLineTop(0)}, bottom0=${ours.getLineBottom(0)}, " +
                    "base0=${ours.getLineBaseline(0)}, w0=${ours.getLineRight(0) - ours.getLineLeft(0)}, " +
                    "ell=${ours.getEllipsisCount(ours.lineCount - 1)})",
            )
        assertTrue("排版等价差项（0 项为过）：\n" + mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    @Test
    fun `Canvas排版与原Text逐项等价 - 单行课名 - C4`() = checkCase(cases[0])

    @Test
    fun `Canvas排版与原Text逐项等价 - 课名与地点两行 - C4`() = checkCase(cases[1])

    @Test
    fun `Canvas排版与原Text逐项等价 - 长文本同环境对拍 - C4`() = checkCase(cases[2])

    // ---------- 钉6 · 颜色链路：paint 颜色 = 传入的 A-07 对比度色 ----------

    @Test
    fun `paint颜色取传入对比度色且8色板全部达标 - 颜色钉`() {
        val density = Density(2.75f)
        val style = ScheduleSyncTypography.labelSmall
        SchedulesyncDefaults.CoursePalette.forEachIndexed { i, bg ->
            val expected = courseBlockTextColor(bg)
            val paint = courseBlockTextPaint(style, expected, density, null)
            assertEquals("色 $i：paint 须吃进 WeekGrid 传入的对比度色", expected.toArgb(), paint.color)
            assertTrue(
                "色 $i：paint 色对色板底对比 ${contrastRatio(expected, bg)} 须 ≥4.5:1",
                contrastRatio(expected, bg) >= 4.5,
            )
        }
        // 接线钉：WeekGrid 把 courseBlockTextColor(blockBg) 传给 CourseBlockCanvas（算色与选色不动）
        val grid = weekGridSourceForU8()
        assertTrue(
            "WeekGrid 须以 courseBlockTextColor(blockBg) 作为 CourseBlockCanvas 的 textColor（A-07 接线不换色源）",
            grid.contains("textColor = courseBlockTextColor(blockBg)"),
        )
        assertTrue("色板选色逻辑保持不变", grid.contains("SchedulesyncDefaults.CoursePalette[paletteIdx]"))
    }

    // ---------- 钉7 · 语义迁移：课程名+地点由格子 Box 提供，空格语义在场 ----------

    private var clockState = mutableStateOf(
        Clock.fixed(Instant.parse("2026-09-28T03:00:00Z"), ZoneOffset.UTC),
    )

    private fun course(id: Long, name: String, day: Int, ps: Int, pe: Int, colorIndex: Int, location: String?) =
        CourseEntity(
            id = id, name = name, teacher = null, location = location, note = null,
            dayOfWeek = day, periodStart = ps, periodEnd = pe,
            weekKind = "every", weekStart = null, weekEnd = null,
            colorIndex = colorIndex, colorLocked = false,
            term = "2026秋", source = "local", lastModified = "2026-09-28T00:00:00Z",
        )

    private fun setGrid(courses: List<CourseEntity>) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                WeekGrid(
                    courses = courses,
                    today = LocalDate.of(2026, 9, 28),
                    displayMonday = LocalDate.of(2026, 9, 28),
                    clock = clockState.value,
                    onTapCourse = {},
                    onTapEmpty = { _, _ -> },
                    onDragCommit = { _, _, _ -> },
                    onDragStart = {},
                )
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `课程格合并语义含课名与地点且空格语义在场 - 语义钉`() {
        setGrid(
            listOf(
                course(7, "高等数学", 1, 3, 3, 0, "教301"),
                course(8, "大学英语", 2, 5, 5, 1, null),
            ),
        )
        // 有地点 / 无地点两种口径
        rule.onNodeWithContentDescription("高等数学，教301").assertExists()
        rule.onNodeWithContentDescription("大学英语").assertExists()
        // 空格语义在场（视口内每个空格都带同一句描述 → 断言存在且覆盖当日第 1 节）
        assertTrue(
            "空格须带「空格，点击添加课程」描述（视口内非 0 个）",
            rule.onAllNodesWithContentDescription("空格，点击添加课程")
                .fetchSemanticsNodes().isNotEmpty(),
        )
        rule.onNodeWithTag("${GridCellTag}_1_1").assertExists()
        // Text 节点已被 Canvas 取代（同一字符串不再以文本语义出现）
        assertEquals(
            "课名不再走 Text 语义节点（Canvas 直绘落地的反证）",
            0, rule.onAllNodesWithText("高等数学", useUnmergedTree = true).fetchSemanticsNodes().size,
        )
        // 格子锚点与结构不动
        rule.onNodeWithTag("${GridCellTag}_1_3").assertExists()
        assertTrue(
            "语义描述须仍带课名（合并树口径）",
            rule.onAllNodesWithContentDescription("高等数学", substring = true)
                .fetchSemanticsNodes().isNotEmpty(),
        )
    }

    // ---------- 源码读取 ----------

    /** 从测试工作目录向上找指定源文件（与 WeekGridTest.weekGridSource 同法）。 */
    private fun sourceOf(rel: String): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            listOf(java.io.File(dir, rel), java.io.File(dir, "app/$rel")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 $rel（工作目录 ${java.io.File(".").absolutePath}）")
    }

    private fun courseBlockSource(): String =
        sourceOf("src/main/java/com/schedulesync/app/ui/schedule/CourseBlockCanvas.kt")

    private fun weekGridSourceForU8(): String =
        sourceOf("src/main/java/com/schedulesync/app/ui/schedule/WeekGrid.kt")

    /** 行高/间距的辅助断言（供排版等价钉引用，钉死 6dp 水平内距口径）。 */
    @Test
    fun `水平内距保持6dp且最多两行省略 - C4参数钉`() {
        assertEquals("水平内距与原 Text padding(horizontal = 6.dp) 一致", 6.dp, CourseBlockHPad)
        assertEquals("最多两行与原 maxLines = 2 一致", 2, CourseBlockMaxLines)
        val grid = weekGridSourceForU8()
        assertTrue(
            "原 Text 的两行省略语义由 Canvas 侧承接（setMaxLines + TruncateAt.END）",
            courseBlockSource().contains("setMaxLines(CourseBlockMaxLines)") &&
                courseBlockSource().contains("TruncateAt.END"),
        )
        assertFalse("WeekGrid 内不得残留课程块 Text", grid.contains("block.name +"))
    }
}

/**
 * R1/I-2 守卫行为钉（独立类：最小沙箱，不挂 Compose 规则）。
 *
 * 在 Robolectric SDK26（= minSdk，该 android-all 中不存在
 * `StaticLayout.Builder.setUseLineSpacingFromFallbacks` 方法）直调生产 `buildCourseBlockLayout`：
 * 若删除 `Build.VERSION.SDK_INT >= 28` 守卫，此处将以 `NoSuchMethodError` 判红 ——
 * 这是「minSdk26 路径不得调用不可用 API」的运行时行为证据；启用值（true）与守卫字面
 * 由 `CourseBlockCanvasTest` 钉13 源码钉承接。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class CourseBlockFallbackGuardTest {
    @Test
    fun `API26沙箱下构建课块布局不触达API28的fallback开关 - 守卫行为钉`() {
        val density = Density(2.75f, 1f)
        val style = ScheduleSyncTypography.labelSmall
        val paint = courseBlockTextPaint(style, Color.Black, density, null)
        val lineHeightPx = with(density) { style.lineHeight.toPx() }
        val layout = buildCourseBlockLayout("高等数学\n教301", 240, lineHeightPx, paint)
        assertEquals(
            "布局须正常构建且显式换行成 2 行（无守卫时此处 NoSuchMethodError）",
            2, layout.lineCount,
        )
    }
}
