package com.schedulesync.app.ui

import com.schedulesync.app.data.CourseEntity
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 「最近更新于」= 课程行 lastModified 最大值（她最后一次改动，服务器 ISO，抗时钟漂移 spec 5.2）。 */
fun lastUpdatedLabel(courses: List<CourseEntity>, clock: Clock): String {
    val max = courses.maxOfOrNull { it.lastModified } ?: return "暂无课程"
    val zone: ZoneId = clock.zone
    val dt = Instant.parse(max).atZone(zone)
    val today = java.time.LocalDate.now(clock)
    return if (dt.toLocalDate() == today)
        "最近更新于 " + dt.format(DateTimeFormatter.ofPattern("HH:mm"))
    else
        "最近更新于 " + dt.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}
