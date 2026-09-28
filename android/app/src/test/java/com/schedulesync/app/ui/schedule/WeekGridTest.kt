package com.schedulesync.app.ui.schedule

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.design.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 展示周与「今天」= 2026-09-28（周一），列头日期跨月到 10/4。 */
private val GridMonday = LocalDate.of(2026, 9, 28)

/**
 * T-04 §3.1 课表网格结构的 JVM 侧证据（Robolectric + Compose UI test）：
 *
 * - A-10：时间列「节次 + 起止两行」、列头「周几 + M/d」；
 * - O3：列头 sticky——滚动后仍钉在顶部（控制组：首行确已滚出视口）；
 * - A-18：今日第二线索（列头 Semibold + 整列 bgCell 条带）+ 红线走 nowLine、只在今日节内；
 * - A-07：课块文字按底色亮度择黑/白，≥4.5:1、不回退白字；
 * - T4：格高 ≥52dp、纵滚在场、整表无横向滚动、空格/色块 tap 手势不变式。
 *
 * 注：Robolectric 取不到像素（T-03 实测），颜色/接线类断言走「节点语义 + 源码钉」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WeekGridTest {
    @get:Rule
    val rule = createComposeRule()

    /**
     * 时钟可换（同一次 setContent 内切时刻）：默认取 [clockAt] 的 03:00 档——任何真实运行时刻
     * 都不落在节次内（节次仅 08:00-11:40 / 14:00-17:40 / 19:00-21:35），红线初始为不画。
     */
    private var clockState = mutableStateOf(clockAt(LocalTime.of(3, 0)))

    /** 组合期实测到的 fontScale（诊断注入是否真正到达 WeekGrid）。 */
    private var seenFontScale = 1f

    /**
     * 把「此刻」折算进目标时刻的注入时钟。
     *
     * 收敛注记④：`WeekGrid` 读 `LocalTime.now(clock.zone)`（系统墙钟换算到 `clock.zone`），
     * 所以注入一个偏移时区即可确定性地把红线推到目标节次内；`instant` 同时取 now，
     * 将来若改成读 `clock.instant()` 两种读法仍等价。偏移按当前时刻动态计算，测试可在任意
     * 运行时刻复现同一结果。
     */
    private fun clockAt(target: LocalTime): Clock {
        val nowUtc = LocalTime.now(ZoneId.of("UTC")).toSecondOfDay()
        var delta = target.toSecondOfDay() - nowUtc
        while (delta > 18 * 3600) delta -= 24 * 3600
        while (delta < -18 * 3600) delta += 24 * 3600
        val sign = if (delta < 0) "-" else "+"
        val abs = kotlin.math.abs(delta)
        val zone = ZoneId.of(String.format("GMT%s%02d:%02d", sign, abs / 3600, (abs % 3600) / 60))
        return Clock.fixed(Instant.now(), zone)
    }

    private val density: Float
        get() = rule.density.density

    private fun dp(px: Float): Float = px / density

    private fun dp(px: Int): Float = px / density

    private fun cellTag(day: Int, period: Int) = "${GridCellTag}_${day}_$period"

    private fun setGrid(
        courses: List<CourseEntity> = emptyList(),
        today: LocalDate = GridMonday,
        displayMonday: LocalDate = GridMonday,
        fontScale: Float = 1f,
        onTapCourse: (Long) -> Unit = {},
        onTapEmpty: (day: Int, period: Int) -> Unit = { _, _ -> },
    ) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                // 评审 Important #2：字体缩放注入点——只改 fontScale，density 不动
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                    seenFontScale = LocalDensity.current.fontScale
                    WeekGrid(
                        courses = courses,
                        today = today,
                        displayMonday = displayMonday,
                        clock = clockState.value,
                        onTapCourse = onTapCourse,
                        onTapEmpty = onTapEmpty,
                        onDragCommit = { _, _, _ -> },
                        onDragStart = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun course(
        id: Long,
        name: String,
        day: Int,
        ps: Int,
        pe: Int,
        colorIndex: Int,
        location: String? = null,
    ) = CourseEntity(
        id = id, name = name, teacher = null, location = location, note = null,
        dayOfWeek = day, periodStart = ps, periodEnd = pe,
        weekKind = "every", weekStart = null, weekEnd = null,
        colorIndex = colorIndex, colorLocked = false,
        term = "2026秋", source = "local", lastModified = "2026-09-28T00:00:00Z",
    )

    /** 取某段文字的 [TextStyle]（含 fontWeight/color 合并结果）。 */
    private fun styleOf(text: String, substring: Boolean = false): TextStyle {
        val node = rule.onNodeWithText(text, substring = substring, useUnmergedTree = true)
            .fetchSemanticsNode()
        val action = node.config[SemanticsActions.GetTextLayoutResult].action
        assertNotNull("[$text] 须挂 GetTextLayoutResult 动作", action)
        val results = mutableListOf<TextLayoutResult>()
        action!!.invoke(results)
        assertTrue("[$text] 须取到布局结果", results.isNotEmpty())
        return results.first().layoutInput.style
    }

    // ---------- A-10：时间列 / 列头信息职责 ----------

    @Test
    fun `时间列给出节次与起止时间 - A10`() {
        setGrid()
        rule.onNodeWithText("1").assertExists()
        rule.onNodeWithText("08:00").assertExists()
        rule.onNodeWithText("08:45").assertExists()
        rule.onNodeWithText("2").assertExists()
    }

    @Test
    fun `列头每列给周几配月日 - A10`() {
        setGrid()
        rule.onNodeWithText("周一").assertExists()
        rule.onNodeWithText("9/28").assertExists()
        rule.onNodeWithText("周日").assertExists()
        rule.onNodeWithText("10/4").assertExists()
    }

    // ---------- O3：列头 sticky ----------

    @Test
    fun `列头 sticky 滚动后仍钉在顶部 - O3`() {
        setGrid()
        rule.onNodeWithTag(cellTag(1, 1)).assertExists()
        val headerY0 = rule.onNodeWithTag(WeekHeaderTag).fetchSemanticsNode().positionInRoot.y

        rule.onNode(hasScrollAction()).performScrollToIndex(5)
        rule.waitForIdle()

        val headerY1 = rule.onNodeWithTag(WeekHeaderTag).fetchSemanticsNode().positionInRoot.y
        assertEquals("列头须钉在滚动容器顶部（O3 sticky）", headerY0, headerY1, 1f)
        // 控制组：首行确已滚出视口，否则上面的断言是空转
        rule.onNodeWithTag(cellTag(1, 1)).assertDoesNotExist()
    }

    // ---------- A-18：今日第二线索 ----------

    @Test
    fun `今日列第二线索 - 列头 Semibold 加整列 bgCell - A18`() {
        setGrid()
        assertEquals("今日列头须 Semibold", FontWeight.SemiBold, styleOf("周一").fontWeight)
        assertNotEquals(
            "非今日列头不得 Semibold（否则第二线索只剩颜色）",
            FontWeight.SemiBold,
            styleOf("周二").fontWeight,
        )
        assertTrue(
            "今日整列 bgCell 条带须在场（跨行连成一条底）",
            rule.onAllNodesWithTag(TodayColumnTag).fetchSemanticsNodes().isNotEmpty(),
        )
        val src = weekGridSource()
        assertTrue("列头底 bgPage 须盖住滚过的内容", src.contains("background(tokens.bgPage)"))
        assertTrue("今日条带必须铺满整格高度（源码钉）", src.contains("matchParentSize()"))
        assertTrue("今日条带底必须是 bgCell token（源码钉）", src.contains(".background(tokens.bgCell)"))
    }

    /**
     * 评审 Important #1：`isNotEmpty()` 只能证明"有条带"，证不了"11 行全有"也证不了"连续"。
     * LazyColumn 惰性组合（实测首帧仅 7 行在树），故逐节滚动遍历 11 行：
     * 每行都须被条带完整覆盖，且每帧视口内相邻段首尾相接（行间 gap 已被条带盖过）。
     */
    @Test
    fun `今日条带覆盖列头与全部11行且行间连续 - A18`() {
        setGrid()

        fun stripsNow() = rule.onAllNodesWithTag(TodayColumnTag, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .sortedBy { it.positionInRoot.y }

        // ① 未滚动帧：列头段须顶天立地（否则列头↔首行之间是断口）
        val header = rule.onNodeWithTag(WeekHeaderTag).fetchSemanticsNode()
        val hTop = header.positionInRoot.y.toFloat()
        val hBottom = hTop + header.size.height
        val frame0 = stripsNow()
        assertTrue("未滚动帧须含列头条带 + 至少一段行条带（否则连续性无从断言）", frame0.size >= 2)
        assertEquals("首段顶须对齐列头顶", hTop, frame0[0].positionInRoot.y.toFloat(), 1f)
        assertEquals(
            "列头段须盖满列头高",
            hBottom,
            frame0[0].positionInRoot.y.toFloat() + frame0[0].size.height,
            1f,
        )
        var adjacentPairs = 0
        fun assertChain(frame: List<androidx.compose.ui.semantics.SemanticsNode>, where: String) {
            for (i in 1 until frame.size) {
                val prev = frame[i - 1]
                val cur = frame[i]
                val curTop = cur.positionInRoot.y.toFloat()
                val prevBottom = prev.positionInRoot.y.toFloat() + prev.size.height
                assertTrue(
                    "$where：第 ${i + 1} 段与上一段出现 ${curTop - prevBottom}px 断口" +
                        "（行间 gap 未被条带盖住 → 条带不连续）",
                    curTop - prevBottom <= 1f,
                )
                assertEquals(
                    "$where：第 ${i + 1} 段须与上一段同列（left 错位）",
                    prev.positionInRoot.x,
                    cur.positionInRoot.x,
                )
                adjacentPairs++
            }
        }
        assertChain(frame0, "首帧")

        // ② 逐节滚动：11 行每行的今日列都须有条带，且该帧相邻段连续
        for (p in 1..Periods.MAX_PERIOD) {
            rule.onNode(hasScrollAction()).performScrollToIndex(p)
            rule.waitForIdle()
            val cell = rule.onNodeWithTag(cellTag(1, p)).fetchSemanticsNode()
            val cellTop = cell.positionInRoot.y.toFloat()
            val cellBottom = cellTop + cell.size.height
            val frame = stripsNow()
            assertTrue("滚到第 $p 节帧须含 ≥2 段条带（否则该帧连续性断言空转）", frame.size >= 2)
            assertChain(frame, "第 $p 节帧")
            assertTrue(
                "第 $p 节行的今日列条带缺失或未覆盖整行（11 行须全有条带）",
                frame.any { s ->
                    val t = s.positionInRoot.y.toFloat()
                    t <= cellTop + 1f && t + s.size.height >= cellBottom - 1f
                },
            )
        }
        assertTrue("须实际断言过相邻段连续性（防空转）", adjacentPairs >= 11)
    }

    @Test
    fun `今日红线走 nowLine 且只在今日节内 - A18`() {
        setGrid()
        assertEquals(
            "非课表时刻（03:00 档）不画红线",
            0,
            rule.onAllNodesWithTag(NowLineTag).fetchSemanticsNodes().size,
        )

        clockState.value = clockAt(LocalTime.of(9, 10))      // 第 2 节 08:55-09:40 之内
        rule.waitForIdle()
        assertTrue(
            "09:10 落在第 2 节 → 今日列红线在场（60s tick 逻辑保留）",
            rule.onAllNodesWithTag(NowLineTag).fetchSemanticsNodes().isNotEmpty(),
        )

        clockState.value = clockAt(LocalTime.of(12, 30))     // 午间空档 11:40-14:00
        rule.waitForIdle()
        assertEquals(
            "12:30 在午间空档 → 红线消失",
            0,
            rule.onAllNodesWithTag(NowLineTag).fetchSemanticsNodes().size,
        )

        val src = weekGridSource()
        assertTrue("红线色必须消费 nowLine token", src.contains("tokens.nowLine"))
        assertFalse("不得残留硬编码红线色", src.contains("0xFFE53935"))
    }

    // ---------- A-07：课块文字色 ----------

    @Test
    fun `课块文字按底色亮度择黑白 - A07`() {
        setGrid(
            courses = listOf(
                course(id = 7, name = "高等数学", day = 1, ps = 3, pe = 3, colorIndex = 0, location = "教301"),
            ),
        )
        val bg = SchedulesyncDefaults.CoursePalette[0]
        val style = styleOf("高等数学", substring = true)
        assertEquals("课块文字须由底色亮度函数决定", courseBlockTextColor(bg), style.color)
        assertNotEquals("A-07：白字在色板上不达标，不得回退", Color.White, style.color)
        assertTrue(
            "课块文字对比 ${contrastRatio(style.color, bg)} 须 ≥4.5:1",
            contrastRatio(style.color, bg) >= 4.5,
        )
    }

    // ---------- T4 判据：52dp 格高 / 纵滚 / 禁横向滚动 ----------

    @Test
    fun `纵滚在场且全表不横向滚动并满足52dp格高 - T4`() {
        setGrid()
        val cell = rule.onNodeWithTag(cellTag(1, 1)).fetchSemanticsNode()
        assertTrue(
            "格高 ${dp(cell.size.height)}dp 须 ≥52dp（A-03/T4 行高下限）",
            dp(cell.size.height) >= 52f - 0.5f,
        )

        val scrollables = rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes()
        assertTrue("课表须有纵向滚动容器（A-03：原全仓 verticalScroll 不含课表）", scrollables.isNotEmpty())
        for (n in scrollables) {
            assertTrue("滚动容器须是纵向", n.config.contains(SemanticsProperties.VerticalScrollAxisRange))
            assertFalse(
                "整表禁横向滚动（§3.1.2：切周只靠外层横滑手势）",
                n.config.contains(SemanticsProperties.HorizontalScrollAxisRange),
            )
        }
        assertFalse("源码不得出现横向滚动 API", weekGridSource().contains("horizontalScroll"))
    }

    /**
     * 评审 Important #2：时间列三行（节号 labelLarge 行高 20sp + 起/止 labelSmall 行高 16sp×2 = 52sp）
     * 在固定 52dp 行高下零余量——fontScale=1.5 时内容 78dp 必溢出（实测第三行时间被压到 0px）。
     * 断言：fontScale=1.5 时实际格高须容下 78dp 内容，且三行时间各有完整高度（不被行高压扁）。
     * （78dp 是独立口径：52sp×1.5，与实现的下限函数解耦；字阶钉在结构测试里对 ScheduleSyncTypography。）
     */
    @Test
    fun `字体放大1点5倍时行高自适应容下时间列三行 - FontScale`() {
        setGrid(fontScale = 1.5f)
        assertEquals("注入须到达 WeekGrid（否则本用例空转）", 1.5f, seenFontScale, 0.001f)
        val heights = listOf("1", "08:00", "08:45").map {
            rule.onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode().size.height
        }
        val cell = rule.onNodeWithTag(cellTag(1, 1)).fetchSemanticsNode()
        assertTrue(
            "fontScale=1.5 时格高 ${dp(cell.size.height)}dp 须 ≥ 时间列三行内容 78dp（52sp×1.5）" +
                "——否则字号放大即压邻行/串行",
            dp(cell.size.height) >= 78f - 1f,
        )
        assertTrue(
            "三行时间须各有完整高度、不被行高压扁（实测各段 ${heights.map { dp(it) }}dp）",
            heights.all { it > 0 },
        )
    }

    // ---------- 手势不变式（spec 5.3，红线） ----------

    @Test
    fun `空格点按建课与色块点按开详情仍可用 - 手势不变式`() {
        var tapped: Pair<Int, Int>? = null
        var opened: Long? = null
        setGrid(
            courses = listOf(course(id = 7, name = "高等数学", day = 1, ps = 3, pe = 3, colorIndex = 0)),
            onTapEmpty = { d, p -> tapped = d to p },
            onTapCourse = { opened = it },
        )
        rule.onNodeWithTag(cellTag(1, 1)).performClick()
        assertEquals("空格 tap = 建课（第 1 节默认 2 节）", 1 to 1, tapped)
        rule.onNodeWithTag(cellTag(1, 3)).performClick()
        assertEquals("色块 tap = 详情", 7L, opened)
    }

    @Test
    fun `拖拽建课接线与课块两行省略仍在 - 源码钉`() {
        val src = weekGridSource()
        assertTrue("长按拖拽建课手势仍在（spec 5.3）", src.contains("detectDragGesturesAfterLongPress"))
        assertTrue("拖拽累计仍走 DragCalc 像素换算", src.contains("DragCalc.periodDeltaFromPx(accPx, cellPx)"))
        assertTrue("课块最多两行省略（§3.1.6）", src.contains("maxLines = 2"))
        assertTrue("列头走 stickyHeader（§3.1.3 / O3）", src.contains("stickyHeader"))
        assertTrue("行高均分由纯函数承担（§3.1.1）", src.contains("gridHeights("))
    }

    /** 从测试工作目录向上找 WeekGrid.kt（Gradle 测试工作目录为模块目录，仓库层级未知时兜底）。 */
    private fun weekGridSource(): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            val rel = "src/main/java/com/schedulesync/app/ui/schedule/WeekGrid.kt"
            listOf(java.io.File(dir, rel), java.io.File(dir, "app/$rel")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 WeekGrid.kt（工作目录 ${java.io.File(".").absolutePath}）")
    }
}
