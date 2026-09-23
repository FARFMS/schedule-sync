package com.schedulesync.server.schedule

import com.schedulesync.server.common.*
import com.schedulesync.server.db.*
import com.schedulesync.server.pair.PairService
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.*
// 0.57: eq 是 builder 成员扩展，显式 import 后 deleteWhere（op: T.(ISqlExpressionBuilder)->Op）lambda 内可解析（官方 DeleteTests 同款）
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.transactions.transaction
import java.time.Instant

class CourseNotFound : Exception("course not found")

@Serializable data class CourseReq(
    val name: String, val teacher: String? = null, val location: String? = null,
    val note: String? = null, val dayOfWeek: Int, val periodStart: Int, val periodEnd: Int,
    val weekKind: String = "every", val weekStart: Int? = null, val weekEnd: Int? = null,
    val term: String, val colorIndex: Int? = null, val colorLocked: Boolean = false,
    val source: String = "manual")

@Serializable data class CourseDto(
    val id: Long, val name: String, val teacher: String?, val location: String?, val note: String?,
    val dayOfWeek: Int, val periodStart: Int, val periodEnd: Int,
    val weekKind: String, val weekStart: Int?, val weekEnd: Int?,
    val colorIndex: Int, val colorLocked: Boolean, val term: String, val source: String,
    val lastModified: String)

@Serializable data class ScheduleRes(val scheduleVersion: Long, val courses: List<CourseDto>)

private val KINDS = setOf("every", "odd", "even", "range")
private val SOURCES = setOf("manual", "jwxt")
private fun validate(r: CourseReq) {
    if (r.name.isBlank() || r.name.length > 120) throw BadRequest("课名须为 1-120 字")
    if (r.dayOfWeek !in 1..7) throw BadRequest("dayOfWeek 须为 1-7")
    if (r.periodStart !in 1..30 || r.periodEnd !in 1..30 || r.periodEnd < r.periodStart)
        throw BadRequest("节次范围非法")
    if (r.weekKind !in KINDS) throw BadRequest("weekKind 非法")
    if (r.weekKind == "range" && (r.weekStart == null || r.weekEnd == null ||
            r.weekEnd!! < r.weekStart!!)) throw BadRequest("range 需合法的 weekStart/weekEnd")
    if (r.term.isBlank()) throw BadRequest("term 必填")
    r.colorIndex?.let { if (it !in 0 until ColorPicker.PALETTE_SIZE) throw BadRequest("colorIndex 须在 0-7") } // R35: 负值经 rem 保号可入库
    // 终审③：长度/枚举与列宽对齐（varchar 超长在 PG 会 500/截断，行为依方言而异；统一 400）
    if (r.teacher != null && r.teacher.length > 64) throw BadRequest("teacher 须不超过 64 字")
    if (r.location != null && r.location.length > 64) throw BadRequest("location 须不超过 64 字")
    if (r.term.length > 24) throw BadRequest("term 须不超过 24 字")
    if (r.source !in SOURCES) throw BadRequest("source 须为 manual|jwxt") // 计划3「重导只替换 jwxt 来源」的前提
}
private fun ResultRow.toDto() = CourseDto(
    id = this[Courses.id].value, name = this[Courses.name], teacher = this[Courses.teacher],
    location = this[Courses.location], note = this[Courses.note],
    dayOfWeek = this[Courses.dayOfWeek], periodStart = this[Courses.periodStart],
    periodEnd = this[Courses.periodEnd], weekKind = this[Courses.weekKind],
    weekStart = this[Courses.weekStart], weekEnd = this[Courses.weekEnd],
    colorIndex = this[Courses.colorIndex], colorLocked = this[Courses.colorLocked],
    term = this[Courses.term], source = this[Courses.sourceKind],
    lastModified = this[Courses.lastModified])

