package com.schedulesync.app.design

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * T-01 对比度自检（方案 §2.1 / 简报硬约束 4）：
 * 文字级 token 对 ≥4.5:1、描边/图标级 ≥3:1，亮色 + 暗色两套都断。
 * 算法 = WCAG 2.1 相对亮度（与方案 §1 审查报告同源）。
 */
class ThemeContrastTest {

    private fun ratio(a: Color, b: Color): String =
        String.format(Locale.US, "%.2f", contrastRatio(a, b))

    /** 文字级：≥4.5:1（hig/dark-mode.md、apple-hig-review Lens 1 text up to 17 pt） */
    private fun assertText(fg: Color, bg: Color, label: String) {
        val r = contrastRatio(fg, bg)
        assertTrue("$label 文字级对比度 ${String.format(Locale.US, "%.2f", r)} < 4.5:1", r >= 4.5)
    }

    /** 描边/图标级：≥3:1（WCAG Non-text Contrast 1.4.11） */
    private fun assertGraphic(fg: Color, bg: Color, label: String) {
        val r = contrastRatio(fg, bg)
        assertTrue("$label 描边级对比度 ${String.format(Locale.US, "%.2f", r)} < 3:1", r >= 3.0)
    }

    /**
     * known-below 反向守护 + 数值 pin（修复环 R1，镜像下方 themeB 的 `<4.5`+`<3` 范式）：
     * 断言该组合实测【确实】低于阈值，并把实测值钉死。任一将来变得达标或更差都会红——
     * 4.5/3 这条线在这组上不会因为「降档放行」而事实上消失。
     */
    private fun assertKnownBelow(fg: Color, bg: Color, threshold: Double, pinned: Double, label: String) {
        val r = contrastRatio(fg, bg)
        assertTrue(
            "$label 实测 ${String.format(Locale.US, "%.2f", r)}:1 应 <$threshold（已知低于阈值；" +
                "若此断言变红说明该组合已跨过阈值，请同步更新规范口径与本守护）",
            r < threshold,
        )
        assertEquals(
            "$label 实测值偏离 pin ${String.format(Locale.US, "%.2f", pinned)}",
            pinned, r, 0.02,
        )
    }

    // ---------- 算法自检 ----------

    @Test fun `wcag relative luminance endpoints - white is 1 black is 0`() {
        assertEquals(1.0, Color.White.relativeLuminance(), 1e-6)
        assertEquals(0.0, Color.Black.relativeLuminance(), 1e-6)
    }

    @Test fun `contrast ratio bounds and symmetry - 21 max 1 min`() {
        assertEquals(21.0, contrastRatio(Color.White, Color.Black), 1e-6)
        assertEquals(1.0, contrastRatio(Color.White, Color.White), 1e-6)
        val a = DesignTokens.Light.textSecondary
        val b = DesignTokens.Light.bgCell
        assertEquals(contrastRatio(a, b), contrastRatio(b, a), 1e-9)
    }

    // ---------- §2.1.2 中性阶 · 文字级（亮色） ----------

    @Test fun `light text tokens meet 4 5 - page card cell grounds`() {
        val t = DesignTokens.Light
        val grounds = listOf(
            "bgPage" to t.bgPage, "bgCard" to t.bgCard, "bgCell" to t.bgCell)
        for ((gn, ground) in grounds) {
            assertText(t.textPrimary, ground, "亮 textPrimary/$gn")
            assertText(t.textSecondary, ground, "亮 textSecondary/$gn")
        }
        // chip 底专用文字 = textPrimary（14.45:1）；次级文字不上 chip 底，见下方边界测试
        assertText(t.textPrimary, t.bgChip, "亮 textPrimary/bgChip")
    }

    @Test fun `light semantic tokens meet 4 5 - error success warning`() {
        val t = DesignTokens.Light
        val grounds = listOf(
            "bgPage" to t.bgPage, "bgCard" to t.bgCard, "bgCell" to t.bgCell)
        for ((gn, ground) in grounds) {
            assertText(t.error, ground, "亮 error/$gn")
            assertText(t.success, ground, "亮 success/$gn")
            assertText(t.warning, ground, "亮 warning/$gn")
        }
        // error 还要落在 chip 底（错误提示可出现在 chip/表单行）
        assertText(t.error, t.bgChip, "亮 error/bgChip")
    }

    // ---------- §2.1.2 中性阶 · 文字级（暗色） ----------

