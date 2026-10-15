package com.schedulesync.app.ui.schedule

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.data.TeachingWeek
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.Haptics
import com.schedulesync.app.design.LocalDesignTokens
import com.schedulesync.app.design.Motion
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.EditDraft
import com.schedulesync.app.ui.Overlay
import com.schedulesync.app.ui.splash.StartupPrep
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

// ===================== T-06 档 A 翻页纯函数（JVM 可断言，WeekPagerTest 消费） =====================

/**
 * 轴向决策（§3.1.8 手势冲突处理 / 约束 #4）：**水平 |dx|>|dy| 且过 2dp** 才消费水平方向，
 * 否则（dy 领先或平手）让给纵向滚动；两轴都没过阈值则继续等（迟滞）。
 */
internal enum class SwipeAxis { HORIZONTAL, VERTICAL, UNDECIDED }

internal fun axisDecision(totalDx: Float, totalDy: Float, thresholdPx: Float): SwipeAxis = when {
    abs(totalDx) > thresholdPx && abs(totalDx) > abs(totalDy) -> SwipeAxis.HORIZONTAL
    abs(totalDy) > thresholdPx -> SwipeAxis.VERTICAL     // 平手也归纵滚（水平须严格大于）
    else -> SwipeAxis.UNDECIDED
}

/**
 * 条 3（§10.2）：松手即提交的**位移补偿** = [dampedOffset] 的精确反函数——求 `raw` 使
 * `dampedOffset(raw, widthPx, …) == target`。
 *
 * 用在哪：翻周提交后，早/当/晚三页的周集合整体平移一格；要让提交当帧**屏上像素逐点不变**，
 * 显示位移必须从 `shown` 平移到 `shown + dir×页宽`。但 `raw → shown` 中间隔着 M9 阻尼
 * （拖过一整页或撞边时非线性），直接 `raw += dir×页宽` 会在提交当帧跳一下；故按目标显示值
 * 反解 raw：
 * - 自由区（|target| ≤ 页宽）→ 恒等；
 * - 越过整页 → 从页宽起补阻尼段，用 `edgeResistance` 的反函数 `x = L·y/(L−y)` 解回；
 * - 受阻方向 → 同式（`resist` 值域 [0, L)，而 `target` 恒在值域内，故必有解）。
 *
 * 纯函数（JVM 可断言，WeekPagerTest 消费）；[dampedOffset] 本体一字未动。
 */
internal fun dampedOffsetForTarget(
    target: Float,
    widthPx: Float,
    canPageEarlier: Boolean,
    canPageLater: Boolean,
): Float {
    if (target == 0f || widthPx <= 0f) return 0f
    val limit = widthPx * PageEdgeResistanceFraction
    if (limit <= 0f) return 0f
    val sign = if (target > 0f) 1f else -1f
    val magnitude = abs(target)
    val canMove = if (target > 0f) canPageEarlier else canPageLater
    val rawMagnitude = when {
        canMove && magnitude <= widthPx -> magnitude
        canMove -> {
            // target = 页宽 + resist(x) → x = L·y/(L−y)（y = target − 页宽 < L，分母恒正）
            val y = magnitude - widthPx
            widthPx + limit * y / (limit - y)
        }
        else -> {
            // 受阻方向：target = resist(raw)，y < L 恒成立；边界处夹到 L 内侧防除零
            val y = magnitude.coerceAtMost(limit * (1f - 1e-4f))
            limit * y / (limit - y)
        }
    }
    return sign * rawMagnitude
}

/** 越阈位移判据：位移 > 屏宽 25%（§3.1.8【判断】，真机可调）。 */
internal const val PageCommitWidthFraction = 0.25f

/** 越阈速度判据：松手速度 > 800dp/s（§3.1.8【判断】，真机可调）。 */
internal const val PageCommitVelocityDpPerS = 800f

/** 方向迟滞（apple-design「small movement threshold (hysteresis, ~10px)」→ 取 10dp）。 */
internal const val PageDirectionHysteresisDp = 10f

/** 轴向锁定阈值（约束 #4：水平位移 >2dp 才消费水平）。 */
internal const val AxialLockThresholdDp = 2f

/** M9 渐近阻尼的饱和上限 = 屏宽 20%（恒低于 25% 越阈线，边界拖拽不会「看起来越阈」）。 */
internal const val PageEdgeResistanceFraction = 0.2f

/** 速度取样尾窗（apple-design：松手速度取最近运动，不用整段手势平均）。 */
internal const val VelocityWindowMillis = 100L

/**
 * 松手归宿：[direction] = 本次手势要走的周偏移（-1 上一周 / +1 下一周 / 0 不切），
 * [atEdge] = 方向被周边界（第一周/最后一周）挡住 → 落点走 M9 边界归位而非普通回弹。
 */
internal data class PageRelease(val direction: Int, val atEdge: Boolean)

/**
 * 越阈判定 + 方向 + 边界谓词（§3.1.8 / 约束 #1、#2）：
 *
 * - 越阈 = 位移 > 25% 屏宽 **或** 速度 > 800dp/s；
 * - 方向：位移过 10dp 迟滞则以位移为准（内容当前偏向哪页就翻哪页，速度反向不改判），
 *   位移不足迟滞（纯甩动）取速度方向；
 * - [offsetPx] 应传**阻尼后**的有效位移：边界处阻尼上限 20% 屏宽 < 25% 阈值，
 *   撞边拖拽在位移上永远「越不了阈」，只有速度能触发判定——再由边界谓词挡下（atEdge）。
 */
