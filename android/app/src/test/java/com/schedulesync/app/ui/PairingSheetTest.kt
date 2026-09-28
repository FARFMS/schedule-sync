package com.schedulesync.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.network.PairApi
import com.schedulesync.app.network.TokenProvider
import com.schedulesync.app.ui.edit.EditSheetTag
import com.schedulesync.app.ui.schedule.GridCellTag
import com.schedulesync.app.ui.settings.PairingController
import com.schedulesync.app.ui.settings.PairingGrabberTag
import com.schedulesync.app.ui.settings.PairingLoadingTag
import com.schedulesync.app.ui.settings.PairingOverlay
import com.schedulesync.app.ui.settings.PairingScrimTag
import com.schedulesync.app.ui.settings.PairingSheetTag
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T-10 §3.6 配对浮层 sheet 的可回归断言（scrim + grabber + 下滑关闭 + loading + 单 sheet）。
 *
 * 覆盖硬约束 1/2/3/4/5/7 的 JVM 侧证据：
 * - 成功路径三件（SUCCESS 震动 / 关闭 / 刷新）字面源码钉 + **行为**回归（claim 成功真打三件）；
 * - scrim `Black@32%`（共用详情卡 `DetailScrimAlpha`）与层序（scrim 先于卡组合、overlay 层压页之上）；
 * - grabber 12×4dp 几何、下滑关闭阈值消费（`sheetDismiss` 120dp/800dp/s）、M5 同参镜像（`Motion.SheetSpring`）；
 * - loading 态：`loadCode` 期间 18dp 指示器替代「—」，码到位后恢复大码；
 * - 单 sheet：配对与详情卡/编辑页互不出树叠放；
 * - `displaySmall` 大码与 `imePadding` 保持。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PairingSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private val density: Float
        get() = rule.density.density

    private val haptics = mutableListOf<HapticLevel>()
    private var refreshed = 0

    private fun sampleCourse(id: Long = 1L) = CourseEntity(
        id = id,
        name = "数据结构",
        teacher = "张老师",
        location = "教三201",
        note = "记得带计算器",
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

    /** 组合主屏（overlay 槽位 = [initialOverlay]），注入震动记录器与刷新计数。 */
    private fun mainScreen(
        initialOverlay: Overlay? = Overlay.Pairing,
        pairing: PairingController? = null,
        courses: List<CourseEntity> = listOf(sampleCourse()),
    ): AppState {
        haptics.clear()
        refreshed = 0
        val state = AppState(initialOverlay = initialOverlay)
        state.hapticSink = { haptics.add(it) }
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                MainScreen(
                    state = state,
                    courses = courses,
                    pairing = pairing,
                    onRefresh = { refreshed++ },
                )
            }
        }
        rule.waitForIdle()
        return state
    }

    // ---------- Mock 后端（invite / claim 按路径分流，invite 可用 gate 卡住） ----------

    private val noToken = object : TokenProvider { override fun current(): String? = null }

    private fun MockRequestHandleScope.jsonOk(body: String) = respond(
        body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
    )

    /** [invite] 返回 invite 响应里的 code JSON 字面（如 `"ABCD1234"`，含引号）。 */
    private fun clientOf(invite: suspend () -> String): HttpClient {
        val engine = MockEngine { req ->
            when {
                req.url.encodedPath.endsWith("pair/invite") ->
                    jsonOk("""{"code":${invite()},"paired":false}""")
                req.url.encodedPath.endsWith("pair/claim") ->
                    jsonOk("""{"pairId":1,"partnerNickname":"甲"}""")
                else -> jsonOk("{}")
            }
        }
        // claim 带 body，序列化需要 ContentNegotiation（与 ApiContractTest 同法）
        return HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
        }
    }

    /** invite 立即返回 [code] 的控制器。 */
    private fun controller(code: String = "ABCD1234") = PairingController(PairApi(clientOf { "\"$code\"" }, "http://test", noToken))

    // ---------- 源码读取（与 CourseDetailSheetTest / EditPageSheetTest 同法） ----------

    private fun sourceOf(relPath: String): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            listOf(java.io.File(dir, relPath), java.io.File(dir, "app/$relPath")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 $relPath（工作目录 ${java.io.File(".").absolutePath}）")
    }

    private fun pairingSource(): String =
        sourceOf("src/main/java/com/schedulesync/app/ui/settings/PairingOverlay.kt")

    private fun mainScreenSource(): String =
        sourceOf("src/main/java/com/schedulesync/app/ui/MainScreen.kt")

    /** 剥注释（块注释 + 行注释）并归一行尾——注释里的字面会让源码钉假绿/假红。 */
    private fun stripped(text: String): String =
        text
            .replace("\r\n", "\n")
            .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .replace(Regex("//.*"), "")
            .lines()
            .joinToString("\n") { it.trimEnd() }

    /** 详情卡在场时的卡片纵坐标（拖动位移直接反映在这里）。 */
    private fun cardTop(tag: String): Float =
        rule.onNodeWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y

    /** 慢速纵向拖动 [dpValue] dp / 400ms——速度远低于 800dp/s，纯位移判据。 */
    private fun dragBy(tag: String, dpValue: Float, startAtCenter: Boolean = true) {
        val distance = dpValue * density
        rule.onNodeWithTag(tag, useUnmergedTree = true).performTouchInput {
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

    /** 点击（down/up，不移动），坐标取自节点局部坐标。 */
    private fun tapAt(tag: String, x: Float, y: Float) {
        rule.onNodeWithTag(tag, useUnmergedTree = true).performTouchInput {
            down(Offset(x, y))
            advanceEventTime(60)
            up()
        }
        rule.waitForIdle()
    }

    /** 等 loading 收敛（指示器离开组合）。 */
    private fun awaitInviteSettled() {
        rule.waitUntil(15_000) {
            rule.onAllNodesWithTag(PairingLoadingTag, useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }
        rule.waitForIdle()
    }

    // ---------- 硬约束 1：成功路径三件（源码钉 + 行为回归） ----------

    @Test
    fun `success chain - haptic close and refresh stay literal and in that order`() {
        val src = stripped(pairingSource())
        val haptic = src.indexOf("state.hapticSink(HapticLevel.SUCCESS)")
        val close = src.indexOf("state.close()", haptic)
        val refresh = src.indexOf("onRefresh?.invoke()", close)
        val guard = src.indexOf("if (r.isSuccess) {")
        assertTrue("SUCCESS 震动字面在场", haptic > 0)
        assertTrue("守卫在三件之前", guard in 0 until haptic)
        assertTrue("顺序：SUCCESS → 关闭", haptic < close)
        assertTrue("顺序：关闭 → 刷新", close < refresh)
        assertEquals("SUCCESS 调用点只有一处", 1, src.split("state.hapticSink(HapticLevel.SUCCESS)").size - 1)
        // 字节级钉：三件连排（含 24 空格缩进）不得改动
        assertTrue(
            "三件连排字节未变",
            src.contains(
                "                        state.hapticSink(HapticLevel.SUCCESS)\n" +
                    "                        state.close()\n" +
                    "                        onRefresh?.invoke()\n",
            ),
        )
    }

    @Test
    fun `claim success - the three success actions fire in behavioural order`() {
        val state = mainScreen(pairing = controller("ABCD1234"))
        rule.onNodeWithText("输入邀请码").performTextInput("abcd1234")
        rule.waitForIdle()
        rule.onNodeWithText("绑定").performClick()
        rule.waitUntil(5_000) { state.overlay == null }
        rule.waitForIdle()

        assertEquals("SUCCESS 震动先于 close 的 LIGHT（记录器首位）",
            HapticLevel.SUCCESS, haptics.firstOrNull())
        assertEquals("关闭浮层", null, state.overlay)
        assertEquals("刷新课表被调用一次", 1, refreshed)
        assertFalse("点击未落到下层课表（open→MEDIUM 不在场）", haptics.contains(HapticLevel.MEDIUM))
    }

    // ---------- 硬约束 2：单 sheet（配对与详情卡/编辑页互不出树叠放） ----------

    @Test
    fun `single sheet - pairing displaces the detail card and the edit page`() {
        val state = mainScreen(initialOverlay = Overlay.CourseDetail(1L))
        rule.onNodeWithTag(DetailScrimTag).assertExists()
        rule.onNodeWithTag(DetailCardTag).assertExists()

        state.open(Overlay.Pairing)
        rule.waitForIdle()
        assertTrue("配对浮层在场", state.overlay is Overlay.Pairing)
        rule.onNodeWithTag(DetailScrimTag).assertDoesNotExist()
        rule.onNodeWithTag(DetailCardTag).assertDoesNotExist()
        rule.onNodeWithTag(PairingScrimTag).assertExists()

        state.open(Overlay.EditCourse(EditDraft(null, 3, 2, 3)))
        rule.waitForIdle()
        rule.onNodeWithTag(PairingScrimTag).assertDoesNotExist()
        rule.onNodeWithTag(PairingSheetTag).assertDoesNotExist()

        state.open(Overlay.Pairing)
        rule.waitForIdle()
        rule.onNodeWithTag(EditSheetTag).assertDoesNotExist()
        rule.onNodeWithTag(PairingScrimTag).assertExists()
    }

    // ---------- 硬约束 3：scrim Black@32% + 层序 ----------

    @Test
    fun `scrim - shared 32 percent base and the source layer order sheet over scrim over page`() {
        val pairing = stripped(pairingSource())
        val main = stripped(mainScreenSource())

        assertEquals("与详情卡同值（共用 DetailScrimAlpha 字面）", 0.32f, DetailScrimAlpha, 0f)
        assertTrue("配对 scrim 消费共享基线常量（非自造 0.32）", pairing.contains("DetailScrimAlpha"))
        assertTrue("scrim 静止态 else 分支走共享基线字面（突变敏感）", pairing.contains("else -> DetailScrimAlpha"))
        assertFalse("无自造 0.32 字面", pairing.contains("0.32"))
        assertTrue("配对 scrim 消费共享变浅映射", pairing.contains("detailScrimAlpha(drag.rawOffsetPx"))
        assertTrue("底色 Black@32% 字面", pairing.contains("Color.Black.copy(alpha = alpha)"))
        assertTrue(
            "源序：scrim 调用先于弹层卡调用（卡压 scrim 之上）",
            pairing.indexOf("PairingScrim(state") < pairing.indexOf("PairingSheetCard("),
        )
        assertTrue(
            "配对走 overlay 层（压下层课表之上）",
            main.indexOf("is Overlay.Pairing -> PairingOverlay(") > main.indexOf("label = \"overlay\""),
        )

        mainScreen(initialOverlay = Overlay.Pairing)
        rule.onNodeWithTag(PairingScrimTag).assertExists()
        rule.onNodeWithTag(PairingSheetTag).assertExists()
        val scrim = rule.onNodeWithTag(PairingScrimTag, useUnmergedTree = true).fetchSemanticsNode()
        val cardNode = rule.onNodeWithTag(PairingSheetTag, useUnmergedTree = true).fetchSemanticsNode()
        val scrimBottom = scrim.positionInRoot.y + scrim.size.height
        assertTrue("scrim 从内容区顶边起（压住下层课表）", scrim.positionInRoot.y <= cardNode.positionInRoot.y)
        assertTrue("scrim 覆盖到卡片底边之下（整块课表可见区被压）",
            scrimBottom >= cardNode.positionInRoot.y + cardNode.size.height)
        val tabIcon = rule.onNodeWithTag("tab_icon_schedule", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue("scrim 下沿止于页签条之上（不盖 TabBar）",
            scrimBottom <= tabIcon.positionInRoot.y + 1f)
    }

    // ---------- 硬约束 3：grabber 几何（T-08 同款 12×4dp） ----------

    @Test
    fun `grabber - 12 by 4 dp bar sits at the top of the pairing sheet`() {
        mainScreen(initialOverlay = Overlay.Pairing)
        assertEquals("抓手宽字面 12dp（沿用 T-08 常量）", 12f, SheetGrabberWidthDp, 0f)
        assertEquals("抓手高字面 4dp（沿用 T-08 常量）", 4f, SheetGrabberHeightDp, 0f)
        val grabber = rule.onNodeWithTag(PairingGrabberTag, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("抓手渲染宽 12dp", SheetGrabberWidthDp, grabber.size.width / density, 0.5f)
        assertEquals("抓手渲染高 4dp", SheetGrabberHeightDp, grabber.size.height / density, 0.5f)
        val card = rule.onNodeWithTag(PairingSheetTag, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue("抓手条落在卡片上半部（顶部提示可下滑）", grabber.positionInRoot.y < card.positionInRoot.y + card.size.height / 2f)
        assertTrue("抓手贴卡片顶边", grabber.positionInRoot.y - card.positionInRoot.y < 40f * density)
    }

    // ---------- 硬约束 4：loading 态（18dp 指示器替代「—」） ----------

    @Test
    fun `loading - the invite spinner replaces the dash until the code arrives`() {
        val gate = CompletableDeferred<Unit>()
        val client = clientOf {
            gate.await()
            "\"WXYZ9876\""
        }
        mainScreen(initialOverlay = Overlay.Pairing, pairing = PairingController(PairApi(client, "http://test", noToken)))

        rule.onNodeWithTag(PairingLoadingTag, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("—").assertDoesNotExist()
        val spinner = rule.onNodeWithTag(PairingLoadingTag, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("指示器 18dp（同 LoginOverlay）", 18f, spinner.size.width / density, 0.5f)
        assertEquals("指示器 18dp 见方", 18f, spinner.size.height / density, 0.5f)
        rule.onNodeWithText("绑定").assertExists()          // 说明文案与提交区不受 loading 影响

        gate.complete(Unit)
        awaitInviteSettled()
        rule.onNodeWithText("WXYZ9876").assertExists()       // displaySmall 大码恢复
        rule.onNodeWithTag(PairingLoadingTag).assertDoesNotExist()
    }

    @Test
    fun `invite failure - the dash fallback stays after loading settles`() {
        val engine = MockEngine {
            respond(
                """{"error":{"code":"offline","message":"网络不可用"}}""",
                HttpStatusCode.InternalServerError,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        mainScreen(initialOverlay = Overlay.Pairing, pairing = PairingController(PairApi(HttpClient(engine), "http://test", noToken)))
        awaitInviteSettled()
        rule.onNodeWithText("—").assertExists()              // 离线/失败：大码区留「—」（原行为保持）
        rule.onNodeWithText("输入邀请码").assertExists()
    }

    // ---------- 硬约束 3/7：下滑关闭消费现有常量 + M5 同参镜像 ----------

    @Test
    fun `dismiss wiring - thresholds sheet dismiss and the shared sheet spring are consumed`() {
        val pairing = stripped(pairingSource())
        val main = stripped(mainScreenSource())

        assertTrue("卡拖拽接 sheetDismiss（阈值判定走共享纯函数）",
            pairing.contains("sheetDismiss(drag.rawOffsetPx, velocity, density.density)"))
        val stopped = pairing.indexOf("onDragStopped")
        val frozen = pairing.indexOf("drag.dismissed = true")
        val closed = pairing.indexOf("state.close()", stopped)
        assertTrue("越阈先冻结位移、再关（否则出场先回弹一帧）",
            stopped in 0 until frozen && frozen < closed)
        assertEquals("卡与 scrim 都消费 M5 同参 SheetSpring（开合同参镜像）",
            2, pairing.split("animationSpec = if (drag.dragging) snap() else Motion.SheetSpring").size - 1)
        assertFalse("PairingOverlay 不得自造 spring 参数（只认 Motion.kt 常量）",
            pairing.contains("spring(stiffness"))
        assertTrue("入场走 M5 纵向：targetState 判 Pairing", main.contains("targetState is Overlay.Pairing"))
        assertTrue("出场走 M5 纵向：initialState 判 Pairing", main.contains("initialState is Overlay.Pairing"))
        assertFalse("MainScreen 不得自造 spring 参数", main.contains("spring(stiffness"))
    }

    // ---------- 下滑关闭（越阈关 / 未越阈回弹） ----------

    @Test
    fun `swipe down past the threshold dismisses the pairing sheet`() {
        val state = mainScreen(initialOverlay = Overlay.Pairing)
        val cardNode = rule.onNodeWithTag(PairingSheetTag, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(
            "前置：卡片须容得下 >120dp 的净拖动（实际 ${cardNode.size.height / density}dp）",
            cardNode.size.height / density > 140f,
        )
        dragBy(PairingSheetTag, cardNode.size.height / density - 16f, startAtCenter = false)
        assertEquals("越阈下滑 = 关闭", null, state.overlay)
        rule.onNodeWithTag(PairingScrimTag).assertDoesNotExist()
        rule.onNodeWithTag(PairingSheetTag).assertDoesNotExist()
    }

    @Test
    fun `sub threshold swipe rebounds - the sheet stays and returns to its place`() {
        val state = mainScreen(initialOverlay = Overlay.Pairing)
        val before = cardTop(PairingSheetTag)
        dragBy(PairingSheetTag, 60f)                     // 60dp - touch slop < 120dp，400ms 慢滑速度也低
        assertEquals("未越阈不关闭", Overlay.Pairing, state.overlay)
        assertEquals("回弹后卡片回到原位", before, cardTop(PairingSheetTag), 1f)
    }

    // ---------- 点空白关闭 / 点卡体不关（不穿透到下层课表） ----------

    @Test
    fun `tap on the scrim closes it and never reaches the page beneath - body tap stays`() {
        val state = mainScreen(initialOverlay = Overlay.Pairing)
        val scrim = rule.onNodeWithTag(PairingScrimTag, useUnmergedTree = true)
        val scrimNode = scrim.fetchSemanticsNode()
        val card = rule.onNodeWithTag(PairingSheetTag, useUnmergedTree = true).fetchSemanticsNode()
        // 取样点：卡片外框（含 16dp 内边距，底对齐）上沿之外的空白带——若 scrim 没截住，
        // 这一下会开下层课表的编辑页
        val cardOuterTop = card.positionInRoot.y - 16f * density
        val localY = (cardOuterTop - 6f * density) - scrimNode.positionInRoot.y
        assertTrue("取样点须落在 scrim 内且在卡外（localY=$localY）", localY in 1f..scrimNode.size.height.toFloat())
        tapAt(PairingScrimTag, scrimNode.size.width / 2f, localY)

        assertEquals("scrim 点空白关闭", null, state.overlay)
        assertEquals("点击只关配对、不落到下层课表（open→MEDIUM 会暴露）",
            listOf(HapticLevel.LIGHT), haptics)

        // 复位后点卡体（抓手条附近、无按钮处）不关闭
        state.open(Overlay.Pairing)
        rule.waitForIdle()
        haptics.clear()
        val cardNode = rule.onNodeWithTag(PairingSheetTag, useUnmergedTree = true).fetchSemanticsNode()
        tapAt(PairingSheetTag, cardNode.size.width / 2f, 4f)
        assertEquals("点卡片本体不关闭", Overlay.Pairing, state.overlay)
        assertFalse("卡体点击不穿透", haptics.contains(HapticLevel.MEDIUM))
    }

    // ---------- 配对不在场：scrim 出树，页点击路径原样 ----------

    @Test
    fun `no pairing - the scrim leaves the tree and page taps still land`() {
        val state = mainScreen(initialOverlay = null, courses = listOf(sampleCourse()))
        rule.onNodeWithTag(PairingScrimTag).assertDoesNotExist()
        rule.onNodeWithTag(PairingSheetTag).assertDoesNotExist()

        val rootWidth = rule.onRoot().fetchSemanticsNode().size.width
        val cells = rule.onAllNodesWithTag("${GridCellTag}_1_1", useUnmergedTree = true)
            .fetchSemanticsNodes()
        val idx = cells.indexOfFirst {
            it.positionInRoot.x >= -1f && it.positionInRoot.x + it.size.width <= rootWidth + 1f
        }
        assertTrue("视口内应有一个 1周1节 空格（共 ${cells.size} 个）", idx >= 0)
        rule.onAllNodesWithTag("${GridCellTag}_1_1", useUnmergedTree = true)[idx].performClick()
        rule.waitForIdle()
        assertTrue("空格 tap 仍开建课页（配对层未残留遮挡）", state.overlay is Overlay.EditCourse)
    }

    // ---------- 硬约束 5：displaySmall 大码 + imePadding + §3.6 内容顺序 ----------

    @Test
    fun `tokens and layout - the display small code and ime padding stay in place`() {
        mainScreen(initialOverlay = Overlay.Pairing, pairing = controller("ABCD1234"))
        awaitInviteSettled()
        rule.onNodeWithText("ABCD1234").assertExists()      // 大码内容在场（无 controller 时为「—」）

        val src = stripped(pairingSource())
        assertTrue("displaySmall 配对邀请大码保留（token 行 253 字面）",
            src.contains("style = MaterialTheme.typography.displaySmall"))
        assertTrue("imePadding 保持（claim 输入键盘避让）", src.contains(".imePadding()"))
        assertTrue("标题走 titleLarge（§3.6 字面）", src.contains("style = MaterialTheme.typography.titleLarge"))
        assertTrue("说明走 bodyMedium（§3.6 字面）", src.contains("style = MaterialTheme.typography.bodyMedium"))
        assertTrue("bgCard 上圆角 R-lg（§2.3）",
            src.contains("topStart = SchedulesyncDefaults.Radius.Lg") &&
                src.contains("topEnd = SchedulesyncDefaults.Radius.Lg"))
        assertTrue("8dp 浮层海拔（§2.3）", src.contains("elevation = SchedulesyncDefaults.Elevation.Floating"))
        // 内容顺序：标题 → 说明 → 大码/指示器 → 输入 → 绑定 → 错误
        val order = listOf(
            "typography.titleLarge",
            "typography.bodyMedium",
            "typography.displaySmall",
            "OutlinedTextField(",
            "Text(\"绑定\")",
        ).map { src.indexOf(it) }
        assertTrue("内容顺序与 §3.6 一致（各锚点均在场且递增）",
            order.all { it > 0 } && order == order.sorted())
    }
}
