package com.schedulesync.app.ui.schedule

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.DesignTokens
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.design.ScheduleSyncTypography
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.design.asTextOn
import com.schedulesync.app.design.contrastRatio
import com.schedulesync.app.design.scheduleSyncColorScheme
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
 * - 需求条 2（§10.2）：今日**仅列头注释**（primary 文字 + Semibold + 日期下短横线，
 *   列头底=bgPage）、**列身高亮取消**（全页今日标记恰一处）+ 红线走 nowLine、只在今日节内；
 * - A-07：课块文字按底色亮度择黑/白，≥4.5:1、不回退白字；
 * - T4：格高 ≥52dp、纵滚在场、整表无横向滚动、空格/色块 tap 手势不变式；
 * - T-05：午休/晚休通栏恒显（空课表同现 ×2）、整行不拆 7 列、锚在第 4/8 节后、
 *   高 32dp 恒比课程格矮、文字 `textPrimary` on `bgChip`（bodyMedium 居中）。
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
        // U5 等价改写：起/止两行同字阶合并为单节点（合并前为两个单行 Text 分别 assertExists），
        // 断言强度不变——精确匹配整串 "08:00\n08:45" 仍钉死起止两行文本与顺序。
        rule.onNodeWithText("08:00\n08:45").assertExists()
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

    // ---------- 需求条 2：今日仅列头注释（§10.2 逐字） ----------

    @Test
    fun `今日列头主题色文字加日期下短横线 - 列头底与普通列同 - 条2`() {
        setGrid()
        // ① 今日文字 = primary 过 §2.1.1 亮度闸门（落底 bgPage，失守降级 textSecondary）
        val expected = scheduleSyncColorScheme(
            SchedulesyncDefaults.PairColorA,
            SchedulesyncDefaults.PairColorB,
            dark = false,
        ).primary.asTextOn(DesignTokens.Light.bgPage, DesignTokens.Light.textSecondary)
        assertEquals("今日列头「周几」须取主题色 primary（闸门后）", expected, styleOf("周一").color)
        assertEquals("今日「M/d」同色", expected, styleOf("9/28").color)
        assertEquals("非今日列头保持 textSecondary", DesignTokens.Light.textSecondary, styleOf("周二").color)
        assertEquals("非今日日期同色", DesignTokens.Light.textSecondary, styleOf("9/29").color)
        assertNotEquals("今日不得退成与普通列同色（否则只剩字重与横线）", DesignTokens.Light.textSecondary, expected)

        // ② Semibold 仍只在今日（今日可识别的第二线索，不删）
        assertEquals("今日列头须 Semibold", FontWeight.SemiBold, styleOf("周一").fontWeight)
        assertNotEquals(
            "非今日列头不得 Semibold（否则第二线索只剩颜色）",
            FontWeight.SemiBold,
            styleOf("周二").fontWeight,
        )

        // ③ 日期下短横线：全页恰一条，落在今日列头内、紧贴日期下方，粗细 2dp、与日期文字同宽
        val lines = rule.onAllNodesWithTag(TodayUnderlineTag, useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertEquals("短横线只在今日列（其余 6 列没有）", 1, lines.size)
        val line = lines[0]
        val date = rule.onNodeWithText("9/28", useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("横线粗细 = 2dp", 2f, line.size.height / density, 0.5f)
        assertTrue(
            "横线须与日期文字同宽（横线 ${line.size.width}px vs 文字 ${date.size.width}px）",
            kotlin.math.abs(line.size.width - date.size.width) <= 2f,
        )
        assertTrue(
            "横线须落在日期文字正下方（间距 2dp padding）",
            line.positionInRoot.y >= date.positionInRoot.y + date.size.height,
        )
        assertTrue(
            "横线须与日期文字同列居中",
            kotlin.math.abs(
                (line.positionInRoot.x + line.size.width / 2f) -
                    (date.positionInRoot.x + date.size.width / 2f),
            ) <= 2f,
        )

        // ④ 源码钉：列头底不再加深、色走 primary 闸门、横线接线
        val header = weekGridSource().substringAfter("private fun WeekHeader")
        assertTrue(
            "今日列头色 = primary 过亮度闸门（落底 bgPage）",
            header.contains("colorScheme.primary.asTextOn(tokens.bgPage, tokens.textSecondary)"),
        )
        assertTrue("横线底色 = 同一 color 变量（primary 闸门后）", header.contains(".background(color)"))
        assertTrue(
            "横线粗细取 TodayUnderlineThickness 常量（2dp 单点收口）",
            header.contains("TodayUnderlineThickness"),
        )
        assertTrue(
            "日期与横线同组取 IntrinsicSize.Min → 横线与文字同宽",
            header.contains("Modifier.width(IntrinsicSize.Min)"),
        )
        assertFalse("列头今日底已删（列头底全列统一 bgPage）", header.contains(".background(tokens.bgCell)"))
    }

    /**
     * 列身高亮取消的行为证据：[TodayColumnTag] 现在只挂列头注释块——首帧与逐节滚动的 11 帧里
     * 每帧都恰一处、且高度不超过列头（原实现是列头 + 每行条带同 tag，行条带帧内 ≥2 处）。
     */
    @Test
    fun `今日标记只在列头不进列身 - 逐11行扫描 - 条2`() {
        setGrid()
        val rows = gridRows(breakAfter = GridBreakAnchors)

        fun todayNodes() = rule.onAllNodesWithTag(TodayColumnTag, useUnmergedTree = true)
            .fetchSemanticsNodes()

        val header = rule.onNodeWithTag(WeekHeaderTag).fetchSemanticsNode()
        fun assertHeaderOnly(where: String) {
            val nodes = todayNodes()
            assertEquals("$where：列身条带已删 → 今日标记恰一处（sticky 列头）", 1, nodes.size)
            val n = nodes[0]
            assertTrue(
                "$where：今日标记须在列头范围内（y 偏差 ${n.positionInRoot.y - header.positionInRoot.y}px）",
                kotlin.math.abs(n.positionInRoot.y - header.positionInRoot.y) <= 1f,
            )
            assertTrue(
                "$where：今日标记高 ${n.size.height}px 不得超过列头高 ${header.size.height}px（不得铺进列身）",
                n.size.height <= header.size.height + 1,
            )
        }

        assertHeaderOnly("未滚动帧")
        for (p in 1..Periods.MAX_PERIOD) {
            rule.onNode(hasScrollAction()).performScrollToIndex(rows.indexOf(GridRow.Period(p)))
            rule.waitForIdle()
            assertHeaderOnly("第 $p 节帧")
        }

        // 源码钉：列身条带与列头今日底两处高亮都已删，空格底仍与普通列同源
        val src = weekGridSource()
        assertFalse("列身今日条带已删（全源码无 matchParentSize）", src.contains("matchParentSize()"))
        assertFalse(
            "列头今日底已删（全源码无 .background(tokens.bgCell)）",
            src.contains(".background(tokens.bgCell)"),
        )
        assertEquals(
            "TodayColumnTag 只接线一处（除常量声明外仅列头）",
            1,
            src.split("testTag(TodayColumnTag)").size - 1,
        )
        assertTrue("空格底仍走 bgCell token（与普通列同一分支，A-09）", src.contains("else -> tokens.bgCell"))
        // 列身体域（WeekGrid 网格体，不含列头注释）不得再按 isToday 分叉出底色
        val body = src.substringAfter("fun WeekGrid(").substringBefore("private fun BreakRow")
        assertFalse("列身渲染不得再按 isToday 分叉出底色", body.contains("if (isToday) {"))
    }

    @Test
    fun `今日红线走 nowLine 且只在今日节内 - A18`() {
        setGrid()
        // U8 等价改写（改前：合并树查询；改后：unmerged 树）：格子 Box 加
        // semantics(mergeDescendants) 后，格内子节点在合并树里被吸收 —— 改走 unmerged 树，
        // 与语义预算钉同一口径（Perfetto 取的也是 unmerged 树），且合并树的 0 计数可能被
        // 「节点被吸收」伪装成通过，unmerged 的计数只更真：断言强度不降反升。
        assertEquals(
            "非课表时刻（03:00 档）不画红线",
            0,
            rule.onAllNodesWithTag(NowLineTag, useUnmergedTree = true).fetchSemanticsNodes().size,
        )

        clockState.value = clockAt(LocalTime.of(9, 10))      // 第 2 节 08:55-09:40 之内
        rule.waitForIdle()
        assertTrue(
            "09:10 落在第 2 节 → 今日列红线在场（60s tick 逻辑保留）",
            rule.onAllNodesWithTag(NowLineTag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
        )

        clockState.value = clockAt(LocalTime.of(12, 30))     // 午间空档 11:40-14:00
        rule.waitForIdle()
        assertEquals(
            "12:30 在午间空档 → 红线消失",
            0,
            rule.onAllNodesWithTag(NowLineTag, useUnmergedTree = true).fetchSemanticsNodes().size,
        )

        val src = weekGridSource()
        assertTrue("红线色必须消费 nowLine token", src.contains("tokens.nowLine"))
        assertFalse("不得残留硬编码红线色", src.contains("0xFFE53935"))
    }

    // ---------- A-07：课块文字色 ----------

    /**
     * U8 等价改写（改前：`styleOf("高等数学")` 直接读 Text 节点的 `TextStyle.color`；改后：
     * 课块已无 Text 节点，Canvas 不产出样式语义）—— 颜色链路分段钉：
     * ① 纯函数输出本体（黑/白按底色亮度择优；R1/I-3 起为判别断言 —— 原同式自比断言
     * `assertEquals(courseBlockTextColor(bg), fg)` 两侧同源恒真、判别力为 0，已改写）；
     * ② WeekGrid 色源接线（源码钉 `textColor = courseBlockTextColor(blockBg)`）；
     * ③ 组件内 textColor → 画笔最后一跳由 `CourseBlockCanvasTest` 钉15 组件接线钉承接（R1 补钉），
     *    工厂吃色 + 8 色板由钉8 承接。
     * 另补语义在场断言：课程信息由格子合并语义给出（contentDescription）——
     * **语义在场 ≠ 文字实际绘出**（R1/M-4 措辞：绘出与否归真机判据）。
     */
    @Test
    fun `课块文字按底色亮度择黑白 - A07`() {
        setGrid(
            courses = listOf(
                course(id = 7, name = "高等数学", day = 1, ps = 3, pe = 3, colorIndex = 0, location = "教301"),
            ),
        )
        val bg = SchedulesyncDefaults.CoursePalette[0]
        val fg = courseBlockTextColor(bg)
        // R1/I-3：此处原为 assertEquals(courseBlockTextColor(bg), fg) —— 与 fg 同源自比（恒真、
        // 零判别力）。改为择优判别断言：黑/白二择一 + 取对比度更高的一侧，错选/异色在此转红。
        assertTrue(
            "A-07 语义：课块文字须在黑/白之间择一（实测=$fg）",
            fg == Color.Black || fg == Color.White,
        )
        val other = if (fg == Color.Black) Color.White else Color.Black
        assertTrue(
            "A-07 择优：contrast(fg)=${contrastRatio(fg, bg)} 须 ≥ 另一侧=" +
                "${contrastRatio(other, bg)}",
            contrastRatio(fg, bg) >= contrastRatio(other, bg),
        )
        assertNotEquals("A-07：白字在色板上不达标，不得回退", Color.White, fg)
        assertTrue(
            "课块文字对比 ${contrastRatio(fg, bg)} 须 ≥4.5:1",
            contrastRatio(fg, bg) >= 4.5,
        )
        // 语义迁移后的课程信息在场（课名 + 地点）
        rule.onNodeWithContentDescription("高等数学，教301").assertExists()
        // 接线钉：颜色仍取 courseBlockTextColor(blockBg)，且只作为 CourseBlockCanvas 的 textColor 传入
        val src = weekGridSource()
        assertTrue(
            "课块色源不变：textColor = courseBlockTextColor(blockBg)",
            src.contains("textColor = courseBlockTextColor(blockBg)"),
        )
        assertFalse(
            "课块不得再走 Text 组件的 color 参数（组件已换 Canvas）",
            src.contains("color = courseBlockTextColor(blockBg),"),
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
        // U5 等价改写：起/止合并后为单节点两行；节号仍独立节点。
        // 高度断言不变，另用 TextLayoutResult 逐行钉死两行各有高度（比原逐节点 >0 更强）。
        val periodHeight =
            rule.onNodeWithText("1", useUnmergedTree = true).fetchSemanticsNode().size.height
        val timesNode =
            rule.onNodeWithText("08:00\n08:45", useUnmergedTree = true).fetchSemanticsNode()
        val timesHeight = timesNode.size.height
        val timesAction = timesNode.config[SemanticsActions.GetTextLayoutResult].action
        assertNotNull("起止时间节点须挂 GetTextLayoutResult 动作", timesAction)
        val results = mutableListOf<TextLayoutResult>()
        timesAction!!.invoke(results)
        assertTrue("起止时间须取到布局结果", results.isNotEmpty())
        val lineHeights = (0 until results.first().lineCount).map {
            results.first().getLineBottom(it) - results.first().getLineTop(it)
        }
        val cell = rule.onNodeWithTag(cellTag(1, 1)).fetchSemanticsNode()
        assertTrue(
            "fontScale=1.5 时格高 ${dp(cell.size.height)}dp 须 ≥ 时间列三行内容 78dp（52sp×1.5）" +
                "——否则字号放大即压邻行/串行",
            dp(cell.size.height) >= 78f - 1f,
        )
        assertTrue(
            "三行时间须各有完整高度、不被行高压扁（节号 ${dp(periodHeight)}dp、" +
                "起止两行 ${dp(timesHeight)}dp、逐行 ${lineHeights.map { dp(it) }}dp）",
            periodHeight > 0 && timesHeight > 0 && lineHeights.size == 2 && lineHeights.all { it > 0f },
        )
    }

    // ---------- T-05：休整通栏（午休 / 晚休） ----------

    /**
     * 滚到第 [afterP] 节行（行号 ≠ 节号，须按 [gridRows] 换算），返回「第 [afterP] 节格 →
     * 其下方通栏 chip → 第 [afterP]+1 节格」三节点——通栏几何断言的公共取景。
     */
    private fun breakSight(afterP: Int): Triple<SemanticsNode, SemanticsNode, SemanticsNode> {
        val rows = gridRows(breakAfter = GridBreakAnchors)
        rule.onNode(hasScrollAction()).performScrollToIndex(rows.indexOf(GridRow.Period(afterP)))
        rule.waitForIdle()
        val afterCell = rule.onNodeWithTag(cellTag(1, afterP), useUnmergedTree = true)
            .fetchSemanticsNode()
        val nextCell = rule.onNodeWithTag(cellTag(1, afterP + 1), useUnmergedTree = true)
            .fetchSemanticsNode()
        val midY = (afterCell.positionInRoot.y + afterCell.size.height + nextCell.positionInRoot.y) / 2f
        val chip = rule.onAllNodesWithTag(BreakRowTag, useUnmergedTree = true).fetchSemanticsNodes()
            .minByOrNull { c -> kotlin.math.abs(c.positionInRoot.y + c.size.height / 2f - midY) }
            ?: throw AssertionError("第 $afterP 节后无通栏 chip（T-05 恒显缺失）")
        return Triple(chip, afterCell, nextCell)
    }

    @Test
    fun `午休晚休通栏恒显且空课表也显示 - T05`() {
        setGrid(courses = emptyList())   // §3.10：空课表也显示（通栏是表格结构不是数据）
        val rows = gridRows(breakAfter = GridBreakAnchors)
        assertEquals("11 节 + 2 通栏 = 13 行", 13, rows.size)
        var maxChips = 0
        val seen = mutableSetOf<String>()
        for (i in rows.indices) {
            rule.onNode(hasScrollAction()).performScrollToIndex(i)
            rule.waitForIdle()
            maxChips = maxOf(
                maxChips,
                rule.onAllNodesWithTag(BreakRowTag, useUnmergedTree = true).fetchSemanticsNodes().size,
            )
            for (label in listOf("午休", "晚休")) {
                if (rule.onAllNodesWithText(label, useUnmergedTree = true)
                        .fetchSemanticsNodes().isNotEmpty()
                ) {
                    seen += label
                }
            }
        }
        assertEquals("须有某一帧同现 2 条通栏 chip（BreakRow×2）", 2, maxChips)
        assertEquals("午休/晚休两条文字都须渲染过", setOf("午休", "晚休"), seen)

        val src = weekGridSource()
        assertTrue(
            "行序接线须传锚点（恒显与 courses 无关）",
            src.contains("gridRows(breakAfter = GridBreakAnchors)"),
        )
        assertTrue(
            "Break 分支必须真渲染（传参已扣高，空渲染 = 2×32dp 空白，硬约束 #1）",
            src.contains("is GridRow.Break -> BreakRow(row.label)"),
        )
        assertTrue(
            "均分扣高须取自行序里的通栏数（公式含 2 通栏）",
            src.contains("rows.count { it is GridRow.Break }"),
        )
    }

    @Test
    fun `满课表下通栏仍恒显 - 与数据无关 - T05`() {
        setGrid(
            courses = listOf(
                course(id = 1, name = "高等数学", day = 1, ps = 1, pe = 4, colorIndex = 0, location = "教301"),
                course(id = 2, name = "大学英语", day = 2, ps = 5, pe = 8, colorIndex = 1),
                course(id = 3, name = "数据结构", day = 3, ps = 9, pe = 11, colorIndex = 2),
            ),
        )
        breakSight(4)
        rule.onNodeWithText("午休").assertExists()
        breakSight(8)
        rule.onNodeWithText("晚休").assertExists()
    }

    @Test
    fun `通栏整行一通到底不拆7列 - T05`() {
        setGrid()
        val (chip, _, _) = breakSight(4)
        val header = rule.onNodeWithTag(WeekHeaderTag).fetchSemanticsNode()
        assertEquals(
            "通栏宽度 = 整行宽（含时间列区域，不从第 1 天列才开始）",
            header.size.width.toFloat(),
            chip.size.width.toFloat(),
            1f,
        )
        assertEquals(
            "通栏左缘须与整行左缘对齐",
            header.positionInRoot.x,
            chip.positionInRoot.x,
            1f,
        )
        // 通栏带内不得落进任何节次格（一条就是一条，不按 7 列拆格/不与课程串行）
        val top = chip.positionInRoot.y.toFloat()
        val bottom = top + chip.size.height
        var checkedCells = 0
        for (d in 1..7) for (p in intArrayOf(4, 5)) {
            val node = runCatching {
                rule.onNodeWithTag(cellTag(d, p), useUnmergedTree = true).fetchSemanticsNode()
            }.getOrNull() ?: continue
            checkedCells++
            val cy = node.positionInRoot.y.toFloat()
            assertTrue(
                "第 $d 天第 $p 节格与通栏带重叠（通栏串行/拆列）",
                cy + node.size.height <= top + 1f || cy >= bottom - 1f,
            )
        }
        assertTrue("须实际检查过通栏带邻近的节次格（防空转）", checkedCells >= 2)
        // 同一带内只允许 1 条 chip（若按 7 列拆格，同带会出现 7 段）
        val inBand = rule.onAllNodesWithTag(BreakRowTag, useUnmergedTree = true).fetchSemanticsNodes()
            .count {
                val y = it.positionInRoot.y.toFloat()
                y < bottom && y + it.size.height > top
            }
        assertEquals("同一通栏带内只有 1 条 chip（不拆列）", 1, inBand)
    }

    @Test
    fun `通栏文字textPrimary居中且bodyMedium - T05`() {
        setGrid()
        val (chip, _, _) = breakSight(4)
        val style = styleOf("午休")
        assertEquals(
            "控制器 T-01 裁定：通栏文字须 textPrimary on bgChip",
            DesignTokens.Light.textPrimary,
            style.color,
        )
        assertNotEquals(
            "textSecondary on bgChip 实测 4.44:1 <4.5 不达标，不得用（T-01 known-below 承接本实现）",
            DesignTokens.Light.textSecondary,
            style.color,
        )
        assertEquals("字号须 bodyMedium（简报 §3.1.5 保留）", ScheduleSyncTypography.bodyMedium.fontSize, style.fontSize)
        val ratio = contrastRatio(DesignTokens.Light.textPrimary, DesignTokens.Light.bgChip)
        assertTrue("textPrimary on bgChip 对比 $ratio 须 ≥4.5:1", ratio >= 4.5)

        val text = rule.onNodeWithText("午休", useUnmergedTree = true).fetchSemanticsNode()
        val chipCx = chip.positionInRoot.x + chip.size.width / 2f
        val chipCy = chip.positionInRoot.y + chip.size.height / 2f
        val textCx = text.positionInRoot.x + text.size.width / 2f
        val textCy = text.positionInRoot.y + text.size.height / 2f
        assertTrue("文字须水平居中（偏差 ${textCx - chipCx}px）", kotlin.math.abs(textCx - chipCx) <= 3f)
        assertTrue("文字须垂直居中（偏差 ${textCy - chipCy}px）", kotlin.math.abs(textCy - chipCy) <= 3f)

        val body = weekGridSource().substringAfter("private fun BreakRow")
            .substringBefore("private fun WeekHeader")
        assertTrue("通栏底须 bgChip token", body.contains("tokens.bgChip"))
        assertTrue("通栏圆角须 R-sm(8dp)", body.contains("SchedulesyncDefaults.Radius.Sm"))
        assertTrue("通栏须整行 fillMaxWidth（不拆列）", body.contains("fillMaxWidth()"))
        assertFalse("通栏文字不得残留 textSecondary", body.contains("tokens.textSecondary"))
    }

    @Test
    fun `通栏锚在第4与第8节后且高度恒比课程格矮 - T05`() {
        setGrid()
        val gapPx = with(rule.density) { GridRowGap.toPx() }
        for (afterP in intArrayOf(4, 8)) {
            val (chip, afterCell, nextCell) = breakSight(afterP)
            assertEquals(
                "第 $afterP 节后：通栏顶须紧贴该节行行底（格底 + 行内 gap）",
                afterCell.positionInRoot.y + afterCell.size.height + gapPx,
                chip.positionInRoot.y.toFloat(),
                2f,
            )
            assertEquals(
                "第 $afterP 节后：通栏底 + 行内 gap = 下一节行行顶（无缝无叠）",
                chip.positionInRoot.y + chip.size.height + gapPx,
                nextCell.positionInRoot.y.toFloat(),
                2f,
            )
            assertEquals("通栏高须 = GridBreakHeight(32dp)", 32f, dp(chip.size.height), 1f)
            assertTrue(
                "通栏 ${dp(chip.size.height)}dp 须比课程格 ${dp(afterCell.size.height)}dp 矮（§3.1.5）",
                dp(chip.size.height) < dp(afterCell.size.height),
            )
        }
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
        // U8：两行省略语义改由 Canvas 侧承接（钉在 CourseBlockCanvasTest，本周内仍钉 §3.1.6 字面）
        assertTrue("课块绘制已切到 CourseBlockCanvas（U8 阶段1）", src.contains("CourseBlockCanvas("))
        assertTrue(
            "课块最多两行省略（§3.1.6）：CourseBlockCanvas 侧承接",
            courseBlockSource().contains("CourseBlockMaxLines = 2"),
        )
        assertTrue("列头走 stickyHeader（§3.1.3 / O3）", src.contains("stickyHeader"))
        assertTrue("行高均分由纯函数承担（§3.1.1）", src.contains("gridHeights("))
    }

    /** 同 [weekGridSource]，定位 CourseBlockCanvas.kt（U8 源码钉用）。 */
    private fun courseBlockSource(): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            val rel = "src/main/java/com/schedulesync/app/ui/schedule/CourseBlockCanvas.kt"
            listOf(java.io.File(dir, rel), java.io.File(dir, "app/$rel")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 CourseBlockCanvas.kt（工作目录 ${java.io.File(".").absolutePath}）")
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
