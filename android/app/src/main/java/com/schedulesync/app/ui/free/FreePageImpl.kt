package com.schedulesync.app.ui.free

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.AppCard

/**
 * 今日空闲页（spec 5.3 页面②）：顶中性摘要 + 5 节次段逐行「有课/空闲」。
 * 数据由 Task 11 宿主下传（courses/teachingWeek）；全部文案出自 [FreeText]，不发明第二来源。
 */
@Composable
fun FreePageImpl(
    courses: List<CourseEntity>,
    teachingWeek: Int,
    dow: Int,
    modifier: Modifier = Modifier,
) {
    val status = remember(courses, teachingWeek, dow) {
        segmentStatus(Periods.Segments, courses, teachingWeek, dow)
    }
    val freeCount = status.count { !it.second }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            FreeText.summary(freeCount),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        for ((seg, busy) in status) {
            val names = if (busy) {
                coursesIn(seg, courses, teachingWeek, dow).map { it.name }.joinToString("、")
            } else ""
            AppCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        seg.title,
                        style = MaterialTheme.typography.bodyLarge,
                        // 空闲行中性灰字（简报行样式）；有课行常规字色
                        color = if (busy) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (busy) {
                            Text(
                                names,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.End,
                                modifier = Modifier.widthIn(max = 170.dp),
                            )
                        }
                        // 状态徽标：空闲=中性 surfaceVariant，有课=primary.copy(0.12)
                        Text(
                            FreeText.detail(busy),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (busy) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (busy) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                )
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}
