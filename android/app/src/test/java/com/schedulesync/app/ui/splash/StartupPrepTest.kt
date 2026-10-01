package com.schedulesync.app.ui.splash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 条 11 预组装协调器 [StartupPrep] 的纯逻辑证据（JVM 快套件，无 Robolectric）：
 *
 * - **Splash 显示/收场**：等待期在场 → 完成/跳过提前收场 → 上限兜底 [SplashMaxDurationMillis]；
 * - **未登录 / 本地无课表数据跳过**（组装空表无意义，快速进登录门）；
 * - **完成度与页数上限**：整个学期 [TermWeeksBudget] 周逐周标记、窗口外不计，恒不超上限；
 * - **超时降级**：部分组装后到上限 → TIMED_OUT，已组装集合冻结（剩余周翻到时现场组合）。
 */
class StartupPrepTest {

    /** 学期起始周一（2026-09-28 是周一）；本周 = 第 1 周。 */
    private val termStart = LocalDate.of(2026, 9, 28)

    private fun prep(): StartupPrep = StartupPrep(termStartMonday = termStart)

    /** 登录 + 本地有数据的就绪组合（多数用例共用前置）。 */
    private fun ready(p: StartupPrep) {
        p.onSession(loggedIn = true)
        p.onLocalCourses(hasData = true)
    }

    // ---------- 显示 / 等待 ----------

    @Test
    fun `initial - splash shows while the session decision is still pending`() {
        val p = prep()
        assertEquals(SplashPhase.WAITING, p.phase)
        assertTrue("等待期 Splash 遮罩须在场", p.splashVisible)
        assertFalse("尚未超时不得标降级", p.degraded)
        assertTrue("未开始组装", p.assembled.isEmpty())
    }

    @Test
    fun `unknown session keeps waiting - no premature skip or assembly`() {
        val p = prep()
        p.onSession(loggedIn = null)      // bootstrap 未决
        p.onLocalCourses(hasData = true)
        assertEquals("session 未决只等待", SplashPhase.WAITING, p.phase)
        assertTrue(p.splashVisible)
        assertTrue("未定案不得开始组装", p.assembled.isEmpty())
    }

    // ---------- 跳过（未登录 / 无数据） ----------

    @Test
    fun `logged out skips preassembly at once - gate is reached fast`() {
        val p = prep()
        p.onSession(loggedIn = false)
        assertEquals("未登录即跳过", SplashPhase.SKIPPED, p.phase)
        assertFalse("跳过须收场（快速进登录门）", p.splashVisible)
        assertFalse("跳过不是超时，不标降级", p.degraded)
        assertTrue("跳过后不得组装任何页", p.assembled.isEmpty())
    }

    @Test
    fun `logged in with an empty local table skips - assembling an empty grid is pointless`() {
        val p = prep()
        p.onSession(loggedIn = true)
        p.onLocalCourses(hasData = false)
        assertEquals(SplashPhase.SKIPPED, p.phase)
        assertFalse(p.splashVisible)
        assertTrue(p.assembled.isEmpty())
    }

    @Test
    fun `data before session - the decision waits for the session`() {
        val p = prep()
        p.onLocalCourses(hasData = true)   // 数据先到、session 未决
        assertEquals("只凭数据不得开组装（未登录红线）", SplashPhase.WAITING, p.phase)
        p.onSession(loggedIn = true)
        assertEquals("登录落定后开始组装", SplashPhase.ASSEMBLING, p.phase)
        assertTrue("组装期遮罩仍在场", p.splashVisible)
    }

    @Test
    fun `logged out arriving after data still skips`() {
        val p = prep()
        p.onLocalCourses(hasData = true)
        p.onSession(loggedIn = false)
        assertEquals(SplashPhase.SKIPPED, p.phase)
        assertFalse(p.splashVisible)
        assertTrue(p.assembled.isEmpty())
    }

    // ---------- 完成度与页数上限 ----------

    @Test
    fun `assembly completes - the whole term window is marked and the splash ends undegraded`() {
        val p = prep()
        ready(p)
        assertEquals(SplashPhase.ASSEMBLING, p.phase)
        val order = assemblyOrder(termStartMonday = termStart, currentMonday = termStart)
        for (week in order) p.markAssembled(week)
        assertEquals("全学期组装完 → FINISHED", SplashPhase.FINISHED, p.phase)
        assertFalse("完成即收场", p.splashVisible)
        assertFalse("完成不是降级", p.degraded)
        assertEquals(TermWeeksBudget, p.assembled.size)
    }

    @Test
    fun `week budget - the semester window literal and the cap hold`() {
        // 字面量钉：条6 学期字典落地前的硬编码预算（防被静默放宽）
        assertEquals("学期周数预算字面量 = 20", 20, TermWeeksBudget)
        val p = prep()
        ready(p)
        // 窗口外的周不得计入（否则页数上限失效）
        p.markAssembled(termStart.minusWeeks(1))
        p.markAssembled(termStart.plusWeeks(TermWeeksBudget.toLong()))
        assertEquals("窗口外不计数", 0, p.assembled.size)
        // 重复标记只计一次
        p.markAssembled(termStart)
        p.markAssembled(termStart)
        assertEquals("重复标记去重", 1, p.assembled.size)
        assertTrue("组装集合恒不超上限", p.assembled.size <= TermWeeksBudget)
    }

