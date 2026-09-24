package com.schedulesync.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.schedulesync.app.BuildConfig
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.AppCard
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.sync.ColorResetter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Settings 页 DataStore 键（Produces：Task 11 宿主接 settingsPrefs 时逐字消费）。 */
object SettingsKeys {
    const val THEME_COLOR_A = "prefs_theme_color_a"
    const val THEME_COLOR_B = "prefs_theme_color_b"
    const val DARK_MODE = "prefs_dark_mode"          // system | light | dark
    const val ANNIVERSARY_ENABLED = "prefs_anniversary_enabled"
    const val TERM_START = "prefs_term_start"        // 学期起始周一（YYYY-MM-DD；终审 Important#1/P42 写入口）
    const val DARK_SYSTEM = "system"
    const val DARK_LIGHT = "light"
    const val DARK_DARK = "dark"
}

/** 主题色存储格式：8 位大写 ARGB hex（如 FF4A6FA5）——键已定、值格式为实现选择，Task 11 读写同此。 */
internal fun colorHex(c: Color): String = "%08X".format(c.toArgb())

private val DarkOptions = listOf(
    SettingsKeys.DARK_SYSTEM to "跟随系统",
    SettingsKeys.DARK_LIGHT to "浅色",
    SettingsKeys.DARK_DARK to "深色",
)

/**
 * 设置页（spec 5.3 页面③，六分区）：配对 / 外观 / 课程色 / 教务导入 / 纪念日挂件 / 关于。
 * 数据流（courses、配对状态、PairApi、DataStore、engine）全部经参数注入——Task 11 宿主接线，
 * 未注入时为可空占位；写 prefs 的动作统一走 [SettingsKeys] 键 + onPrefChange 缝。
 */
@Composable
fun SettingsPageImpl(
    courses: List<CourseEntity> = emptyList(),
    partnerNickname: String? = null,                 // null = 未配对时的昵称占位（显示用）
    paired: Boolean = false,                         // 终审 Important#2：配对判定=pairId != null（昵称可空不稳）
    termStartMonday: String = "",                    // 终审 Important#1：现生效的学期起始周一（YYYY-MM-DD）回显
    pairing: PairingController? = null,              // Task 11 注入（PairApi 构造须显式 base+tokens，P19）
    onOpenPairing: () -> Unit = {},
    darkMode: String = SettingsKeys.DARK_SYSTEM,
    themeColorA: String = colorHex(SchedulesyncDefaults.PairColorA),
    themeColorB: String = colorHex(SchedulesyncDefaults.PairColorB),
    anniversaryEnabled: Boolean = false,
    onPrefChange: (key: String, value: String) -> Unit = { _, _ -> },
    onUpdateCourse: (suspend (Long, CourseReq) -> Unit)? = null,   // Task 11：engine.updateLocal
    onAfterReset: (suspend () -> Unit)? = null,                     // Task 11：replayPending + refresh
    haptic: (HapticLevel) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current   // hoisted: clipboard 调用在 onClick（非组合上下文）
    // 页内即时预览态（根主题的「立即预览」由 Task 11 在 ScheduleSyncTheme 处消费回传值）
    var dark by remember(darkMode) { mutableStateOf(darkMode) }
    var colorA by remember(themeColorA) { mutableStateOf(themeColorA) }
    var colorB by remember(themeColorB) { mutableStateOf(themeColorB) }
    var anni by remember(anniversaryEnabled) { mutableStateOf(anniversaryEnabled) }
    var termStart by remember(termStartMonday) { mutableStateOf(termStartMonday) }
    var termStartError by remember { mutableStateOf(false) }
    var inviteCode by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1 配对
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("配对")
                if (paired) {
                    Text(partnerNickname ?: "已配对", style = MaterialTheme.typography.bodyLarge)
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                val c = pairing ?: return@Button
                                scope.launch {
                                    inviteCode = try {
                                        c.loadCode()
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        null   // 离线/失败：邀请码留 null，不崩（镜像 PairingOverlay）
                                    }
                                }
                            },
                            enabled = pairing != null,
                        ) { Text("邀请码") }
                        TextButton(onClick = onOpenPairing) { Text("输入邀请码") }
                    }
                    val code = inviteCode
                    if (code != null) {
                        Text(code, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = {
                            val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                            clip.setPrimaryClip(android.content.ClipData.newPlainText("invite", code))
                        }) { Text("复制") }
                    }
                }
            }
        }

        // 2 外观：主题色 A/B 色块选择器 + 深色模式三选
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("外观")
                SwatchRow("主题色 A", colorA) { hex ->
                    colorA = hex; onPrefChange(SettingsKeys.THEME_COLOR_A, hex)
                }
                SwatchRow("主题色 B", colorB) { hex ->
                    colorB = hex; onPrefChange(SettingsKeys.THEME_COLOR_B, hex)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("深色模式", style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((v, label) in DarkOptions) {
                            FilterChip(selected = dark == v, onClick = {
                                dark = v; onPrefChange(SettingsKeys.DARK_MODE, v)
                            }, label = { Text(label) })
                        }
                    }
                }
            }
        }

        // 2.5 学期起始周一（终审 Important#1/P42：prefs_term_start 此前全仓 0 写入→教学周恒 1；
        //     文本框 YYYY-MM-DD、LocalDate.parse 校验，失败不写+行内提示，缺省=今天所在周一）
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("学期")
                OutlinedTextField(
                    value = termStart,
                    onValueChange = { v ->
                        termStart = v
                        if (v.isBlank()) {
                            termStartError = false   // 空=不清空已存值，仅停写
                        } else {
                            runCatching { LocalDate.parse(v) }
                                .onSuccess {
                                    termStartError = false
                                    onPrefChange(SettingsKeys.TERM_START, it.toString())
                                }
                                .onFailure { termStartError = true }
                        }
                    },
                    label = { Text("学期起始周一") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    isError = termStartError,
                    supportingText = {
                        if (termStartError) Text("格式应为 YYYY-MM-DD")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 3 课程色重置
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("课程色")
                Button(
                    onClick = { haptic(HapticLevel.WARNING); confirmReset = true },
                    enabled = courses.isNotEmpty() && onUpdateCourse != null,
                ) { Text("重置全部课程色") }
            }
        }

        // 4 教务导入（Plan 3 范围，spec 5.2 导入器）
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("教务导入")
                Button(onClick = {}, enabled = false) { Text("计划 3 落地") }
            }
        }

        // 5 纪念日挂件（占位开关，内容 Plan 3——恋爱元素点缀量级）
        AppCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("纪念日挂件", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = anni, onCheckedChange = {
                    anni = it; onPrefChange(SettingsKeys.ANNIVERSARY_ENABLED, it.toString())
                })
            }
        }

        // 6 关于
        AppCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("关于", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "版本 ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                )
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("重置全部课程色？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    val update = onUpdateCourse ?: return@TextButton
                    scope.launch {
                        ColorResetter.resetAll(courses) { id, req -> update(id, req) }
                        onAfterReset?.invoke()
                    }
                }) { Text("重置") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SectionTitle(t: String) =
    Text(t, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

/** 主题色一行：标题 + 色块选择器（点选写入缝、页内即时高亮）。 */
@Composable
private fun SwatchRow(title: String, selectedHex: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in SchedulesyncDefaults.CoursePalette) {
                val hex = colorHex(c)
                val selected = hex == selectedHex
                var swatch = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(c)
                    .clickable { onSelect(hex) }
                if (selected) swatch = swatch.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                Box(swatch) {}
            }
        }
    }
}
