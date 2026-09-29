package com.schedulesync.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.schedulesync.app.design.DesignTokens
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.design.TabIcons
import com.schedulesync.app.design.relativeLuminance
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T-03 §3.9 底部三页签的可回归断言（真机 T3 之外的 JVM 侧证据）。
 *
 * 覆盖评审重点「48dp 实测；Login 豁免行是否原样」与 §3.9 六条：
 * - 48dp 命中（A-08）与相邻命中区 ≥8dp 间隙；
 * - 图标 24dp + 标签双编码（A-16），图标几何须真在 viewport 内且撑满网格（非空盒；
 *   Robolectric 下 captureToImage/View.draw 都拿不到像素，故走结构断言）；
 * - M8 按下态：底色加深 8%（函数级断言 + 源码接线断言）；
 * - P29：重点页签重复点选不震动；切到其它页恰好一次 LIGHT；
 * - P40 豁免行：Login 门在场时页签点了不切页、不解门、不震动（控制组证明该页签确实可点）；
 * - P30：内容 overlay 期间页签可点（切页并关掉非 Login overlay）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TabBarTest {
    @get:Rule
    val rule = createComposeRule()

    /**
     * px → dp 换算用的 density：读 `rule.density`（ComposeTestRule 提供），不在组合期写字段——
     * 评审 Minor#4：原「组合期内给 `var density` 赋值」是副作用进 composition，配置变更不重读。
     */
    private val density: Float
        get() = rule.density.density

    private fun dp(px: Float): Float = px / density

    private fun dp(px: Int): Float = px / density

    private fun setBar() {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) { MainScreen(AppState()) }
        }
        rule.waitForIdle()
    }

    // ---------- A-08：48dp 触控命中 ----------

    @Test
    fun `each tab touch target is at least 48dp tall and wide`() {
        setBar()
        for (label in listOf("课表", "空闲", "设置")) {
            val n = rule.onNodeWithText(label).fetchSemanticsNode()
            assertTrue(
                "[$label] 命中高 ${dp(n.size.height)}dp 须 ≥48dp（A-08 / §3.9.1）",
                dp(n.size.height) >= 48f - 0.5f,
            )
            // 评审 Minor#3 的「48dp 下限」须单独钉死：heightIn(min) 生效后，节点高 = max(min, 内容)，
            // 而本环境内容天然 ≥48dp（实测 56–64dp），把 min 改小数值断言仍绿 → 源码钉住 heightIn(min=48.dp)
            assertTrue(
                "48dp 下限由 heightIn(min = 48.dp) 承担（数值断言会被内容高度掩盖）",
                mainScreenSource().contains(".heightIn(min = 48.dp)"),
            )
            assertTrue(
                "[$label] 命中宽 ${dp(n.size.width)}dp 须 ≥48dp",
                dp(n.size.width) >= 48f - 0.5f,
            )
        }
    }

    @Test
    fun `adjacent tab targets keep at least 8dp gap`() {
        setBar()
        val nodes = listOf("课表", "空闲", "设置").map {
            rule.onNodeWithText(it).fetchSemanticsNode()
        }
        for (i in 0 until nodes.size - 1) {
            val gapPx = nodes[i + 1].positionInRoot.x - (nodes[i].positionInRoot.x + nodes[i].size.width)
            assertTrue(
                "页签 ${i} 与 ${i + 1} 的间隙 ${dp(gapPx)}dp 须 ≥8dp（ux-guidelines Touch）",
                dp(gapPx) >= 8f - 0.5f,
            )
        }
    }

    // ---------- A-16 / §3.9.4：图标 + 文字双编码 ----------

    @Test
    fun `each tab shows a 24dp icon beside its label`() {
        setBar()
        val pairs = listOf(
            "课表" to "tab_icon_schedule",
            "空闲" to "tab_icon_free",
            "设置" to "tab_icon_settings",
        )
        for ((label, tag) in pairs) {
            val icon = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            assertTrue(
                "[$label] 图标高 ${dp(icon.size.height)}dp 须为 24dp（§3.9.4 Consistent Icon Sizing）",
                kotlin.math.abs(dp(icon.size.height) - 24f) <= 0.5f,
            )
            // 双编码：标签文字必须同时在
            val pill = rule.onNodeWithText(label).fetchSemanticsNode()
            val labelText = rule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()

            // §3.9.1 标签垂直居中且内容不越出 48dp 命中区（0.5dp 容差 = 字形行盒的亚像素余量）
            val tol = 0.5f * density
            val pillTop = pill.positionInRoot.y
            val pillBottom = pillTop + pill.size.height
            val iconTop = icon.positionInRoot.y
            val labelTop = labelText.positionInRoot.y
            val labelBottom = labelTop + labelText.size.height
            assertTrue("[$label] 图标不得越出胶囊顶（$iconTop < $pillTop）", iconTop >= pillTop - tol)
            assertTrue("[$label] 标签不得越出胶囊底（$labelBottom > $pillBottom）", labelBottom <= pillBottom + tol)
            assertTrue(
                "[$label] 图标与标签须相邻不重叠",
                iconTop + icon.size.height <= labelTop + tol,
            )
        }
    }

    @Test
    fun `tab icons carry real glyph geometry inside the viewport`() {
        setBar()                                   // 顺带确认三个图标在组合期能被 TabBar 取到
        val icons = mapOf(
            "calendar_view_week" to TabIcons.CalendarViewWeek,
            "free_cancellation" to TabIcons.FreeCancellation,
            "settings" to TabIcons.Settings,
        )
        for ((name, v) in icons) {
            assertEquals("[$name] viewport = Material Symbols 网格 960", 960f, v.viewportWidth, 0f)
            assertEquals("[$name] viewport 高 960", 960f, v.viewportHeight, 0f)
            assertEquals("[$name] 根下仅一层平移组", 1, v.root.size)
            val group = v.root[0] as VectorGroup
            assertEquals(
                "[$name] Y 平移 960（viewBox `0 -960 960 960` → 0..960，否则整枚图标落在 viewport 外）",
                960f,
                group.translationY,
                0f,
            )
            val paths = group.filterIsInstance<VectorPath>()
            assertEquals("[$name] 组内一条路径", 1, paths.size)
            val nodes = paths[0].pathData
            assertTrue("[$name] 路径节点 ${nodes.size} 须 ≥10（禁止空盒）", nodes.size >= 10)
            val bounds = PathParser().addPathNodes(nodes).toPath().getBounds()
            assertTrue(
                "[$name] 图形跨度 ${bounds.width}×${bounds.height}（960 网格）须 ≥400（真字形，非空盒）",
                bounds.width >= 400f && bounds.height >= 400f,
            )
            assertTrue(
                "[$name] 原始坐标须落在 viewBox 内：$bounds",
                bounds.left >= -1f && bounds.right <= 961f && bounds.top >= -961f && bounds.bottom <= 1f,
            )
        }
    }

    // ---------- M8 按下态 ----------

    @Test
    fun `press overlay deepens the ground by 8 percent - M8`() {
        val onSurface = DesignTokens.Light.textPrimary
        val surface = DesignTokens.Light.bgCard
        assertEquals("静止零叠加", 0f, tabPressedOverlay(onSurface, 0f).alpha, 0f)
        // Color 分量按 8bit 存储：0.08 → 20/255 = 0.0784，故留 0.002 容差
        assertEquals("按下终值 8%（§3.9 底色加深 8%）", TabPressAlpha, tabPressedOverlay(onSurface, 1f).alpha, 0.002f)
        assertEquals("渐入过半 4%（100ms tween 的中间帧）", 0.04f, tabPressedOverlay(onSurface, 0.5f).alpha, 0.002f)

        // 亮主题字面语义：8% 墨色盖在 bgCard 上 ≈ 每通道 ×0.92（= 加深 8%）
        val pressed = over(tabPressedOverlay(onSurface, 1f), surface)
        assertEquals(surface.red * 0.92f, pressed.red, 0.015f)
        assertEquals(surface.green * 0.92f, pressed.green, 0.015f)
        assertEquals(surface.blue * 0.92f, pressed.blue, 0.015f)
        assertTrue(
            "按下后亮度须下降（${surface.relativeLuminance()} → ${pressed.relativeLuminance()}）",
            pressed.relativeLuminance() < surface.relativeLuminance(),
        )

        // 暗主题也必须“可见地变”（叠加层取 onSurface；纯黑 8% 在 #1C1C1E 上只差 ~2/255，肉眼不可见）。
        // 评审 Important#1：原「相对亮度不相等」是浮点精确不等，对「改回纯黑叠加」的退化完全不敏感
        // （纯黑叠加后亮度确实变了 → 照样通过），故换成量化阈值：onSurface@8% 实测任一通道 +17/255、
        // 亮度 +0.0147；阈值取 10/255 与 0.01（纯黑退化实测 2/255、0.00129 → 两条阈值各自判红）。
        val darkBase = DesignTokens.Dark.bgCard
        val darkPressed = over(tabPressedOverlay(DesignTokens.Dark.textPrimary, 1f), darkBase)
        val lumShift = abs(darkPressed.relativeLuminance() - darkBase.relativeLuminance())
        assertTrue(
            "暗主题按下态相对亮度须变化 ≥0.01（可见反馈；纯黑 8% 退化实测 0.00129 判红），实际 $lumShift",
            lumShift >= 0.01,
        )
        val channelShift = maxOf(
            abs(darkPressed.red - darkBase.red),
            abs(darkPressed.green - darkBase.green),
            abs(darkPressed.blue - darkBase.blue),
        )
        assertTrue(
            "暗主题按下态任一通道须变化 ≥10/255（可见反馈），实际 ${channelShift * 255f}/255",
            channelShift >= 10f / 255f,
        )
    }

    /** src 叠加到不透明底 dst 上（测试侧的合成，等价于第二层 background）。 */
    private fun over(src: Color, dst: Color): Color {
        val a = src.alpha
        return Color(
            red = src.red * a + dst.red * (1 - a),
            green = src.green * a + dst.green * (1 - a),
            blue = src.blue * a + dst.blue * (1 - a),
            alpha = 1f,
        )
    }

    // ---------- 源码级：P40 豁免行原样 + P29 不补震动（评审重点） ----------

    @Test
    fun `tab click keeps the login exemption line verbatim and adds no haptic`() {
        val src = mainScreenSource()
        // 评审 Minor#2：豁免行/go() 断言原先落在全文件作用域——同测试已切出 tabBar 子串，
        // 必须用它，否则 MainScreen 其它位置出现同串也会误判为「页签点选里有」。
        val tabBar = src
            .substringAfter("private fun TabBar(")
            .substringBefore("/** 指示 chip")
        assertTrue("TabBar 须在场（下面几条断言才有意义）", tabBar.isNotEmpty() && tabBar.length < src.length)
        assertTrue(
            "P40 豁免行必须一字不动地留在页签点选里（TabBar 段内）",
            tabBar.contains("if (state.overlay != null && state.overlay !is Overlay.Login) state.close()"),
        )
        assertTrue("页签点选仍走 state.go(p)（TabBar 段内）", tabBar.contains("state.go(p)"))

        assertFalse(
            "P29：TabBar 不得自带 haptic——震动只经 AppState.go 的「切到其它页」打",
            tabBar.contains("hapticSink"),
        )
        assertTrue("M8 按下态接线（底色叠加）", tabBar.contains("tabPressedOverlay(onSurface, pressT)"))
        assertTrue("M8 时长 100ms", tabBar.contains("tween(100"))
    }

    /** 从测试工作目录向上找 MainScreen.kt（Gradle 测试工作目录为模块目录，仓库层级未知时兜底）。 */
    private fun mainScreenSource(): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            val rel = "src/main/java/com/schedulesync/app/ui/MainScreen.kt"
            listOf(java.io.File(dir, rel), java.io.File(dir, "app/$rel")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 MainScreen.kt（工作目录 ${java.io.File(".").absolutePath}）")
    }

    // ---------- P29 / §3.9.5：震动 ----------

    @Test
    fun `re tap on the current tab fires no haptic while a switch fires LIGHT once`() {
        val fired = mutableListOf<HapticLevel>()
        val state = AppState()
        state.hapticSink = { fired.add(it) }
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) { MainScreen(state) }
        }
        rule.waitForIdle()

        rule.onNodeWithText("课表").performClick()          // 当前页重复点选（P29 明文例外）
        assertEquals("P29：重点页签重复点选不得震动", emptyList<HapticLevel>(), fired)
        assertEquals(Page.Schedule, state.page)

        rule.onNodeWithText("设置").performClick()          // 切到其它页
        assertEquals("切页恰好一次 LIGHT", listOf(HapticLevel.LIGHT), fired)
        assertEquals(Page.Settings, state.page)

        rule.onNodeWithText("设置").performClick()          // 再点已选页签
        assertEquals("P29：已选页签再点仍不得震动", listOf(HapticLevel.LIGHT), fired)
        assertEquals(Page.Settings, state.page)
    }

    // ---------- P40 豁免行（Login 门） ----------

    @Test
    fun `login gate keeps tab taps inert while the bar stays reachable`() {
        val fired = mutableListOf<HapticLevel>()
        val state = AppState(initialOverlay = Overlay.Login)
        state.hapticSink = { fired.add(it) }
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) { MainScreen(state) }
        }
        rule.waitForIdle()

        rule.onNodeWithText("设置").performClick()
        assertEquals("Login 门在场页签不得切换下层页面", Page.Schedule, state.page)
        assertEquals("Login 门在场页签不得触达 close（豁免行）", Overlay.Login, state.overlay)
        assertEquals(emptyList<HapticLevel>(), fired)

        // 控制组：解门后同一坐标必须点得到页签（否则上面的断言是空转）
        state.dismissGate()
        rule.waitForIdle()
        rule.onNodeWithText("设置").performClick()
        assertEquals("控制组：解门后页签须可点", Page.Settings, state.page)
        assertEquals(listOf(HapticLevel.LIGHT), fired)
    }

    // ---------- P30：overlay 期间页签可点 ----------

    @Test
    fun `tab tap during a content overlay switches page and closes overlay`() {
        val state = AppState(initialOverlay = Overlay.CourseDetail(courseId = 1))
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) { MainScreen(state) }
        }
        rule.waitForIdle()

        rule.onNodeWithText("空闲").performClick()
        assertEquals("P30：overlay 期间页签可点（切页）", Page.Free, state.page)
        assertEquals("P30：非 Login overlay 顺带关闭（豁免行后半段）", null, state.overlay)
    }
}
