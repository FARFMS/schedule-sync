package com.schedulesync.app.ui.free

import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.data.WeekRules

/** 空闲页文案唯一来源（spec 5.3/P1：中性，只标「空闲」——禁任何归属词）。 */
object FreeText {
    const val FREE = "空闲"
    const val BUSY = "有课"
    fun summary(freeCount: Int) = "今天空闲 $freeCount 段"
    fun detail(hasCourse: Boolean) = if (hasCourse) BUSY else FREE
}

/** 段内「本周可见」的课（week_rule 先判定，spec 5.4）——段状态与行内课名列表共用同一判定。 */
fun coursesIn(
    seg: Periods.Segment,
    todayCourses: List<CourseEntity>,
    teachingWeek: Int,
    dow: Int,
): List<CourseEntity> = todayCourses.filter { c ->
    c.dayOfWeek == dow &&
        WeekRules.includes(c.weekKind, c.weekStart, c.weekEnd, teachingWeek) &&
        (c.periodStart..c.periodEnd).any { it in seg.from..seg.to }
}

/** 段状态：段内任一节存在「本周可见」的课 → 有课（week_rule 先判定，spec 5.4）。 */
fun segmentStatus(
    segments: List<Periods.Segment>,
    todayCourses: List<CourseEntity>,
    teachingWeek: Int,
    dow: Int,
): List<Pair<Periods.Segment, Boolean>> =
    segments.map { seg -> seg to coursesIn(seg, todayCourses, teachingWeek, dow).isNotEmpty() }
