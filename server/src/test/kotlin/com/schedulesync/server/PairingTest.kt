package com.schedulesync.server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PairingTest {
    private suspend fun io.ktor.client.HttpClient.reg(): Pair<String, String> { // (username, access)
        val u = "p${System.nanoTime()}"
        val r = post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"$u","password":"secret1","nickname":"n$u"}""")
        }.bodyAsText()
        val access = Regex("\"access\":\"([^\"]+)\"").find(r)!!.groupValues[1]
        return u to access
    }
    private suspend fun io.ktor.client.HttpClient.invite(acc: String) =
        post("/api/pair/invite") { header(HttpHeaders.Authorization, "Bearer $acc") }.bodyAsText()
    private suspend fun io.ktor.client.HttpClient.claim(acc: String, code: String) =
        post("/api/pair/claim") {
            header(HttpHeaders.Authorization, "Bearer $acc")
            contentType(ContentType.Application.Json); setBody("""{"code":"$code"}""")
        }

    @Test fun `two users pair and share pairId`() = testApplication {
        application { module() }
        val (_, a) = client.reg(); val (_, b) = client.reg()
        val code = Regex("\"code\":\"([^\"]+)\"").find(client.invite(a))!!.groupValues[1]
        val r = client.claim(b, code)
        assertEquals(HttpStatusCode.OK, r.status)
        val body = r.bodyAsText()
        assertTrue(body.contains("\"pairId\""))
        // 双方 /me 的 pairId 一致
        val meA = client.get("/api/me") { header(HttpHeaders.Authorization, "Bearer $a") }.bodyAsText()
        val meB = client.get("/api/me") { header(HttpHeaders.Authorization, "Bearer $b") }.bodyAsText()
        val pidA = Regex("\"pairId\":(\\d+)").find(meA)!!.groupValues[1]
        val pidB = Regex("\"pairId\":(\\d+)").find(meB)!!.groupValues[1]
        assertEquals(pidA, pidB)
    }

    @Test fun `claim own code rejected and pair stays open`() = testApplication {
        application { module() }
        val (_, a) = client.reg()
        val code = Regex("\"code\":\"([^\"]+)\"").find(client.invite(a))!!.groupValues[1]
        val r = client.claim(a, code)
        assertEquals(HttpStatusCode.Conflict, r.status)
        assertTrue(r.bodyAsText().contains("cannot_claim_own"))
        // 状态断言：/me 仍显示未配对
        val me = client.get("/api/me") { header(HttpHeaders.Authorization, "Bearer $a") }.bodyAsText()
        assertTrue(me.contains("\"pairId\":null"))
    }

    @Test fun `double claim rejected and second user stays unpaired`() = testApplication {
        application { module() }
        val (_, a) = client.reg(); val (_, b) = client.reg(); val (_, c) = client.reg()
        val code = Regex("\"code\":\"([^\"]+)\"").find(client.invite(a))!!.groupValues[1]
        assertEquals(HttpStatusCode.OK, client.claim(b, code).status)
        val r2 = client.claim(c, code)
        assertEquals(HttpStatusCode.Conflict, r2.status)
        val meC = client.get("/api/me") { header(HttpHeaders.Authorization, "Bearer $c") }.bodyAsText()
        assertTrue(meC.contains("\"pairId\":null")) // 半配对不残留
    }

    @Test fun `unknown code rejected 404`() = testApplication {
        application { module() }
        val (_, b) = client.reg()
        val r = client.claim(b, "ZZZZZZZZ")
        assertEquals(HttpStatusCode.NotFound, r.status)
    }

    @Test fun `invite is idempotent for same user`() = testApplication {
        application { module() }
        val (_, a) = client.reg()
        val c1 = Regex("\"code\":\"([^\"]+)\"").find(client.invite(a))!!.groupValues[1]
        val c2 = Regex("\"code\":\"([^\"]+)\"").find(client.invite(a))!!.groupValues[1]
        assertEquals(c1, c2)
    }
}
