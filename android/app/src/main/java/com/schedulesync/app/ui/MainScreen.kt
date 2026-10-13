package com.schedulesync.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.TeachingWeek
import com.schedulesync.app.design.AppCard
import com.schedulesync.app.design.Haptics
import com.schedulesync.app.design.LocalDesignTokens
import com.schedulesync.app.design.Motion
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.design.TabIcons
import com.schedulesync.app.design.asTextOn
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.sync.UiSyncState
import com.schedulesync.app.ui.edit.EditPageImpl
import com.schedulesync.app.ui.free.FreePageImpl
import com.schedulesync.app.ui.schedule.SchedulePageImpl
import com.schedulesync.app.ui.splash.StartupPrep
import com.schedulesync.app.ui.settings.PairingController
import com.schedulesync.app.ui.settings.PairingOverlay
import com.schedulesync.app.ui.settings.SettingsKeys
import com.schedulesync.app.ui.settings.SettingsPageImpl
import com.schedulesync.app.ui.settings.colorHex
import kotlin.math.roundToInt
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
    onLogout: (suspend () -> Unit)? = null,                          // 条 4：退出登录（authRepo.logout）
    onRefresh: (suspend () -> Unit)? = null,
    preassemble: StartupPrep? = null,                               // 条 11 U6：预组装协调状态（null = 不接线，U5 现状）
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
        // 内容区（专项分析 10-03「C. 三页签」）：页签切换改由三个 alpha 层承担——不再走 AnimatedContent
        // 的页切换路径（原 iOS 式 8pt 微移一并移除：三页在 z 轴叠加，位移动画会叠出双层错位；
        // 横推本来就只留给导航栈）。可见性过渡 = 透明度，终态取 Motion.ScreenFade。
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // M7/M10 表内唯一 alpha 常量 Motion.ScreenFade（spring(400,1.0)）；原 tween(180) 已按
            // A-13/P28 收表，Duration* 字面仅作规格参照，故不另造 tween 时长。
            val scheduleAlpha by animateFloatAsState(
                targetValue = if (state.page is Page.Schedule) 1f else 0f,
                animationSpec = Motion.ScreenFade,
                label = "scheduleAlpha",
            )
            val freeAlpha by animateFloatAsState(
                targetValue = if (state.page is Page.Free) 1f else 0f,
                animationSpec = Motion.ScreenFade,
                label = "freeAlpha",
            )
            val settingsAlpha by animateFloatAsState(
                targetValue = if (state.page is Page.Settings) 1f else 0f,
                animationSpec = Motion.ScreenFade,
                label = "settingsAlpha",
            )

            // 页层宿主规则（D6 R1，见 [keepalivePageLayer]）：当前页 zIndex 置顶、非当前页在下，
            // 且全部页层 z ≤ 0——只在三页层内部排序，整体仍在 DetailScrim 与 overlay 之下。
            // 课表页：**常驻组合**（D6 保活）——alpha 只控可见性，切页不再离开组合，返回课表
            // 不重建（旧实现 alpha 归零即退场，返回时重建当前周+下周两页）。常驻代价：alpha=0
            // 的层仍在命中测试里——非当前页吞捕获流（切走前已起手的 tap/长按/拖动在抬手时被
            // 撤销），新触摸由层序归属当前页；当前页不吞任何事件，页内手势全程可用。
            val pageNow = state.page
            val scheduleActive = pageNow is Page.Schedule
            val freeActive = pageNow is Page.Free
            val settingsActive = pageNow is Page.Settings
            Box(
                Modifier
                    .keepalivePageLayer(active = scheduleActive) { state.page is Page.Schedule }
                    .graphicsLayer { alpha = scheduleAlpha },
            ) {
                SchedulePageImpl(
                    state = state,
                    preassemble = preassemble,
                    courses = courses,
                    lastUpdatedLabel = lastUpdatedLabel(courses, clock),
                    teachingWeek = teachingWeek,
                    today = today,
                    clock = clock,
                    termStartMonday = termStartMonday,
                )
            }
            // 空闲页：alpha 门控离场（非当前页淡出落定后退出组合）；当前页首帧即组合——
            // alpha=0 首帧也要有可命中的内容，不能因延后组合留一帧输入空窗。
            Box(
                Modifier
                    .keepalivePageLayer(active = freeActive) { state.page is Page.Free }
                    .graphicsLayer { alpha = freeAlpha },
            ) {
                if (freeAlpha > 0f || freeActive) {
                    FreePageImpl(
                        courses = courses,                    // Task 10 C6：今日课下传
                        teachingWeek = teachingWeek,          // Task 10 C6：TeachingWeek.weekNumberOn(...)
                        dow = today.dayOfWeek.value,          // ISO 周一=1..周日=7
                    )
                }
            }
            // 设置页：同空闲页（alpha 门控 + 当前页首帧即组合）。
            Box(
                Modifier
                    .keepalivePageLayer(active = settingsActive) { state.page is Page.Settings }
                    .graphicsLayer { alpha = settingsAlpha },
            ) {
                if (settingsAlpha > 0f || settingsActive) {
                    SettingsPageImpl(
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
                        onLogout = onLogout,                  // 条 4：退出登录 → 既有登录门
                        haptic = { state.hapticSink(it) },
                    )
                }
            }
            // —— T-08 §3.7.4 / §3.8 详情卡 scrim 层 ——
            // 层级：本层在「课表页」之后、「overlay 层」之前组合 = 压课表之上、详情卡之下（Box 内 draw 顺序即 z 序）。
            // scrim 只在详情卡在场时存在（alpha>0 才组合），配对/编辑浮层期间不与详情卡叠层（§3.5 单 sheet）。
            val detailVisible = state.overlay is Overlay.CourseDetail
            val detailDrag = remember { DetailSheetDrag() }
            // 开卡复位：上一轮（含下滑关闭）冻结的位移不带进新卡。复位落在开卡后首帧之前，
            // 而详情卡开卡必经 slideInVertically 从屏外滑入（本层开合只由 null→CourseDetail 触发），
            // 故即便复位晚一帧也发生在卡片仍在屏外时，观感无痕迹。
            LaunchedEffect(detailVisible) { if (detailVisible) detailDrag.reset() }
            DetailScrim(
                visible = detailVisible,
                drag = detailDrag,
                onDismiss = { state.close() },
            )

            // overlay 层
            AnimatedContent(
                targetState = state.overlay,
                transitionSpec = {
                    // T-09 §3.7.1：编辑页与详情卡同为**纵向弹层**，开合共用同一组 M5 现有常量
                    // （Motion.SheetSpringOffset，与详情卡同参镜像；参数归 T-13，Motion.kt 不碰）；
                    // T-10 §3.6：配对浮层 sheet 化后同为纵向弹层（同参镜像）；登录保持横推 ScreenPush。
                    val verticalSheet = targetState is Overlay.CourseDetail ||
                        initialState is Overlay.CourseDetail ||
                        targetState is Overlay.EditCourse ||
                        initialState is Overlay.EditCourse ||
                        targetState is Overlay.Pairing ||
                        initialState is Overlay.Pairing
                    if (verticalSheet) {
                        // T-13 M10：位移一律伴随 alpha（减弱动画口径下仅剩透明度切换）
                        (slideInVertically(Motion.SheetSpringOffset) { it } +
                            fadeIn(Motion.ScreenFade)) togetherWith
                            (slideOutVertically(Motion.SheetSpringOffset) { it } +
                                fadeOut(Motion.ScreenFade))
                    } else {
                        (slideInHorizontally(Motion.ScreenPush) { it } +
                            fadeIn(Motion.ScreenFade)) togetherWith
                            (slideOutHorizontally(Motion.ScreenPush) { -it / 3 } +
                                fadeOut(Motion.ScreenFade))
                    }
                },
                label = "overlay",
            ) { o ->
                when (o) {
                    null -> {}
                    is Overlay.CourseDetail -> CourseDetailCard(
                        courses.firstOrNull { it.id == o.courseId }, state, detailDrag,
                    )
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

/**
 * 页层宿主规则（D6 R1；三个页层共用——组合调用/槽位/remember 身份不变，不换 key）：
 *
 * 1. **层序**：当前页 `zIndex 0`、非当前页 `-1`。只在三页层内部排序；全部页层 z ≤ 0，
 *    相对更晚放置的 DetailScrim / overlay 仍是下层（正 z 会越过浮层，禁止）。新触摸
 *    因此先命中当前页，淡出中的旧层不再截断当前页输入；
 * 2. **键盘**：非当前页 `canFocus = false`——不可获得焦点、也不保留可操作焦点
 *    （属性由后代焦点目标继承；切页时焦点失效并释放）。当前页与 overlay 不受限；
 * 3. **指针捕获流**：非当前页在 Initial 阶段消费全部 change（活动性**实时**读
 *    [AppState.page]，不依赖重启）——切走前已起手的 tap/长按/拖动在抬手时被撤销；
 *    当前页不消费任何事件。课表页横滑循环对宿主消费设三处检测（M-1 已锁定续动 +
 *    R2 抬手/锁定转移）：被收回的流不锁定/不提交/不震动，按 M6 同参回弹归位。
 */
private fun Modifier.keepalivePageLayer(
    active: Boolean,
    isActive: () -> Boolean,
): Modifier = this
    .fillMaxSize()
    .zIndex(if (active) 0f else -1f)
    .focusProperties { canFocus = active }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (!isActive()) {
                    event.changes.forEach { it.consume() }
                }
            }
        }
    }

