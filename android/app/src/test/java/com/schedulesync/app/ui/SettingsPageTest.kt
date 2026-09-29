package com.schedulesync.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.DesignTokens
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.design.meetsTextContrast
import com.schedulesync.app.network.PairApi
import com.schedulesync.app.network.TokenProvider
import com.schedulesync.app.ui.settings.PairingController
import com.schedulesync.app.ui.settings.SettingsKeys
import com.schedulesync.app.ui.settings.SettingsPageImpl
import com.schedulesync.app.ui.settings.SettingsSwatchColorTag
import com.schedulesync.app.ui.settings.SettingsSwatchHitTag
import com.schedulesync.app.ui.settings.colorHex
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T-11 §3.5 设置页的可回归断言（间距 token / 分区标题色 / 色块 48dp 命中 / 占位卡降级 / 复制反馈）。
 *
 * 覆盖硬约束 1–5、7 的 JVM 侧证据：
 * - 色块命中区 ≥48dp（数值）+ 视觉 26dp 不变 + 选色仍走 onPrefChange 缝（选色逻辑零改动）；
 * - 分区标题 `titleSmall` + `textSecondary`（分区色不再两义），两套主题均达文字级 4.5:1；
 * - 间距 token：分区间距 L(24dp)、卡内距 M(16dp)，12/14/10/6 散值清零；
 * - 「教务导入」一行灰字 + 源码无禁用按钮（不实现功能）；
 * - 暗色三选入口与 system 默认字面未变，写入缝仍落 `prefs_dark_mode`；
 * - 删除确认震动保持 WARNING、AlertDialog 问句标题与「重置/取消」未动；
 * - T-13 §2.5/§3.5.6 新增两处 LIGHT：色块选中与开关切换（各恰好一发 + 可见反馈核对）；
 * - 复制反馈：`labelLarge` 文字按钮 + 48dp 命中 + 行内「已复制」，`setPrimaryClip` 真落剪贴板。
 *
 * 源码读取与剥注释同 PairingSheetTest / EditPageSheetTest。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsPageTest {
    @get:Rule
    val rule = createComposeRule()

    private val density: Float
        get() = rule.density.density

    private val haptics = mutableListOf<HapticLevel>()
    private val prefs = mutableMapOf<String, String>()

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

    /** 直接组合设置页（暗色参数、写入缝、震动、engine 回调全部注入）。 */
    private fun settings(
        pairing: PairingController? = null,
        courses: List<CourseEntity> = listOf(sampleCourse()),
        darkMode: String = SettingsKeys.DARK_SYSTEM,
        onLogout: (suspend () -> Unit)? = null,
    ) {
        haptics.clear()
        prefs.clear()
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                SettingsPageImpl(
                    courses = courses,
                    pairing = pairing,
                    darkMode = darkMode,
                    onPrefChange = { k, v -> prefs[k] = v },
                    onUpdateCourse = { _, _ -> },
                    onAfterReset = {},
                    onLogout = onLogout,
                    haptic = { haptics.add(it) },
                )
            }
        }
        rule.waitForIdle()
    }

    // ---------- Mock 后端（invite 立即回码） ----------

    private val noToken = object : TokenProvider { override fun current(): String? = null }

    private fun MockRequestHandleScope.jsonOk(body: String) = respond(
        body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
    )

    /** [code] 以 JSON 字面回给 invite（如 `"ABCD1234"`，含引号）。 */
    private fun clientOf(code: String): HttpClient {
        val engine = MockEngine { req ->
            if (req.url.encodedPath.endsWith("pair/invite")) jsonOk("""{"code":"$code","paired":false}""")
            else jsonOk("{}")
        }
        return HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
        }
    }

    private fun controller(code: String = "ABCD1234") =
        PairingController(PairApi(clientOf(code), "http://test", noToken))

    // ---------- 源码读取（与 PairingSheetTest 同法） ----------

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

    private fun settingsSource(): String =
        sourceOf("src/main/java/com/schedulesync/app/ui/settings/SettingsPageImpl.kt")

    /** 剥注释（块注释 + 行注释）并归一行尾——注释里的字面会让源码钉假绿/假红。 */
    private fun stripped(text: String): String =
        text
            .replace("\r\n", "\n")
            .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .replace(Regex("//.*"), "")
            .lines()
            .joinToString("\n") { it.trimEnd() }

    private fun settingsSrc(): String = stripped(settingsSource())

    /** 第 [index] 个色块的命中区节点（外观卡有 A/B 两行，同序号先 A 后 B）。 */
    private fun swatchHit(index: Int, row: Int = 0) =
        rule.onAllNodesWithTag(SettingsSwatchHitTag + index, useUnmergedTree = true).get(row)

    // ---------- 1 A-14：色块命中 48dp + 视觉 26dp + 选色缝零改动 ----------

    @Test
    fun `swatch hit box is 48dp wide and tall while the visual circle stays 26dp`() {
        settings()

        for (i in 0 until SchedulesyncDefaults.CoursePalette.size) {
            val hits = rule.onAllNodesWithTag(SettingsSwatchHitTag + i, useUnmergedTree = true)
                .fetchSemanticsNodes()
            assertEquals("色块 $i 在主题色 A/B 两行各一个命中区", 2, hits.size)
            for (hit in hits) {
                assertTrue(
                    "色块 $i 命中宽须 ≥48dp（实际 ${hit.size.width / density}dp）",
                    hit.size.width >= 48f * density - 1f,
                )
                assertTrue(
                    "色块 $i 命中高须 ≥48dp（实际 ${hit.size.height / density}dp）",
                    hit.size.height >= 48f * density - 1f,
                )
            }
        }
        val visuals = rule.onAllNodesWithTag(SettingsSwatchColorTag + "0", useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertEquals("视觉圆 A/B 两行各一", 2, visuals.size)
        for (v in visuals) {
            assertEquals("视觉 26dp 不变", 26f, v.size.width / density, 0.5f)
            assertEquals("视觉 26dp 不变", 26f, v.size.height / density, 0.5f)
        }

        val src = settingsSrc()
        assertTrue(
            "命中区由 48dp 外框承接点击（T-09 同构：外框 clickable + 内圆居中；T-13 接 LIGHT）",
            src.contains(".size(48.dp)") && src.contains(".clickable { haptic(HapticLevel.LIGHT); onSelect(hex) }"),
        )
        assertTrue("视觉仍 26dp", src.contains(".size(26.dp)"))
        assertTrue(
            "内圆挂在 48dp 命中区里（非外框上色）",
            src.contains("Box(swatch.testTag(SettingsSwatchColorTag + i)) {}"),
        )
    }

    @Test
    fun `swatch click still writes the selected hex through the pref seam`() {
        settings()

        swatchHit(0, row = 0).performClick()   // 主题色 A 行第一个
        rule.waitForIdle()
        assertEquals(
            "选色逻辑零改动：写 THEME_COLOR_A 的 8 位大写 hex",
            colorHex(SchedulesyncDefaults.CoursePalette[0]),
            prefs[SettingsKeys.THEME_COLOR_A],
        )

        swatchHit(1, row = 1).performClick()   // 主题色 B 行第二个
        rule.waitForIdle()
        assertEquals(
            "主题色 B 同缝",
            colorHex(SchedulesyncDefaults.CoursePalette[1]),
            prefs[SettingsKeys.THEME_COLOR_B],
        )
        assertEquals(
            "§2.5 色块选中（T-13 新增）：两次点选各 fire 一次 LIGHT，无多震动",
            listOf(HapticLevel.LIGHT, HapticLevel.LIGHT), haptics,
        )
    }

    // ---------- 2 §3.5.1 分区标题色不再两义 ----------

    @Test
    fun `section title color uses textSecondary token instead of the theme color`() {
        settings()

        val src = settingsSrc()
        assertTrue(
            "分区标题 = titleSmall + textSecondary token（§3.5.1 字面）",
            src.contains("titleSmall, color = LocalDesignTokens.current.textSecondary"),
        )
        assertFalse(
            "分区标题不再吃主题色（primary 只表示当前选中）",
            src.contains("titleSmall, color = MaterialTheme.colorScheme.primary"),
        )
        assertTrue(
            "主题色让给强调位：邀请码大码仍用 colorScheme.primary，且过 §2.1.1 亮度闸门" +
                "（落底 bgCard，失守降级 textPrimary）",
            src.contains("headlineMedium") &&
                src.contains(
                    "color = MaterialTheme.colorScheme.primary.asTextOn(tokens.bgCard, tokens.textPrimary)",
                ),
        )
        // 分区标题色在两套主题的卡片底都要 ≥4.5:1（token 层已有值，此处钉消费合法性）
        for ((name, t) in listOf("light" to DesignTokens.Light, "dark" to DesignTokens.Dark)) {
            assertTrue(
                "$name textSecondary on bgCard 须 ≥4.5:1",
                meetsTextContrast(t.textSecondary, t.bgCard),
            )
        }
        assertTrue("标题字阶 titleSmall 保持", src.contains("MaterialTheme.typography.titleSmall"))
    }

    // ---------- 3 §3.5.1 间距节奏（token） ----------

    @Test
    fun `spacing rhythm uses L between cards and M inside them`() {
        settings()

        assertEquals("L = 24dp 分区间距", 24f, SchedulesyncDefaults.Space.L.value)
        assertEquals("M = 16dp 卡内距", 16f, SchedulesyncDefaults.Space.M.value)
        assertEquals("S = 8dp 行内间距", 8f, SchedulesyncDefaults.Space.S.value)

        val src = settingsSrc()
        assertTrue(
            "分区间距走 Space.L",
            src.contains("verticalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.L)"),
        )
        assertTrue(
            "卡内距走 Space.M",
            src.contains("Column(Modifier.padding(SchedulesyncDefaults.Space.M)"),
        )
        assertTrue(
            "页面留白走 Space.M",
            src.contains(
                ".padding(horizontal = SchedulesyncDefaults.Space.M, vertical = SchedulesyncDefaults.Space.M)",
            ),
        )
        assertTrue(
            "T-11① 标题与首色块之间补 Space.S 起始留白（weight(1f) 吃掉 SpaceBetween 余量致 0 间距）",
            src.contains(".padding(start = SchedulesyncDefaults.Space.S)"),
        )
        assertFalse("12dp 分区间距清零", src.contains("spacedBy(12.dp)"))
        assertFalse("14dp 卡内距清零", src.contains("padding(14.dp)"))
        assertFalse("6dp 散间距清零", src.contains("spacedBy(6.dp)"))
        assertFalse("10dp 散间距清零", src.contains("vertical = 10.dp"))
    }

    // ---------- 4 A-14 占位卡降级 ----------

    @Test
    fun `import placeholder degrades to one gray line with no disabled button`() {
        settings()

        rule.onNodeWithText("教务导入 · 计划 3 提供").assertExists()
        rule.onNodeWithText("计划 3 落地").assertDoesNotExist()

        val src = settingsSrc()
        assertFalse("源码钉：整页无禁用按钮（占位卡不摆点了没反应的控件）", src.contains("enabled = false"))
        assertFalse("源码钉：无空 onClick 按钮", src.contains("Button(onClick = {}"))
        assertFalse("源码钉：不再有分区标题外的占位按钮文案", src.contains("计划 3 落地"))
        assertTrue(
            "占位说明字面（§3.5.3）",
            src.contains("\"教务导入 · 计划 3 提供\""),
        )
        assertTrue(
            "一行灰字 = bodySmall + textSecondary token",
            src.contains("MaterialTheme.typography.bodySmall") && src.contains("color = tokens.textSecondary"),
        )
        val placeholder = rule.onNodeWithText("教务导入 · 计划 3 提供")
        assertFalse(
            "占位行不可点——它不是按钮（A-14）",
            placeholder.fetchSemanticsNode().config.contains(SemanticsActions.OnClick),
        )
    }

    // ---------- 5 硬约束 5：暗色三选保持 ----------

    @Test
    fun `dark three way entry keeps its three options and the system default`() {
        settings()

        rule.onNodeWithText("跟随系统").assertExists()
        rule.onNodeWithText("浅色").assertExists()
        rule.onNodeWithText("深色").assertExists()

        rule.onNodeWithText("浅色").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("写入缝仍是 prefs_dark_mode", "light", prefs[SettingsKeys.DARK_MODE])

        val src = settingsSrc()
        assertTrue(
            "三选入口字面未变（§2.7 保持）",
            src.contains("SettingsKeys.DARK_SYSTEM to \"跟随系统\"") &&
                src.contains("SettingsKeys.DARK_LIGHT to \"浅色\"") &&
                src.contains("SettingsKeys.DARK_DARK to \"深色\""),
        )
        assertTrue(
            "默认仍 system",
            src.contains("darkMode: String = SettingsKeys.DARK_SYSTEM"),
        )
        assertEquals("DARK_SYSTEM 值未动", "system", SettingsKeys.DARK_SYSTEM)
        assertTrue("三选仍走 FilterChip", src.contains("FilterChip(selected = dark == v"))
    }

    // ---------- 6 硬约束 4：删除确认震动与 AlertDialog 字面保持 ----------

    @Test
    fun `delete confirmation still fires WARNING and keeps its dialog wording`() {
        settings()

        rule.onNodeWithText("重置全部课程色").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("删除确认震动字面保持 WARNING", listOf(HapticLevel.WARNING), haptics)

        rule.onNodeWithText("重置全部课程色？").assertExists()   // 问句标题
        rule.onNodeWithText("重置").assertExists()
        rule.onNodeWithText("取消").assertExists()

        rule.onNodeWithText("取消").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("重置全部课程色？").assertDoesNotExist()
        assertEquals("取消不触发重置", listOf(HapticLevel.WARNING), haptics)

        val src = settingsSrc()
        assertTrue(
            "WARNING 调用点字面未变",
            src.contains("onClick = { haptic(HapticLevel.WARNING); confirmReset = true }"),
        )
        assertEquals(
            "设置页震动调用点=3：WARNING 重置 + LIGHT 色块 + LIGHT 开关（§2.5/§3.5.6 新增两处）",
            3,
            Regex("""haptic\(HapticLevel""").findAll(src).count(),
        )
        assertEquals(
            "LIGHT 调用点恰为两处（色块选中 / 开关切换）",
            2,
            Regex("""haptic\(HapticLevel\.LIGHT""").findAll(src).count(),
        )
        assertFalse("无新增 SUCCESS 级别", src.contains("HapticLevel.SUCCESS"))
        assertTrue("AlertDialog 结构保持", src.contains("AlertDialog("))
    }

    // ---------- §3.5.5 危险操作 warning 色（终审裁定归终审修复波） ----------

    @Test
    fun `reset trigger writes its label in the warning token`() {
        val src = settingsSrc()
        assertTrue(
            "「重置全部课程色」文字取 tokens.warning（§3.5.5 危险操作色，回退即红）",
            src.contains("Text(\"重置全部课程色\", color = tokens.warning)"),
        )
        // warning 是成对语义色，作文字必须两主题都过 4.5（落底 bgCard）
        for ((name, t) in listOf("light" to DesignTokens.Light, "dark" to DesignTokens.Dark)) {
            assertTrue(
                "$name warning on bgCard 须 ≥4.5:1",
                meetsTextContrast(t.warning, t.bgCard),
            )
        }
    }

    // ---------- 7 §3.5.4 复制反馈 ----------

    @Test
    fun `invite copy switches to inline confirmation with a 48dp labelLarge button`() {
        settings(pairing = controller("ABCD1234"))

        rule.onNodeWithText("邀请码").performScrollTo().performClick()
        rule.waitUntil(15_000) {
            rule.onAllNodesWithText("ABCD1234").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        rule.onNodeWithText("ABCD1234").assertExists()

        val copyBefore = rule.onNodeWithText("复制")
        val copyHeight = copyBefore.fetchSemanticsNode().size.height / density
        assertTrue("复制按钮命中高须 ≥48dp（实际 ${copyHeight}dp）", copyHeight >= 48f - 1f)

        copyBefore.performClick()
        rule.waitForIdle()

        rule.onNodeWithText("已复制").assertExists()   // 行内确认
        val clipboard = org.robolectric.RuntimeEnvironment.getApplication()
            .getSystemService(android.content.ClipboardManager::class.java)
        assertEquals(
            "setPrimaryClip 真落剪贴板",
            "ABCD1234",
            clipboard.primaryClip?.getItemAt(0)?.text?.toString(),
        )

        val src = settingsSrc()
        assertTrue("命中 48dp 字面", src.contains("Modifier.heightIn(min = 48.dp)"))
        assertTrue("labelLarge 文字按钮字面", src.contains("style = MaterialTheme.typography.labelLarge"))
        assertTrue("复制仍走 setPrimaryClip", src.contains("setPrimaryClip"))
        assertTrue(
            "行内确认字面（§3.5.4）",
            src.contains("if (copied) \"已复制\" else \"复制\""),
        )
        assertEquals(
            "复制反馈不新增震动；全文件震动调用点=3（WARNING 色重置 + LIGHT 色块 + LIGHT 开关）",
            3,
            Regex("""haptic\(HapticLevel""").findAll(src).count(),
        )
    }

    // ---------- T-13 §3.5.6 / §2.5：开关切换 LIGHT（新增行） ----------

    @Test
    fun `switch toggle fires LIGHT once and the switch position is the visible feedback`() {
        settings()

        val toggles = rule.onAllNodes(isToggleable())
        assertEquals("全页仅一个开关（纪念日挂件）", 1, toggles.fetchSemanticsNodes().size)
        toggles.get(0).performScrollTo().performClick()
        rule.waitForIdle()

        assertEquals("开关切换恰好一次 LIGHT（无多震动）", listOf(HapticLevel.LIGHT), haptics)
        toggles.get(0).assertIsOn()   // 可见反馈：开关拨动位（震动关掉仍有状态变化）
        assertEquals(
            "写入缝仍落 ANNIVERSARY_ENABLED",
            "true", prefs[SettingsKeys.ANNIVERSARY_ENABLED],
        )

        val src = settingsSrc()
        assertTrue(
            "§3.5.6 字面：Switch 的 onCheckedChange 内先打 LIGHT",
            src.contains("Switch(checked = anni, onCheckedChange = {") &&
                Regex("""haptic\(HapticLevel\.LIGHT""").findAll(src).count() == 2,
        )
    }

    // ---------- 条 4：退出登录 / 切换账号 ----------

    @Test
    fun `logout entry uses a warning text button and only the dialog confirm invokes the host`() {
        var loggedOut = 0
        settings(onLogout = { loggedOut++ })

        val trigger = rule.onNodeWithText("退出登录").performScrollTo()
        trigger.performClick()
        rule.waitForIdle()

        rule.onNodeWithText("退出登录？").assertExists()   // 问句式标题（与「重置全部课程色？」同构）
        rule.onNodeWithText("退出").assertExists()
        rule.onNodeWithText("取消").assertExists()
        assertEquals("打开确认框不得先执行退出", 0, loggedOut)

        rule.onNodeWithText("取消").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("退出登录？").assertDoesNotExist()
        assertEquals("取消不得执行退出", 0, loggedOut)

        rule.onNodeWithText("退出登录").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("退出").performClick()
        rule.waitForIdle()
        assertEquals("确认后调用宿主退出回调恰一次", 1, loggedOut)
        rule.onNodeWithText("退出登录？").assertDoesNotExist()

        assertEquals(
            "退出登录不新增震动点（§2.5 震动表本轮未授权新增）",
            emptyList<HapticLevel>(),
            haptics,
        )

        val src = settingsSrc()
        assertTrue(
            "入口 = warning 语义文字按钮（§3.5.5 危险操作色，同「重置全部课程色」）",
            src.contains("Text(\"退出登录\", color = tokens.warning)"),
        )
        assertTrue(
            "入口命中区 48dp（同复制按钮口径）",
            src.contains("Modifier.heightIn(min = 48.dp)"),
        )
        assertTrue(
            "宿主未注入时按钮禁用（不摆点了没反应的按钮，A-14 同口径）",
            src.contains("enabled = onLogout != null"),
        )
        assertTrue("确认后走注入回调（本页不自持 session）", src.contains("scope.launch { logout() }"))
    }

    /**
     * 条 4 的链路钉：设置页只调用注入回调 → 宿主接 `authRepo.logout` → 既有 session 门见
     * LOGGED_OUT 开登录门、LOGGED_IN 走 `dismissGate`（门五语义零动：只调用、不修改）。
     */
    @Test
    fun `logout wiring - settings calls the host, the host clears the session, the existing gate opens`() {
        settings()

        val settings = settingsSrc()
        assertTrue(
            "设置页把退出交给注入的回调（不直接碰 AuthRepository/AppState）",
            settings.contains("onLogout: (suspend () -> Unit)? = null") &&
                settings.contains("scope.launch { logout() }"),
        )

        val main = sourceOf("src/main/java/com/schedulesync/app/MainActivity.kt")
        assertTrue(
            "宿主把 authRepo.logout 接到设置页",
            main.contains("onLogout = { AppContainer.authRepo.logout() }"),
        )
        assertTrue(
            "既有 session 门：LOGGED_OUT → 开登录门（退出后回门的唯一路径，未新增）",
            main.contains("if (session == SessionState.LOGGED_OUT) state.open(Overlay.Login)"),
        )
        assertTrue(
            "既有解门链保持：LOGGED_IN → dismissGate（再登录成功链不动）",
            main.contains("state.dismissGate()"),
        )

        val repo = sourceOf("src/main/java/com/schedulesync/app/auth/AuthRepository.kt")
        assertTrue("退出只经本地清退（clear + LOGGED_OUT）", repo.contains("suspend fun logout() = expireSession()"))
    }
}
