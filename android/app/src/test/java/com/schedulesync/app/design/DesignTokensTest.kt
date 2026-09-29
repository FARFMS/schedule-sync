package com.schedulesync.app.design

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-01 §2.1 色板 token 对比度自检（简报硬约束 4）。
 *
 * 规则：文字级 ≥4.5:1、描边/图标/大字级 ≥3:1，亮色+暗色两套都断。
 * 取值逐字来自方案 §2.1.2 / §2.1.3 表；对比度一律走 [contrastRatio]（被测实现，WCAG 2.1 相对亮度）。
 * 分档口径（每个 token 该在哪几个底上达标，来自方案表「用途/白底对比」列）：
 *  - 文字级可落底：bgPage / bgCard / bgCell（表中「白底」「分组底」两档实测）
 *  - bgChip 只列在表的「背景」用途，方案未给 chip 底上的文字实测值 → 见 [chip底上的次级与警示文字仍守描边级]
 */
class DesignTokensTest {

    // ---------- 断言工具 ----------
    private fun hex(c: Color): String = "#%02X%02X%02X".format(ch(c.red), ch(c.green), ch(c.blue))
    private fun ch(f: Float): Int = (f * 255f + 0.5f).toInt()

    private fun assertText(tag: String, fg: Color, bg: Color) {
        val r = contrastRatio(fg, bg)
        assertTrue("[$tag] 文字级 ${hex(fg)} on ${hex(bg)} = ${"%.2f".format(r)}:1 < 4.5:1", r >= 4.5)
    }

    private fun assertGraphic(tag: String, fg: Color, bg: Color) {
        val r = contrastRatio(fg, bg)
        assertTrue("[$tag] 描边/图标级 ${hex(fg)} on ${hex(bg)} = ${"%.2f".format(r)}:1 < 3:1", r >= 3.0)
    }

    /**
     * known-below 反向守护 + 数值 pin（修复环 R1，镜像 `ThemeContrastTest` 对 themeB 的
     * `<4.5` + `<3` 范式）：断言该组合实测【确实】低于阈值，并把实测值钉死。
     * 降档放行的组合若只断「≥3 即绿」，将来取值漂移时 4.5/3 这条线会事实上消失；
     * 有了这条，任一将来变得达标或更差都会红，逼人重新审视规范矛盾。
     */
    private fun assertKnownBelow(tag: String, fg: Color, bg: Color, threshold: Double, pinned: Double) {
        val r = contrastRatio(fg, bg)
        assertTrue(
            "[$tag] ${hex(fg)} on ${hex(bg)} = ${"%.2f".format(r)}:1 应 <$threshold（已知低于阈值；" +
                "若变红说明该组合已跨过阈值，请同步更新规范口径与本守护）",
            r < threshold,
        )
        assertEquals(
            "[$tag] 实测值偏离 pin ${"%.2f".format(pinned)}",
            pinned, r, 0.02,
        )
    }

    // ---------- 公式自检 ----------
    @Test
    fun `对比度公式对拍 WCAG 已知值 - 黑白21 同色1 对称`() {
        assertEquals(21.0, contrastRatio(Color.Black, Color.White), 0.05)
        assertEquals(1.0, contrastRatio(Color.White, Color.White), 1e-6)
        val a = DesignTokens.Light.textSecondary
        val b = DesignTokens.Light.bgCell
        assertEquals(contrastRatio(a, b), contrastRatio(b, a), 1e-9)
        // 闸门助手与原函数同口径
        assertEquals(contrastRatio(a, b) >= 4.5, meetsTextContrast(a, b))
        assertEquals(contrastRatio(a, b) >= 3.0, meetsGraphicContrast(a, b))
        assertEquals(4.5, TEXT_CONTRAST_MIN, 1e-9)
        assertEquals(3.0, GRAPHIC_CONTRAST_MIN, 1e-9)
    }

    @Test
    fun `对比度公式与方案2点1表实测值对拍 - 抽样四组`() {
        assertEquals(17.01, contrastRatio(DesignTokens.Light.textPrimary, DesignTokens.Light.bgPage), 0.02)
        assertEquals(5.11, contrastRatio(SchedulesyncDefaults.PairColorA, DesignTokens.Light.bgPage), 0.02)
        assertEquals(2.57, contrastRatio(SchedulesyncDefaults.PairColorB, DesignTokens.Light.bgPage), 0.02)
        assertEquals(6.78, contrastRatio(SchedulesyncDefaults.PairColorADark, DesignTokens.Dark.bgPage), 0.02)
    }

