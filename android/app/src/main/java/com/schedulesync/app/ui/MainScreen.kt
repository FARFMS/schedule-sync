package com.schedulesync.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.TeachingWeek
import com.schedulesync.app.design.AppCard
import com.schedulesync.app.design.Haptics
import com.schedulesync.app.design.Motion
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.sync.UiSyncState
import com.schedulesync.app.ui.edit.EditPageImpl
import com.schedulesync.app.ui.free.FreePageImpl
import com.schedulesync.app.ui.schedule.SchedulePageImpl
import com.schedulesync.app.ui.settings.PairingController
import com.schedulesync.app.ui.settings.PairingOverlay
import com.schedulesync.app.ui.settings.SettingsKeys
import com.schedulesync.app.ui.settings.SettingsPageImpl
import com.schedulesync.app.ui.settings.colorHex
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/**
 * 宿主（Task 11）：三页签 + overlay 全部改调真实现，数据经参数注入
 * （简报「数据来源」：MainActivity 收集 db.courseDao().observeAll() + coordinator 状态下传；
 *  Task 10 C6 接线核对单的回调面在此逐项对接）。
 */
@Composable
fun MainScreen(
    state: AppState,
    courses: List<CourseEntity> = emptyList(),
    teachingWeek: Int = 0,
    termStartMonday: LocalDate = TeachingWeek.mondayOf(LocalDate.now()),
    today: LocalDate = LocalDate.now(),
    // —— Task 11 注入面（简报签名扩展 + 接线核对单回调）——
    sync: UiSyncState? = null,
    partnerNickname: String? = null,
    paired: Boolean = false,                           // 终审 Important#2：pairId != null（MainActivity 取自 /me）
    pairing: PairingController? = null,
    darkMode: String = SettingsKeys.DARK_SYSTEM,
    themeColorA: String = colorHex(SchedulesyncDefaults.PairColorA),
    themeColorB: String = colorHex(SchedulesyncDefaults.PairColorB),
    anniversaryEnabled: Boolean = false,
    onPrefChange: (key: String, value: String) -> Unit = { _, _ -> },
    onSaveCourse: suspend (CourseReq, Long?) -> Unit = { _, _ -> },
    onDeleteCourse: suspend (Long) -> Unit = {},
    onUpdateCourse: (suspend (Long, CourseReq) -> Unit)? = null,
    onAfterReset: (suspend () -> Unit)? = null,
    onRefresh: (suspend () -> Unit)? = null,
) {
    // P5/P17 收敛：haptics 组合期接线——sink 仍为默认 no-op 时用 LocalView 接系统震动；
    // 测试注入 hapticSink 后 hapticSinkDefaulted=false，不覆盖。
    val view = LocalView.current
    if (state.hapticSinkDefaulted) {
        state.hapticSink = { Haptics(view).fire(it) }
    }
    val clock = remember { Clock.systemDefaultZone() }
    val scope = rememberCoroutineScope()
    // T-02 §3.3：edge-to-edge 后根容器整体下移让位（状态栏 + 竖屏挖孔计入 statusBars）——
    // 下方内容区（含 overlay 层、TabBar）都在安全区里；T-04 的行高均分拿的就是扣除后的可用高。
    // 挖孔行同表：横屏时状态栏不再覆盖左右两侧挖孔 → 另加 displayCutoutPadding()（竖屏双档
    // 由 WindowInsets 的消费机制避免重复内缩，见 WindowInsetsTest 的 status/cutout 断言）。
    Column(Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding()) {
        // 指示条（简报：内容区顶部，有才显示）：离线=中性 chip；未配对=点击开配对 overlay
        if (sync != null && (sync.offline || sync.unpaired)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (sync.offline) IndicatorChip("离线数据·显示本地缓存")
                if (sync.unpaired) {
                    IndicatorChip(text = "未配对·点此配对", onClick = { state.open(Overlay.Pairing) })
                }
            }
        }
        // 内容区：页切换 = iOS 式淡入 + 8pt 微移（Tab 切换不用横推——横推保留给导航栈）
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(
                targetState = state.page,
                transitionSpec = {
                    // P5 收敛：乘法算子不存在，fadeIn/slideIn 走 plus 链
                    (fadeIn(Motion.ScreenFade) +
                        slideInVertically(Motion.TabsSlide) { it / 24 }) togetherWith
                        (fadeOut(Motion.ScreenFade) +
                            slideOutVertically(Motion.TabsSlide) { -it / 24 })
                },
                label = "tab",
            ) { p ->
                when (p) {
                    is Page.Schedule -> SchedulePageImpl(
                        state = state,
                        courses = courses,
                        lastUpdatedLabel = lastUpdatedLabel(courses, clock),
                        teachingWeek = teachingWeek,
                        today = today,
                        clock = clock,
                        termStartMonday = termStartMonday,
                    )
                    is Page.Free -> FreePageImpl(
                        courses = courses,                    // Task 10 C6：今日课下传
                        teachingWeek = teachingWeek,          // Task 10 C6：TeachingWeek.weekNumberOn(...)
                        dow = today.dayOfWeek.value,          // ISO 周一=1..周日=7
                    )
                    is Page.Settings -> SettingsPageImpl(
                        courses = courses,                    // 色重置用现课程
                        partnerNickname = partnerNickname,    // 昵称显示（/me）
                        paired = paired,                      // 终审 Important#2：pairId != null 判定
                        termStartMonday = termStartMonday.toString(),  // 终审 Important#1：回显现生效值
                        pairing = pairing,                    // PairingController（P19 显式 base+tokens）
                        onOpenPairing = { state.open(Overlay.Pairing) },
                        darkMode = darkMode,
                        themeColorA = themeColorA,
                        themeColorB = themeColorB,
                        anniversaryEnabled = anniversaryEnabled,
                        onPrefChange = onPrefChange,         // settingsPrefs 写入缝
                        onUpdateCourse = onUpdateCourse,      // engine.updateLocal（色重置）
                        onAfterReset = onAfterReset,          // replayPending + refresh
                        haptic = { state.hapticSink(it) },
                    )
                }
            }
            // overlay 层
            AnimatedContent(
                targetState = state.overlay,
                transitionSpec = {
                    if (targetState is Overlay.CourseDetail || initialState is Overlay.CourseDetail) {
                        slideInVertically(Motion.SheetSpringOffset) { it } togetherWith
                            slideOutVertically(Motion.SheetSpringOffset) { it }
                    } else {
                        slideInHorizontally(Motion.ScreenPush) { it } togetherWith
                            slideOutHorizontally(Motion.ScreenPush) { -it / 3 }
                    }
                },
                label = "overlay",
            ) { o ->
                when (o) {
                    null -> {}
                    is Overlay.CourseDetail -> CourseDetailCard(
                        courses.firstOrNull { it.id == o.courseId }, state)
                    is Overlay.EditCourse -> EditPageImpl(
                        draft = o.draft,
                        existing = courses.firstOrNull { it.id == o.draft.id },  // C6：按 id 查
                        onSave = { req, id ->
                            state.close()
                            scope.launch { onSaveCourse(req, id) }   // C6：create/update + replay/refresh
                        },
                        onDelete = o.draft.id?.let { id ->
                            {
                                state.close()
                                scope.launch { onDeleteCourse(id) }   // C6：engine.deleteLocal + replay/refresh
                            }
                        },
                        onCancel = state::close,
                        haptic = { state.hapticSink(it) },
                    )
                    is Overlay.Login -> LoginOverlay(state)
                    is Overlay.Pairing -> PairingOverlay(
                        state = state,
                        controller = pairing,               // C6：PairingController 注入
                        onRefresh = onRefresh,              // C6：engine.refresh（claim 成功后）
                    )
                }
            }
        }
        TabBar(state)
    }
}

