package com.schedulesync.app.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiContractTest {

    private val noToken = object : TokenProvider { override fun current(): String? = null }

    private fun client(engine: MockEngine) = HttpClient(engine) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; explicitNulls = false })
        }
    }

    private fun MockRequestHandleScope.ok(body: String) = respond(
        body, HttpStatusCode.OK,
        headersOf(HttpHeaders.ContentType, "application/json"),
    )

    // --- fixtures: docs/API.md 逐字 ---

    @Test fun `schedule response example parses all 16 CourseDto fields`() = runTest {
        val fixture = """
            {"scheduleVersion": 3,
             "courses": [{"id": 1, "name": "数据结构", "teacher": "王", "location": "三教201", "note": null,
               "dayOfWeek": 3, "periodStart": 1, "periodEnd": 2,
               "weekKind": "range", "weekStart": 3, "weekEnd": 14,
               "colorIndex": 2, "colorLocked": false, "term": "2026-2", "source": "manual",
               "lastModified": "2026-09-23T04:05:06Z"}]}
        """.trimIndent()
        val engine = MockEngine { ok(fixture) }
        val api = ScheduleApi(client(engine), "http://test", noToken)
        val res = api.get()
        assertEquals(3L, res.scheduleVersion)
        val c = res.courses.single()
        assertEquals(1L, c.id); assertEquals("数据结构", c.name); assertEquals("王", c.teacher)
        assertEquals("三教201", c.location); assertNull(c.note)
        assertEquals(3, c.dayOfWeek); assertEquals(1, c.periodStart); assertEquals(2, c.periodEnd)
        assertEquals("range", c.weekKind); assertEquals(3, c.weekStart); assertEquals(14, c.weekEnd)
        assertEquals(2, c.colorIndex); assertEquals(false, c.colorLocked)
        assertEquals("2026-2", c.term); assertEquals("manual", c.source)
        assertEquals("2026-09-23T04:05:06Z", c.lastModified)   // 无毫秒段（终审修正后的格式）
    }

    @Test fun `register 400 username_taken maps to ApiException with code`() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"code":"username_taken","message":"用户名已存在"}}""",
                HttpStatusCode.BadRequest,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val e = runCatching { AuthApi(client(engine), "http://test", noToken).register(RegisterReq("a1", "pass123", null)) }.exceptionOrNull()
        assertTrue(e is ApiException)
        e as ApiException
        assertEquals(400, e.status); assertEquals("username_taken", e.code)
    }

    @Test fun `login 401 bad_credentials carries status and code`() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"code":"bad_credentials","message":"x"}}""",
                HttpStatusCode.Unauthorized,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val e = runCatching { AuthApi(client(engine), "http://test", noToken).login(LoginReq("a1", "wrong")) }.exceptionOrNull() as ApiException
        assertEquals(401, e.status); assertEquals("bad_credentials", e.code)
    }

    @Test fun `refresh 401 bad_refresh is distinguished for relogin flow`() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"code":"bad_refresh","message":"x"}}""",
                HttpStatusCode.Unauthorized,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val e = runCatching { AuthApi(client(engine), "http://test", noToken).refresh("r") }.exceptionOrNull() as ApiException
        assertEquals(401, e.status); assertEquals("bad_refresh", e.code)
    }

    @Test fun `me parses pairId null and partnerNickname null`() = runTest {
        val engine = MockEngine {
            ok("""{"user":{"id":1,"username":"a1","nickname":"甲"},"pairId":null,"partnerNickname":null}""")
        }
        val res = AuthApi(client(engine), "http://test", noToken).me()
        assertNull(res.pairId); assertNull(res.partnerNickname)
        assertEquals(1L, res.user.id)
    }

    @Test fun `claim 409 code_used maps with 409 status`() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"code":"code_used","message":"x"}}""",
                HttpStatusCode.Conflict,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val e = runCatching { PairApi(client(engine), "http://test", noToken).claim("ABCD1234") }.exceptionOrNull() as ApiException
        assertEquals(409, e.status); assertEquals("code_used", e.code)
    }

    @Test fun `unpaired 403 carries code unpaired`() = runTest {
        val engine = MockEngine {
            respond("""{"error":{"code":"unpaired","message":"x"}}""",
                HttpStatusCode.Forbidden,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val e = runCatching { ScheduleApi(client(engine), "http://test", noToken).get() }.exceptionOrNull() as ApiException
        assertEquals(403, e.status); assertEquals("unpaired", e.code)
    }

    @Test fun `create sends exact keys and parses 201 CourseDto`() = runTest {
        var sentBody = ""
        val engine = MockEngine { req ->
            sentBody = req.body.toByteArray().decodeToString()
            respond("""{"id":9,"name":"高数","teacher":null,"location":null,"note":null,
                "dayOfWeek":1,"periodStart":1,"periodEnd":2,"weekKind":"every","weekStart":null,"weekEnd":null,
                "colorIndex":5,"colorLocked":false,"term":"2026-2","source":"manual",
                "lastModified":"2026-09-23T04:05:06Z"}""",
                HttpStatusCode.Created,
                headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val res = ScheduleApi(client(engine), "http://test", noToken).create(
            CourseReq("高数", null, null, null, 1, 1, 2, "every", null, null, "2026-2", null, false, "manual"))
        assertEquals(9L, res.id)
        // 请求键名=API.md 契约（camelCase 逐字）
        for (key in listOf("\"name\"", "\"dayOfWeek\"", "\"periodStart\"", "\"periodEnd\"",
            "\"weekKind\"", "\"term\"", "\"colorLocked\"", "\"source\"")) {
            assertTrue("missing key $key in $sentBody", sentBody.contains(key))
        }
        assertTrue("weekKind must be string enum", sentBody.contains("\"weekKind\":\"every\""))
    }

    @Test fun `delete 204 returns Unit without parsing body`() = runTest {
        val engine = MockEngine { respond("", HttpStatusCode.NoContent) }
        ScheduleApi(client(engine), "http://test", noToken).delete(9L)   // 不抛 = 通过
    }

    @Test fun `bearer token attached when provider has token`() = runTest {
        var auth: String? = null
        val engine = MockEngine { req ->
            auth = req.headers[HttpHeaders.Authorization]
            ok("""{"scheduleVersion":1,"courses":[]}""")
        }
        val provider = object : TokenProvider { override fun current() = "TOK" }
        val http = createHttpClient("http://test", provider, engine)
        // 注记 184 写 ScheduleApi(http)，但 P1 收敛后 createHttpClient 不挂 token——
        // 按注记 374「测试构造改为实际签名」传 base/provider，断言语义零改动
        ScheduleApi(http, "http://test", provider).get()
        assertEquals("Bearer TOK", auth) // Bearer 头真的挂上（自审注记改写：engine 注入 + 三参显式 provider）
    }
}
