package com.schedulesync.app.ui.schedule

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

    // ---------- 主修钉（U4）：滑动中预组合——新邻页组合挪出松手当帧 ----------

    /**
     * 核心行为：位移越过预触发点（12.5% 屏宽）即提前组合即将翻入的远页——**松手前**
     * `page instance`/`page body` 已落盘；松手提交只补记一条 `commit`，远页跨槽平移
     * 不再重建节点/主体（组合事件在快照中的次序先于提交）。
     */
    @Test
    fun `precompose - the entering page builds while the finger is still down before commit`() {
        setPager()
        FlipTrace.reset()
        rule.onRoot().performTouchInput {
            down(Offset(width - width * 0.1f, height * 0.55f))
        }
        rule.onRoot().performTouchInput {
            moveTo(Offset(width - width * 0.1f - width * 0.3f, height * 0.55f))
        }
        rule.waitForIdle()
        assertEquals(
            "松手前（越过 12.5% 预触发点）就应组合远页节点 2026-10-12：实际=${
                recordsOf(FlipTrace.Kind.PAGE_INSTANCE).map { it.monday }
            }",
            listOf(LocalDate.of(2026, 10, 12)),
            recordsOf(FlipTrace.Kind.PAGE_INSTANCE).map { it.monday },
        )
        assertEquals(
            "松手前就应执行远页主体",
            listOf(LocalDate.of(2026, 10, 12)),
            recordsOf(FlipTrace.Kind.PAGE_BODY).map { it.monday },
        )
        assertTrue("手指未抬起 → 不得有提交记录", recordsOf(FlipTrace.Kind.COMMIT).isEmpty())

        // 抬手前把事件时钟推后 600ms：尾窗内无速度样本 → 提交只由 30% 位移驱动（口径确定）
        rule.onRoot().performTouchInput {
            advanceEventTime(600)
            up()
        }
        rule.waitForIdle()
        assertEquals("松手越阈提交恰一条", 1, recordsOf(FlipTrace.Kind.COMMIT).size)
        assertEquals(
            "快照次序 = 组合先于提交（预组合已把成本挪出松手当帧）：实际=${
                FlipTrace.snapshot().map { it.kind }
            }",
            listOf(FlipTrace.Kind.PAGE_INSTANCE, FlipTrace.Kind.PAGE_BODY, FlipTrace.Kind.COMMIT),
            FlipTrace.snapshot().map { it.kind },
        )
        assertEquals("提交后远页跨槽平移，节点不得重建", 1, recordsOf(FlipTrace.Kind.PAGE_INSTANCE).size)
        assertEquals("提交后主体不得重跑", 1, recordsOf(FlipTrace.Kind.PAGE_BODY).size)
    }

    /** 阈值下（8% < 12.5%）慢滑不预组合；松手回弹也无任何组合与提交（不白付 37ms）。 */
    @Test
    fun `precompose - a sub pretrigger drag composes nothing at all`() {
        setPager()
        FlipTrace.reset()
        slowSwipeLeft(fraction = 0.08f)     // 与既有 sub-threshold 钉同口径：8% 位移 + 低速 → 回弹
        assertTrue(
            "阈值下方全程不得预组合节点",
            recordsOf(FlipTrace.Kind.PAGE_INSTANCE).isEmpty(),
        )
        assertTrue("回弹后无主体执行", recordsOf(FlipTrace.Kind.PAGE_BODY).isEmpty())
        assertTrue("未越 25% 提交阈值 → 无提交", recordsOf(FlipTrace.Kind.COMMIT).isEmpty())
    }

    /**
     * 回弹路径 + 表窗口钉：越过预触发点（15%）但未到 25% 提交阈值 → 松手回弹、不提交；
     * 预组合页在**表窗口内**保留——期间课表数据换新 List 实例（body 重跑）不得把它逐出
     * 重建（若 retainAll 窗口漏掉预组合目标，数据变更当帧会把它踢出表 → 重新 getOrPut
     * 组合第二次节点 → 本钉 instance 计数变 2）。
     */
    @Test
    fun `precompose - the built page stays in the week table across a data swap and a rebound`() {
        var courses by androidx.compose.runtime.mutableStateOf(listOf(course(1, "初始课")))
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                SchedulePageImpl(
                    state = AppState(),
                    courses = courses,
                    lastUpdatedLabel = "—",
                    teachingWeek = 1,
                    today = monday,
                    clock = Clock.systemDefaultZone(),
                    termStartMonday = monday.minusWeeks(1),
                )
            }
        }
        rule.waitForIdle()
        FlipTrace.reset()
        rule.onRoot().performTouchInput {
            down(Offset(width - width * 0.1f, height * 0.55f))
        }
        rule.onRoot().performTouchInput {
            moveTo(Offset(width - width * 0.1f - width * 0.15f, height * 0.55f))
        }
        rule.waitForIdle()
        assertEquals(
            "越过预触发点已预组合远页",
            listOf(LocalDate.of(2026, 10, 12)),
            recordsOf(FlipTrace.Kind.PAGE_INSTANCE).map { it.monday },
        )

        // 手势按住期间 DB 发出新列表实例 → 全页主体重跑；预组合页条目须仍在表内（不重建节点）
        courses = courses + course(2, "追加课", day = 2, ps = 3)
        rule.waitForIdle()
        assertEquals(
            "数据变更不得逐出预组合页重建节点（retainAll 窗口含预组合目标）：实际=${
                recordsOf(FlipTrace.Kind.PAGE_INSTANCE).map { it.monday }
            }",
            listOf(LocalDate.of(2026, 10, 12)),
            recordsOf(FlipTrace.Kind.PAGE_INSTANCE).map { it.monday },
        )

        // 抬手前推事件时钟 600ms：尾窗速度归零 → 15% 位移不足 25% → 必回弹不提交
        rule.onRoot().performTouchInput {
            advanceEventTime(600)
            up()
        }
        rule.waitForIdle()
        assertTrue("15% < 25% → 回弹不提交", recordsOf(FlipTrace.Kind.COMMIT).isEmpty())
        assertEquals(
            "全程只组合一次（回弹清槽后不得在松手帧重建）",
            listOf(LocalDate.of(2026, 10, 12)),
            recordsOf(FlipTrace.Kind.PAGE_INSTANCE).map { it.monday },
        )
    }

    /** 第一周边界：更早方向被挡（阻尼后仍越过 12.5% 预触发点）→ 目标折 null、不预组合。 */
    @Test
    fun `precompose - the blocked earlier direction at week one builds nothing`() {
        setPager(termStart = monday)
        FlipTrace.reset()
        rule.onRoot().performTouchInput {
            down(Offset(width * 0.1f, height * 0.55f))
        }
        // 右拖 40%：撞边阻尼后 shown ≈ 13.3% 屏宽，越过 12.5% 预触发点（正是要被闸挡下的场景）
        rule.onRoot().performTouchInput {
            moveTo(Offset(width * 0.1f + width * 0.4f, height * 0.55f))
        }
        rule.waitForIdle()
        assertTrue(
            "边界挡住的方向不得预组合（该提交永远不会发生）",
            recordsOf(FlipTrace.Kind.PAGE_INSTANCE).isEmpty(),
        )
        rule.onRoot().performTouchInput {
            advanceEventTime(600)
            up()
        }
        rule.waitForIdle()
        assertTrue("边界松手无提交", recordsOf(FlipTrace.Kind.COMMIT).isEmpty())
        assertTrue("边界松手无组合", recordsOf(FlipTrace.Kind.PAGE_INSTANCE).isEmpty())
    }

    /** 课程夹具（与 VisibleInWeekTest 同构：every 周规则、当周可见）。 */
    private fun course(id: Long, name: String, day: Int = 1, ps: Int = 1) =
        com.schedulesync.app.data.CourseEntity(
            id, name, null, null, null, day, ps, ps + 1, "every", null, null,
            0, false, "2026-2", "manual", "2026-09-23T04:05:06Z",
        )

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
