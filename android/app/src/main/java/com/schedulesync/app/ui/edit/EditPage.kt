package com.schedulesync.app.ui.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.ui.EditDraft

/**
 * 行内校验的字段位（§3.7.3）：错误按字段挂载到「字段下方 bodySmall+error」。
 *
 * 声明顺序 = 原 `validate()` 的 when 链判定顺序——提交时取**第一个**出错字段聚焦
 * （pro-rules：「multi-error forms also focus a linked error summary after submit」）。
 */
enum class EditField { NAME, DAY, PERIOD, WEEK_KIND, WEEK_START, WEEK_END, TERM }

/**
 * 输入即校验（T-07 同款空值口径）：非空才判格式，空值不报错（失焦与提交兜底）。
 * 课名/学期只有「空」这一种错，故输入中只在「非空却全空白」时报。
 */
internal fun liveBlankError(value: String, message: String): String? =
    if (value.isNotEmpty() && value.isBlank()) message else null

internal fun liveNameError(value: String): String? = liveBlankError(value, "课名不能为空")

internal fun liveTermError(value: String): String? = liveBlankError(value, "学期不能为空")

/**
 * §3.7.4「周次范围即判」：起止周都填了才判大小——没填完不报（失焦与提交兜底），
 * 改对即清除。`kind != "range"` 时不判（模式外不套范围口径）。
 */
internal fun liveWeekRangeError(kind: String, start: String, end: String): String? {
    if (kind != "range") return null
    val s = start.toIntOrNull() ?: return null
    val e = end.toIntOrNull() ?: return null
    return if (s > e) "起始周不能大于结束周" else null
}

/** 编辑表单状态（spec 5.3 页面④：课名/老师/教室/备注/星期/节次/周次chips/颜色，默认自动）。 */
class EditFormState(draft: EditDraft, existing: CourseEntity? = null, defaultTerm: String = "2026-2") {
    var name by mutableStateOf(existing?.name ?: "")
    var teacher by mutableStateOf(existing?.teacher ?: "")
    var location by mutableStateOf(existing?.location ?: "")
    var note by mutableStateOf(existing?.note ?: "")
    var day by mutableStateOf(existing?.dayOfWeek ?: draft.day)
    var ps by mutableStateOf(existing?.periodStart ?: draft.ps)
    var pe by mutableStateOf(existing?.periodEnd ?: draft.pe)
    var weekKind by mutableStateOf(existing?.weekKind ?: "every")
    var weekStart by mutableStateOf(existing?.weekStart?.toString() ?: "")
    var weekEnd by mutableStateOf(existing?.weekEnd?.toString() ?: "")
    var term by mutableStateOf(existing?.term ?: defaultTerm)
    /** null=自动（服务端定色、未锁）；0-7=显式并锁定（spec：点色板即锁定）。 */
    var colorIndex by mutableStateOf(existing?.colorIndex?.takeIf { existing.colorLocked })
    var colorLocked by mutableStateOf(existing?.colorLocked ?: false)

    val editingId: Long? = existing?.id ?: draft.id

    /**
     * 单字段校验（§3.7.3 行内展示的文案源）：逐条口径与原 `validate()` 的 when 链等价，
     * 判定顺序见 [EditField] 声明序。
     *
     * `pe > 11` 为 O1 裁定的 11 节制字面（`Periods.MAX_PERIOD = 11`），保留不改。
     */
    fun errorOf(field: EditField): String? = when (field) {
        EditField.NAME -> if (name.isBlank()) "课名不能为空" else null
        EditField.DAY -> if (day !in 1..7) "星期非法" else null
        EditField.PERIOD -> if (ps < 1 || pe < ps || pe > 11) "节次范围非法" else null
        EditField.WEEK_KIND ->
            if (weekKind !in setOf("every", "odd", "even", "range")) "周次规则非法" else null

        // weekStart/weekEnd 为非空 String：各自先 toIntOrNull 收敛，解析失败只报「缺起止周」
        EditField.WEEK_START -> when {
            weekKind != "range" -> null
            weekStart.toIntOrNull() == null -> "范围周次需要起止周"
            weekEnd.toIntOrNull() != null && weekStart.toInt() > weekEnd.toInt() ->
                "起始周不能大于结束周"

            else -> null
        }

        EditField.WEEK_END -> when {
            weekKind != "range" -> null
            weekEnd.toIntOrNull() == null -> "范围周次需要起止周"
            else -> null
        }

        EditField.TERM -> if (term.isBlank()) "学期不能为空" else null
    }

