package com.schedulesync.app.data

import java.time.DayOfWeek
import java.time.LocalDate

/** week_rule 判定（spec 5.2）——纯函数，无 Android 依赖。weekKind ∈ every|odd|even|range。 */
object WeekRules {
    fun includes(weekKind: String, weekStart: Int?, weekEnd: Int?, weekNumber: Int): Boolean = when (weekKind) {
        "every" -> true
        "odd" -> weekNumber > 0 && weekNumber % 2 == 1
        "even" -> weekNumber > 0 && weekNumber % 2 == 0
        "range" -> weekStart != null && weekEnd != null &&
            weekStart <= weekEnd && weekNumber in weekStart..weekEnd
        else -> false
    }
}

/** 教学周计算：起始周一为第 1 周；所有日期归到自己所在周一（周日=7 归属同周一）。 */
object TeachingWeek {
    fun mondayOf(date: LocalDate): LocalDate =
        date.with(DayOfWeek.MONDAY)

    fun weekNumberOn(today: LocalDate, termStartMonday: LocalDate): Int {
        val w = java.time.temporal.ChronoUnit.DAYS.between(
            mondayOf(termStartMonday), mondayOf(today)
        ).toInt() / 7 + 1
        return w   // 开学前为 0 或负数，消费方按 <=0 过滤
    }
}
