package com.schedulesync.app.ui.splash

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import kotlin.math.abs

/**
 * 条 11（§10.1/§10.2 定案）开场遮罩与启动期全学期预组装的协调状态。
 *
 * 纯逻辑（JVM 可断言，StartupPrepTest 消费；不持有 Android 依赖，打点在组合侧记）：
 * 遮罩时长以「预处理实际完成时间」为准、上限 [SplashMaxDurationMillis]；到上限未完成
 * → [SplashPhase.TIMED_OUT] 收场进程序（剩余周降级为翻到时现场组合 = 现状，不劣化）。
 *
 * 定案输入（两事件任意先后到达，合取判定）：
 * - [onSession]：`null` = bootstrap 未决（继续等待）；`false` = 未登录 → 跳过
 *   （组装空表无意义，快速进登录门）；`true` = 已登录；
 * - [onLocalCourses]：本地 Room 首值是否含课表数据（复用既有 observeAll 通路）。
 *
 * 窗口：从 [termStartMonday] 起 [TermWeeksBudget] 周——学期周数当前无来源
 * （条 6 学期字典未落地）→ 硬编码常量，**条 6 落地后改为字典配置**。
 */
class StartupPrep(
    termStartMonday: LocalDate,
    /**
     * 遮罩放行开关（评审 I-2）：仅首次进入为 true（MainActivity 传
     * `savedInstanceState == null` 的 [freshStart]）；Activity 重建（旋转 / 字号 / 系统深色）
     * → false → [splashVisible] 恒 false，重组照常、开场遮罩不重播。
     * **只管遮罩**：状态机推进（等待 → 组装 → 完成/跳过/超时）与完成度口径不受影响。
     */
    private val maskEnabled: Boolean = true,
) {
    /** 学期组装窗口：[termStartMonday, termStartMonday + TermWeeksBudget) 周。 */
    private val window: Set<LocalDate> = (0 until TermWeeksBudget)
        .map { termStartMonday.plusWeeks(it.toLong()) }
        .toSet()

    private var loggedIn: Boolean? = null
    private var localKnown: Boolean = false
    private var localHasCourses: Boolean = false

    var phase: SplashPhase by mutableStateOf(SplashPhase.WAITING)
        private set

    /** 已组装周集合（增长受限于窗口，恒 ≤ [TermWeeksBudget]）。 */
    var assembled: Set<LocalDate> by mutableStateOf(emptySet())
        private set

    /** Splash 遮罩是否在场（等待期与组装期；[maskEnabled]=false 时恒 false——评审 I-2）。 */
    val splashVisible: Boolean
        get() = maskEnabled && (phase == SplashPhase.WAITING || phase == SplashPhase.ASSEMBLING)

    /** 超时降级标记：剩余周翻到时现场组合（= 现状，不劣化）。 */
    val degraded: Boolean
        get() = phase == SplashPhase.TIMED_OUT

    /** 组装目标总周数（学期窗口周数；StartupTrace 打点读数口径）。 */
    val totalWeeks: Int
        get() = TermWeeksBudget

    /**
     * session 落定回调：`null` 未决不动；已登录且数据就绪 → 组装；
     * 未登录 → 立即跳过（含组装中途登出的防御分支）。
     */
    fun onSession(loggedIn: Boolean?) {
        if (loggedIn == null) return
        this.loggedIn = loggedIn
        if (!loggedIn && phase == SplashPhase.ASSEMBLING) {
            phase = SplashPhase.SKIPPED
            return
        }
        decide()
    }

    /** 本地课表首值回调（observeAll 首个真值；区分 collectAsState 的占位 initial）。 */
    fun onLocalCourses(hasData: Boolean) {
        localKnown = true
        localHasCourses = hasData
        decide()
    }

    /** 登录合取数据的定案（仅等待期推进）。 */
    private fun decide() {
        if (phase != SplashPhase.WAITING) return
        val logged = loggedIn ?: return          // session 未决：继续等待（bootstrap 会落定）
        if (!logged) {
            phase = SplashPhase.SKIPPED
            return
        }
        if (!localKnown) return                  // 数据首值未到：继续等待
        phase = if (localHasCourses) SplashPhase.ASSEMBLING else SplashPhase.SKIPPED
    }

    /**
     * 逐周标记组装完成（预组装驱动逐帧调用）：仅组装期生效、仅学期窗口内的周计数、
     * 去重；集满 [TermWeeksBudget] 周 → [SplashPhase.FINISHED]（遮罩即收场）。
     */
    fun markAssembled(week: LocalDate) {
        if (phase != SplashPhase.ASSEMBLING) return
        if (week !in window) return              // 窗口外不计（页数上限防线）
        if (week in assembled) return
        assembled = assembled + week
        if (assembled.size >= TermWeeksBudget) phase = SplashPhase.FINISHED
    }

    /** 到达时长上限（遮罩侧 delay 兜底）：仅等待/组装期生效，已组装集合冻结。 */
    fun onDeadline() {
        if (phase == SplashPhase.WAITING || phase == SplashPhase.ASSEMBLING) {
            phase = SplashPhase.TIMED_OUT
        }
    }
}

/** Splash / 预组装阶段（单向推进：等待 → 组装 → 终态）。 */
enum class SplashPhase {
    /** 等待 session 与本地数据定案。 */
    WAITING,

    /** 预组装进行中（遮罩在场）。 */
    ASSEMBLING,

    /** 全学期组装完成（遮罩收场，非降级）。 */
    FINISHED,

    /** 未登录 / 本地无课表数据跳过（快速进登录门）。 */
    SKIPPED,

    /** 到上限仍未完成（遮罩收场，降级为现场组合）。 */
    TIMED_OUT,
}

/** 条 11：学期页数硬预算（字面量钉防静默放宽；条 6 学期字典落地后改为配置）。 */
internal const val TermWeeksBudget: Int = 20

/** Splash 遮罩时长上限（简报 §3.1：目标 2s、上限 2s）。 */
internal const val SplashMaxDurationMillis: Long = 2_000L

/**
 * 预组装顺序：从当前周向外扩散（按与当前周的天距升序；稳定排序保证并列取更早的周），
 * 全部落在学期窗口内——超时降级时**最有用的页先组装**（当前周邻域最常被翻到）。
 *
 * 纯函数（JVM 可断言，StartupPrepTest 消费）。
 */
internal fun assemblyOrder(
    termStartMonday: LocalDate,
    currentMonday: LocalDate,
): List<LocalDate> {
    val window = (0 until TermWeeksBudget).map { termStartMonday.plusWeeks(it.toLong()) }
    return window.sortedBy { abs(it.toEpochDay() - currentMonday.toEpochDay()) }
}