/** 页签条目（§3.9）：页面 + 单词标签 + Material Symbols 图标 + 图标 tag（测试定位）。 */
private data class TabSpec(
    val page: Page,
    val label: String,
    val icon: ImageVector,
    val iconTag: String,
)

/**
 * T-03 §3.9 底部三页签：
 *
 * 1. 高度：容器 `padding(top = 8.dp)` + 每项命中区固定 `48.dp`（A-08 / Android 48dp 下限）；
 * 2. 背景：`bgCard`（= `colorScheme.surface`）+ 顶部 `divider` 1dp 纯色分层（§2.6 不用毛玻璃）；
 * 3. 选中态：胶囊 `primary@0.14` + 图标/标签 `themeA`（§3.9.3 保持现状）；按下态见 [tabPressedOverlay]（M8）；
 * 4. 图标 24dp + 标签**双编码**（A-16，不靠单一颜色/形状传信息）；
 * 5. 震动：切页 LIGHT 由 `AppState.go` 打，重点页签重复点选天然零震动、页切 alpha 的
 *    targetValue 未变也不重播切页过渡（P29 明文例外，不得补震动）；
 * 6. overlay 期间页签可点（P30），Login 门豁免行原样保留（P40）。
 *
 * 底部 `navigationBarsPadding()` 是 T-02 落的，在其上做：保持唯一，不重复、不删除。
 */
