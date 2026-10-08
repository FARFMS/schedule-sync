package com.schedulesync.app.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.LocalDesignTokens
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.design.asTextOn
import com.schedulesync.app.design.contrastRatio
import kotlinx.coroutines.delay
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

private val DayLabels = listOf("一", "二", "三", "四", "五", "六", "日")

/** §3.1.2 时间列固定宽 48dp（上行节次 + 下行起止时间，A-10）。 */
internal val TimeColumnWidth = 48.dp

/**
 * §3.1.1 行高下限 52dp（简报口径：11sp×2 行课名+教室 + 上下内距，兼 48dp 最小触控）。
 * 时间列三行内容高恰也等于 52sp → FontScale>1 时由 [gridMinCellHeight] 按内容高抬高
 * （评审 Important #2），本常量本身是与 fontScale 无关的绝对下限。
 */
internal val GridCellMinHeight = 52.dp

/**
 * §3.1.4 时间列三行内容的总行高（sp，fontScale=1）：节号 labelLarge 行高 20sp +
 * 起/止两行 labelSmall 行高 16sp×2 = 52sp，与 `ScheduleSyncTypography` 逐行一致
 * （WeekGridStructureTest 有字阶钉）。口径按 **A-10 / 目标图「节次 + 两行时间」**：
 * 简报 §3.1.4 把 `08:00 / 08:45` 写成一行是行文简写，实现与验收以两行为准。
 */
internal val TimeColumnContentSp = 20f + 16f + 16f

/** 时间列三行内容高（fontScale 放大后）：sp→dp 数值上 = sp × fontScale。 */
internal fun timeColumnContentHeight(fontScale: Float): Dp = Dp(TimeColumnContentSp * fontScale)

/**
 * 行高下限 = `max(52dp 绝对下限, 时间列三行内容高)`（评审裁定，Important #2）：
 * 保 A-10 三行格式不减行，只让下限随 fontScale 自适应——`gridHeights` 均分主结构不动。
 */
internal fun gridMinCellHeight(fontScale: Float): Dp =
    maxOf(GridCellMinHeight, timeColumnContentHeight(fontScale))

/** §3.1.1 行间 gap 4dp。 */
internal val GridRowGap = 4.dp

/**
 * §3.1.1 休整通栏高 32dp（恒比课程格矮——下限 [GridCellMinHeight]=52dp 保证恒成立）。
 * T-04 入行模型与均分公式，T-05 渲染消费（[BreakRow]）；简报 0.55×cellH【判断】在
 * 52dp 下限处约合 0.6、真机可微调，取值由本常量单点收口。
 */
internal val GridBreakHeight = 32.dp

/** 断言定位用 tag（WeekGridTest 消费）。 */
internal const val WeekHeaderTag = "week_header"
internal const val GridCellTag = "grid_cell"

/** 今日列头注释块的 tag：**只挂列头**（列身高亮已按需求条 2 取消，故全页仅此一处）。 */
internal const val TodayColumnTag = "today_column"

/** 今日列头日期下短横线的 tag（需求条 2 / §10.2）。 */
internal const val TodayUnderlineTag = "today_underline"

/**
 * 今日列头短横线粗细：**2dp**（简报口径「约 2-4dp 宽」取下限，目标图上是细横线）；
 * 长度与「M/d」文字同宽（列头组取 `IntrinsicSize.Min`，见 [WeekHeader]）。
 */
internal val TodayUnderlineThickness = 2.dp

internal const val NowLineTag = "now_line"

/** 休整通栏 chip 的 tag（WeekGridTest 消费：恒显 / 整行不拆列 / 高度 / 位置断言）。 */
internal const val BreakRowTag = "break_row"

