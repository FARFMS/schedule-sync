package com.schedulesync.app.ui.schedule

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.DesignTokens
import com.schedulesync.app.design.ScheduleSyncTypography
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.design.contrastRatio
import com.schedulesync.app.design.scheduleSyncColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-04 §3.1 结构纯函数断言（Dp/Color/ColorScheme 都是纯 JVM 对象，不起 Robolectric）：
 *
 * - 行高均分：吃满可用高（A-03/T4）、52dp 下限触发纵滚、休整通栏占位参与均分（T-05 预留）；
 * - 行模型：O1 保 11 节、通栏行只预留不渲染、T-05 锚点在第 4/8 节后；
 * - A-07 课块文字色：8 色板全部 ≥4.5:1 且不回退白字（白字 8/8 不达标）；
 * - A-18 今日列头底色（bgCell）上 themeA 的文字对比度（两主题）。
 */
class WeekGridStructureTest {

    // ---------- §3.1.1 行高均分 ----------

    @Test
    fun `行高均分吃满可用高且总高不超框`() {
        val h = gridHeights(
            available = 660.dp,
            periods = Periods.MAX_PERIOD,
            breakCount = 0,
            breakHeight = GridBreakHeight,
            gap = GridRowGap,
            minHeight = GridCellMinHeight,
        )
        assertEquals(
            "均分 = (H − 行间段×4dp) / 11 节",
            (660f - 11 * GridRowGap.value) / 11f,
            h.cell.value,
            0.01f,
        )
        assertTrue("行高须 ≥52dp 下限（实际 ${h.cell}）", h.cell >= GridCellMinHeight)
        assertEquals("可用高 660dp 时总高须正好铺满（不留 35% 留白）", 660f, h.total.value, 0.01f)
        assertTrue("总高不得超可用高（否则无谓纵滚）", h.total <= 660.dp)
    }

    @Test
    fun `矮屏触到行高下限时转入纵滚`() {
        val h = gridHeights(
            available = 380.dp,
            periods = Periods.MAX_PERIOD,
            breakCount = 0,
            breakHeight = GridBreakHeight,
            gap = GridRowGap,
            minHeight = GridCellMinHeight,
        )
        assertEquals("均分值 30.5dp 低于可读下限 → 抬到 52dp", GridCellMinHeight, h.cell)
        assertTrue(
            "触底后总高 ${h.total} > 可用 380dp → LazyColumn 纵滚接管（不是把格子压小）",
            h.total > 380.dp,
        )
    }

    @Test
    fun `休整通栏占位参与均分 - T05 预留`() {
        val withBreaks = gridHeights(
            available = 760.dp,
            periods = Periods.MAX_PERIOD,
            breakCount = 2,
            breakHeight = 32.dp,
            gap = GridRowGap,
            minHeight = GridCellMinHeight,
        )
        val noBreaks = gridHeights(
            available = 760.dp,
            periods = Periods.MAX_PERIOD,
            breakCount = 0,
            breakHeight = 32.dp,
            gap = GridRowGap,
            minHeight = GridCellMinHeight,
        )
        assertTrue(
            "两条通栏占位后节格须变矮（同一可用高下均分被摊薄）：${withBreaks.cell} < ${noBreaks.cell}",
            withBreaks.cell < noBreaks.cell,
        )
        assertEquals(
            "含通栏的总高 = 11×cell + 2×32dp + 13×4dp，须正好吃满 760dp",
            760f,
            withBreaks.total.value,
            0.01f,
        )
    }

    // ---------- 行模型（O1 保 11 节 + T-05 通栏预留） ----------

    @Test
    fun `行模型默认保11节且不含通栏`() {
        val rows = gridRows()
        assertEquals("O1：数据保 11 节，不做目标图 10 节裁剪", Periods.MAX_PERIOD, rows.size)
        assertEquals(
            "节次须为 1..11 连续",
            (1..Periods.MAX_PERIOD).toList(),
            rows.filterIsInstance<GridRow.Period>().map { it.n },
        )
        assertTrue("T-04 不渲染通栏（T-05 才插）", rows.none { it is GridRow.Break })
    }

