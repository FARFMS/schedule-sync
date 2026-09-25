package com.schedulesync.app.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min

object SchedulesyncDefaults {
    /** 双人主题色：各选一色融合为 APP 主色（spec 5.3）——默认 A 蓝 / B 粉，设置页可换。 */
    val PairColorA = Color(0xFF4A6FA5)
    val PairColorB = Color(0xFFD98BA5)

    /** §2.1.1 暗底变体：默认 A/B 在暗底提亮，保证「文字/图标/强调」≥4.5:1（A 6.78、B 8.55）。 */
    val PairColorADark = Color(0xFF7D9CD6)
    val PairColorBDark = Color(0xFFE29BB4)

    /**
     * §2.3 圆角三级（解掉 A-17 的四套半径）。
     * 来源：apple-hig-review Lens 3「a clear scale」＋ frontend-design 反模式第 4 条（半径要分层）；
     * 具体 8/14/20 属【判断】（HIG 不规定 Compose 圆角数值）。
     */
    object Radius {
        /** R-sm 8dp：课格子、chip 内容 */
        val Sm = 8.dp
        /** R-md 14dp：控件——按钮、输入框、页签选中块、登录胶囊 */
        val Md = 14.dp
        /** R-lg 20dp：卡片、浮层、对话框 */
        val Lg = 20.dp
    }

    /** 既有消费（`Components.kt` 卡片形状）——与 R-lg 同值，保留兼容不改名。 */
    val CornerCard: Dp = Radius.Lg

    /**
     * §2.3 间距 4/8 节奏（收敛现存 6/10/14 散值）。
     * 来源：`pro-rules.md › Layout & Spacing`「8dp spacing rhythm」＋「Section spacing hierarchy 16/24/32/48」。
     */
    object Space {
        /** 图文内距、chip 竖向 */
        val Xs = 4.dp
        /** 格与格的横向间隙、chip 间距 */
        val S = 8.dp
        /** 页面左右留白、卡片内距 */
        val M = 16.dp
        /** 分区间距 */
        val L = 24.dp
        /** 屏内大段落 */
        val Xl = 32.dp
        /** 空态上下 */
        val Xxl = 48.dp
    }

    /** §2.3 海拔三层——来源 `apple-design` §材质「Bigger surfaces should read as thicker」。 */
    object Elevation {
        /** 内容层：课格、普通卡 */
        val Content = 0.dp
        /** 按下态：按钮/页签按下 */
        val Pressed = 2.dp
        /** 浮层：详情卡、登录卡、AlertDialog、配对浮层 */
        val Floating = 8.dp
    }

    /** 固定 8 色课程调色板——与服务器 ColorPicker.PALETTE_SIZE=8 对齐；
     *  客户端展示以服务器返回的 colorIndex 为准，此表仅供本地渲染与「自动染色」预览。
     *  【硬约束】色表零改动：color-test-vectors.json 9 向量 + 相邻异色契约不动。 */
    val CoursePalette: List<Color> = listOf(
        Color(0xFF6C8EBF), Color(0xFFD98BA5), Color(0xFF85B88A), Color(0xFFE0A458),
        Color(0xFF9B8EC4), Color(0xFF5FB0B7), Color(0xFFD97070), Color(0xFFA8A15C),
    )
}

/**
 * §2.1 成对设计 token（[Light] / [Dark] 两套）——「一套 token、两级主题」。
 *
 * 页面消费方式：**不要**再写 `onSurface.copy(alpha = …)`（A-09 的「透明度碰运气」），
 * 也不要在屏内判主题取色；一律取当前套（[LocalDesignTokens]）。
 *
 * 每个值的对比度已在 `ThemeContrastTest` 按 WCAG 2.1 断言（文字级 ≥4.5:1、描边/图标级 ≥3:1）。
 * 来源：`hig/dark-mode.md › Dark Mode colors`（no lower than 4.5:1）、
 * `hig/color.md › System colors`（Avoid hard-coding system color values → 全走 token）、
 * `pro-rules.md › Light/Dark Mode Contrast`（分隔线两套主题都要可见）。
 */