/**
 * 网格行模型（T-04 结构预留 / O1，T-05 收口）：节次行 + 休整通栏行。
 *
 * - [Period]：1..11 节（O1 保 11 节，不裁目标图 10 节）；
 * - [Break]：休整通栏（§3.1.5 整行一通到底、不拆 7 列）——**T-05 已渲染**（[BreakRow]），
 *   行序、均分公式（[gridHeights] 按 breakCount 扣高）与 `items` 分支同轮接线，无 ~64dp 空白陷阱。
 */
internal sealed interface GridRow {
    /** 一节次一行：时间列 + 7 天格。 */
    data class Period(val n: Int) : GridRow

    /** 休整通栏行：插在 [afterPeriod] 之后（午休=4 后、晚休=8 后）。 */
    data class Break(val afterPeriod: Int, val label: String) : GridRow
}

/**
 * §3.1.5 休整通栏锚点（T-05）：第 4 节后「午休」、第 8 节后「晚休」。
 *
 * 锚的是 `Periods.kt` 真实空档——第 4 节 11:40 收 → 第 5 节 14:00 起、
 * 第 8 节 17:40 收 → 第 9 节 19:00 起（数据零改动，O1 保 11 节）；
 * 用意即「上/下午/晚上三段被分隔开」（A-04 / hig layout.md › Visual hierarchy）。
 */
internal val GridBreakAnchors: Map<Int, String> = mapOf(4 to "午休", 8 to "晚休")

/**
 * 行序构造：1..periods 逐节，锚点命中则在其后插通栏行。
 *
 * 默认入参不带锚点（纯函数无副作用）；生产接线在 [WeekGrid] ——
 * `gridRows(breakAfter = GridBreakAnchors)`，与 `courses` 无关 → 空课表恒显（§3.10）。
 */
internal fun gridRows(
    periods: Int = Periods.MAX_PERIOD,
    breakAfter: Map<Int, String> = emptyMap(),
): List<GridRow> = (1..periods).flatMap { n ->
    buildList {
        add(GridRow.Period(n))
        breakAfter[n]?.let { add(GridRow.Break(n, it)) }
    }
}

/** [gridHeights] 的结果：cell = 节格行高，total = 内容总高（含行间 gap）。 */
internal data class GridHeights(val cell: Dp, val total: Dp)

/**
 * §3.1.1 行高均分（纯函数，A-03/T4 的核心修法）：
 *
 * ```
 * cell  = ((H − breakCount×breakH − gaps×gap) / periods).coerceAtLeast(52dp)
 * total = periods×cell + breakCount×breakH + gaps×gap
 * ```
 *
 * - **H = 扣除 insets/顶栏/列头之后的实际可用高**（列头实测高由调用方扣掉，T-02 已落根 insets）；
 * - **gaps = 行数（N 段）**：每行自带一段**行内尾随 gap**（`items` 里行高 = cell + gap，
 *   条带因此盖过 gap，见 [WeekGrid] 行结构），列头与首行**紧贴**无间隔——今日条带才可能
 *   从列头一路连续到第 11 行（评审 Important #1；简报 `12×gap` 是「11 节+2 通栏、列头在 H 之外」
 *   的口径，本实现把列头放进滚动容器按实测扣除，故 11 行 = 11 段，总高仍 = H 精确成立）；
 * - 均分值被行高下限（[gridMinCellHeight]，≥52dp 且随 fontScale 抬高）抬起后 total 可能 > H →
 *   内容超框，`LazyColumn` 纵滚接管（**不是**把格子压小、也不是留白）——极矮屏走这条路径。
 */
internal fun gridHeights(
    available: Dp,
    periods: Int,
    breakCount: Int,
    breakHeight: Dp,
    gap: Dp,
    minHeight: Dp,
): GridHeights {
    val p = periods.coerceAtLeast(1)
    val rows = (p + breakCount).coerceAtLeast(1)
    val gaps = rows.toFloat()
    val cell =
        ((available - breakHeight * breakCount.toFloat() - gap * gaps) / p.toFloat())
            .coerceAtLeast(minHeight)
    return GridHeights(
        cell = cell,
        total = cell * p + breakHeight * breakCount.toFloat() + gap * gaps,
    )
}

