package com.schedulesync.app.ui

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.schedulesync.app.AppContainer
import com.schedulesync.app.auth.AuthRepository
import com.schedulesync.app.auth.TokenStore
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.network.AuthApi
import com.schedulesync.app.network.TokenPair
import com.schedulesync.app.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T-07 §3.2 登录屏的可回归断言（真机 T2 两现象的 JVM 侧证据）。
 *
 * 覆盖：
 * - **T2 现象 A（滑块左偏）**：滑块与两个 `weight(1f)` tab 共用同一坐标系——
 *   登录态滑块压在「登录」页签上、注册态整格平移到「注册」页签下且**文字居滑块正中**
 *   （A-06 根因是两套坐标：4dp 内缩 + half−8dp 与 tab 的 half 不同源）；
 * - **T2 现象 B → D1（真机 R2 处置=直接删除）**：原容器与滑块两处 `shadow(…, clip = true)`
 *   已整块移除，源码字面钉 `.shadow(` 计数归零；R-md 圆角 token 改由 `clip` 承接
 * - **§3.2.4 行内动态校验**：输入即校验的显示与清除、空值不报错、提交态严格校验兜底；
 * - **门语义源码兜底**：不透明底 / 整屏 pointer 消费 / 仅成功关闭 / imePadding 链序——
 *   行为断言在 AppStateTest、WindowInsetsTest、TabBarTest，这里只做源码级回归哨兵。
 */
