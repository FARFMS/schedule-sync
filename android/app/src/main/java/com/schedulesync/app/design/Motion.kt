package com.schedulesync.app.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset

/** 全 APP 唯一动效曲线常量表（spec：动效统一走单一常量表，60/120fps 不掉帧）。 */
object Motion {
    const val DurationScreenMs = 320     // 页面推入/退出
    const val DurationTabMs = 260        // Tab 切换
    const val DurationSheetMs = 300      // 弹层
    const val DurationFadeInMs = 180     // 色块淡入

    /** iOS 式 ease-out：快起慢收（cubic-bezier(0.22, 1, 0.36, 1) ≈ easeOutQuint 观感）。 */
    fun easeOutApple(): Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    fun easeOutAppleSoft(): Easing = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)

    /** 页面横推（iOS push）：位移用 spring，阻尼偏高不回弹过冲。 */
    val ScreenPush: FiniteAnimationSpec<IntOffset> = spring(
        stiffness = Spring.StiffnessMediumLow,
        dampingRatio = 0.92f,
    )
    val ScreenFade: FiniteAnimationSpec<Float> = tween(DurationFadeInMs, easing = easeOutApple())
    val TabMorph: FiniteAnimationSpec<Float> = tween(DurationTabMs, easing = easeOutApple())
    val SheetSpring: FiniteAnimationSpec<Float> = spring(
        stiffness = Spring.StiffnessMedium,
        // 简报原文 Spring.DampedMotionRatio 在 animation-core 1.11.0 不存在；
        // 按语义（damped = 不过冲）收敛为 DampingRatioNoBouncy(1.0f)。已备案 concern。
        dampingRatio = Spring.DampingRatioNoBouncy,
    )

    // Task 8 P5 跨任务补条授权：Tab 切换微移（IntOffset， fadeIn/slideIn 链用）
    val TabsSlide: FiniteAnimationSpec<IntOffset> = tween(DurationTabMs, easing = easeOutApple())
    // Task 8 P5 跨任务补条授权：SheetSpring 的 IntOffset 版（slideIn/OutVertically 消费）
    val SheetSpringOffset: FiniteAnimationSpec<IntOffset> = spring(
        stiffness = Spring.StiffnessMedium,
        dampingRatio = Spring.DampingRatioNoBouncy,
    )

    // ---------- T-06 §2.4（本任务唯一动效授权：M6 / M9 两项） ----------

    /**
     * M6 横滑切周（档 A，§3.1.8）：跟手阶段 1:1 无动画；松手越阈 `spring(400, 0.8f)` 并
     * **传入释放初速**（apple-design「Pass the pointer's release velocity as the spring's
     * initial velocity」），未越阈同参回弹。 stiffness/dampingRatio 为字面 400/0.8【判断】，
     * 真机手感可调（MotionTest 钉字面）。
     */
    val PageSettle: SpringSpec<Float> = spring(stiffness = 400f, dampingRatio = 0.8f)

    /**
     * M9 边界阻尼归位：拖拽撞到第一周/整页超界的渐近阻尼后，松手 `spring(400, 1.0f)`
     * 临界阻尼归位（不过冲回中线，不带初速——边界回拉带初速会越过中线冲进可翻区）。
     */
    val PageEdgeSettle: SpringSpec<Float> = spring(stiffness = 400f, dampingRatio = 1.0f)
}