/**
 * A-07 课块文字色：按底色亮度在黑/白之间择优（对比度高者）。
 *
 * 8 色课块底表是硬约束（colorIndex 0-7 零改动），白字在它上面 8/8 低于 4.5:1、
 * 黑字 8/8 达标 → 消费点只换文字色策略，底表与相邻异色逻辑一行不动。
 */
internal fun courseBlockTextColor(bg: Color): Color =
    if (contrastRatio(Color.Black, bg) >= contrastRatio(Color.White, bg)) Color.Black
    else Color.White

/**
 * U8 语义迁移：课块文字改 [CourseBlockCanvas] 直绘后不再产生文本语义节点，
 * 课程信息改由格子 `Box` 的合并语义给出（课程名 + 地点；无地点只给课程名）。
 *
 * 语义预算钉（`WeekGridSemanticsBudgetTest`）走 unmerged 树计数：格子仍是原来那个
 * `testTag` 节点，节点数不增；文本节点随 Canvas 落地减少（预算为上限，口径与强度不变）。
 */
internal fun courseCellDescription(name: String, location: String?): String =
    if (location.isNullOrEmpty()) name else "$name，$location"

/** 空格语义描述（与课程格同一层给法，交互提示保持 spec 5.3 的口径）。 */
internal const val EmptyCellDescription = "空格，点击添加课程"