@Composable
private fun TabBar(state: AppState) {
    val tokens = LocalDesignTokens.current
    val onSurface = MaterialTheme.colorScheme.onSurface
    Column(
        Modifier
            .fillMaxWidth()
            // bgCard：scheduleSyncColorScheme 里 surface = token.bgCard，两主题自动跟随
            .background(MaterialTheme.colorScheme.surface)
            // T-02 §3.3 底：手势条让位——surface 覆盖到手势条，页签内容整体上移（T-03 不动其位置）
            .navigationBarsPadding(),
    ) {
        // §3.9.2 顶部 divider 1dp：纯色分层（不用毛玻璃），divider 是装饰级 token
        Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.divider))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = SchedulesyncDefaults.Space.S,
                    vertical = SchedulesyncDefaults.Space.S,
                ),
        ) {
            for (spec in TabBarSpecs) {
                val p = spec.page
                val selected = state.page == p
                // §2.1.1 亮度闸门：选中态主题色（用户输入）作图标 tint + 标签文字，落底 = 页签条
                // bgCard；失守自动降级 textPrimary（胶囊 primary@0.14 为装饰层，与 R7 图形钉同口径）
                val selectedTint = MaterialTheme.colorScheme.primary.asTextOn(tokens.bgCard, tokens.textPrimary)
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val pressT by animateFloatAsState(
                    targetValue = if (pressed == true) 1f else 0f,
                    animationSpec = tween(100, easing = Motion.easeOutApple()),  // M8：100ms 渐入/渐出
                    label = "tabPress",
                )
                Box(
                    Modifier
                        .weight(1f)
                        // §3.9.1 命中区 48dp 下限（A-08 实测）。评审 Minor#3：内容 24+4+20=48 零余量，
                        // fontScale>1 / CJK 行高略大须自然增高，否则链上 .clip() 会裁掉溢出的标签
                        .heightIn(min = 48.dp)
                        .padding(horizontal = SchedulesyncDefaults.Space.Xs)   // 相邻命中区 8dp 间隙（ux-guidelines）
                        .clip(RoundedCornerShape(SchedulesyncDefaults.Radius.Md))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else Color.Transparent,
                        )
                        .background(tabPressedOverlay(onSurface, pressT))      // M8 按下态
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                        ) {
                            // P30 收口（dispatch 最小修）：overlay 期间页签可点——go() 时顺带 close()。
                            // S-01 收敛：Login 门在场时 state.go/state.close 均已拒收（P40 豁免保留且下沉到状态层）。
                            state.go(p)
                            if (state.overlay != null && state.overlay !is Overlay.Login) state.close()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.Xs),
                    ) {
                        Icon(
                            imageVector = spec.icon,
                            // 标签文字已承担读屏语义，图标不重复播报（双编码由文字侧承担）
                            contentDescription = null,
                            modifier = Modifier
                                .size(24.dp)                          // §3.9.4 Consistent Icon Sizing
                                .testTag(spec.iconTag),
                            tint = if (selected) selectedTint else tokens.textSecondary,
                        )
                        Text(
                            spec.label,
                            // A-09 token 收敛：原 onSurface@0.55「透明度碰运气」→ textSecondary 实测档位
                            color = if (selected) selectedTint else tokens.textSecondary,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }
        }
    }
}

