package com.schedulesync.server.schedule

data class Neighbor(val day: Int, val periodStart: Int, val periodEnd: Int, val colorIndex: Int)

object ColorPicker {
    const val PALETTE_SIZE = 8

    fun pick(neighbors: List<Neighbor>, day: Int, ps: Int, pe: Int, lockedColor: Int? = null): Int {
        lockedColor?.let { return it.rem(PALETTE_SIZE) }
        val forbidden = neighbors.filter { isAdjacent(it, day, ps, pe) }
            .map { it.colorIndex.rem(PALETTE_SIZE) }.toSet()
        return (0 until PALETTE_SIZE).firstOrNull { it !in forbidden } ?: 0
    }

    private fun isAdjacent(n: Neighbor, day: Int, ps: Int, pe: Int): Boolean {
        if (n.day == day) return n.periodEnd >= ps - 1 && n.periodStart <= pe + 1
        if (n.day == wrap(day - 1) || n.day == wrap(day + 1))
            return n.periodEnd >= ps && n.periodStart <= pe
        return false
    }

    private fun wrap(d: Int) = if (d < 1) 7 else if (d > 7) 1 else d
}
