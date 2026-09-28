package com.schedulesync.app.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * T-03 §3.9.4 底部页签图标（Material Symbols Rounded，A-16「图标 + 文字双编码」）。
 *
 * 来源：google/material-design-icons（Apache-2.0）`symbols/web/<name>/materialsymbolsrounded/<name>_24px.svg`
 * 原样转换——不引入 `material-icons-*` 依赖（material3 1.4.0 已不再传递 material-icons-core，
 * 为 3 个图标加一个 ~10MB 的依赖不划算），路径数据逐字取自官方 SVG，非临摹。
 *
 * 坐标系：Material Symbols 的 viewBox 是 `0 -960 960 960`（y 轴向上为负），
 * 故 viewport 取 960 并用 [ImageVector.Builder.addGroup] 平移 Y+960 落进 0..960；
 * `Icon` 的 tint 在绘制时整体替换填充色，故填充色本身无关紧要。
 */
object TabIcons {
    /** Material Symbols 网格边长（viewBox 宽高）。 */
    private const val Grid = 960f

    /** 原始 SVG 的 Y 轴为 -960..0 → 整体下移 [Grid] 落进 0..960。 */
    private fun symbol(name: String, pathData: String): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = Grid,
        viewportHeight = Grid,
    ).apply {
        // addGroup(名字, 旋转, pivotX, pivotY, scaleX, scaleY, translationX, translationY)
        addGroup("$name-shift", 0f, 0f, 0f, 1f, 1f, 0f, Grid)
        addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            fill = SolidColor(Color.Black),
        )
        clearGroup()
    }.build()


    /** 课表页签：`calendar_view_week`（Material Symbols Rounded） */
    val CalendarViewWeek: ImageVector by lazy { symbol("calendar_view_week", PATH_CALENDARVIEWWEEK) }

    /** 空闲页签：`free_cancellation`（Material Symbols Rounded） */
    val FreeCancellation: ImageVector by lazy { symbol("free_cancellation", PATH_FREECANCELLATION) }

    /** 设置页签：`settings`（Material Symbols Rounded） */
    val Settings: ImageVector by lazy { symbol("settings", PATH_SETTINGS) }

    private const val PATH_CALENDARVIEWWEEK =
        "M160-160q-33 0-56.5-23.5T80-240v-480q0-33 23.5-56.5T160-800h640q33 0 56.5 23.5T880-720v480q0 33-23.5 56.5T800-160H160Zm360-80h100v-480H520v480Zm-180 0h100v-480H340v480Zm-180 0h100v-480H160v480Zm540 0h100v-480H700v480Z"
    private const val PATH_FREECANCELLATION =
        "m661-173 142-142q12-12 28-11.5t28 12.5q11 12 11 28t-11 28L690-88q-12 12-28 12t-28-12l-86-86q-11-11-11-28t11-28q11-11 28-11t28 11l57 57ZM360-344l-36 36q-11 11-28 11t-28-11q-11-11-11-28t11-28l36-36-36-36q-11-11-11-28t11-28q11-11 28-11t28 11l36 36 36-36q11-11 28-11t28 11q11 11 11 28t-11 28l-36 36 36 36q11 11 11 28t-11 28q-11 11-28 11t-28-11l-36-36ZM200-80q-33 0-56.5-23.5T120-160v-560q0-33 23.5-56.5T200-800h40v-40q0-17 11.5-28.5T280-880q17 0 28.5 11.5T320-840v40h320v-40q0-17 11.5-28.5T680-880q17 0 28.5 11.5T720-840v40h40q33 0 56.5 23.5T840-720v260q0 17-11.5 28T800-421q-17 0-28.5-11.5T760-461v-99H200v400h240q17 0 28.5 11.5T480-120q0 17-11.5 28.5T440-80H200Zm0-560h560v-80H200v80Zm0 0v-80 80Z"
    private const val PATH_SETTINGS =
        "M433-80q-27 0-46.5-18T363-142l-9-66q-13-5-24.5-12T307-235l-62 26q-25 11-50 2t-39-32l-47-82q-14-23-8-49t27-43l53-40q-1-7-1-13.5v-27q0-6.5 1-13.5l-53-40q-21-17-27-43t8-49l47-82q14-23 39-32t50 2l62 26q11-8 23-15t24-12l9-66q4-26 23.5-44t46.5-18h94q27 0 46.5 18t23.5 44l9 66q13 5 24.5 12t22.5 15l62-26q25-11 50-2t39 32l47 82q14 23 8 49t-27 43l-53 40q1 7 1 13.5v27q0 6.5-2 13.5l53 40q21 17 27 43t-8 49l-48 82q-14 23-39 32t-50-2l-60-26q-11 8-23 15t-24 12l-9 66q-4 26-23.5 44T527-80h-94Zm7-80h79l14-106q31-8 57.5-23.5T639-327l99 41 39-68-86-65q5-14 7-29.5t2-31.5q0-16-2-31.5t-7-29.5l86-65-39-68-99 42q-22-23-48.5-38.5T533-694l-13-106h-79l-14 106q-31 8-57.5 23.5T321-633l-99-41-39 68 86 64q-5 15-7 30t-2 32q0 16 2 31t7 30l-86 65 39 68 99-42q22 23 48.5 38.5T427-266l13 106Zm42-180q58 0 99-41t41-99q0-58-41-99t-99-41q-59 0-99.5 41T342-480q0 58 40.5 99t99.5 41Zm-2-140Z"
}
