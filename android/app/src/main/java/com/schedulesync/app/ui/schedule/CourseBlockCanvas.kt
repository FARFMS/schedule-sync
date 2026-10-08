package com.schedulesync.app.ui.schedule

import android.graphics.Typeface
import android.os.Build
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

/**
 * 课块文字的水平内距（原 `Text` 的 `padding(horizontal = 6.dp)`，C4 等价项）。
 */
internal val CourseBlockHPad = 6.dp

/**
 * 课块最多两行（原 `Text` 的 `maxLines = 2` + `TextOverflow.Ellipsis`，§3.1.6）。
 */
internal const val CourseBlockMaxLines = 2

/**
 * 课块直绘的可观测计数（同 `FlipTrace` 的 O(1) 只读快照口径，C1 的可测证据）：
 *
 * - [bodyRuns]：[CourseBlockCanvas] 组合体执行次数（用于证明「重组确实发生」，防空转）；
 * - [builds]：`StaticLayout` 真实构建次数（缓存命中不增）。
 *
 * 两者都是普通字段（非快照状态），只由本对象单点写入，不参与重组。
 *
 * R1 观测快照（固定个数普通原始值，`reset` 一并清零）：[lastBuildLineHeightPx]/[lastBuildColor]/
 * [lastBuildWidthPx] 记录最近一次 `StaticLayout` 构建所用的行高请求值、画笔颜色与布局宽度 ——
 * 在真实构建边界写入、不参与 Compose 状态、不持有 layout/paint/集合 引用，供组件级钉读取
 * 「组件组合期实际喂给构建的值」这一最后一跳（I-1 行高、I-3 色源、I-4 可用宽）。
 */
internal object CourseBlockCanvasTrace {
    var bodyRuns = 0
        private set
    var builds = 0
        private set

    /** 最近一次构建所用的行高请求值（px；0 = 尚未构建）。 */
    var lastBuildLineHeightPx = 0f
        private set

    /** 最近一次构建所用画笔的 color（ARGB int；0 = 尚未构建）。 */
    var lastBuildColor = 0
        private set

    /** 最近一次构建的布局宽度（px；0 = 尚未构建）。 */
    var lastBuildWidthPx = 0
        private set

    fun onBodyRun() {
        bodyRuns++
    }

    fun onBuild() {
        builds++
    }

    fun onLayoutBuilt(color: Int, widthPx: Int, lineHeightPx: Float) {
        lastBuildColor = color
        lastBuildWidthPx = widthPx
        lastBuildLineHeightPx = lineHeightPx
    }

    fun reset() {
        bodyRuns = 0
        builds = 0
        lastBuildLineHeightPx = 0f
        lastBuildColor = 0
        lastBuildWidthPx = 0
    }
}

/**
 * C2：课块文字画笔 —— 字号/字距一律取自传入的 [TextStyle]（生产接线 =
 * `MaterialTheme.typography.labelSmall`），**不写字面字号常量**，否则系统字号缩放（fontScale）
 * 与主题字阶变更都会失效；颜色取调用方算好的 A-07 对比度色，本层不再改色。
 *
 * 字重/字族经 Compose 同一个 `FontFamilyResolver` 解析（与原 `Text` 同源），字距按
 * `letterSpacing / fontSize` 折成 em（`Paint.letterSpacing` 口径，数值上 = 每字符 letterSpacing 的 px 值）。
 */
internal fun courseBlockTextPaint(
    style: TextStyle,
    textColor: Color,
    density: Density,
    typeface: Typeface?,
): TextPaint = TextPaint().apply {
    color = textColor.toArgb()
    textSize = with(density) { style.fontSize.toPx() }
    isAntiAlias = true
    this.typeface = typeface
    if (style.letterSpacing.isSpecified && style.letterSpacing.value != 0f &&
        style.fontSize.isSpecified && style.fontSize.value != 0f
    ) {
        // 字距按「每字符 letterSpacing 的 px 值」执行：先各自经 LocalDensity 换算（与字号同一条
        // 换算路径，兼容 Android 非线性字号缩放），再折成 Paint 的 em 口径。
        letterSpacing =
            with(density) { style.letterSpacing.toPx() } / with(density) { style.fontSize.toPx() }
    }
}

/**
 * 行距：把字阶的 `lineHeight` 折成 `StaticLayout` 的 `lineSpacing` 增量（目标行高 − 字体自然行高）。
 *
 * 只补足、不压缩（`coerceAtLeast(0f)`）：字阶行高小于字体自然行高时不把行盒压到字体度量之下，
 * 与参考 `Text` 的实测行为一致（Robolectric 下参考行高 = 字体自然行高 36px > 字阶 16px，取 36）。
 */
