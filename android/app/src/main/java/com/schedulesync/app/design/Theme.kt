package com.schedulesync.app.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object SchedulesyncDefaults {
    /** 双人主题色：各选一色融合为 APP 主色（spec 5.3）——默认 A 蓝 / B 粉，设置页可换。 */
    val PairColorA = Color(0xFF4A6FA5)
    val PairColorB = Color(0xFFD98BA5)
    val CornerCard = androidx.compose.ui.unit.Dp(20f)

    /** 固定 8 色课程调色板——与服务器 ColorPicker.PALETTE_SIZE=8 对齐；
     *  客户端展示以服务器返回的 colorIndex 为准，此表仅供本地渲染与「自动染色」预览。 */
    val CoursePalette: List<Color> = listOf(
        Color(0xFF6C8EBF), Color(0xFFD98BA5), Color(0xFF85B88A), Color(0xFFE0A458),
        Color(0xFF9B8EC4), Color(0xFF5FB0B7), Color(0xFFD97070), Color(0xFFA8A15C),
    )
}

private fun scheme(primary: Color, secondary: Color, dark: Boolean) =
    if (dark) darkColorScheme(primary = primary, secondary = secondary)
    else lightColorScheme(primary = primary, secondary = secondary)

@Composable
fun ScheduleSyncTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    pairColor: Color = SchedulesyncDefaults.PairColorA,
    pairColorB: Color = SchedulesyncDefaults.PairColorB,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = scheme(pairColor, pairColorB, darkTheme),
        content = content,
    )
}
