package com.schedulesync.app.data

import java.time.LocalTime

/** 节次→钟点显示层映射（spec 5.2：存节次不存钟点）。数值=青农常见作息，待确认微调只改这里。 */
object Periods {
    const val MAX_PERIOD = 11

    private val TIMES = listOf(
        LocalTime.of(8, 0) to LocalTime.of(8, 45),    // 1
        LocalTime.of(8, 55) to LocalTime.of(9, 40),   // 2
        LocalTime.of(10, 0) to LocalTime.of(10, 45),  // 3
        LocalTime.of(10, 55) to LocalTime.of(11, 40), // 4
        LocalTime.of(14, 0) to LocalTime.of(14, 45),  // 5
        LocalTime.of(14, 55) to LocalTime.of(15, 40), // 6
        LocalTime.of(16, 0) to LocalTime.of(16, 45),  // 7
        LocalTime.of(16, 55) to LocalTime.of(17, 40), // 8
        LocalTime.of(19, 0) to LocalTime.of(19, 45),  // 9
        LocalTime.of(19, 55) to LocalTime.of(20, 40), // 10
        LocalTime.of(20, 50) to LocalTime.of(21, 35), // 11
    )

    fun timeOf(n: Int): Pair<LocalTime, LocalTime> =
        TIMES.getOrElse(n - 1) { error("period out of range: $n") }

    /** 今日空闲页 5 节次段（spec 5.3 页面②：上午第一节/上午第二节/下午第一节/晚课…中性用词）。 */
    data class Segment(val title: String, val from: Int, val to: Int)
    val Segments: List<Segment> = listOf(
        Segment("上午第一节", 1, 2),
        Segment("上午第二节", 3, 4),
        Segment("下午第一节", 5, 6),
        Segment("下午第二节", 7, 8),
        Segment("晚课", 9, 11),
    )
}
