package com.schedulesync.app.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncCoordinatorTest {
    /** Fake 引擎——只钉次序与结果映射（真引擎行为在 SyncEngineTest 已测）。 */
    private class FakeEngine(var replay: Int = 2, var refresh: SyncResult = SyncResult.PULLED) : SyncOps {
        val calls = mutableListOf<String>()
        override suspend fun replayPending(): Int { calls += "replay"; return replay }
        override suspend fun refresh(): SyncResult { calls += "refresh"; return refresh }
    }

    @Test fun `onAppOpen replays first then refreshes`() = runTest {
        val f = FakeEngine()
        val st = SyncCoordinator(f).onAppOpen()
        assertEquals(listOf("replay", "refresh"), f.calls)
        assertEquals(UiSyncState(fresh = true, replayed = 2, offline = false, unpaired = false), st)
    }

    @Test fun `offline maps to offline flag without throwing`() = runTest {
        val f = FakeEngine(replay = 0, refresh = SyncResult.OFFLINE)
        val st = SyncCoordinator(f).onAppOpen()
        assertEquals(true, st.offline)
        assertEquals(false, st.fresh)
    }

    @Test fun `unpaired maps to unpaired flag for pairing prompt`() = runTest {
        val f = FakeEngine(replay = 0, refresh = SyncResult.UNPAIRED)
        val st = SyncCoordinator(f).onAppOpen()
        assertEquals(true, st.unpaired)
    }

    @Test fun `unchanged means local was already fresh`() = runTest {
        val f = FakeEngine(replay = 0, refresh = SyncResult.UNCHANGED)
        val st = SyncCoordinator(f).onAppOpen()
        assertEquals(true, st.fresh)
        assertEquals(false, st.offline)
    }
}
