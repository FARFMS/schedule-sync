package com.schedulesync.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DaosRobolectricTest {
    private lateinit var db: SyncDatabase

    private fun course(id: Long, name: String) = CourseEntity(
        id = id, name = name, teacher = null, location = null, note = null,
        dayOfWeek = 1, periodStart = 1, periodEnd = 2,
        weekKind = "every", weekStart = null, weekEnd = null,
        colorIndex = 0, colorLocked = false, term = "2026-2",
        source = "manual", lastModified = "2026-09-23T04:05:06Z")

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), SyncDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun tearDown() { db.close() }

    @Test fun `upsertAll inserts and overwrites by id`() = runBlocking {
        db.courseDao().upsertAll(listOf(course(1, "A")))
        db.courseDao().upsertAll(listOf(course(1, "B"), course(2, "C")))
        val all = db.courseDao().allOnce()
        assertEquals(2, all.size)
        assertEquals("B", all.first { it.id == 1L }.name)
    }

    @Test fun `replaceAll atomically mirrors server pull`() = runBlocking {
        db.courseDao().upsertAll(listOf(course(1, "stale"), course(2, "stale2")))
        db.courseDao().replaceAll(listOf(course(3, "fresh")))
        val all = db.courseDao().allOnce()
        assertEquals(1, all.size); assertEquals("fresh", all[0].name)
    }

    @Test fun `pending ops keep insertion order and delete by id`() = runBlocking {
        db.pendingOpDao().insert(PendingOpEntity(0, "CREATE", null, "{}", createdAtMs = 2))
        db.pendingOpDao().insert(PendingOpEntity(0, "UPDATE", 9, "{}", createdAtMs = 1))
        val ordered = db.pendingOpDao().orderedOnce()
        assertEquals(1L, ordered[0].createdAtMs)         // createdAt 升序
        assertEquals("UPDATE", ordered[0].opType)
        db.pendingOpDao().deleteById(ordered[0].id)
        assertEquals(1, db.pendingOpDao().countOnce())
    }

    @Test fun `meta version roundtrip`() = runBlocking {
        assertEquals(null, db.metaDao().getOnce())
        db.metaDao().upsert(MetaEntity("schedule", 7, "2026-09-23T04:05:06Z"))
        assertEquals(7L, db.metaDao().getOnce()!!.scheduleVersion)
        db.metaDao().upsert(MetaEntity("schedule", 8, null))
        assertEquals(8L, db.metaDao().getOnce()!!.scheduleVersion)
    }
}
