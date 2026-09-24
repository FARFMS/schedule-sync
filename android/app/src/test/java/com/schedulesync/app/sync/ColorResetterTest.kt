package com.schedulesync.app.sync

import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.network.CourseReq
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorResetterTest {
    private fun c(id: Long, day: Int, ps: Int, pe: Int, color: Int, locked: Boolean) =
        CourseEntity(id, "课$id", null, null, null, day, ps, pe, "every", null, null,
            color, locked, "2026-2", "manual", "2026-09-23T04:05:06Z")

    @Test fun `reset unlocks all and produces neighbor-distinct colors`() {
        // 三门相邻课（day3: 1-2, 3-4 连排 + 昨天同节）先全锁成同色 5——重置必须解开且相邻异色
        val courses = listOf(
            c(1, 3, 1, 2, 5, locked = true),
            c(2, 3, 3, 4, 5, locked = true),
            c(3, 2, 1, 2, 5, locked = true),
        )
        val patched = mutableListOf<Pair<Long, CourseReq>>()
        // [C3 收敛] Produces 的 resetAll 为 suspend、fence 测试体为普通 JUnit 直调——两者不可同时逐字；
        // 按 P20 先例（Task 4 DAO 同款）测试体包 runBlocking，断言/用例名零动。
        val n = runBlocking { ColorResetter.resetAll(courses) { id, req -> patched += id to req } }
        assertEquals(3, n)
        assertTrue(patched.all { !it.second.colorLocked && it.second.colorIndex != null })
        // 相邻的 1、3 号（昨天同节）必须异色；1、2 号（上下节）必须异色
        val byId = patched.associate { it.first to it.second.colorIndex!! }
        assertTrue(byId[1] != byId[2])
        assertTrue(byId[1] != byId[3])
    }
}
