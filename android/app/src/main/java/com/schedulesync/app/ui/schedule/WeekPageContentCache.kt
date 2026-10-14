package com.schedulesync.app.ui.schedule

import androidx.compose.runtime.Composable
import com.schedulesync.app.ui.splash.TermWeeksBudget
import java.lang.ref.WeakReference
import java.time.LocalDate

/**
 * D6 翻周候选：**周页内容工厂**的保留/淘汰表（access-order LRU，容量目标 [TargetCapacity] = 10）。
 *
 * 与数据侧 [WeekCourseCache]（硬上限 5）是**两张互不影响的表**：本表存「周 → 可移动内容工厂
 * 对象」（`movableContentOf` 的返回值），不存课表数据。
 *
 * - **保留的是工厂对象身份**：命中即返回同一实例，翻回近期周不重新创建工厂（生产接线的
 *   `pageContent` 因此不再每次调用重建工厂）。**注意**：保留函数对象**不自动保证**未被
 *   调用期间的 Compose 节点 / `remember` 状态仍存活——节点是否保活由运行时决定，本表只保证
 *   「不再新建工厂」这一层；节点保活与真机起手尖峰均未实测，报告按此口径披露。
 * - **淘汰顺序 = access-order**（命中/插入即刷新新近度），不使用墙钟时间戳、不做时间窗判断。
 * - **容量与必保留的冲突裁定（严格口径）**：非预组装/必保留 ≤ 容量时总条目 ≤ [TargetCapacity]；
 *   当必保留集合（三槽 ∪ 活跃预组合目标 ∪ 已组装周）本身大于容量时进入**独占窗口**：公开操作
 *   （[protect]/[getOrCreate]）返回时**只留下必保留项**——既不为尚未创建工厂的必保留日期预建条目，
 *   也不残留任何非必保留的近期周。绝不为了凑 10 而删掉已组装周。生产接线下必保留数 ≤
 *   [MaxProtectedBound]（[TermWeeksBudget] + 4 = 24），故条目数恒 ≤ 24，且 10 **不**与 24
 *   叠加成新池。
 * - **必保留日期可先预留后创建**：预留只是一份日期集合，不建条目、不用 `get` 检索，因此不会
 *   改变淘汰顺序（存在性检查同样走 `containsKey`/`peek`，不刷新新近度）。
 * - **公开的插入/预留操作返回时上界即已成立**（就地裁剪，不依赖下一次重组）。
 * - 成本：命中/插入 O(1)，裁剪 O(条目数 ≤ 24)；表有界，无界增长不可能。
 */