    @Test fun `dark text tokens meet 4 5 - all four grounds`() {
        val t = DesignTokens.Dark
        val grounds = listOf(
            "bgPage" to t.bgPage, "bgCard" to t.bgCard,
            "bgCell" to t.bgCell, "bgChip" to t.bgChip)
        for ((gn, ground) in grounds) {
            assertText(t.textPrimary, ground, "暗 textPrimary/$gn")
            assertText(t.textSecondary, ground, "暗 textSecondary/$gn")
            assertText(t.error, ground, "暗 error/$gn")
            assertText(t.success, ground, "暗 success/$gn")
            assertText(t.warning, ground, "暗 warning/$gn")
        }
    }

    // ---------- §2.1.2 描边/图标级 ≥3:1（亮 + 暗都断） ----------

    @Test fun `outline and large-text tertiary meet 3 - light on page and card`() {
        val t = DesignTokens.Light
        for ((gn, ground) in listOf("bgPage" to t.bgPage, "bgCard" to t.bgCard)) {
            assertGraphic(t.outline, ground, "亮 outline/$gn")   // 控件描边 3.26
            assertGraphic(t.textTertiary, ground, "亮 textTertiary/$gn")  // ≥18sp 大字 3.26
        }
        // known-below 反向守护（R1）：亮色 outline/textTertiary 在分组底 2.92、chip 底 2.77 均 <3，
        // 故控件描边与 ≥18sp 大字只准落页面/卡片底——任一将来变得达标或更差都会红。
        // §2.2 休整栏用色规则改 textPrimary on bgChip——承接方 T-05 已落地于 WeekGrid.BreakRow
        // （`color = tokens.textPrimary` on `tokens.bgChip`）；本守护钉住 textSecondary 的规范矛盾。
        assertKnownBelow(t.outline, t.bgCell, 3.0, 2.92, "亮 outline/bgCell")
        assertKnownBelow(t.outline, t.bgChip, 3.0, 2.77, "亮 outline/bgChip")
        assertKnownBelow(t.textTertiary, t.bgCell, 3.0, 2.92, "亮 textTertiary/bgCell")
        assertKnownBelow(t.textTertiary, t.bgChip, 3.0, 2.77, "亮 textTertiary/bgChip")
    }

    @Test fun `outline and large-text tertiary meet 3 - dark all grounds`() {
        val t = DesignTokens.Dark
        val grounds = listOf(
            "bgPage" to t.bgPage, "bgCard" to t.bgCard,
            "bgCell" to t.bgCell, "bgChip" to t.bgChip)
        for ((gn, ground) in grounds) {
            assertGraphic(t.outline, ground, "暗 outline/$gn")
            assertGraphic(t.textTertiary, ground, "暗 textTertiary/$gn")
        }
    }

    @Test fun `now line is graphic-level on every ground - light and dark`() {
        for ((theme, t) in listOf("亮" to DesignTokens.Light, "暗" to DesignTokens.Dark)) {
            val grounds = listOf(
                "bgPage" to t.bgPage, "bgCard" to t.bgCard,
                "bgCell" to t.bgCell, "bgChip" to t.bgChip)
            for ((gn, ground) in grounds) {
                assertGraphic(t.nowLine, ground, "$theme nowLine/$gn")
            }
        }
    }

    // ---------- §2.1.1 主题色 A/B 亮度闸门 ----------

    @Test fun `theme A default is usable as text - light and dark`() {
        // 白底 5.11 ✓ / 暗底 6.78 ✓（简报 §2.1.1 表）
        assertText(SchedulesyncDefaults.PairColorA, DesignTokens.Light.bgPage, "themeA 亮/bgPage")
        assertText(SchedulesyncDefaults.PairColorA, DesignTokens.Light.bgCard, "themeA 亮/bgCard")
        assertText(SchedulesyncDefaults.PairColorADark, DesignTokens.Dark.bgPage, "themeA 暗/bgPage")
        assertText(SchedulesyncDefaults.PairColorADark, DesignTokens.Dark.bgCard, "themeA 暗/bgCard")
        assertText(SchedulesyncDefaults.PairColorADark, DesignTokens.Dark.bgCell, "themeA 暗/bgCell")
    }

    @Test fun `theme B light is fill-only - fails both text and icon floors`() {
        // 白底 2.57 ✗ → 禁止正文/图标/选中标签，只作填充/图形点缀（简报 §2.1.1）
        val t = DesignTokens.Light
        val r = contrastRatio(SchedulesyncDefaults.PairColorB, t.bgPage)
        assertTrue("themeB 亮必须 <4.5 才能被判定为'仅填充'（实测 ${ratio(SchedulesyncDefaults.PairColorB, t.bgPage)}）",
            r < 4.5)
        assertTrue("themeB 亮必须 <3（连图标级都不达标，实测 ${ratio(SchedulesyncDefaults.PairColorB, t.bgPage)}）",
            r < 3.0)
        // 暗底改用 #E29BB4 → 8.55 ✓ 可作文字/图标
        assertText(SchedulesyncDefaults.PairColorBDark, DesignTokens.Dark.bgPage, "themeB 暗/bgPage")
        assertText(SchedulesyncDefaults.PairColorBDark, DesignTokens.Dark.bgCard, "themeB 暗/bgCard")
        assertText(SchedulesyncDefaults.PairColorBDark, DesignTokens.Dark.bgCell, "themeB 暗/bgCell")
    }

