package com.schedulesync.app.ui.splash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 条 11 接线红线的源码证据（JVM 快套件，无 Robolectric）：
 *
 * - **门五语义零动**（简报红线 1）：`MainActivity` 三处门语句（原 :123 AppState 构造 /
 *   :189 LOGGED_OUT→Login / :191 dismissGate）逐字保持，`AppState` 门判定体逐字保持；
 * - **Splash 独立于门之外**：开场遮罩在 `MainScreen` 之后组合（同 Box 后组合 = 后绘制，
 *   盖住门与课表），且遮罩接线不写门状态（不碰 overlay/loginGate/dismissGate）。
 */
class StartupWiringTest {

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

    private val mainActivity =
        "src/main/java/com/schedulesync/app/MainActivity.kt"
    private val appState =
        "src/main/java/com/schedulesync/app/ui/AppState.kt"

    @Test
    fun `MainActivity - the three gate statements stay verbatim`() {
        val src = sourceOf(mainActivity)
        assertTrue(
            "门构造（原 :123）须逐字保持：AppState(initialOverlay = initialOverlayFor(...))",
            src.contains("val state = remember { AppState(initialOverlay = initialOverlayFor(auth.session.value)) }"),
        )
        assertTrue(
            "LOGGED_OUT→Login（原 :189）须逐字保持",
            src.contains("if (session == SessionState.LOGGED_OUT) state.open(Overlay.Login)"),
        )
        assertTrue(
            "dismissGate（原 :191）须逐字保持",
            src.contains("state.dismissGate()"),
        )
    }

    @Test
    fun `MainActivity - the splash layers outside the gate after MainScreen`() {
        val src = sourceOf(mainActivity)
        val blockStart = src.indexOf("// 条 11 预处理")
        val mainIdx = src.indexOf("MainScreen(")
        val splashIdx = src.indexOf("StartupSplash(")
        assertTrue("MainScreen 组合点须存在", mainIdx >= 0)
        assertTrue(
            "开场遮罩须在 MainScreen 之后组合（同 Box 后组合=后绘制，独立遮罩层盖住门与课表）",
            splashIdx > mainIdx,
        )
        // 评审 M2：原作用域 = 遮罩调用到文件尾（尾串只剩右括号 → 三条否定断言近乎恒真）。
        // 收窄到 U6 接线块（「条 11 预处理」注释 → MainScreen 调用前）——本轮新增接线的全集，
        // 门状态写入混进这段必红；遮罩调用到文件尾保留为次级防线。
        assertTrue("U6 接线块标记须存在（否则本断言空转）", blockStart in 0 until mainIdx)
        val u6Block = src.substring(blockStart, mainIdx)
        assertFalse("U6 接线块内不得写 dismissGate", u6Block.contains("dismissGate"))
        assertFalse(
            "U6 接线块内不得开/关 overlay",
            u6Block.contains("state.open(") || u6Block.contains("state.close("),
        )
        assertFalse("U6 接线块内不得读 loginGateShowing", u6Block.contains("loginGateShowing"))
        // 遮罩接线点之后不得再写门状态（门的唯一出口仍只在 session 门与登录成功链路）
        val tail = src.substring(splashIdx)
        assertFalse("遮罩接线不得触碰 dismissGate", tail.contains("dismissGate"))
        assertFalse("遮罩接线不得直接开/关 overlay", tail.contains("state.open(") || tail.contains("state.close("))
        assertFalse("遮罩接线不得读 loginGateShowing", tail.contains("loginGateShowing"))
    }

    @Test
    fun `MainActivity - the mask is gated by the fresh start flag`() {
        val src = sourceOf(mainActivity)
        assertTrue(
            "首入判定须为 savedInstanceState == null（评审 I-2：重建不重播开场遮罩）",
            src.contains("val freshStart = savedInstanceState == null"),
        )
        assertTrue("prep 接线须放行首入判定", src.contains("maskEnabled = freshStart"))
        assertFalse("不得恒放行遮罩（重建会重播 1-2s 开场）", src.contains("maskEnabled = true"))
    }

    @Test
    fun `AppState - the gate semantics bodies stay verbatim`() {
        val src = sourceOf(appState)
        assertTrue(
            "initialOverlayFor 判定体须逐字保持",
            src.contains("fun initialOverlayFor(session: SessionState): Overlay? ="),
        )
        assertTrue(
            "首帧免门口径须逐字保持（LOGGED_IN → null）",
            src.contains("if (session == SessionState.LOGGED_IN) null else Overlay.Login"),
        )
        assertTrue(
            "loginGateShowing 口径须逐字保持",
            src.contains("val loginGateShowing: Boolean get() = overlay == Overlay.Login"),
        )
        assertTrue(
            "dismissGate 唯一出口须逐字保持",
            src.contains("if (overlay == Overlay.Login) overlay = null"),
        )
        assertTrue(
            "门在场时 close 拒收的守卫须逐字保持",
            src.contains("if (loginGateShowing) return          // S-01：门不可被 close 关掉（唯一出口见 dismissGate）"),
        )
    }
}
