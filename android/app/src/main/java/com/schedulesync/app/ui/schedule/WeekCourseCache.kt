package com.schedulesync.app.ui.schedule

import com.schedulesync.app.data.CourseEntity

/**
 * 周课表预存缓存（条 3 / §10.2 用户要求「提前预存前后近 n 周、严格防止缓存溢出、
 * 不能占用过多缓存」）。
 *
 * - **硬上限 = [MaxCachedWeeks] = 5（当前周 ±2）**：覆盖翻页三页窗口（早/当/晚）+ 前后各
 *   一档预取，5 档即封顶——硬编码常量，超出立即 LRU 逐出最旧条目，条目数恒 ≤5、
 *   无界增长不可能（KDoc 取 5 的理由：再大只增加占用，翻页跨度永远是 ±1 邻页）。
 * - **失效（正确性红线，优先于性能）**：以 courses 列表**引用身份**为版本锚——Room 查询 /
 *   编辑 / 删除 / 配对同步覆盖任何变更都会发出新 List 实例 → 整表清空重算，
 *   绝不返回陈旧课表；列表引用未变则内容未变（应用内不存在原地修改该列表的路径）。
 * - **占用**：只存已过滤结果的**引用**，不复制 CourseEntity——5 条 ×（列表头 + 每周可见
 *   课程引用 8B）≈ 数百字节量级，课表对象本身共享既有内存。
 * - **成本**：命中/写入/淘汰均 O(1)；`visibleInWeek` 本身是微秒级 filter+sort（真机取证），
 *   本缓存定位是「翻周直接命中」的预存通路，不是瓶颈项。
 * - 线程：组合期主线程 + warm 的 LaunchedEffect（主线程）调用；synchronized 只是防御，
 *   无竞争时为无竞争锁开销（O(1)）。
 */
internal object WeekCourseCache {
    /** 硬上限：预存窗口 = 当前周 ±2（当前周与前后各两档），超出即逐出最旧。 */
    const val MaxCachedWeeks = 5

    private val lock = Any()
    private var source: List<CourseEntity>? = null

    /** access-order（true）→ get 也算访问 → 天然 LRU；超上限逐出 eldest。 */
    private val entries =
        object : LinkedHashMap<Int, List<CourseEntity>>(8, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<Int, List<CourseEntity>>,
            ): Boolean = size > MaxCachedWeeks
        }

    /**
     * 取第 [weekNumber] 周的可见课程：命中直接返回预存引用；[courses] 引用变化先整表失效
     * 再重算（陈旧红线）。非正周次（开学前）与 [visibleInWeek] 同语义返回空表、不入表。
     */
    fun visible(courses: List<CourseEntity>, weekNumber: Int): List<CourseEntity> {
        if (weekNumber <= 0) return emptyList()
        synchronized(lock) {
            if (courses !== source) {
                entries.clear()
                source = courses
            }
            entries[weekNumber]?.let { return it }
            val fresh = visibleInWeek(courses, weekNumber)
            entries[weekNumber] = fresh
            return fresh
        }
    }

    /**
     * 提前预存 [centerWeek]±2 窗口（翻周时直接命中）；返回本次处理的正周次数量——
     * 已命中预存的周同样计数、非正周次（开学前）跳过不计（与实现逐行同口径）。
     * O(5×filter)、微秒级，单次调用不构成帧成本。
     */
    fun warm(courses: List<CourseEntity>, centerWeek: Int): Int {
        var warmed = 0
        for (delta in -2..2) {
            val w = centerWeek + delta
            if (w <= 0) continue
            visible(courses, w)
            warmed++
        }
        return warmed
    }

    /** 诊断/测试：当前条目数（恒 ≤[MaxCachedWeeks]）。 */
    fun size(): Int = synchronized(lock) { entries.size }

    /** 测试隔离：整表清空并丢弃版本锚。 */
    fun clear() {
        synchronized(lock) {
            entries.clear()
            source = null
        }
    }
}
