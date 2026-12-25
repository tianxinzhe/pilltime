package com.alex.pilltime.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alex.pilltime.ui.profile.ActiveProfileChip

/**
 * 五个主页面共用的顶栏：左侧页面标题，右侧固定顺序「线性图标操作 + 用药人胶囊」。
 * 标题字号字重、图标样式、胶囊位置全页统一；无操作的页面（今日/设置）不传 action。
 */
@Composable
fun AppTopBar(
    title: String,
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
    actionIcon: ImageVector? = null,
    actionPainter: Painter? = null,
    actionDescription: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (onAction != null) {
            IconButton(onClick = onAction) {
                when {
                    actionPainter != null -> Icon(
                        painter = actionPainter,
                        contentDescription = actionDescription,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    actionIcon != null -> Icon(
                        imageVector = actionIcon,
                        contentDescription = actionDescription,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        ActiveProfileChip(onClick = onProfile)
    }
}