    @Test
    fun `通栏行可按锚点插入 - T05 预留`() {
        val rows = gridRows(breakAfter = mapOf(4 to "午休", 8 to "晚休"))
        assertEquals("11 节 + 2 通栏 = 13 行", 13, rows.size)
        assertEquals(GridRow.Period(1), rows[0])
        assertEquals(GridRow.Period(4), rows[3])
        assertEquals("午休通栏落在第 4 节后（§3.1.5 锚点）", GridRow.Break(4, "午休"), rows[4])
        assertEquals(GridRow.Period(5), rows[5])
        assertEquals(GridRow.Period(8), rows[8])
        assertEquals("晚休通栏落在第 8 节后", GridRow.Break(8, "晚休"), rows[9])
        assertEquals(GridRow.Period(9), rows[10])
        assertEquals(GridRow.Period(11), rows[12])
    }

    @Test
    fun `行高下限随字体缩放抬高以容下时间列三行 - FontScale`() {
        // 字阶钉：时间列内容 sp 常量须与 ScheduleSyncTypography 逐行一致（防常量与字阶漂移）
        assertEquals(
            "时间列三行 sp 常量须 = labelLarge 行高 + 2×labelSmall 行高",
            ScheduleSyncTypography.labelLarge.lineHeight.value +
                2f * ScheduleSyncTypography.labelSmall.lineHeight.value,
            TimeColumnContentSp,
            0.01f,
        )
        assertEquals("fontScale=1 下限仍是 52dp（不回退既有触控/可读下限）", GridCellMinHeight, gridMinCellHeight(1f))
        for (fs in listOf(1f, 1.5f, 2f)) {
            val content = timeColumnContentHeight(fs)
            val floor = gridMinCellHeight(fs)
            assertTrue(
                "fontScale=$fs 行高下限 $floor 须 ≥ 时间列三行内容高 $content（评审 Important #2）",
                floor >= content,
            )
            val h = gridHeights(
                available = 300.dp,
                periods = Periods.MAX_PERIOD,
                breakCount = 0,
                breakHeight = GridBreakHeight,
                gap = GridRowGap,
                minHeight = floor,
            )
            assertTrue(
                "fontScale=$fs 矮屏触底行高 ${h.cell} 须 ≥ 内容高 $content（否则时间列压邻行/串行）",
                h.cell >= content,
            )
        }
        assertTrue("fontScale=1.5 内容高须 = 78dp（52sp×1.5）", timeColumnContentHeight(1.5f) == 78.dp)
    }

    // ---------- A-07 课块文字色 ----------

    @Test
    fun `课块文字色在8色板全部达标且不回退白字`() {
        SchedulesyncDefaults.CoursePalette.forEachIndexed { i, bg ->
            val fg = courseBlockTextColor(bg)
            val ratio = contrastRatio(fg, bg)
            assertTrue("色 $i $bg 上文字对比 $ratio 须 ≥4.5:1（A-07）", ratio >= 4.5)
            assertNotEquals(
                "A-07：白字在 8 色板 8/8 不达标，消费点不得回退白字（色 $i $bg）",
                Color.White,
                fg,
            )
        }
    }

    // ---------- A-18 今日列头底色 ----------

    @Test
    fun `今日列头底色上主题A达到文字对比度 - 两主题`() {
        for (dark in listOf(false, true)) {
            val t = if (dark) DesignTokens.Dark else DesignTokens.Light
            val primary = scheduleSyncColorScheme(
                SchedulesyncDefaults.PairColorA,
                SchedulesyncDefaults.PairColorB,
                dark,
            ).primary
            val ratio = contrastRatio(primary, t.bgCell)
            assertTrue(
                "暗=$dark：今日列头 themeA on bgCell 对比 $ratio 须 ≥4.5:1（A-18 第二线索的底色）",
                ratio >= 4.5,
            )
            // 非今日列头：textSecondary on bgCell 也须达标（列头底是 bgPage，取保守档一并钉住）
            val sec = contrastRatio(t.textSecondary, t.bgCell)
            assertTrue("暗=$dark：textSecondary on bgCell $sec 须 ≥4.5:1", sec >= 4.5)
        }
    }
}
