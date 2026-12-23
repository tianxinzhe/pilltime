package com.alex.pilltime.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.alex.pilltime.R
import com.alex.pilltime.ui.theme.PillTimeTheme
import java.time.LocalTime

/** 滚轮每一格的高度；5 格可见，正中间那格就是当前值。 */
private val WHEEL_ITEM_HEIGHT = 52.dp
private const val WHEEL_VISIBLE_COUNT = 5
private const val HOUR_COUNT = 24
private const val MINUTE_COUNT = 60

/**
 * 滚轮式时间选择：左边一列小时、右边一列分钟，上下滑到中间那条高亮即选中。
 *
 * 两处选时间共用（设置页的饭点 / 静默时段、计划编辑页的固定时刻）。
 * 不用系统或 Material 的拨盘：拨盘要按住指针在小圆盘上找角度，手指粗一点就点偏；
 * 滚轮只上下滑一列数字，和微信、iOS 选时间一样，老人上手更顺。
 *
 * 小时与分钟都固定用 24 小时制（00–23 / 00–59），不跟系统跑 12/24 切换：
 * 同一个「早饭快到了」在 App 里就只该有一种写法，也不用心算下午 1 点到底是 13 还是 1。
 */
@Composable
fun TimeWheelPickerDialog(
    title: String,
    initial: LocalTime,
    onConfirm: (LocalTime) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        TimeWheelPanel(
            title = title,
            initial = initial,
            onConfirm = onConfirm,
            onDismiss = onDismiss
        )
    }
}

/** 弹窗内容本体单独拆出，方便直接预览（Dialog 里的东西预览不渲染）。 */
@Composable
internal fun TimeWheelPanel(
    title: String,
    initial: LocalTime,
    onConfirm: (LocalTime) -> Unit,
    onDismiss: () -> Unit
) {
    // 初始位置就是当前值，不用先滑到那儿
    val hourState = rememberLazyListState(
        initialFirstVisibleItemIndex = initial.hour.coerceIn(0, HOUR_COUNT - 1)
    )
    val minuteState = rememberLazyListState(
        initialFirstVisibleItemIndex = initial.minute.coerceIn(0, MINUTE_COUNT - 1)
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Box(contentAlignment = Alignment.Center) {
                // 选中条：横跨两列，滚轮从这条里面穿过
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(WHEEL_ITEM_HEIGHT)
                        .background(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(12.dp)
                        )
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WheelColumn(state = hourState, count = HOUR_COUNT) { hour ->
                        hour.toString().padStart(2, '0')
                    }
                    Text(
                        text = ":",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    WheelColumn(state = minuteState, count = MINUTE_COUNT) { minute ->
                        minute.toString().padStart(2, '0')
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.common_cancel))
                }
                TextButton(
                    onClick = {
                        onConfirm(
                            LocalTime.of(
                                hourState.firstVisibleItemIndex
                                    .coerceIn(0, HOUR_COUNT - 1),
                                minuteState.firstVisibleItemIndex
                                    .coerceIn(0, MINUTE_COUNT - 1)
                            )
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.common_ok))
                }
            }
        }
    }
}

/** 预览：看选中条、两列对齐与 12 小时制标签是否拥挤。 */
@Preview(showBackground = true, locale = "zh-rCN", widthDp = 360)
@Composable
private fun TimeWheelPanelPreview() {
    PillTimeTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            TimeWheelPanel(
                title = "选择时间",
                initial = LocalTime.of(8, 30),
                onConfirm = {},
                onDismiss = {}
            )
        }
    }
}

/** 一列滚轮：上下各留一半的空白，使首尾的数字也能滑到正中间。 */
@Composable
private fun WheelColumn(
    state: LazyListState,
    count: Int,
    label: (Int) -> String
) {
    // firstVisibleItemIndex 就是正中间那一格：contentPadding 让下标 0 一开始就落在中间
    val selected = state.firstVisibleItemIndex.coerceIn(0, count - 1)

    LazyColumn(
        state = state,
        flingBehavior = rememberSnapFlingBehavior(state),
        modifier = Modifier
            .width(112.dp)
            .height(WHEEL_ITEM_HEIGHT * WHEEL_VISIBLE_COUNT),
        contentPadding = PaddingValues(
            vertical = WHEEL_ITEM_HEIGHT * (WHEEL_VISIBLE_COUNT / 2)
        ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(count) { index ->
            val isSelected = index == selected
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(WHEEL_ITEM_HEIGHT),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label(index),
                    style = if (isSelected) {
                        MaterialTheme.typography.headlineSmall
                    } else {
                        MaterialTheme.typography.bodyLarge
                    },
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1
                )
            }
        }
    }
}