data class DesignTokens(
    /** 页面底（课表通铺底） */
    val bgPage: Color,
    /** 卡片/浮层 */
    val bgCard: Color,
    /** 课表空格、分组底 */
    val bgCell: Color,
    /** chip/休整栏底 */
    val bgChip: Color,
    /** 标题、正文、课块文字（§2.1.3：课块文字色 = 本 token） */
    val textPrimary: Color,
    /** 副行、列头、页签未选中 */
    val textSecondary: Color,
    /** **仅限 ≥18sp 或纯装饰**，禁用于正文 */
    val textTertiary: Color,
    /** 纯装饰分隔线（豁免 3:1，不得替代控件描边） */
    val divider: Color,
    /** 控件描边/非文本边界（需 ≥3:1） */
    val outline: Color,
    /** 错误（语义色 · 成对） */
    val error: Color,
    /** 成功（语义色 · 成对；原浅色 #248A3D 实测 4.40 ✗，按简报「实现前必须复算」改用 #1F7A33 → 5.40 ✓） */
    val success: Color,
    /** 警示（语义色 · 成对） */
    val warning: Color,
    /** 今日红线（A-18：不靠单一颜色传达「今天」，需配合今日列 bgCell 底 + 列头加粗） */
    val nowLine: Color,
) {
    companion object {
        /** §2.1.2 浅色阶 */
        val Light = DesignTokens(
            bgPage = Color(0xFFFFFFFF),
            bgCard = Color(0xFFFFFFFF),
            bgCell = Color(0xFFF2F2F7),
            bgChip = Color(0xFFECECF1),
            textPrimary = Color(0xFF1C1C1E),
            textSecondary = Color(0xFF6C6C70),
            textTertiary = Color(0xFF8E8E93),
            divider = Color(0xFFC6C6C8),
            outline = Color(0xFF8E8E93),
            error = Color(0xFFD70015),
            success = Color(0xFF1F7A33),
            warning = Color(0xFFB25000),
            nowLine = Color(0xFFE53935),
        )

        /** §2.1.2 暗色阶 */
        val Dark = DesignTokens(
            bgPage = Color(0xFF121212),
            bgCard = Color(0xFF1C1C1E),
            bgCell = Color(0xFF2C2C2E),
            bgChip = Color(0xFF2C2C2E),
            textPrimary = Color(0xFFF2F2F2),
            textSecondary = Color(0xFFA1A1A6),
            textTertiary = Color(0xFF8E8E93),
            divider = Color(0xFF3A3A3C),
            outline = Color(0xFF8E8E93),
            error = Color(0xFFFF6961),
            success = Color(0xFF4CD964),
            warning = Color(0xFFFFB74D),
            nowLine = Color(0xFFFF6961),
        )
    }
}

/** 当前主题的成对 token——屏内不判主题，取它即可（`ScheduleSyncTheme` 按 darkTheme 提供）。 */
val LocalDesignTokens = staticCompositionLocalOf { DesignTokens.Light }

private val TypeBase = Typography()

/**
 * §2.2 字阶（Material 3 type scale，逐级指派本项目用途）：
 *
 * | role | 用途 | | role | 用途 |
 * |---|---|---|---|---|
 * | displaySmall | 配对邀请大码 | | bodyLarge | 表单输入、详情值 |
 * | headlineSmall | 空态主句 | | bodyMedium | 次级正文、休整栏文字 |
 * | titleLarge | 屏幕标题（schedule-sync/设置/配对） | | bodySmall | 副行、备注、错误提示（**颜色必须 textSecondary**）|
 * | titleMedium | 分区卡标题、详情课名 | | labelLarge | 按钮文字 |
 * | titleSmall | 页签标签、胶囊标签、"第 N 周" | | labelMedium | chip / 状态徽标 |
 * | | | | labelSmall | **仅课块内文字**（配 textPrimary）|
 *
 * 尺寸/行高逐字取简报 §2.2 表；字重/字距继承 M3 默认（Regular/Medium，均 ≥400 → 满足
 * `hig/typography.md`「avoid light font weights」）；字号全 sp、字族只留系统一套（同源规则 3/4）。
 */
