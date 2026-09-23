package com.schedulesync.server.common

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import io.ktor.util.*
import kotlinx.serialization.json.*

class BadRequest(message: String) : Exception(message)
class NotPaired : Exception()
// 携带错误码与状态码的业务错误：信封 code 取自本类而非固定的 bad_request（username_taken/weak_password/bad_credentials…）
class ApiError(val code: String, message: String, val status: HttpStatusCode = HttpStatusCode.BadRequest) : Exception(message)

fun err(code: String, message: String): JsonObject =
    buildJsonObject { putJsonObject("error") { put("code", code); put("message", message) } }

val uidKey = AttributeKey<Long>("uid")
fun ApplicationCall.uid(): Long? = attributes.getOrNull(uidKey)

// 保护路由统一取 uid：缺失/无效时就地 respond 401 并返回 null（调用方 ?: return）
suspend fun ApplicationCall.uidOr401(): Long? {
    val u = principal<JWTPrincipal>()?.payload?.getClaim("uid")?.asLong()
    if (u == null) respond(HttpStatusCode.Unauthorized, err("unauthorized", "缺少或无效的 access token"))
    return u
}
