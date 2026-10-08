package com.schedulesync.app.design

import androidx.compose.ui.graphics.Color
import com.schedulesync.app.ui.DetailScrimAlpha
import com.schedulesync.app.ui.schedule.courseBlockTextColor
import com.schedulesync.app.ui.settings.SettingsKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * T-14 暗色一致性回归（方案 §3.11 逐项）：亮/暗双主题矩阵 + 分隔线成对值 + 授权项三处 alpha 收敛。
 *
 * 每个 `311 Rx` 测试对应 §3.11 表的一行，验收口径 = 简报硬约束 1：
 * 文字级 ≥4.5:1、非文字（图标/状态点）≥3:1、分隔线两主题可见；
 * 已知低于阈值的组合一律走 [assertKnownBelow] 反向守护 + 数值 pin（沿用 T-01/R1 范式），
 * 避免 4.5/3 这条线因「降档放行」而事实上消失。
 *
 * 纯 JVM：`Color`/`contrastRatio`/常量都是普通对象，不引 Robolectric（见 schedule-sync-android 技能）。
 */
class DarkConsistencyTest {

    // ---------- 断言工具 ----------

    private fun r2(v: Double): String = String.format(Locale.US, "%.2f", v)

    private fun hex(c: Color): String =
        "#%02X%02X%02X".format(ch(c.red), ch(c.green), ch(c.blue))

    private fun ch(f: Float): Int = (f * 255f + 0.5f).toInt()

    /** 文字级 ≥4.5:1 + 实测值 pin（双主题矩阵的数字来源）。 */
    private fun assertText(fg: Color, bg: Color, label: String, pinned: Double) {
        val r = contrastRatio(fg, bg)
        assertTrue("[$label] ${hex(fg)} on ${hex(bg)} = ${r2(r)}:1 < 4.5:1", r >= 4.5)
        assertEquals("[$label] 实测值偏离 pin ${r2(pinned)}", pinned, r, 0.02)
    }

    /** 非文字（图标/描边）级 ≥3:1。 */
    private fun assertGraphic(fg: Color, bg: Color, label: String, pinned: Double) {
        val r = contrastRatio(fg, bg)
        assertTrue("[$label] ${hex(fg)} on ${hex(bg)} = ${r2(r)}:1 < 3:1", r >= 3.0)
        assertEquals("[$label] 实测值偏离 pin ${r2(pinned)}", pinned, r, 0.02)
    }

    /**
     * known-below 反向守护 + 数值 pin（T-01/R1 范式）：断言该组合实测【确实】低于阈值并钉死数值。
     * 任一将来变得达标或更差都会红，逼人重新审视规范口径而不是让阈值线悄悄失效。
     */
    private fun assertKnownBelow(fg: Color, bg: Color, threshold: Double, pinned: Double, label: String) {
        val r = contrastRatio(fg, bg)
        assertTrue(
            "[$label] 实测 ${r2(r)}:1 应 <$threshold（已知低于阈值；若变红说明该组合已跨过阈值，" +
                "请同步更新规范口径与本守护）",
            r < threshold,
        )
        assertEquals("[$label] 实测值偏离 pin ${r2(pinned)}", pinned, r, 0.02)
    }

    // ---------- 主源码读取 ----------

