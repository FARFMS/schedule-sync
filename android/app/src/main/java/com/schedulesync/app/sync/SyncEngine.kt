package com.schedulesync.app.sync

import com.schedulesync.app.auth.AuthExpiredException
import com.schedulesync.app.auth.AuthRepository
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.MetaEntity
import com.schedulesync.app.data.PendingOpEntity
import com.schedulesync.app.data.SyncDatabase
import com.schedulesync.app.data.toEntity
import com.schedulesync.app.network.ApiException
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.network.ScheduleApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.Clock
import java.time.Instant

enum class SyncResult { PULLED, UNCHANGED, UNPAIRED, OFFLINE }

// Task 11：实现 SyncOps（简报 App.kt fence `SyncCoordinator(syncEngine)` 的编译前提——
// SyncEngine 两方法签名与接口逐字吻合，仅补接线，行为零改动）
class SyncEngine(
    private val auth: AuthRepository,
    private val api: ScheduleApi,
    private val db: SyncDatabase,
    private val clock: Clock,
) : SyncOps {
    private val writeMutex = Mutex()   // create/update/delete 本地写 + replay 串行化
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** 版本号三态（Review Focus #1）：>拉取全量、==不写、<以服务器为准；离线保缓存。 */
    override suspend fun refresh(): SyncResult = writeMutex.withLock {
        val local = db.metaDao().getOnce()?.scheduleVersion ?: 0L
        val res = try {
            auth.withAuthRetry { api.get() }
        } catch (e: ApiException) {
            if (e.status == 403) return@withLock SyncResult.UNPAIRED
            if (e.status == 401) throw e                 // 认证问题交 AuthRepository（bootstrap 已处理）
            return@withLock SyncResult.OFFLINE
        } catch (_: IOException) {
            return@withLock SyncResult.OFFLINE
        } catch (e: CancellationException) {
            throw e                                     // 结构化取消透传（P24）
        } catch (e: AuthExpiredException) {
            throw e                                     // auth 信号透传（P24）
        } catch (_: Exception) {
            // P24 兜底：2xx 但 body 非 JSON（代理/门户 HTML）→ SerializationException 系；
            // 库原样、不写 meta、返回 OFFLINE（Review Focus #1 绝不白屏）
            return@withLock SyncResult.OFFLINE
        }
        if (res.scheduleVersion == local) {
            return@withLock SyncResult.UNCHANGED         // 不写库、不动 lastUpdatedIso
        }
        // PULLED（含 server < local 的服务器权威路径）
        db.courseDao().replaceAll(res.courses.map { it.toEntity() })
        val maxLm = res.courses.maxOfOrNull { it.lastModified }
            ?: Instant.now(clock).toString()
        db.metaDao().upsert(MetaEntity("schedule", res.scheduleVersion, maxLm))
        SyncResult.PULLED
    }

    /** 按 createdAt 升序重放；任一失败立即停（Review Focus #4）。返回成功条数。 */
    override suspend fun replayPending(): Int = writeMutex.withLock {
        var done = 0
        for (op in db.pendingOpDao().orderedOnce()) {
            try {
                when (op.opType) {
                    "CREATE" -> {
                        val req = json.decodeFromString<CourseReq>(op.payloadJson)
                        val created = auth.withAuthRetry { api.create(req) }
                        op.courseId?.let { db.courseDao().deleteById(it) }   // 清临时行
                        db.courseDao().upsertAll(listOf(created.toEntity()))
                    }
                    "UPDATE" -> {
                        val req = json.decodeFromString<CourseReq>(op.payloadJson)
                        val id = op.courseId ?: error("UPDATE without courseId")
                        val updated = auth.withAuthRetry { api.patch(id, req) }
                        db.courseDao().upsertAll(listOf(updated.toEntity()))
                    }
                    "DELETE" -> {
                        val id = op.courseId ?: error("DELETE without courseId")
                        auth.withAuthRetry { api.delete(id) }
                    }
                }
                db.pendingOpDao().deleteById(op.id)
                done++
            } catch (e: ApiException) {
                if (e.status == 401) throw e
                break                                    // 4xx/5xx：停止保序，留队下轮重试
            } catch (_: IOException) {
                break
            } catch (e: CancellationException) {
                throw e                                 // 结构化取消透传（P24）
            } catch (e: AuthExpiredException) {
                throw e                                 // auth 信号透传（P24）
            } catch (_: Exception) {
                break                                   // P24 兜底（payload 反序列化失败等）：失败条留队、保序
            }
        }
        done
    }

    /** meta 读取辅助（Produces）：本地 schedule_version，无 meta 记录时为 0。
     *  简报签名未标 suspend，但 Room getOnce() 为 suspend——非 suspend 字面实现不可行，故补标。 */
    suspend fun localVersion(): Long = db.metaDao().getOnce()?.scheduleVersion ?: 0L

    suspend fun createLocal(req: CourseReq): Long = writeMutex.withLock {
        // tempId 规则（brief Produces）：min(0, 现存最小 id) - 1 —— 恒负（服务器 id 恒 ≥1）
        val tempId = minOf(0L, db.courseDao().allOnce().minOfOrNull { it.id } ?: 0L) - 1L
        db.courseDao().upsertAll(listOf(tempEntity(tempId, req)))
        db.pendingOpDao().insert(
            PendingOpEntity(
                opType = "CREATE", courseId = tempId,
                payloadJson = json.encodeToString(CourseReq.serializer(), req),
                createdAtMs = Instant.now(clock).toEpochMilli()))
        tempId
    }

    suspend fun updateLocal(id: Long, req: CourseReq) = writeMutex.withLock {
        if (id < 0) {
            // 还没上过服务器：合并进既有 CREATE 的 payload（不产生 UPDATE）
            val ops = db.pendingOpDao().orderedOnce()
            val create = ops.firstOrNull { it.opType == "CREATE" && it.courseId == id }
                ?: error("temp course without CREATE op: $id")
            db.pendingOpDao().deleteById(create.id)
            db.pendingOpDao().insert(create.copy(
                payloadJson = json.encodeToString(CourseReq.serializer(), req),
                createdAtMs = Instant.now(clock).toEpochMilli()))
        } else {
            // 已同步：同 id 挂起 UPDATE 替换（latest-wins 不堆积）
            db.pendingOpDao().orderedOnce()
                .filter { it.opType == "UPDATE" && it.courseId == id }
                .forEach { db.pendingOpDao().deleteById(it.id) }
            db.pendingOpDao().insert(
                PendingOpEntity(
                    opType = "UPDATE", courseId = id,
                    payloadJson = json.encodeToString(CourseReq.serializer(), req),
                    createdAtMs = Instant.now(clock).toEpochMilli()))
        }
        db.courseDao().upsertAll(listOf(tempEntity(id, req)))
    }

    suspend fun deleteLocal(id: Long) = writeMutex.withLock {
        if (id < 0) {
            db.pendingOpDao().orderedOnce()
                .filter { it.opType == "CREATE" && it.courseId == id }
                .forEach { db.pendingOpDao().deleteById(it.id) }
        } else {
            db.pendingOpDao().orderedOnce()
                .filter { it.courseId == id }
                .forEach { db.pendingOpDao().deleteById(it.id) }
            db.pendingOpDao().insert(
                PendingOpEntity(
                    opType = "DELETE", courseId = id, payloadJson = "{}",
                    createdAtMs = Instant.now(clock).toEpochMilli()))
        }
        db.courseDao().deleteById(id)
    }

    private fun tempEntity(id: Long, r: CourseReq) = CourseEntity(
        id = id, name = r.name, teacher = r.teacher, location = r.location, note = r.note,
        dayOfWeek = r.dayOfWeek, periodStart = r.periodStart, periodEnd = r.periodEnd,
        weekKind = r.weekKind, weekStart = r.weekStart, weekEnd = r.weekEnd,
        colorIndex = r.colorIndex ?: 0,   // P4：本地预览值 0；首拉服务器定色回写（禁引 Task 7 ColorPicker）
        colorLocked = r.colorLocked, term = r.term, source = r.source,
        lastModified = Instant.now(clock).toString())
}