internal fun pageRelease(
    offsetPx: Float,
    velocityPxPerS: Float,
    widthPx: Float,
    density: Float,
    canPageEarlier: Boolean,
    canPageLater: Boolean,
): PageRelease {
    val crossed = abs(offsetPx) > widthPx * PageCommitWidthFraction ||
        abs(velocityPxPerS) / density > PageCommitVelocityDpPerS
    if (!crossed) return PageRelease(0, atEdge = false)
    val hysteresisPx = PageDirectionHysteresisDp * density
    val driver = if (abs(offsetPx) >= hysteresisPx) offsetPx else velocityPxPerS
    if (driver == 0f) return PageRelease(0, atEdge = false)
    // 内容右移（offset>0）= 早一页露出 → 上一周(-1)；左移 = 晚一页 → 下一周(+1)
    val direction = if (driver < 0f) 1 else -1
    val allowed = if (direction < 0) canPageEarlier else canPageLater
    return PageRelease(if (allowed) direction else 0, atEdge = !allowed)
}

/**
 * M9 渐近阻尼：`f(x) = L·x/(x+L)`（L = 20% 屏宽）——单调递增、次线性（越拖越费劲）、
 * 渐近饱和不过阈，「resist progressively instead of stopping hard」而非硬停。
 * 奇函数保号：负方向同样阻尼。
 */
internal fun edgeResistance(offsetPx: Float, widthPx: Float): Float {
    val limit = widthPx * PageEdgeResistanceFraction
    if (limit <= 0f) return 0f
    val m = abs(offsetPx)
    val signed = limit * m / (m + limit)
    return if (offsetPx < 0f) -signed else signed
}

/**
 * 手指位移 → 屏幕有效位移（档 A 跟手 + 边界阻尼的唯一换算点）：
 *
 * - **自由区严格 1:1**（约束 #1：跟手阶段无动画）；
 * - 方向被周边界挡住（[canPageEarlier]/[canPageLater] 为 false）→ 首像素起渐近阻尼；
 * - 自由方向拖过一整页 → 从整页边界起渐近阻尼（拖过头也不硬停）。
 */
internal fun dampedOffset(
    rawPx: Float,
    widthPx: Float,
    canPageEarlier: Boolean,
    canPageLater: Boolean,
): Float {
    if (rawPx == 0f || widthPx <= 0f) return 0f
    val magnitude = abs(rawPx)
    val sign = if (rawPx > 0f) 1f else -1f
    val canMove = if (rawPx > 0f) canPageEarlier else canPageLater
    return when {
        !canMove -> sign * edgeResistance(magnitude, widthPx)
        magnitude <= widthPx -> rawPx
        else -> sign * (widthPx + edgeResistance(magnitude - widthPx, widthPx))
    }
}

/**
 * 释放速度取样（x 轴，px/s）：只看尾窗 [VelocityWindowMillis] 内的样本——
 * 越阈判据与 M6 spring 初速都要「松手那一刻」的速度，长手势的历史平均会失真。
 */
internal class FlingVelocity {
    private val samples = ArrayList<Pair<Long, Float>>()   // (uptimeMillis, x)

    fun add(timeMillis: Long, x: Float) {
        samples.add(timeMillis to x)
        val cutoff = timeMillis - VelocityWindowMillis
        while (samples.size > 1 && samples.first().first < cutoff) samples.removeAt(0)
    }

    fun velocityX(): Float {
        if (samples.size < 2) return 0f
        val first = samples.first()
        val last = samples.last()
        val dtMillis = last.first - first.first
        if (dtMillis <= 0L) return 0f
        return (last.second - first.second) * 1000f / dtMillis
    }
}

// ====================================================================================================

/**
 * 条 3 U4 **预组合触发点** = 提交阈值 [PageCommitWidthFraction] 的一半（12.5% 屏宽，
 * 简报 §3.1 建议口径；真机可调）。
 *
 * 取值理由（滑动帧实测基线 ~6ms，16.7ms 帧预算下松手帧只剩 ~10ms，而新邻页从零组合
 * 实测 25~61ms / 均值 ~37ms，必须挪进滑动过程）：
 * - **取一半（12.5%）**：越过它意味着本次手势已朝一个方向走出可观位移、大概率会提交
 *   （距 25% 硬阈值还剩一半行程），提前组合的命中率高、回弹白付的组合少；且 12.5% 处
 *   离松手仍有 ≥12.5% 屏宽的行程——慢滑 400ms/50% 全程约剩 100ms（~6 帧）把组合帧推离
 *   松手当帧，滑动前段吸收（该帧 = 6ms 基线 + ~37ms 组合，代价落在滑动早段而非松手/归位帧）。
 * - **更早（如刚锁轴即组合）**：方向未稳，手指常「先向一侧试探再反向」，会组合错页并反向
 *   再付一次 37ms（最坏 74ms），表条目还反复进出；阈值化让方向在位移上自证。
 * - **更晚（如 20%）**：离松手太近，快速甩动常在越过预触发点后 1~2 帧内松手，组合来不及
 *   在滑动帧完成、退化回松手当帧组合（现状）；阈值越低越早启动、命中窗口越宽。
 * - **速度越阈的甩动**（位移 < 12.5% 即提交）本方案覆盖不到：手势层速度样本在监听循环内
 *   （档 A 冻结、不可外读），该类松手仍按现状在松手当帧组合——列入报告顾虑清单。
 */
