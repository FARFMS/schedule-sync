package com.schedulesync.app.design

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-01 §2.1 接线自检：`lightColorScheme/darkColorScheme` 改吃 token（方案 §5.1 文件行）。
 *
 * 断言两件事：
 *  1) surface 家族（background/surface/surfaceVariant/outline/outlineVariant/error）逐 token 取自 [DesignTokens]；
 *  2) on-* 语义色全部过 4.5:1 闸门——不再出现「白字压亮底」与 M3 默认暗紫 onPrimary。
 */
class ThemeSchemeTest {

    private val a = SchedulesyncDefaults.PairColorA
    private val b = SchedulesyncDefaults.PairColorB

    @Test fun `light scheme consumes light tokens - surface family`() {
        val t = DesignTokens.Light
        val s = scheduleSyncColorScheme(a, b, dark = false)
        assertEquals(t.bgPage, s.background)
        assertEquals(t.textPrimary, s.onBackground)
        assertEquals(t.bgCard, s.surface)
        assertEquals(t.textPrimary, s.onSurface)
        assertEquals(t.bgCell, s.surfaceVariant)
        assertEquals(t.textSecondary, s.onSurfaceVariant)
        assertEquals(t.outline, s.outline)
        assertEquals(t.divider, s.outlineVariant)
        assertEquals(t.error, s.error)
        assertEquals(a, s.primary)
        assertEquals(b, s.secondary)
    }

    @Test fun `dark scheme consumes dark tokens - surface family`() {
        val t = DesignTokens.Dark
        val s = scheduleSyncColorScheme(a, b, dark = true)
        assertEquals(t.bgPage, s.background)
        assertEquals(t.textPrimary, s.onBackground)
        assertEquals(t.bgCard, s.surface)
        assertEquals(t.textPrimary, s.onSurface)
        assertEquals(t.bgCell, s.surfaceVariant)
        assertEquals(t.textSecondary, s.onSurfaceVariant)
        assertEquals(t.outline, s.outline)
        assertEquals(t.divider, s.outlineVariant)
        assertEquals(t.error, s.error)
    }

    @Test fun `default theme colors lift to dark variants - spec 2 1 1`() {
        // 默认 A/B 在暗底必须换成 #7D9CD6（6.78 ✓）/ #E29BB4（8.55 ✓），否则暗底强调色不达标
        val s = scheduleSyncColorScheme(a, b, dark = true)
        assertEquals(SchedulesyncDefaults.PairColorADark, s.primary)
        assertEquals(SchedulesyncDefaults.PairColorBDark, s.secondary)
        assertTrue(meetsTextContrast(s.primary, DesignTokens.Dark.bgPage))
        assertTrue(meetsTextContrast(s.secondary, DesignTokens.Dark.bgPage))
    }

    @Test fun `custom user colors pass through unchanged - settings choice is respected`() {
        val customA = Color(0xFF556677)
        val customB = Color(0xFFAA3355)
        assertEquals(customA, scheduleSyncColorScheme(customA, customB, dark = false).primary)
        assertEquals(customB, scheduleSyncColorScheme(customA, customB, dark = false).secondary)
        // 自定义色（用户输入）暗色不改写——只经 on-* 闸门兜文字
        assertEquals(customA, scheduleSyncColorScheme(customA, customB, dark = true).primary)
        assertEquals(customB, scheduleSyncColorScheme(customA, customB, dark = true).secondary)
    }

    @Test fun `on colors clear the 4 5 text gate in both themes`() {
        for (dark in listOf(false, true)) {
            val tag = if (dark) "暗" else "亮"
            val s = scheduleSyncColorScheme(a, b, dark)
            assertTrue("$tag onPrimary×primary <4.5", meetsTextContrast(s.onPrimary, s.primary))
            assertTrue("$tag onSecondary×secondary <4.5", meetsTextContrast(s.onSecondary, s.secondary))
            assertTrue("$tag onError×error <4.5", meetsTextContrast(s.onError, s.error))
            assertTrue("$tag onSurface×surface <4.5", meetsTextContrast(s.onSurface, s.surface))
            assertTrue("$tag onBackground×background <4.5", meetsTextContrast(s.onBackground, s.background))
            assertTrue("$tag onSurfaceVariant×surfaceVariant <4.5",
                meetsTextContrast(s.onSurfaceVariant, s.surfaceVariant))
            // on-* 墨色取值域：白 / 近黑（默认 A/B 的底色都落在两档可达区，故仍只出这两档）；
            // 中段底色才会降到第三档纯黑——见 [custom colors get on colors that clear the 4 5 gate]
            for (c in listOf(s.onPrimary, s.onSecondary, s.onError)) {
                assertTrue("$tag on-* 墨色必须是白或近黑 #1C1C1E，实测 $c",
                    c == Color.White || c == Color(0xFF1C1C1E))
            }
        }
    }

    @Test fun `custom colors get on colors that clear the 4 5 gate - mid gray included`() {
        // R1：简报 §2.1.1 明文「用户仍可在设置页自由换色」→ 自定义色（用户输入）也必须过
        // on-* 4.5:1 闸门。中段灰 #808080（L=0.216）正是白（L≤0.183）与近黑（L≥0.228）两档的
        // 盲区：白 3.95、近黑 4.31 双双 <4.5，须由第三档纯黑（5.32）承接。
        val midGray = Color(0xFF808080)   // 中段灰（评审点名必含）
        val deepDark = Color(0xFF101010)  // 极深底 → 走白档
        val nearWhite = Color(0xFFEFEFEF) // 极浅底 → 走近黑档
        // 先证明盲区真实存在——否则「中段灰过闸」是假绿
        assertTrue("白在 #808080 上应 <4.5（盲区前提）", !meetsTextContrast(Color.White, midGray))
        assertTrue("近黑 #1C1C1E 在 #808080 上应 <4.5（盲区前提）",
            !meetsTextContrast(Color(0xFF1C1C1E), midGray))
        for (dark in listOf(false, true)) {
            val tag = if (dark) "暗" else "亮"
            for (bg in listOf(midGray, deepDark, nearWhite)) {
                val s = scheduleSyncColorScheme(bg, bg, dark)
                assertTrue("$tag onPrimary on 自定义底 <4.5", meetsTextContrast(s.onPrimary, bg))
                assertTrue("$tag onSecondary on 自定义底 <4.5", meetsTextContrast(s.onSecondary, bg))
                assertTrue("$tag on-* 墨色必须属 白/近黑/纯黑 三档，实测 ${s.onPrimary}",
                    s.onPrimary == Color.White || s.onPrimary == Color(0xFF1C1C1E) ||
                        s.onPrimary == Color.Black)
            }
        }
        // 中段灰必须真的落到第三档纯黑（既非白也非近黑）
        assertEquals(Color.Black, scheduleSyncColorScheme(midGray, midGray, dark = false).onPrimary)
        assertEquals(Color.Black, scheduleSyncColorScheme(midGray, midGray, dark = true).onSecondary)
    }

    @Test fun `light on-primary and on-secondary differ from M3 dark-purple defaults`() {
        // 修既有隐患：暗色 M3 默认 onPrimary=#381E72 压在 #4A6FA5 上只有 2.57:1
        val s = scheduleSyncColorScheme(a, b, dark = true)
        assertTrue("onPrimary 不得再是 M3 默认暗紫", s.onPrimary != Color(0xFF381E72))
        assertTrue("onSecondary 不得再是 M3 默认暗紫", s.onSecondary != Color(0xFF381E72))
    }
}
