package com.schedulesync.app.ui.settings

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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.schedulesync.app.BuildConfig
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.AppCard
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.LocalDesignTokens
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.design.asTextOn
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

/** 测试定位 tag 前缀：设置页主题色块**命中区**（48dp 外框）/ **视觉**（26dp 圆），后接序号。 */
internal const val SettingsSwatchHitTag = "settings_swatch_hit_"
internal const val SettingsSwatchColorTag = "settings_swatch_color_"

/**
 * 设置页（spec 5.3 页面③）：配对 / 外观 / 学期 / 课程色 / 教务导入 / 纪念日挂件 / 账号 / 关于。
 * 数据流（courses、配对状态、PairApi、DataStore、engine）全部经参数注入——Task 11 宿主接线，
 * 未注入时为可空占位；写 prefs 的动作统一走 [SettingsKeys] 键 + onPrefChange 缝。
 *
 * T-11 §3.5 落点（纯视觉）：
 * - 间距节奏：分区间距 `Space.L`(24dp)、卡内距 `Space.M`(16dp)，散值 12/14/10/6 收敛到 token；
 * - 分区标题 `titleSmall` + `textSecondary`——不再用主题色，消除「标题 vs 选中」同色两义；
 * - 主题色块命中区 26→48dp（A-14，视觉 26dp 圆居中，选色逻辑与亮度闸门消费零改动）；
 * - 「教务导入」占位卡降为一行灰字说明（A-14：不摆点了没反应的按钮，不实现功能）。
 * - 邀请码复制：`labelLarge` 文字按钮 + 48dp 命中 + 复制成功行内确认（§3.5.4 字面，无新增震动）。
 *
 * 保持不动：暗色三选（默认 system）、删除确认 `WARNING` 震动字面、`AlertDialog` 结构。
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
    onLogout: (suspend () -> Unit)? = null,                         // 条 4：退出登录（清 token → 回登录门）
    haptic: (HapticLevel) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current   // hoisted: clipboard 调用在 onClick（非组合上下文）
    val tokens = LocalDesignTokens.current   // 屏内不判主题，取当前 token 套（T-01）
    // 页内即时预览态（根主题的「立即预览」由 Task 11 在 ScheduleSyncTheme 处消费回传值）
    var dark by remember(darkMode) { mutableStateOf(darkMode) }
    var colorA by remember(themeColorA) { mutableStateOf(themeColorA) }
    var colorB by remember(themeColorB) { mutableStateOf(themeColorB) }
    var anni by remember(anniversaryEnabled) { mutableStateOf(anniversaryEnabled) }
    var termStart by remember(termStartMonday) { mutableStateOf(termStartMonday) }
    var termStartError by remember { mutableStateOf(false) }
    var inviteCode by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }   // 条 4：退出登录确认（问句式）

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // §3.5.1 间距节奏：页面左右留白 M、分区间距 L（原 16/14 散值）
            .padding(horizontal = SchedulesyncDefaults.Space.M, vertical = SchedulesyncDefaults.Space.M),
        verticalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.L),
    ) {
        // 1 配对
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(SchedulesyncDefaults.Space.M), verticalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.S)) {
                SectionTitle("配对")
                if (paired) {
                    Text(partnerNickname ?: "已配对", style = MaterialTheme.typography.bodyLarge)
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.S),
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
                        // §3.5.4：大码字阶保持现状 + themeA；themeA 作文字过 §2.1.1 亮度闸门
                        // （白底 CoursePalette 8 色 2.18–3.36 失守 → 自动降级 textPrimary）
                        Text(
                            code,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary.asTextOn(tokens.bgCard, tokens.textPrimary),
                        )
                        var copied by remember(code) { mutableStateOf(false) }   // 行内确认（码变即复位）
                        TextButton(
                            onClick = {
                                val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                                clip.setPrimaryClip(android.content.ClipData.newPlainText("invite", code))
                                copied = true    // §3.5.4 复制成功行内确认（hig/feedback.md）
                            },
                            modifier = Modifier.heightIn(min = 48.dp),   // 命中区 48dp
                        ) {
                            Text(
                                if (copied) "已复制" else "复制",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }

        // 2 外观：主题色 A/B 色块选择器 + 深色模式三选
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(SchedulesyncDefaults.Space.M), verticalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.S)) {
                SectionTitle("外观")
                SwatchRow("主题色 A", colorA, haptic) { hex ->
                    colorA = hex; onPrefChange(SettingsKeys.THEME_COLOR_A, hex)
                }
                SwatchRow("主题色 B", colorB, haptic) { hex ->
                    colorB = hex; onPrefChange(SettingsKeys.THEME_COLOR_B, hex)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("深色模式", style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.S)) {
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
            Column(Modifier.padding(SchedulesyncDefaults.Space.M), verticalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.S)) {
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
            Column(Modifier.padding(SchedulesyncDefaults.Space.M), verticalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.S)) {
                SectionTitle("课程色")
                // §3.5.5 危险操作：warning 色文字（文字按钮 + AlertDialog 兜底；warning 落底
                // bgCard 亮 5.20 / 暗 9.83 ≥4.5，与 EditPage「删除」error 文字按钮同构）
                TextButton(
                    onClick = { haptic(HapticLevel.WARNING); confirmReset = true },
                    enabled = courses.isNotEmpty() && onUpdateCourse != null,
                ) { Text("重置全部课程色", color = tokens.warning) }
            }
        }

        // 4 教务导入（Plan 3 范围，spec 5.2 导入器）——§3.5.3：整卡+禁用按钮 → 一行灰字说明，
        //   不摆一个点了没反应的按钮（A-14），也不实现任何导入功能
        AppCard(Modifier.fillMaxWidth()) {
            Text(
                "教务导入 · 计划 3 提供",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary,
                modifier = Modifier.padding(SchedulesyncDefaults.Space.M),
            )
        }

        // 5 纪念日挂件（占位开关，内容 Plan 3——恋爱元素点缀量级）
        AppCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(
                    horizontal = SchedulesyncDefaults.Space.M,
                    vertical = SchedulesyncDefaults.Space.S,
                ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("纪念日挂件", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = anni, onCheckedChange = {
                    // §3.5.6 / §2.5 开关切换 LIGHT（T-13 新增）：可见反馈=开关拨动位
                    haptic(HapticLevel.LIGHT)
                    anni = it; onPrefChange(SettingsKeys.ANNIVERSARY_ENABLED, it.toString())
                })
            }
        }

        // 5.5 账号（条 4 退出登录 / 切换账号）：warning 语义文字按钮 + 问句式确认——
        //   与「重置全部课程色」同构（§3.5.5 危险操作 + §3.5 分组节奏）；
        //   确认后由宿主清 token/session → 既有登录门（门五语义零动，本页只调用回调）
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(SchedulesyncDefaults.Space.M), verticalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.S)) {
                SectionTitle("账号")
                TextButton(
                    onClick = { confirmLogout = true },
                    enabled = onLogout != null,        // 宿主未注入时不出「点了没反应」的按钮（A-14 同口径）
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("退出登录", color = tokens.warning) }
            }
        }

        // 6 关于
        AppCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(SchedulesyncDefaults.Space.M),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("关于", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "版本 ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary,   // A-09 收敛：原 onSurface@0.55 → textSecondary 实测档位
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

    // 条 4：退出登录确认（问句式 AlertDialog，与「重置全部课程色？」同构）
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    val logout = onLogout ?: return@TextButton
                    scope.launch { logout() }
                }) { Text("退出") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消") }
            },
        )
    }
}

/**
 * 分区标题：`titleSmall` + `textSecondary` token——§3.5.1 分区色不再两义：
 * 主题色（primary）现在只表示「当前选中/强调」，不再同时充当标题（color.md「Avoid using the
 * same color to mean different things」）。
 */
