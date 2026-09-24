package com.schedulesync.app.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.schedulesync.app.auth.AuthRepository
import com.schedulesync.app.auth.TokenStore
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.MetaEntity
import com.schedulesync.app.data.SyncDatabase
import com.schedulesync.app.network.ApiException
import com.schedulesync.app.network.AuthApi
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.network.ScheduleApi
import com.schedulesync.app.network.TokenPair
import com.schedulesync.app.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncEngineTest {
    private lateinit var db: SyncDatabase
    private val fixedClock = Clock.fixed(Instant.parse("2026-09-23T12:00:00Z"), ZoneOffset.UTC)

    private class S : TokenStore {
        override fun currentAccess() = "T"
        override fun currentRefresh() = "R"
        override suspend fun save(t: TokenPair) {}
        override suspend fun clear() {}
    }

    // respond 是 MockRequestHandleScope 扩展：辅助函数必须挂同一 receiver（简报笔误，同 Task 5 修法）
    private fun MockRequestHandleScope.json(s: String, st: HttpStatusCode = HttpStatusCode.OK) =
        respond(s, st, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun courseJson(id: Long, name: String, lm: String = "2026-09-23T04:05:06Z") = """
        {"id":$id,"name":"$name","teacher":null,"location":null,"note":null,
         "dayOfWeek":3,"periodStart":1,"periodEnd":2,"weekKind":"every","weekStart":null,"weekEnd":null,
         "colorIndex":0,"colorLocked":false,"term":"2026-2","source":"manual","lastModified":"$lm"}
    """.trimIndent()

    private fun engine(mock: MockEngine): Triple<SyncEngine, AuthRepository, ScheduleApi> {
        val store = S()
        val http = createHttpClient("http://t", store, mock)
        val auth = AuthRepository(AuthApi(http, "http://t", store), store, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        val api = ScheduleApi(http, "http://t", store)
        val e = SyncEngine(auth, api, db, fixedClock)
        return Triple(e, auth, api)
    }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), SyncDatabase::class.java)
            .allowMainThreadQueries().build()
    }
    @After fun tearDown() { db.close() }

    @Test fun `server greater version pulls and replaces local`() = runTest {
        db.courseDao().upsertAll(listOf(CourseEntity(-1, "本地旧课", null, null, null,
            1, 1, 2, "every", null, null, 0, false, "2026-2", "manual", "2026-09-01T00:00:00Z")))
        db.metaDao().upsert(MetaEntity("schedule", 3, "old"))
        val (e, _, _) = engine(MockEngine {
            json("""{"scheduleVersion":5,"courses":[${courseJson(11, "她的新课")}]}""")
        })
        val r = e.refresh()
        assertEquals(SyncResult.PULLED, r)
        val all = db.courseDao().allOnce()
        assertEquals(1, all.size)                    // replaceAll：旧课被清
        assertEquals("她的新课", all[0].name)
        assertEquals(5L, db.metaDao().getOnce()!!.scheduleVersion)
        assertEquals("2026-09-23T04:05:06Z", db.metaDao().getOnce()!!.lastUpdatedIso)
    }

    @Test fun `equal version does not rewrite local state`() = runTest {
        db.metaDao().upsert(MetaEntity("schedule", 5, "2026-09-20T00:00:00Z"))
        db.courseDao().upsertAll(listOf(CourseEntity(1, "本地", null, null, null,
            1, 1, 2, "every", null, null, 0, false, "2026-2", "manual", "2026-09-01T00:00:00Z")))
        val (e, _, _) = engine(MockEngine {
            json("""{"scheduleVersion":5,"courses":[${courseJson(99, "服务器视角但版本相同")}]}""")
        })
        val r = e.refresh()
        assertEquals(SyncResult.UNCHANGED, r)
        // 不写库：本地行保留、meta 不动
        assertEquals("本地", db.courseDao().allOnce()[0].name)
        assertEquals("2026-09-20T00:00:00Z", db.metaDao().getOnce()!!.lastUpdatedIso)
    }

    @Test fun `offline keeps cache and reports OFFLINE - never white screen`() = runTest {
        db.courseDao().upsertAll(listOf(CourseEntity(1, "缓存课", null, null, null,
            2, 3, 4, "every", null, null, 1, false, "2026-2", "manual", "2026-09-01T00:00:00Z")))
        val (e, _, _) = engine(MockEngine { throw IOException("no network") })
        val r = e.refresh()
        assertEquals(SyncResult.OFFLINE, r)
        assertEquals(1, db.courseDao().allOnce().size)   // 缓存还在
    }

    @Test fun `unpaired 403 reports UNPAIRED without touching db`() = runTest {
        db.metaDao().upsert(MetaEntity("schedule", 1, "x"))
        val (e, _, _) = engine(MockEngine {
            json("""{"error":{"code":"unpaired","message":"x"}}""", HttpStatusCode.Forbidden)
        })
        assertEquals(SyncResult.UNPAIRED, e.refresh())
        assertEquals(1L, db.metaDao().getOnce()!!.scheduleVersion)
    }

    // T-new-3（P24 修复轮 1）：200 + 非 JSON body（代理/门户 HTML）不许崩溃白屏
    @Test fun `portal html 200 returns OFFLINE and keeps db intact`() = runTest {
        db.courseDao().upsertAll(listOf(CourseEntity(1, "缓存课", null, null, null,
            2, 3, 4, "every", null, null, 1, false, "2026-2", "manual", "2026-09-01T00:00:00Z")))
        db.metaDao().upsert(MetaEntity("schedule", 7, "2026-09-20T00:00:00Z"))
        val (e, _, _) = engine(MockEngine {
            respond("<html>portal login</html>", HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "text/html"))
        })
        val r = e.refresh()                              // 不抛异常
        assertEquals(SyncResult.OFFLINE, r)
        assertEquals(1, db.courseDao().allOnce().size)   // 本地库行原样
        assertEquals(7L, db.metaDao().getOnce()!!.scheduleVersion)              // meta 原样
        assertEquals("2026-09-20T00:00:00Z", db.metaDao().getOnce()!!.lastUpdatedIso)
    }

    @Test fun `replay creates in order and stops at first failure`() = runTest {
        val paths = mutableListOf<String>()
        var failSecond = true
        val (e, _, _) = engine(MockEngine { req ->
            paths.add(req.url.encodedPath)
            when {
                req.url.encodedPath.endsWith("/courses") && paths.size == 1 ->
                    json(courseJson(101, "甲"), HttpStatusCode.Created)
                else -> json("""{"error":{"code":"bad_request","message":"x"}}""", HttpStatusCode.BadRequest)
            }
        })
        // 两条 CREATE（temp -1, -2），第一条成功第二条失败
        val req = CourseReq("甲", null, null, null, 1, 1, 2, "every", null, null, "2026-2", null, false, "manual")
        val t1 = e.createLocal(req)
        val t2 = e.createLocal(req.copy(name = "乙"))
        assertTrue(t1 < 0 && t2 < 0 && t1 != t2)
        val done = e.replayPending()
        assertEquals(1, done)                          // 第一条成功、第二条失败即停
        assertEquals(1, db.pendingOpDao().countOnce()) // 失败的留在队列
        assertTrue(db.courseDao().allOnce().any { it.id == 101L })   // 成功行已换服务器 id
    }

    @Test fun `createLocal writes room and enqueues before any network`() = runTest {
        val (e, _, _) = engine(MockEngine { error("network must not be touched") })
        val tempId = e.createLocal(CourseReq("本地课", null, null, null, 5, 5, 6, "every",
            null, null, "2026-2", null, false, "manual"))
        assertTrue(tempId < 0)
        assertEquals(1, db.courseDao().countOnce())     // UI 立即可见（spec 5.1 本地优先）
        assertEquals(1, db.pendingOpDao().countOnce())
    }

    @Test fun `editing temp course coalesces into its CREATE op`() = runTest {
        val (e, _, _) = engine(MockEngine { error("no net") })
        val t = e.createLocal(CourseReq("原名", null, null, null, 5, 5, 6, "every",
            null, null, "2026-2", null, false, "manual"))
        e.updateLocal(t, CourseReq("改名", null, null, null, 5, 5, 6, "every",
            null, null, "2026-2", null, false, "manual"))
        assertEquals(1, db.pendingOpDao().countOnce())   // 没有产生 UPDATE
        assertTrue(db.pendingOpDao().orderedOnce()[0].payloadJson.contains("改名"))
        assertEquals("改名", db.courseDao().allOnce().first { it.id == t }.name)
    }

    @Test fun `deleting synced course enqueues single DELETE replacing prior op`() = runTest {
        db.courseDao().upsertAll(listOf(CourseEntity(7, "删我", null, null, null,
            1, 1, 2, "every", null, null, 0, false, "2026-2", "manual", "2026-09-01T00:00:00Z")))
        val (e, _, _) = engine(MockEngine { error("no net") })
        e.deleteLocal(7)
        e.deleteLocal(7)                                 // 连点两下防御
        assertEquals(0, db.courseDao().countOnce())
        assertEquals(1, db.pendingOpDao().countOnce())   // latest-wins 不堆积
        assertEquals("DELETE", db.pendingOpDao().orderedOnce()[0].opType)
    }
}
