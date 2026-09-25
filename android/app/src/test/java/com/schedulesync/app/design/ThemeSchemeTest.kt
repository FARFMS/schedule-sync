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
            // on-* 只在 白/近黑 两档墨色里选（闸门的取值域）
            for (c in listOf(s.onPrimary, s.onSecondary, s.onError)) {
                assertTrue("$tag on-* 墨色必须是白或近黑 #1C1C1E，实测 $c",
                    c == Color.White || c == Color(0xFF1C1C1E))
            }
        }
    }

    @Test fun `light on-primary and on-secondary differ from M3 dark-purple defaults`() {
        // 修既有隐患：暗色 M3 默认 onPrimary=#381E72 压在 #4A6FA5 上只有 2.57:1
        val s = scheduleSyncColorScheme(a, b, dark = true)
        assertTrue("onPrimary 不得再是 M3 默认暗紫", s.onPrimary != Color(0xFF381E72))
        assertTrue("onSecondary 不得再是 M3 默认暗紫", s.onSecondary != Color(0xFF381E72))
    }
}
