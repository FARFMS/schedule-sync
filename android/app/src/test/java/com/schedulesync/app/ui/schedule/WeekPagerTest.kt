package com.schedulesync.app.ui.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-06 档 A 翻页的纯函数证据（JVM 快套件，无 Robolectric）：
 *
 * - [axisDecision]：三手势轴向仲裁——水平 |dx|>|dy| 且过 2dp 才消费水平，否则让给纵滚（§3.1.8）；
 * - [pageRelease]：松手越阈判定（位移 > 屏宽 25% **或** 速度 > 800dp/s【判断】）+ 方向迟滞 + 边界谓词；
 * - [edgeResistance] / [dampedOffset]：M9 递增阻尼（渐近饱和、永不停死）与整页跟手区的 1:1；
 * - [FlingVelocity]：释放速度取样（尾窗 100ms，供越阈判据与 M6 spring 初速）。
 */
class WeekPagerTest {

    // ---------- 轴向决策（约束 #4：|dx|>|dy| 且过 2dp 才消费水平） ----------

    @Test fun `axis - horizontal wins only when dx dominates past threshold`() {
        // thresholdPx=2：过阈且 |dx|>|dy| → 横滑（含负方向：向右拖）
        assertEquals(SwipeAxis.HORIZONTAL, axisDecision(6f, 1f, 2f))
        assertEquals(SwipeAxis.HORIZONTAL, axisDecision(-6f, 1f, 2f))
        assertEquals(SwipeAxis.HORIZONTAL, axisDecision(6f, 5f, 2f))
    }

    @Test fun `axis - undecided while both axes under threshold`() {
        assertEquals(SwipeAxis.UNDECIDED, axisDecision(0f, 0f, 2f))
        assertEquals(SwipeAxis.UNDECIDED, axisDecision(1.5f, 1.9f, 2f))
        // 严格 >：恰好等于阈值不算过阈（简报「>2dp」字面）
        assertEquals(SwipeAxis.UNDECIDED, axisDecision(2f, 0f, 2f))
    }

    @Test fun `axis - vertical takes over on dy dominance or tie`() {
        assertEquals(SwipeAxis.VERTICAL, axisDecision(1.5f, 3f, 2f))
        // |dx|>|dy| 是严格大于——平手让给纵滚（约束 #4「否则让给纵向滚动」）
        assertEquals(SwipeAxis.VERTICAL, axisDecision(5f, 5f, 2f))
        assertEquals(SwipeAxis.VERTICAL, axisDecision(3f, 5f, 2f))
        // dy 过阈但 dx 领先 → 横滑（水平优先只看 |dx|>|dy| 且过阈）
        assertEquals(SwipeAxis.HORIZONTAL, axisDecision(5f, 4.5f, 2f))
    }

    // ---------- 松手越阈判定（约束 #1：25% 屏宽 或 800dp/s） ----------

    // 测试口径：width=1000px、density=2（→ 25% = 250px；800dp/s = 1600px/s；迟滞 10dp = 20px）
    private fun release(
        offsetPx: Float,
        velocityPxPerS: Float = 0f,
        canEarlier: Boolean = true,
        canLater: Boolean = true,
        widthPx: Float = 1000f,
        density: Float = 2f,
    ): PageRelease = pageRelease(offsetPx, velocityPxPerS, widthPx, density, canEarlier, canLater)

    @Test fun `commit - displacement past quarter width flips week`() {
        assertEquals(PageRelease(direction = -1, atEdge = false), release(300f))   // 向右拖 → 上一周
        assertEquals(PageRelease(direction = 1, atEdge = false), release(-300f))   // 向左拖 → 下一周
        // 阈值内：不切（回弹）
        assertEquals(PageRelease(0, false), release(240f))
        assertEquals(PageRelease(0, false), release(-240f))
    }

