package com.schedulesync.app.ui.schedule

import androidx.compose.runtime.Composable
import com.schedulesync.app.ui.splash.TermWeeksBudget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * D6 翻周候选：周页内容工厂的保留/淘汰表（access-order LRU，容量目标 10）。
 *
 * 覆盖合同要求的九类行为：
 * 1. 日期回访返回同一工厂对象；
 * 2. 真实 access-order 淘汰（最久未用者先出）；
 * 3. 命中刷新最近性；
 * 4. 超容量立即淘汰（插入返回时上界即成立）；
 * 5. 必保留（三槽 / 活跃预组合目标 / 全部 20 组装周）在任何淘汰下不被删；
 * 6. 必保留 > 容量时有效上限 = 必保留数（满预算 24），10 不叠加成新池；
 * 7. 重复日期不重复创建；
 * 8. 预留（尚未创建）不建条目、不改变淘汰顺序；存在性检查不刷新最近性；
 * 9. 接线源码钉（真实 SchedulePageImpl 走该表 + protect 通路）。
 *
 * 说明：本文件是纯 JVM 测试（不启动组合、不依赖 Robolectric）——工厂夹具只被持有与比较，
 * 从不被调用，因此不涉及节点/状态存活；真实接线与上下文最新值由 WeekPageRetentionTest 覆盖。
 */
class WeekPageContentCacheTest {

    private val base: LocalDate = LocalDate.of(2026, 9, 21)

    /** 第 n 周的周一（与生产接线同为 LocalDate 键）。 */
    private fun week(n: Long): LocalDate = base.plusWeeks(n)

    /**
     * 工厂夹具：捕获一个实例 → 每次调用都得到**新的对象**（无捕获 lambda 会被复用成单例，
     * 无法用于身份断言）；夹具从不被 invoke（本文件不进入组合）。
     */
    private fun factory(tag: Long): @Composable () -> Unit {
        val mark = Mark(tag)
        return { mark.tag }
    }

    private class Mark(val tag: Long)

    // ---------- 1 / 7：回访同对象、重复日期不重复创建 ----------

    @Test
    fun `revisit - the same date returns the identical factory object`() {
        val cache = WeekPageContentCache()
        var rebuilds = 0
        val first = cache.getOrCreate(week(3)) { rebuilds++; factory(3) }
        val second = cache.getOrCreate(week(3)) { rebuilds++; factory(3) }
        assertSame("同周回访须复用同一工厂对象（不重建）", first, second)
        assertEquals("重复日期只创建一次", 1, rebuilds)
        assertEquals(1, cache.creationCount())
    }

    @Test
    fun `distinct dates keep distinct factory objects`() {
        val cache = WeekPageContentCache()
        val a = cache.getOrCreate(week(0)) { factory(0) }
        val b = cache.getOrCreate(week(1)) { factory(1) }
        val c = cache.getOrCreate(week(-1)) { factory(-1) }
        assertNotSame(a, b)
        assertNotSame(b, c)
        assertNotSame(a, c)
        assertEquals(3, cache.size())
    }

    // ---------- 4：容量上界在插入返回时即成立 ----------

    @Test
    fun `bound - every insert returns with the capacity already satisfied`() {
        val cache = WeekPageContentCache(capacity = 3)
        val f0 = cache.getOrCreate(week(0)) { factory(0) }
        for (n in 1L..10L) {
            cache.getOrCreate(week(n)) { factory(n) }
            assertTrue(
                "第 $n 次插入返回时条目数须 ≤ 容量（实际 ${cache.size()}）",
                cache.size() <= 3,
            )
        }
        assertEquals(3, cache.size())
        assertTrue("最新插入的周须在场", cache.contains(week(10)))
        assertNotSame("容量 3：最早的 week0 应已被逐出", f0, cache.getOrCreate(week(0)) { factory(0) })
    }

    @Test
    fun `capacity ten - the eleventh distinct date evicts the least recently used`() {
        val cache = WeekPageContentCache()
        assertEquals("默认容量目标 = 10", 10, cache.capacity)
        val f0 = cache.getOrCreate(week(0)) { factory(0) }
        for (n in 1L..9L) cache.getOrCreate(week(n)) { factory(n) }
        assertEquals("容量内保留 10 档（远宽于原三槽窗口）", 10, cache.size())
        cache.getOrCreate(week(10)) { factory(10) }
        assertEquals(10, cache.size())
        assertFalse("第 11 个到期即淘汰最久未用者 week0", cache.contains(week(0)))
        assertEquals("前 11 个日期各创建一次", 11, cache.creationCount())
        assertNotSame("被淘汰后重取 = 重新创建", f0, cache.getOrCreate(week(0)) { factory(0) })
        assertEquals("重取计为第 12 次创建", 12, cache.creationCount())
    }

