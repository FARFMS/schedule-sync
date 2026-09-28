package com.schedulesync.app.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.IntOffset

/**
 * 全 APP 唯一动效曲线常量表（spec：动效统一走单一常量表，60/120fps 不掉帧）。
 *
 * T-13 §2.4 收口（表字面为唯一权威）：
 * - 默认 UI 一律 `spring(400, 1.0f)`（= StiffnessMediumLow，response 0.314s、ζ=1.0 不过冲；
 *   `apple-design` §4 response 0.3–0.4s + 默认 damping 1.0）——M1/M2/M3/M4/M7；
 * - 动量场景 `spring(400, 0.8f)`（M6，过冲 1.5% 克制）；边界归位 `spring(400, 1.0f)`（M9）；
 * - 按下态例外 `tween(100, easeOutApple)`（M8，即时反馈非页面终态，消费在 MainScreen TabBar）；
 * - A-13 裁定 P28：spring 为终态，Duration* 字面时长仅作规格参照保留，不再约束观感。
 */
object Motion {
    const val DurationScreenMs = 320     // A-13/P28：规格参照（推入终态由 ScreenPush spring 承担）
    const val DurationTabMs = 260        // A-13/P28：规格参照（Tab 切换终态由 spring 承担）
    const val DurationSheetMs = 300      // A-13/P28：规格参照（弹层终态由 spring 承担）
    const val DurationFadeInMs = 180     // A-13/P28：规格参照（淡入终态由 ScreenFade spring 承担）

    /** iOS 式 ease-out：快起慢收（cubic-bezier(0.22, 1, 0.36, 1) ≈ easeOutQuint 观感）。 */
    fun easeOutApple(): Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    fun easeOutAppleSoft(): Easing = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)

    /** M1 页面横推（iOS push）：`spring(400, 1.0f)`——临界阻尼不过冲（§2.4 表字面，原 damping 0.92）。 */
    val ScreenPush: FiniteAnimationSpec<IntOffset> = spring(
        stiffness = 400f,
        dampingRatio = 1.0f,
    )

    /** M7 色块淡入/空态出现 + M10 alpha 伴随：`spring(400, 1.0f)`（alpha 同样走 spring，原 tween(180)）。 */
    val ScreenFade: FiniteAnimationSpec<Float> = spring(stiffness = 400f, dampingRatio = 1.0f)

    /** M3 登录/注册胶囊滑块：`spring(400, 1.0f)`（原 tween(260)，A-13/P28 spring 为终态）。 */
    val TabMorph: FiniteAnimationSpec<Float> = spring(stiffness = 400f, dampingRatio = 1.0f)

    /** M4/M5 弹层开合（Float 版：详情卡/配对卡回弹与 scrim 联动同参）：`spring(400, 1.0f)`。 */
    val SheetSpring: FiniteAnimationSpec<Float> = spring(stiffness = 400f, dampingRatio = 1.0f)

    // Task 8 P5 跨任务补条授权：Tab 切换微移（IntOffset，fadeIn/slideIn 链用）
    /** M2 Tab 内容切换（fadeIn + 8pt 微移的位移分量）：`spring(400, 1.0f)`（原 tween(260)）。 */
    val TabsSlide: FiniteAnimationSpec<IntOffset> = spring(stiffness = 400f, dampingRatio = 1.0f)

    // Task 8 P5 跨任务补条授权：SheetSpring 的 IntOffset 版（slideIn/OutVertically 消费）
    /**
     * M4/M5 弹层开合（IntOffset 版）：开 `slideInVertically` 与关 `slideOutVertically` 共用
     * 本同一参数的下滑镜像，`spring(400, 1.0f)`=0.314s（§2.4 表字面，原 StiffnessMedium 1500）。
     */
    val SheetSpringOffset: FiniteAnimationSpec<IntOffset> = spring(
        stiffness = 400f,
        dampingRatio = 1.0f,
    )

    // ---------- T-06 §2.4（M6 / M9 两项，T-13 复核保持） ----------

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
