package com.schedulesync.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** Task 9/10 整页替换内容，函数签名不变。 */
@Composable fun SchedulePage(state: AppState) = Center("课表（Task 9 落地）")
@Composable fun FreePage(state: AppState) = Center("空闲（Task 10 落地）")
@Composable fun SettingsPage(state: AppState) = Center("设置（Task 10 落地）")
@Composable fun CourseDetailSheet(o: Overlay.CourseDetail, state: AppState) = Center("详情 ${o.courseId}")
@Composable fun EditPagePlaceholder(o: Overlay.EditCourse, state: AppState) = Center("编辑 ${o.draft.day}节${o.draft.ps}-${o.draft.pe}")
@Composable fun LoginPlaceholder(state: AppState) = Center("登录（Task 11 落地）")
@Composable fun PairingPlaceholder(state: AppState) = Center("配对（Task 10 落地）")

@Composable private fun Center(t: String) =
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(t) }
