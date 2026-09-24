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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.schedulesync.app.design.Haptics
import com.schedulesync.app.design.Motion

@Composable
fun MainScreen(state: AppState) {
    // P5/P17 收敛：haptics 组合期接线——sink 仍为默认 no-op 时用 LocalView 接系统震动；
    // 测试注入 hapticSink 后 hapticSinkDefaulted=false，不覆盖。
    val view = LocalView.current
    if (state.hapticSinkDefaulted) {
        state.hapticSink = { Haptics(view).fire(it) }
    }
    Column(Modifier.fillMaxSize()) {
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
                    is Page.Schedule -> SchedulePage(state)
                    is Page.Free -> FreePage(state)
                    is Page.Settings -> SettingsPage(state)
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
                    is Overlay.CourseDetail -> CourseDetailSheet(o, state)
                    is Overlay.EditCourse -> EditPagePlaceholder(o, state)
                    is Overlay.Login -> LoginPlaceholder(state)
                    is Overlay.Pairing -> PairingPlaceholder(state)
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
    androidx.compose.foundation.layout.Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
    ) {
        for ((p, label) in tabs) {
            val selected = state.page == p
            Box(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        else Color.Transparent)
                    .clickable { state.go(p) }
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