/** 三页签固定顺序：课表 / 空闲 / 设置。 */
private val TabBarSpecs = listOf(
    TabSpec(Page.Schedule, "课表", TabIcons.CalendarViewWeek, "tab_icon_schedule"),
    TabSpec(Page.Free, "空闲", TabIcons.FreeCancellation, "tab_icon_free"),
    TabSpec(Page.Settings, "设置", TabIcons.Settings, "tab_icon_settings"),
)

/** M8 按下态叠加层的不透明度：底色之上叠 `onSurface` 8%（§3.9「底色加深 8% / 100ms」）。 */
internal const val TabPressAlpha = 0.08f

/**
 * §3.9.3 按下态底色（M8：底色加深 8% / 100ms——时长由调用方 `tween(100)` 渐入，这里给终值）。
 *
 * 叠加层取 `onSurface`（token，屏内不判主题）：亮主题即字面「加深 8%」（近黑 8% 盖在 bgCard 上）；
 * 暗主题下同一枚墨色表现为提亮——这是 M3 state layer 的同款做法，若改用纯黑 8%，
 * 在 `#1C1C1E` 上只差 3/255，违反 `pro-rules › Interaction`「80–150ms 内给出清晰按下反馈」。
 *
 * [pressedFraction] 取 0..1（按下渐入进度），返回色只负责叠加，底色本身仍由胶囊/透明底承担。
 */
internal fun tabPressedOverlay(onSurface: Color, pressedFraction: Float): Color =
    onSurface.copy(alpha = TabPressAlpha * pressedFraction.coerceIn(0f, 1f))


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

// ============ T-08 §3.8 课程详情卡 sheet：scrim + grabber + 下滑关闭（M5 同参镜像） ============

/**
 * §3.7.4 scrim 基线不透明度：**Black@32%**（简报字面值）。
 * scrim 是硬约束 7 的明文例外（`Color.Black.copy(alpha = 0.32f)` 或等价 token 皆可），
 * 故此处作唯一字面常量固化，消费点只引本常量。
 */
internal const val DetailScrimAlpha = 0.32f

/** §3.8 下滑关闭位移阈值：位移 **>** 120dp（简报字面）。 */
internal const val SheetDismissDistanceDp = 120f

/**
 * §3.8 下滑关闭速度阈值：松手速度 **>** 800dp/s【判断】——简报未给具体值，按既有翻页
 * （T-06 `PageCommitVelocityDpPerS = 800f`）同量级取值，真机手感可调。
 */
internal const val SheetDismissVelocityDpPerS = 800f

/** §3.8.3 抓手条尺寸 12dp×4dp（§3.8 字面色），色取 `divider`。 */
internal const val SheetGrabberWidthDp = 12f
internal const val SheetGrabberHeightDp = 4f

/** 测试定位 tag：抓手条。 */
internal const val DetailGrabberTag = "detail_grabber"

/** 测试定位 tag：scrim 层（点空白关闭的那一层）。 */
internal const val DetailScrimTag = "detail_scrim"

