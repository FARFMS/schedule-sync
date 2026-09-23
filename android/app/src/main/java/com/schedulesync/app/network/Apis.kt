package com.schedulesync.app.network

import io.ktor.client.HttpClient
import io.ktor.http.HttpMethod

class AuthApi(
    private val http: HttpClient,
    private val base: String = "",
    private val tokens: TokenProvider = EmptyToken,
) {
    suspend fun register(req: RegisterReq): AuthRes = http.apiCall(base, "auth/register", tokens, HttpMethod.Post, req)
    suspend fun login(req: LoginReq): AuthRes = http.apiCall(base, "auth/login", tokens, HttpMethod.Post, req)
    suspend fun refresh(refresh: String): TokenPair =
        http.apiCall(base, "auth/refresh", object : TokenProvider { override fun current() = null },
            HttpMethod.Post, RefreshReq(refresh))
    suspend fun me(): MeRes = http.apiCall(base, "me", tokens, HttpMethod.Get)
}

class PairApi(
    private val http: HttpClient,
    private val base: String = "",
    private val tokens: TokenProvider = EmptyToken,
) {
    suspend fun invite(): InviteRes = http.apiCall(base, "pair/invite", tokens, HttpMethod.Post)
    suspend fun claim(code: String): ClaimRes =
        http.apiCall(base, "pair/claim", tokens, HttpMethod.Post, ClaimReq(code))
}

class ScheduleApi(
    private val http: HttpClient,
    private val base: String = "",
    private val tokens: TokenProvider = EmptyToken,
) {
    suspend fun get(term: String? = null): ScheduleRes =
        http.apiCall(base, "schedule", tokens, HttpMethod.Get,
            onUrl = { term?.let { url.parameters.append("term", it) } })
    suspend fun create(req: CourseReq): CourseDto =
        http.apiCall(base, "schedule/courses", tokens, HttpMethod.Post, req)
    suspend fun patch(id: Long, req: CourseReq): CourseDto =
        http.apiCall(base, "schedule/courses/$id", tokens, HttpMethod.Patch, req)
    suspend fun delete(id: Long) = http.apiCall<Unit>(base, "schedule/courses/$id", tokens, HttpMethod.Delete)
}

@kotlinx.serialization.Serializable data class RefreshReq(val refresh: String)
@kotlinx.serialization.Serializable data class ClaimReq(val code: String)