object ScheduleService {
    private fun neighborsOf(pid: Long, term: String, excludeId: Long? = null): List<Neighbor> =
        Courses.selectAll().where { (Courses.pairId eq pid) and (Courses.term eq term) }
            .filter { excludeId == null || it[Courses.id].value != excludeId }
            .map {
            Neighbor(it[Courses.dayOfWeek], it[Courses.periodStart], it[Courses.periodEnd], it[Courses.colorIndex])
        }
    private fun bump(pid: Long) =
        // R24修正：简报 `it[version] = it[version] + 1` 中 UpdateBuilder 无 get（update body 读不到当前行值）；
        // 改用官方 SQL 端表达式 update(col){col+1} → SET schedule_version=schedule_version+1（同事务原子递增，语义等价）
        SyncMeta.update({ SyncMeta.pairId eq pid }) {
            it.update(SyncMeta.version) { SyncMeta.version + 1L }
        }
    private fun versionOf(pid: Long): Long =
        SyncMeta.selectAll().where { SyncMeta.pairId eq pid }.single()[SyncMeta.version]

    fun pull(uid: Long, term: String?): ScheduleRes = transaction {
        val pid = PairService.requirePair(uid)
        val q = Courses.selectAll().where { Courses.pairId eq pid }
            .let { if (term != null) it.andWhere { Courses.term eq term } else it }
        ScheduleRes(versionOf(pid), q.orderBy(Courses.id).map { it.toDto() })
    }

    fun create(uid: Long, req: CourseReq): CourseDto = transaction {
        val pid = PairService.requirePair(uid)
        validate(req)
        val color = ColorPicker.pick(
            neighborsOf(pid, req.term), req.dayOfWeek, req.periodStart, req.periodEnd,
            req.colorIndex) // 显式自定义色直接采用（pick 原样返回并 rem 调色板）；null 走算法
        val now = Instant.now().toString()
        val id = Courses.insertAndGetId {
            it[pairId] = pid; it[name] = req.name; it[teacher] = req.teacher
            it[location] = req.location; it[note] = req.note
            it[dayOfWeek] = req.dayOfWeek; it[periodStart] = req.periodStart; it[periodEnd] = req.periodEnd
            it[weekKind] = req.weekKind; it[weekStart] = req.weekStart; it[weekEnd] = req.weekEnd
            it[colorIndex] = color; it[colorLocked] = req.colorLocked
            it[term] = req.term; it[sourceKind] = req.source; it[lastModified] = now
        }.value
        bump(pid)
        Courses.selectAll().where { Courses.id eq id }.single().toDto()
    }

    fun update(uid: Long, id: Long, req: CourseReq): CourseDto = transaction {
        val pid = PairService.requirePair(uid)
        validate(req)
        val row = Courses.selectAll().where { (Courses.id eq id) and (Courses.pairId eq pid) }.singleOrNull()
            ?: throw CourseNotFound()
        val moved = row[Courses.dayOfWeek] != req.dayOfWeek || row[Courses.periodStart] != req.periodStart ||
            row[Courses.periodEnd] != req.periodEnd || row[Courses.term] != req.term
        val locked = row[Courses.colorLocked]
        val color = when {
            req.colorIndex != null -> req.colorIndex!!.rem(ColorPicker.PALETTE_SIZE) // 显式自定义色优先
            locked -> row[Courses.colorIndex]                          // 锁定保持原色
            moved -> ColorPicker.pick(neighborsOf(pid, req.term, excludeId = id),
                req.dayOfWeek, req.periodStart, req.periodEnd)          // 移动且未锁 → 重染（排除自身旧位）
            else -> row[Courses.colorIndex]
        }
        Courses.update({ Courses.id eq id }) {
            it[name] = req.name; it[teacher] = req.teacher; it[location] = req.location
            it[note] = req.note; it[dayOfWeek] = req.dayOfWeek
            it[periodStart] = req.periodStart; it[periodEnd] = req.periodEnd
            it[weekKind] = req.weekKind; it[weekStart] = req.weekStart; it[weekEnd] = req.weekEnd
            it[colorIndex] = color; it[colorLocked] = req.colorLocked
            it[term] = req.term; it[lastModified] = Instant.now().toString()
        }
        bump(pid)
        Courses.selectAll().where { Courses.id eq id }.single().toDto()
    }

    fun delete(uid: Long, id: Long) = transaction {
        val pid = PairService.requirePair(uid)
        val existed = Courses.deleteWhere { (Courses.id eq id) and (Courses.pairId eq pid) }
        if (existed == 0) throw CourseNotFound()
        bump(pid)
    }
}