internal const val PagePrecomposeWidthFraction: Float = PageCommitWidthFraction / 2f

/**
 * 预组合闩（条 3 U4，纯状态机、JVM 可断言——PrecomposeLatchTest 消费）：
 * 把「显示位移是否越过预触发点」折成 `{提前组合的目标周 | null}`，供组合侧决定预组合槽
 * 是否在场。
 *
 * 状态机（两个实例字段，闩实例由组合侧 `remember` 持有、键变化即重建）：
 * - [armed] = 是否已观察到一次「阈值下方」（初值 false：**创建即在阈值上方不得触发**——
 *   提交补偿会把显示位移平移到阈值上方，若创建即可触发，预组合会精确落回松手当帧，
 *   正是本任务要消灭的场景；须先跌回阈值下方重新武装）；
 * - [fired] = 越过时锁定的目标周——**驻留阈值上方期间逐帧返回同一值**（值稳定 → 组合侧
 *   只在越过那帧失效一次，不逐帧重组），跌回下方即清空（允许反向/新手势重新触发）。
 *
 * 输入 = 阻尼后显示位移；被边界挡住的方向由调用点折成 null 目标（越过但不产出周）。
 */
internal class PrecomposeLatch {
    private var armed: Boolean = false
    private var fired: LocalDate? = null

    /**
     * 逐帧求值：[shown] = 阻尼后显示位移，[widthPx] = 页宽，
     * [earlierTarget]/[laterTarget] = 更早/更晚方向的远页（提交后展示周 ∓2；被边界挡住
     * 的方向传 null）。返回应提前组合的周，或 null。
     */
    internal fun evaluate(
        shown: Float,
        widthPx: Float,
        earlierTarget: LocalDate?,
        laterTarget: LocalDate?,
    ): LocalDate? {
        if (widthPx <= 0f) return null
        if (kotlin.math.abs(shown) < widthPx * PagePrecomposeWidthFraction) {
            armed = true
            fired = null
            return null
        }
        if (!armed) return fired
        armed = false
        fired = if (shown > 0f) earlierTarget else laterTarget
        return fired
    }
}