/**
 * 周视图网格（T-04 结构重构，方案 §3.1）：
 *
 * - **列头 sticky（O3）**：上行「周X」`labelLarge` + 下行「M/d」`labelSmall`；
 *   今日 = **仅列头注释**（需求条 2 / §10.2）：`primary` 文字 + Semibold + 日期下短横线，
 *   列头底与普通列同为 `bgPage`，**列身高亮全部取消**（今日可识别仍由颜色+字重+横线三重编码）；
 * - **时间列 48dp**：节次 + 起止两行（A-10，数据源 `Periods.timeOf`，不新增数据）；
 * - **行高按可用高均分（§3.1.1；下限 ≥52dp，[gridMinCellHeight] 随 fontScale 抬高）**：吃满屏、超出走纵滚（A-03/T4）；
 * - **左右不溢出（§3.1.2）**：每行 = 时间列(48dp 固定) + 7×`weight(1f)`，整表无横向滚动，
 *   切周只靠外层横滑手势（T-06 在 `SchedulePageImpl`，本层不做）；
 * - **休整通栏（§3.1.5 / A-04，T-05）**：第 4 节后「午休」、第 8 节后「晚休」整行一通到底
 *   （不拆 7 列，宽度=整行），底 `bgChip` + 圆角 R-sm + `bodyMedium` `textPrimary` 居中，
 *   高 [GridBreakHeight] 恒比课程格矮；**恒显**——行序只由 [GridBreakAnchors] 决定，
 *   与 `courses` 无关，空课表也显示（它是表格结构不是数据，§3.10）；
 * - **课块**：底色 `CoursePalette[colorIndex]` 不动；文字按亮度择黑白（A-07）、
 *   `labelSmall` + `maxLines = 2` 省略；空格底 `bgCell`（A-09）；
 * - **红线**：保留 60s tick，色走语义 token `nowLine`（A-18 硬编码归零）。
 *
 * 手势不变式（spec 5.3，必须继续可用）：空格 tap=建课（2 节默认）、色块 tap=详情、
 * 空格长按拖拽=拖拽建课——与 `LazyColumn` 纵滚并存，轴向仲裁见 `SchedulePageImpl`（T-06 预留）。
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
    val tokens = LocalDesignTokens.current
    val density = LocalDensity.current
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

    Column(Modifier.fillMaxSize().padding(horizontal = SchedulesyncDefaults.Space.S)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // 列头实测高：stickyHeader 与行同住滚动容器，从可用高里扣掉才是 §3.1.1 的 H。
            // 首帧量到 0 → 帧间回算一次收敛（列头高度与 cellH 无关，不构成布局循环）。
            var headerPx by remember { mutableStateOf(0) }
            // T-05：传锚点即插通栏（恒显——只由锚点决定，与 courses 无关，空课表也显示）
            val rows = remember { gridRows(breakAfter = GridBreakAnchors) }
            val periodCount = rows.count { it is GridRow.Period }
            val breakCount = rows.count { it is GridRow.Break }
            val heights = gridHeights(
                available = maxHeight - with(density) { headerPx.toFloat().toDp() },
                periods = periodCount,
                breakCount = breakCount,
                breakHeight = GridBreakHeight,
                gap = GridRowGap,
                minHeight = gridMinCellHeight(density.fontScale),   // Important #2：随字号放大抬下限
            )
            val cellHeight = heights.cell
            val cellPx = with(density) { cellHeight.toPx() }

            LazyColumn(Modifier.fillMaxSize()) {   // 无 spacedBy：行间 gap 并入行内（Important #1）
                // O3 列头 sticky：固定在滚动容器顶部（滚动时始终可读「这列是周几/几号」）
                stickyHeader {
                    WeekHeader(
                        dayCols = dayCols,
                        today = today,
                        onHeightChanged = { headerPx = it },
                    )
                }
                items(rows) { row ->
                    when (row) {
                        // T-05 落点：午休/晚休通栏（bgChip + R-sm + bodyMedium 居中、恒显）。
                        // 与上面 gridRows(breakAfter=…) 的传参同轮落地——gridHeights 已按
                        // breakCount 扣高，此处若空渲染就会留下 2×32dp 空白（简报硬约束 #1）。
                        is GridRow.Break -> BreakRow(row.label)

                        is GridRow.Period -> {
                            val p = row.n
                            // 行高含行内尾随 gap；课块/时间列等实际内容仍只占 cellHeight
                            // （内容不跨进 gap；今日列身条带已按需求条 2 删除，gap 段不再有底色条）
                            Row(Modifier.fillMaxWidth().height(cellHeight + GridRowGap)) {
                                // A-10 时间列：节次 + 起止两行（Periods.timeOf 直取，不新增数据源）；
                                // 口径按 A-10/目标图两行时间，简报 §3.1.4 的 `08:00 / 08:45` 单行是简写
                                Column(
                                    Modifier.width(TimeColumnWidth).height(cellHeight),
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        "$p",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = tokens.textPrimary,
                                    )
                                    val (start, end) = Periods.timeOf(p)
                                    // U5 文本测量降本：起/止两行同字阶（labelSmall/textSecondary/16sp），
                                    // 合并为单 Text——行数、行高、右缘对齐逐项不变（textAlign=End 保右缘），
                                    // 该行文本节点 3→2，unmerged 语义树与新页首测 StaticLayout 同步各减 1。
                                    Text(
                                        "$start\n$end",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.textSecondary,
                                        textAlign = TextAlign.End,
                                    )
                                }
                                for ((i, d) in dayCols.withIndex()) {
                                    val day = i + 1
                                    val isToday = d == today
                                    val block = courses.find {
                                        it.dayOfWeek == day && p in it.periodStart..it.periodEnd
                                    }
                                    val inDrag = dragDay == day && dragLo != null &&
                                        dragHi != null && p in dragLo!!..dragHi!!
                                    // U5 节点树精简：原「外层 Box(weight+fillMaxHeight) / 内层 Box(height)」
                                    // 双层装饰嵌套并为单层——weight 给宽、height(cellHeight) 定高、Row 默认顶对齐
                                    // → 位置与尺寸逐项不变（gap 段仍留白），每格少 1 个纯布局节点。
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .height(cellHeight)   // 内容只占 cell，gap 段留白
                                            .padding(horizontal = 2.dp)
                                            .clip(RoundedCornerShape(SchedulesyncDefaults.Radius.Sm))
                                            .background(
                                                when {
                                                    inDrag -> MaterialTheme.colorScheme.primary
                                                        .copy(alpha = 0.18f)

                                                    block != null -> SchedulesyncDefaults.CoursePalette[
                                                        block.colorIndex.coerceIn(
                                                            0,
                                                            SchedulesyncDefaults.CoursePalette.lastIndex,
                                                        ),
                                                    ]

                                                    else -> tokens.bgCell   // A-09：空格底 token，不再 alpha 碰运气
                                                },
                                            )
                                            .testTag("${GridCellTag}_${day}_$p")
                                            // U8 语义迁移：课块改 Canvas 直绘后无文本语义节点，
                                            // 课程信息（课名+地点）/空格提示由本格合并语义给出
                                            .semantics(mergeDescendants = true) {
                                                contentDescription = if (block != null) {
                                                    courseCellDescription(block.name, block.location)
                                                } else {
                                                    EmptyCellDescription
                                                }
                                            }
                                            // P6③：tap 与 drag 两个 pointerInput 并存，无 .then(Modifier) 残句
                                            .then(
                                                if (block != null) Modifier.pointerInput(block.id) {
                                                    detectTapGestures { onTapCourse(block.id) }
                                                } else Modifier.pointerInput(day to p) {
                                                    detectTapGestures { onTapEmpty(day, p) }
                                                },
                                            )
                                            .then(
                                                if (block == null) Modifier.pointerInput(day to p) {
                                                    // T9 R1（P33）：像素级累计 accPx——逐事件增量求和，
                                                    // 读取时才按格取整（cellPx 现为均分行高，非固定 44dp）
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
                                                } else Modifier,
                                            ),
                                        ) {
                                            if (block != null) {
                                                val paletteIdx = block.colorIndex.coerceIn(
                                                    0,
                                                    SchedulesyncDefaults.CoursePalette.lastIndex,
                                                )
                                                val blockBg = SchedulesyncDefaults.CoursePalette[paletteIdx]
                                                // U8：只把绘制方式换成 Canvas 直绘（11 号阶段1）；
                                                // A-07 对比度算色与 CoursePalette 选色逐字不动
                                                CourseBlockCanvas(
                                                    courseName = block.name,
                                                    location = block.location,
                                                    textColor = courseBlockTextColor(blockBg),
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                            // P6④ 当前时间红线：仅今天列、now 在第 p 节区间内；按节内进度定 y
                                            if (isToday && p == currentPeriod) {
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
                                                        .background(tokens.nowLine)   // A-18：硬编码红线色归零
                                                        .testTag(NowLineTag),
                                                )
                                            }
                                        }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 休整通栏（§3.1.5 / A-04，T-05）：午休（第 4 节后）/ 晚休（第 8 节后）的整行一通到底灰条。
 *
 * - **整行不拆 7 列**：外层 `Row` 与节次行同宽（时间列区域也在通栏里），chip `fillMaxWidth()`，
 *   不做 `weight` 分格、不加时间列缩进——一条就是一条（评审重点；目标效果图同此）；
 * - **高 [GridBreakHeight]（32dp）恒比课程格矮**（行高下限 [GridCellMinHeight]=52dp 恒成立）；
 *   行内尾随 [GridRowGap] 与节次行同构 → 与 `gridHeights` 的
 *   `cell×11 + breakH×2 + gap×13` 逐项对得上（不产生空白/重叠）；
 * - **用色（控制器 T-01 裁定，覆盖 §2.2 字面）**：底 `bgChip` + 文字 **`textPrimary`**
 *   （`textSecondary` on `bgChip` 实测 4.44:1 < 4.5 不达标；T-01 埋的 known-below 守护注释
 *   「休整栏用色规则改 textPrimary on bgChip，承接于 T-05」即指本处）；
 * - **恒显**：不读 `courses`，空课表照常渲染（§3.10：它是表格结构不是数据）。
 */