    @Test fun `commit - fast release crosses even with tiny displacement`() {
        // 位移 10px（远低于 25%），但 2000px/s ÷ density 2 = 1000dp/s > 800dp/s → 越阈；
        // 位移未过迟滞(20px) → 方向取速度方向（向左甩 → 下一周）
        assertEquals(PageRelease(1, false), release(10f, velocityPxPerS = -2000f))
        assertEquals(PageRelease(-1, false), release(-10f, velocityPxPerS = 2000f))
        // 速度未越阈且位移未越阈 → 不切
        assertEquals(PageRelease(0, false), release(10f, velocityPxPerS = 800f))
        assertEquals(PageRelease(0, false), release(0f, velocityPxPerS = 1599f))
    }

    @Test fun `commit - direction follows displacement beyond hysteresis`() {
        // 位移过迟滞 → 方向以位移为准，速度只作越阈判据（哪怕速度反向）
        assertEquals(PageRelease(-1, false), release(300f, velocityPxPerS = -3000f))
        assertEquals(PageRelease(1, false), release(-300f, velocityPxPerS = 3000f))
        // 位移为 0 的纯甩动 → 方向取速度
        assertEquals(PageRelease(-1, false), release(0f, velocityPxPerS = 2000f))
    }

    @Test fun `commit - first week boundary refuses earlier page and flags edge`() {
        // 已在第一周：向右（更早）拖不切周、置 atEdge → 落点走 M9 边界归位（约束 #2）
        assertEquals(PageRelease(0, true), release(300f, canEarlier = false))
        // 速度越阈但方向被边界挡住 → 仍 atEdge（不许绕过边界切周）
        assertEquals(PageRelease(0, true), release(300f, velocityPxPerS = -3000f, canEarlier = false))
        // 反方向（向左=下一周）不受第一周边界影响
        assertEquals(PageRelease(1, false), release(-300f, canEarlier = false))
    }

    @Test fun `commit - later boundary refuses later page and flags edge`() {
        // 数据无学期末，谓词仍单点可关（预留 termEnd 接入位）
        assertEquals(PageRelease(0, true), release(-300f, canLater = false))
        assertEquals(PageRelease(-1, false), release(300f, canLater = false))
    }

    // ---------- M9 递增阻尼 ----------

    @Test fun `edge resistance grows sublinearly and saturates below commit threshold`() {
        val w = 1000f          // limit = 0.2W = 200
        assertEquals(0f, edgeResistance(0f, w), 0f)
        assertEquals(0f, edgeResistance(-100f, w) + edgeResistance(100f, w), 1e-4f)  // 奇函数（保号）
        val small = edgeResistance(100f, w)    // 200*100/300 ≈ 66.67
        val big = edgeResistance(500f, w)      // 200*500/700 ≈ 142.86
        assertTrue("阻尼后仍随位移递增", big > small)
        assertTrue("递增是次线性的（阻力随位移变大）", big / 500f < small / 100f)
        // 渐近上限 = 20% 屏宽，恒低于 25% 越阈线 → 边界拖拽不可能「看起来越了阈」
        val saturates = edgeResistance(1_000_000f, w)
        assertTrue("渐近上限应 < 0.2W+ε", saturates < 200f + 1e-3f)
        assertTrue("且恒低于 25% 越阈线", saturates < 1000f * 0.25f)
        assertTrue("负方向对称", edgeResistance(-500f, w) == -big)
    }

    @Test fun `damped offset - one to one in free region and beyond one page`() {
        val w = 1000f
        // 自由区严格 1:1（约束 #1：跟手阶段无动画）
        assertEquals(500f, dampedOffset(500f, w, canPageEarlier = true, canPageLater = true), 0f)
        assertEquals(-500f, dampedOffset(-500f, w, true, true), 0f)
        // 越过整页（拖过头）：从整页边界起渐近阻尼，不硬停（M9）
        val over = dampedOffset(1300f, w, true, true)
        assertTrue("超一整页仍可越过 W", over > w)
        assertTrue("但被渐近阻尼压住", over < w + 0.2f * w + 1e-3f)
        assertTrue("方向保持", dampedOffset(-1300f, w, true, true) < -w)
    }

    @Test fun `damped offset - blocked bound damps from the first pixel`() {
        val w = 1000f
        val blocked = dampedOffset(500f, w, canPageEarlier = false, canPageLater = true)
        assertEquals(edgeResistance(500f, w), blocked, 0f)
        assertTrue("边界拖拽永达不到 25% 越阈线", blocked < w * 0.25f)
        val blockedBack = dampedOffset(-500f, w, true, false)
        assertTrue("反向边界同样阻尼且保号", blockedBack == -blocked)
        assertEquals(0f, dampedOffset(0f, w, false, false), 0f)
    }