    // ---------- 取值逐字 pin（方案 §2.1.2 中性阶） ----------
    @Test
    fun `中性阶亮色九档取值与方案表逐字一致`() {
        val t = DesignTokens.Light
        assertEquals("bgPage", Color(0xFFFFFFFF), t.bgPage)
        assertEquals("bgCard", Color(0xFFFFFFFF), t.bgCard)
        assertEquals("bgCell", Color(0xFFF2F2F7), t.bgCell)
        assertEquals("bgChip", Color(0xFFECECF1), t.bgChip)
        assertEquals("textPrimary", Color(0xFF1C1C1E), t.textPrimary)
        assertEquals("textSecondary", Color(0xFF6C6C70), t.textSecondary)
        assertEquals("textTertiary", Color(0xFF8E8E93), t.textTertiary)
        assertEquals("divider", Color(0xFFC6C6C8), t.divider)
        assertEquals("outline", Color(0xFF8E8E93), t.outline)
    }

    @Test
    fun `中性阶暗色九档取值与方案表逐字一致`() {
        val t = DesignTokens.Dark
        assertEquals("bgPage", Color(0xFF121212), t.bgPage)
        assertEquals("bgCard", Color(0xFF1C1C1E), t.bgCard)
        assertEquals("bgCell", Color(0xFF2C2C2E), t.bgCell)
        assertEquals("bgChip", Color(0xFF2C2C2E), t.bgChip)
        assertEquals("textPrimary", Color(0xFFF2F2F2), t.textPrimary)
        assertEquals("textSecondary", Color(0xFFA1A1A6), t.textSecondary)
        assertEquals("textTertiary", Color(0xFF8E8E93), t.textTertiary)
        assertEquals("divider", Color(0xFF3A3A3C), t.divider)
        assertEquals("outline", Color(0xFF8E8E93), t.outline)
    }

    @Test
    fun `语义色成对取值与方案表一致 - success 采纳待复核候选1F7A33`() {
        assertEquals("error亮", Color(0xFFD70015), DesignTokens.Light.error)
        assertEquals("error暗", Color(0xFFFF6961), DesignTokens.Dark.error)
        // 方案 §2.1.3 待复核：#248A3D 白底 4.40 未达 4.5 → 复算后改用 #1F7A33（白底 5.40、分组底 4.84、chip底 4.58）
        assertEquals("success亮", Color(0xFF1F7A33), DesignTokens.Light.success)
        assertEquals("success暗", Color(0xFF4CD964), DesignTokens.Dark.success)
        assertEquals("warning亮", Color(0xFFB25000), DesignTokens.Light.warning)
        assertEquals("warning暗", Color(0xFFFFB74D), DesignTokens.Dark.warning)
        assertEquals("nowLine亮", Color(0xFFE53935), DesignTokens.Light.nowLine)
        assertEquals("nowLine暗", Color(0xFFFF6961), DesignTokens.Dark.nowLine)
        // 主题色默认档（§2.1.1）
        assertEquals(Color(0xFF4A6FA5), SchedulesyncDefaults.PairColorA)
        assertEquals(Color(0xFF7D9CD6), SchedulesyncDefaults.PairColorADark)
        assertEquals(Color(0xFFD98BA5), SchedulesyncDefaults.PairColorB)
        assertEquals(Color(0xFFE29BB4), SchedulesyncDefaults.PairColorBDark)
    }

    // ---------- 文字级 ≥4.5（亮色） ----------
    @Test
    fun `亮色文字级 token 在四底上全部达4点5`() {
        val t = DesignTokens.Light
        val page = t.bgPage
        val card = t.bgCard
        val cell = t.bgCell
        val chip = t.bgChip
        // textPrimary：标题/正文/课块文字
        assertText("light.textPrimary", t.textPrimary, page)
        assertText("light.textPrimary", t.textPrimary, card)
        assertText("light.textPrimary", t.textPrimary, cell)
        assertText("light.textPrimary", t.textPrimary, chip)
        // textSecondary：副行/列头/页签未选中（表列 白底5.23、分组底4.69）
        assertText("light.textSecondary", t.textSecondary, page)
        assertText("light.textSecondary", t.textSecondary, card)
        assertText("light.textSecondary", t.textSecondary, cell)
        // 语义色：错误/成功/警示（可作小字）
        assertText("light.error", t.error, page)
        assertText("light.error", t.error, card)
        assertText("light.error", t.error, cell)
        assertText("light.error", t.error, chip)
        assertText("light.success", t.success, page)
        assertText("light.success", t.success, card)
        assertText("light.success", t.success, cell)
        assertText("light.success", t.success, chip)
        assertText("light.warning", t.warning, page)
        assertText("light.warning", t.warning, card)
        assertText("light.warning", t.warning, cell)
        // 主题色A：亮底 5.11 ✓ 可作文字/图标
        assertText("light.themeA", SchedulesyncDefaults.PairColorA, page)
        assertText("light.themeA", SchedulesyncDefaults.PairColorA, card)
        assertText("light.themeA", SchedulesyncDefaults.PairColorA, cell)
    }

