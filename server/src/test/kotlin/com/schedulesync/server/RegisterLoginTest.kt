package com.schedulesync.server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RegisterLoginTest {
    private fun uniq() = "u${System.nanoTime()}"

    @Test fun `register returns token pair and user`() = testApplication {
        application { module() }
        val r = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"${uniq()}","password":"secret1","nickname":"她"}""")
        }
        assertEquals(HttpStatusCode.OK, r.status)
        val body = r.bodyAsText()
        assertTrue(body.contains("\"access\"") && body.contains("\"refresh\""))
        assertTrue(body.contains("\"nickname\":\"她\""))
        assertTrue(!body.contains("password"))
    }

    @Test fun `duplicate username rejected`() = testApplication {
        application { module() }
        val u = uniq()
        client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"$u","password":"secret1","nickname":"n"}""")
        }
        val r = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"$u","password":"secret1","nickname":"n"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, r.status)
        assertTrue(r.bodyAsText().contains("\"code\":\"username_taken\""))
    }

    @Test fun `login with wrong password rejected and valid password succeeds`() = testApplication {
        application { module() }
        val u = uniq()
        client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"$u","password":"secret1","nickname":"n"}""")
        }
        val bad = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"$u","password":"wrong"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, bad.status)
        val ok = client.post("/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"$u","password":"secret1"}""")
        }
        assertEquals(HttpStatusCode.OK, ok.status)
        assertTrue(ok.bodyAsText().contains("\"access\""))
    }

    @Test fun `protected route without token returns 401`() = testApplication {
        application { module() }
        val r = client.get("/api/me")
        assertEquals(HttpStatusCode.Unauthorized, r.status)
    }

    @Test fun `weak password rejected`() = testApplication {
        application { module() }
        val r = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"${uniq()}","password":"123","nickname":"n"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, r.status)
        assertTrue(r.bodyAsText().contains("\"code\":\"weak_password\""))
    }

    @Test fun `malformed json returns bad request envelope`() = testApplication {
        application { module() }
        val r = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json); setBody("{broken")
        }
        assertEquals(HttpStatusCode.BadRequest, r.status)
        assertTrue(r.bodyAsText().contains("\"code\":\"bad_request\""))
    }
}
