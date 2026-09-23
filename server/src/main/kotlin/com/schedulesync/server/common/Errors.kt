package com.schedulesync.server.common

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.util.*
import kotlinx.serialization.json.*

class BadRequest(message: String) : Exception(message)
class NotPaired : Exception()

fun err(code: String, message: String): JsonObject =
    buildJsonObject { putJsonObject("error") { put("code", code); put("message", message) } }

val uidKey = AttributeKey<Long>("uid")
fun ApplicationCall.uid(): Long? = attributes.getOrNull(uidKey)
