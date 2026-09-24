package com.schedulesync.app.ui.schedule

import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.data.WeekRules
import kotlin.math.roundToInt

/** 拖拽建课（spec 5.3-3）纯函数：点击处为锚点，向下/上拖出节次跨度；点而不拖=默认 2 节。 */
object DragCalc {
    fun rangeFrom(startPeriod: Int, periodDelta: Int): Pair<Int, Int> {
        val s = startPeriod.coerceIn(1, Periods.MAX_PERIOD)
        if (periodDelta == 0) return s to minOf(s + 1, Periods.MAX_PERIOD)
        // 向下拖（delta>0）：终点 = s+delta；向上拖（delta<0）：覆盖 (s+delta)..s
        val end = (s + periodDelta).coerceIn(1, Periods.MAX_PERIOD)
        return if (end >= s) s to end else end to s
    }

    fun periodDeltaFromPx(dyPx: Float, cellHeightPx: Float): Int {
        if (cellHeightPx <= 0f) return 0
        return (dyPx / cellHeightPx).roundToInt()
    }
}

/**
 * 周视图数据纯函数（Produces 接口，Task 10/11 可消费）：
 * `WeekRules.includes` 过滤 + 按 day/ps 排序；`weekNumber <= 0` 返回空——开学前。
 */
fun visibleInWeek(courses: List<CourseEntity>, weekNumber: Int): List<CourseEntity> {
    if (weekNumber <= 0) return emptyList()
    return courses
        .filter { WeekRules.includes(it.weekKind, it.weekStart, it.weekEnd, weekNumber) }
        .sortedWith(compareBy({ it.dayOfWeek }, { it.periodStart }))
}
