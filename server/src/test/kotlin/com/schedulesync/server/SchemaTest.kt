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

    // 终审②钉子：旧豁免条件 `!startsWith("jdbc:h2")` 放行了 jdbc:h2:file:/tcp:，file H2 生产会带 dev 密钥启动
    @Test fun `h2 file without jwt secret also fails fast (R15 narrowed to mem)`() {
        val noSecret = runCatching {
            AppConfig.from(mapOf("JDBC_URL" to "jdbc:h2:file:/data/sync"))
        }.exceptionOrNull()
        assertTrue(noSecret is IllegalStateException, "jdbc:h2:file: 缺 JWT_SECRET 必须拒启，实得 $noSecret")
        val blankSecret = runCatching {
            AppConfig.from(mapOf("JDBC_URL" to "jdbc:h2:file:/data/sync", "JWT_SECRET" to ""))
        }.exceptionOrNull()
        assertTrue(blankSecret is IllegalStateException, "空串 JWT_SECRET 同样拒启，实得 $blankSecret")
        // mem 形式仍豁免（测试路径不破坏），且空串被 takeIf 过滤回 dev 键而非空密钥
        val mem = AppConfig.from(mapOf("JDBC_URL" to "jdbc:h2:mem:smoke", "JWT_SECRET" to ""))
        assertEquals("dev-secret-do-not-use-in-prod", mem.jwtSecret)
        val pg = AppConfig.from(mapOf("JDBC_URL" to "jdbc:postgresql://prod/x", "JWT_SECRET" to "real-secret"))
        assertEquals("real-secret", pg.jwtSecret)
    }

    // 终审①钉子：pairs 成员列唯一约束真实生效（invite/claim 是 check-then-act，并发双行会静默失配对）
    @Test fun `duplicate pair member row violates unique index`() {
        val db = initDatabase(AppConfig.from(emptyMap()))
        transaction(db) {
            SchemaUtils.create(Users, Pairs, Courses, SyncMeta)
            fun newUser() = Users.insert {
                it[username] = "uniq_${System.nanoTime()}"; it[passwordHash] = "x"; it[nickname] = "t"
            } get Users.id
            val a = newUser(); val b = newUser(); val c = newUser()
            // 第一行：user_a=a, user_b=b —— 合法
            Pairs.insert {
                it[inviteCode] = "U${System.nanoTime() % 100_000_000_000L}"; it[status] = "open"
                it[userA] = a; it[userB] = b; it[createdAt] = "2026-09-23T00:00:00"
            }
            // 第二行：同 user_a=a（不同 user_b）—— 必须被唯一索引拒绝
            val ex = runCatching {
                Pairs.insert {
                    it[inviteCode] = "V${System.nanoTime() % 100_000_000_000L}"; it[status] = "open"
                    it[userA] = a; it[userB] = c; it[createdAt] = "2026-09-23T00:00:01"
                }
            }.exceptionOrNull()
            assertTrue(ex != null, "同 user_a 第二行必须被唯一约束拒绝")
            assertTrue(ex?.message?.contains("Unique", ignoreCase = true) == true,
                "应为唯一约束冲突，实得 ${ex?.message}")
        }
    }
}
