package com.schedulesync.app.ui

import androidx.compose.animation.core.SpringSpec
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.IntOffset
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.Motion
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.schedule.GridCellTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T-08 §3.8 课程详情卡 sheet 的可回归断言（scrim + grabber + 下滑关闭镜像 + note 必显）。
 *
 * 覆盖硬约束 1/2/3/4/5/8 的 JVM 侧证据：
 * - scrim 值（Black@32%）与**层序**（压课表之上、详情卡之下）；
 * - 下滑关闭阈值判定（纯函数：>120dp 或 >800dp/s）+ 真手势越阈/回弹两向；
 * - M5 开/关同参镜像（spring(400, 1.0)）与 Motion.kt 消费接线；
 * - note 必显、grabber 12×4dp、A-09 副文案 token 化；
 * - 单 sheet：配对浮层顶掉详情卡时不得叠 scrim。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CourseDetailSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private val density: Float
        get() = rule.density.density

    private fun sampleCourse(id: Long = 1L, note: String? = "记得带计算器") = CourseEntity(
        id = id,
        name = "数据结构",
        teacher = "张老师",
        location = "教三201",
        note = note,
        dayOfWeek = 3,
        periodStart = 2,
        periodEnd = 3,
        weekKind = "every",
        weekStart = null,
        weekEnd = null,
        colorIndex = 0,
        colorLocked = false,
        term = "2026秋",
        source = "local",
        lastModified = "2026-09-28T00:00:00Z",
    )

    /** 组合主屏并等入场动画落定（详情卡开卡时 state 即在场）。 */
    private fun openSheet(
        state: AppState = AppState(initialOverlay = Overlay.CourseDetail(1L)),
        courses: List<CourseEntity> = listOf(sampleCourse()),
    ): AppState {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) { MainScreen(state, courses = courses) }
        }
        rule.waitForIdle()
        return state
    }

    /** 详情卡在场时的卡片纵坐标（layout 级 offset，拖动位移直接反映在这里）。 */
    private fun cardTop(): Float =
        rule.onNodeWithTag(DetailCardTag, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y

    /** 慢速纵向拖动（位移 [dpValue] dp、时长 400ms——速度远低于 800dp/s，纯位移判据）。 */
    private fun dragCardBy(dpValue: Float, startAtCenter: Boolean = true) {
        val distance = dpValue * density
        rule.onNodeWithTag(DetailCardTag, useUnmergedTree = true).performTouchInput {
            val startX = center.x
            val startY = if (startAtCenter) center.y else 8f
            swipe(
                start = Offset(startX, startY),
                end = Offset(startX, startY + distance),
                durationMillis = 400,
            )
        }
        rule.waitForIdle()
    }

    /** 点击（down/up，不移动）——坐标取自 [block] 给出的节点局部坐标。 */
    private fun tapAt(tag: String, x: Float, y: Float) {
        rule.onNodeWithTag(tag, useUnmergedTree = true).performTouchInput {
            down(Offset(x, y))
            advanceEventTime(60)
            up()
        }
        rule.waitForIdle()
    }

    /**
     * 同上的源码但**剥掉注释**——注释里的字面（如 A-09 注明的旧写法、M5 说明里的 spec 名）
     * 会让源码钉假绿/假红；先提交再突变的 T-07 M3 已经踩过一次。
     */
    private fun mainScreenCode(): String =
        mainScreenSource()
            .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .replace(Regex("//.*"), "")

    /** 从测试工作目录向上找 MainScreen.kt（与 TabBarTest 同法：仓库层级未知时兜底）。 */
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

    /** 出现次数（R8 守卫用：真实调用锚唯一性，剥注释后的源码上计数）。 */
    private fun countOccurrences(src: String, needle: String): Int {
        var count = 0
        var idx = src.indexOf(needle)
        while (idx >= 0) {
            count++
            idx = src.indexOf(needle, idx + needle.length)
        }
        return count
    }

    /** 提取全部 `zIndex(...)` 调用的实参文本（括号配对扫描；页层 z 上限钉用）。 */
    private fun zIndexArguments(src: String): List<String> {
        val args = mutableListOf<String>()
        var idx = src.indexOf("zIndex(")
        while (idx >= 0) {
            var depth = 0
            var end = -1
            var i = idx + "zIndex".length
            while (i < src.length) {
                when (src[i]) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) {
                            end = i
                        }
                    }
                }
                if (end >= 0) break
                i++
            }
            if (end > 0) args.add(src.substring(idx + "zIndex(".length, end))
            if (end < 0) break
            idx = src.indexOf("zIndex(", end + 1)
        }
        return args
    }

    /** 实参里的正浮点字面量（`0f`/`-1f` 合法；任何 > 0 的字面量判红）。 */
    private fun positiveFloatLiterals(arg: String): List<String> =
        Regex("-?\\d+(?:\\.\\d+)?f").findAll(arg).map { it.value }
            .filter { !it.startsWith("-") && it.removeSuffix("f").toFloat() > 0f }
            .toList()

    // ---------- 约束 2：scrim 值（Black@32%）+ 拖动联动 ----------

    @Test
    fun `scrim alpha - 32 percent base fading linearly to zero at the dismiss distance`() {
        val distance = SheetDismissDistanceDp * density
        assertEquals("§3.7.4 字面 Black@32%", 0.32f, DetailScrimAlpha, 0f)
        assertEquals("静止 = 32%", 0.32f, detailScrimAlpha(0f, distance), 1e-4f)
        assertEquals("拖到一半 = 16%（同步变浅）", 0.16f, detailScrimAlpha(distance / 2f, distance), 1e-4f)
        assertEquals("拖到阈值 = 0", 0f, detailScrimAlpha(distance, distance), 1e-4f)
        assertEquals("越阈保持 0", 0f, detailScrimAlpha(distance * 2f, distance), 1e-4f)
        assertEquals("回拖原路加深", 0.32f, detailScrimAlpha(-10f, distance), 1e-4f)
    }

    // ---------- 约束 1：下滑关闭阈值判定（纯函数） ----------

    @Test
    fun `dismiss judgement - more than 120dp or faster than 800dp per second`() {
        val d = density
        assertEquals("位移阈值 120dp 字面（§3.8）", 120f, SheetDismissDistanceDp, 0f)
        assertEquals("速度阈值 800dp/s 字面【判断】", 800f, SheetDismissVelocityDpPerS, 0f)
        val distance = SheetDismissDistanceDp * d
        val velocity = SheetDismissVelocityDpPerS * d
        assertFalse("恰好 120dp 不关（字面 >120dp）", sheetDismiss(distance, 0f, d))
        assertTrue("120dp 再多 1px 关", sheetDismiss(distance + 1f, 0f, d))
        assertFalse("恰好 800dp/s 不关", sheetDismiss(0f, velocity, d))
        assertTrue("800dp/s 再多 1px 每秒 关", sheetDismiss(0f, velocity + 1f, d))
        assertFalse("上甩（速度为负）不关", sheetDismiss(0f, -velocity * 2f, d))
        assertTrue("小位移 + 快甩 = 关（速度判据兜住纯甩动）", sheetDismiss(distance * 0.3f, velocity * 1.5f, d))
        assertFalse("位移与速度都不够 = 不关", sheetDismiss(distance * 0.5f, velocity * 0.5f, d))
    }

    // ---------- 约束 1：M5 开/关同参镜像 ----------

    @Test
    fun `m5 mirror - entrance spring and settle spring share one spring spec`() {
        val entrance = Motion.SheetSpringOffset as SpringSpec<IntOffset>
        val settle = Motion.SheetSpring as SpringSpec<Float>
        // T-13 §2.4 M4/M5 落表：开/关/回弹/scrim 同一 spring(400, 1.0f)（表字面为唯一权威，
        // 原 StiffnessMedium 1500 已按裁定收敛；等式语义不变，仅同步字面参数）。
        assertEquals("M5 stiffness = 400（§2.4 表字面）",
            400f, entrance.stiffness, 0f)
        assertEquals("M5 dampingRatio = 1.0（M5 字面）", 1.0f, entrance.dampingRatio, 0f)
        assertEquals("开=上滑入、关=下滑出：回弹/冻结 spring 与出场 spring 同 stiffness",
            entrance.stiffness, settle.stiffness, 0f)
        assertEquals("同上：同 dampingRatio", entrance.dampingRatio, settle.dampingRatio, 0f)
    }

    @Test
    fun `m5 wiring - overlay transition and sheet settle both consume motion specs`() {
        val src = mainScreenCode()
        assertTrue("开 = slideInVertically(Motion.SheetSpringOffset)",
            src.contains("slideInVertically(Motion.SheetSpringOffset)"))
        assertTrue("关 = slideOutVertically(Motion.SheetSpringOffset)",
            src.contains("slideOutVertically(Motion.SheetSpringOffset)"))
        // 分段钉：只改其中一处（卡片或 scrim）也要判红，全局 contains 会被另一半掩护
        assertTrue("卡片回弹/冻结用 M5 同参 SheetSpring（非自造 spring）",
            src.substringAfter("private fun CourseDetailCard(")
                .contains("animationSpec = if (drag.dragging) snap() else Motion.SheetSpring"))
        assertTrue("scrim 联动同样走 M5 同参 SheetSpring",
            src.substringAfter("private fun DetailScrim(")
                .contains("animationSpec = if (drag.dragging) snap() else Motion.SheetSpring"))
        assertFalse("MainScreen 不得自造 spring 参数（M5 只认 Motion.kt 常量）",
            src.contains("spring(stiffness"))
    }

    // ---------- 约束 3：note 必显 ----------

    @Test
    fun `note stays visible on the detail sheet`() {
        openSheet()
        rule.onNodeWithText("备注", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("记得带计算器", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("数据结构", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("编辑", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("关闭", useUnmergedTree = true).assertExists()
        assertTrue("源码钉：note 行不得被改版吞掉",
            mainScreenCode().contains("DetailRow(\"备注\", course.note)"))
    }

    // ---------- 约束 4：grabber 抓手条 ----------

    @Test
    fun `grabber - 12 by 4 dp bar sits at the top of the sheet`() {
        openSheet()
        val grabber = rule.onNodeWithTag(DetailGrabberTag, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("抓手宽字面 12dp（§3.8）", 12f, SheetGrabberWidthDp, 0f)
        assertEquals("抓手高字面 4dp（§3.8）", 4f, SheetGrabberHeightDp, 0f)
        assertEquals("抓手渲染宽 12dp", SheetGrabberWidthDp, grabber.size.width / density, 0.5f)
        assertEquals("抓手渲染高 4dp", SheetGrabberHeightDp, grabber.size.height / density, 0.5f)
        val card = rule.onNodeWithTag(DetailCardTag, useUnmergedTree = true).fetchSemanticsNode()
        val grabberCenter = grabber.positionInRoot.y + grabber.size.height / 2f
        val cardCenter = card.positionInRoot.y + card.size.height / 2f
        assertTrue("抓手条落在卡片上半部（顶部提示可下滑）", grabberCenter < cardCenter)
    }

    // ---------- 约束 2：层序（课表页层 < scrim < 详情卡）+ 字面值 ----------

    /**
     * 约束 2 层序（R8 N-3 重锚）：真实组合调用锚——三个页层 = `.keepalivePageLayer(active = …)`
     * 挂点（zIndex 宿主规则所在层）、scrim = `DetailScrim(` 调用、overlay = `label = "overlay"`。
     * 位置关系即真实层位：任何页层移到 scrim 之后判红。另把「页层 zIndex 不得为正」钉死
     * （正 z 会越过 scrim/overlay）。旧锚 `scheduleAlpha` 定位的是状态**声明**不是层位
     * （把课表 Box 移到 scrim 之后旧断言仍全绿），已废弃。
     */
    @Test
    fun `scrim sits between the schedule page and the sheet - real call order and layer z bound`() {
        val src = mainScreenCode()
        assertEquals(
            "课表页层锚（SchedulePageImpl( 调用）须唯一",
            1,
            countOccurrences(src, "SchedulePageImpl("),
        )
        assertEquals(
            "页层宿主规则（zIndex 实现）须唯一",
            1,
            countOccurrences(src, "fun Modifier.keepalivePageLayer("),
        )
        val scheduleLayer = src.indexOf("active = scheduleActive")
        val freeLayer = src.indexOf("active = freeActive")
        val settingsLayer = src.indexOf("active = settingsActive")
        // R2/F5 加固：`DetailScrim(` 亦命中定义 `private fun DetailScrim(`——断言锚取到的是
        // 调用位（先于定义出现），且调用形态（换行后接 visible = detailVisible）唯一。
        val scrimCall = src.indexOf("DetailScrim(")
        val scrimDef = src.indexOf("private fun DetailScrim(")
        assertTrue(
            "scrim 锚须取到调用位（先于 `private fun DetailScrim(` 定义出现）",
            scrimCall in 0 until scrimDef,
        )
        assertEquals(
            "scrim 调用形态须唯一（DetailScrim( 后换行接 visible = detailVisible）",
            1,
            Regex("DetailScrim\\(\\s*\\n\\s*visible = detailVisible").findAll(src).count(),
        )
        val overlayLayer = src.indexOf("label = \"overlay\"")
        assertEquals("课表页层挂点须唯一", 1, countOccurrences(src, "active = scheduleActive"))
        assertEquals("空闲页层挂点须唯一", 1, countOccurrences(src, "active = freeActive"))
        assertEquals("设置页层挂点须唯一", 1, countOccurrences(src, "active = settingsActive"))
        assertTrue("课表页层在 scrim 之前（真实调用位置）", scheduleLayer in 0 until scrimCall)
        assertTrue("空闲页层在 scrim 之前（真实调用位置）", freeLayer in 0 until scrimCall)
        assertTrue("设置页层在 scrim 之前（真实调用位置）", settingsLayer in 0 until scrimCall)
        assertTrue("scrim 在 overlay 层（详情卡）之前 = 卡片压在 scrim 上", scrimCall in 0 until overlayLayer)

        // 页层 zIndex 不变量：任何 zIndex 实参不得含正浮点字面量（正 z 越过 scrim/overlay 判红）
        val zArgs = zIndexArguments(src)
        assertTrue("页层 zIndex 排序须存在", zArgs.isNotEmpty())
        for (arg in zArgs) {
            assertTrue(
                "页层 zIndex 不得使用正数（会越过 scrim/overlay）：$arg",
                positiveFloatLiterals(arg).isEmpty(),
            )
        }
        assertTrue("scrim 底色 Black@32% 字面", src.contains("Color.Black.copy(alpha = alpha)"))
        assertTrue("基线 0.32f 唯一字面常量", src.contains("DetailScrimAlpha = 0.32f"))
    }

    @Test
    fun `sheet source wiring - grabber elevation and freeze before close`() {
        val src = mainScreenCode()
        assertTrue("抓手 12x4 字面常量",
            src.contains("SheetGrabberWidthDp = 12f") && src.contains("SheetGrabberHeightDp = 4f"))
        assertTrue("抓手取 divider token", src.contains(".background(tokens.divider)"))
        assertTrue("卡片海拔 = Elevation.Floating（8dp token）",
            src.contains("elevation = SchedulesyncDefaults.Elevation.Floating"))
        assertTrue("点空白关闭接 detectTapGestures", src.contains("detectTapGestures { onDismiss() }"))
        val stopped = src.indexOf("onDragStopped")
        val freeze = src.indexOf("drag.dismissed = true", stopped)
        val close = src.indexOf("state.close()", stopped)
        assertTrue("越阈后先冻结位移、再关（否则出场先回弹一帧）",
            stopped in 0 until freeze && freeze < close)
    }

    // ---------- 拖动联动 / 松手速度两处接线（R1 补证：改恒定值或漏传速度须判红） ----------

    @Test
    fun `drag wiring - scrim follows the raw offset and the stop velocity reaches dismiss judgement`() {
        val src = mainScreenCode()
        // ① DetailScrim 的拖动分支必须消费 rawOffsetPx——改成恒定 DetailScrimAlpha 即红
        assertTrue(
            "DetailScrim 拖动/冻结分支接 detailScrimAlpha(drag.rawOffsetPx, …)（联动非恒定）",
            src.substringAfter("private fun DetailScrim(")
                .contains("detailScrimAlpha(drag.rawOffsetPx"),
        )
        // ② onDragStopped 必须把 velocity 传进 sheetDismiss——改 0f / 漏传即红
        assertTrue(
            "onDragStopped 把松手速度传给 sheetDismiss(drag.rawOffsetPx, velocity, …)",
            src.substringAfter("onDragStopped")
                .contains("sheetDismiss(drag.rawOffsetPx, velocity"),
        )
    }

    // ---------- A-09 / §3.8.4：副文案 token 化 ----------

    @Test
    fun `detail secondary label uses textSecondary token and the legacy alpha is gone`() {
        val src = mainScreenCode()
        val detailRow = src.substringAfter("private fun DetailRow(")
        assertTrue("DetailRow 副文案取 textSecondary", detailRow.contains("tokens.textSecondary"))
        assertFalse("MainScreen 不得再写 onSurface.copy(alpha = 0.55f)",
            src.contains("onSurface.copy(alpha = 0.55f)"))
    }

    // ---------- 终审 Issue#1：主题色作文字过 §2.1.1 亮度闸门（四点之一） ----------

    /**
     * 详情卡「编辑」是 themeA 作文字的站点：primary 必须经 `asTextOn(bgCard, textPrimary)`，
     * 用户换色失守（白底 8 色 2.18–3.36）即降级 textPrimary——回退闸门本断言红。
     */
    @Test
    fun `edit action label passes the text contrast gate`() {
        val src = mainScreenCode()
        assertTrue(
            "「编辑」= primary.asTextOn(tokens.bgCard, tokens.textPrimary)（§2.1.1 亮度闸门）",
            src.contains(
                "color = MaterialTheme.colorScheme.primary.asTextOn(tokens.bgCard, tokens.textPrimary)",
            ),
        )
    }

    // ---------- 点空白关闭 + 不落到下层课表 ----------

    @Test
    fun `tap on the scrim outside the sheet closes it and never reaches the schedule page`() {
        val state = AppState(initialOverlay = Overlay.CourseDetail(1L))
        val fired = mutableListOf<HapticLevel>()
        state.hapticSink = { fired.add(it) }
        openSheet(state = state)

        val scrim = rule.onNodeWithTag(DetailScrimTag, useUnmergedTree = true)
        scrim.assertExists()
        val scrimNode = scrim.fetchSemanticsNode()
        val card = rule.onNodeWithTag(DetailCardTag, useUnmergedTree = true).fetchSemanticsNode()
        // 取卡片下沿之下的空白（课表格子所在带）——若 scrim 没截住，这一下会开编辑页/重开详情
        val localY = (card.positionInRoot.y + card.size.height + 12f) - scrimNode.positionInRoot.y
        assertTrue("取样点须落在 scrim 内", localY in 0f..scrimNode.size.height.toFloat())
        tapAt(DetailScrimTag, scrimNode.size.width / 2f, localY)

        assertEquals(
            "scrim 点空白关闭（穿透探测已由 overlay 状态承担：下层课表被点到会把 overlay 换成建课/详情，状态非 null）",
            null, state.overlay,
        )
        assertEquals("关闭浮层 0 发（R1 事件链钉：scrim 关闭不补震动）",
            emptyList<HapticLevel>(), fired)
    }

    @Test
    fun `tap on the sheet body does not dismiss it`() {
        val state = openSheet()
        val card = rule.onNodeWithTag(DetailCardTag, useUnmergedTree = true)
        val cardNode = card.fetchSemanticsNode()
        // 卡片顶部（抓手条附近、无按钮处）
        tapAt(DetailCardTag, cardNode.size.width / 2f, 4f)
        assertEquals("点卡片本体不关闭（点击不外漏到 scrim）", Overlay.CourseDetail(1L), state.overlay)
    }

    // ---------- 下滑关闭（越阈关 / 未越阈回弹） ----------

    @Test
    fun `swipe down past the threshold dismisses the sheet`() {
        val state = openSheet()
        val cardNode = rule.onNodeWithTag(DetailCardTag, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(
            "前置：卡片须容得下 >120dp 的净拖动（实际 ${cardNode.size.height / density}dp）",
            cardNode.size.height / density > 140f,
        )
        dragCardBy(dpValue = cardNode.size.height / density - 16f, startAtCenter = false)
        assertEquals("越阈下滑 = 关闭", null, state.overlay)
        rule.onNodeWithTag(DetailScrimTag).assertDoesNotExist()
    }

    @Test
    fun `sub threshold swipe rebounds - sheet stays and the card returns to its place`() {
        val state = openSheet()
        val before = cardTop()
        dragCardBy(dpValue = 60f)                  // 60dp - touch slop < 120dp，400ms 慢滑速度也低
        assertEquals("未越阈不关闭", Overlay.CourseDetail(1L), state.overlay)
        assertEquals("回弹后卡片回到原位", before, cardTop(), 1f)
    }

    @Test
    fun `reopen after a swipe dismiss starts from a clean offset`() {
        val state = openSheet()
        val baseline = cardTop()
        dragCardBy(dpValue = cardNodeHeightDp() - 16f, startAtCenter = false)
        assertEquals("先关掉", null, state.overlay)

        state.open(Overlay.CourseDetail(1L))
        rule.waitForIdle()
        rule.onNodeWithTag(DetailScrimTag).assertExists()
        assertEquals("新卡不带上一轮冻结位移（开卡复位）", baseline, cardTop(), 1f)
        rule.onNodeWithText("记得带计算器", useUnmergedTree = true).assertExists()
    }

    private fun cardNodeHeightDp(): Float =
        rule.onNodeWithTag(DetailCardTag, useUnmergedTree = true)
            .fetchSemanticsNode().size.height / density

    // ---------- scrim 只在详情在场时存在（否则会挡住整页点击） ----------

    @Test
    fun `no detail open - the scrim leaves the tree and page taps still land`() {
        val state = AppState()
        openSheet(state = state, courses = emptyList())
        rule.onNodeWithTag(DetailScrimTag).assertDoesNotExist()

        // 点课表空格（无课时开建课页）——点击路径没被详情层挡住
        val rootWidth = rule.onRoot().fetchSemanticsNode().size.width
        val cells = rule.onAllNodesWithTag("${GridCellTag}_1_1", useUnmergedTree = true)
            .fetchSemanticsNodes()
        val idx = cells.indexOfFirst {
            it.positionInRoot.x >= -1f && it.positionInRoot.x + it.size.width <= rootWidth + 1f
        }
        assertTrue("视口内应有一个 1周1节 空格（共 ${cells.size} 个）", idx >= 0)
        rule.onAllNodesWithTag("${GridCellTag}_1_1", useUnmergedTree = true)[idx].performClick()
        rule.waitForIdle()
        assertTrue("空格 tap 仍开建课页（点击未被挡住）", state.overlay is Overlay.EditCourse)
    }

    // ---------- D6 页签保活：课表页常驻 + 隐藏期指针拦截 ----------

    /**
     * 保活（D6 修复）：切到设置页等淡出落定后，课表页仍在组合里——语义树里仍有课表格子。
     * 旧实现（alpha 归零即 if(scheduleAlpha > 0f) 退场）此时节点集合为空 → 本断言红。
     */
    @Test
    fun `schedule page stays composed while the settings tab is selected`() {
        val state = AppState()
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) { MainScreen(state, courses = listOf(sampleCourse())) }
        }
        rule.waitForIdle()
        state.go(Page.Settings)
        rule.waitForIdle()   // 淡出落定（alpha 归零）

        val cells = rule.onAllNodesWithTag("${GridCellTag}_1_1", useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertTrue("隐藏的课表页仍在组合里（保活：切页不拆页，实际节点数 ${cells.size}）", cells.isNotEmpty())
    }

    /**
     * 拦截（D6 修复）：在课表为当前页时按下，抬手前切到设置页——这一下的 up 属于已隐藏的
     * 课表页，必须在 Initial 阶段被吞掉，不得触发布局在课表页里的格子 tap（空格 tap 会开建课页）。
     * 无拦截时这一下会开出建课页（overlay 非 null）→ 红。
     */
    @Test
    fun `a tap completed after switching away from the schedule tab does not reach its cell`() {
        val state = AppState()
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) { MainScreen(state, courses = listOf(sampleCourse())) }
        }
        rule.waitForIdle()

        val rootWidth = rule.onRoot().fetchSemanticsNode().size.width
        val cells = rule.onAllNodesWithTag("${GridCellTag}_1_1", useUnmergedTree = true)
            .fetchSemanticsNodes()
        val idx = cells.indexOfFirst {
            it.positionInRoot.x >= -1f && it.positionInRoot.x + it.size.width <= rootWidth + 1f
        }
        assertTrue("视口内应有一个 1周1节 格子（共 ${cells.size} 个）", idx >= 0)
        rule.onAllNodesWithTag("${GridCellTag}_1_1", useUnmergedTree = true)[idx].performTouchInput {
            down(center)
            advanceEventTime(60)
            state.go(Page.Settings)   // 抬手前切走 → 课表页成为隐藏页
            up()
        }
        rule.waitForIdle()
        assertEquals("切页后完成的这一下不得落进课表页（隐藏页在 Initial 消费 up）",
            null, state.overlay)
    }

    // ---------- 约束 5：单 sheet（配对浮层期间不叠详情卡/scrim） ----------

    @Test
    fun `pairing overlay takes the sheet slot - no scrim stacked on top`() {
        val state = openSheet()
        rule.onNodeWithTag(DetailScrimTag).assertExists()
        rule.onNodeWithTag(DetailCardTag).assertExists()

        state.open(Overlay.Pairing)
        rule.waitForIdle()

        assertTrue("配对浮层在场", state.overlay is Overlay.Pairing)
        rule.onNodeWithTag(DetailScrimTag).assertDoesNotExist()
        rule.onNodeWithTag(DetailCardTag).assertDoesNotExist()
    }
}
