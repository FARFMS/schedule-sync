package com.schedulesync.app.ui.free

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.data.Periods
import com.schedulesync.app.design.AppCard
import com.schedulesync.app.design.LocalDesignTokens
import com.schedulesync.app.design.SchedulesyncDefaults

/** 双线索圆点的断言 tag（§3.4 第 1 点：有课=实心 themeA、空闲=空心；FreePageComposeTest 消费）。 */
internal const val FreeDotBusyTag = "free_dot_busy"
internal const val FreeDotFreeTag = "free_dot_free"

/**
 * 今日空闲页（spec 5.3 页面②）：顶中性摘要 + 5 节次段逐行「有课/空闲」。
 * 数据由 Task 11 宿主下传（courses/teachingWeek）；全部文案出自 [FreeText]，不发明第二来源。
 *
 * T-12 §3.4：
 * - 摘要 `headlineSmall`（24sp，空闲页的「观点」）、段标题 `titleSmall`、课名 `bodySmall`；
 * - 文字色全走 token——A-09：空闲段/课名原 `alpha` 灰字改 `textSecondary`
 *   （亮 5.23:1 / 暗 6.61:1，双主题 ≥4.5）；
 * - 段状态双线索：左端**空心圆点=空闲 / 实心 themeA 圆点=有课**，不靠灰度单传（A-18 同源规则）；
 * - 卡片 `AppCard` 底座（R-lg 20dp）+ 内距 `Space.M`（16dp，§2.3 M 级）。
 */
@Composable
fun FreePageImpl(
    courses: List<CourseEntity>,
    teachingWeek: Int,
    dow: Int,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalDesignTokens.current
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
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        for ((seg, busy) in status) {
            val names = if (busy) {
                coursesIn(seg, courses, teachingWeek, dow).map { it.name }.joinToString("、")
            } else ""
            AppCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(SchedulesyncDefaults.Space.M),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.S),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SegmentDot(busy)
                        Text(
                            seg.title,
                            style = MaterialTheme.typography.titleSmall,
                            // A-09：空闲段 textSecondary（token 档位），有课段 textPrimary——不再 alpha 碰运气
                            color = if (busy) tokens.textPrimary else tokens.textSecondary,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(SchedulesyncDefaults.Space.S),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (busy) {
                            Text(
                                names,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary,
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

/**
 * 段状态双线索（§3.4 第 1 点 / A-18 同源规则「不靠单一颜色/灰度传信息」）：
 * 有课 = 实心 themeA 圆点（形状实心 + 主题色），空闲 = 空心圆点（形状空心 + textSecondary 描边）。
 */
@Composable
private fun SegmentDot(busy: Boolean) {
    val tokens = LocalDesignTokens.current
    Box(
        Modifier
            .size(SchedulesyncDefaults.Space.S)
            .then(
                if (busy) Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
                else Modifier.border(1.5.dp, tokens.textSecondary, CircleShape),
            )
            .testTag(if (busy) FreeDotBusyTag else FreeDotFreeTag),
    )
}