    // ---------- 文字级 ≥4.5（暗色） ----------
    @Test
    fun `暗色文字级 token 在四底上全部达4点5`() {
        val t = DesignTokens.Dark
        val page = t.bgPage
        val card = t.bgCard
        val cell = t.bgCell
        val chip = t.bgChip
        assertText("dark.textPrimary", t.textPrimary, page)
        assertText("dark.textPrimary", t.textPrimary, card)
        assertText("dark.textPrimary", t.textPrimary, cell)
        assertText("dark.textPrimary", t.textPrimary, chip)
        assertText("dark.textSecondary", t.textSecondary, page)
        assertText("dark.textSecondary", t.textSecondary, card)
        assertText("dark.textSecondary", t.textSecondary, cell)
        assertText("dark.textSecondary", t.textSecondary, chip)
        assertText("dark.error", t.error, page)
        assertText("dark.error", t.error, card)
        assertText("dark.error", t.error, cell)
        assertText("dark.error", t.error, chip)
        assertText("dark.success", t.success, page)
        assertText("dark.success", t.success, card)
        assertText("dark.success", t.success, cell)
        assertText("dark.success", t.success, chip)
        assertText("dark.warning", t.warning, page)
        assertText("dark.warning", t.warning, card)
        assertText("dark.warning", t.warning, cell)
        assertText("dark.warning", t.warning, chip)
        // 主题色暗档：A #7D9CD6（6.78）、B #E29BB4（8.55）均可作文字/图标
        assertText("dark.themeA", SchedulesyncDefaults.PairColorADark, page)
        assertText("dark.themeA", SchedulesyncDefaults.PairColorADark, card)
        assertText("dark.themeA", SchedulesyncDefaults.PairColorADark, cell)
        assertText("dark.themeA", SchedulesyncDefaults.PairColorADark, chip)
        assertText("dark.themeB", SchedulesyncDefaults.PairColorBDark, page)
        assertText("dark.themeB", SchedulesyncDefaults.PairColorBDark, card)
        assertText("dark.themeB", SchedulesyncDefaults.PairColorBDark, cell)
        assertText("dark.themeB", SchedulesyncDefaults.PairColorBDark, chip)
    }

    // ---------- 描边/图标/大字级 ≥3 ----------
    @Test
    fun `亮色描边与大字级 token 达3`() {
        val t = DesignTokens.Light
        // outline：控件描边/非文本边界（表列 白底 3.26 ✓；控件只落在页面/卡片底）
        assertGraphic("light.outline", t.outline, t.bgPage)
        assertGraphic("light.outline", t.outline, t.bgCard)
        // textTertiary：仅限 ≥18sp 或纯装饰（页面/卡片底 3.26）
        assertGraphic("light.textTertiary", t.textTertiary, t.bgPage)
        assertGraphic("light.textTertiary", t.textTertiary, t.bgCard)
        // known-below 反向守护 + 数值 pin（R1 修复）：outline/textTertiary 与 #8E8E93 同值，
        // 在分组底 2.92、chip 底 2.77 均 <3 —— 故控件描边/≥18sp 大字只准落页面与卡片底。
        // §2.2 休整栏用色规则改 textPrimary on bgChip——承接方 T-05 已落地于 WeekGrid.BreakRow
        // （`color = tokens.textPrimary` on `tokens.bgChip`）；本守护钉住 textSecondary 的规范矛盾。
        assertKnownBelow("light.outline@cell", t.outline, t.bgCell, 3.0, 2.92)
        assertKnownBelow("light.outline@chip", t.outline, t.bgChip, 3.0, 2.77)
        assertKnownBelow("light.textTertiary@cell", t.textTertiary, t.bgCell, 3.0, 2.92)
        assertKnownBelow("light.textTertiary@chip", t.textTertiary, t.bgChip, 3.0, 2.77)
        // 今日红线 nowLine：图形级，四底皆 ≥3（另加今日列底色与列头加粗，见 A-18）
        assertGraphic("light.nowLine", t.nowLine, t.bgPage)
        assertGraphic("light.nowLine", t.nowLine, t.bgCard)
        assertGraphic("light.nowLine", t.nowLine, t.bgCell)
        assertGraphic("light.nowLine", t.nowLine, t.bgChip)
        // 主题色B亮档 2.57 ✗ → 锁死「禁作正文/图标/选中标签，仅填充」
        assertTrue(
            "light.themeB 白底 ${"%.2f".format(contrastRatio(SchedulesyncDefaults.PairColorB, t.bgPage))}:1 必须 <4.5（禁作文字/图标）",
            contrastRatio(SchedulesyncDefaults.PairColorB, t.bgPage) < 4.5,
        )
    }

