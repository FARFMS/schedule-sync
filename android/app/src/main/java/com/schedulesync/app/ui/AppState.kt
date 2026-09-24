package com.schedulesync.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

class AppState(initial: Page = Page.Schedule) {
    var page by mutableStateOf<Page>(initial)
    var overlay by mutableStateOf<Overlay?>(null)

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
        if (target == page) return
        page = target
        hapticSink(HapticLevel.LIGHT)
    }

    fun open(o: Overlay) {
        overlay = o
        hapticSink(HapticLevel.MEDIUM)
    }

    fun close() {
        overlay = null
        hapticSink(HapticLevel.LIGHT)
    }
}
