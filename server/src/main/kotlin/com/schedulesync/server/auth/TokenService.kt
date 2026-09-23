package com.schedulesync.server.auth

import com.schedulesync.server.config.AppConfig
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.exceptions.JWTVerificationException
import java.util.Date

class TokenService(private val cfg: AppConfig) {
    private val alg = Algorithm.HMAC256(cfg.jwtSecret)
    private fun sign(uid: Long, type: String, ttlDays: Long): String = JWT.create()
        .withIssuer("schedule-sync")
        .withJWTId(java.util.UUID.randomUUID().toString())
        .withClaim("uid", uid).withClaim("type", type)
        .withExpiresAt(Date(System.currentTimeMillis() + ttlDays * 86_400_000L))
        .sign(alg)
    fun access(uid: Long) = sign(uid, "access", cfg.accessTtlDays)
    fun refresh(uid: Long) = sign(uid, "refresh", cfg.refreshTtlDays)
    fun verify(token: String, type: String): Long? = try {
        val payload = JWT.require(alg).withIssuer("schedule-sync").build().verify(token)
        if (payload.getClaim("type").asString() == type) payload.getClaim("uid").asLong() else null
    } catch (_: JWTVerificationException) { null }
    // Step 5b: Ktor Authentication 的 verifier 入口（校验签名/issuer/过期，type 由 validate{} 把关）
    fun verifier(): com.auth0.jwt.JWTVerifier = JWT.require(alg).withIssuer("schedule-sync").build()
}