@Composable
private fun TabBar(state: AppState) {
    val tabs = listOf(
        Page.Schedule to "课表",
        Page.Free to "空闲",
        Page.Settings to "设置",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            // T-02 §3.3 底：手势条让位——surface 覆盖到手势条，页签内容整体上移（TabBar 视觉归 T-03）
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        for ((p, label) in tabs) {
            val selected = state.page == p
            Box(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        else Color.Transparent)
                    .clickable {
                        // P30 收口（dispatch 最小修）：overlay 期间页签可点——go() 时顺带 close()。
                        // S-01 收敛：Login 门在场时 state.go/state.close 均已拒收（P40 豁免保留且下沉到状态层）。
                        state.go(p)
                        if (state.overlay != null && state.overlay !is Overlay.Login) state.close()
                    }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(
                    label,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
    }
}

/** 指示 chip：离线=中性 surfaceVariant；未配对=可点（onClick 提供时）。 */
@Composable
private fun IndicatorChip(text: String, onClick: (() -> Unit)? = null) {
    var modifier = Modifier
        .clip(RoundedCornerShape(50))
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .padding(horizontal = 12.dp, vertical = 5.dp)
    if (onClick != null) modifier = modifier.clickable(onClick = onClick)
    Box(modifier) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val WeekCN = listOf("一", "二", "三", "四", "五", "六", "日")

private fun weekKindText(c: CourseEntity): String = when (c.weekKind) {
    "every" -> "每周"
    "odd" -> "单周"
    "even" -> "双周"
    "range" -> "第${c.weekStart}-${c.weekEnd}周"
    else -> c.weekKind
}

/**
 * 课程详情小卡片（spec 5.3 页面⑥：点色块弹小卡片，不跳页）。
 * 简报无 Detail 实现规格 → 按 Task 10 接线核对单落地 + P9 UI 自由度备案；
 * note 备注字段必显（spec P0，真机手测清单第 4 项核验点）。
 */
@Composable
private fun CourseDetailCard(course: CourseEntity?, state: AppState) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        AppCard(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            Column(
                Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (course == null) {
                    Text("课程不存在或已删除", style = MaterialTheme.typography.bodyLarge)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { state.close() }) { Text("关闭") }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(
                                    SchedulesyncDefaults.CoursePalette[
                                        course.colorIndex.coerceIn(0, 7)
                                    ]
                                ),
                        )
                        Text(course.name, style = MaterialTheme.typography.titleMedium)
                    }
                    DetailRow("老师", course.teacher)
                    DetailRow("教室", course.location)
                    DetailRow(
                        "时间",
                        "周${WeekCN[course.dayOfWeek - 1]} 第${course.periodStart}-${course.periodEnd}节",
                    )
                    DetailRow("周次", weekKindText(course))
                    DetailRow("备注", course.note)   // spec P0：note 字段必显
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = {
                            state.open(
                                Overlay.EditCourse(
                                    EditDraft(
                                        course.id, course.dayOfWeek,
                                        course.periodStart, course.periodEnd,
                                    )
                                )
                            )
                        }) { Text("编辑") }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { state.close() }) { Text("关闭") }
                    }
                }
            }
        }
    }
}

/** 详情一行：label + value；value 空/空串整行不显示。 */
@Composable
private fun DetailRow(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