    // ---------- 2 / 3：真实 access-order ----------

    @Test
    fun `access order - a hit refreshes recency`() {
        val cache = WeekPageContentCache()
        for (n in 0L..9L) cache.getOrCreate(week(n)) { factory(n) }
        val w0 = cache.peek(week(0))
        assertNotNull(w0)
        var rebuilds = 0
        val hit = cache.getOrCreate(week(0)) { rebuilds++; factory(0) }
        assertSame("命中须返回同一对象", w0, hit)
        assertEquals("命中不得重建工厂", 0, rebuilds)

        cache.getOrCreate(week(10)) { factory(10) }
        assertSame("刚访问过的 week0 不得被淘汰", w0, cache.peek(week(0)))
        assertFalse("最近最少使用者 week1 才是淘汰对象", cache.contains(week(1)))
    }

    @Test
    fun `probe - peek and contains never refresh recency`() {
        val cache = WeekPageContentCache()
        for (n in 0L..9L) cache.getOrCreate(week(n)) { factory(n) }
        val w0 = cache.peek(week(0))
        assertSame("peek 须返回当前对象", w0, cache.peek(week(0)))
        assertTrue(cache.contains(week(0)))

        cache.getOrCreate(week(10)) { factory(10) }
        assertFalse(
            "存在性检查（peek/contains）不得刷新新近度：week0 仍应是最久未用者",
            cache.contains(week(0)),
        )
        assertTrue(cache.contains(week(1)))
    }

    // ---------- 5：必保留集合不被淘汰 ----------

    @Test
    fun `protected - slot precompose and the whole assembled window survive extra inserts`() {
        val cache = WeekPageContentCache()
        val slots = listOf(week(0), week(1), week(2))
        val precompose = week(20)
        val assembled = (0L until TermWeeksBudget).map { week(it) }   // 全学期 20 周
        cache.protect(slots + listOf(precompose) + assembled)

        val made = LinkedHashMap<LocalDate, @Composable () -> Unit>()
        for (w in (slots + listOf(precompose) + assembled)) {
            made[w] = cache.getOrCreate(w) { factory(w.toEpochDay()) }
        }
        assertEquals("必保留集合 21 项须全部建表", 21, made.size)
        assertEquals(21, cache.size())

        for (n in 21L..32L) cache.getOrCreate(week(n)) { factory(n) }   // 12 个未保护周

        assertEquals("必保留项一个不得淘汰", 21, cache.cachedWeeks().count { it in made })
        made.forEach { (w, f) ->
            assertSame("必保留周 $w 须保留同一工厂实例", f, cache.peek(w))
        }
        assertEquals("有效上限 = 必保留数（不得叠加容量 10）", 21, cache.size())
    }

    @Test
    fun `bound - a full budget protected set caps the table at twenty four`() {
        val cache = WeekPageContentCache()
        assertEquals(
            "满预算上界 = TermWeeksBudget + 4",
            TermWeeksBudget + 4,
            WeekPageContentCache.MaxProtectedBound,
        )
        // 生产接线的最坏情形：20 组装周 + 三槽（与组装周不同源）+ 1 活跃预组合目标 = 24
        val assembled = (0L until TermWeeksBudget).map { week(it) }
        cache.protect(assembled + listOf(week(20), week(21), week(22), week(23)))

        val made = LinkedHashMap<LocalDate, @Composable () -> Unit>()
        cache.cachedWeeks()
        for (w in assembled + listOf(week(20), week(21), week(22), week(23))) {
            made[w] = cache.getOrCreate(w) { factory(w.toEpochDay()) }
        }
        assertEquals(24, cache.size())

        for (n in 24L..33L) cache.getOrCreate(week(n)) { factory(n) }   // 10 个额外未保护周

        assertEquals("满预算下条目数恰为 24（不是 24 + 10 = 34）", 24, cache.size())
        made.forEach { (w, f) -> assertSame("满预算下必保留周不得淘汰：$w", f, cache.peek(w)) }
    }