internal class WeekPageContentCache(
    /** 容量目标（近期周页工厂保留档数）；生产接线取默认 [TargetCapacity]。 */
    val capacity: Int = TargetCapacity,
) {
    companion object {
        /** 容量目标：近期周页工厂 10 档（用户批准的 LRU 候选版主变量）。 */
        const val TargetCapacity: Int = 10

        /**
         * 必保留集合的生产上界：[TermWeeksBudget] 已组装周 + 三槽（早/当/晚）+ 活跃预组合目标
         * （同源同帧读取，重叠时更小）→ 24。本表条目数因此恒有界。
         */
        const val MaxProtectedBound: Int = TermWeeksBudget + 4

        /**
         * 最近一次组合实例化的缓存对象——仅诊断/接线核验用，生产逻辑不读取。
         *
         * **生命周期**：以 [WeakReference] 承载，静态存储**不**强持有 cache 及其工厂对象/所捕获状态，
         * 页面离开组合后本项即可被回收（弱引用允许回收，不证明已发生回收）。这与 [DockTrace]/
         * [FlipTrace] 只记录整数/小数据的记录点不同：本项记录的是**对象引用**，故取弱引用而非强引用。
         */
        @Volatile
        private var lastCreatedRef: WeakReference<WeekPageContentCache>? = null

        /** 组合期可读、测试 reset 可赋 null 的诊断 view；底层静态存储只持弱引用。 */
        var lastCreated: WeekPageContentCache?
            get() = lastCreatedRef?.get()
            set(value) {
                lastCreatedRef = value?.let { WeakReference(it) }
            }
    }

    /** access-order：命中（get）即移到队尾 → 队首恒为最近最少使用者。 */
    private val entries =
        object :
            LinkedHashMap<LocalDate, @Composable () -> Unit>(32, 0.75f, /* accessOrder = */ true) {}

    /** 必保留日期（预留 + 已创建），淘汰一律跳过。 */
    private var protectedWeeks: Set<LocalDate> = emptySet()

    private var creations: Int = 0

    init {
        lastCreated = this
    }

    /** 有效上限：容量与必保留数的较大者；仅用于必保留 ≤ 容量的常规 LRU 窗口（此时等于容量）。 */
    private val effectiveCapacity: Int
        get() = maxOf(capacity, protectedWeeks.size)

    /**
     * 取第 [week] 周的工厂：命中返回**同一实例**（并刷新新近度）；未命中才调 [create] 建一次，
     * 插入即裁剪 → 返回时条目数 ≤ [effectiveCapacity]。重复日期不会重复创建。
     */
    fun getOrCreate(week: LocalDate, create: () -> (@Composable () -> Unit)): (@Composable () -> Unit) {
        entries[week]?.let { return it }   // 命中：access-order 触碰（LRU 语义）
        val factory = create()
        creations += 1
        entries[week] = factory
        trim()
        return factory
    }

    /**
     * 设置必保留集合（三槽 / 活跃预组合目标 / 已组装周）：先预留再创建同样有效。
     * 必保留集缩小后返回时立即裁剪（不等到下一次重组）。
     */
    fun protect(weeks: Collection<LocalDate>) {
        val next = if (weeks is Set<LocalDate>) weeks else weeks.toSet()
        if (next != protectedWeeks) protectedWeeks = next
        trim()
    }

    /** 条目数（诊断/断言）。 */
    fun size(): Int = entries.size

    /** 已创建工厂的次数（诊断/断言）：每个日期至多一次 → 可核「同周不重复创建」。 */
    fun creationCount(): Int = creations

    /** 已缓存周集合（诊断）：迭代不触碰 access-order。 */
    fun cachedWeeks(): Set<LocalDate> = entries.keys.toSet()

    /** 命中探测（**不**刷新新近度、不建条目）——存在性检查用，避免无意改坏淘汰顺序。 */
    fun peek(week: LocalDate): (@Composable () -> Unit)? =
        entries.entries.firstOrNull { it.key == week }?.value

    /** 是否已缓存（不触碰淘汰顺序）。 */
    fun contains(week: LocalDate): Boolean = entries.containsKey(week)

    /** 测试隔离：整表清空并丢弃必保留集合。 */
    fun clear() {
        entries.clear()
        protectedWeeks = emptySet()
        creations = 0
    }

    /**
     * 裁剪。两种窗口：
     * 1. **必保留集合 > 容量**：独占窗口——删除**全部非必保留项**（只留必保留项）。不为尚未创建工厂的
     *    必保留日期预建条目；[protect]/[getOrCreate] 返回时该契约即已成立。
     * 2. **必保留集合 ≤ 容量**：从最近最少使用者起、跳过必保留项，直到条目数 ≤ [effectiveCapacity]。
     */
    private fun trim() {
        if (protectedWeeks.size > capacity) {
            val it = entries.keys.iterator()
            while (it.hasNext()) {
                if (it.next() !in protectedWeeks) it.remove()
            }
            return
        }
        val cap = effectiveCapacity
        if (entries.size <= cap) return
        val it = entries.keys.iterator()
        while (entries.size > cap && it.hasNext()) {
            val week = it.next()
            if (week in protectedWeeks) continue
            it.remove()
        }
    }
}
