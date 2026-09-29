package com.schedulesync.app.auth

import com.schedulesync.app.network.AuthApi
import com.schedulesync.app.network.TokenPair
import com.schedulesync.app.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthRepositoryTest {

    private class FakeStore(var access: String? = null, var refresh: String? = null) : TokenStore {
        var cleared = false
        override fun currentAccess() = access
        override fun currentRefresh() = refresh
        override suspend fun save(tokens: TokenPair) { access = tokens.access; refresh = tokens.refresh; cleared = false }
        override suspend fun clear() { access = null; refresh = null; cleared = true }
    }

    // respond 是 MockRequestHandleScope 扩展：辅助函数必须挂同一 receiver（简报笔误，改 receiver 扩展）
    private fun MockRequestHandleScope.json(s: String, st: HttpStatusCode = HttpStatusCode.OK) =
        respond(s, st, headersOf(HttpHeaders.ContentType, "application/json"))

    @Test fun `two concurrent 401s trigger exactly one refresh then both replay succeed`() = runTest {
        var refreshCount = 0
        val engine = MockEngine { req ->
            when {
                req.url.encodedPath.endsWith("/auth/refresh") -> {
                    refreshCount++
                    json("""{"access":"NEW","refresh":"NEW-R"}""")
                }
                req.url.encodedPath.endsWith("/me") -> {
                    val auth = req.headers[HttpHeaders.Authorization]
                    if (auth == "Bearer OLD") json("""{"error":{"code":"unauthorized","message":"x"}}""", HttpStatusCode.Unauthorized)
                    else json("""{"user":{"id":1,"username":"a"},"pairId":1,"partnerNickname":"乙"}""")
                }
                else -> json("""{"error":{"code":"not_found","message":"x"}}""", HttpStatusCode.NotFound)
            }
        }
        val store = FakeStore(access = "OLD", refresh = "OLD-R")
        val http = createHttpClient("http://t", store, engine)
        val api = AuthApi(http, "http://t", store)
        val repo = AuthRepository(api, store, backgroundScope)

        val results = (1..2).map {
            async { repo.withAuthRetry { api.me() } }
        }.awaitAll()

        assertEquals(1, refreshCount)                    // 单飞：只许一次 refresh
        assertEquals("NEW", store.access)
        assertEquals(2, results.size)
        assertTrue(results.all { it.pairId == 1L })       // P3 收敛：get2 虚构辅助 → AuthApi.me()
    }

    @Test fun `refresh 401 clears tokens and flips to LOGGED_OUT without retry loop`() = runTest {
        var refreshCount = 0
        val engine = MockEngine { req ->
            when {
                req.url.encodedPath.endsWith("/auth/refresh") -> {
                    refreshCount++
                    json("""{"error":{"code":"bad_refresh","message":"x"}}""", HttpStatusCode.Unauthorized)
                }
                else -> json("""{"error":{"code":"unauthorized","message":"x"}}""", HttpStatusCode.Unauthorized)
            }
        }
        val store = FakeStore(access = "OLD", refresh = "BAD")
        val http = createHttpClient("http://t", store, engine)
        val api = AuthApi(http, "http://t", store)
        val repo = AuthRepository(api, store, backgroundScope)

        val e = runCatching { repo.withAuthRetry { api.me() } }.exceptionOrNull()
        assertTrue(e is AuthExpiredException)
        assertTrue(store.cleared)
        assertEquals(SessionState.LOGGED_OUT, repo.session.value)
        assertEquals(1, refreshCount)                    // 绝不死循环
    }

    @Test fun `bootstrap with no token goes LOGGED_OUT without network`() = runTest {
        val engine = MockEngine { error("network must not be touched") }
        val store = FakeStore()
        val http = createHttpClient("http://t", store, engine)
        val api = AuthApi(http, "http://t", store)
        val repo = AuthRepository(api, store, backgroundScope)
        repo.bootstrap()
        assertEquals(SessionState.LOGGED_OUT, repo.session.value)
    }

    @Test fun `bootstrap recovers via refresh when access expired but refresh valid`() = runTest {
        val engine = MockEngine { req ->
            when {
                req.url.encodedPath.endsWith("/auth/refresh") ->
                    json("""{"access":"NEW","refresh":"NEW-R"}""")
                req.headers[HttpHeaders.Authorization] == "Bearer OLD" ->
                    json("""{"error":{"code":"unauthorized","message":"x"}}""", HttpStatusCode.Unauthorized)
                else -> json("""{"user":{"id":1,"username":"a"},"pairId":null,"partnerNickname":null}""")
            }
        }
        val store = FakeStore(access = "OLD", refresh = "R")
        val http = createHttpClient("http://t", store, engine)
        val api = AuthApi(http, "http://t", store)
        val repo = AuthRepository(api, store, backgroundScope)
        repo.bootstrap()
        assertEquals(SessionState.LOGGED_IN, repo.session.value)
        assertEquals("NEW", store.access)
    }

    @Test fun `login saves tokens and flips session`() = runTest {
        val engine = MockEngine {
            json("""{"access":"A","refresh":"R","user":{"id":1,"username":"a"}}""")
        }
        val store = FakeStore()
        val http = createHttpClient("http://t", store, engine)
        val api = AuthApi(http, "http://t", store)
        val repo = AuthRepository(api, store, backgroundScope)
        repo.login("a", "pass123")
        assertEquals("A", store.access)
        assertEquals(SessionState.LOGGED_IN, repo.session.value)
    }

    // T-new-1（P22-1）：离线 me() 抛传输异常 → bootstrap 不抛、保底 LOGGED_IN、token 完好未清
    @Test fun `bootstrap offline during me keeps tokens and falls back to LOGGED_IN`() = runTest {
        val engine = MockEngine { throw IOException("offline") }
        val store = FakeStore(access = "OLD", refresh = "OLD-R")
        val http = createHttpClient("http://t", store, engine)
        val api = AuthApi(http, "http://t", store)
        val repo = AuthRepository(api, store, backgroundScope)

        repo.bootstrap()                                 // 不得抛出

        assertEquals(SessionState.LOGGED_IN, repo.session.value)
        assertEquals("OLD", store.access)
        assertEquals("OLD-R", store.refresh)
        assertFalse(store.cleared)
    }

    // T-new-2（P22-2）：me 401 进链后 refresh 抛传输异常 → 不抛出、token 未清、保底 LOGGED_IN（非 LOGGED_OUT）
    @Test fun `bootstrap offline during refresh keeps tokens and falls back to LOGGED_IN`() = runTest {
        val engine = MockEngine { req ->
            when {
                req.url.encodedPath.endsWith("/auth/refresh") -> throw IOException("offline")
                else -> json("""{"error":{"code":"unauthorized","message":"x"}}""", HttpStatusCode.Unauthorized)
            }
        }
        val store = FakeStore(access = "OLD", refresh = "OLD-R")
        val http = createHttpClient("http://t", store, engine)
        val api = AuthApi(http, "http://t", store)
        val repo = AuthRepository(api, store, backgroundScope)

        repo.bootstrap()                                 // 不得抛出

        assertEquals(SessionState.LOGGED_IN, repo.session.value)
        assertEquals("OLD", store.access)
        assertEquals("OLD-R", store.refresh)
        assertFalse(store.cleared)
    }

    // D2（客户端侧修法①）：昵称空/空白 → 兜底用户名，保证 RegisterReq.nickname 在场且非空——
    // explicitNulls=false 下 null 会被整个字段省略，服务端 nickname 必填 → 400（真机 D2 根因）。
    @Test fun `register falls back to username when nickname is empty so the field is always sent`() = runTest {
        var sentBody = ""
        val engine = MockEngine { req ->
            sentBody = req.body.toByteArray().decodeToString()
            json("""{"access":"A","refresh":"R","user":{"id":1,"username":"abc123","nickname":"abc123"}}""")
        }
        val store = FakeStore()
        val http = createHttpClient("http://t", store, engine)
        val api = AuthApi(http, "http://t", store)
        val repo = AuthRepository(api, store, backgroundScope)

        repo.register("abc123", "secret6", null)
        assertTrue("昵称空时字段须在场（不能被省略）", sentBody.contains("\"nickname\""))
        assertTrue("兜底值 = 用户名", sentBody.contains("\"nickname\":\"abc123\""))

        repo.register("abc123", "secret6", "   ")
        assertTrue("全空白昵称同样兜底为用户名", sentBody.contains("\"nickname\":\"abc123\""))

        repo.register("abc123", "secret6", "  小甲 ")
        assertTrue("有效昵称 trim 后原样发送", sentBody.contains("\"nickname\":\"小甲\""))
    }

    // ---------- D4（冷启动定位→优化）：启动期安全存储首触必须落在 IO 调度器 ----------

    @Test fun `bootstrap reads the secure store on an IO dispatcher, not the caller thread`() {
        val src = authRepositorySource()
        val bootstrap = src
            .substringAfter("suspend fun bootstrap()")
            .substringBefore("private suspend fun bootstrapRefresh()")
        assertTrue(
            "D4：bootstrap 的 token 首触须包在 withContext(Dispatchers.IO) 内（主线程不读 Keystore/加密 prefs）",
            bootstrap.contains("withContext(Dispatchers.IO) { store.currentAccess() }"),
        )
        assertFalse(
            "D4：不得回退为在调用线程（LaunchedEffect=Main）直接读 access token",
            bootstrap.contains("if (store.currentAccess() == null)"),
        )
    }

    /** 从测试工作目录向上找 AuthRepository.kt（与 TabBarTest/HapticAuditTest 同法）。 */
    private fun authRepositorySource(): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            val rel = "src/main/java/com/schedulesync/app/auth/AuthRepository.kt"
            listOf(java.io.File(dir, rel), java.io.File(dir, "app/$rel")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 AuthRepository.kt（工作目录 ${java.io.File(".").absolutePath}）")
    }

    // ---------- 条 4：退出登录 / 切换账号（本地清退 + 回既有门，门五语义零动） ----------

    @Test
    fun `logout clears both tokens and flips session to LOGGED_OUT without touching the network`() = runTest {
        var calls = 0
        val engine = MockEngine {
            calls++
            json("""{"access":"A","refresh":"R","user":{"id":1,"username":"a"}}""")
        }
        val store = FakeStore()
        val http = createHttpClient("http://t", store, engine)
        val api = AuthApi(http, "http://t", store)
        val repo = AuthRepository(api, store, backgroundScope)

        repo.login("a", "pass123")
        assertEquals(SessionState.LOGGED_IN, repo.session.value)
        val callsAfterLogin = calls

        repo.logout()

        assertEquals("退出后 access token 须清空", null, store.access)
        assertEquals("退出后 refresh token 须清空", null, store.refresh)
        assertTrue("store.clear() 须被调用", store.cleared)
        assertEquals("session 落 LOGGED_OUT（回登录门的唯一输入）", SessionState.LOGGED_OUT, repo.session.value)
        assertEquals("退出是纯本地清退，不发任何网络请求", callsAfterLogin, calls)
        // 退出 → 门输入：initialOverlayFor 是既有门判定，LOGGED_OUT 必须给出登录门
        assertEquals(
            "退出后门判定须给出登录门（既有 initialOverlayFor 语义，未改）",
            com.schedulesync.app.ui.Overlay.Login,
            com.schedulesync.app.ui.initialOverlayFor(repo.session.value),
        )
    }

    @Test
    fun `logout source - local clear only, the gate mechanism is never touched`() {
        val src = authRepositorySource()
        val logout = src
            .substringAfter("suspend fun logout()")
            .substringBefore("/**")
        assertTrue("logout 须委托既有本地清退路径（store.clear + LOGGED_OUT 单点）",
            logout.contains("expireSession()"))
        assertFalse(
            "退出不得自己开/关门——门五语义零动，只调用既有 session 门",
            logout.contains("Overlay") || logout.contains("dismissGate") || logout.contains("loginGateShowing"),
        )
        assertFalse("退出不得发网络请求", logout.contains("api.") || logout.contains("http"))

        val clear = src
            .substringAfter("private suspend fun expireSession()")
            .substringBefore("private companion object")
        assertTrue("清退本体须清 token", clear.contains("store.clear()"))
        assertTrue("清退本体须落 LOGGED_OUT", clear.contains("_session.value = SessionState.LOGGED_OUT"))
    }
}
