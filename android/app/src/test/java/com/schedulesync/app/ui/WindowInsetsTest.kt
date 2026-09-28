package com.schedulesync.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.WindowCompat
import com.schedulesync.app.StatusBarIconTint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T-02 §3.3 全局 WindowInsets 的可回归断言（真机 T3 关掉的 JVM 侧证据）。
 *
 * Robolectric 没有真机状态栏/手势条/键盘 → 向组合视图注入假 [WindowInsets]，
 * 用 **delta 法**（同一布局在 0 与 N 两档 insets 下的位置差）断言让位量，
 * 与 density、行内 padding 无关，不依赖 Robolectric 的默认 insets 值。
 *
 * 覆盖 §3.3 四行规范：
 * - 根 `Column` 吃 `statusBarsPadding`（标题整体下移 = 状态栏高；同档 cutout 顶值不重复内缩）；
 * - 根 `Column` 吃 `displayCutoutPadding`（横屏左挖孔 → 内容右移）；
 * - `TabBar` 吃 `navigationBarsPadding`（页签上移 = 手势条高）；
 * - 登录门吃 `imePadding`（卡片上移让位）**且**门不变式不削弱——
 *   键盘让位只收缩子内容，底部条带的点击仍被门消费，落不到下层。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WindowInsetsTest {
    @get:Rule
    val rule = createComposeRule()

    /** 被测组合视图（setContent 内捕获），注入 insets 的目标。 */
    private lateinit var host: View

    /** 图标反色断言的宿主（读 `isAppearanceLightStatusBars` 需要 window）。 */
    private lateinit var activity: Activity

    private fun injectInsets(
        statusBarTop: Int = 0,
        cutoutLeft: Int = 0,
        navigationBottom: Int = 0,
        imeBottom: Int = 0,
    ) {
        rule.runOnIdle {
            val insets = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, statusBarTop, 0, 0))
                .setInsets(WindowInsets.Type.displayCutout(), Insets.of(cutoutLeft, statusBarTop, 0, 0))
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, navigationBottom))
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, imeBottom))
                .build()
            host.dispatchApplyWindowInsets(insets)
        }
        rule.waitForIdle()
    }

    /** 课表顶栏标题的根坐标 y（px）。 */
    private fun titleY(): Float =
        rule.onNodeWithText("schedule-sync").fetchSemanticsNode().positionInRoot.y

/** 课表顶栏标题的根坐标 x（px）。 */
    private fun titleX(): Float =
        rule.onNodeWithText("schedule-sync").fetchSemanticsNode().positionInRoot.x

    /** 「设置」页签文字底边的根坐标 y（px）。 */
    private fun tabBottomY(): Float =
        rule.onNodeWithText("设置").fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }

    @Test
    fun `root column shifts content down by the status bar inset`() {
        rule.setContent {
            host = LocalView.current
            MainScreen(state = AppState())
        }
        rule.waitForIdle()

        injectInsets()                      // 基线：0/0/0
        val base = titleY()
        injectInsets(statusBarTop = 100)
        val shifted = titleY()

        assertEquals("标题须随 statusBarsPadding 整体下移 100px（T3 让位）", 100f, shifted - base, 1f)
    }

    @Test
    fun `root column shifts content right by the left display cutout`() {
        rule.setContent {
            host = LocalView.current
            MainScreen(state = AppState())
        }
        rule.waitForIdle()

        injectInsets()                      // 无 cutout、无 statusBars 的基线
        val base = titleX()
        injectInsets(cutoutLeft = 50)       // 横屏：挖孔在左侧，statusBars 不覆盖
        val shifted = titleX()

        assertEquals("横屏左挖孔须让位 50px（displayCutoutPadding）", 50f, shifted - base, 1f)
    }

    @Test
    fun `tab bar lifts its content up by the navigation bar inset`() {
        rule.setContent {
            host = LocalView.current
            MainScreen(state = AppState())
        }
        rule.waitForIdle()

        injectInsets()
        val base = tabBottomY()
        injectInsets(navigationBottom = 60)
        val shifted = tabBottomY()

        assertEquals("页签须随 navigationBarsPadding 上移 60px（手势条不压页签）", 60f, base - shifted, 1f)
    }

    @Test
    fun `login gate yields to the keyboard without losing full screen pointer coverage`() {
        var underClicked = false
        rule.setContent {
            host = LocalView.current
            Box(Modifier.fillMaxSize()) {
                // 下层可点面：若门的 pointer 消费区被 imePadding 收缩，底部条带的点击会落到它身上
                Box(Modifier.fillMaxSize().clickable { underClicked = true })
                LoginOverlay(AppState(initialOverlay = Overlay.Login))
            }
        }
        rule.waitForIdle()

        injectInsets()
        val cardBase = rule.onNodeWithText("注册").fetchSemanticsNode().positionInRoot.y
        injectInsets(imeBottom = 320)
        val cardShifted = rule.onNodeWithText("注册").fetchSemanticsNode().positionInRoot.y
        val rootHeight = rule.onRoot().fetchSemanticsNode().size.height
        // 组合顺序：[0]=页签「登录」、[1]=提交按钮（字段区在两者之间）
        val btn = rule.onAllNodesWithText("登录")[1].fetchSemanticsNode()
        val btnBottom = btn.positionInRoot.y + btn.size.height

        assertTrue(
            "登录卡片须随 IME 上移让位（$cardBase → $cardShifted）",
            cardShifted < cardBase,
        )
        assertTrue(
            "键盘不盖登录按钮：按钮底 $btnBottom 须落在键盘顶 ${rootHeight - 320} 之上",
            btnBottom <= rootHeight - 320,
        )

        // 门不变式：键盘让位后的底部条带仍被门全量消费，点击穿不到下层
        rule.onRoot().performTouchInput { click(Offset(centerX, height - 10f)) }
        assertFalse("键盘在场时门仍须消费底部点击（S-01 指针层不削弱）", underClicked)
    }

    /** 修复轮 R1（Minor#2）：图标反色的「主题→布尔」映射补覆盖（评审指其零测试）。 */
    @Test
    fun `status bar icon tint maps theme to flag with light true and dark false`() {
        val darkState = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent {
            host = LocalView.current
            activity = host.context.findActivity()
            StatusBarIconTint(dark = darkState.value)
        }
        rule.waitForIdle()
        assertTrue(
            "亮主题须写 isAppearanceLightStatusBars=true（根层背景随主题变亮 → 深色图标可读）",
            lightStatusBarsFlag(),
        )

        darkState.value = true
        rule.waitForIdle()
        assertFalse(
            "暗主题须写 isAppearanceLightStatusBars=false（根层背景随主题变暗 → 浅色图标可读）",
            lightStatusBarsFlag(),
        )
    }

    private fun lightStatusBarsFlag(): Boolean =
        WindowCompat.getInsetsController(activity.window, host).isAppearanceLightStatusBars

    private fun Context.findActivity(): Activity = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> error("找不到 Activity：$this")
    }

    @Test
    fun `control - the same bottom strip click reaches the layer beneath when no gate covers it`() {
        // 上一条断言的非空转证明：同一坐标、同样注入 IME，去掉门后点击必须落到下层
        var underClicked = false
        rule.setContent {
            host = LocalView.current
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().clickable { underClicked = true })
            }
        }
        rule.waitForIdle()

        injectInsets(imeBottom = 320)
        rule.onRoot().performTouchInput { click(Offset(centerX, height - 10f)) }
        assertTrue("控制组：无门时该坐标须点得到下层（否则门断言是空转）", underClicked)
    }
}
