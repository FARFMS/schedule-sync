package com.schedulesync.app.design

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

/**
 * 统一卡片底座：`bgCard` 底 + R-lg 圆角。
 *
 * [elevation] 默认 [SchedulesyncDefaults.Elevation.Content]（0dp，既有调用方逐字不变）；
 * 详情卡按 §3.8.1 传 [SchedulesyncDefaults.Elevation.Floating]（8dp）以坐实「浮层」高度差。
 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    elevation: Dp = SchedulesyncDefaults.Elevation.Content,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(SchedulesyncDefaults.CornerCard),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation),
        content = { Column(content = content) },
    )
}
