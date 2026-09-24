package com.schedulesync.app.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.SchedulesyncDefaults
import kotlinx.coroutines.delay
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

private val DayLabels = listOf("一", "二", "三", "四", "五", "六", "日")

/**
 * 周视图网格：7 列 × 11 节、今天列高亮、色块、当前时间红线（仅今天列，
 * `LaunchedEffect` 每 60s tick——只在页面组合期存在，无常驻服务）。
 * 手势：空格 tap=建课（2 节默认）、色块 tap=详情、空格长按拖拽=拖拽建课。
 */
@Composable
fun WeekGrid(
    courses: List<CourseEntity>,
    today: LocalDate,
    displayMonday: LocalDate,
    clock: Clock,
    onTapCourse: (Long) -> Unit,
    onTapEmpty: (day: Int, period: Int) -> Unit,
    onDragCommit: (day: Int, ps: Int, pe: Int) -> Unit,
    onDragStart: () -> Unit,
) {
    val cellHeight = 44.dp
    val density = LocalDensity.current
    val cellPx = with(density) { cellHeight.toPx() }
    val dayCols = (0..6).map { displayMonday.plusDays(it.toLong()) }

    // 拖拽预览状态（P6②：局部累计 acc 驱动，无 accumulated 桩）
    var dragDay by remember { mutableStateOf<Int?>(null) }
    var dragLo by remember { mutableStateOf<Int?>(null) }
    var dragHi by remember { mutableStateOf<Int?>(null) }
    // 收敛注记④：LocalTime.now(clock.zone)——运行时宿主注入系统默认时钟，与 LocalTime.now() 等值
    var now by remember(clock) { mutableStateOf(LocalTime.now(clock.zone)) }
    LaunchedEffect(clock) {
        while (true) {
            now = LocalTime.now(clock.zone)
            delay(60_000)   // 红线每分钟走一格；仅页面在组合期存在
        }
    }
    // 当前时刻所在节次（课间/放学后=null → 不画红线）
    val currentPeriod = (1..Periods.MAX_PERIOD).firstOrNull { n ->
        val (s, e) = Periods.timeOf(n)
        !now.isBefore(s) && now.isBefore(e)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        // 星期头（今天高亮居中——spec 5.3）
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(36.dp))
            for (d in dayCols) {
                val isToday = d == today
                Box(Modifier.weight(1f).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "周${DayLabels[d.dayOfWeek.value - 1]}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isToday) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    )
                }
            }
        }

        // 网格体：11 行节次
        Column(Modifier.fillMaxWidth()) {
            for (p in 1..Periods.MAX_PERIOD) {
                Row(Modifier.fillMaxWidth().height(cellHeight)) {
                    // 节次刻度（钟点显示层映射：此处只显节号）
                    Column(Modifier.width(36.dp), horizontalAlignment = Alignment.End) {
                        Text(
                            "$p",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                        )
                    }
                    for ((i, d) in dayCols.withIndex()) {
                        val day = i + 1
                        val block = courses.find { it.dayOfWeek == day && p in it.periodStart..it.periodEnd }
                        val inDrag = dragDay == day && dragLo != null && dragHi != null &&
                            p in dragLo!!..dragHi!!
                        Box(
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 2.dp)
                                .height(cellHeight)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        inDrag -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                        block != null -> SchedulesyncDefaults.CoursePalette[
                                            block.colorIndex.coerceIn(0, SchedulesyncDefaults.CoursePalette.lastIndex)]
                                        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
                                    }
                                )
                                // P6③：tap 与 drag 两个 pointerInput 并存，无 .then(Modifier) 残句
                                .then(
                                    if (block != null) Modifier.pointerInput(block.id) {
                                        detectTapGestures { onTapCourse(block.id) }
                                    } else Modifier.pointerInput(day to p) {
                                        detectTapGestures { onTapEmpty(day, p) }
                                    }
                                )
                                .then(
                                    if (block == null) Modifier.pointerInput(day to p) {
                                        // T9 R1（P33）：像素级累计 accPx——逐事件增量求和，读取时才按格取整
                                        // （对总量取整 ≠ 逐事件取整求和，跨格吸附语义不变、DragCalc 接口零变）
                                        var accPx = 0f
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                accPx = 0f   // T9 R1：每次手势复位，防上次残留值致区间错位
                                                onDragStart()
                                                dragDay = day
                                                val (lo, hi) = DragCalc.rangeFrom(p, 0)
                                                dragLo = lo; dragHi = hi
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                accPx += dragAmount.y
                                                val acc = DragCalc.periodDeltaFromPx(accPx, cellPx)
                                                val (lo, hi) = DragCalc.rangeFrom(p, acc)
                                                dragLo = lo; dragHi = hi
                                            },
                                            onDragEnd = {
                                                val acc = DragCalc.periodDeltaFromPx(accPx, cellPx)
                                                val (ps, pe) = DragCalc.rangeFrom(p, acc)
                                                onDragCommit(day, ps, pe)
                                                dragDay = null; dragLo = null; dragHi = null
                                            },
                                            onDragCancel = {
                                                dragDay = null; dragLo = null; dragHi = null
                                            },
                                        )
                                    } else Modifier
                                )
                        ) {
                            if (block != null) {
                                Text(
                                    block.name + (block.location?.let { "\n$it" } ?: ""),
                                    Modifier.align(Alignment.CenterStart).padding(horizontal = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            // P6④ 当前时间红线：仅今天列、now 在第 p 节区间内；按节内进度定 y
                            if (d == today && p == currentPeriod) {
                                val (s, e) = Periods.timeOf(p)
                                val yFrac = ((now.toSecondOfDay() - s.toSecondOfDay()).toFloat() /
                                    (e.toSecondOfDay() - s.toSecondOfDay()).coerceAtLeast(1))
                                    .coerceIn(0f, 1f)
                                Box(
                                    Modifier
                                        .align(Alignment.TopStart)
                                        .fillMaxWidth()
                                        .offset { IntOffset(0, (cellPx * yFrac).roundToInt()) }
                                        .height(2.dp)
                                        .background(Color(0xFFE53935)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