    // ---------- 释放速度取样（尾窗 100ms） ----------

    @Test fun `fling velocity - trailing window ignores stale motion`() {
        val v = FlingVelocity()
        v.add(0L, 0f)
        v.add(500L, 100f)
        v.add(510L, 110f)
        // 窗内只剩最近 100ms 的样本：(110-100)/(510-500)ms = 1000px/s
        assertEquals(1000f, v.velocityX(), 1f)
    }

    @Test fun `fling velocity - steady motion and degenerate samples`() {
        val v = FlingVelocity()
        v.add(0L, 0f); v.add(10L, 10f); v.add(20L, 20f)
        assertEquals(1000f, v.velocityX(), 1f)     // 20px / 20ms

        val single = FlingVelocity()
        single.add(0L, 5f)
        assertEquals("单样本无速度", 0f, single.velocityX(), 0f)

        // 手指停住后松手：up 事件同位置、晚 40ms → 位移 10px / 50ms = 200px/s（比移动中的 1000 摊平）
        val stopped = FlingVelocity()
        stopped.add(0L, 0f); stopped.add(10L, 10f); stopped.add(50L, 10f)
        assertEquals(200f, stopped.velocityX(), 1f)
    }

    // ---------- 条 3：松手即提交的位移补偿（dampedOffset 的精确反函数） ----------

    /** 断言 `dampedOffsetForTarget(t, …)` 解出的 raw 经 [dampedOffset] 正算后仍等于 t（像素等价）。 */
    private fun assertRoundTrip(target: Float, canEarlier: Boolean, canLater: Boolean, w: Float = 1000f) {
        val raw = dampedOffsetForTarget(target, w, canEarlier, canLater)
        assertEquals(
            "补偿值 $raw 正算后须还原显示位移 $target（提交当帧不得跳）",
            target,
            dampedOffset(raw, w, canEarlier, canLater),
            0.05f,
        )
    }

    @Test fun `compensation - free region round trips to the same displayed offset`() {
        val w = 1000f
        for (t in listOf(-999f, -400f, -1f, 1f, 400f, 999f, -w * 0.5f, w * 0.5f)) {
            assertRoundTrip(t, canEarlier = true, canLater = true, w = w)
        }
        // 纯甩动翻周：显示位移可略越页宽（阻尼前的自由区内仍须恒等）
        assertRoundTrip(w + 9f, canEarlier = true, canLater = true, w = w)
        assertRoundTrip(-(w + 9f), canEarlier = true, canLater = true, w = w)
    }

    @Test fun `compensation - over a page target inverts the m9 damping exactly`() {
        val w = 1000f
        for (t in listOf(1100f, 1150f, 1199f, -1100f, -1150f, -1199f)) {
            val raw = dampedOffsetForTarget(t, w, true, true)
            assertTrue("越界段的 raw 须落在页宽之外（实际 $raw）", kotlin.math.abs(raw) > w)
            assertRoundTrip(t, canEarlier = true, canLater = true, w = w)
        }
    }

    @Test fun `compensation - blocked direction solves inside the resistance range`() {
        val w = 1000f
        // 受阻方向（第一周不能更早翻）：target 落在 resist 值域 [0, 0.2W) 内必须可解
        assertRoundTrip(150f, canEarlier = false, canLater = true, w = w)
        assertRoundTrip(-150f, canEarlier = true, canLater = false, w = w)
        assertTrue(
            "受阻方向解出的 raw 须指向被挡那侧（正目标解出正值）",
            dampedOffsetForTarget(150f, w, false, true) > 0f,
        )
        // 退化输入：0 位移与 0 页宽都不得产出 NaN/Infinity
        assertEquals(0f, dampedOffsetForTarget(0f, w, true, true), 0f)
        assertEquals(0f, dampedOffsetForTarget(150f, 0f, true, true), 0f)
        assertTrue(dampedOffsetForTarget(150f, w, true, true).isFinite())
    }
}