/**
 * 课表页实现（Task 9；T-06 档 A 整页跟手翻页收口）：数据由 Task 11 宿主注入，本页纯展示 + 手势。
 *
 * 注记收敛：① Overlay.CourseDetail/EditCourse FQN；② 顶栏周数按展示周
 * `TeachingWeek.weekNumberOn(displayMonday, termStartMonday)` 计算（签名加
 * termStartMonday）；⑥ **T-06 落地**：横滑从「单层 offset 平移」升级为档 A——
 * 早/当/晚**三张完整 WeekGrid 同帧在场**、随手指 1:1 平移（有效位移经 [dampedOffset]），
 * 松手按「25% 屏宽或 800dp/s」判定（[pageRelease]），越阈 **当帧翻周**——周数据与顶栏
 * 「第 x 周」标签在松手判定瞬间一并提交（位移经 [dampedOffsetForTarget] 补偿，屏上像素
 * 逐点等价），随后 `Motion.PageSettle`（M6）带释放初速归位到 0 + `haptic(LIGHT)`；
 * 未越阈同参回弹，撞周边界走 `Motion.PageEdgeSettle`（M9）。归位期间组合树已稳定
 * （三页重组只发生在松手当帧）→ 动画结束零重组、翻周完成不阻塞下一次滑动（条 3）。
 *
 * 手势分层（§3.1.8 / T-04 预留的三层收口）：
 * ① 外层 = 本 pointerInput。down **无条件认领**（不要求未消费）：格子的 detectTapGestures
 *    会在 Main 先消费 down（foundation 字节码 processTapGesture 已核），requireUnconsumed
 *    会误杀格子上起手的横滑；登录门/详情 Sheet 是兄弟覆盖层——被盖住的点根本不进本层命中
 *    路径，门控不依赖消费状态。**判定与消费走 Initial pass**，先于子层（LazyColumn 纵滚、
 *    格内 tap/长按拖拽）拿到事件 =「父层先取横轴」的仲裁顺序（tap 的 waitForUpOrCancellation
 *    与长按的 awaitLongPressOrCancellation 都检查 isConsumed → 本层消费即取消子层认领）；
 * ② 中层 = 三层页 Box + 逐页 offset 跟手平移（Box 子项共享父约束、页宽恒为整屏，Row 的
 *    主轴空间分配会把第 2/3 页算塌）；③ 内层 = WeekGrid 的 LazyColumn 纵滚。
 * 三手势仲裁：轴向锁定见 [axisDecision]（纵滚靠它让位——纯 nestedScroll 驱动不了横滑：
 * 纵滑时子层不进 drag、pre-scroll 永不派发，故横轴判定必须在指针层完成）；
 * 长按拖拽先于横滑认领时（子层 `onDragStart` 回调置位 [longPressDragging]）本层立即退出不抢占。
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
    /** 条 11 U6：预组装协调状态（null = 不接线，保持 U5 现状——既有测试零影响）。 */
    preassemble: StartupPrep? = null,
) {
    var weekOffset by remember { mutableIntStateOf(0) }
    val view = LocalView.current
    val haptics = remember { Haptics(view) }
    // 收敛：列必须从周一开始（简报 today.plusWeeks 未归一到周一 → today 非周一时代价为列错位）
    val displayMonday = TeachingWeek.mondayOf(today).plusWeeks(weekOffset.toLong())
    // 注记②：顶栏周数基于展示周（周一日期算出的周次）而非 teachingWeek+offset 心算
    val weekNumber = TeachingWeek.weekNumberOn(displayMonday, termStartMonday)

    // 档 A 边界谓词（§3.1.8「已在第一周/最后一周」）：
    // 前界 = 学期起始周一（TeachingWeek 定义其为教学第 1 周）——更早无学期页，撞界走 M9 阻尼；
    // （开学前若恰为当前页仍正常展示，只是不能再往更早翻。）
    val canPageEarlier = displayMonday.isAfter(termStartMonday)
    // 后界【判断】：数据无学期末（termEnd）定义 → 恒可向更晚翻、晚一页恒在场；
    // 将来引入 termEnd 只需改本行谓词，阻尼/判定链路单点收口。
    val canPageLater = true

    // 条 3（§10.2 用户要求）：提前预存当前周 ±2 周的课表到缓存（WeekCourseCache：
    // 硬上限 5 条 + LRU + courses 引用失效），翻周取数直接命中；O(5×filter) 微秒级。
    LaunchedEffect(courses, displayMonday, termStartMonday) {
        WeekCourseCache.warm(courses, weekNumber)
    }

    // 翻页手势状态（档 A）：rawPx = 1:1 累计位移（动画期为归位轨迹），显示值经 dampedOffset 换算
    var rawPx by remember { mutableFloatStateOf(0f) }
    // 三手势仲裁旗标：子层长按拖拽认领（onDragStart 回调置位），横滑层见即退出
    var longPressDragging by remember { mutableStateOf(false) }
    // 条 3 主修（增量重组的前提）：认领回调固定实例——内层 lambda 捕获的是状态委托本身，
    // 可无键 remember。翻周时三槽内容重发若每次新建该 lambda，复用页 WeekPage 参数必不相等、
    // 主体被迫整段重跑；实例固定后参数全等 → 复用页主体整段跳过（FlipTrace 钉住）。
    val stableLongPressClaim: () -> Unit = remember { { longPressDragging = true } }

    // ---- 条 3 根因修复：周页内容按周保存（movableContent 可移动内容表）----
    // 实测取证（FlipTrace + key 跨位探针）：本运行时 `key(周一)` 跨位匹配**不保留节点状态**，
    // 翻周时三槽节点全量销毁重建 = 卡顿根因。改为「周 → 可移动内容」表：
    // - 翻周时两页承载周的内容（节点 + 页内滚动状态 + LazyColumn 位置）整棵搬到新槽位，
    //   周参数未变 → WeekPage/WeekGrid 主体全等跳过 → 画面只剩布局平移（不重建渲染树）；
    // - 新邻页从零组合（每翻周恰一次）；离场周不再立即丢弃，改由 WeekPageContentCache
    //   （access-order LRU，容量 10）保留最近访问的工厂对象，必保留窗口（三槽/活跃预组合
    //   目标/已组装周）永不被淘汰 → 表恒有界（≤ TermWeeksBudget + 4 = 24），无界增长不可能；
    // - 参数一律经 rememberUpdatedState 读最新值：courses 变更（新增/编辑/删除/同步覆盖）
    //   会触发内容重组重过滤，绝不返回陈旧课表（正确性红线，测试钉住）。
    val latestCourses by rememberUpdatedState(courses)
    val latestToday by rememberUpdatedState(today)
    val latestClock by rememberUpdatedState(clock)
    val latestTermStart by rememberUpdatedState(termStartMonday)
    val latestState by rememberUpdatedState(state)
    val latestHaptics by rememberUpdatedState(haptics)
    // D6 候选（用户批准的 LRU 主变量）：周页工厂保留/淘汰表——access-order LRU，容量 10；
    // 命中复用原工厂对象（不每次调用重建），必保留窗口由翻页容器作用域同源同帧 protect
    // （见 BoxWithConstraints 内 U4 段）——本表因此恒有界，且 10 与预算上界 24 不叠加。
    val weekCache = remember { WeekPageContentCache() }
    fun pageContent(week: LocalDate): @Composable () -> Unit = weekCache.getOrCreate(week) {
        movableContentOf {
            WeekPage(
                monday = week,
                termStartMonday = latestTermStart,
                courses = latestCourses,
                today = latestToday,
                clock = latestClock,
                state = latestState,
                haptics = latestHaptics,
                onLongPressClaim = stableLongPressClaim,
            )
        }
    }
    // 条 11 U6：停靠容器的内容工厂——实例固定（remember 一次）：停靠页以同一工厂调用，
    // WeekPage 参数全等即整段跳过（与 stableLongPressClaim 同一稳定实例思路）。
    val dockPageContent: (LocalDate) -> @Composable () -> Unit =
        remember { { week: LocalDate -> pageContent(week) } }
    val scope = rememberCoroutineScope()
    var settleJob by remember { mutableStateOf<Job?>(null) }

    // 顶栏副文案 token 化（T-14 §3.11 次级文字行）：原 onSurface@0.55 → textSecondary 实测档位
    val tokens = LocalDesignTokens.current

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
                    color = tokens.textSecondary,
                )
            }
            Text(
                if (weekNumber >= 1) "第 $weekNumber 周" else "开学前",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        // ---- §3.10 空课表引导（A-15）：空课表不只顶栏「暂无课程」——引导行 + 网格照常渲染 ----
        // 位置【判断】：字面是「列头下方」，而列头在 WeekGrid 内部（本任务不碰 WeekGrid、
        // 77 空格子结构不动）→ 就近置于顶栏与网格之间；文案单源 [EmptyGuideText]（§3.10 逐字）。
        if (courses.isEmpty()) {
            EmptyScheduleGuide(
                onNewCourse = {
                    // 按钮是真行动引导：开建课页（默认今日、第 1-2 节——与空格 tap「2 节默认」同口径）
                    state.open(
                        Overlay.EditCourse(EditDraft(null, today.dayOfWeek.value, 1, 2)),
                    )
                },
            )
        }

        // ---- 档 A 翻页容器（§3.1.8 落点：Box(weight 1f) + 三层页随手指 1:1） ----
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            // BoxWithConstraintsScope 不是 Density，密度取 Local（WeekGrid 同法）
            val pageDensity = LocalDensity.current
            val pageWidthDp = maxWidth          // 页宽（Dp）→ 换算 px 供手势/偏移用
            val pageWidthPx = with(pageDensity) { pageWidthDp.toPx() }
            val earlierMonday = displayMonday.minusWeeks(1)
            val laterMonday = displayMonday.plusWeeks(1)

            // ---- 条 3 U4（简报 §3.1）：滑动中预组合——越过预触发点即提前组合即将翻入的远页 ----
            // 判定读「阻尼后显示位移」（与 pageRelease 同一换算口径），经 derivedStateOf 折成
            // {目标周|null}：rawPx 逐帧变化但目标值稳定 → 只有越过/回落两次跨越才使本作用域失效
            // （滑动中的常规帧零重组，offset 仍只走布局）；闩随 displayMonday/页宽/边界谓词变化
            // 重建（翻周提交当帧新闩 armed=false → 创建即在阈值上方不触发 → 预组合不落回松手帧）。
            val precomposeWeek by remember(displayMonday, canPageEarlier, pageWidthPx) {
                val latch = PrecomposeLatch()
                derivedStateOf {
                    val shown = dampedOffset(rawPx, pageWidthPx, canPageEarlier, canPageLater)
                    latch.evaluate(
                        shown,
                        pageWidthPx,
                        // 内容右移 = 更早一页露出 → 提交后展示周−1 → 远页 = 展示周−2；边界挡下折 null
                        if (canPageEarlier) earlierMonday.minusWeeks(1) else null,
                        // 内容左移 = 更晚一页露出 → 提交后展示周+1 → 远页 = 展示周+2
                        if (canPageLater) laterMonday.plusWeeks(1) else null,
                    )
                }
            }
            // 必保留窗口（D6 候选）：三槽 + 活跃预组合目标（回弹/提交后目标归 null）+ 条 11
            // 预组装的停靠周（≤ TermWeeksBudget，条 6 学期字典落地后改配置）→ 上限 24。
            // 不再整表裁剪：其余条目走容量 10 的 access-order LRU；必保留 >10 时有效上限 =
            // 必保留数（只留必保留项）——不为了凑 10 删掉已组装周，10 也不叠加到 24 上。
            weekCache.protect(
                buildSet {
                    add(earlierMonday)
                    add(displayMonday)
                    add(laterMonday)
                    precomposeWeek?.let { add(it) }
                    preassemble?.assembled?.forEach { add(it) }
                },
            )
            // ---- 条 11 U6：全学期预组装停靠容器（§3.2 选型论证与探针数据见任务报告）----
            PreassembleDock(
                prep = preassemble,
                termStartMonday = latestTermStart,
                currentMonday = displayMonday,
                excludedWeeks =
                    setOfNotNull(earlierMonday, displayMonday, laterMonday, precomposeWeek),
                pageContent = dockPageContent,
            )

            Box(
                Modifier
                    .fillMaxSize()
                    // today/termStartMonday 进 key：这两者决定边界谓词，变化时重建手势闭包；
                    // weekOffset 不进 key（读取走状态委托，release 时取的都是现值），
                    // 避免每次翻周打断正在监听的手势。
                    .pointerInput(today, termStartMonday) {
                        // 轴向锁定阈值按当前 density 换算（pointerInput scope 是 Density）
                        val thresholdPx = with(density) { AxialLockThresholdDp.dp.toPx() }
                        // 松手落点：越阈→当帧翻周 + M6 带初速归位；边界→M9 归位；否则→M6 回弹
                        fun release(velocityPxPerS: Float) {
                            val widthPx = size.width.toFloat()
                            val mondayNow =
                                TeachingWeek.mondayOf(today).plusWeeks(weekOffset.toLong())
                            val canEarlier = mondayNow.isAfter(termStartMonday)
                            val canLater = true   // 与组合层谓词同源（数据无学期末）
                            val shown = dampedOffset(rawPx, widthPx, canEarlier, canLater)
                            val rel = pageRelease(
                                shown, velocityPxPerS, widthPx, density, canEarlier, canLater,
                            )
                            val from = rawPx
                            settleJob?.cancel()
                            settleJob = when {
                                rel.direction != 0 -> {
                                    // 切周成功 LIGHT（既有震动点保持，约束 #3：不新增震动点）
                                    haptics.fire(HapticLevel.LIGHT)
                                    val dir = rel.direction
                                    // 条 3（§10.2 翻周不卡）：**周数据与「第 x 周」标签在松手判定
                                    // 当帧提交**，不再等归位动画跑完——提交前按 `shown + dir×页宽`
                                    // 反解补偿 rawPx（早/当/晚三页的周集合整体平移一格，屏上像素
                                    // 逐点等价，见 dampedOffsetForTarget），再起 M6 归位到 0。
                                    // 结果：三页重组落在松手当帧，归位动画期间组合树已稳定 →
                                    // 动画结束零重组（标签即时 + 翻周完成不阻塞下一次滑动）；
                                    // 手势监听循环全程无锁，随时可被新手势接管。
                                    val target = shown + dir * widthPx
                                    val mondayNext = mondayNow.plusWeeks(dir.toLong())
                                    weekOffset += dir
                                    // 条 3 翻周打点：与提交同一轮记时间戳（FlipTrace，O(1) 可关闭）
                                    FlipTrace.onCommit(dir, mondayNext)
                                    rawPx = dampedOffsetForTarget(
                                        target,
                                        widthPx,
                                        mondayNext.isAfter(termStartMonday),   // 与组合层谓词同式
                                        canLater,
                                    )
                                    val settled = rawPx
                                    scope.launch {
                                        animate(
                                            settled, 0f, velocityPxPerS, Motion.PageSettle,
                                        ) { v, _ -> rawPx = v }
                                    }
                                }
                                rel.atEdge -> scope.launch {
                                    // M9 边界归位：临界阻尼、不带初速（带初速会越过中线冲进可翻区）
                                    animate(from, 0f, 0f, Motion.PageEdgeSettle) { v, _ -> rawPx = v }
                                }
                                else -> scope.launch {
                                    // M6 未越阈回弹：同参、带释放初速（同一段物理运动的延续）
                                    animate(from, 0f, velocityPxPerS, Motion.PageSettle) { v, _ -> rawPx = v }
                                }
                            }
                        }

                        awaitEachGesture {
                            var down: PointerInputChange? = null
                            while (down == null) {
                                val ei = awaitPointerEvent(PointerEventPass.Initial)
                                val di = ei.changes.firstOrNull { it.pressed && !it.previousPressed }
                                if (di != null) {
                                    // 消费与否都认领：格子 tap 会在 Main 先消费 down（foundation 字节码
                                    // processTapGesture 确认），登录门/详情 Sheet 是兄弟覆盖层——被盖住的
                                    // 点根本不在本层命中路径，requireUnconsumed 只会误杀格子上起手的横滑。
                                    val em = awaitPointerEvent(PointerEventPass.Main)
                                    val dm = em.changes.firstOrNull { it.id == di.id }
                                    if (dm != null) down = dm
                                }
                            }
                            val downEvent = down
                            longPressDragging = false
                            val velocity = FlingVelocity()
                            velocity.add(downEvent.uptimeMillis, downEvent.position.x)
                            var totalDx = 0f
                            var totalDy = 0f
                            var locked = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == downEvent.id }
                                if (change == null) {
                                    if (locked) release(0f)   // 指针流中断→归位
                                    break
                                }
                                if (!change.pressed) {
                                    if (locked) {
                                        // R2/F1①：抬手事件已被宿主收回（非当前页在 Initial 全量消费；
                                        // Initial 为根→叶序、祖先先写入，标记可靠）→ 不走 release()
                                        // （位移已越 25% 时仍会提交）：取消归位动画、按 M6 同参回弹把
                                        // rawPx 归 0、退出循环；不 COMMIT、不震动。
                                        if (change.isConsumed) {
                                            settleJob?.cancel()
                                            val from = rawPx
                                            settleJob = scope.launch {
                                                animate(
                                                    from, 0f, velocity.velocityX(), Motion.PageSettle,
                                                ) { v, _ -> rawPx = v }
                                            }
                                            break
                                        }
                                        velocity.add(change.uptimeMillis, change.position.x)
                                        release(velocity.velocityX())
                                    }
                                    break
                                }
                                // 位移增量手算（本层在 Initial、消费前读取，不走 positionChange 的消费语义）
                                val dx = change.position.x - change.previousPosition.x
                                val dy = change.position.y - change.previousPosition.y
                                if (!locked) {
                                    // 长按拖拽已先认领（子层 onDragStart 置位）→ 本手势退出，不抢占
                                    if (longPressDragging) break
                                    totalDx += dx
                                    totalDy += dy
                                    when (axisDecision(totalDx, totalDy, thresholdPx)) {
                                        SwipeAxis.HORIZONTAL -> {
                                            // R2/F1②：先检测宿主消费，再决定是否锁定——被收回的流不锁定、
                                            // 不推进 rawPx（当前页检测点恒 false，正常横滑不受影响），走与
                                            // M-1 同款无提交归位：取消归位动画、按 M6 同参回弹归 0、退出
                                            // 循环；不 COMMIT、不震动。
                                            if (change.isConsumed) {
                                                settleJob?.cancel()
                                                val from = rawPx
                                                settleJob = scope.launch {
                                                    animate(
                                                        from, 0f, velocity.velocityX(), Motion.PageSettle,
                                                    ) { v, _ -> rawPx = v }
                                                }
                                                break
                                            }
                                            locked = true
                                            settleJob?.cancel()          // 接手进行中的归位动画
                                            rawPx = rawPx + totalDx      // 1:1 对齐手指（从当前值续起）
                                            velocity.add(change.uptimeMillis, change.position.x)
                                            change.consume()             // Initial 消费 → 子层纵滚/tap 见即取消
                                        }
                                        SwipeAxis.VERTICAL -> break     // 轴向锁定：让给纵滚，本层不再介入
                                        SwipeAxis.UNDECIDED -> Unit      // 迟滞中：不动声色继续等
                                    }
                                } else {
                                    // M-1：宿主收回该流——非当前页在 Initial 被宿主层全量消费（Initial 为根→叶序，
                                    // 祖先先于本层写入标记，标记可靠）。不按手算位移续动：取消归位动画、按 M6 同参
                                    // 回弹把 rawPx 归 0、退出循环；不走 release()（已过 25% 时会提交），不 COMMIT、
                                    // 不震动。当前页与未被消费的正常流程不受影响。
                                    if (change.isConsumed) {
                                        settleJob?.cancel()
                                        val from = rawPx
                                        settleJob = scope.launch {
                                            animate(
                                                from, 0f, velocity.velocityX(), Motion.PageSettle,
                                            ) { v, _ -> rawPx = v }
                                        }
                                        break
                                    }
                                    velocity.add(change.uptimeMillis, change.position.x)
                                    rawPx = rawPx + dx
                                    change.consume()
                                }
                            }
                        }
                    },
            ) {
                // 中层：三层页各吃满约束（Box 子项共享父约束，页宽恒为整屏；Row 的主轴空间
                // 分配会把第 2/3 页算塌——已实测，故用 Box + 逐页显式 offset）。
                // 每页与当页恒差整一屏：无重叠无缝隙。shown 在各页 offset lambda 内算
                // → 只走布局，不触发子层重组。
                Box(Modifier.fillMaxSize()) {
                    // 三槽结构不动（逐页 offset 只走布局）；槽内改为调用「按周保存的可移动内容」：
                    // 翻周时承载周内容整棵平移到新槽（页内滚动状态跟周走），新邻页从零组合。
                    if (canPageEarlier) {
                        Box(
                            Modifier.fillMaxSize().offset {
                                val shown = dampedOffset(rawPx, pageWidthPx, canPageEarlier, canPageLater)
                                IntOffset((shown - pageWidthPx).roundToInt(), 0)
                            },
                        ) {
                            SlotPage { pageContent(earlierMonday).invoke() }
                        }
                    }
                    Box(
                        Modifier.fillMaxSize().offset {
                            val shown = dampedOffset(rawPx, pageWidthPx, canPageEarlier, canPageLater)
                            IntOffset(shown.roundToInt(), 0)
                        },
                    ) {
                        SlotPage { pageContent(displayMonday).invoke() }
                    }
                    if (canPageLater) {
                        Box(
                            Modifier.fillMaxSize().offset {
                                val shown = dampedOffset(rawPx, pageWidthPx, canPageEarlier, canPageLater)
                                IntOffset((shown + pageWidthPx).roundToInt(), 0)
                            },
                        ) {
                            SlotPage { pageContent(laterMonday).invoke() }
                        }
                    }
                    // ---- 条 3 U4 预组合槽：滑动中越过预触发点的远页先在此组合（视口外 2 页、
                    // clipToBounds 不可见）；松手提交当帧周集合平移一格，本槽内容经 movableContent
                    // 整棵平移进标准槽位（同帧另一侧槽恰在调用同一内容实例，不重建节点/主体）；
                    // 回弹跌回阈值下方 → 目标归 null → 本槽撤销，条目由 retainAll 裁掉。
                    val precomposeTarget = precomposeWeek
                    if (precomposeTarget != null) {
                        Box(
                            Modifier.fillMaxSize().offset {
                                val shown = dampedOffset(rawPx, pageWidthPx, canPageEarlier, canPageLater)
                                val twoPages = 2f * pageWidthPx
                                val shift = if (precomposeTarget.isAfter(displayMonday)) {
                                    twoPages
                                } else {
                                    -twoPages
                                }
                                IntOffset((shown + shift).roundToInt(), 0)
                            },
                        ) {
                            SlotPage { pageContent(precomposeTarget).invoke() }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 槽侧周页测量计数（评审 I-3.3；FlipTrace/DockTrace 同款 O(1) 计数点，volatile 只读快照、
 * 主线程单写）——「提交帧布局成本不高于 U5」的**槽侧端到端对账面**：
 *
 * - [measureCalls]：三槽 / 预组合槽的承载探针 [SlotPage] 被测量的次数；每次探针测量至多
 *   伴随一次子测量（同约束的干净页由 Compose 约束缓存跳过）→ 该计数是槽侧页测量的上界口径；
 * - **提交帧 = 恰三槽各一次**（进入周首次入槽 + 两个迁移周，= U5 现状的提交帧布局成本）；
 * - 滑动期 `offset {}` 只走 placement、不触发测量 → 常规滑动帧计数不动。
 */
internal object SlotTrace {
    @Volatile var measureCalls: Long = 0
        private set

    fun onMeasure() {
        measureCalls += 1
    }

    /** 测试隔离。 */
    fun reset() {
        measureCalls = 0
    }
}

/**
 * 槽侧承载探针（评审 I-3.3 的测量计数点）：在三槽/预组合槽与其周页之间插一层**透传**
 * [Layout]（约束、尺寸、放置逐项透传 → 三槽结构与手势层零动），测量策略被调用即 +1。
 * 组合面不动：周页 movableContent 照常在探针下组合/迁移。
 */
@Composable
private fun SlotPage(content: @Composable () -> Unit) {
    Layout(
        content = content,
        measurePolicy = MeasurePolicy { measurables, constraints ->
            SlotTrace.onMeasure()
            val placeable = measurables.firstOrNull()?.measure(constraints)
            layout(placeable?.width ?: 0, placeable?.height ?: 0) {
                placeable?.place(0, 0)
            }
        },
    )
}

/**
 * 一页周网格（档 A 的一页）：本页课按展示周过滤，手势回调与旧单页实现逐条等价
 * （tap 建课/tap 详情/长按拖拽落定，haptic SUCCESS/MEDIUM 原样，约束 #3）。
 * [onLongPressClaim] = 子层长按拖拽起手时通知手势层（三手势仲裁用，不做其它事）。
 * 本组合以 movableContent 按周保存（见 SchedulePageImpl 周页内容表）：翻周整棵平移、
 * 参数全等即整段跳过，只有新邻页从零组合。
 */
@Composable
private fun WeekPage(
    monday: LocalDate,
    termStartMonday: LocalDate,
    courses: List<CourseEntity>,
    today: LocalDate,
    clock: Clock,
    state: AppState,
    haptics: Haptics,
    onLongPressClaim: () -> Unit,
) {
    val weekNumber = TeachingWeek.weekNumberOn(monday, termStartMonday)
    // 条 3 打点：节点组合一次（remember 无键）+ 主体每次执行各一条（SideEffect）
    remember { FlipTrace.onPageInstance(monday) }
    SideEffect { FlipTrace.onPageBody(monday) }
    val visible = remember(courses, monday) { WeekCourseCache.visible(courses, weekNumber) }
    WeekGrid(
        courses = visible,
        today = today,
        displayMonday = monday,
        clock = clock,
        onTapCourse = { state.open(Overlay.CourseDetail(it)) },
        onTapEmpty = { day, ps ->
            state.open(
                Overlay.EditCourse(EditDraft(null, day, ps, minOf(ps + 1, Periods.MAX_PERIOD))),
            )
        },
        onDragCommit = { day, ps, pe ->
            haptics.fire(HapticLevel.SUCCESS)
            state.open(Overlay.EditCourse(EditDraft(null, day, ps, pe)))
        },
        onDragStart = {
            onLongPressClaim()
            haptics.fire(HapticLevel.MEDIUM)
        },
    )
}

/**
 * §3.10 空课表引导文案——**逐字出自方案字面，唯一来源**（约束 1：不发明第二文案源；
 * 组合处只经 [EmptyScheduleGuide] 消费本对象，页面内不散落同字面）。
 */
internal object EmptyGuideText {
    /** `headlineSmall` 主句 */
    const val TITLE = "还没有课程"
    /** `bodyMedium` 说明——把既有两条建课路径说出来（空格 tap / 长按拖拽，WeekGrid 既有） */
    const val BODY = "点空格子新建，或长按拖出时长"
    /** themeA 行动按钮 */
    const val ACTION = "新建课程"
}

/** 空课表引导行的断言 tag（§3.10；ScheduleEmptyGuideTest 消费）。 */
internal const val EmptyGuideTag = "empty_schedule_guide"

/**
 * §3.10 空课表引导行（A-15 修法）：`headlineSmall`「还没有课程」+ `bodyMedium` 说明 +
 * themeA（`primary` 默认配色）「新建课程」按钮——「An empty screen is an invitation to act」。
 * 网格本身照常渲染（用户要看到课表长什么样），本行只把既有路径说出来。
 */
@Composable
internal fun EmptyScheduleGuide(onNewCourse: () -> Unit) {
    val tokens = LocalDesignTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .testTag(EmptyGuideTag)
            .padding(
                horizontal = SchedulesyncDefaults.Space.M,
                vertical = SchedulesyncDefaults.Space.S,
            ),
    ) {
        Text(
            EmptyGuideText.TITLE,
            style = MaterialTheme.typography.headlineSmall,
            color = tokens.textPrimary,
        )
        Text(
            EmptyGuideText.BODY,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textSecondary,
            modifier = Modifier.padding(top = SchedulesyncDefaults.Space.Xs),
        )
        Button(
            onClick = onNewCourse,
            shape = RoundedCornerShape(SchedulesyncDefaults.Radius.Md),
            modifier = Modifier.padding(top = SchedulesyncDefaults.Space.S),
        ) {
            Text(EmptyGuideText.ACTION, style = MaterialTheme.typography.labelLarge)
        }
    }
}
