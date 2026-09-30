package com.schedulesync.app.ui.schedule

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.AppState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate

/**
 * 条 3 翻周打点（tag [FlipTrace.TAG]，与 StartupTrace 分开）的 Robolectric 证据：
 *
 * - **提交事件**：越阈翻周在松手 release() 当帧记一条 COMMIT（方向 + 新展示周一）；
 *   未越阈回弹不记（打点只覆盖真正发生周切换的帧）；
 * - **周页组合事件**：PAGE_INSTANCE 仅在周页节点首次组合时记（每新周恰一条），
 *   PAGE_BODY 每次周页主体执行各记一条（重组量的观测面）；
 * - **有界与可关闭**：记录条数封顶 [FlipTrace.MaxRecords]、`enabled=false` 零记录（O(1) 成本红线）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FlipTraceTest {
    @get:Rule
    val rule = createComposeRule()

    /** 2026-09-28 是周一；today 恒定、学期起始按用例注入。 */
    private val monday = LocalDate.of(2026, 9, 28)

    @Before
    fun clearTrace() {
        FlipTrace.reset()
    }

    private fun setPager(
        state: AppState = AppState(),
        termStart: LocalDate = monday.minusWeeks(1),
    ) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                SchedulePageImpl(
                    state = state,
                    courses = emptyList(),
                    lastUpdatedLabel = "—",
                    teachingWeek = 1,
                    today = monday,
                    clock = Clock.systemDefaultZone(),
                    termStartMonday = termStart,
                )
            }
        }
        rule.waitForIdle()
    }

    /** 慢速横滑（位移 [fraction] 屏宽、向左=下一周方向）。 */
    private fun slowSwipeLeft(fraction: Float = 0.5f, durationMillis: Long = 400) {
        rule.onRoot().performTouchInput {
            val y = height * 0.55f
            swipe(
                start = Offset(width - width * 0.1f, y),
                end = Offset(width - width * 0.1f - width * fraction, y),
                durationMillis = durationMillis,
            )
        }
        rule.waitForIdle()
    }

    private fun recordsOf(kind: FlipTrace.Kind): List<FlipTrace.Record> =
        FlipTrace.snapshot().filter { it.kind == kind }

    // ---------- 探针：当前实现下每次翻周的组合计数（报告取证用，主修钉随主修落地） ----------

    @Test
    fun `probe - composition counts for one crossing flip`() {
        setPager()
        FlipTrace.reset()
        slowSwipeLeft(fraction = 0.5f)     // 第 2 周 → 第 3 周
        val instances = recordsOf(FlipTrace.Kind.PAGE_INSTANCE)
        val bodies = recordsOf(FlipTrace.Kind.PAGE_BODY)
        val commits = recordsOf(FlipTrace.Kind.COMMIT)
        println(
            "PROBE commits=${commits.map { it.dir to it.monday }}" +
                " instances=${instances.map { it.monday }} bodies=${bodies.map { it.monday }}",
        )
        assertEquals("翻周恰记一次提交", 1, commits.size)
        assertEquals("提交方向 = 下一周", 1, commits.single().dir)
        assertEquals("提交后展示周一 = 2026-10-05", LocalDate.of(2026, 10, 5), commits.single().monday)
        // 探针即钉（评审 Minor#2：名字写 composition counts，断言就真的对组合计数下结论）
        assertEquals("一次越阈翻周只新建一个周页节点", 1, instances.size)
        assertEquals("一次越阈翻周只执行一个周页主体", 1, bodies.size)
        assertEquals(
            "新邻页 = 提交后的晚一页（2026-10-12）",
            listOf(LocalDate.of(2026, 10, 12)),
            instances.map { it.monday },
        )
    }

    // ---------- 提交事件 ----------

    @Test
    fun `commit record - crossing swipe logs the new week exactly once`() {
        setPager()
        FlipTrace.reset()
        slowSwipeLeft(fraction = 0.5f)
        val commits = recordsOf(FlipTrace.Kind.COMMIT)
        assertEquals("越阈翻周应恰记一条提交", 1, commits.size)
        assertEquals(FlipTrace.Kind.COMMIT, commits.single().kind)
        assertEquals(1, commits.single().dir)
        assertEquals(LocalDate.of(2026, 10, 5), commits.single().monday)
        assertTrue("打点须带单调时间戳供前后对比", commits.single().uptimeMillis > 0L)
    }

    @Test
    fun `commit record - sub threshold swipe records nothing`() {
        setPager()
        FlipTrace.reset()
        slowSwipeLeft(fraction = 0.08f)     // 8% < 25% → 回弹，不发生周切换
        assertTrue(
            "未越阈不得记录提交（打点只覆盖周切换帧）",
            recordsOf(FlipTrace.Kind.COMMIT).isEmpty(),
        )
    }

    @Test
    fun `commit record - first week edge block records no transition`() {
        setPager(termStart = monday)        // 第 1 周边界：向更早拖被挡
        FlipTrace.reset()
        rule.onRoot().performTouchInput {
            val y = height * 0.55f
            swipe(start = Offset(width * 0.1f, y), end = Offset(width * 0.6f, y), durationMillis = 400)
        }
        rule.waitForIdle()
        assertTrue(
            "边界阻挡不发生周切换 → 不得记提交",
            recordsOf(FlipTrace.Kind.COMMIT).isEmpty(),
        )
    }

    // ---------- 主修钉：翻周只新建一页、复用页主体整段跳过（增量重组） ----------

    @Test
    fun `page instance - only the entering week builds a new page node`() {
        setPager()
        FlipTrace.reset()
        slowSwipeLeft(fraction = 0.5f)     // 第 2 周 → 第 3 周
        val instances = recordsOf(FlipTrace.Kind.PAGE_INSTANCE)
        assertEquals(
            "翻周只允许新建「新邻页」一个节点（另两页跨位复用、实例不重建）：实际=$instances",
            listOf(LocalDate.of(2026, 10, 12)),
            instances.map { it.monday },
        )
    }

    @Test
    fun `page body - only the entering page body runs on a flip`() {
        setPager()
        FlipTrace.reset()
        slowSwipeLeft(fraction = 0.5f)
        val bodies = recordsOf(FlipTrace.Kind.PAGE_BODY)
        assertEquals(
            "翻周当帧只应执行新邻页主体（复用页主体整段跳过）：实际=$bodies",
            listOf(LocalDate.of(2026, 10, 12)),
            bodies.map { it.monday },
        )
    }

    // ---------- 有界 + 可关闭（O(1) 成本红线） ----------

    @Test
    fun `records bounded - buffer never exceeds MaxRecords`() {
        // 评审 Minor#1：上限用字面量断言钉死（防常量被静默放宽），注入次数与常量无关
        assertEquals("环形缓冲上限字面量 = 64", 64, FlipTrace.MaxRecords)
        val total = 88
        for (i in 0 until total) {
            FlipTrace.onCommit(dir = 1, monday = monday.plusWeeks(i.toLong()))
        }
        assertTrue(
            "记录条数须封顶（上限 ${FlipTrace.MaxRecords}）",
            FlipTrace.snapshot().size <= FlipTrace.MaxRecords,
        )
        // 封顶保留的是最近记录（打点读取关心最新翻周）
        assertEquals(
            LocalDate.of(2026, 9, 28).plusWeeks((total - 1).toLong()),
            FlipTrace.snapshot().last().monday,
        )
    }

    @Test
    fun `records disabled - enabled=false records nothing`() {
        setPager()
        FlipTrace.reset()
        FlipTrace.enabled = false
        try {
            FlipTrace.onCommit(dir = 1, monday = monday)
            slowSwipeLeft(fraction = 0.5f)
            assertTrue("关闭开关后不得留任何记录", FlipTrace.snapshot().isEmpty())
        } finally {
            FlipTrace.enabled = true
        }
    }
}
