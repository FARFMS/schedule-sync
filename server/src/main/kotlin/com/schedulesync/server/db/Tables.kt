package com.schedulesync.server.db

import com.schedulesync.server.config.AppConfig
import org.jetbrains.exposed.dao.id.LongIdTable
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.transactions.transaction

object Users : LongIdTable("users") {
    val username = varchar("username", 64).uniqueIndex()
    val passwordHash = varchar("password_hash", 100)
    val nickname = varchar("nickname", 64)
    val themeColor = varchar("theme_color", 20).nullable()
    val anniversaryDate = varchar("anniversary_date", 10).nullable()   // ISO yyyy-MM-dd
    val anniversaryLabel = varchar("anniversary_label", 64).nullable()
}

object Pairs : LongIdTable("pairs") {
    val inviteCode = varchar("invite_code", 12).uniqueIndex()
    val status = varchar("status", 8)          // open | joined
    val userA = reference("user_a", Users)
    val userB = reference("user_b", Users).nullable()
    val createdAt = varchar("created_at", 30)
}

object Courses : LongIdTable("courses") {
    val pairId = reference("pair_id", Pairs).index()   // R31: 课表查询按 pair_id 过滤，建索引
    val name = varchar("name", 120)
    val teacher = varchar("teacher", 64).nullable()
    val location = varchar("location", 64).nullable()
    val note = text("note").nullable()
    val dayOfWeek = integer("day_of_week")             // 1..7
    val periodStart = integer("period_start")
    val periodEnd = integer("period_end")
    val weekKind = varchar("week_kind", 8)             // every|odd|even|range
    val weekStart = integer("week_start").nullable()
    val weekEnd = integer("week_end").nullable()
    val colorIndex = integer("color_index")
    val colorLocked = bool("color_locked").default(false)
    val term = varchar("term", 24)
    val sourceKind = varchar("source", 8)          // jwxt | manual（Kotlin 属性改名避开 ColumnSet.source；列名仍为 source）
    val lastModified = varchar("last_modified", 30)
}

object SyncMeta : Table("sync_meta") {
    val pairId = reference("pair_id", Pairs).uniqueIndex()
    val version = long("schedule_version").default(1L)
}

fun initDatabase(cfg: AppConfig): Database {
    val driver = if (cfg.jdbcUrl.startsWith("jdbc:h2")) "org.h2.Driver" else "org.postgresql.Driver"
    val db = Database.connect(cfg.jdbcUrl, driver = driver, user = System.getenv("JDBC_USER") ?: "sa",
        password = System.getenv("JDBC_PASSWORD") ?: "")
    transaction(db) { SchemaUtils.create(Users, Pairs, Courses, SyncMeta) }
    return db
}