private fun lineSpacingExtra(lineHeightPx: Float, paint: TextPaint): Float {
    if (lineHeightPx <= 0f) return 0f
    val fm = paint.fontMetrics
    return (lineHeightPx - (fm.descent - fm.ascent)).coerceAtLeast(0f)
}

/**
 * R1/I-1：课块行高请求值 —— 与 Compose ui-text-android 1.11.0 `SpannableExtensions.android.kt`
 * 的 `resolveLineHeightInPx`（上游225-246 行）同口径：
 *
 * - `Sp` + 非线性缩放未激活（`fontScale > 1.05` 为否）：直接 `toPx(lineHeight)`（线性区口径不变）；
 * - `Sp` + 非线性激活：分母 = `with(density) { contextFontSize.toSp() }`（实际字号回折的 sp，
 *   **不是写死的字面字号**），行高 = `lineHeight.value / fontSizeSp.value × contextFontSize`
 *   （保留原比例，而非平台非线性表直换 —— 直换会比本口径少 1~4px/行）；
 * - `Em`：`lineHeight.value × contextFontSize`；
 * - `Unspecified`（上游 else 分支返回 NaN）与除零/非有限/非正结果：本层统一落 0f ——
 *   [lineSpacingExtra] 处 0f 等价于「不加行距增量」，不把 NaN/Inf 喂给 `StaticLayout`。
 *
 * [contextFontSize] 取 `style.fontSize` 的 px 值（C2：随主题字阶与 fontScale 走，非字面 11）。
 * 对拍证据：钉11（上游算法独立转写逐格对拍，fontScale 1.0/1.5/2.0 × 默认/主题字号变更）、
 * 钉12（真实组件构建边界快照 vs 参考 `Text` 同环境基线距）。
 */
internal fun courseBlockLineHeightPx(style: TextStyle, density: Density): Float {
    val lineHeight = style.lineHeight
    val contextFontSize =
        if (style.fontSize.isSpecified) with(density) { style.fontSize.toPx() } else Float.NaN
    val resolved = when (lineHeight.type) {
        TextUnitType.Sp ->
            if (density.fontScale <= 1.05f) {
                // 非线性缩放未激活：此 SP 可直接换算（上游同式）
                with(density) { lineHeight.toPx() }
            } else if (contextFontSize.isFinite() && contextFontSize > 0f) {
                // 非线性分支：分母 = 实际 contextFontSize 回折的 sp（上游同式，非写死 11sp）
                val fontSizeSp = with(density) { contextFontSize.toSp() }
                if (fontSizeSp.type == TextUnitType.Sp &&
                    fontSizeSp.value.isFinite() && fontSizeSp.value != 0f
                ) {
                    lineHeight.value / fontSizeSp.value * contextFontSize
                } else {
                    Float.NaN
                }
            } else {
                Float.NaN
            }
        TextUnitType.Em -> lineHeight.value * contextFontSize
        else -> Float.NaN
    }
    return if (resolved.isFinite() && resolved > 0f) resolved else 0f
}

/**
 * 构建课块排版（**只在缓存未命中时调用**，构造点在组合期，不在 draw lambda 内 —— 源码钉守住）。
 *
 * 与原 `Text` 逐项对齐：可用宽 = 格宽 − 2×6dp、`maxLines=2`、末尾省略号、行高 = 字阶 lineHeight。
 */
internal fun buildCourseBlockLayout(
    text: String,
    widthPx: Int,
    lineHeightPx: Float,
    paint: TextPaint,
): StaticLayout {
    CourseBlockCanvasTrace.onBuild()
    val builder = StaticLayout.Builder
        .obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(1))
        .setMaxLines(CourseBlockMaxLines)
        .setEllipsize(TextUtils.TruncateAt.END)
        .setLineSpacing(lineSpacingExtra(lineHeightPx, paint), 1f)
        .setIncludePad(false)
    // R1/I-2：与原 Text（Compose）同值 —— TextLayout.android.kt fallbackLineSpacing=true 实传 true，
    // Builder.obtain 默认 false（AOSP StaticLayout.java:116），两侧开关必须对齐；
    // 该 API 为 API28+，minSdk26 路径必须走守卫（行为面由 CourseBlockFallbackGuardTest SDK26 沙箱取证）
    if (Build.VERSION.SDK_INT >= 28) {
        builder.setUseLineSpacingFromFallbacks(true)
    }
    val layout = builder.build()
    // R1 观测快照：真实构建边界记录（原始值，非状态；I-3 色源 / I-4 布局宽 / I-1 行高）
    CourseBlockCanvasTrace.onLayoutBuilt(paint.color, layout.width, lineHeightPx)
    return layout
}

