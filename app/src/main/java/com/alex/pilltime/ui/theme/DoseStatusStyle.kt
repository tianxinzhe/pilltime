package com.alex.pilltime.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.alex.pilltime.domain.model.DoseStatus

/**
 * 一种服药状态在界面上的配色：底色、文字色、可选的描边，以及用作图例圆点的 [accent]。
 * [border] 为 null 表示实底 chip，否则是描边 chip（底色透明）。
 */
data class DoseStatusStyle(
    val container: Color,
    val content: Color,
    val border: Color? = null,
    val accent: Color = content
)

/**
 * 状态配色沿用 Stitch 设计稿的语义：已服用绿、待服用琥珀、未确认红、记不清青、
 * 已跳过与待确认为灰。绿色、红色、青色走主题色，琥珀是主题里没有的，单独定义并区分深浅色。
 */
@Composable
fun doseStatusStyle(status: DoseStatus): DoseStatusStyle {
    val scheme = MaterialTheme.colorScheme
    return when (status) {
        DoseStatus.TAKEN ->
            DoseStatusStyle(scheme.primary.copy(alpha = 0.14f), scheme.primary)

        DoseStatus.DUE -> if (isSystemInDarkTheme()) {
            DoseStatusStyle(Color(0xFF4A2E00), Color(0xFFFFD591), accent = Color(0xFFFFB77D))
        } else {
            DoseStatusStyle(Color(0xFFFFF1C2), Color(0xFF8A4B00), accent = Color(0xFFD97706))
        }

        DoseStatus.MISSED ->
            DoseStatusStyle(scheme.errorContainer, scheme.onErrorContainer)

        DoseStatus.UNCERTAIN ->
            DoseStatusStyle(scheme.tertiaryContainer, scheme.onTertiaryContainer)

        DoseStatus.SKIPPED ->
            DoseStatusStyle(Color.Transparent, scheme.onSurfaceVariant, scheme.outlineVariant)

        DoseStatus.PENDING ->
            DoseStatusStyle(scheme.surfaceContainerHigh, scheme.onSurfaceVariant)
    }
}
