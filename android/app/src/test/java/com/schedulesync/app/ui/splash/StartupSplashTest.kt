package com.schedulesync.app.ui.splash

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.schedulesync.app.design.ScheduleSyncTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * 条 11 开场遮罩 [StartupSplash] 的 Robolectric 证据（时钟暂停、逐帧推进，时长确定性）：
 *
 * - **显示**：等待/组装期遮罩在场（占位图单点替换位 [SplashImageTag] 可定位）；
 * - **上限兜底**：到 [SplashMaxDurationMillis] 仍未完成 → 收场进程序 + 降级标记；
 * - **跳过**：未登录定案即收场（不等上限，快速进登录门）；
 * - **输入隔离**：遮罩期间下层点不到（挡住门与课表）；收场后下层恢复可点；
 * - **打点并入 StartupTrace**（tag 与既有 `adb logcat -s StartupTrace` 命令不变）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StartupSplashTest {
    @get:Rule
    val rule = createComposeRule()

    /** 学期起始周一（2026-09-28 是周一）。 */
    private val termStart = LocalDate.of(2026, 9, 28)

    @Before
    fun pauseClock() {
        // 时钟暂停：delay/动画不被 waitForIdle 自动推走 → 时长断言确定
        rule.mainClock.autoAdvance = false
    }

    private fun frame() {
        // 测试线程写状态后：通知 → 重组 → 应用 → 语义刷新跨多帧收敛（4 帧实测足够）
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
    }

    private fun prep(): StartupPrep = StartupPrep(termStartMonday = termStart)

    private fun splashOf(p: StartupPrep) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                StartupSplash(p)
            }
        }
        frame()
    }

    // ---------- 显示 / 占位图 ----------

    @Test
    fun `display - the splash mask is on screen while the prep decides`() {
        val p = prep()
        splashOf(p)
        rule.onNodeWithTag(SplashTag).assertExists("等待期开场遮罩须在场")
        assertEquals(SplashPhase.WAITING, p.phase)
        assertTrue(p.splashVisible)
    }

    @Test
    fun `placeholder - the image lives behind a single replacement tag`() {
        val p = prep()
        splashOf(p)
        rule.onNodeWithTag(SplashImageTag).assertExists("占位图单点替换位须在场（用户后期换图只动一处）")
        // 占位图在遮罩根之内（换图不动遮罩结构）
        rule.onNodeWithTag(SplashTag).assertExists()
    }

    // ---------- 上限兜底（2s） ----------

    @Test
    fun `deadline - at the two second cap the mask leaves even with nothing assembled`() {
        val p = prep()
        splashOf(p)
        // 上限远未到（500ms << 2s）仍在场（帧间隔与 LaunchedEffect 起点不做精确对表，两侧取留白口径）
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithTag(SplashTag).assertExists("上限前遮罩不得提前收场")
        // 越过上限（累计 > 2s）→ 收场 + 降级
        rule.mainClock.advanceTimeBy(SplashMaxDurationMillis)
        frame()
        // 到上限必须收场进程序
        rule.onNodeWithTag(SplashTag).assertDoesNotExist()
        assertEquals(SplashPhase.TIMED_OUT, p.phase)
        assertTrue("未完成即降级（剩余周翻到时现场组合）", p.degraded)
        assertFalse(p.splashVisible)
    }

    @Test
    fun `deadline - completed work ends the mask before the cap`() {
        val p = prep()
        p.onSession(loggedIn = true)
        p.onLocalCourses(hasData = true)
        for (week in assemblyOrder(termStartMonday = termStart, currentMonday = termStart)) {
            p.markAssembled(week)
        }
        assertEquals(SplashPhase.FINISHED, p.phase)
        splashOf(p)
        // 组装完成后遮罩不得再出现
        rule.onNodeWithTag(SplashTag).assertDoesNotExist()
        // 上限 delay 也已随终态作废：phase 不被改写
        rule.mainClock.advanceTimeBy(SplashMaxDurationMillis + 10)
        frame()
        assertEquals("完成态不得被 deadline 改写", SplashPhase.FINISHED, p.phase)
    }

    // ---------- 跳过（未登录） ----------

    @Test
    fun `skip - a logged out decision drops the mask without waiting for the cap`() {
        val p = prep()
        splashOf(p)
        p.onSession(loggedIn = false)          // bootstrap 落定：未登录
        Snapshot.sendApplyNotifications()      // 测试线程写：主推全局快照应用（生产由帧调度机自动触发）
        frame()
        // 未登录须快速收场（快速进登录门）
        rule.onNodeWithTag(SplashTag).assertDoesNotExist()
        assertEquals(SplashPhase.SKIPPED, p.phase)
        assertFalse("跳过非超时", p.degraded)
    }

    // ---------- 输入隔离（挡住门与课表） ----------

    @Test
    fun `input isolation - taps during the splash never reach the layer below`() {
        val p = prep()
        var belowClicks = 0
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(onClick = { belowClicks++ }) { Text("下层") }
                    StartupSplash(p)
                }
            }
        }
        frame()
        rule.onNodeWithTag(SplashTag).assertExists()
        // 遮罩在场：根中心点击（正压下层按钮区域）不得落到下层
        rule.onRoot().performTouchInput {
            down(center)
            advanceEventTime(50)
            up()
        }
        frame()
        assertEquals("遮罩期间点击不得穿透到下层", 0, belowClicks)
        // 收场后同一点击恢复可达（证明拦截来自遮罩而非测试环境）
        p.onSession(loggedIn = false)
        Snapshot.sendApplyNotifications()
        frame()
        rule.onNodeWithTag(SplashTag).assertDoesNotExist()
        rule.onRoot().performTouchInput {
            down(center)
            advanceEventTime(50)
            up()
        }
        frame()
        assertEquals("收场后下层恢复可点（拦截由遮罩承担）", 1, belowClicks)
    }

    // ---------- 评审 I-2：Activity 重建不重播遮罩 ----------

    /**
     * 重建时 MainActivity 以 `maskEnabled = freshStart`（false）重建 prep →
     * [StartupSplash] 不组合遮罩节点、占位图一并不在场、下层输入照常可达
     * （不重播 1–2s 开场；状态机本身由 [recreated prep] 钉不变）。
     */
    @Test
    fun `recreation - a prep rebuilt without a fresh start keeps the mask away`() {
        val p = StartupPrep(termStartMonday = termStart, maskEnabled = false)
        var belowClicks = 0
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(onClick = { belowClicks++ }) { Text("下层") }
                    StartupSplash(p)
                }
            }
        }
        frame()
        rule.onNodeWithTag(SplashTag).assertDoesNotExist()
        rule.onNodeWithTag(SplashImageTag).assertDoesNotExist()
        assertEquals(SplashPhase.WAITING, p.phase)
        assertFalse("重建后 prep 不放行遮罩", p.splashVisible)
        // 下层输入直达（遮罩不在场 = 无 Initial pass 拦截）
        rule.onRoot().performTouchInput {
            down(center)
            advanceEventTime(50)
            up()
        }
        frame()
        assertEquals("遮罩不在场 → 下层照常可点", 1, belowClicks)
    }

    // ---------- StartupTrace 并入（tag/命令不变） ----------

    @Test
    fun `startup trace - the splash segment logs under the existing StartupTrace tag`() {
        val p = prep()
        ShadowLog.clear()
        splashOf(p)
        rule.mainClock.advanceTimeBy(SplashMaxDurationMillis + 10)
        frame()
        val logs = ShadowLog.getLogsForTag("StartupTrace")
        val splashLog = logs.firstOrNull { it.msg.contains("splash") }
        assertTrue(
            "Splash 段须并入既有 StartupTrace（tag 不变）；实际=$logs",
            splashLog != null,
        )
        // 段读数含时长与完成度（条 1 后续对比用）
        assertTrue("段读数须含可见时长", splashLog!!.msg.contains("visible="))
        assertTrue("段读数须含组装完成度", splashLog.msg.contains("assembled="))
        // 评审 M7：prep.degraded 并入段读数（主源的降级标记此前无消费点）
        assertTrue(
            "段读数须含降级标记 degraded=（M7：超时降级在 StartupTrace 上可读）",
            splashLog.msg.contains("degraded="),
        )
    }
}
