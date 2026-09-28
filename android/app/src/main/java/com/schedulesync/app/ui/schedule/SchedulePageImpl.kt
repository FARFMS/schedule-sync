package com.schedulesync.app.ui.schedule

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.data.TeachingWeek
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.Haptics
import com.schedulesync.app.design.Motion
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.EditDraft
import com.schedulesync.app.ui.Overlay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * 课表页实现（Task 9）：数据由 Task 11 宿主注入，本页纯展示 + 手势。
 * 注记收敛：① Overlay.CourseDetail/EditCourse FQN；② 顶栏周数按展示周
 * `TeachingWeek.weekNumberOn(displayMonday, termStartMonday)` 计算（签名加
 * termStartMonday）；⑥ 横滑 dragPx 跟手 offset，阈值切周，回弹走 Motion.TabsSlide。
 */
@Composable
fun SchedulePageImpl(
    state: AppState,
    courses: List<CourseEntity>,
    lastUpdatedLabel: String,
    teachingWeek: Int,          // Produces 签名保留；展示周数不再由它心算（见注记②）
    today: LocalDate,
    clock: Clock,
    termStartMonday: LocalDate,
) {
    var weekOffset by remember { mutableIntStateOf(0) }
    val view = LocalView.current
    val haptics = remember { Haptics(view) }
    // 收敛：列必须从周一开始（简报 today.plusWeeks 未归一到周一 → today 非周一时代价为列错位）
    val displayMonday = TeachingWeek.mondayOf(today).plusWeeks(weekOffset.toLong())
    // 注记②：顶栏周数基于展示周（周一日期算出的周次）而非 teachingWeek+offset 心算
    val weekNumber = TeachingWeek.weekNumberOn(displayMonday, termStartMonday)
    val visible = remember(courses, weekNumber) { visibleInWeek(courses, weekNumber) }

    Column(Modifier.fillMaxSize()) {
        // 顶栏：标题 + 最近更新于 + 教学周（spec 5.3 主页顶栏三要素）
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("schedule-sync", style = MaterialTheme.typography.titleMedium)
                Text(
                    lastUpdatedLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                )
            }
            Text(
                if (weekNumber >= 1) "第 $weekNumber 周" else "开学前",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        // 横滑切周（注记⑥：dragPx 跟手 offset + 阈值切周回弹走 Motion.TabsSlide）
        var dragPx by remember { mutableFloatStateOf(0f) }
        val scope = rememberCoroutineScope()
        var reboundJob by remember { mutableStateOf<Job?>(null) }
        val rebound: () -> Unit = {
            val from = dragPx
            reboundJob?.cancel()
            reboundJob = scope.launch {
                // 注记⑥：回弹走 Motion.TabsSlide——animateTo 的 block 是 Animatable 扩展函数，
                // 帧值经 receiver.value 读取（TwoWayConverter.animate 为 internal 不可用）
                val slide = Animatable(IntOffset(from.roundToInt(), 0), IntOffset.VectorConverter)
                slide.animateTo(IntOffset.Zero, Motion.TabsSlide) {
                    dragPx = value.x.toFloat()
                }
            }
        }
        // T-06 容器分层预留（只读，不实现——横滑整页翻页是 T-06 的活）：
        //  ① 外层 = 横滑切周手势层（本 pointerInput；轴向锁定 / nestedScroll 仲裁将在此接入）；
        //  ② 中层 = 跟手平移层（下方 offset）；
        //  ③ 内层 = WeekGrid 的 LazyColumn 纵滚层（T-04 已落）。
        //  现状语义：detectHorizontalDragGestures 只在水平位移超 slop 后消费，纵向拖动让给纵滚；
        //  格内长按拖拽（垂直）由子层 consume，不进本层——三层互不抢占的仲裁留给 T-06 收口。
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { reboundJob?.cancel() },
                        onDragEnd = {
                            if (dragPx < -120) {
                                weekOffset++; haptics.fire(HapticLevel.LIGHT)
                            } else if (dragPx > 120) {
                                weekOffset--; haptics.fire(HapticLevel.LIGHT)
                            }
                            rebound()
                        },
                        onDragCancel = { rebound() },
                        onHorizontalDrag = { _, dx -> dragPx += dx },
                    )
                }
        ) {
            Box(Modifier.fillMaxSize().offset { IntOffset(dragPx.roundToInt(), 0) }) {
                WeekGrid(
                    courses = visible,
                    today = today,
                    displayMonday = displayMonday,
                    clock = clock,
                    onTapCourse = { state.open(Overlay.CourseDetail(it)) },
                    onTapEmpty = { day, ps ->
                        state.open(
                            Overlay.EditCourse(EditDraft(null, day, ps, minOf(ps + 1, Periods.MAX_PERIOD)))
                        )
                    },
                    onDragCommit = { day, ps, pe ->
                        haptics.fire(HapticLevel.SUCCESS)
                        state.open(Overlay.EditCourse(EditDraft(null, day, ps, pe)))
                    },
                    onDragStart = { haptics.fire(HapticLevel.MEDIUM) },
                )
            }
        }
    }
}
