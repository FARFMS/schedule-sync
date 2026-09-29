package com.schedulesync.app.ui

import com.schedulesync.app.auth.SessionState
import com.schedulesync.app.design.HapticLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStateTest {
    @Test fun `tab switch fires LIGHT haptic and sets page`() {
        val fired = mutableListOf<HapticLevel>()
        val s = AppState()
        s.hapticSink = { fired.add(it) }
        s.go(Page.Settings)
        assertEquals(Page.Settings, s.page)
        assertEquals(listOf(HapticLevel.LIGHT), fired)
    }

    @Test fun `open and close overlay roundtrip`() {
        val s = AppState()
        s.open(Overlay.CourseDetail(42))
        assertEquals(Overlay.CourseDetail(42), s.overlay)
        s.close()
        assertNull(s.overlay)
    }

    @Test fun `edit overlay carries drag prefill day and periods`() {
        val s = AppState()
        s.open(Overlay.EditCourse(EditDraft(id = null, day = 3, ps = 1, pe = 4)))
        val d = s.overlay as Overlay.EditCourse
        assertEquals(3, d.draft.day); assertEquals(1, d.draft.ps); assertEquals(4, d.draft.pe)
        assertNull(d.draft.id)                 // 拖拽新建 = 无 id
    }

    // ---- Task S-01：登录门不变式（T1×3 + T7 三条穿透路径的状态层封堵）----

    @Test fun `gate closed - tab clicks do not change underlying page or fire haptic`() {
        // T1 现象 A / P40：Login 显示期间页签点击既不切换下层页面、也不得触达关 overlay 路径
        val fired = mutableListOf<HapticLevel>()
        val s = AppState()
        s.hapticSink = { fired.add(it) }
        s.open(Overlay.Login)
        assertEquals("开门不补发震动（T-13 R1 授权删除的开 overlay 震动）", emptyList<HapticLevel>(), fired)
        s.go(Page.Settings)
        s.go(Page.Free)
        assertEquals(Page.Schedule, s.page)
        assertEquals(emptyList<HapticLevel>(), fired)
    }

    @Test fun `gate closed - close cannot dismiss the login overlay`() {
        // 不变式②：LOGGED_OUT 下 overlay 不可被 close（含任何调用路径）
        val s = AppState()
        s.open(Overlay.Login)
        s.close()
        assertEquals(Overlay.Login, s.overlay)
    }

    @Test fun `gate closed - content overlays are refused (T7 penetration path)`() {
        // T7/T1-B：穿透点击最终落点是 state.open(CourseDetail/EditCourse/Pairing)
        // —— 门开着时一律拒收，overlay 不得被替换/绕过
        val s = AppState()
        s.open(Overlay.Login)
        s.open(Overlay.EditCourse(EditDraft(null, 1, 1, 2)))   // 网格空格 tap → 建课
        assertEquals(Overlay.Login, s.overlay)
        s.open(Overlay.CourseDetail(7))                        // 网格色块 tap → 详情
        assertEquals(Overlay.Login, s.overlay)
        s.open(Overlay.Pairing)                                // 指示 chip tap → 配对
        assertEquals(Overlay.Login, s.overlay)
    }

    // ---- 修复轮 R1（评审 Important#1）：Activity 重建时首帧门的判定口径 ----

    @Test fun `initial overlay for LOGGED_IN session starts gate-free`() {
        // 重建（旋转/字号/系统深色）后 session 已是 LOGGED_IN：首帧不得组合 Login 门，
        // 否则必然播放门的横向前奏 + AnimatedContent 退场滑动（用户误以为被登出）
        val s = AppState(initialOverlay = initialOverlayFor(SessionState.LOGGED_IN))
        assertNull(s.overlay)
        assertFalse(s.loginGateShowing)
        s.go(Page.Settings)                       // 免门即导航可用
        assertEquals(Page.Settings, s.page)
    }

    @Test fun `initial overlay keeps the gate for LOGGED_OUT and pending sessions`() {
        // 安全不变式不削弱：LOGGED_OUT 与未决窗口（UNKNOWN）首帧仍是门
        assertEquals(Overlay.Login, initialOverlayFor(SessionState.LOGGED_OUT))
        assertEquals(Overlay.Login, initialOverlayFor(SessionState.UNKNOWN))
        val s = AppState(initialOverlay = initialOverlayFor(SessionState.LOGGED_OUT))
        assertEquals(Overlay.Login, s.overlay)
        assertTrue(s.loginGateShowing)
    }

    @Test fun `pending session window starts gated and only dismissGate opens the exit`() {
        // T1 现象 B：冷启动 session 未决窗口（UNKNOWN，bootstrap 未落定）
        // —— 门必须首帧即在（initialOverlay = MainActivity 的接线口径），
        //    未决期间切页/关门全部落空，唯一出口是 dismissGate（登录成功/LOGGED_IN 到达）
        val s = AppState(initialOverlay = Overlay.Login)
        assertEquals(Overlay.Login, s.overlay)
        s.go(Page.Settings)
        assertEquals(Page.Schedule, s.page)
        s.close()
        assertEquals(Overlay.Login, s.overlay)
        s.open(Overlay.CourseDetail(1))
        assertEquals(Overlay.Login, s.overlay)
        s.dismissGate()
        assertNull(s.overlay)
        s.go(Page.Settings)                                  // 解门后导航恢复
        assertEquals(Page.Settings, s.page)
    }
}
