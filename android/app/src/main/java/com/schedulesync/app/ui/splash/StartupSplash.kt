package com.schedulesync.app.ui.splash

import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** 测试定位 tag：开场遮罩根（StartupSplashTest 消费）。 */
internal const val SplashTag = "startup_splash"

/** 测试定位 tag：占位图单点替换位（StartupSplashTest 消费）。 */
internal const val SplashImageTag = "startup_splash_image"

/** 段打点 tag——与既有 MainActivity/App.kt 同一字面量（`adb logcat -s StartupTrace` 命令不变）。 */
private const val SplashTraceTag = "StartupTrace"

/**
 * 条 11 开场遮罩（简报 §3.1）：APP 启动后、登录注册门出现**之前**的独立遮罩层——
 * 作为 MainActivity 根 Box 中**最后组合**的兄弟节点（同 Box 后组合 = 后绘制在上），
 * 盖住登录门与课表；门五语义（AppState）零接触。
 *
 * - **时长**：以预处理实际完成时间为准（组装完成 / 跳过定案即收场）、上限
 *   [SplashMaxDurationMillis]（delay 兜底 → [StartupPrep.onDeadline] 降级进程序）；
 * - **输入隔离**：Initial pass 消费全部指针事件——遮罩期间下层（门/课表）收不到任何点按，
 *   收场后自然恢复（StartupSplashTest 输入隔离钉）；
 * - **打点**：收场时记一条 `StartupTrace` 段读数（时长 + 组装完成度，条 1 后续对比用）。
 */
@Composable
internal fun StartupSplash(prep: StartupPrep) {
    if (!prep.splashVisible) return
    val shownAt = remember { SystemClock.elapsedRealtime() }
    // 上限兜底（简报 §3.1：目标 2s、上限 2s）：到点仍未完成 → 收场 + 降级（剩余周现场组合）
    LaunchedEffect(Unit) {
        delay(SplashMaxDurationMillis)
        prep.onDeadline()
    }
    // StartupTrace 段读数（onDispose = 实际收场时刻；终态下才记，组合拆除不误记）
    DisposableEffect(Unit) {
        onDispose {
            if (!prep.splashVisible) {
                Log.d(
                    SplashTraceTag,
                    "splash end phase=${prep.phase}" +
                        " visible=${SystemClock.elapsedRealtime() - shownAt}ms" +
                        " assembled=${prep.assembled.size}/${prep.totalWeeks}" +
                        // 评审 M7：prep.degraded 并入段读数（降级标记在主源原先无消费点）
                        " degraded=${prep.degraded}",
                )
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // 输入隔离：Initial pass 先于一切 Main pass 手势消费事件（下层点不到、也不误动手势）
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            }
            .testTag(SplashTag),
        contentAlignment = Alignment.Center,
    ) {
        SplashImage()
    }
}

/**
 * 占位图**单点替换位**（简报 §3.1：用户后期提供真图，换图只动这一处）：
 * 例如改为 `Image(painterResource(R.drawable.splash_real), contentDescription = null)`——
 * 遮罩结构、时长与测试 tag 均不动。当前为临时占位（纯色块 + 项目名文字，无外部素材依赖）。
 */
@Composable
internal fun SplashImage() {
    Box(
        Modifier
            .size(160.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
            .testTag(SplashImageTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "schedule-sync",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
