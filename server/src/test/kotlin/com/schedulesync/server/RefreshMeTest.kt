package com.schedulesync.server

import com.schedulesync.server.auth.*
import com.schedulesync.server.config.AppConfig
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RefreshMeTest {
    @Test fun `valid refresh returns new access different from old`() = testApplication {
        application { module() }
        val cfg = AppConfig.from(System.getenv())
        val uid = 4242L
        val oldAccess = TokenService(cfg).access(uid)
        val r = client.post("/api/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refresh":"${TokenService(cfg).refresh(uid)}"}""")
        }
        assertEquals(HttpStatusCode.OK, r.status)
        assertTrue(r.bodyAsText().contains("\"access\""))
        assertNotEquals(oldAccess, r.bodyAsText()) // 明确换新
    }

    @Test fun `garbage refresh rejected 401`() = testApplication {
        application { module() }
        val r = client.post("/api/auth/refresh") {
            contentType(ContentType.Application.Json); setBody("""{"refresh":"not.a.jwt"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, r.status)
    }

    @Test fun `access token used as refresh rejected`() = testApplication {
        application { module() }
        val access = TokenService(AppConfig.from(System.getenv())).access(7L)
        val r = client.post("/api/auth/refresh") {
            contentType(ContentType.Application.Json); setBody("""{"refresh":"$access"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, r.status)
    }

    @Test fun `expired refresh rejected`() = testApplication {
        application { module() }
        // 直接构造已过期 JWT：TTL -1 天
        val expired = com.auth0.jwt.JWT.create().withIssuer("schedule-sync")
            .withClaim("uid", 1L).withClaim("type", "refresh")
            .withExpiresAt(java.util.Date(System.currentTimeMillis() - 86_400_000L))
            .sign(com.auth0.jwt.algorithms.Algorithm.HMAC256(AppConfig.from(System.getenv()).jwtSecret))
        val r = client.post("/api/auth/refresh") {
            contentType(ContentType.Application.Json); setBody("""{"refresh":"$expired"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, r.status)
    }

    @Test fun `refresh token rejected by access-only route (type claim)`() = testApplication {
        application { module() }
        val cfg = AppConfig.from(System.getenv())
        val refresh = TokenService(cfg).refresh(7L)
        val r = client.get("/api/me") { header(HttpHeaders.Authorization, "Bearer $refresh") }
        assertEquals(HttpStatusCode.Unauthorized, r.status)
    }
}
