package com.schedulesync.app.sync

/** 打开 APP 的同步编排（spec 5.1 核心旅程：补传 → 拉取 → 展示）。 */
interface SyncOps {
    suspend fun replayPending(): Int
    suspend fun refresh(): SyncResult
}

data class UiSyncState(
    val fresh: Boolean,        // 数据已是最新（PULLED/UNCHANGED）
    val replayed: Int,         // 本次补传成功的操作数
    val offline: Boolean,      // 显示「离线数据」指示，绝不白屏（Review Focus #1）
    val unpaired: Boolean,     // 引导到配对
)

class SyncCoordinator(private val engine: SyncOps) {
    suspend fun onAppOpen(): UiSyncState {
        val replayed = runCatching { engine.replayPending() }.getOrDefault(0)
        val r = runCatching { engine.refresh() }.getOrDefault(SyncResult.OFFLINE)
        return UiSyncState(
            fresh = r == SyncResult.PULLED || r == SyncResult.UNCHANGED,
            replayed = replayed,
            offline = r == SyncResult.OFFLINE,
            unpaired = r == SyncResult.UNPAIRED,
        )
    }
}
