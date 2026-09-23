package com.schedulesync.server.auth

import com.schedulesync.server.common.*
import com.schedulesync.server.config.AppConfig
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.authRoutes(cfg: AppConfig, tokens: TokenService) {
    route("/api/auth") {
        post("/register") { call.respond(AuthService.register(cfg, call.receive<RegisterReq>())) }
        post("/login") { call.respond(AuthService.login(cfg, call.receive<LoginReq>())) }
    }
    route("/api/me") {
        authenticate("jwt-access") {
            get {
                val uid = call.principal<JWTPrincipal>()!!.payload.getClaim("uid").asLong()!!
                val row = AuthService.userRow(uid) ?: throw BadRequest("用户不存在")
                val me = row.toUserDtoPublic()
                call.respond(me)
            }
        }
    }
}
