package com.schedulesync.server.schedule

import com.schedulesync.server.auth.TokenService
import com.schedulesync.server.common.*
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.scheduleRoutes(cfg: com.schedulesync.server.config.AppConfig, tokens: TokenService) =
    route("/api/schedule") {
        authenticate("jwt-access") {
            get {
                val uid = call.uidOr401() ?: return@get
                call.respond(ScheduleService.pull(uid, call.request.queryParameters["term"]))
            }
            route("/courses") {
                post {
                    val uid = call.uidOr401() ?: return@post
                    val dto = ScheduleService.create(uid, call.receive<CourseReq>())
                    call.respond(HttpStatusCode.Created, dto)
                }
                patch("/{id}") {
                    val uid = call.uidOr401() ?: return@patch
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw BadRequest("id 非法")
                    call.respond(ScheduleService.update(uid, id, call.receive<CourseReq>()))
                }
                delete("/{id}") {
                    val uid = call.uidOr401() ?: return@delete
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw BadRequest("id 非法")
                    ScheduleService.delete(uid, id)
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }
    }