@Composable
private fun BreakRow(label: String) {
    val tokens = LocalDesignTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(GridBreakHeight + GridRowGap),   // 内容 32dp + 行内尾随 gap（同节次行）
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(GridBreakHeight)
                .clip(RoundedCornerShape(SchedulesyncDefaults.Radius.Sm))
                .background(tokens.bgChip)
                .testTag(BreakRowTag),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textPrimary,   // T-01 裁定：不取 textSecondary（4.44:1 不达标）
            )
        }
    }
}

/**
 * 列头（§3.1.3 sticky）：上行「周X」`labelLarge` + 下行「M/d」`labelSmall`。
 *
 * - **今日 = 仅列头注释**（需求条 2 / §10.2 三轮确认，2026-09-29）：
 *   ① 「周几」与「M/d」文字取 `primary`（过 §2.1.1 亮度闸门，落底 `bgPage`，失守降级
 *   `textSecondary`）+ **Semibold**；② 日期下方 **短横线**（[TodayUnderlineThickness]=2dp，
 *   长度与日期文字同宽——列头组走 `IntrinsicSize.Min`）同色；③ **列头底不再加深**（与普通列
 *   同为 `bgPage`）、**列身今日高亮全部取消**——「今日可识别」仍由颜色 + 字重 + 横线三重编码
 *   保留，当前时间红线（[NowLineTag]，行内）不受影响；
 * - 背景 `bgPage` 盖住滚过的行；实测高经 [onHeightChanged] 回报，供行高均分扣除（§3.1.1 的 H）。
 */
