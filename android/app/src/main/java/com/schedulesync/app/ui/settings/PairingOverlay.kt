package com.schedulesync.app.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.LocalDesignTokens
import com.schedulesync.app.design.Motion
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.network.ApiException
import com.schedulesync.app.network.ClaimRes
import com.schedulesync.app.network.PairApi
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.DetailScrimAlpha
import com.schedulesync.app.ui.Overlay
import com.schedulesync.app.ui.SheetDismissDistanceDp
import com.schedulesync.app.ui.SheetGrabberHeightDp
import com.schedulesync.app.ui.SheetGrabberWidthDp
import com.schedulesync.app.ui.detailScrimAlpha
import com.schedulesync.app.ui.sheetDismiss
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 测试定位 tag：配对 scrim 层（点空白关闭的那一层；与详情 scrim 分 tag，单 sheet 断言各自判在场）。 */
internal const val PairingScrimTag = "pairing_scrim"

/** 测试定位 tag：配对底部弹层卡本体（可纵向拖动）。 */
internal const val PairingSheetTag = "pairing_sheet"

/** 测试定位 tag：抓手条。 */
internal const val PairingGrabberTag = "pairing_grabber"

/** 测试定位 tag：invite 加载中的 18dp 指示器（替代「—」）。 */
internal const val PairingLoadingTag = "pairing_loading"

/**
 * 配对控制器（Produces，Task 11 消费）：invite 幂等（简报括注——直接透传服务端码，
 * 不自建本地码状态），claim 归 Result（结构化取消透传，P24 同口径）。
 */
class PairingController(private val api: PairApi) {
    suspend fun loadCode(): String = api.invite().code

    suspend fun claim(code: String): Result<ClaimRes> = try {
        Result.success(api.claim(code))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/**
 * 配对浮层 T-10 §3.6：由「全屏 Column + 取消按钮」改为 **底部弹层 sheet**——
 *
 * 1. 结构 = scrim（`Black@32%`，与详情卡同值同层语义，共用 `DetailScrimAlpha`/`detailScrimAlpha`）
 *    + 底部对齐卡（`bgCard`/surface + R-lg 上圆角 + 8dp elevation）+ 抓手条 12×4dp；
 * 2. **下滑关闭**（P26 同源镜像）：拖动 1:1 跟手，松手走 `sheetDismiss`（>120dp 或 >800dp/s），
 *    越阈先冻结位移再 `state.close()`，开/关/回弹一律消费 `Motion.SheetSpring(Orientation)`
 *    **现有常量**（`Motion.kt` 不碰，参数归 T-13）；
 * 3. **loading 态**：`loadCode` 期间大码区显示 18dp `CircularProgressIndicator`，不再显示「—」；
 * 4. **成功路径三件零改动**：`hapticSink(SUCCESS)` + `close()` + `onRefresh` 字面与接线保持原样；
 * 5. 单 sheet：本浮层占据 overlay 槽位（AnimatedContent 内），配对期间详情卡/编辑页出树。
 *
 * 根层无子命中的空白区由根层 no-op 吞掉（命中截断：scrim 缺席窗口里点击不穿透到下层课表）。
 */
@Composable
fun PairingOverlay(
    state: AppState,
    controller: PairingController? = null,
    onRefresh: (suspend () -> Unit)? = null,
) {
    val drag = remember { PairingSheetDrag() }
    var inviteCode by remember { mutableStateOf<String?>(null) }
    // loading = invite 仍在拉取（无 controller 占位时首帧即 false，大码区照旧「—」）
    var loading by remember { mutableStateOf(controller != null) }

    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        inviteCode = try {
            c.loadCode()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null   // 离线/失败：大码区留「—」，claim 输入仍可用
        }
        loading = false
    }

    Box(
        Modifier
            .fillMaxSize()
            // 与登录门/编辑页同款：根层吞空白点击——scrim 不在场的窗口（出场 alpha→0）里
            // 不落到下层课表；子层（scrim/卡）命中优先，父层只接子层未消费的点击。
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        PairingScrim(state = state, drag = drag, onDismiss = { state.close() })
        PairingSheetCard(
            state = state,
            controller = controller,
            onRefresh = onRefresh,
            drag = drag,
            inviteCode = inviteCode,
            loading = loading,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/**
 * §3.6 配对 scrim：`Black@32%`，压下层课表之上、配对卡之下（层序 = PairingOverlay 内源序：
 * scrim 先于卡组合）。拖动期 alpha 随位移同步变浅（与详情卡同一 `detailScrimAlpha` 映射），
 * 关闭（`state.overlay` 离开 Pairing）时同参 spring 淡出。
 */
@Composable
private fun PairingScrim(state: AppState, drag: PairingSheetDrag, onDismiss: () -> Unit) {
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val dismissDistancePx = with(LocalDensity.current) { SheetDismissDistanceDp.dp.toPx() }
    // 入场淡入（详情卡同款观感）：新组合首帧 target=0，落定后走 M5 同参 spring 到基线
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val pairingVisible = state.overlay is Overlay.Pairing
    val alpha by animateFloatAsState(
        targetValue = when {
            drag.dragging || drag.dismissed -> detailScrimAlpha(drag.rawOffsetPx, dismissDistancePx)
            !pairingVisible || !entered -> 0f
            else -> DetailScrimAlpha
        },
        animationSpec = if (drag.dragging) snap() else Motion.SheetSpring,
        label = "pairingScrim",
    )
    if (alpha > 0.001f) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = alpha))
                // key=Unit：handler 只在本层在场时存在，回调经 rememberUpdatedState 取最新
                .pointerInput(Unit) { detectTapGestures { currentOnDismiss() } }
                .testTag(PairingScrimTag),
        )
    }
}