val ScheduleSyncTypography = Typography(
    displaySmall = TypeBase.displaySmall.copy(fontSize = 36.sp, lineHeight = 44.sp),
    headlineSmall = TypeBase.headlineSmall.copy(fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = TypeBase.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TypeBase.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TypeBase.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TypeBase.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TypeBase.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TypeBase.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TypeBase.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TypeBase.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TypeBase.labelSmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
)

/** WCAG 2.1 相对亮度（sRGB 分量线性化后加权；与方案 §1 审查报告同源算法）。 */
fun Color.relativeLuminance(): Double {
    fun lin(v: Float): Double {
        val c = v.toDouble()
        return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * lin(red) + 0.7152 * lin(green) + 0.0722 * lin(blue)
}

/** WCAG 2.1 对比度：(L1+0.05)/(L2+0.05)，范围 1..21，与参数顺序无关。 */
fun contrastRatio(a: Color, b: Color): Double {
    val la = a.relativeLuminance()
    val lb = b.relativeLuminance()
    val hi = max(la, lb)
    val lo = min(la, lb)
    return (hi + 0.05) / (lo + 0.05)
}

/** 文字级下限（apple-hig-review Lens 1：text up to 17 pt needs 4.5:1；hig/dark-mode.md 同口径）。 */
const val TEXT_CONTRAST_MIN = 4.5

/** 描边/图标级下限（WCAG 2.1 1.4.11 Non-text Contrast）。 */
const val GRAPHIC_CONTRAST_MIN = 3.0

/** 文字级判定：fg 在 bg 上是否 ≥4.5:1。 */
fun meetsTextContrast(fg: Color, bg: Color): Boolean = contrastRatio(fg, bg) >= TEXT_CONTRAST_MIN

/** 描边/图标级判定：fg 在 bg 上是否 ≥3:1。 */
fun meetsGraphicContrast(fg: Color, bg: Color): Boolean =
    contrastRatio(fg, bg) >= GRAPHIC_CONTRAST_MIN

/**
 * §2.1.1 亮度闸门（【判断】）：主题色是**用户输入**，被当文字用时必须 ≥4.5:1，
 * 不达标在 token 层降级为 [fallback]（屏内不判断）——防止用户选色把正文对比度打穿。
 */
fun Color.asTextOn(bg: Color, fallback: Color): Color =
    if (meetsTextContrast(this, bg)) this else fallback

/** 近黑 on-* 墨色（与 `DesignTokens.textPrimary` 同值 #1C1C1E）。 */
private val InkOnColor = Color(0xFF1C1C1E)

/**
 * on-* 墨色三档（修复环 R1）：按「白 → 近黑 → 纯黑」顺序取**第一档**对 [bg] 达 4.5:1 者。
 *
 * - 白覆盖 L(bg) ≤ 0.183、近黑覆盖 L(bg) ≥ 0.228——两档之间存在盲区：中段底色如 `#808080`
 *   （L=0.216）白 3.95、近黑 4.31 **双双 <4.5**，而主题色是简报 §2.1.1 明文的用户输入。
 * - 补的**纯黑**档覆盖 L(bg) ≥ 0.175，与白档并集即全覆盖（0.183 与 0.175 重叠），
 *   故本函数对任意底色都保证存在达标题档 → on-primary/on-secondary/on-error 恒 ≥4.5:1。
 * - 取舍：只在上一档失守时才降档，因此默认 A/B 与语义色的墨色与两档版逐字一致（纯黑仅出现在
 *   原先失守的盲区），不引入无谓的视觉变化；未采用「三档取对比最大值」——那样会把近黑整体
 *   换成纯黑，破坏与 `textPrimary` 同源的墨色体系。
 *
 * token 层判定、屏内不判断——避免 M3 默认暗紫 `onPrimary=#381E72` 压亮底（实测 2.57:1）。
 */
private fun onColor(bg: Color): Color = when {
    meetsTextContrast(Color.White, bg) -> Color.White
    meetsTextContrast(InkOnColor, bg) -> InkOnColor
    // 白(L≤0.183)与近黑(L≥0.228)都不达标的中段底色；此时 L(bg) ≥ 0.183 > 0.175 → 纯黑必达标
    else -> Color.Black
}

/**
 * §2.1 接线（方案 §5.1「lightColorScheme/darkColorScheme 改吃 token」）：
 * surface 家族逐 token 取自 [DesignTokens]；on-primary / on-secondary / on-error 的墨色由 [onColor]
 * 按「白 → 近黑 → 纯黑」取第一档 ≥4.5:1 者（三档对任意底色全覆盖，故这三个 on-* 对**自定义主题色**也恒达标）；
 * on-background / on-surface / on-surfaceVariant 直接取 token（textPrimary/textSecondary，实测 17.01/5.23 等，由单测 pin）。
 * 默认主题色在暗底提亮为 §2.1.1 暗档（A 6.78 / B 8.55 ✓），用户自定义色原样透传（只过 on-* 闸门兜文字）。
 */
fun scheduleSyncColorScheme(pairColor: Color, pairColorB: Color, dark: Boolean): ColorScheme {
    val t = if (dark) DesignTokens.Dark else DesignTokens.Light
    val primary =
        if (dark && pairColor == SchedulesyncDefaults.PairColorA) SchedulesyncDefaults.PairColorADark
        else pairColor
    val secondary =
        if (dark && pairColorB == SchedulesyncDefaults.PairColorB) SchedulesyncDefaults.PairColorBDark
        else pairColorB
    val onPrimary = onColor(primary)
    val onSecondary = onColor(secondary)
    val onError = onColor(t.error)
    return if (dark) {
        darkColorScheme(
            primary = primary, onPrimary = onPrimary,
            secondary = secondary, onSecondary = onSecondary,
            background = t.bgPage, onBackground = t.textPrimary,
            surface = t.bgCard, onSurface = t.textPrimary,
            surfaceVariant = t.bgCell, onSurfaceVariant = t.textSecondary,
            outline = t.outline, outlineVariant = t.divider,
            error = t.error, onError = onError,
        )
    } else {
        lightColorScheme(
            primary = primary, onPrimary = onPrimary,
            secondary = secondary, onSecondary = onSecondary,
            background = t.bgPage, onBackground = t.textPrimary,
            surface = t.bgCard, onSurface = t.textPrimary,
            surfaceVariant = t.bgCell, onSurfaceVariant = t.textSecondary,
            outline = t.outline, outlineVariant = t.divider,
            error = t.error, onError = onError,
        )
    }
}

@Composable
fun ScheduleSyncTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    pairColor: Color = SchedulesyncDefaults.PairColorA,
    pairColorB: Color = SchedulesyncDefaults.PairColorB,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalDesignTokens provides if (darkTheme) DesignTokens.Dark else DesignTokens.Light
    ) {
        MaterialTheme(
            colorScheme = scheduleSyncColorScheme(pairColor, pairColorB, darkTheme),
            typography = ScheduleSyncTypography,
            content = content,
        )
    }
}