@Composable
private fun WeekHeader(
    dayCols: List<LocalDate>,
    today: LocalDate,
    onHeightChanged: (Int) -> Unit,
) {
    val tokens = LocalDesignTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(tokens.bgPage)
            .onSizeChanged { onHeightChanged(it.height) }
            .testTag(WeekHeaderTag),   // padding 下放到内层：列头组自成一体，底色全列统一 bgPage
    ) {
        Box(Modifier.width(TimeColumnWidth))   // 时间列头留空（角区）
        for (d in dayCols) {
            val isToday = d == today
            Box(
                // 今日标记只挂注释块（列身条带已删 → 全页恰一处，WeekGridTest 断言）
                Modifier
                    .weight(1f)
                    .then(if (isToday) Modifier.testTag(TodayColumnTag) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier.padding(top = 6.dp, bottom = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val emphasis = if (isToday) FontWeight.SemiBold else null
                    val color = if (isToday) {
                        MaterialTheme.colorScheme.primary.asTextOn(tokens.bgPage, tokens.textSecondary)
                    } else {
                        tokens.textSecondary
                    }
                    Text(
                        "周${DayLabels[d.dayOfWeek.value - 1]}",
                        style = MaterialTheme.typography.labelLarge,
                        color = color,
                        fontWeight = emphasis,
                    )
                    // 日期 + 今日短横线同组：组宽 = 日期文字 min 内在宽 → 横线 fillMaxWidth 即同宽
                    Column(
                        Modifier.then(
                            if (isToday) Modifier.width(IntrinsicSize.Min) else Modifier,
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "${d.monthValue}/${d.dayOfMonth}",
                            style = MaterialTheme.typography.labelSmall,
                            color = color,
                            fontWeight = emphasis,
                        )
                        if (isToday) {
                            Box(
                                Modifier
                                    .padding(top = 2.dp)
                                    .fillMaxWidth()
                                    .height(TodayUnderlineThickness)
                                    .background(color)
                                    .testTag(TodayUnderlineTag),
                            )
                        }
                    }
                }
            }
        }
    }
}