    // ---------- 5b（R1 修复 I-1）：必保留 > 容量但工厂尚未全部创建时同样「只留必保留项」 ----------

    @Test
    fun `protected above capacity - only protected entries remain even before all protected factories exist`() {
        val cache = WeekPageContentCache()   // 容量目标 10

        // 制造「已有非保护近期条目」：protect 之前先插入若干近期周
        for (n in 100L..104L) cache.getOrCreate(week(n)) { factory(n) }
        assertEquals("预置 5 个非保护近期条目", 5, cache.size())

        // protect 大集合（24 > 容量 10），但尚未为它们创建工厂
        val bigProtected = (0L until 24L).map { week(it) }.toSet()
        cache.protect(bigProtected)
        assertEquals("protect 返回即清理全部非保护项（且不预建缺失工厂）", 0, cache.size())

        // 只为其中 2 个必保留周创建工厂
        val p0 = cache.getOrCreate(week(0)) { factory(0) }
        val p1 = cache.getOrCreate(week(1)) { factory(1) }
        assertEquals("只创建了 2 个必保留项", 2, cache.size())

        // 再插入 20 个非保护周
        for (n in 200L..219L) cache.getOrCreate(week(n)) { factory(n) }

        assertEquals(
            "必保留 > 容量且未全建表：条目只留必保留项（实际 ${cache.size()}）",
            2,
            cache.size(),
        )
        assertEquals("非必保留项一个不留", 0, cache.cachedWeeks().count { it !in bigProtected })
        assertSame("必保留对象身份不变（week0）", p0, cache.peek(week(0)))
        assertSame("必保留对象身份不变（week1）", p1, cache.peek(week(1)))
    }

    @Test
    fun `capacity - after the protected set shrinks back under capacity the access order lru resumes`() {
        val cache = WeekPageContentCache()
        val big = (0L until 24L).map { week(it) }.toSet()
        cache.protect(big)
        for (w in big) cache.getOrCreate(w) { factory(w.toEpochDay()) }
        assertEquals("独占窗口：条目只留必保留项（24）", 24, cache.size())

        val keep = week(23)
        val kept = cache.peek(keep)
        cache.protect(listOf(keep))          // 缩回 ≤ 容量
        assertEquals("缩回 ≤ 容量后按 access-order LRU 裁到 10", 10, cache.size())
        assertSame("仍必保留的周不得被裁", kept, cache.peek(keep))

        // LRU 恢复：继续插入新周仍维持容量 10（独占窗口行为不得残留）
        for (n in 30L..45L) cache.getOrCreate(week(n)) { factory(n) }
        assertEquals("缩回后条目数仍受容量 10 约束", 10, cache.size())
        assertSame("缩回后必保留项仍在", kept, cache.peek(keep))
    }

    // ---------- 8：预留与裁剪时机 ----------

    @Test
    fun `reserve - a protected date before its factory exists does not create an entry`() {
        val cache = WeekPageContentCache()
        cache.protect(listOf(week(5)))
        assertEquals("预留不得凭空建条目", 0, cache.size())
        assertFalse(cache.contains(week(5)))
        assertEquals("预留不算创建", 0, cache.creationCount())

        val f5 = cache.getOrCreate(week(5)) { factory(5) }
        for (n in 0L..12L) cache.getOrCreate(week(n)) { factory(n) }
        assertSame("先创建后插入大量未保护周：预留周仍保留同一实例", f5, cache.peek(week(5)))
        assertEquals("容量仍为 10（预留不放大容量）", 10, cache.size())
    }

    @Test
    fun `protect - shrinking the protected set trims back to the capacity on return`() {
        val cache = WeekPageContentCache()
        val many = (0L until 24L).map { week(it) }
        cache.protect(many)
        for (w in many) cache.getOrCreate(w) { factory(w.toEpochDay()) }
        assertEquals(24, cache.size())

        val keep = week(23)
        val kept = cache.peek(keep)
        cache.protect(listOf(keep))
        assertEquals("必保留集缩小 → protect 返回即裁剪到容量 10", 10, cache.size())
        assertSame("仍必保留的日期不得被裁掉", kept, cache.peek(keep))
    }