/**
 * §3.6 配对底部弹层卡：抓手条 → 标题 `titleLarge` → 说明 `bodyMedium` → 大码 `displaySmall`
 * （loading 期换 18dp 指示器）→ claim 输入（`imePadding` 键盘避让保持）→「绑定」→ 行内红字错误。
 *
 * 成功路径三件（SUCCESS 震动 / 关闭 / 刷新）字面与接线保持 T-10 之前原样。
 */
@Composable
private fun PairingSheetCard(
    state: AppState,
    controller: PairingController?,
    onRefresh: (suspend () -> Unit)?,
    drag: PairingSheetDrag,
    inviteCode: String?,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val tokens = LocalDesignTokens.current
    val density = LocalDensity.current
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    // 位移只进 layout/手势回调（不进组合体判定）→ 拖动期不触发逐帧重组
    val offsetPx by animateFloatAsState(
        targetValue = if (drag.dragging || drag.dismissed) drag.rawOffsetPx else 0f,
        animationSpec = if (drag.dragging) snap() else Motion.SheetSpring,
        label = "pairingSheetDrag",
    )
    val sheetShape = RoundedCornerShape(
        topStart = SchedulesyncDefaults.Radius.Lg,
        topEnd = SchedulesyncDefaults.Radius.Lg,
    )

    Column(
        modifier
            .fillMaxWidth()
            // T-02 §3.3 键盘避让保持：claim 输入随 IME 上移（底边仍贴屏，背景盖到键盘下）
            .imePadding()
            // 位移跟手（layout 级 offset，不是整层淡出）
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
            )
            // §2.3：bgCard + R-lg 上圆角 + 8dp elevation（浮层高度差）
            .shadow(elevation = SchedulesyncDefaults.Elevation.Floating, shape = sheetShape)
            .clip(sheetShape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .testTag(PairingSheetTag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // §3.6 抓手条（T-08 同款 12dp×4dp、divider 色、圆条、居中）
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = SchedulesyncDefaults.Space.S)
                .width(SheetGrabberWidthDp.dp)
                .height(SheetGrabberHeightDp.dp)
                .clip(RoundedCornerShape(50))
                .background(tokens.divider)
                .testTag(PairingGrabberTag),
        )

        Row(
            Modifier.fillMaxWidth().padding(top = SchedulesyncDefaults.Space.Xs),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("配对", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { state.close() }) { Text("取消") }
        }

        // §3.6 说明：为什么需要配对（bodyMedium，副文案取 textSecondary token）
        Text(
            "输入对方的邀请码完成绑定，绑定后课表与空闲安排自动同步。",
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textSecondary,
            modifier = Modifier.padding(top = SchedulesyncDefaults.Space.Xs),
        )

        // invite 大码显示；loading 期间按 §3.6 换 18dp 指示器（不再显示「—」）
        if (loading) {
            Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    Modifier.width(18.dp).height(18.dp).testTag(PairingLoadingTag),
                    strokeWidth = 2.dp,
                )
            }
        } else {
            Text(
                inviteCode ?: "—",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 24.dp),
            )
        }

        // claim 输入：6-8 位大写归一
        OutlinedTextField(
            value = input,
            onValueChange = { v -> input = v.uppercase().take(8); error = null },
            label = { Text("输入邀请码") },
            singleLine = true,
            isError = error != null,
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        )

        Button(
            onClick = {
                scope.launch {
                    val c = controller ?: return@launch
                    val r = c.claim(input)
                    if (r.isSuccess) {
                        state.hapticSink(HapticLevel.SUCCESS)
                        state.close()
                        onRefresh?.invoke()
                    } else {
                        val e = r.exceptionOrNull()
                        if (e is ApiException && (e.status == 409 || e.status == 404)) error = e.message
                    }
                }
            },
            enabled = controller != null && input.length >= 6,
            modifier = Modifier.padding(top = 16.dp),
        ) { Text("绑定") }

        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/**
 * §3.6 配对卡拖动状态：卡片位移与 scrim 联动共用同一份（分两份会错拍）。
 *
 * 生命周期 = PairingOverlay 组合期（关卡即出组合，下次开卡天然是干净状态）；
 * 关闭动画期间不复位——[dismissed] 置位后位移冻结在松手位置，出场位移从该位置继续下滑。
 */
private class PairingSheetDrag {
    /** 跟手累计位移（向下为正；上拖在 onDelta 里钳到 0）。 */
    var rawOffsetPx by mutableFloatStateOf(0f)

    /** 手指是否在拖：拖动期 1:1 跟手（snap），松手后交给 M5 同参 spring。 */
    var dragging by mutableStateOf(false)

    /** 已判定关闭：位移冻结，出场动画只叠加 M5 位移、不归零。 */
    var dismissed by mutableStateOf(false)
}