/** 测试定位 tag：可纵向拖动的详情卡本体。 */
internal const val DetailCardTag = "detail_sheet_card"

/**
 * §3.8 下滑关闭判定（纯函数，JVM 可断言）：位移 **>** 120dp **或** 松手速度 **>** 800dp/s。
 *
 * [displacementPx] 与 [velocityPxPerS] 均以**向下为正**；[density] 把 dp 阈值折成 px。
 * 边界口径与 T-06 `pageRelease` 一致：恰好等于阈值**不**关闭（字面「>120dp」）。
 */
internal fun sheetDismiss(displacementPx: Float, velocityPxPerS: Float, density: Float): Boolean =
    displacementPx > SheetDismissDistanceDp * density ||
        velocityPxPerS > SheetDismissVelocityDpPerS * density

/**
 * §3.8.2 拖动期 scrim 随位移**同步变浅**：位移 0 → 关闭阈值时 alpha 线性 [base] → 0，
 * 越阈保持 0，回拖原路加深【判断：线性映射、终点取 120dp 关闭阈值——与真机手感同调】。
 */
internal fun detailScrimAlpha(
    dragOffsetPx: Float,
    dismissDistancePx: Float,
    base: Float = DetailScrimAlpha,
): Float {
    val progress = if (dismissDistancePx <= 0f) 1f else dragOffsetPx / dismissDistancePx
    return base * (1f - progress.coerceIn(0f, 1f))
}

/**
 * §3.8 详情卡拖动状态：卡片位移与 scrim 联动**共用同一份**（分两份会错拍）。
 *
 * - 生命周期 = MainScreen 组合期（单实例），每次开卡由 `LaunchedEffect(visible)` 复位；
 * - **关闭动画期间不复位**：[dismissed] 置位后位移冻结在松手位置，出场位移（M5 同参 spring）
 *   从该位置接着往下滑——不回弹归零，也就不会出现「松手先跳回顶部、再往下滑」的断点。
 */
private class DetailSheetDrag {
    /** 跟手累计位移（向下为正；上拖在 onDelta 里钳到 0）。 */
    var rawOffsetPx by mutableFloatStateOf(0f)

    /** 手指是否在拖：拖动期 1:1 跟手（snap），松手后交给 M5 同参 spring。 */
    var dragging by mutableStateOf(false)

    /** 已判定关闭：位移冻结，出场动画只叠加 M5 位移、不归零。 */
    var dismissed by mutableStateOf(false)

    fun reset() {
        rawOffsetPx = 0f
        dragging = false
        dismissed = false
    }
}

/**
 * §3.7.4 详情 scrim：`Black@32%`，压课表之上、详情卡之下（层序见 MainScreen 组合顺序）。
 *
 * 1. 承担**点空白关闭**（§3.8.1）——`detectTapGestures` 同时把点击留在本层，不落到下层课表
 *    （落下去会开出编辑页 / 重开详情，破单 sheet）；
 * 2. 拖动期 alpha 随位移同步变浅（§3.8.2 字面），静止/回弹/出场走 M5 同参 spring；
 * 3. 仅 `alpha > 0` 才组合：详情卡不在场时本层连同 pointerInput 一起离开组合，
 *    课表页点击路径原样（命中测试只认组合在场的节点）。
 */
@Composable
private fun DetailScrim(visible: Boolean, drag: DetailSheetDrag, onDismiss: () -> Unit) {
    val dismissDistancePx = with(LocalDensity.current) { SheetDismissDistanceDp.dp.toPx() }
    val alpha by animateFloatAsState(
        targetValue = when {
            !visible -> 0f
            // 拖动 / 关闭冻结期：跟位移走；松手回弹时同参同帧回到基线（与卡片位移同一 spring 参数）
            drag.dragging || drag.dismissed -> detailScrimAlpha(drag.rawOffsetPx, dismissDistancePx)
            else -> DetailScrimAlpha
        },
        animationSpec = if (drag.dragging) snap() else Motion.SheetSpring,
        label = "detailScrim",
    )
    if (alpha > 0.001f) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = alpha))
                // key=visible：关掉详情的同一事件里 handler 复位为空，本层只在详情卡在场时吞点击
                .pointerInput(visible) {
                    if (visible) detectTapGestures { onDismiss() }
                }
                .testTag(DetailScrimTag),
        )
    }
}

