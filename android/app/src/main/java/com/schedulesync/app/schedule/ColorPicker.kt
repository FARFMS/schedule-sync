package com.schedulesync.app.schedule

import com.schedulesync.app.data.CourseEntity

/** 与服务器 com.schedulesync.server.schedule.ColorPicker 逐字同构（byte-exact 共享向量为契约）。 */
data class Neighbor(val day: Int, val ps: Int, val pe: Int, val colorIndex: Int)

fun CourseEntity.toNeighbor() = Neighbor(dayOfWeek, periodStart, periodEnd, colorIndex)

object ColorPicker {
    const val PALETTE_SIZE = 8

    fun pick(neighbors: List<Neighbor>, day: Int, ps: Int, pe: Int, lockedColor: Int? = null): Int {
        lockedColor?.let { return it.rem(PALETTE_SIZE) }
        val forbidden = neighbors.filter { isAdjacent(it, day, ps, pe) }
            .map { it.colorIndex.rem(PALETTE_SIZE) }.toSet()
        return (0 until PALETTE_SIZE).firstOrNull { it !in forbidden } ?: 0
    }

    private fun isAdjacent(n: Neighbor, day: Int, ps: Int, pe: Int): Boolean {
        if (n.day == day) return n.pe >= ps - 1 && n.ps <= pe + 1
        if (n.day == wrap(day - 1) || n.day == wrap(day + 1))
            return n.pe >= ps && n.ps <= pe
        return false
    }

    private fun wrap(d: Int) = if (d < 1) 7 else if (d > 7) 1 else d
}