    @Test
    fun `暗色描边与大字级 token 达3`() {
        val t = DesignTokens.Dark
        assertGraphic("dark.outline", t.outline, t.bgPage)
        assertGraphic("dark.outline", t.outline, t.bgCard)
        assertGraphic("dark.outline", t.outline, t.bgCell)
        assertGraphic("dark.outline", t.outline, t.bgChip)
        assertGraphic("dark.textTertiary", t.textTertiary, t.bgPage)
        assertGraphic("dark.textTertiary", t.textTertiary, t.bgCard)
        assertGraphic("dark.textTertiary", t.textTertiary, t.bgCell)
        assertGraphic("dark.textTertiary", t.textTertiary, t.bgChip)
        assertGraphic("dark.nowLine", t.nowLine, t.bgPage)
        assertGraphic("dark.nowLine", t.nowLine, t.bgCard)
        assertGraphic("dark.nowLine", t.nowLine, t.bgCell)
        assertGraphic("dark.nowLine", t.nowLine, t.bgChip)
    }

    /** 方案表只给了「白底/分组底」两档文字实测；chip 底组合为已知边界，不放行 4.5，但必须仍守描边级。 */
    @Test
    fun `chip底上的次级与警示文字仍守描边级3`() {
        val t = DesignTokens.Light
        assertGraphic("light.textSecondary@chip", t.textSecondary, t.bgChip) // 实测 4.44
        assertGraphic("light.warning@chip", t.warning, t.bgChip)             // 实测 4.41
        assertGraphic("light.error@chip", t.error, t.bgChip)                 // 实测 4.57
        assertGraphic("light.success@chip", t.success, t.bgChip)             // 实测 4.58
        assertGraphic("light.themeA@chip", SchedulesyncDefaults.PairColorA, t.bgChip) // 实测 4.34
        // known-below 反向守护 + 数值 pin（R1 修复）：三组已知 <4.5 的 chip 底组合此前只被降档
        // 放行为「≥3 即绿」，没有一条断言钉住它们「已知 <4.5」——将来 textSecondary 一改，
        // 断言照样绿，4.5 线在这组上事实上消失。现在补上：变达标或更差都会红。
        // §2.2 休整栏用色规则改 textPrimary on bgChip——承接方 T-05 已落地于 WeekGrid.BreakRow
        // （`color = tokens.textPrimary` on `tokens.bgChip`）；本守护钉住 textSecondary 的规范矛盾。
        assertKnownBelow("light.textSecondary@chip", t.textSecondary, t.bgChip, 4.5, 4.44)
        assertKnownBelow("light.warning@chip", t.warning, t.bgChip, 4.5, 4.41)
        assertKnownBelow("light.themeA@chip", SchedulesyncDefaults.PairColorA, t.bgChip, 4.5, 4.34)
    }

    // ---------- §2.1.3 课块 8 色零改动 + 黑字达标 ----------
    @Test
    fun `课块8色色表零改动 - 与服务器PALETTE_SIZE对齐的既定8值`() {
        assertEquals(
            listOf(
                Color(0xFF6C8EBF), Color(0xFFD98BA5), Color(0xFF85B88A), Color(0xFFE0A458),
                Color(0xFF9B8EC4), Color(0xFF5FB0B7), Color(0xFFD97070), Color(0xFFA8A15C),
            ),
            SchedulesyncDefaults.CoursePalette,
        )
        assertEquals(8, SchedulesyncDefaults.CoursePalette.size)
    }

    @Test
    fun `课块文字用 textPrimary - 黑字8比8达4点5白字8比8不达标`() {
        val ink = DesignTokens.Light.textPrimary
        SchedulesyncDefaults.CoursePalette.forEachIndexed { i, c ->
            assertText("课块#$i 黑字", ink, c)
            assertTrue(
                "课块#$i 白字 ${"%.2f".format(contrastRatio(Color.White, c))}:1 应 <4.5（故课块文字不用白）",
                contrastRatio(Color.White, c) < 4.5,
            )
        }
    }
}
