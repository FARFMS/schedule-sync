package com.schedulesync.server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HealthTest {
    @Test fun `health returns ok`() = testApplication {
        application { module() }
        val r = client.get("/api/health")
        assertEquals(HttpStatusCode.OK, r.status)
        assertTrue(r.bodyAsText().contains("\"status\":\"ok\""))
    }
    @Test fun `unknown route returns error envelope`() = testApplication {
        application { module() }
        val r = client.get("/api/nope")
        assertEquals(HttpStatusCode.NotFound, r.status)
        assertTrue(r.bodyAsText().contains("\"code\":\"not_found\""))
    }
}
