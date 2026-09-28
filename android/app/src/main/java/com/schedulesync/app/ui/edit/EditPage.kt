package com.schedulesync.app.ui.edit

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.ui.EditDraft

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

    fun validate(): String? = when {
        name.isBlank() -> "课名不能为空"
        day !in 1..7 -> "星期非法"
        ps < 1 || pe < ps || pe > 11 -> "节次范围非法"
        weekKind !in setOf("every", "odd", "even", "range") -> "周次规则非法"
        // weekStart/weekEnd 为非空 String（fence 的 ?. /!! 收敛为直接调用，语义等价：上一分支已保证可解析）
        weekKind == "range" && (weekStart.toIntOrNull() == null || weekEnd.toIntOrNull() == null) ->
            "范围周次需要起止周"
        weekKind == "range" && weekStart.toInt() > weekEnd.toInt() -> "起始周不能大于结束周"
        term.isBlank() -> "学期不能为空"
        else -> null
    }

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

/**
 * 课程编辑页（spec 5.3 页面④）。逻辑全部在 [EditFormState]，本体只做绑定：
 * 保存点击 → validate() 非空 toast+WARNING，通过 → SUCCESS + onSave(toReq, editingId)；
 * 删除确认 → WARNING + 确认弹窗 → onDelete()。haptics 经参数注入（简报 Produces 括注）。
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
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            // T-02 §3.3 键盘：编辑页字段多、键盘必现——视口随 IME 收缩，纵滚可把保存/删除滚到键盘上方
            .imePadding()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        // 文本字段 ×4 + 学期
        OutlinedTextField(form.name, { form.name = it }, label = { Text("课名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.padding(top = 6.dp))
        OutlinedTextField(form.teacher, { form.teacher = it }, label = { Text("老师") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.padding(top = 6.dp))
        OutlinedTextField(form.location, { form.location = it }, label = { Text("教室") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.padding(top = 6.dp))
        OutlinedTextField(form.note, { form.note = it }, label = { Text("备注") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.padding(top = 6.dp))
        OutlinedTextField(form.term, { form.term = it }, label = { Text("学期") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        // 星期 7 选 1 chips
        SectionLabel("星期")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((i, label) in DayLabels.withIndex()) {
                val d = i + 1
                FilterChip(selected = form.day == d, onClick = { form.day = d }, label = { Text(label) })
            }
        }

        // 节次起止步进器
        SectionLabel("节次")
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PeriodStepper(form.ps) { v -> form.ps = v.coerceIn(1, Periods.MAX_PERIOD) }
            PeriodStepper(form.pe) { v -> form.pe = v.coerceIn(1, Periods.MAX_PERIOD) }
        }

        // 周次 chips（范围时补起止周两个数字输入）
        SectionLabel("周次")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((k, label) in WeekOptions) {
                FilterChip(selected = form.weekKind == k, onClick = { form.weekKind = k }, label = { Text(label) })
            }
        }
        if (form.weekKind == "range") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    form.weekStart, { form.weekStart = it.filter(Char::isDigit) },
                    label = { Text("起始周") }, singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    form.weekEnd, { form.weekEnd = it.filter(Char::isDigit) },
                    label = { Text("结束周") }, singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 色板行：「自动」+ 8 色块，点块=显式锁色、点自动=清
        SectionLabel("颜色")
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(selected = !form.colorLocked, onClick = { form.pickColor(null) }, label = { Text("自动") })
            for ((i, c) in SchedulesyncDefaults.CoursePalette.withIndex()) {
                val selected = form.colorLocked && form.colorIndex == i
                var swatch = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(c)
                    .clickable { form.pickColor(i) }
                if (selected) swatch = swatch.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                Box(swatch) {}
            }
        }

        // 保存 / 取消 / 删除
        Row(
            Modifier.fillMaxWidth().padding(top = 22.dp),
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
                val err = form.validate()
                if (err != null) {
                    haptic(HapticLevel.WARNING)
                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                } else {
                    haptic(HapticLevel.SUCCESS)
                    onSave(form.toReq(), form.editingId)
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

@Composable
private fun SectionLabel(t: String) =
    Text(t, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))

@Composable
private fun PeriodStepper(value: Int, onChange: (Int) -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange(value - 1) }) { Text("−") }
        Text("第 $value 节", style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = { onChange(value + 1) }) { Text("+") }
    }
