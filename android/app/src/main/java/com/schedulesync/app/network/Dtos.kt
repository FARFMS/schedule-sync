package com.schedulesync.app.network

import kotlinx.serialization.Serializable

@Serializable
data class UserDto(
    val id: Long,
    val username: String,
    val nickname: String? = null,     // API.md 未标可空，防御 null 防崩（显示层给回退名）
    val themeColor: String? = null,
    val anniversaryDate: String? = null,
    val anniversaryLabel: String? = null,
)

@Serializable data class RegisterReq(val username: String, val password: String, val nickname: String? = null)
@Serializable data class LoginReq(val username: String, val password: String)
@Serializable data class AuthRes(val access: String, val refresh: String, val user: UserDto? = null)
@Serializable data class TokenPair(val access: String, val refresh: String)
@Serializable data class MeRes(val user: UserDto, val pairId: Long?, val partnerNickname: String?)
@Serializable data class InviteRes(val code: String, val paired: Boolean)
@Serializable data class ClaimRes(val pairId: Long, val partnerNickname: String?)
@Serializable data class ScheduleRes(val scheduleVersion: Long, val courses: List<CourseDto>)

/** 16 字段=API.md 契约；weekKind/weekStart/weekEnd 是 week_rule 的扁平串形式。 */
@Serializable
data class CourseDto(
    val id: Long,
    val name: String,
    val teacher: String? = null,
    val location: String? = null,
    val note: String? = null,
    val dayOfWeek: Int,
    val periodStart: Int,
    val periodEnd: Int,
    val weekKind: String,          // "every" | "odd" | "even" | "range"
    val weekStart: Int? = null,
    val weekEnd: Int? = null,
    val colorIndex: Int,
    val colorLocked: Boolean,
    val term: String,
    val source: String,
    val lastModified: String,
)

/** POST/PATCH 全量替换语义（API.md :44-46）。 */
@Serializable
data class CourseReq(
    val name: String,
    val teacher: String? = null,
    val location: String? = null,
    val note: String? = null,
    val dayOfWeek: Int,
    val periodStart: Int,
    val periodEnd: Int,
    val weekKind: String,
    val weekStart: Int? = null,
    val weekEnd: Int? = null,
    val term: String,
    val colorIndex: Int? = null,
    val colorLocked: Boolean,
    val source: String,
)

@Serializable data class ErrorBody(val code: String, val message: String)
@Serializable data class Envelope(val error: ErrorBody)