/**
 * 课程详情卡（§3.8 / A-11）：由「不透明全屏占位」改为 scrim 之上的**浮层卡**。
 *
 * - grabber 12dp×4dp（§3.8.3）提示可下滑；
 * - **下滑关闭**（P26 镜像）：拖动 1:1 跟手，松手按 [sheetDismiss] 判定——越阈则先冻结位移、
 *   同一事件里 `state.close()`，出场由 M5 `slideOutVertically(Motion.SheetSpringOffset)` 从松手位置
 *   继续下滑；未越阈用 M5 同参 spring（[Motion.SheetSpring] = spring(400, 1.0f)）回弹。
 *   开=上滑入、关=下滑出同一参数；`Motion.kt` 零改动。
 * - note 必显（spec P0）：`DetailRow("备注", course.note)` 原样保留。
 */
@Composable
private fun CourseDetailCard(course: CourseEntity?, state: AppState, drag: DetailSheetDrag) {
    val tokens = LocalDesignTokens.current
    val density = LocalDensity.current
    // 位移值只在 layout / 手势回调里被读（不进组合体判定）→ 拖动期不触发逐帧重组
    val offsetPx by animateFloatAsState(
        targetValue = if (drag.dragging || drag.dismissed) drag.rawOffsetPx else 0f,
        animationSpec = if (drag.dragging) snap() else Motion.SheetSpring,
        label = "sheetDrag",
    )
    Box(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        AppCard(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .testTag(DetailCardTag)
                // 位移跟手（layout 级 offset，不是整层 alpha 淡出）
                .offset { IntOffset(0, offsetPx.roundToInt()) }
                .draggable(
                    state = rememberDraggableState { delta ->
                        drag.rawOffsetPx = (drag.rawOffsetPx + delta).coerceAtLeast(0f)
                    },
                    orientation = Orientation.Vertical,
                    onDragStarted = {
                        // 回弹途中再次抓住：从当前动画位移续起，不跳回上次松手点
                        drag.rawOffsetPx = offsetPx
                        drag.dragging = true
                    },
                    onDragStopped = { velocity ->
                        drag.dragging = false
                        if (sheetDismiss(drag.rawOffsetPx, velocity, density.density)) {
                            drag.dismissed = true   // 先冻结位移，同一事件里再关（不给回弹留一帧）
                            state.close()
                        }
                    },
                ),
            elevation = SchedulesyncDefaults.Elevation.Floating,
        ) {
            // §3.8.3 grabber：12dp×4dp、divider 色、圆条、居中
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = SchedulesyncDefaults.Space.S)
                    .width(SheetGrabberWidthDp.dp)
                    .height(SheetGrabberHeightDp.dp)
                    .clip(RoundedCornerShape(50))
                    .background(tokens.divider)
                    .testTag(DetailGrabberTag),
            )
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
                        DetailCloseButton(state, tokens.textSecondary)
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
                        // §3.8.5「编辑」labelLarge + themeA（themeA 作文字过 §2.1.1 亮度闸门，
                        // 落底 bgCard 失守即降级 textPrimary；默认色不受影响）
                        TextButton(onClick = {
                            state.open(
                                Overlay.EditCourse(
                                    EditDraft(
                                        course.id, course.dayOfWeek,
                                        course.periodStart, course.periodEnd,
                                    )
                                )
                            )
                        }) {
                            Text(
                                "编辑",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary.asTextOn(tokens.bgCard, tokens.textPrimary),
                            )
                        }
                        Spacer(Modifier.width(SchedulesyncDefaults.Space.S))
                        DetailCloseButton(state, tokens.textSecondary)
                    }
                }
            }
        }
    }
}

/** §3.8.5 关闭按钮：`labelLarge` + `textSecondary`（详情卡两个分支共用）。 */
@Composable
private fun DetailCloseButton(state: AppState, contentColor: Color) {
    TextButton(
        onClick = { state.close() },
        colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
    ) {
        Text("关闭", style = MaterialTheme.typography.labelLarge)
    }
}

/** 详情一行：label + value；value 空/空串整行不显示。副文案取 token（A-09 / §3.8.4）。 */
@Composable
private fun DetailRow(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    val tokens = LocalDesignTokens.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            // A-09 / §3.8.4：原 onSurface.copy(alpha = 0.55f)（等效 3.84:1 < 4.5）→ textSecondary 实测档位
            color = tokens.textSecondary,
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
