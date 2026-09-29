package com.schedulesync.app.design

import android.view.HapticFeedbackConstants
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.network.PairApi
import com.schedulesync.app.network.TokenProvider
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.DetailCardTag
import com.schedulesync.app.ui.DetailScrimTag
import com.schedulesync.app.ui.EditDraft
import com.schedulesync.app.ui.MainScreen
import com.schedulesync.app.ui.Overlay
import com.schedulesync.app.ui.schedule.GridCellTag
import com.schedulesync.app.ui.settings.PairingController
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * T-13 §2.5 震动语义表逐行核对（源码级因果表审计）。
 *
 * - 每行的 haptic 调用点字面在场，且**计数唯一**——同一事件只 fire 一次（无多震动）；
 * - 四级 pattern 字节不动（`Haptics.kt:49-54` 字面）；
 * - P29 反向钉：重点页签重复点选在 `AppState.go` 的同页提前返回之后、震动之前，
 *   TabBar 段自身不带任何 haptic 调用。
 * - **事件链钉（T-13 R1）**：统一记录器下三条 SUCCESS 链各恰一发；cancel、scrim 关闭 0 发。
 *
 * 所有钉都用**完整调用字面**（`haptic(HapticLevel.X)` / `haptics.fire(...)` /
 * `state.hapticSink(...)`），注释与 KDoc 不含这些字面，故无需剥注释即可判。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HapticAuditTest {
    @get:Rule
    val rule = createComposeRule()


    /** 从测试工作目录向上找主源码（与 TabBarTest 同法）。 */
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

    private fun main(rel: String): String =
        sourceOf("src/main/java/com/schedulesync/app/$rel")

    private fun count(src: String, needle: String): Int = src.split(needle).size - 1

    // ---------- 波形底座：四级 pattern 字节不动 ----------

    @Test
    fun `waveform base - four levels keep their exact pattern bytes`() {
        assertArrayEquals("LIGHT [0,8]", longArrayOf(0, 8), Haptics.patternFor(HapticLevel.LIGHT))
        assertArrayEquals("MEDIUM [0,16]", longArrayOf(0, 16), Haptics.patternFor(HapticLevel.MEDIUM))
        assertArrayEquals(
            "SUCCESS [0,10,60,14]", longArrayOf(0, 10, 60, 14),
            Haptics.patternFor(HapticLevel.SUCCESS),
        )
        assertArrayEquals(
            "WARNING [0,30,80,30]", longArrayOf(0, 30, 80, 30),
            Haptics.patternFor(HapticLevel.WARNING),
        )
    }

    // ---------- 行 1/2/3：课表页手势三触点（保持，各一处） ----------

    @Test
    fun `schedule rows - long press MEDIUM and commit SUCCESS and week swipe LIGHT fire once each`() {
        val s = main("ui/schedule/SchedulePageImpl.kt")
        assertEquals("行1 长按起手准备拖拽：MEDIUM 恰一处", 1, count(s, "haptics.fire(HapticLevel.MEDIUM)"))
        assertEquals("行2 拖拽落定建课：SUCCESS 恰一处", 1, count(s, "haptics.fire(HapticLevel.SUCCESS)"))
        assertEquals(
            "行3 横滑超阈切周：LIGHT 恰一处（阈值两侧共用单点，无重复 fire）",
            1, count(s, "haptics.fire(HapticLevel.LIGHT)"),
        )
    }

    // ---------- 行 5：页签切换到其它页 LIGHT（AppState.go 单点） ----------

    @Test
    fun `tab switch row - go fires LIGHT once and returns before firing on same page`() {
        val s = main("ui/AppState.kt")
        val go = s.substringAfter("fun go(").substringBefore("fun open(")
        assertEquals("行5 切到其它页：LIGHT 恰一处", 1, count(go, "hapticSink(HapticLevel.LIGHT)"))
        val earlyReturn = go.indexOf("if (target == page) return")
        val fire = go.indexOf("hapticSink(HapticLevel.LIGHT)")
        assertTrue(
            "行4/P29：同页重复点选在震动之前提前返回（重复点选不震动）",
            earlyReturn in 0 until fire,
        )
    }

    // ---------- 行 4/P29：TabBar 段自身不带 haptic ----------

    @Test
    fun `p29 reverse pin - the tab bar itself carries no haptic call`() {
        val s = main("ui/MainScreen.kt")
        val tabBar = s.substringAfter("private fun TabBar(")
        assertEquals(
            "P29：TabBar 段内零 haptic 调用（震动只经 AppState.go「切到其它页」）",
            0, count(tabBar, "hapticSink("),
        )
        assertEquals("页签点选仍走 state.go(p)", 1, count(tabBar, "state.go(p)"))
    }

    // ---------- 行 6/7/8：编辑页（校验 WARNING、删除 WARNING、保存 SUCCESS、色块 LIGHT） ----------

    @Test
    fun `edit page rows - two WARNING one SUCCESS and one new LIGHT each fire once`() {
        val s = main("ui/edit/EditPage.kt")
        assertEquals(
            "行6+行7 编辑页：校验失败 + 删除确认两处 WARNING（保持，合计恰两处）",
            2, count(s, "haptic(HapticLevel.WARNING)"),
        )
        assertEquals("行8 保存成功：SUCCESS 恰一处", 1, count(s, "haptic(HapticLevel.SUCCESS)"))
        assertEquals(
            "行9 色块选中：LIGHT 恰一处（T-13 新增，无重复 fire）",
            1, count(s, "haptic(HapticLevel.LIGHT)"),
        )
        assertTrue(
            "LIGHT 调用点落在色块命中区",
            s.contains(".clickable { haptic(HapticLevel.LIGHT); form.pickColor(i) }"),
        )
    }

    // ---------- 行 6/8：登录（校验 WARNING、成功 SUCCESS） ----------

    @Test
    fun `login rows - validation WARNING and success SUCCESS fire once each`() {
        val s = main("ui/LoginOverlay.kt")
        assertEquals("行6 登录校验失败：WARNING 恰一处", 1, count(s, "state.hapticSink(HapticLevel.WARNING)"))
        assertEquals("行8 登录成功：SUCCESS 恰一处", 1, count(s, "state.hapticSink(HapticLevel.SUCCESS)"))
    }

    // ---------- D5（真机 R2）：登录页内提交按下 / 选项卡切换给 LIGHT，底部三页签不动 ----------

    @Test
    fun `login LIGHT rows - submit press and the two login tabs fire LIGHT once each`() {
        val s = main("ui/LoginOverlay.kt")
        assertEquals(
            "D5：登录页内 LIGHT 恰三处 = 提交按下 1 + 登录页签 1 + 注册页签 1（TabBar 结构未动）",
            3, count(s, "state.hapticSink(HapticLevel.LIGHT)"),
        )
        assertTrue(
            "D5① 提交按下与 M8 按下态同时机（pressed 置真触发，不进结果回调）",
            s.contains("LaunchedEffect(submitPressed)"),
        )
        assertTrue(
            "D5② 登录页签只在真正切换到登录分支时响",
            s.contains("if (register) state.hapticSink(HapticLevel.LIGHT)"),
        )
        assertTrue(
            "D5② 注册页签只在真正切换到注册分支时响",
            s.contains("if (!register) state.hapticSink(HapticLevel.LIGHT)"),
        )
        assertEquals(
            "成功链 SUCCESS 仍恰一发（按下 LIGHT 不得挤进结果回调 → 不双响）",
            1, count(s, "state.hapticSink(HapticLevel.SUCCESS)"),
        )
        assertEquals("校验 WARNING 仍恰一发", 1, count(s, "state.hapticSink(HapticLevel.WARNING)"))
    }

    // ---------- 行 8：配对成功 SUCCESS ----------

    @Test
    fun `pairing row - success fires once`() {
        val s = main("ui/settings/PairingOverlay.kt")
        assertEquals("行8 配对成功：SUCCESS 恰一处", 1, count(s, "state.hapticSink(HapticLevel.SUCCESS)"))
    }

    // ---------- 行 7/9：设置页（重置 WARNING、开关 LIGHT；色块 LIGHT 随条 8 删除而撤） ----------

    @Test
    fun `settings rows - reset WARNING and the switch LIGHT fire once each`() {
        val s = main("ui/settings/SettingsPageImpl.kt")
        assertEquals("行7 重置确认：WARNING 恰一处", 1, count(s, "haptic(HapticLevel.WARNING)"))
        assertEquals(
            "行9 开关切换：LIGHT 调用点恰一处（色块选中 LIGHT 已随条 8 主题色自配置删除而撤，§2.5 新增行同步撤）",
            1, count(s, "haptic(HapticLevel.LIGHT)"),
        )
        assertFalse(
            "色块选中 LIGHT 调用点须已随色块一并删除",
            s.contains(".clickable { haptic(HapticLevel.LIGHT); onSelect(hex) }"),
        )
        assertTrue(
            "开关调用点字面（§3.5.6）",
            s.contains("Switch(checked = anni, onCheckedChange = {"),
        )
    }

    // ---------- 事件链钉（T-13 R1）：统一记录器下的三条 SUCCESS 链 + 两个 0 发口 ----------

    /**
     * 统一记录器 = 记录视图。MainScreen 的 sink 接线（组合期 `Haptics(view)`）与课表页手势
     * 自带的 `Haptics(view)` 都取 `LocalView.current`——同屏注入同一个记录视图后，
     * **两层发射点落在同一张列表**上，一条链的全部震动可一次数清。
     *
     * 基类取 `FrameLayout`：Material ripple 从 `LocalView` 起做 `findNearestViewGroup`（父链上须有
     * ViewGroup），独立注入的视图自身就必须是容器，否则点按即抛 IllegalArgumentException。
     */
    private class RecordingView(context: android.content.Context) : FrameLayout(context) {
        val feedback = mutableListOf<Int>()

        /** 只记账；返回 true 使 `Haptics.fire` 不再落 vibrator 回退分支。 */
        override fun performHapticFeedback(feedbackConstant: Int): Boolean {
            feedback += feedbackConstant
            return true
        }
    }

    private lateinit var recorder: RecordingView

    private fun levelOf(constant: Int): HapticLevel = when (constant) {
        HapticFeedbackConstants.CLOCK_TICK -> HapticLevel.LIGHT
        HapticFeedbackConstants.KEYBOARD_TAP -> HapticLevel.MEDIUM
        HapticFeedbackConstants.CONFIRM -> HapticLevel.SUCCESS
        HapticFeedbackConstants.REJECT -> HapticLevel.WARNING
        else -> throw AssertionError("未登记的反馈常量 $constant")
    }

    private fun recorded(): List<HapticLevel> = recorder.feedback.map { levelOf(it) }

    /**
     * 组合主屏。**不注入 sink**——保留 `hapticSinkDefaulted`，让 MainScreen 走默认接线
     * （sink → `Haptics(记录视图)`），与课表页手势的 `Haptics(记录视图)` 同源。
     */
    private fun setScreen(
        initialOverlay: Overlay? = null,
        pairing: PairingController? = null,
        courses: List<CourseEntity> = emptyList(),
    ): AppState {
        recorder = RecordingView(RuntimeEnvironment.getApplication())
        val state = AppState(initialOverlay = initialOverlay)
        rule.setContent {
            CompositionLocalProvider(LocalView provides recorder) {
                ScheduleSyncTheme(darkTheme = false) {
                    MainScreen(
                        state = state,
                        courses = courses,
                        pairing = pairing,
                        onRefresh = { },
                    )
                }
            }
        }
        rule.waitForIdle()
        return state
    }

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

    // ---- 配对 claim 的 mock 后端（与 PairingSheetTest 同法：invite 立即给码、claim 必成） ----

    private val noToken = object : TokenProvider { override fun current(): String? = null }

    private fun MockRequestHandleScope.jsonOk(body: String) = respond(
        body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
    )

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
        return HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
        }
    }

    private fun controller(code: String = "ABCD1234") =
        PairingController(PairApi(clientOf { "\"$code\"" }, "http://test", noToken))

    // ---- 三条 SUCCESS 链：各恰一发 ----

    @Test
    fun `event chain - drag commit fires exactly one SUCCESS and open adds none`() {
        val state = setScreen()
        val rootWidth = rule.onRoot().fetchSemanticsNode().size.width
        val cells = rule.onAllNodesWithTag("${GridCellTag}_1_1", useUnmergedTree = true)
            .fetchSemanticsNodes()
        val idx = cells.indexOfFirst {
            it.positionInRoot.x >= -1f && it.positionInRoot.x + it.size.width <= rootWidth + 1f
        }
        assertTrue("视口内应有一个 1周1节 空格（共 ${cells.size} 个）", idx >= 0)

        rule.onAllNodesWithTag("${GridCellTag}_1_1", useUnmergedTree = true)[idx].performTouchInput {
            val start = center
            down(start)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 200)
            moveTo(Offset(start.x, start.y + height * 1.5f))
            up()
        }
        rule.waitForIdle()

        assertTrue("拖拽落定开建课 overlay", state.overlay is Overlay.EditCourse)
        assertEquals(
            "行1 起手 MEDIUM 恰一发 + 行2 落定 SUCCESS 恰一发；紧随的 state.open 不再补发（R1）",
            listOf(HapticLevel.MEDIUM, HapticLevel.SUCCESS), recorded(),
        )
    }

    @Test
    fun `event chain - save fires exactly one SUCCESS and the close adds none`() {
        val state = setScreen(initialOverlay = Overlay.EditCourse(EditDraft(null, 3, 2, 3)))
        rule.onNodeWithText("课名").performTextInput("数据结构")
        rule.waitForIdle()
        rule.onNodeWithText("保存").performClick()
        rule.waitForIdle()

        assertEquals("保存恰一发 SUCCESS；同链的 state.close 不再补发（R1）",
            listOf(HapticLevel.SUCCESS), recorded())
        assertEquals("保存成功关闭浮层", null, state.overlay)
    }

    @Test
    fun `event chain - pairing claim fires exactly one SUCCESS and the close adds none`() {
        val state = setScreen(initialOverlay = Overlay.Pairing, pairing = controller("ABCD1234"))
        rule.onNodeWithText("输入邀请码").performTextInput("abcd1234")
        rule.waitForIdle()
        rule.onNodeWithText("绑定").performClick()
        rule.waitUntil(5_000) { state.overlay == null }
        rule.waitForIdle()

        assertEquals("配对 claim 恰一发 SUCCESS；同链的 state.close 不再补发（R1）",
            listOf(HapticLevel.SUCCESS), recorded())
        assertEquals("claim 后 overlay 关闭", null, state.overlay)
    }

    // ---- D5（真机 R2）：登录页内 LIGHT 的行为级事件链 ----

    @Test
    fun `event chain - login tab switch fires one LIGHT and re-tapping the same tab adds none`() {
        setScreen(initialOverlay = Overlay.Login)
        rule.onNodeWithText("注册").performClick()
        rule.waitForIdle()
        assertEquals("登录→注册切换：恰一发 LIGHT", listOf(HapticLevel.LIGHT), recorded())

        rule.onAllNodesWithText("注册")[0].performClick()   // 已在注册分支 → 重复点选
        rule.waitForIdle()
        assertEquals("重复点选当前页签 0 发（P29 同口径）", listOf(HapticLevel.LIGHT), recorded())

        rule.onAllNodesWithText("登录")[0].performClick()
        rule.waitForIdle()
        assertEquals("注册→登录切换：再一发 LIGHT", listOf(HapticLevel.LIGHT, HapticLevel.LIGHT), recorded())
    }

    @Test
    fun `event chain - submit press fires LIGHT on down and validation adds WARNING on release`() {
        val state = setScreen(initialOverlay = Overlay.Login)
        val submit = rule.onAllNodesWithText("登录")[1]     // [0]=页签、[1]=提交按钮

        submit.performTouchInput { down(center) }           // 按下（M8 按下态同时机）
        rule.waitForIdle()
        assertEquals("按下即一发 LIGHT", listOf(HapticLevel.LIGHT), recorded())

        submit.performTouchInput { up() }                   // 抬起 → onClick 走严格校验（空字段）
        rule.waitForIdle()
        assertEquals(
            "抬起后校验失败补 WARNING（按下/校验两事件各一发；成功链 SUCCESS 与本链无关）",
            listOf(HapticLevel.LIGHT, HapticLevel.WARNING),
            recorded(),
        )
        assertEquals("校验失败不解门（S-01 唯一出口）", Overlay.Login, state.overlay)
    }

    // ---- 两个 0 发口 ----

    @Test
    fun `event chain - cancel closes the sheet with zero haptics`() {
        val state = setScreen(initialOverlay = Overlay.EditCourse(EditDraft(null, 3, 2, 3)))
        rule.onAllNodesWithText("取消")[0].performClick()
        rule.waitForIdle()

        assertEquals("cancel 0 发（R1：close 不补震动）", emptyList<HapticLevel>(), recorded())
        assertEquals("cancel 关闭浮层", null, state.overlay)
    }

    @Test
    fun `event chain - scrim close fires zero haptics`() {
        val state = setScreen(
            initialOverlay = Overlay.CourseDetail(1L),
            courses = listOf(sampleCourse()),
        )
        val scrimNode = rule.onNodeWithTag(DetailScrimTag, useUnmergedTree = true).fetchSemanticsNode()
        val card = rule.onNodeWithTag(DetailCardTag, useUnmergedTree = true).fetchSemanticsNode()
        // 取卡片下沿之下的空白带（与 CourseDetailSheetTest 同取样口径）
        val localY = (card.positionInRoot.y + card.size.height + 12f) - scrimNode.positionInRoot.y
        assertTrue("取样点须落在 scrim 内", localY in 0f..scrimNode.size.height.toFloat())

        rule.onNodeWithTag(DetailScrimTag, useUnmergedTree = true).performTouchInput {
            down(Offset(scrimNode.size.width / 2f, localY))
            advanceEventTime(60)
            up()
        }
        rule.waitForIdle()

        assertEquals("scrim 关闭 0 发（R1：close 不补震动）", emptyList<HapticLevel>(), recorded())
        assertEquals("scrim 关闭浮层", null, state.overlay)
    }
}