    // ---------- 超时降级 ----------

    @Test
    fun `deadline mid assembly - partial set freezes and the splash degrades out`() {
        val p = prep()
        ready(p)
        val order = assemblyOrder(termStartMonday = termStart, currentMonday = termStart)
        for (week in order.take(5)) p.markAssembled(week)
        p.onDeadline()
        assertEquals("到上限仍未完成 → TIMED_OUT", SplashPhase.TIMED_OUT, p.phase)
        assertFalse("超时必须收场进程序", p.splashVisible)
        assertTrue("超时 = 降级（剩余周翻到时现场组合）", p.degraded)
        assertEquals("已组装集合冻结", 5, p.assembled.size)
        // 冻结：超时后继续标记被忽略（降级面不再变化）
        p.markAssembled(order[5])
        p.markAssembled(order[6])
        assertEquals("超时后标记不得再生效", 5, p.assembled.size)
        assertEquals(SplashPhase.TIMED_OUT, p.phase)
    }

    @Test
    fun `deadline while waiting - splash hides without any assembly`() {
        val p = prep()
        p.onDeadline()
        assertEquals(SplashPhase.TIMED_OUT, p.phase)
        assertFalse(p.splashVisible)
        assertTrue("等待期超时 = 全部现场组合", p.assembled.isEmpty())
    }

    @Test
    fun `deadline after finish is a no-op - a completed assembly is not degraded`() {
        val p = prep()
        ready(p)
        for (week in assemblyOrder(termStartMonday = termStart, currentMonday = termStart)) {
            p.markAssembled(week)
        }
        assertEquals(SplashPhase.FINISHED, p.phase)
        p.onDeadline()
        assertEquals("完成后的 deadline 不得改写终态", SplashPhase.FINISHED, p.phase)
        assertFalse(p.degraded)
    }

    @Test
    fun `marks after skip are ignored - skipped means no assembly`() {
        val p = prep()
        p.onSession(loggedIn = false)
        p.markAssembled(termStart)
        assertEquals(SplashPhase.SKIPPED, p.phase)
        assertTrue(p.assembled.isEmpty())
    }

    // ---------- 评审 I-2：Activity 重建不得重播开场遮罩 ----------

    /**
     * 重建（旋转 / 字号 / 系统深色 → `savedInstanceState != null`）时 MainActivity 以
     * `maskEnabled = freshStart`（false）重建 prep：**遮罩开关只管遮罩**——
     * 状态机推进（等待 → 组装 → 完成 / 超时降级）与完成度口径逐项不变。
     */
    @Test
    fun `recreated prep - the mask stays off while the state machine still runs`() {
        val p = StartupPrep(termStartMonday = termStart, maskEnabled = false)
        assertEquals(SplashPhase.WAITING, p.phase)
        assertFalse("重建后等待期不得显遮罩（splashVisible=false）", p.splashVisible)
        ready(p)
        assertEquals("组装照常推进（遮罩开关只管遮罩）", SplashPhase.ASSEMBLING, p.phase)
        assertFalse("重建后组装期不得显遮罩", p.splashVisible)
        for (week in assemblyOrder(termStartMonday = termStart, currentMonday = termStart)) {
            p.markAssembled(week)
        }
        assertEquals("完成度口径不受遮罩开关影响", SplashPhase.FINISHED, p.phase)
        assertEquals(TermWeeksBudget, p.assembled.size)
        // 超时 / 降级口径同样不变
        val t = StartupPrep(termStartMonday = termStart, maskEnabled = false)
        t.onDeadline()
        assertFalse("超时收场口径不变", t.splashVisible)
        assertTrue("degraded 读数不受遮罩开关影响", t.degraded)
        // 对照：首次进入（freshStart 默认放行）遮罩照常
        assertTrue("首次进入照常显遮罩（默认放行）", prep().splashVisible)
    }

    // ---------- 组装顺序（超时降级时最有用的页先组装） ----------

    @Test
    fun `assembly order - nearest week first, whole window, no duplicates`() {
        val current = termStart.plusWeeks(6)     // 第 7 周
        val order = assemblyOrder(
            termStartMonday = termStart,
            currentMonday = current,
        )
        assertEquals("顺序覆盖整个学期预算", TermWeeksBudget, order.size)
        assertEquals("当前周最先（超时降级时最有用的页先组装）", current, order.first())
        assertEquals("并列时取更早的周（确定性）", current.minusWeeks(1), order[1])
        assertEquals(current.plusWeeks(1), order[2])
        assertEquals("无重复", TermWeeksBudget, order.toSet().size)
        assertTrue(
            "全部落在学期窗口内",
            order.all { !it.isBefore(termStart) && it.isBefore(termStart.plusWeeks(TermWeeksBudget.toLong())) },
        )
        // 当前周在窗口外（学期已结束）→ 从最近的窗口边界周开始，仍全量覆盖
        val late = assemblyOrder(
            termStartMonday = termStart,
            currentMonday = termStart.plusWeeks(40),
        )
        assertEquals(TermWeeksBudget, late.size)
        assertEquals("从学期末周开始", termStart.plusWeeks((TermWeeksBudget - 1).toLong()), late.first())
    }
}
