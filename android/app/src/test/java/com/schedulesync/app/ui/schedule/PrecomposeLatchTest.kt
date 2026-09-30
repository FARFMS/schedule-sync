package com.schedulesync.app.ui.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/**
 * 条 3 U4 预组合闩（[PrecomposeLatch]）的纯函数证据（JVM 快套件，无 Robolectric）：
 *
 * - **越过预触发点才提前组合**：显示位移 |shown| ≥ 屏宽 [PagePrecomposeWidthFraction]
 *   才产出「即将翻入的远页」周；阈值下方恒 null（不白付组合成本）；
 * - **触发后保持**：同一次越过期间每帧重算都返回同一目标（值稳定 → 组合侧不反复失效）；
 * - **回落重武装**：跌回阈值下方清空已触发目标，允许新手势重新触发（含反向）；
 * - **创建即在阈值上方不得触发**（松手当帧保护）：提交后新实例（rawPx 已补偿到阈值上方）
 *   必须先观察到一次「阈值下方」才允许触发——否则预组合会精确落回松手当帧（本任务要消灭的场景）；
 * - **被边界挡住的方向**（第一周不可更早翻 → 目标为 null）不产出周、且武装消耗后可恢复；
 * - **退化输入**（页宽 ≤ 0）恒 null。
 */
class PrecomposeLatchTest {

    // 测试口径：width=1000px、预触发点 = 12.5% = 125px（= 提交阈值 25% 的一半）
    private val w = 1000f
    /** 更早方向远页（提交后展示周 −2）。 */
    private val earlierFar = LocalDate.of(2026, 9, 21)
    /** 更晚方向远页（提交后展示周 +2）。 */
    private val laterFar = LocalDate.of(2026, 10, 12)

    private fun latch(): PrecomposeLatch = PrecomposeLatch()

    // ---------- 阈值判据（12.5% 屏宽，严格 < 不触发、≥ 触发） ----------

    @Test
    fun `sub pretrigger displacement never fires`() {
        val l = latch()
        assertNull("静止（0 位移）不触发", l.evaluate(0f, w, earlierFar, laterFar))
        assertNull("12.4% < 12.5% 不触发", l.evaluate(w * 0.124f, w, earlierFar, laterFar))
        assertNull("反向 12.4% 同样不触发", l.evaluate(-w * 0.124f, w, earlierFar, laterFar))
        assertNull("反复抖动在阈值下方不触发", l.evaluate(-w * 0.124f, w, earlierFar, laterFar))
    }

    @Test
    fun `crossing the pretrigger fires the entering week and holds it while above`() {
        val l = latch()
        assertNull(l.evaluate(0f, w, earlierFar, laterFar))
        assertEquals(
            "恰在 12.5% 触发（阈值为 ≥，与 sub 钉的严格 < 对偶）",
            laterFar,
            l.evaluate(-w * PagePrecomposeWidthFraction, w, earlierFar, laterFar),
        )
        assertEquals(
            "越过后逐帧重算须返回同一目标（组合侧只失效一次）",
            laterFar,
            l.evaluate(-w * 0.2f, w, earlierFar, laterFar),
        )
        assertEquals(laterFar, l.evaluate(-w * 0.249f, w, earlierFar, laterFar))
    }

    @Test
    fun `positive displacement targets the earlier far week`() {
        val l = latch()
        l.evaluate(0f, w, earlierFar, laterFar)
        assertEquals(
            "内容右移 = 更早一页露出 → 目标为更早方向远页",
            earlierFar,
            l.evaluate(w * 0.13f, w, earlierFar, laterFar),
        )
        assertEquals(earlierFar, l.evaluate(w * 0.5f, w, earlierFar, laterFar))
    }

    // ---------- 回落清空 + 反向重触发 ----------

    @Test
    fun `dropping below the pretrigger clears the target and re-arms for the opposite direction`() {
        val l = latch()
        l.evaluate(0f, w, earlierFar, laterFar)
        assertEquals(earlierFar, l.evaluate(w * 0.2f, w, earlierFar, laterFar))
        assertNull("跌回阈值下方：已触发目标清空", l.evaluate(w * 0.05f, w, earlierFar, laterFar))
        assertNull(l.evaluate(-w * 0.05f, w, earlierFar, laterFar))
        assertEquals(
            "清空后可朝反方向重新触发",
            laterFar,
            l.evaluate(-w * 0.2f, w, earlierFar, laterFar),
        )
    }

    // ---------- 松手当帧保护：创建即在阈值上方的实例必须先见下方 ----------

    @Test
    fun `a latch created above the threshold stays quiet until it sees a dip below`() {
        val l = latch()
        assertNull(
            "创建即在阈值上方（提交补偿位移）：不得触发——否则预组合落回松手当帧",
            l.evaluate(w * 0.5f, w, earlierFar, laterFar),
        )
        assertNull("尚未观察过阈值下方：持续静默", l.evaluate(w * 0.45f, w, earlierFar, laterFar))
        assertNull("跌回阈值下方（归位中）→ 重新武装", l.evaluate(w * 0.05f, w, earlierFar, laterFar))
        assertEquals(
            "观察到阈值下方 → 重新武装后再次过阈才触发",
            earlierFar,
            l.evaluate(w * 0.13f, w, earlierFar, laterFar),
        )
    }

    // ---------- 边界方向被挡（目标为 null） ----------

    @Test
    fun `a blocked direction consumes the crossing but never yields a week`() {
        val l = latch()
        l.evaluate(0f, w, null, laterFar)
        assertNull("第一周向更早拖：目标被边界挡住 → null", l.evaluate(w * 0.13f, w, null, laterFar))
        assertNull("驻留在阈值上方仍是 null", l.evaluate(w * 0.2f, w, null, laterFar))
        assertNull("回落重武装", l.evaluate(w * 0.05f, w, null, laterFar))
        assertEquals(
            "被挡消耗后可恢复：反向越阈正常产出",
            laterFar,
            l.evaluate(-w * 0.13f, w, null, laterFar),
        )
    }

    // ---------- 退化输入 ----------

    @Test
    fun `degenerate width never fires`() {
        val l = latch()
        assertNull("页宽 0 不触发", l.evaluate(500f, 0f, earlierFar, laterFar))
        val l2 = latch()
        assertNull("负页宽（异常注入）不触发", l2.evaluate(0f, -1f, earlierFar, laterFar))
    }

    // ---------- 常量口径 ----------

    @Test
    fun `pretrigger constant is half of the commit threshold`() {
        assertEquals(
            "预触发点 = 提交阈值一半（简报 §3.1 建议口径）",
            PageCommitWidthFraction / 2f,
            PagePrecomposeWidthFraction,
            0f,
        )
    }
}