/**
 * C1 缓存：`StaticLayout` 只在「文本 / 可用宽度 / 行高 / Paint（颜色、字号、字重、字距）」
 * 任一键变化时重建，命中直接复用同一实例。
 *
 * 缓存对象由组合侧 `remember { CourseBlockLayoutCache() }` 持有（跨重组存活）；`builds`
 * 计数证明「同键反复取用只构建一次」，避免 U5 曾定位的 `Constructing StaticLayout` 每帧重建成本。
 */
internal class CourseBlockLayoutCache {
    private data class Key(
        val text: String,
        val widthPx: Int,
        val lineHeightPx: Float,
        val paint: TextPaint,
    )

    private var key: Key? = null
    private var layout: StaticLayout? = null

    fun layoutFor(text: String, widthPx: Int, lineHeightPx: Float, paint: TextPaint): StaticLayout {
        val k = Key(text, widthPx, lineHeightPx, paint)
        if (k != key) {
            layout = buildCourseBlockLayout(text, widthPx, lineHeightPx, paint)
            key = k
        }
        return layout!!
    }
}

/**
 * 课程块文字的 Canvas 直绘（11 号方案阶段1 / U8）：只替换绘制方式，
 * Grid 结构（77 格 + LazyColumn）、手势与交互全部不动。
 *
 * - **C1**：`StaticLayout` 由 [CourseBlockLayoutCache] 缓存，构造点在组合期，
 *   draw lambda 只做 `layout.draw(...)`（绘制不再重建排版）；
 * - **C2**：字号/行距/字距取 `MaterialTheme.typography.labelSmall`（随 fontScale 与主题字阶走）；
 * - **C4**：排版与原 `Text` 等价 —— 左对齐起始、水平内距 6dp、垂直居中、最多 2 行末尾省略；
 * - **语义**：本组件无文本语义节点，课程信息由外层格子 `Box` 的合并语义提供（见 [WeekGrid]）。
 *
 * @param courseName 课程名
 * @param location 上课地点（与原实现同口径：null 不换行，非 null 追加一行）
 * @param textColor A-07 对比度色（WeekGrid 侧算好传入，选色逻辑不在本层）
 */
@Composable
fun CourseBlockCanvas(
    courseName: String,
    location: String?,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    CourseBlockCanvasTrace.onBodyRun()
    val density = LocalDensity.current
    // C2：字号/行距/字距的唯一来源是主题字阶（写字面字号即失效于 fontScale/主题变更）
    val style = MaterialTheme.typography.labelSmall
    val typeface = LocalFontFamilyResolver.current
        .resolve(
            style.fontFamily,
            style.fontWeight ?: FontWeight.Normal,
            style.fontStyle ?: FontStyle.Normal,
            style.fontSynthesis ?: FontSynthesis.All,
        )
        .value as? Typeface
    val paint = remember(style, textColor, density, typeface) {
        courseBlockTextPaint(style, textColor, density, typeface)
    }
    // 原 Text 的字符串拼接口径（name + "\n" + location?）
    val displayText = remember(courseName, location) {
        if (location == null) courseName else "$courseName\n$location"
    }
    val hPadPx = with(density) { CourseBlockHPad.roundToPx() }
    // R1/I-1：行高换算统一走生产函数（与上游 resolveLineHeightInPx 同口径，见函数注释）
    val lineHeightPx = courseBlockLineHeightPx(style, density)
    var widthPx by remember { mutableIntStateOf(0) }
    val availableWidth = widthPx - 2 * hPadPx
    val cache = remember { CourseBlockLayoutCache() }
    // 构造点在组合期（缓存未命中才重建），draw 阶段只读取
    val layout =
        if (availableWidth > 0) cache.layoutFor(displayText, availableWidth, lineHeightPx, paint)
        else null

    Canvas(modifier.onSizeChanged { widthPx = it.width }) {
        val textLayout = layout ?: return@Canvas
        drawContext.canvas.nativeCanvas.apply {
            save()
            // 左缘 6dp（原 CenterStart + horizontal padding）、垂直居中（原 Alignment.CenterStart）
            translate(hPadPx.toFloat(), ((size.height - textLayout.height) / 2f).coerceAtLeast(0f))
            textLayout.draw(this)
            restore()
        }
    }
}
