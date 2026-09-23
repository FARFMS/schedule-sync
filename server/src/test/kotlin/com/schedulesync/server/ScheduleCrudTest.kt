package com.schedulesync.server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.*

class ScheduleCrudTest {
    private suspend fun io.ktor.client.HttpClient.reg(): String {
        val u = "s${System.nanoTime()}"
        val r = post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"$u","password":"secret1","nickname":"n"}""")
        }.bodyAsText()
        return Regex("\"access\":\"([^\"]+)\"").find(r)!!.groupValues[1]
    }
    private suspend fun io.ktor.client.HttpClient.pair(acc: String): String { // 返回 access，已配对
        val code = Regex("\"code\":\"([^\"]+)\"").find(
            post("/api/pair/invite") { header(HttpHeaders.Authorization, "Bearer $acc") }.bodyAsText()
        )!!.groupValues[1]
        val acc2 = reg()
        post("/api/pair/claim") {
            header(HttpHeaders.Authorization, "Bearer $acc2")
            contentType(ContentType.Application.Json); setBody("""{"code":"$code"}""")
        }
        return acc
    }
    private fun courseJson(name: String, day: Int = 3, ps: Int = 1, pe: Int = 2,
        weekKind: String = "every", ws: Int? = null, we: Int? = null) =
        """{"name":"$name","teacher":"王","location":"三教201","note":null,
           "dayOfWeek":$day,"periodStart":$ps,"periodEnd":$pe,
           "weekKind":"$weekKind","weekStart":$ws,"weekEnd":$we,
           "term":"2026-2","colorLocked":false,"source":"manual"}""".trimIndent()
    private suspend fun io.ktor.client.HttpClient.postCourse(acc: String, json: String) =
        post("/api/schedule/courses") {
            header(HttpHeaders.Authorization, "Bearer $acc")
            contentType(ContentType.Application.Json); setBody(json)
        }
    private suspend fun io.ktor.client.HttpClient.version(acc: String): Long =
        get("/api/schedule") { header(HttpHeaders.Authorization, "Bearer $acc") }.bodyAsText()
            .let { Regex("\"scheduleVersion\":(\\d+)").find(it)!!.groupValues[1].toLong() }

    @Test fun `create returns colored course and bumps version by 1`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        val v0 = client.version(acc)
        val r = client.postCourse(acc, courseJson("数据结构"))
        assertEquals(HttpStatusCode.Created, r.status)
        assertTrue(r.bodyAsText().contains("\"colorIndex\""))
        assertEquals(v0 + 1, client.version(acc))
    }

    @Test fun `two successful writes bump version exactly by 2 (RF2)`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        val v0 = client.version(acc)
        client.postCourse(acc, courseJson("A"))
        client.postCourse(acc, courseJson("B", day = 5, ps = 3, pe = 4))
        assertEquals(v0 + 2, client.version(acc))
    }

    @Test fun `rejected create does not bump version (RF2)`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        val v0 = client.version(acc)
        val r = client.postCourse(acc, courseJson("坏课").replace("\"dayOfWeek\":3", "\"dayOfWeek\":9"))
        assertEquals(HttpStatusCode.BadRequest, r.status)
        assertEquals(v0, client.version(acc))
    }

    @Test fun `cross pair PATCH and DELETE return 404 and data intact (RF1)`() = testApplication {
        application { module() }
        val accA = client.pair(client.reg())
        val accC = client.pair(client.reg())          // 另一对伴侣
        val created = client.postCourse(accA, courseJson("A的课")).bodyAsText()
        val idA = Regex("\"id\":(\\d+)").find(created)!!.groupValues[1]
        // 越权 PATCH
        val p = client.patch("/api/schedule/courses/$idA") {
            header(HttpHeaders.Authorization, "Bearer $accC")
            contentType(ContentType.Application.Json); setBody(courseJson("篡改", day = 1, ps = 7, pe = 8))
        }
        assertEquals(HttpStatusCode.NotFound, p.status)
        // 越权 DELETE
        val d = client.delete("/api/schedule/courses/$idA") {
            header(HttpHeaders.Authorization, "Bearer $accC")
        }
        assertEquals(HttpStatusCode.NotFound, d.status)
        // A 端数据仍完整
        val listA = client.get("/api/schedule") { header(HttpHeaders.Authorization, "Bearer $accA") }.bodyAsText()
        assertTrue(listA.contains("A的课") && !listA.contains("篡改"))
    }

    @Test fun `week_rule round trip odd even range (RF3)`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        val odd = client.postCourse(acc, courseJson("单周课", weekKind = "odd")).bodyAsText()
        assertTrue(odd.contains("\"weekKind\":\"odd\""))
        val range = client.postCourse(acc,
            courseJson("范围课", day = 2, weekKind = "range", ws = 3, we = 14)).bodyAsText()
        assertTrue(range.contains("\"weekKind\":\"range\""))
        assertTrue(range.contains("\"weekStart\":3") && range.contains("\"weekEnd\":14"))
        // even + null 往返
        val even = client.postCourse(acc, courseJson("双周课", day = 4, weekKind = "even")).bodyAsText()
        assertTrue(even.contains("\"weekKind\":\"even\""))
        assertTrue(even.contains("\"weekStart\":null"))
    }

    @Test fun `adjacent courses get different colors`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        val c1 = client.postCourse(acc, courseJson("周一节", ps = 1, pe = 2)).bodyAsText()
        val c2 = client.postCourse(acc, courseJson("下周节", ps = 3, pe = 4)).bodyAsText()
        val color1 = Regex("\"colorIndex\":(\\d+)").find(c1)!!.groupValues[1]
        val color2 = Regex("\"colorIndex\":(\\d+)").find(c2)!!.groupValues[1]
        assertNotEquals(color1, color2)
    }

    @Test fun `explicit colorIndex round trips on create and patch (spec custom color)`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        val created = client.postCourse(acc,
            courseJson("自定义色").replace("\"term\":\"2026-2\"", "\"colorIndex\":5,\"term\":\"2026-2\""))
            .bodyAsText()
        assertEquals("5", Regex("\"colorIndex\":(\\d+)").find(created)!!.groupValues[1])
        val id = Regex("\"id\":(\\d+)").find(created)!!.groupValues[1]
        val p = client.patch("/api/schedule/courses/$id") {
            header(HttpHeaders.Authorization, "Bearer $acc")
            contentType(ContentType.Application.Json)
            setBody(courseJson("自定义色", day = 6, ps = 7, pe = 8)
                .replace("\"term\":\"2026-2\"", "\"colorIndex\":3,\"term\":\"2026-2\""))
        }.bodyAsText()
        assertEquals("3", Regex("\"colorIndex\":(\\d+)").find(p)!!.groupValues[1])
    }

    @Test fun `locked color survives patch while unlocked recolors on move`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        val locked = client.postCourse(acc,
            courseJson("锁色课").replace("\"colorLocked\":false", "\"colorLocked\":true")).bodyAsText()
        val lockedColor = Regex("\"colorIndex\":(\\d+)").find(locked)!!.groupValues[1]
        val idL = Regex("\"id\":(\\d+)").find(locked)!!.groupValues[1]
        val p1 = client.patch("/api/schedule/courses/$idL") {
            header(HttpHeaders.Authorization, "Bearer $acc")
            contentType(ContentType.Application.Json)
            setBody(courseJson("锁色课", day = 6, ps = 5, pe = 6)
                .replace("\"colorLocked\":false", "\"colorLocked\":true"))
        }.bodyAsText()
        assertEquals(lockedColor, Regex("\"colorIndex\":(\\d+)").find(p1)!!.groupValues[1])
        // 未锁色课程移动后重染色（至少合法且不抛）
        val plain = client.postCourse(acc, courseJson("活课", day = 1, ps = 7, pe = 8)).bodyAsText()
        val idP = Regex("\"id\":(\\d+)").find(plain)!!.groupValues[1]
        val p2 = client.patch("/api/schedule/courses/$idP") {
            header(HttpHeaders.Authorization, "Bearer $acc")
            contentType(ContentType.Application.Json)
            setBody(courseJson("活课", day = 2, ps = 7, pe = 8))
        }
        assertEquals(HttpStatusCode.OK, p2.status)
    }

    @Test fun `delete removes and bumps version`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        val created = client.postCourse(acc, courseJson("待删")).bodyAsText()
        val id = Regex("\"id\":(\\d+)").find(created)!!.groupValues[1]
        val v = client.version(acc)
        val d = client.delete("/api/schedule/courses/$id") { header(HttpHeaders.Authorization, "Bearer $acc") }
        assertEquals(HttpStatusCode.NoContent, d.status)
        assertEquals(v + 1, client.version(acc))
        assertFalse(client.get("/api/schedule") { header(HttpHeaders.Authorization, "Bearer $acc") }
            .bodyAsText().contains("待删"))
    }

    @Test fun `negative colorIndex rejected 400 (R35)`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        val v0 = client.version(acc)
        val r = client.postCourse(acc,
            courseJson("负色课").replace("\"term\":\"2026-2\"", "\"colorIndex\":-1,\"term\":\"2026-2\""))
        assertEquals(HttpStatusCode.BadRequest, r.status)
        assertTrue(r.bodyAsText().contains("bad_request"))
        assertEquals(v0, client.version(acc)) // 校验在写入前，不涨版本
    }

    @Test fun `unpaired user gets 403 on schedule`() = testApplication {
        application { module() }
        val acc = client.reg() // 未配对
        val r = client.get("/api/schedule") { header(HttpHeaders.Authorization, "Bearer $acc") }
        assertEquals(HttpStatusCode.Forbidden, r.status)
        assertTrue(r.bodyAsText().contains("\"code\":\"unpaired\""))
    }

    // 终审③钉子：validate() 长度/枚举缺口——超长 teacher、非法 source 都必须 400 且版本不涨
    @Test fun `overlong teacher and illegal source rejected 400 with version unchanged`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        val v0 = client.version(acc)
        val longTeacher = courseJson("超长师")
            .replace("\"teacher\":\"王\"", "\"teacher\":\"${"T".repeat(65)}\"") // 列宽 64，65 字必超
        val r1 = client.postCourse(acc, longTeacher)
        assertEquals(HttpStatusCode.BadRequest, r1.status)
        assertTrue(r1.bodyAsText().contains("\"code\":\"bad_request\""))
        assertEquals(v0, client.version(acc)) // 校验在写入前，不涨版本
        val badSource = courseJson("坏源").replace("\"source\":\"manual\"", "\"source\":\"hack\"")
        val r2 = client.postCourse(acc, badSource)
        assertEquals(HttpStatusCode.BadRequest, r2.status)
        assertTrue(r2.bodyAsText().contains("\"code\":\"bad_request\""))
        assertEquals(v0, client.version(acc))
    }

    // 终审⑤钉子：spec 5.2 相邻异色在 update 路径的证明——目标位先放已知色邻居，移动未锁课与之相邻后必须异色
    @Test fun `unlocked move re-colors to differ from adjacent neighbors (spec adjacent color)`() = testApplication {
        application { module() }
        val acc = client.pair(client.reg())
        // 目标位 day3 ps7-8 的两个已知色邻居：day3 ps5-6（同日贴邻）、day4 ps7-8（隔日贴邻）
        val n1 = client.postCourse(acc, courseJson("左邻", day = 3, ps = 5, pe = 6)
            .replace("\"term\":\"2026-2\"", "\"colorIndex\":0,\"term\":\"2026-2\"")).bodyAsText()
        val n2 = client.postCourse(acc, courseJson("右邻", day = 4, ps = 7, pe = 8)
            .replace("\"term\":\"2026-2\"", "\"colorIndex\":1,\"term\":\"2026-2\"")).bodyAsText()
        val c1 = Regex("\"colorIndex\":(\\d+)").find(n1)!!.groupValues[1]
        val c2 = Regex("\"colorIndex\":(\\d+)").find(n2)!!.groupValues[1]
        assertEquals("0", c1); assertEquals("1", c2) // 邻居色确为已知值
        val mv = client.postCourse(acc, courseJson("活课", day = 1, ps = 7, pe = 8)).bodyAsText()
        val id = Regex("\"id\":(\\d+)").find(mv)!!.groupValues[1]
        val p = client.patch("/api/schedule/courses/$id") {
            header(HttpHeaders.Authorization, "Bearer $acc")
            contentType(ContentType.Application.Json)
            setBody(courseJson("活课", day = 3, ps = 7, pe = 8)) // 未锁（colorLocked:false）且发生移动
        }
        assertEquals(HttpStatusCode.OK, p.status)
        val moved = Regex("\"colorIndex\":(\\d+)").find(p.bodyAsText())!!.groupValues[1]
        assertTrue(moved !in setOf(c1, c2),
            "移动后颜色 $moved 不得与相邻邻居色 ${setOf(c1, c2)} 冲突")
    }
}