    // ---------- 9：接线源码钉（真实 SchedulePageImpl 走该表） ----------

    @Test
    fun `wiring - the week page table is an access order lru with the slot and dock windows protected`() {
        val src = schedulePageSource()
        assertTrue(
            "周页表须走保留/淘汰表并取默认容量 10（WeekPageContentCache()）",
            src.contains("remember { WeekPageContentCache() }"),
        )
        assertTrue(
            "取值须经缓存命中复用（getOrCreate，不每次重建工厂）",
            src.contains("weekCache.getOrCreate("),
        )
        assertTrue(
            "三槽/活跃预组合目标/已组装周须走进 protect（不再是整表裁剪）",
            src.contains("weekCache.protect("),
        )
        assertTrue(
            "停靠工厂须与三槽共用同一 pageContent 通路",
            src.contains("{ week: LocalDate -> pageContent(week) }"),
        )
        assertFalse(
            "不得保留旧的整表裁剪（会把保留表退化成三槽窗口）",
            src.contains("weekPages.keys.retainAll"),
        )
        assertFalse(
            "不得每次调用重建工厂（旧 getOrPut 通路）",
            src.contains("weekPages.getOrPut("),
        )
    }

    // ---------- 10（R1 修复 I-2）：静态诊断不得跨页面生命周期强持有最近 cache ----------

    /**
     * 反射只核「诊断可达性形状」：最近 cache 的静态载体不得是 `WeekPageContentCache` 类型的强引用字段，
     * 须由 [java.lang.ref.WeakReference] 承载。本断言验证的是持有形状，**不是**设备堆测量，
     * 也不证明已发生回收（弱引用允许回收）。
     */
    @Test
    fun `diagnostic - the static storage does not strongly hold the last cache`() {
        val cache = WeekPageContentCache()   // init 触发 lastCreated 记录
        assertSame("组合期 getter 须仍可读到最近 cache", cache, WeekPageContentCache.lastCreated)

        val carrierFields = diagnosticCarrierFields()
        val strongHolders = carrierFields.filter { it.type == WeekPageContentCache::class.java }
        assertTrue(
            "诊断不得由静态强引用字段直接持有最近 cache（应经 WeakReference）：" +
                strongHolders.joinToString { it.name },
            strongHolders.isEmpty(),
        )
        val weakHolders = carrierFields
            .filter { it.type == java.lang.ref.WeakReference::class.java }
            .onEach { it.isAccessible = true }
        assertTrue("诊断静态存储须由 WeakReference 载体承载", weakHolders.isNotEmpty())
        val referenced = weakHolders.mapNotNull { field ->
            val target =
                if (java.lang.reflect.Modifier.isStatic(field.modifiers)) null
                else WeekPageContentCache.Companion
            (field.get(target) as? java.lang.ref.WeakReference<*>)?.get()
        }
        assertTrue("弱引用当前须仍指向最近 cache（尚未回收）", referenced.any { it === cache })
    }

    @Test
    fun `diagnostic - reset to null clears the holder while the object stays locally reachable`() {
        val cache = WeekPageContentCache()
        assertSame(cache, WeekPageContentCache.lastCreated)
        WeekPageContentCache.lastCreated = null
        assertNull("setter 置 null 后诊断须为空", WeekPageContentCache.lastCreated)
        assertNotNull("对象仍由局部变量强可达（弱引用允许回收，但不证明已回收）", cache)
        assertEquals(0, cache.size())
    }

    /**
     * 诊断静态载体的候选字段：Companion 类实例字段（Kotlin companion 属性的落点）+ 外层类静态字段。
     */
    private fun diagnosticCarrierFields(): List<java.lang.reflect.Field> = buildList {
        addAll(WeekPageContentCache.Companion::class.java.declaredFields)
        addAll(
            WeekPageContentCache::class.java.declaredFields.filter {
                java.lang.reflect.Modifier.isStatic(it.modifiers)
            },
        )
    }

    /** 从测试工作目录向上找 SchedulePageImpl.kt（与既有守卫同法）。 */
    private fun schedulePageSource(): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            val rel = "src/main/java/com/schedulesync/app/ui/schedule/SchedulePageImpl.kt"
            listOf(java.io.File(dir, rel), java.io.File(dir, "app/$rel")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 SchedulePageImpl.kt（工作目录 ${java.io.File(".").absolutePath}）")
    }
}
