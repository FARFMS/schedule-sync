package com.schedulesync.app.sync

import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.schedule.ColorPicker
import com.schedulesync.app.schedule.toNeighbor

/** 设置页「课程色重置」：全部解锁并按 day/ps 顺序重算相邻异色（spec 5.3 设计要素）。 */
object ColorResetter {
    suspend fun resetAll(
        courses: List<CourseEntity>,
        patch: suspend (id: Long, req: CourseReq) -> Unit,
    ): Int {
        val ordered = courses.sortedWith(compareBy({ it.dayOfWeek }, { it.periodStart }))
        // C2 收敛：邻居取「已重排颜色」（Interfaces 原文「已重排邻居」）——
        // 处理过的课用新色、未处理用原色；简报片段用静态原色会与其自身测试打架（相邻同色）。
        val current = ordered.associate { it.id to it.colorIndex }.toMutableMap()
        var count = 0
        for (c in ordered) {
            val neighbors = ordered.filter { it.id != c.id }
                .map { it.toNeighbor().copy(colorIndex = current.getValue(it.id)) }
            val newColor = ColorPicker.pick(neighbors, c.dayOfWeek, c.periodStart, c.periodEnd, lockedColor = null)
            patch(
                c.id,
                CourseReq(
                    name = c.name, teacher = c.teacher, location = c.location, note = c.note,
                    dayOfWeek = c.dayOfWeek, periodStart = c.periodStart, periodEnd = c.periodEnd,
                    weekKind = c.weekKind, weekStart = c.weekStart, weekEnd = c.weekEnd,
                    term = c.term, colorIndex = newColor, colorLocked = false, source = c.source,
                ),
            )
            current[c.id] = newColor
            count++
        }
        return count
    }
}
