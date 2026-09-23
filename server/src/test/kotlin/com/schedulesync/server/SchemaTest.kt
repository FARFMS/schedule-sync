package com.schedulesync.server

import com.schedulesync.server.config.*
import com.schedulesync.server.db.*
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SchemaTest {
    @Test fun `create tables is idempotent and writable`() {
        val db = initDatabase(AppConfig.from(emptyMap()))
        transaction(db) {
            SchemaUtils.create(Users, Pairs, Courses, SyncMeta) // 第一次
            SchemaUtils.create(Users, Pairs, Courses, SyncMeta) // 幂等，不抛
            val uid = Users.insert {
                it[username] = "schema_${System.nanoTime()}"
                it[passwordHash] = "x"; it[nickname] = "t"
            } get Users.id
            val pid = Pairs.insert {
                // inviteCode ≤12 字符（本机 nanoTime 14 位会超 invite_code 上限）
                it[inviteCode] = "S${System.nanoTime() % 100_000_000_000L}"; it[status] = "open"; it[userA] = uid
                it[createdAt] = "2026-09-23T00:00:00" // created_at 非空且无默认值，简报测试漏填
            } get Pairs.id
            SyncMeta.insert { it[pairId] = pid; it[version] = 1L }
            val v = SyncMeta.selectAll().where { SyncMeta.pairId eq pid }.single()[SyncMeta.version]
            assertEquals(1L, v)
        }
    }

    @Test fun `non-h2 without jwt secret fails fast (R15)`() {
        val ex = runCatching {
            AppConfig.from(mapOf("JDBC_URL" to "jdbc:postgresql://prod:5432/sync"))
        }.exceptionOrNull()
        assertTrue(ex is IllegalStateException)
    }
}
