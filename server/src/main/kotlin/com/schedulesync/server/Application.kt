package com.schedulesync.server

import com.schedulesync.server.common.*
import com.schedulesync.server.config.*
import com.schedulesync.server.auth.*
import com.schedulesync.server.db.*
import com.schedulesync.server.pair.*
import com.schedulesync.server.schedule.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.engine.*
import io.ktor.server.cio.*
import io.ktor.server.http.content.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.*

fun main() {
    embeddedServer(CIO, port = 8080) { module() }.start(wait = true)
}

fun Application.module() {
    install(ContentNegotiation) { json(Json { prettyPrint = false; ignoreUnknownKeys = true }) }
    install(StatusPages) {
        exception<BadRequest> { call, e -> call.respond(HttpStatusCode.BadRequest, err("bad_request", e.message ?: "bad request")) }
        exception<NotPaired> { call, _ -> call.respond(HttpStatusCode.Forbidden, err("unpaired", "尚未配对，无法访问课表")) }
        exception<CourseNotFound> { c, _ -> c.respond(HttpStatusCode.NotFound, err("course_not_found", "课程不存在或不属于你的课表")) }
        exception<com.schedulesync.server.pair.NotFoundException> { c, e -> c.respond(HttpStatusCode.NotFound, err("not_found", e.message ?: "not found")) }
        exception<com.schedulesync.server.pair.ConflictException> { c, e ->
            val msg = e.message ?: "conflict"
            val code = msg.substringBefore(':').ifBlank { "conflict" }
            c.respond(HttpStatusCode.Conflict, err(code, msg.substringAfter(": ").ifBlank { msg }))
        }
        exception<ApiError> { call, e -> call.respond(e.status, err(e.code, e.message ?: e.code)) }
        exception<io.ktor.serialization.JsonConvertException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, err("bad_request", "请求体不是合法 JSON"))
        }
        // ContentNegotiation 的 body 转换失败以 BadRequestException 抛出（JsonConvertException 是其 cause），需单独接住
        exception<io.ktor.server.plugins.BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, err("bad_request", "请求体不是合法 JSON"))
        }
        exception<Throwable> { call, e ->
            call.application.environment.log.error("unhandled", e)
            call.respond(HttpStatusCode.InternalServerError, err("internal", "服务器内部错误"))
        }
    }
    val config = AppConfig.from(System.getenv())
    val db = initDatabase(config)
    val tokens = TokenService(config)
    install(Authentication) {
        jwt("jwt-access") {
            realm = "schedule-sync"
            verifier(tokens.verifier())
            validate { credential ->
                if (credential.payload.getClaim("type").asString() == "access")
                    credential.payload.getClaim("uid").asLong()?.let { JWTPrincipal(credential.payload) } else null
            }
            challenge { _, realm -> // R38: 挑战路径也回统一信封（API.md:4/33 承诺 code=unauthorized）
                call.response.header(HttpHeaders.WWWAuthenticate, "Bearer realm=\"$realm\", charset=\"UTF-8\"")
                call.respond(HttpStatusCode.Unauthorized, err("unauthorized", "缺少或无效的访问令牌"))
            }
        }
    }
    routing {
        authRoutes(config, tokens)
        pairRoutes(config, tokens)
        scheduleRoutes(config, tokens)
        route("/api/health") { get { call.respond(mapOf("status" to "ok")) } }
        route("/{any...}") { handle { call.respond(HttpStatusCode.NotFound, err("not_found", "接口不存在")) } }
    }
}
