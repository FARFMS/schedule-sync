package com.schedulesync.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.schedulesync.app.auth.SessionState
import com.schedulesync.app.design.HapticLevel

sealed class Page {
    object Schedule : Page()
    object Free : Page()
    object Settings : Page()
}

data class EditDraft(
    val id: Long?,
    val day: Int,
    val ps: Int,
    val pe: Int,
    val prefillName: String? = null,
)

sealed class Overlay {
    data class CourseDetail(val courseId: Long) : Overlay()
    data class EditCourse(val draft: EditDraft) : Overlay()
    object Login : Overlay()
    object Pairing : Overlay()
}

/**
 * Task S-01 修复轮 R1（评审 Important#1）：首帧门的判定口径。
 *
 * Activity 重建（旋转/字号/系统深色等配置变化，manifest 未声明 configChanges）后
 * `auth.session` 的 StateFlow 保留值若已是 [SessionState.LOGGED_IN]，首帧必须**免门**——
 * 否则已登录用户会先见登录门组合、再播放退场滑动（观感等同被登出）。
 * [SessionState.LOGGED_OUT] 与未决窗口 [SessionState.UNKNOWN] 首帧仍是门（安全不变式不削弱）。
 */
fun initialOverlayFor(session: SessionState): Overlay? =
    if (session == SessionState.LOGGED_IN) null else Overlay.Login

class AppState(
    initial: Page = Page.Schedule,
    initialOverlay: Overlay? = null,
) {
    var page by mutableStateOf<Page>(initial)
    var overlay by mutableStateOf<Overlay?>(initialOverlay)

    /**
     * Task S-01：登录门是否在场（= session 未决窗口或 LOGGED_OUT）。
     * 门在场时：页签不切换下层页面、内容 overlay 一律拒收、门不可被 close 关掉——
     * 三条穿透路径（T7 空白区点击 / T1 现象 A 页签链 / T1 现象 B 卡顿窗口）在状态层全部落空。
     */
    val loginGateShowing: Boolean get() = overlay == Overlay.Login

    /**
     * P5 收敛：sink 仍是默认 no-op 时为 true，MainScreen 组合期据此接 [com.schedulesync.app.design.Haptics]；
     * 测试注入记录器（赋值 hapticSink）时自动置 false，注入的 sink 不会被覆盖。
     */
    var hapticSinkDefaulted: Boolean = true
        private set

    var hapticSink: (HapticLevel) -> Unit = {}
        set(value) {
            field = value
            hapticSinkDefaulted = false
        }

    fun go(target: Page) {
        if (loginGateShowing) return          // S-01：门在场，页签不改变下层选中页
        if (target == page) return
        page = target
        hapticSink(HapticLevel.LIGHT)
    }

    fun open(o: Overlay) {
        // S-01：门在场时只允许「开门」本身；内容 overlay（穿透点击的落点）一律拒收
        if (loginGateShowing && o !is Overlay.Login) return
        overlay = o
        // T-13 R1（控制器授权删除）：此处原有 overlay 开启 MEDIUM 震动——该事件已带唯一震动
        // （表内 SUCCESS），补发即同手势两响；门语义/状态守卫一行未动。
    }

    fun close() {
        if (loginGateShowing) return          // S-01：门不可被 close 关掉（唯一出口见 dismissGate）
        overlay = null
        // T-13 R1（控制器授权删除）：此处原有 overlay 关闭 LIGHT 震动——保存/配对 SUCCESS 已是
        // 该事件唯一发，close 补发构成第二响；门语义/状态守卫一行未动。
    }

    /**
     * Task S-01：登录门唯一出口——仅当 [Overlay.Login] 在场时解门。
     * 调用方仅限：登录/注册提交成功（LoginOverlay）与 session==LOGGED_IN
     * （MainActivity session 门，含 bootstrap 静默登录成功）。
     * 不打 haptic：成功链路已打 SUCCESS，bootstrap 解门属静默无感登录。
     */
    fun dismissGate() {
        if (overlay == Overlay.Login) overlay = null
    }
}
