package com.schedulesync.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.schedulesync.app.data.TeachingWeek
import com.schedulesync.app.ui.edit.EditPageImpl
import com.schedulesync.app.ui.free.FreePageImpl
import com.schedulesync.app.ui.schedule.SchedulePageImpl
import com.schedulesync.app.ui.settings.PairingOverlay
import com.schedulesync.app.ui.settings.SettingsPageImpl
import java.time.Clock
import java.time.LocalDate

/** Task 9/10 整页替换内容，函数签名不变。 */
@Composable fun SchedulePage(state: AppState) {
    // Task 9 占位委托：真数据由 Task 11 宿主注入 SchedulePageImpl；
    // 此处注入系统默认时钟 + 今天 + 空表，保证红线/今天高亮/切周手势可用。
    val clock = remember { Clock.systemDefaultZone() }
    val today = remember(clock) { LocalDate.now(clock) }
    SchedulePageImpl(
        state = state,
        courses = emptyList(),
        lastUpdatedLabel = "—",
        teachingWeek = 1,
        today = today,
        clock = clock,
        termStartMonday = TeachingWeek.mondayOf(today),
    )
}

// —— Task 10 委托 —— //
// 数据流（courses/教学周/engine/PairApi/DataStore）由 Task 11 宿主注入——
// 本任务按简报以参数签名接收、占位可空，不自行接 SyncEngine 数据流。

@Composable fun FreePage(state: AppState) {
    val clock = remember { Clock.systemDefaultZone() }
    val today = remember(clock) { LocalDate.now(clock) }
    FreePageImpl(
        courses = emptyList(),        // Task 11 下传今日课
        teachingWeek = 1,             // Task 11：TeachingWeek.weekNumberOn(...)
        dow = today.dayOfWeek.value,  // ISO 周一=1..周日=7
    )
}

@Composable fun SettingsPage(state: AppState) = SettingsPageImpl(
    courses = emptyList(),            // Task 11 下传现课程（色重置用）
    partnerNickname = null,           // Task 11 下传配对状态（null=未配对）
    pairing = null,                   // Task 11 注入 PairingController（P19：显式 base+tokens）
    onOpenPairing = { state.open(Overlay.Pairing) },
    haptic = { state.hapticSink(it) },
)

// 简报 Files 括注列有 Detail 委托、Step 3 未给实现规格 → 保持占位（不发明规格外交互）
@Composable fun CourseDetailSheet(o: Overlay.CourseDetail, state: AppState) = Center("详情 ${o.courseId}")

@Composable fun EditPagePlaceholder(o: Overlay.EditCourse, state: AppState) = EditPageImpl(
    draft = o.draft,
    existing = null,                                    // Task 11：courses 下传后按 draft.id 查
    onSave = { _, _ -> state.close() },                 // Task 11：createLocal/updateLocal + replay/refresh
    onDelete = o.draft.id?.let { { state.close() } },   // Task 11：engine.deleteLocal(id)
    onCancel = state::close,
    haptic = { state.hapticSink(it) },
)

@Composable fun LoginPlaceholder(state: AppState) = Center("登录（Task 11 落地）")

@Composable fun PairingPlaceholder(state: AppState) = PairingOverlay(
    state = state,
    controller = null,                                  // Task 11 注入 PairingController
    onRefresh = null,                                   // Task 11：engine.refresh()
)

@Composable private fun Center(t: String) =
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(t) }
