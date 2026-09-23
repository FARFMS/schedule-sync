package com.schedulesync.server.pair

import com.schedulesync.server.auth.*
import com.schedulesync.server.common.*
import com.schedulesync.server.config.AppConfig
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.pairRoutes(cfg: AppConfig, tokens: TokenService) = route("/api/pair") {
    authenticate("jwt-access") {
        post("/invite") {
            val uid = call.uidOr401() ?: return@post
            call.respond(PairService.invite(uid))
        }
        post("/claim") {
            val uid = call.uidOr401() ?: return@post
            call.respond(PairService.claim(uid, call.receive<ClaimReq>().code))
        }
    }
}
