package com.schedulesync.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.schedulesync.app.data.TeachingWeek
import com.schedulesync.app.ui.schedule.SchedulePageImpl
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
@Composable fun FreePage(state: AppState) = Center("空闲（Task 10 落地）")
@Composable fun SettingsPage(state: AppState) = Center("设置（Task 10 落地）")
@Composable fun CourseDetailSheet(o: Overlay.CourseDetail, state: AppState) = Center("详情 ${o.courseId}")
@Composable fun EditPagePlaceholder(o: Overlay.EditCourse, state: AppState) = Center("编辑 ${o.draft.day}节${o.draft.ps}-${o.draft.pe}")
@Composable fun LoginPlaceholder(state: AppState) = Center("登录（Task 11 落地）")
@Composable fun PairingPlaceholder(state: AppState) = Center("配对（Task 10 落地）")

@Composable private fun Center(t: String) =
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(t) }
