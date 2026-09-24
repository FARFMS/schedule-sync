package com.schedulesync.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.schedulesync.app.network.CourseDto

@Entity(tableName = "courses")
data class CourseEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val teacher: String?,
    val location: String?,
    val note: String?,
    val dayOfWeek: Int,
    val periodStart: Int,
    val periodEnd: Int,
    val weekKind: String,
    val weekStart: Int?,
    val weekEnd: Int?,
    val colorIndex: Int,
    val colorLocked: Boolean,
    val term: String,
    val source: String,
    val lastModified: String,
)

@Entity(tableName = "pending_ops")
data class PendingOpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val opType: String,           // CREATE | UPDATE | DELETE
    val courseId: Long?,          // CREATE 为 null（服务器分配 id）
    val payloadJson: String,      // CourseReq JSON；DELETE 只用 courseId
    val createdAtMs: Long,
)

@Entity(tableName = "sync_meta")
data class MetaEntity(
    @PrimaryKey val key: String = "schedule",
    val scheduleVersion: Long,
    val lastUpdatedIso: String?,
)

fun CourseDto.toEntity() = CourseEntity(
    id, name, teacher, location, note, dayOfWeek, periodStart, periodEnd,
    weekKind, weekStart, weekEnd, colorIndex, colorLocked, term, source, lastModified)

fun CourseEntity.toDto() = CourseDto(
    id, name, teacher, location, note, dayOfWeek, periodStart, periodEnd,
    weekKind, weekStart, weekEnd, colorIndex, colorLocked, term, source, lastModified)