@RunWith(RobolectricTestRunner::class)
// D3：注册态比登录态多两栏（确认密码+昵称），Robolectric 默认 320x470dp 会让提交按钮被挤到 0 高
// （真机 411x891dp 量级装得下）——测试屏按真机尺寸配置，几何钉仍是相对比较不受影响。
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class LoginOverlayTest {
    @get:Rule
    val rule = createComposeRule()

    /** px → dp：容差换算与 TabBarTest 同口径。 */
    private val density: Float
        get() = rule.density.density

    /**
     * 组合登录门。默认用 AppContainer 仓库（既有用法）；需要走提交链的用例传入
     * [offlineRegisterRepo]——MockEngine 恒 200，测试与突变跑都不打真网。
     */
    private fun setLogin(auth: AuthRepository = AppContainer.authRepo): AppState {
        val state = AppState(initialOverlay = Overlay.Login)
        state.hapticSink = { }
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) { LoginOverlay(state, auth = auth) }
        }
        rule.waitForIdle()
        return state
    }

    /** 仅供测试的内存 token 存（无 Keystore、无磁盘）。 */
    private class FakeTokenStore : TokenStore {
        var access: String? = null
        override fun currentAccess() = access
        override fun currentRefresh() = null
        override suspend fun save(tokens: TokenPair) { access = tokens.access }
        override suspend fun clear() { access = null }
    }

    /** 离线注册仓库：MockEngine 恒回 200 AuthRes（注册链在 JVM 内闭环）。 */
    private fun offlineRegisterRepo(store: TokenStore = FakeTokenStore()): AuthRepository {
        val engine = MockEngine {
            respond(
                """{"access":"A","refresh":"R","user":{"id":1,"username":"abc123","nickname":"abc123"}}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        return AuthRepository(
            AuthApi(createHttpClient("http://t", store, engine), "http://t", store),
            store,
            CoroutineScope(Dispatchers.Unconfined),
        )
    }

    /** 节点中心 x（px）。 */
    private fun centerX(n: SemanticsNode): Float = n.positionInRoot.x + n.size.width / 2f

    // ---------- T2 现象 A：滑块与 tab 同坐标，「注册」必在正中 ----------

    @Test
    fun `login state - slider sits exactly on the login tab cell`() {
        setLogin()
        val slider = rule.onNodeWithTag("loginTabSlider").fetchSemanticsNode()
        // 组合顺序：[0]=页签「登录」、[1]=提交按钮（与 WindowInsetsTest 同口径）
        val loginTab = rule.onAllNodesWithText("登录")[0].fetchSemanticsNode()
        val regTab = rule.onAllNodesWithText("注册")[0].fetchSemanticsNode()
        val tol = 1.5f * density   // px 取整 + weight 均分的亚像素余量

        assertTrue(
            "登录态滑块左沿须与「登录」页签左沿重合（同坐标系），实际差 ${slider.positionInRoot.x - loginTab.positionInRoot.x}px",
            abs(slider.positionInRoot.x - loginTab.positionInRoot.x) <= tol,
        )
        assertTrue(
            "滑块宽须等于一个分格 cellW（= 两页签中心距），实际 ${slider.size.width} vs ${centerX(regTab) - centerX(loginTab)}",
            abs(slider.size.width - (centerX(regTab) - centerX(loginTab))) <= tol,
        )
        assertTrue(
            "滑块中心须压在「登录」文字中心上",
            abs(centerX(slider) - centerX(loginTab)) <= tol,
        )
    }

    @Test
    fun `register state - slider moves a full cell and the label sits dead center`() {
        setLogin()
        rule.onNodeWithText("注册").performClick()      // 此刻「注册」只有页签一个节点
        rule.waitForIdle()

        val slider = rule.onNodeWithTag("loginTabSlider").fetchSemanticsNode()
        val regTab = rule.onAllNodesWithText("注册")[0].fetchSemanticsNode()   // [0]=页签、[1]=按钮
        val loginTab = rule.onAllNodesWithText("登录")[0].fetchSemanticsNode()
        val tol = 1.5f * density

        assertTrue(
            "注册态滑块须整格平移到「注册」页签（左沿重合），实际差 ${slider.positionInRoot.x - regTab.positionInRoot.x}px",
            abs(slider.positionInRoot.x - regTab.positionInRoot.x) <= tol,
        )
        assertTrue(
            "「注册」文字须在滑块正中（T2 验收判据：文字居胶囊正中），中心差 ${centerX(slider) - centerX(regTab)}px",
            abs(centerX(slider) - centerX(regTab)) <= tol,
        )
        assertTrue(
            "滑块须已离开左半格（否则没移动）",
            centerX(slider) - centerX(loginTab) > slider.size.width / 2f,
        )
        assertTrue(
            "滑块宽须等于一个分格 cellW",
            abs(slider.size.width - (centerX(regTab) - centerX(loginTab))) <= tol,
        )
        assertTrue(
            "滑块高须与页签高一致（同一坐标系的纵向维）",
            abs(slider.size.height - regTab.size.height) <= tol,
        )
    }

    // ---------- T2 现象 B → D1 阴影归零 + R-md：源码字面钉（行内计数由源码字面断言） ----------

    @Test
    fun `capsule source - shared cell coordinates, zero shadow and R-md token`() {
        val src = loginOverlaySource()
        // 先剥行内/整行注释再钉字面——否则注释里写的 `clip = true` 会把计数抬高（M3 突变实测存活）
        val code = src.lines().joinToString("\n") { it.substringBefore("//") }

        // §3.2.1 坐标统一（A-06 根因修法）
        assertTrue("滑块与 tab 须共用 BoxWithConstraints 的 cellW = maxWidth / 2", code.contains("cellW = maxWidth / 2"))
        assertTrue("滑块位移只乘 cellW（x ∈ {0, cellW}）", code.contains("(progress * cellW.toPx())"))
        assertFalse("旧两套坐标 `half - 8.dp` 必须消失", code.contains("half - 8.dp"))
        assertFalse("旧 `val half` 分段必须消失", code.contains("val half"))

        // D1（真机 R2 处置=直接删除）：容器与滑块的 .shadow( 两处整块移除 → 源码计数必须为 0
        assertEquals(
            "D1：LoginOverlay 源码不得再出现 .shadow(（胶囊+滑块阴影已删）",
            0,
            Regex("""\.shadow\(""").findAll(code).count(),
        )
        assertTrue(
            "圆角裁剪 .clip( 保留（R-md 圆角不随阴影一起删）",
            code.contains(".clip(RoundedCornerShape(SchedulesyncDefaults.Radius.Md)"),
        )

        // R-md token 化（硬约束 4：12 → 14）
        assertTrue("容器圆角须走 R-md token", code.contains("RoundedCornerShape(SchedulesyncDefaults.Radius.Md)"))
        assertFalse("旧 12dp 硬编码必须消失", code.contains("12.dp"))
        assertTrue(
            "滑块圆角 10dp 须由 R-md − 内距推导（与容器同心）",
            code.contains("RoundedCornerShape(SchedulesyncDefaults.Radius.Md - SchedulesyncDefaults.Space.Xs)"),
        )
        assertTrue("内 padding 4dp 须走 Space.Xs token", code.contains(".padding(SchedulesyncDefaults.Space.Xs)"))

        // §3.2.4 行内校验接线
        assertTrue("用户名输入即校验", code.contains("userError = liveUsernameError(username)"))
        assertTrue("密码输入即校验", code.contains("passError = livePasswordError(v)"))
        assertTrue("错误行内用 bodySmall + error（不弹系统层）", code.contains("style = MaterialTheme.typography.bodySmall"))

        // 门语义源码哨兵（行为断言在 AppStateTest / WindowInsetsTest / TabBarTest）
        // 锚到同一调用链：门底必须紧跟门自身的 fillMaxSize（160 字符内）。
        // 裸 contains 会被滑块 LoginOverlay.kt:157 的同串 background 假阳性满足——
        // 删掉门的不透明底仍绿，而这是红线唯一防线（Robolectric 测不了不透明）。
        assertTrue(
            "门①不透明底（须挂在门 fillMaxSize 链上，滑块背景不得顶替）",
            Regex(
                """\.fillMaxSize\(\)[\s\S]{0,160}?\.background\(MaterialTheme\.colorScheme\.surface\)""",
            ).containsMatchIn(code),
        )
        assertTrue("门②整屏 pointer 消费（no-op 吞点击）", code.contains(".pointerInput(Unit) { detectTapGestures { } }"))
        assertTrue(
            "门②' imePadding 在 pointerInput 之后（链序：底与消费仍是整个 fillMaxSize）",
            code.indexOf(".pointerInput(Unit)") < code.indexOf(".imePadding()"),
        )
        assertTrue("门③仅登录/注册成功才关闭（dismissGate 唯一出口）", code.contains("state.dismissGate()"))
        assertTrue("动效仍消费 Motion.TabMorph（M3 归 T-13，未顺手改）", code.contains("animationSpec = Motion.TabMorph"))
    }

    // ---------- §3.2.5 M8 按下态（终审裁定归终审修复波） ----------

    @Test
    fun `submit button carries the M8 press feedback`() {
        val code = loginOverlaySource()
        assertTrue(
            "M8 时长/缓动字面：tween(100, easing = Motion.easeOutApple())",
            code.contains("tween(100, easing = Motion.easeOutApple())"),
        )
        assertTrue("按下态取样：collectIsPressedAsState", code.contains("submitInteraction.collectIsPressedAsState()"))
        assertTrue("提交按钮消费自己的 interactionSource", code.contains("interactionSource = submitInteraction"))
        assertTrue("8% 叠加取 M8 常量 TabPressAlpha", code.contains("TabPressAlpha * submitPressT"))
        assertTrue("叠加落点 = 按钮底色 containerColor", code.contains("containerColor = lerp("))
    }

    // ---------- §3.2.4 行内动态校验 ----------

    @Test
    fun `username validates while typing and clears when fixed`() {
        setLogin()
        rule.onNodeWithText("用户名").performTextInput("a")
        rule.waitForIdle()
        rule.onNodeWithText("3-32 位，小写字母/数字/下划线").assertExists()   // 输入即校验（未失焦已报）

        rule.onNodeWithText("用户名").performTextInput("bc")                  // → abc 合法
        rule.waitForIdle()
        rule.onNodeWithText("3-32 位，小写字母/数字/下划线").assertDoesNotExist()  // 改对即清除
    }

    @Test
    fun `password validates while typing and clears when fixed`() {
        setLogin()
        rule.onNodeWithText("密码").performTextInput("12345")
        rule.waitForIdle()
        rule.onNodeWithText("密码至少 6 位").assertExists()

        rule.onNodeWithText("密码").performTextInput("6")                     // → 123456 合法
        rule.waitForIdle()
        rule.onNodeWithText("密码至少 6 位").assertDoesNotExist()
    }

    @Test
    fun `empty fields show no inline error until submit - and submit keeps the gate`() {
        val state = setLogin()

        // 空值不算错（还没输入不报红）
        rule.onNodeWithText("3-32 位，小写字母/数字/下划线").assertDoesNotExist()
        rule.onNodeWithText("密码至少 6 位").assertDoesNotExist()

        // 提交态严格校验兜底（live 校验的空值豁免不能削弱提交）
        rule.onAllNodesWithText("登录")[1].performClick()                     // [0]=页签、[1]=提交按钮
        rule.waitForIdle()
        rule.onNodeWithText("3-32 位，小写字母/数字/下划线").assertExists()
        rule.onNodeWithText("密码至少 6 位").assertExists()

        // 门不变式：校验失败不得解门（仅登录/注册成功才关闭）
        assertEquals("空提交后 Login 门必须仍在（S-01 唯一出口）", Overlay.Login, state.overlay)
    }

    // ---------- D3：确认密码 ----------

    @Test
    fun `register mode - confirm field renders, blocks mismatched submit and clears when fixed`() {
        val state = setLogin(offlineRegisterRepo())   // 离线仓库：即便校验被突变也不会打真网
        rule.onNodeWithText("注册").performClick()          // 此刻「注册」只有页签一个节点
        rule.waitForIdle()
        rule.onNodeWithText("确认密码").assertExists()      // 随 register 分支渲染

        rule.onNodeWithText("用户名").performTextInput("abc123")
        rule.onNodeWithText("密码").performTextInput("secret6")
        rule.onNodeWithText("确认密码").performTextInput("secret7")
        rule.waitForIdle()
        rule.onNodeWithText("两次输入的密码不一致").assertExists()   // 输入即校验（与既有行内校验同款）

        rule.onAllNodesWithText("注册")[1].performClick()   // [0]=页签、[1]=提交按钮
        rule.waitForIdle()
        rule.onNodeWithText("两次输入的密码不一致").assertExists()   // 提交态严格校验拦截
        assertEquals("D3：两次不一致不得解门（S-01 唯一出口）", Overlay.Login, state.overlay)

        // 密码改到与确认一致 → 确认框错误同步清除（密码改动触发的重判接线）
        rule.onNodeWithText("密码").performTextClearance()
        rule.onNodeWithText("密码").performTextInput("secret7")
        rule.waitForIdle()
        rule.onNodeWithText("两次输入的密码不一致").assertDoesNotExist()
    }

    @Test
    fun `confirm field disappears when switching back to login`() {
        setLogin()
        rule.onNodeWithText("确认密码").assertDoesNotExist()   // 登录态不渲染
        rule.onNodeWithText("注册").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("确认密码").assertExists()
        rule.onAllNodesWithText("登录")[0].performClick()      // [0]=页签（[1]=提交按钮=注册态文案）
        rule.waitForIdle()
        rule.onNodeWithText("确认密码").assertDoesNotExist()   // 切回登录即消失
    }

    /** D3「成功注册不受影响」：两次一致 → 提交照常走 register 成功链关门。 */
    @Test
    fun `register success - matched confirm keeps the success chain and closes the gate`() {
        val store = FakeTokenStore()
        val state = setLogin(offlineRegisterRepo(store))

        rule.onNodeWithText("注册").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("用户名").performTextInput("abc123")
        rule.onNodeWithText("密码").performTextInput("secret6")
        rule.onNodeWithText("确认密码").performTextInput("secret6")
        rule.waitForIdle()
        rule.onNodeWithText("两次输入的密码不一致").assertDoesNotExist()

        rule.onAllNodesWithText("注册")[1].performClick()   // [0]=页签、[1]=提交按钮
        rule.waitUntil(5_000) { state.overlay == null }
        assertEquals("注册成功 → dismissGate 关门（S-01 唯一出口）", null, state.overlay)
        assertEquals("token 已落盘（成功链未被 D3 破坏）", "A", store.access)
    }

    // ---------- D2：错误透传（bad_request/400 不再谎报网络异常） ----------

    @Test
    fun `error mapping - bad_request passes the server message through and network failures keep the copy`() {
        assertEquals(
            "服务端 400 message 非空 → 透传",
            "请求体不是合法 JSON",
            loginErrorText("bad_request", "请求体不是合法 JSON", 400),
        )
        assertEquals(
            "无信封、仅 status=400 也透传",
            "用户名须为 3-32 位小写字母/数字/下划线",
            loginErrorText("400", "用户名须为 3-32 位小写字母/数字/下划线", 400),
        )
        assertEquals(
            "bad_request 但 message 空白 → 兜底原文案",
            "网络异常，稍后再试",
            loginErrorText("bad_request", "   ", 400),
        )
        assertEquals(
            "已知业务码走既有表，不被服务端 message 顶掉",
            "用户名已被注册",
            loginErrorText("username_taken", "服务器原文", 400),
        )
        assertEquals(
            "网络真异常（IOException → code/status 均 null）仍走原文案",
            "网络异常，稍后再试",
            loginErrorText(null),
        )
    }

    /** 从测试工作目录向上找 LoginOverlay.kt（Gradle 测试工作目录为模块目录，仓库层级未知时兜底）。 */
    private fun loginOverlaySource(): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            val rel = "src/main/java/com/schedulesync/app/ui/LoginOverlay.kt"
            listOf(java.io.File(dir, rel), java.io.File(dir, "app/$rel")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 LoginOverlay.kt（工作目录 ${java.io.File(".").absolutePath}）")
    }
}