    /** 出错字段清单，按 [EditField] 声明序（= 原判定序）。 */
    fun errors(): List<EditField> = EditField.entries.filter { errorOf(it) != null }

    /**
     * 提交态判定（口径保持：首个出错字段的文案）。A-12 后该文案不再 Toast，
     * 改由提交时整表写入行内错误（见保存按钮）。
     */
    fun validate(): String? = errors().firstOrNull()?.let(::errorOf)

    fun toReq() = CourseReq(
        name = name.trim(),
        teacher = teacher.trim().ifEmpty { null },
        location = location.trim().ifEmpty { null },
        note = note.trim().ifEmpty { null },
        dayOfWeek = day, periodStart = ps, periodEnd = pe,
        weekKind = weekKind,
        weekStart = weekStart.toIntOrNull(), weekEnd = weekEnd.toIntOrNull(),
        term = term.trim(),
        colorIndex = colorIndex,
        colorLocked = colorLocked,
        source = existingSource ?: "manual",
    )

    private val existingSource: String? = existing?.source

    fun pickColor(index: Int?) {          // 色板点击：null=回到自动
        colorIndex = index
        colorLocked = index != null
    }
}

private val DayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val WeekOptions = listOf("every" to "每周", "odd" to "单周", "even" to "双周", "range" to "范围")

/** 测试定位 tag：sheet 根层。 */
internal const val EditSheetTag = "edit_sheet"

/** 测试定位 tag：表单体纵滚容器（测试用真实手势滚动定位）。 */
internal const val EditScrollTag = "edit_form_scroll"

/** 测试定位 tag 前缀：色块**命中区**（48dp 外框）/ 色块**视觉**（30dp 圆），后接序号。 */
internal const val SwatchHitTag = "edit_swatch_hit_"
internal const val SwatchColorTag = "edit_swatch_color_"

/**
 * 课程编辑页（spec 5.3 页面④，§3.7 底部弹层表单）。逻辑全部在 [EditFormState]，本体只做绑定：
 *
 * - **结构**：sheet 语言（配对页同款 header：titleLarge 标题 + 右上「取消」）+ 分组表单体
 *   （组间 24dp、组内 12dp）+ 固定底部操作行（删除/取消/保存——三件齐备保持）；
 * - **校验（A-12）**：`validate()`/`errorOf()` 的错误挂到字段下方 `bodySmall`+`error`，
 *   **不再 Toast**；提交时多错 → 整表写入行内错误并**聚焦第一个出错字段**；
 * - **动态校验（§3.7.4）**：课名失焦即判空、周次范围输入即判（T-07 同款空值不报错）；
 * - **键盘**：`imePadding()` 保持——字段与底部保存行随 IME 上移，保存行始终可见；
 * - **震动**：校验失败 WARNING / 删除确认 WARNING / 保存成功 SUCCESS，字面全保持；
 * - **色板**：`pickColor` 一行不动，仅命中区 30→48dp（A-14，视觉 30dp 居中不变）。
 *
 * haptics 经参数注入（简报 Produces 括注）。
 */
