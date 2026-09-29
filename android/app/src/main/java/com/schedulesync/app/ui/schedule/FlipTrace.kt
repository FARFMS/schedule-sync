package com.schedulesync.app.ui.schedule

import android.os.SystemClock
import android.util.Log
import java.time.LocalDate

/**
 * 条 3 翻周打点（独立 tag [TAG]，与 `StartupTrace` 分开；简报 §3.3）：
 * 记录「松手越阈提交周切换」与「周页节点组合」两类事件的时间戳，供真机修复前后对比。
 *
 * 成本红线：每条记录 = 一次加锁追加 + 一次 `Log.d`（O(1)，无分配之外的任何计算）；
 * [enabled] = false 时两条路径都在入口返回（可整体关闭）。内存占用 = 固定环形缓冲
 * 至多 [MaxRecords] 条小对象，不随翻周次数增长。
 *
 * 事件语义：
 * - [Kind.COMMIT]：`release()` 判出方向的当帧记一条，[Record.monday] = 提交后的展示周一、
 *   [Record.dir] = ±1（与 `weekOffset += dir` 同源）；
 * - [Kind.PAGE_INSTANCE]：周页**节点**首次组合时记一条（`remember` 无键初始化，
 *   节点复用不触发）——观测「从零组合了几页」；
 * - [Kind.PAGE_BODY]：周页**主体**每次执行各记一条（`SideEffect`）——观测重组量。
 */
internal object FlipTrace {
    /** logcat 过滤 tag：`adb logcat -s FlipTrace`。 */
    const val TAG = "FlipTrace"

    /** 环形缓冲硬上限：只保留最近 N 条，超限即逐出最旧（防无界增长）。 */
    const val MaxRecords = 64

    enum class Kind { COMMIT, PAGE_INSTANCE, PAGE_BODY }

    /**
     * 单条记录：[kind] 类型、[monday] 语义周（COMMIT=提交后展示周一 / 页事件=该页周一）、
     * [dir] 提交方向（页事件恒 0）、[uptimeMillis] `SystemClock.uptimeMillis` 时间戳。
     */
    data class Record(
        val kind: Kind,
        val monday: LocalDate,
        val dir: Int,
        val uptimeMillis: Long,
    )

    /** 总开关（volatile；false 时入口即返回，打点可整体关闭）。 */
    @Volatile
    var enabled: Boolean = true

    private val lock = Any()
    private val records = ArrayDeque<Record>()

    /** 越阈提交打点（`release()` 方向分支内、`weekOffset += dir` 同轮调用）。 */
    fun onCommit(dir: Int, monday: LocalDate) {
        if (!enabled) return
        val at = SystemClock.uptimeMillis()
        record(Record(Kind.COMMIT, monday, dir, at))
        Log.d(TAG, "commit dir=$dir monday=$monday at=${at}ms")
    }

    /** 周页节点组合打点（`remember` 无键初始化器；返回值供调用点持有，避免空表达式）。 */
    fun onPageInstance(monday: LocalDate): Int {
        if (!enabled) return 0
        val at = SystemClock.uptimeMillis()
        record(Record(Kind.PAGE_INSTANCE, monday, 0, at))
        Log.d(TAG, "page instance monday=$monday at=${at}ms")
        return 1
    }

    /** 周页主体执行打点（`SideEffect`；主体被跳过的重组轮不触发）。 */
    fun onPageBody(monday: LocalDate) {
        if (!enabled) return
        val at = SystemClock.uptimeMillis()
        record(Record(Kind.PAGE_BODY, monday, 0, at))
        Log.d(TAG, "page body monday=$monday at=${at}ms")
    }

    /** 当前记录快照（复制；测试与诊断读取用）。 */
    fun snapshot(): List<Record> = synchronized(lock) { records.toList() }

    /** 清空记录（测试隔离用）。 */
    fun reset() {
        synchronized(lock) { records.clear() }
    }

    private fun record(r: Record) {
        synchronized(lock) {
            records.addLast(r)
            while (records.size > MaxRecords) records.removeFirst()
        }
    }
}
