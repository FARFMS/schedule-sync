package com.schedulesync.app.ui.schedule

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.ScheduleSyncTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 条3 U5 §3.1 诊断钉：课表页（WeekGrid 单页）语义节点构成的**真实计数**。
 *
 * 诊断口径（对应 Perfetto 定位：`checkForSemanticsChanges` / `getAllUncoveredSemanticsNodesToIntObjectMap`
 * 走的是 **unmerged 语义树**——字节码取证见交卷报告 §3.1）：
 * 遍历 unmerged 树，按「文本节点 / 测试锚点节点（testTag）/ 滚动节点 / 其它」分类计数。
 *
 * 断言两件事：
 * 1. **构成不变式**（网格结构的语义学表达）：格子锚点 = 11×7、滚动容器 = 1、无横向滚动；
 * 2. **节点预算**（U5 优化目标）：单页语义节点总数与文本节点数不得超过预算——
 *    预算值 < 优化前实测值，优化未落地即红（突变可复现）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WeekGridSemanticsBudgetTest {
    @get:Rule
    val rule = createComposeRule()

    /** 非课表时刻（03:00）→ 红线不画，计数稳定。 */
    private var clockState = mutableStateOf(
        Clock.fixed(Instant.parse("2026-09-28T03:00:00Z"), ZoneOffset.UTC),
    )

    private fun setGrid(courses: List<CourseEntity> = emptyList()) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                WeekGrid(
                    courses = courses,
                    today = LocalDate.of(2026, 9, 28),
                    displayMonday = LocalDate.of(2026, 9, 28),
                    clock = clockState.value,
                    onTapCourse = {},
                    onTapEmpty = { _, _ -> },
                    onDragCommit = { _, _, _ -> },
                    onDragStart = {},
                )
            }
        }
        rule.waitForIdle()
    }

    /** 分类计数结果。[cells] = 格子锚点（`grid_cell_*`）数量。 */
    private data class Census(
        val total: Int,
        val text: Int,
        val tagged: Int,
        val scroll: Int,
        val other: Int,
        val cells: Int,
    )

    /**
     * 走 unmerged 语义树逐节点分类——与 Compose a11y 委托
     * `getAllUncoveredSemanticsNodesToIntObjectMap` 同源（其字节码取 unmergedRoot）。
     */
    private fun census(): Census {
        val root = rule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val all = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            all.add(n)
            n.children.forEach { walk(it) }
        }
        walk(root)
        var text = 0
        var tagged = 0
        var scroll = 0
        var cells = 0
        for (n in all) {
            val cfg = n.config
            if (cfg.contains(SemanticsProperties.Text)) text++
            if (cfg.contains(SemanticsProperties.TestTag)) {
                tagged++
                val tag = cfg[SemanticsProperties.TestTag]
                if (tag.startsWith(GridCellTag)) cells++
            }
            if (cfg.contains(SemanticsActions.ScrollBy)) scroll++
        }
        val anchored = all.count {
            it.config.contains(SemanticsProperties.TestTag) || it.config.contains(SemanticsProperties.Text) ||
                it.config.contains(SemanticsActions.ScrollBy)
        }
        return Census(all.size, text, tagged, scroll, all.size - anchored, cells)
    }

    /**
     * 逐节点清单（诊断输出用）：按「锚点类型 → testTag 前缀 / 文本首 12 字 / 布局类名」聚合计数，
     * 用于回答 §3.1「哪些组合产生了语义节点、是否重复」。
     */
    private fun inventory(): List<String> {
        val root = rule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val all = ArrayList<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            all.add(n)
            n.children.forEach { walk(it) }
        }
        walk(root)
        val counts = LinkedHashMap<String, Int>()
        for (n in all) {
            val cfg = n.config
            val key = when {
                cfg.contains(SemanticsProperties.TestTag) -> {
                    val tag = cfg[SemanticsProperties.TestTag]
                    if (tag.startsWith(GridCellTag)) "testTag:grid_cell_*" else "testTag:$tag"
                }
                cfg.contains(SemanticsProperties.Text) ->
                    "text:" + cfg[SemanticsProperties.Text].joinToString("|") { it.text }.take(12)
                cfg.contains(SemanticsActions.ScrollBy) -> "scroll"
                else -> "无锚点:" + n::class.java.simpleName
            }
            counts[key] = (counts[key] ?: 0) + 1
        }
        return counts.map { (k, v) -> "$v × $k" }
    }

    private fun course(id: Long, name: String, day: Int, ps: Int, pe: Int, colorIndex: Int, location: String? = null) =
        CourseEntity(
            id = id, name = name, teacher = null, location = location, note = null,
            dayOfWeek = day, periodStart = ps, periodEnd = pe,
            weekKind = "every", weekStart = null, weekEnd = null,
            colorIndex = colorIndex, colorLocked = false,
            term = "2026秋", source = "local", lastModified = "2026-09-28T00:00:00Z",
        )

    @Test
    fun `单页语义节点构成诊断 - 分类计数与构成不变式`() {
        setGrid()
        val c = census()
        // 诊断输出（交卷报告 §3.1 引用同一批数字）
        println(
            "[U5诊断] 空课表单页 unmerged：total=${c.total} text=${c.text} " +
                "testTag=${c.tagged} scroll=${c.scroll} 布局=${c.other} cells=${c.cells}",
        )
        println("[U5诊断] 构成清单：\n  " + inventory().joinToString("\n  "))

        // 构成不变式：网格结构的语义学表达（优化不得改动这些锚点）。
        // 注：LazyColumn 只组合视口内行 → 格子锚点按「行 × 7 天」成组出现，非固定 77。
        assertTrue("格子锚点须按 7 天整行成组（实际 ${c.cells}）", c.cells > 0 && c.cells % 7 == 0)
        assertTrue("视口内至少 6 个节次行的格子（实际 ${c.cells / 7} 行）", c.cells / 7 in 6..11)
        assertEquals("滚动容器恰 1 个（A-03/T4 纵滚钉）", 1, c.scroll)
        // 构成下限 = 列头 14（7×周X+M/d）+ 时间列每行 2（节号 + 起止合并块，U5 后）× 视口行数 ≥6
        // + 通栏 1 = 14+12+1 = 27；取 25 留余量。突变（如列头日期 Text 缺失）跌破即红。
        assertTrue(
            "文本节点须 ≥ 25（列头 14 + 时间列节号/起止块 + 通栏文本的下限，缺即渲染丢文本）：${c.text}",
            c.text >= 25,
        )
        assertTrue(
            "无语义锚点的纯布局节点恰为语义根 1 个（其余节点须全带 testTag/文本/滚动锚点）：" +
                "${c.other}/${c.total}",
            c.other == 1,
        )
    }

    @Test
    fun `单页文本节点预算 - 优化后不得超预算`() {
        setGrid(
            courses = listOf(
                course(7, "高等数学", 1, 3, 3, 0, "教301"),
                course(8, "大学英语", 2, 5, 6, 1),
            ),
        )
        val c = census()
        println(
            "[U5 诊断] 带课单页 unmerged 语义节点：total=${c.total} text=${c.text} " +
                "testTag=${c.tagged} scroll=${c.scroll} other=${c.other}",
        )
        // 文本预算（起/止合并落地后上限；优化前实测 39 → 此处先红后绿）
        assertTrue("单页文本语义节点 ${c.text} 须 ≤ 34（U5 文本节点预算）", c.text <= 34)
    }

    @Test
    fun `单页语义节点总数预算 - 优化后不得超预算`() {
        setGrid(
            courses = listOf(
                course(7, "高等数学", 1, 3, 3, 0, "教301"),
                course(8, "大学英语", 2, 5, 6, 1),
            ),
        )
        val c = census()
        // 总数预算（节点树精简 + 文本合并落地后上限；优化前实测 94 → 此处先红后绿）
        assertTrue("单页语义节点总数 ${c.total} 须 ≤ 88（U5 节点预算）", c.total <= 88)
    }
}
