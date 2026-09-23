package com.schedulesync.server.auth

import com.schedulesync.server.common.*
import com.schedulesync.server.config.AppConfig
import io.ktor.http.*
import kotlinx.serialization.Serializable
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

@Serializable private data class RefreshReq(val refresh: String)
@Serializable private data class RefreshRes(val access: String, val refresh: String)
@Serializable data class MeDto(val user: UserDto, val pairId: Long?, val partnerNickname: String?)

fun Route.authRoutes(cfg: AppConfig, tokens: TokenService) {
    route("/api/auth") {
        post("/register") { call.respond(AuthService.register(cfg, call.receive<RegisterReq>())) }
        post("/login") { call.respond(AuthService.login(cfg, call.receive<LoginReq>())) }
        post("/refresh") {
            val req = call.receive<RefreshReq>()
            val uid = tokens.verify(req.refresh, "refresh")
                ?: run {
                    call.respond(HttpStatusCode.Unauthorized, err("bad_refresh", "refresh 无效或已过期"))
                    return@post
                }
            call.respond(RefreshRes(tokens.access(uid), tokens.refresh(uid)))
        }
    }
    route("/api/me") {
        authenticate("jwt-access") {
            get {
                val uid = call.principal<JWTPrincipal>()!!.payload.getClaim("uid").asLong()!!
                val row = AuthService.userRow(uid) ?: throw BadRequest("用户不存在")
                val me = row.toUserDtoPublic()
                val ps = com.schedulesync.server.pair.PairService
                // pairOf 含 open 邀请对（claim 的 already_paired 依赖此口径）；/me 只报告 joined 后的 pairId
                val pairId = if (ps.isJoined(uid)) ps.pairOf(uid) else null
                call.respond(MeDto(me, pairId, ps.partnerNickname(uid)))
            }
        }
    }
}
