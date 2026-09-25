package com.schedulesync.app.design

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnitType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-01 §2.2 字阶 / §2.3 圆角·间距·海拔 取值自检。
 * 值逐字取自简报 §2.2 表与 §2.3 三级圆角 / 4-8 节奏 / 三层海拔表。
 */
class DesignScaleTest {

    // ---------- §2.2 字阶 ----------

    @Test fun `type scale matches spec table - 11 roles size and line height`() {
        val t = ScheduleSyncTypography
        fun check(name: String, size: Float, line: Float, s: androidx.compose.ui.text.TextStyle) {
            assertEquals("$name.fontSize", size, s.fontSize.value, 0f)
            assertEquals("$name.lineHeight", line, s.lineHeight.value, 0f)
            assertEquals("$name 必须是 sp（随系统字号缩放）", TextUnitType.Sp, s.fontSize.type)
            assertEquals("$name.lineHeight 必须是 sp", TextUnitType.Sp, s.lineHeight.type)
        }
        check("displaySmall", 36f, 44f, t.displaySmall)   // 配对邀请大码
        check("headlineSmall", 24f, 32f, t.headlineSmall) // 空态主句
        check("titleLarge", 22f, 28f, t.titleLarge)       // 屏幕标题
        check("titleMedium", 16f, 22f, t.titleMedium)     // 分区卡标题、详情课名
        check("titleSmall", 14f, 20f, t.titleSmall)       // 页签/胶囊标签/第N周
        check("bodyLarge", 16f, 24f, t.bodyLarge)         // 表单输入、详情值
        check("bodyMedium", 14f, 20f, t.bodyMedium)       // 次级正文、休整栏
        check("bodySmall", 12f, 16f, t.bodySmall)         // 副行/备注/错误提示
        check("labelLarge", 14f, 20f, t.labelLarge)       // 按钮文字
        check("labelMedium", 12f, 16f, t.labelMedium)     // chip/状态徽标
        check("labelSmall", 11f, 16f, t.labelSmall)       // 仅课块内文字
    }

    @Test fun `no light or thin weights anywhere in the type scale - hig legibility`() {
        val t = ScheduleSyncTypography
        val roles = mapOf(
            "displaySmall" to t.displaySmall, "headlineSmall" to t.headlineSmall,
            "titleLarge" to t.titleLarge, "titleMedium" to t.titleMedium,
            "titleSmall" to t.titleSmall, "bodyLarge" to t.bodyLarge,
            "bodyMedium" to t.bodyMedium, "bodySmall" to t.bodySmall,
            "labelLarge" to t.labelLarge, "labelMedium" to t.labelMedium,
            "labelSmall" to t.labelSmall,
        )
        for ((name, s) in roles) {
            val w = s.fontWeight?.weight ?: 400
            assertTrue("$name 字重 $w 违反 hig/typography.md「avoid light font weights」", w >= 400)
        }
    }

    // ---------- §2.3 圆角三级 ----------

    private fun assertDp(expected: Float, actual: Dp, name: String) =
        assertEquals("$name 应为 ${expected.toInt()}dp", expected, actual.value, 0f)

    @Test fun `corner radius is the three tier scale - 8 14 20`() {
        assertDp(8f, SchedulesyncDefaults.Radius.Sm, "R-sm")
        assertDp(14f, SchedulesyncDefaults.Radius.Md, "R-md")
        assertDp(20f, SchedulesyncDefaults.Radius.Lg, "R-lg")
        // 既有消费 Components.kt 走 CornerCard——必须与 R-lg 同值（保留兼容）
        assertEquals(SchedulesyncDefaults.Radius.Lg, SchedulesyncDefaults.CornerCard)
    }

    // ---------- §2.3 间距 4/8 节奏 ----------

    @Test fun `spacing follows the 4 8 rhythm - 4 8 16 24 32 48`() {
        val sp = SchedulesyncDefaults.Space
        assertDp(4f, sp.Xs, "XS")
        assertDp(8f, sp.S, "S")
        assertDp(16f, sp.M, "M")
        assertDp(24f, sp.L, "L")
        assertDp(32f, sp.Xl, "XL")
        assertDp(48f, sp.Xxl, "XXL")
        // 节奏自检：每级都是 4 的倍数（pro-rules「8dp spacing rhythm」）
        for (d in listOf(sp.Xs, sp.S, sp.M, sp.L, sp.Xl, sp.Xxl)) {
            assertTrue("${d.value}dp 不是 4 的倍数", d.value % 4f == 0f)
        }
    }

    // ---------- §2.3 海拔三层 ----------

    @Test fun `elevation has three tiers - content pressed floating`() {
        val e = SchedulesyncDefaults.Elevation
        assertDp(0f, e.Content, "内容层")
        assertDp(2f, e.Pressed, "按下态")
        assertDp(8f, e.Floating, "浮层")
        assertTrue("浮层必须高于内容层（apple-design：更大表面读起来更厚）",
            e.Floating.value > e.Content.value)
    }
}
