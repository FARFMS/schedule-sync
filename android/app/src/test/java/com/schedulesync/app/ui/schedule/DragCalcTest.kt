package com.schedulesync.app.ui.schedule

import com.schedulesync.app.data.Periods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DragCalcTest {
    @Test fun `tap without drag defaults to two periods`() {
        assertEquals(1 to 2, DragCalc.rangeFrom(1, 0))
        assertEquals(10 to 11, DragCalc.rangeFrom(10, 0))   // 末节起点钳到 MAX
    }
    @Test fun `drag down extends end`() {
        assertEquals(1 to 4, DragCalc.rangeFrom(1, 3))
        assertEquals(3 to 6, DragCalc.rangeFrom(3, 3))
    }
    @Test fun `drag up creates range anchored at drag start cell`() {
        // 从第 6 节起向上拖 3 节 = 覆盖 3..6（起点为低节）
        assertEquals(3 to 6, DragCalc.rangeFrom(6, -3))
    }
    @Test fun `overdrag clamps to 1 and MAX_PERIOD`() {
        assertEquals(1 to Periods.MAX_PERIOD, DragCalc.rangeFrom(1, 99))
        assertEquals(1 to Periods.MAX_PERIOD, DragCalc.rangeFrom(11, -99))
        assertTrue(DragCalc.rangeFrom(5, -99).first >= 1)
    }
    @Test fun `px delta converts to periods with rounding`() {
        assertEquals(2, DragCalc.periodDeltaFromPx(100f, 50f))    // 2 格
        assertEquals(1, DragCalc.periodDeltaFromPx(74f, 50f))     // 1.48 → 1
        assertEquals(-2, DragCalc.periodDeltaFromPx(-100f, 50f))
    }
}