    /** 从测试工作目录向上找主源码根（与 MotionTest/HapticAuditTest 同法）。 */
    private fun mainRoot(): java.io.File {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            val d = dir ?: return@repeat
            listOf(
                java.io.File(d, "src/main/java/com/schedulesync/app"),
                java.io.File(d, "app/src/main/java/com/schedulesync/app"),
            ).forEach { if (it.isDirectory) return it }
            dir = d.parentFile
        }
        throw AssertionError("找不到主源码根（工作目录 ${java.io.File(".").absolutePath}）")
    }

    /** [rel] 相对主源码根，如 `ui/MainScreen.kt`。 */
    private fun main(rel: String): String = java.io.File(mainRoot(), rel).readText()

    /**
     * 去行内 `//` 注释与块注释/KDoc 行——硬约束 5 的「注释除外」：
     * 既有注释里逐字写着 `onSurface.copy(alpha = 0.55f)`（历史出处说明），不得算作残留。
     * 先切区域再剥注释（区域锚点本身可能就是注释行）。
     */
    private fun stripLineComments(text: String): String = text.lineSequence()
        .map { it.substringBefore("//") }
        .filter { !it.trimStart().startsWith("*") && !it.trimStart().startsWith("/*") }
        .joinToString("\n")

    /**
     * 主源码里 `alpha = 0.55f` 的**非注释**命中（硬约束 5「注释除外」）：
     * 先按 `//` 截断行尾注释，再跳过整行注释/块注释续行。
     */
    private fun legacyAlphaResidue(): List<String> =
        mainRoot().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { f ->
                f.readLines().asSequence()
                    .map { it.substringBefore("//") }
                    .filter { !it.trimStart().startsWith("*") && !it.trimStart().startsWith("/*") }
                    .filter { it.contains("alpha = 0.55f") }
                    .map { "${f.name}:${it.trim().take(70)}" }
            }
            .toList()

    private fun compositeOverBlack(bg: Color, alpha: Float = DetailScrimAlpha): Color =
        Color(
            red = bg.red * (1f - alpha),
            green = bg.green * (1f - alpha),
            blue = bg.blue * (1f - alpha),
        )

    private val themes = listOf("亮" to DesignTokens.Light, "暗" to DesignTokens.Dark)

    // ================================================================
    // §3.11 R1 页面/卡片/格子三层 → §2.1.2 bgPage / bgCard / bgCell 成对值
    // ================================================================

    @Test
    fun `311 R1 - three surface layers are paired tokens and read as tiers in both themes`() {
        val l = DesignTokens.Light
        val d = DesignTokens.Dark

        // 成对：三层在亮/暗两套里各自存在，且同名层两套取值不同（一套 token、两级主题）
        assertNotEquals("亮/暗 bgPage 成对取值不同", l.bgPage, d.bgPage)
        assertNotEquals("亮/暗 bgCard 成对取值不同", l.bgCard, d.bgCard)
        assertNotEquals("亮/暗 bgCell 成对取值不同", l.bgCell, d.bgCell)

        // 暗色层次（本行要修的原问题「M3 默认只换 primary/secondary，层次不分」）：
        // 页面 < 卡片 < 格子，亮度严格递增 → 三层可分
        assertTrue(
            "暗 bgPage(${r2(d.bgPage.relativeLuminance())}) 应比 bgCard(${r2(d.bgCard.relativeLuminance())}) 更暗",
            d.bgPage.relativeLuminance() < d.bgCard.relativeLuminance(),
        )
        assertTrue(
            "暗 bgCard(${r2(d.bgCard.relativeLuminance())}) 应比 bgCell(${r2(d.bgCell.relativeLuminance())}) 更暗",
            d.bgCard.relativeLuminance() < d.bgCell.relativeLuminance(),
        )
        // 亮色：分组/格底比页面暗（分层可见；亮 bgPage=bgCard 同为白是 §2.1.2 字面）
        assertTrue("亮 bgCell 应比 bgPage 暗", l.bgCell.relativeLuminance() < l.bgPage.relativeLuminance())

        // 可见度 pin：格底相对页面「可见但不抢」（§2.1.3 暗色 1.34:1 字面值）
        assertEquals("亮 bgCell/bgPage 层可见度", 1.12, contrastRatio(l.bgCell, l.bgPage), 0.02)
        assertEquals("暗 bgCell/bgPage 层可见度（§2.1.3 字面 1.34）", 1.34, contrastRatio(d.bgCell, d.bgPage), 0.02)

        // 消费侧：课表空格底走 bgCell token（A-09 的 0.04 alpha 已换掉）
        val weekGrid = main("ui/schedule/WeekGrid.kt")
        assertTrue("课表空格底消费 tokens.bgCell", weekGrid.contains("else -> tokens.bgCell"))
    }

    // ================================================================
    // §3.11 R2 次级文字 alpha 混用（A-09）→ 全部换 token，白底/暗底均 ≥4.5:1
    // ================================================================

    @Test
    fun `311 R2 - secondary text clears 4 5 on page card cell in both themes`() {
        for ((theme, t) in themes) {
            assertText(t.textSecondary, t.bgPage, "$theme textSecondary/bgPage",
                if (theme == "亮") 5.23 else 7.28)
            assertText(t.textSecondary, t.bgCard, "$theme textSecondary/bgCard",
                if (theme == "亮") 5.23 else 6.61)
            assertText(t.textSecondary, t.bgCell, "$theme textSecondary/bgCell",
                if (theme == "亮") 4.69 else 5.42)
        }
        // known-below（T-01 既定边界，非本任务引入）：亮色 textSecondary 落 chip 底 4.44 <4.5
        // → 次级文字不上 chip 底，chip 内用 textPrimary（WeekGrid.BreakRow 已落地）。
        assertKnownBelow(
            DesignTokens.Light.textSecondary, DesignTokens.Light.bgChip,
            4.5, 4.44, "亮 textSecondary/bgChip",
        )
        assertKnownBelow(
            DesignTokens.Light.textTertiary, DesignTokens.Light.bgChip,
            3.0, 2.77, "亮 textTertiary/bgChip",
        )
    }

    @Test
    fun `311 R2 - legacy alpha mix from A 09 is gone from every audited site`() {
        // A-09 点名的站点清单（方案 §1.3 表）：WeekGrid 节号/列头/空格、TabBar 页签、三处副文案
        val weekGrid = stripLineComments(main("ui/schedule/WeekGrid.kt"))
        assertFalse("时间列节号不得再写 alpha = 0.45f", weekGrid.contains("alpha = 0.45f"))
        assertFalse("列头非今日不得再写 alpha = 0.6f", weekGrid.contains("alpha = 0.6f"))
        assertFalse("暗色空格子不得再写 alpha = 0.04f", weekGrid.contains("alpha = 0.04f"))

        val mainScreen = stripLineComments(main("ui/MainScreen.kt"))
        assertFalse("MainScreen 主源码不得再写 alpha = 0.55f（注释除外）", mainScreen.contains("alpha = 0.55f"))

        // §3.11 消费侧：图标/副文案一律 token（见 R7 的 Icon tint 钉）
        assertTrue("列头非今日走 tokens.textSecondary", weekGrid.contains("tokens.textSecondary"))
    }

    /**
     * 【授权项 · 硬约束 2】A-09 遗留三处 `alpha = 0.55f` 副文案 → token，
     * 只动颜色不动布局与文案：详情副文案 / 关于副行 / 最近更新副行。
     */
    @Test
    fun `T14 - the three authorized alpha 0 55 secondary lines are token color now`() {
        // ① 详情副文案（MainScreen.DetailRow）
        val detail = stripLineComments(
            main("ui/MainScreen.kt").substringAfter("private fun DetailRow(", ""),
        )
        assertTrue("锚点 MainScreen.DetailRow 在场", detail.isNotEmpty())
        assertTrue("详情副文案取 tokens.textSecondary", detail.contains("tokens.textSecondary"))
        assertFalse("详情副文案不得再写 alpha = 0.55f", detail.contains("alpha = 0.55f"))

        // ② 关于副行（SettingsPageImpl 关于分区）
        val about = stripLineComments(
            main("ui/settings/SettingsPageImpl.kt").substringAfter("// 6 关于", ""),
        )
        assertTrue("锚点「// 6 关于」在场", about.isNotEmpty())
        assertTrue("关于副行取 tokens.textSecondary", about.contains("tokens.textSecondary"))
        assertFalse("关于副行不得再写 alpha = 0.55f", about.contains("alpha = 0.55f"))

        // ③ 顶栏 lastUpdatedLabel 副行（SchedulePageImpl）
        val topBar = stripLineComments(
            main("ui/schedule/SchedulePageImpl.kt")
                .substringAfter("// 顶栏：标题 + 最近更新于", "")
                .substringBefore("// ---- §3.10"),
        )
        assertTrue("锚点「顶栏：标题 + 最近更新于」在场", topBar.isNotEmpty())
        assertTrue("顶栏副行取 tokens.textSecondary", topBar.contains("tokens.textSecondary"))
        assertFalse("顶栏副行不得再写 alpha = 0.55f", topBar.contains("alpha = 0.55f"))
        assertTrue("顶栏副行仍渲染 lastUpdatedLabel（文案未动）", topBar.contains("lastUpdatedLabel"))

        // 双主题：三处都落在 bgPage/bgCard 上，textSecondary 两主题实测 5.23/7.28（bgPage）、
        // 5.23/6.61（bgCard）——数字由 `311 R2` 钉住，此处再确认落底组合成立。
        for ((theme, t) in themes) {
            assertText(t.textSecondary, t.bgPage, "$theme 三处副行落底 bgPage",
                if (theme == "亮") 5.23 else 7.28)
        }
    }

    /**
     * 硬约束 5「源码无 `alpha = 0.55f` 残留，注释除外」的落地钉。
     *
     * 口径变更（终审预授权收敛后）：原为「恰 1 处已知超范围残留（`LoginOverlay.kt › LoginTab`
     * 未选中标签）」，该站点已按终审预授权一行收敛为 `colorScheme.onSurfaceVariant` →
     * 本钉改为**断言残留清单为空**：保住对**新增**残留的盯防（任一命中即红），保留逐字匹配强度。
     */
    @Test
    fun `T14 - main source keeps zero alpha 0 55 residue`() {
        val hits = legacyAlphaResidue()
        assertTrue(
            "主源码 alpha = 0.55f（非注释）残留清单应为空；出现命中 = 新增残留，请同步处理并更新本守护：" +
                hits.joinToString("；"),
            hits.isEmpty(),
        )
    }

    // ================================================================
    // §3.11 R3 分隔线 → divider 成对值，两主题都可见（pro-rules: separators visible in both themes）
    // ================================================================

    @Test
    fun `311 R3 - divider is paired and visible in both themes`() {
        val l = DesignTokens.Light
        val d = DesignTokens.Dark

        // 成对值（方案 §2 分隔线行字面）
        assertEquals("亮 divider 成对值 #C6C6C8", Color(0xFFC6C6C8), l.divider)
        assertEquals("暗 divider 成对值 #3A3A3C", Color(0xFF3A3A3C), d.divider)

        // 可见：与所在底必须有可测差异（>1），两主题都断
        for ((theme, t) in themes) {
            for ((gn, ground) in listOf("bgPage" to t.bgPage, "bgCard" to t.bgCard)) {
                val r = contrastRatio(t.divider, ground)
                assertTrue("[$theme divider/$gn] = ${r2(r)}:1 不可见（应 >1）", r > 1.0)
            }
        }
        // 数值 pin（简报 §2 divider 行：亮 1.71 / 暗 1.65）
        assertEquals("亮 divider/bgPage", 1.71, contrastRatio(l.divider, l.bgPage), 0.02)
        assertEquals("亮 divider/bgCard", 1.71, contrastRatio(l.divider, l.bgCard), 0.02)
        assertEquals("暗 divider/bgPage（简报字面 1.65）", 1.65, contrastRatio(d.divider, d.bgPage), 0.02)
        assertEquals("暗 divider/bgCard", 1.50, contrastRatio(d.divider, d.bgCard), 0.02)

        // 装饰级定位（不得冒充控件描边/文字）：两主题都比 outline 淡
        for ((theme, t) in themes) {
            assertTrue(
                "[$theme] divider(${r2(contrastRatio(t.divider, t.bgPage))}) 应比 outline(" +
                    "${r2(contrastRatio(t.outline, t.bgPage))}) 淡——装饰豁免 3:1，不得替代描边",
                contrastRatio(t.divider, t.bgPage) < contrastRatio(t.outline, t.bgPage),
            )
        }
    }

    // ================================================================
    // §3.11 R4 课块文字 → 与主题无关（对比发生在「字 vs 色块」），8/8 ≥4.5:1
    // ================================================================

    @Test
    fun `311 R4 - course block text is theme independent and clears 4 5 on all eight`() {
        val ok = SchedulesyncDefaults.CoursePalette.count {
            meetsTextContrast(courseBlockTextColor(it), it)
        }
        assertEquals("课块文字在 8 色板上 8/8 达 4.5:1", 8, ok)

        // 主题无关：底色取固定色板（非主题 token），文字色只吃底色、不取 LocalDesignTokens
        // U8 等价改写：课块文字由 Text 改 CourseBlockCanvas 直绘，色参数名 color → textColor，
        // 断言对象（「文字色 = courseBlockTextColor(blockBg)」这一等式）与强度逐字不变。
        val weekGrid = main("ui/schedule/WeekGrid.kt")
        assertTrue("课块底 = CoursePalette[colorIndex]", weekGrid.contains("SchedulesyncDefaults.CoursePalette[paletteIdx]"))
        assertTrue("课块文字 = courseBlockTextColor(blockBg)", weekGrid.contains("textColor = courseBlockTextColor(blockBg)"))
        assertFalse("课块文字不得改取主题 token（暗色 textPrimary 是近白）",
            weekGrid.contains("textColor = tokens.textPrimary"))

        // known-below 反向守护：暗色 textPrimary（#F2F2F2 近白）落在 8 色板上 8/8 <4.5 ——
        // 这正是「课块文字必须与主题无关」的证据；谁把消费改成 tokens.textPrimary，本守护即红。
        val darkFails = SchedulesyncDefaults.CoursePalette.count {
            contrastRatio(DesignTokens.Dark.textPrimary, it) < 4.5
        }
        assertEquals("暗色 textPrimary 应在 8 色上全部不达标", 8, darkFails)
        assertKnownBelow(
            DesignTokens.Dark.textPrimary, SchedulesyncDefaults.CoursePalette[0],
            4.5, 3.00, "暗 textPrimary/#0",
        )
        // 亮色 token（#1C1C1E）与实际渲染同为深墨：8/8 达标，与主题无关的结论一致
        val lightOk = SchedulesyncDefaults.CoursePalette.count {
            meetsTextContrast(DesignTokens.Light.textPrimary, it)
        }
        assertEquals("亮色 textPrimary 亦 8/8（口径一致）", 8, lightOk)
    }

    // ================================================================
    // §3.11 R5 主题色 B → 白底 2.57 只能填充；暗色 #E29BB4（8.55:1）可作文字
    // ================================================================

    @Test
    fun `311 R5 - theme B dark variant is text legal while light stays fill only`() {
        // 暗色：8.55:1（简报字面）可作文字/图标
        assertEquals("themeB 暗/bgPage = 8.55（简报字面）",
            8.55, contrastRatio(SchedulesyncDefaults.PairColorBDark, DesignTokens.Dark.bgPage), 0.02)
        assertText(SchedulesyncDefaults.PairColorBDark, DesignTokens.Dark.bgPage, "themeB 暗/bgPage", 8.55)
        assertText(SchedulesyncDefaults.PairColorBDark, DesignTokens.Dark.bgCard, "themeB 暗/bgCard", 7.76)
        assertText(SchedulesyncDefaults.PairColorBDark, DesignTokens.Dark.bgCell, "themeB 暗/bgCell", 6.36)

        // 亮色 known-below：2.57 双线（4.5 文字 / 3 图标）都不过 → 仅填充
        assertKnownBelow(SchedulesyncDefaults.PairColorB, DesignTokens.Light.bgPage, 4.5, 2.57, "themeB 亮/bgPage")
        assertKnownBelow(SchedulesyncDefaults.PairColorB, DesignTokens.Light.bgPage, 3.0, 2.57, "themeB 亮/bgPage 图标线")

        // 对照：主题色 A 两主题都可作文字（默认配对色的成对提升）
        assertText(SchedulesyncDefaults.PairColorA, DesignTokens.Light.bgPage, "themeA 亮/bgPage", 5.11)
        assertText(SchedulesyncDefaults.PairColorADark, DesignTokens.Dark.bgPage, "themeA 暗/bgPage", 6.78)
    }

    // ================================================================
    // §3.11 R6 scrim → Black@32%，暗色下同样测可读性（pro-rules: Scrim and modal legibility）
    // ================================================================

    @Test
    fun `311 R6 - scrim stays black 32 percent and foreground keeps 4 5 in both themes`() {
        // 字面值 + 详情/配对共用同一常量（消费点由 CourseDetailSheetTest / PairingSheetTest 钉）
        assertEquals("§3.7.4 scrim 字面 Black@32%", 0.32f, DetailScrimAlpha, 0f)

        // 前景可读性：卡在 scrim 之上组合，卡上文字不受压暗影响 → 两主题 ≥4.5
        for ((theme, t) in themes) {
            assertText(t.textPrimary, t.bgCard, "$theme 前景 textPrimary/bgCard",
                if (theme == "亮") 17.01 else 15.20)
            assertText(t.textSecondary, t.bgCard, "$theme 前景 textSecondary/bgCard",
                if (theme == "亮") 5.23 else 6.61)
        }

        // 暗色下 scrim 同样生效：被盖层合成 Black@32% 后与原层有可测差异（压暗可见）
        for ((theme, t) in themes) {
            val dimmed = compositeOverBlack(t.bgPage)
            val r = contrastRatio(dimmed, t.bgPage)
            assertTrue("[$theme] scrim 合成后与原页底有可测差异（${r2(r)}:1 应 >1）", r > 1.0)
        }
        assertEquals("亮 页面被 scrim 压暗", 2.23, contrastRatio(compositeOverBlack(DesignTokens.Light.bgPage), DesignTokens.Light.bgPage), 0.03)
        assertEquals("暗 页面被 scrim 压暗", 1.04, contrastRatio(compositeOverBlack(DesignTokens.Dark.bgPage), DesignTokens.Dark.bgPage), 0.03)
    }

    // ================================================================
    // §3.11 R7 图标/图片 → 图标用 textSecondary，两主题都够 3:1（pro-rules: Icon Contrast）
    // ================================================================

    @Test
    fun `311 R7 - icon color clears 3 to 1 in both themes on every ground`() {
        for ((theme, t) in themes) {
            for ((gn, ground) in listOf(
                "bgPage" to t.bgPage, "bgCard" to t.bgCard,
                "bgCell" to t.bgCell, "bgChip" to t.bgChip,
            )) {
                val r = contrastRatio(t.textSecondary, ground)
                assertTrue("[$theme 图标色 textSecondary/$gn] = ${r2(r)}:1 < 3:1", r >= 3.0)
            }
        }
        // 消费侧：TabBar 页签图标 tint 与选中标签文字都过 §2.1.1 亮度闸门（终审 Issue#1 四点之一），
        // 未选中恒取 textSecondary（else 分支保持原字面）
        val mainScreen = main("ui/MainScreen.kt")
        assertTrue(
            "选中态 = primary 过闸门（落底 bgCard，失守降级 textPrimary）",
            mainScreen.contains(
                "val selectedTint = MaterialTheme.colorScheme.primary.asTextOn(tokens.bgCard, tokens.textPrimary)",
            ),
        )
        assertTrue(
            "Icon tint = 选中（闸门色）/ 未选中 tokens.textSecondary",
            mainScreen.contains("tint = if (selected) selectedTint else tokens.textSecondary"),
        )
        assertTrue(
            "选中标签文字同源同色（与图标双编码一致）",
            mainScreen.contains("color = if (selected) selectedTint else tokens.textSecondary"),
        )
        // 选中态默认色是图形级：默认 A 两主题均 ≥3
        assertGraphic(SchedulesyncDefaults.PairColorA, DesignTokens.Light.bgPage, "选中页签图标 亮", 5.11)
        assertGraphic(SchedulesyncDefaults.PairColorADark, DesignTokens.Dark.bgPage, "选中页签图标 暗", 6.78)
    }

    // ================================================================
    // §3.11 R8 开关入口 → 设置页三选保持（业务需求，不适用 HIG「Avoid offering an app-specific
    // appearance setting」），默认必须是 system（T-11 已钉，本行复核）
    // ================================================================

    @Test
    fun `311 R8 - dark mode three way choice kept with system as default`() {
        assertEquals("system", SettingsKeys.DARK_SYSTEM)
        assertEquals("light", SettingsKeys.DARK_LIGHT)
        assertEquals("dark", SettingsKeys.DARK_DARK)
        // 默认 = 跟随系统（MainScreen 签名默认参数；三选文案映射由 SettingsPageTest 钉）
        assertTrue(
            "默认 darkMode = SettingsKeys.DARK_SYSTEM",
            main("ui/MainScreen.kt").contains("darkMode: String = SettingsKeys.DARK_SYSTEM"),
        )
        assertTrue(
            "设置页三选文案映射在场（跟随系统/浅色/深色）",
            main("ui/settings/SettingsPageImpl.kt").contains("SettingsKeys.DARK_SYSTEM to \"跟随系统\""),
        )
    }
}