    @Test fun `theme gate helper degrades unsafe theme colors to fallback`() {
        val unsafe = SchedulesyncDefaults.PairColorB          // 白底 2.57 ✗
        val fallback = DesignTokens.Light.textPrimary
        assertEquals(fallback, unsafe.asTextOn(DesignTokens.Light.bgPage, fallback))
        val safe = SchedulesyncDefaults.PairColorA            // 白底 5.11 ✓
        assertEquals(safe, safe.asTextOn(DesignTokens.Light.bgPage, fallback))
    }

    // ---------- chip 底边界（已知 <4.5 的组合，兜底 ≥3 并锁数值） ----------

    @Test fun `secondary tones on chip ground keep graphic floor - known boundary`() {
        // 简报 §2.2「休整栏用 bodyMedium + textSecondary」与 bgChip 复算得 4.44:1（<4.5）；
        // warning 4.41、themeA 4.34 同类。本测试锁兜底线（≥3）并把实测值钉在报告里；
        // textPrimary on bgChip 的规避已由 T-05 落地于 WeekGrid.BreakRow（见下方守护注释）。
        val t = DesignTokens.Light
        assertGraphic(t.textSecondary, t.bgChip, "亮 textSecondary/bgChip")
        assertGraphic(t.warning, t.bgChip, "亮 warning/bgChip")
        assertGraphic(SchedulesyncDefaults.PairColorA, t.bgChip, "themeA 亮/bgChip")
        // known-below 反向守护 + 数值 pin（R1，镜像 themeB 的 <4.5 范式）：
        // 三组已知 <4.5 的 chip 底组合被降档放行，这里补反向断言——将来 textSecondary/warning/themeA
        // 任一取值漂移（变达标或更差）都会红，逼人重新审视规范矛盾，而不是让 4.5 线事实上消失。
        // §2.2 休整栏用色规则改 textPrimary on bgChip——承接方 T-05 已落地于 WeekGrid.BreakRow
        // （`color = tokens.textPrimary` on `tokens.bgChip`）；本守护钉住 textSecondary 的规范矛盾。
        assertKnownBelow(t.textSecondary, t.bgChip, 4.5, 4.44, "亮 textSecondary/bgChip")
        assertKnownBelow(t.warning, t.bgChip, 4.5, 4.41, "亮 warning/bgChip")
        assertKnownBelow(SchedulesyncDefaults.PairColorA, t.bgChip, 4.5, 4.34, "themeA 亮/bgChip")
    }

    // ---------- 分隔线是装饰级（不得替代控件描边） ----------

    @Test fun `divider stays lighter than outline - decorative only both themes`() {
        for ((theme, t) in listOf("亮" to DesignTokens.Light, "暗" to DesignTokens.Dark)) {
            assertTrue("$theme divider 必须比 outline 淡（装饰级，豁免 3:1）",
                contrastRatio(t.divider, t.bgPage) < contrastRatio(t.outline, t.bgPage))
            assertTrue("$theme divider 不得被用作文字（<4.5）",
                contrastRatio(t.divider, t.bgPage) < 4.5)
        }
    }

    // ---------- §2.1.3 课块色表零改动 + 课块文字色 ----------

    @Test fun `course palette is byte-identical 8 colors - zero change guard`() {
        assertEquals(listOf(
            0xFF6C8EBF, 0xFFD98BA5, 0xFF85B88A, 0xFFE0A458,
            0xFF9B8EC4, 0xFF5FB0B7, 0xFFD97070, 0xFFA8A15C,
        ).map { Color(it) }, SchedulesyncDefaults.CoursePalette)
    }

    @Test fun `course block text uses textPrimary - 8 of 8 meet 4 5 on every palette color`() {
        val text = DesignTokens.Light.textPrimary   // §2.1.3：课块文字色 = textPrimary #1C1C1E
        for ((i, c) in SchedulesyncDefaults.CoursePalette.withIndex()) {
            assertText(text, c, "课块#$i 文字色 textPrimary")
        }
        // 反向守卫：白字在 8 色上不达标——这正是改用 textPrimary 的理由（简报 §1.3 A-07）
        val whiteFails = SchedulesyncDefaults.CoursePalette.count { contrastRatio(Color.White, it) < 4.5 }
        assertEquals("白字应在全部 8 色上不达标", 8, whiteFails)
    }
}