@Composable
fun EditPageImpl(
    draft: EditDraft,
    existing: CourseEntity? = null,
    onSave: (CourseReq, Long?) -> Unit,
    onDelete: (() -> Unit)? = null,
    onCancel: () -> Unit,
    haptic: (HapticLevel) -> Unit = {},
) {
    val form = remember(draft, existing) { EditFormState(draft, existing) }
    var confirmDelete by remember { mutableStateOf(false) }
    // A-12：错误挂字段（值 = 当前展示文案）；初始空 → 提交 / 失焦 / 输入才出现
    var shownErrors by remember { mutableStateOf(mapOf<EditField, String>()) }
    // 失焦即校验须「先聚焦过」：首帧 onFocusEvent 的失焦事件不判空（T-07 空值不报错同款）
    var focusArmed by remember { mutableStateOf(setOf<EditField>()) }
    val scroll = rememberScrollState()
    val focusName = remember { FocusRequester() }
    val focusDay = remember { FocusRequester() }
    val focusPeriod = remember { FocusRequester() }
    val focusWeekKind = remember { FocusRequester() }
    val focusWeekStart = remember { FocusRequester() }
    val focusWeekEnd = remember { FocusRequester() }
    val focusTerm = remember { FocusRequester() }

    fun focusOf(field: EditField): FocusRequester = when (field) {
        EditField.NAME -> focusName
        EditField.DAY -> focusDay
        EditField.PERIOD -> focusPeriod
        EditField.WEEK_KIND -> focusWeekKind
        EditField.WEEK_START -> focusWeekStart
        EditField.WEEK_END -> focusWeekEnd
        EditField.TERM -> focusTerm
    }

    /** 写入单字段的行内错误；null = 清除（改对即清除）。 */
    fun show(field: EditField, message: String?) {
        shownErrors = if (message == null) shownErrors - field else shownErrors + (field to message)
    }

    /** 失焦即校验（§3.7.4）：聚焦过一次之后，失焦时按严格口径重判。 */
    fun onFieldFocus(field: EditField, focus: FocusState) {
        if (focus.isFocused) focusArmed = focusArmed + field
        else if (field in focusArmed) show(field, form.errorOf(field))
    }

    /** 起止周任一端在输入：重判顺序错，另一端缺项交回失焦/提交兜底（不空值即报）。 */
    fun refreshWeekErrors() {
        show(EditField.WEEK_START, liveWeekRangeError(form.weekKind, form.weekStart, form.weekEnd))
        show(EditField.WEEK_END, null)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            // sheet 语言（登录门同款）：整层吞空白点击，避免穿透到下层课表重开浮层
            .pointerInput(Unit) { detectTapGestures { } }
            // T-02 §3.3 键盘避让保持：sheet 化后字段与底部保存行随 IME 上移
            .imePadding()
            .padding(horizontal = 16.dp)
            .testTag(EditSheetTag),
    ) {
        // §3.7.1 顶部标题 + 右上「取消」
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (form.editingId != null) "编辑课程" else "新建课程",
                style = MaterialTheme.typography.titleLarge,
            )
            TextButton(onClick = onCancel) { Text("取消") }
        }

        // 表单体：纵滚 + 组间 24dp（§2.3 / §3.7.2）；weight(1f) 让底部操作行固定可见
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(top = 8.dp)
                .testTag(EditScrollTag),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // ── 基本信息：课名 / 老师 / 教室 / 备注 ───────────────────────────
            FormGroup("基本信息") {
                OutlinedTextField(
                    form.name,
                    { v -> form.name = v; show(EditField.NAME, liveNameError(v)) },
                    label = { Text("课名") },
                    singleLine = true,
                    isError = EditField.NAME in shownErrors,
                    supportingText = shownErrors[EditField.NAME]?.let { msg ->
                        {
                            Text(
                                msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusOf(EditField.NAME))
                        .onFocusEvent { onFieldFocus(EditField.NAME, it) },
                )
                OutlinedTextField(
                    form.teacher, { form.teacher = it },
                    label = { Text("老师") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    form.location, { form.location = it },
                    label = { Text("教室") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    form.note, { form.note = it },
                    label = { Text("备注") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // ── 时间：星期 chips + 节次步进 ──────────────────────────────────
            FormGroup("时间") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .focusRequester(focusOf(EditField.DAY))
                        .focusable(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for ((i, label) in DayLabels.withIndex()) {
                        val d = i + 1
                        FilterChip(selected = form.day == d, onClick = { form.day = d }, label = { Text(label) })
                    }
                }
                InlineError(shownErrors[EditField.DAY])
                Row(
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(focusOf(EditField.PERIOD))
                        .focusable(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PeriodStepper(form.ps) { v ->
                        form.ps = v.coerceIn(1, Periods.MAX_PERIOD)
                        show(EditField.PERIOD, form.errorOf(EditField.PERIOD))
                    }
                    PeriodStepper(form.pe) { v ->
                        form.pe = v.coerceIn(1, Periods.MAX_PERIOD)
                        show(EditField.PERIOD, form.errorOf(EditField.PERIOD))
                    }
                }
                InlineError(shownErrors[EditField.PERIOD])
            }

            // ── 周次：学期 + 周次 chips +（范围时）起止周 ─────────────────────
            // 学期归入本组：周次范围以学期计（§3.7.2 未单列学期落点，报告注明）。
            FormGroup("周次") {
                OutlinedTextField(
                    form.term,
                    { v -> form.term = v; show(EditField.TERM, liveTermError(v)) },
                    label = { Text("学期") },
                    singleLine = true,
                    isError = EditField.TERM in shownErrors,
                    supportingText = shownErrors[EditField.TERM]?.let { msg ->
                        {
                            Text(
                                msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusOf(EditField.TERM))
                        .onFocusEvent { onFieldFocus(EditField.TERM, it) },
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .focusRequester(focusOf(EditField.WEEK_KIND))
                        .focusable(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for ((k, label) in WeekOptions) {
                        FilterChip(
                            selected = form.weekKind == k,
                            onClick = {
                                form.weekKind = k
                                // 模式切换：旧的范围错误作废（缺项交回失焦/提交兜底）
                                show(EditField.WEEK_START, null)
                                show(EditField.WEEK_END, null)
                                show(EditField.WEEK_KIND, null)
                            },
                            label = { Text(label) },
                        )
                    }
                }
                InlineError(shownErrors[EditField.WEEK_KIND])
                if (form.weekKind == "range") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            form.weekStart,
                            { v -> form.weekStart = v.filter(Char::isDigit); refreshWeekErrors() },
                            label = { Text("起始周") }, singleLine = true,
                            isError = EditField.WEEK_START in shownErrors,
                            supportingText = shownErrors[EditField.WEEK_START]?.let { msg ->
                                {
                                    Text(
                                        msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusOf(EditField.WEEK_START))
                                .onFocusEvent { onFieldFocus(EditField.WEEK_START, it) },
                        )
                        OutlinedTextField(
                            form.weekEnd,
                            { v -> form.weekEnd = v.filter(Char::isDigit); refreshWeekErrors() },
                            label = { Text("结束周") }, singleLine = true,
                            isError = EditField.WEEK_END in shownErrors,
                            supportingText = shownErrors[EditField.WEEK_END]?.let { msg ->
                                {
                                    Text(
                                        msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusOf(EditField.WEEK_END))
                                .onFocusEvent { onFieldFocus(EditField.WEEK_END, it) },
                        )
                    }
                }
            }

            // ── 颜色：「自动」+ 8 色块，点块=显式锁色、点自动=清（pickColor 逻辑零改动） ──
            FormGroup("颜色") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(selected = !form.colorLocked, onClick = { form.pickColor(null) }, label = { Text("自动") })
                    for ((i, c) in SchedulesyncDefaults.CoursePalette.withIndex()) {
                        val selected = form.colorLocked && form.colorIndex == i
                        var swatch = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(c)
                        if (selected) swatch = swatch.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        // A-14：命中区 48dp（外框承接点击），视觉仍 30dp 圆居中
                        Box(
                            Modifier
                                .size(48.dp)
                                // §2.5 色块选中 LIGHT（T-13 新增）：可见反馈=2dp 选中描边
                                .clickable { haptic(HapticLevel.LIGHT); form.pickColor(i) }
                                .testTag(SwatchHitTag + i),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(swatch.testTag(SwatchColorTag + i)) {}
                        }
                    }
                }
            }
        }

        // 保存 / 取消 / 删除（§3.7.1 三件齐备保持；固定在表单底部可见区，不被键盘盖住）
        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onDelete != null) {
                TextButton(
                    onClick = { haptic(HapticLevel.WARNING); confirmDelete = true },
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.weight(1f))
            }
            TextButton(onClick = onCancel) { Text("取消") }
            Spacer(Modifier.width(10.dp))
            Button(onClick = {
                val errs = form.errors()
                if (errs.isEmpty()) {
                    haptic(HapticLevel.SUCCESS)
                    onSave(form.toReq(), form.editingId)
                } else {
                    // A-12：错误内联到各字段下方（不再 Toast）；多错聚焦第一个出错字段
                    shownErrors = errs.mapNotNull { f -> form.errorOf(f)?.let { f to it } }.toMap()
                    haptic(HapticLevel.WARNING)
                    focusOf(errs.first()).requestFocus()
                }
            }) { Text("保存") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这门课？") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete?.invoke() }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

/** §3.7.2 字段分组：组标题 labelLarge + 组内 12dp；组间 24dp 由表单体的 spacedBy(24.dp) 承担。 */
@Composable
private fun FormGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        content()
    }
}

/** A-12 行内错误（chips/步进等非文本字段）：字段正下方 `bodySmall` + `error`。 */
@Composable
private fun InlineError(message: String?) {
    if (message == null) return
    Text(
        message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun PeriodStepper(value: Int, onChange: (Int) -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange(value - 1) }) { Text("−") }
        Text("第 $value 节", style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = { onChange(value + 1) }) { Text("+") }
    }