@Composable
private fun SectionTitle(t: String) =
    Text(t, style = MaterialTheme.typography.titleSmall, color = LocalDesignTokens.current.textSecondary)

/** 主题色一行：标题 + 色块选择器（点选写入缝、页内即时高亮）。 */
@Composable
private fun SwatchRow(
    title: String,
    selectedHex: String,
    haptic: (HapticLevel) -> Unit,
    onSelect: (String) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        // 8×48dp 命中区横排超出卡内宽，横向滚动承接（同 T-09 编辑页色板）；weight 让标题留在左侧。
        // T-11①：weight(1f) 吃掉 SpaceBetween 的余量 → 标题与首色块 0 间距紧贴，补 Space.S 起始留白
        Row(
            Modifier
                .weight(1f)
                .padding(start = SchedulesyncDefaults.Space.S)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.S),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for ((i, c) in SchedulesyncDefaults.CoursePalette.withIndex()) {
                val hex = colorHex(c)
                val selected = hex == selectedHex
                var swatch = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(c)
                if (selected) swatch = swatch.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                // A-14：命中区 48dp（外框承接点击），视觉仍 26dp 圆居中；选色逻辑与亮度闸门消费零改动
                Box(
                    Modifier
                        .size(48.dp)
                        // §2.5 色块选中 LIGHT（T-13 新增）：可见反馈=2dp 选中描边
                        .clickable { haptic(HapticLevel.LIGHT); onSelect(hex) }
                        .testTag(SettingsSwatchHitTag + i),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(swatch.testTag(SettingsSwatchColorTag + i)) {}
                }
            }
        }
    }
}
