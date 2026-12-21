package com.alex.pilltime.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 整张色板都由绿色种子 #2E7D32 派生（低彩度中性变体）。
 *
 * 之前只手动指定了 primary/secondary/tertiary 三个色，剩下的容器色回落到了
 * Material3 默认的紫/粉基线，页面上就出现了「淡紫 chip + 粉红徽章 + 手挑绿」的混色。
 * 这里把容器色、表面层、描边一次性填全，绿色只用于主操作与选中态。
 */
private val LightColors = lightColorScheme(
    primary = Color(0xFF2E7D32),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFA8F2A4),
    onPrimaryContainer = Color(0xFF002204),

    secondary = Color(0xFF52634F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD5E8CF),
    onSecondaryContainer = Color(0xFF101F10),

    tertiary = Color(0xFF38656A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFBCEBF0),
    onTertiaryContainer = Color(0xFF002023),

    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),

    background = Color(0xFFFCF9F7),
    onBackground = Color(0xFF1B1C1A),
    surface = Color(0xFFFCF9F7),
    onSurface = Color(0xFF1B1C1A),
    surfaceVariant = Color(0xFFDEE5DA),
    onSurfaceVariant = Color(0xFF43483F),

    outline = Color(0xFF74796D),
    outlineVariant = Color(0xFFC4C8BE),

    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F3F0),
    surfaceContainer = Color(0xFFF0EDEA),
    surfaceContainerHigh = Color(0xFFEAE8E4),
    surfaceContainerHighest = Color(0xFFE5E2DE),

    inverseSurface = Color(0xFF30312E),
    inverseOnSurface = Color(0xFFF3F0ED)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7CD97B),
    onPrimary = Color(0xFF003909),
    primaryContainer = Color(0xFF115012),
    onPrimaryContainer = Color(0xFF98F697),

    secondary = Color(0xFFB9CCB4),
    onSecondary = Color(0xFF243424),
    secondaryContainer = Color(0xFF3A4B38),
    onSecondaryContainer = Color(0xFFD5E8CF),

    tertiary = Color(0xFFA0CFD3),
    onTertiary = Color(0xFF003739),
    tertiaryContainer = Color(0xFF1F4A4F),
    onTertiaryContainer = Color(0xFFBCEBF0),

    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),

    background = Color(0xFF1A1C19),
    onBackground = Color(0xFFE2E3DD),
    surface = Color(0xFF1A1C19),
    onSurface = Color(0xFFE2E3DD),
    surfaceVariant = Color(0xFF43483F),
    onSurfaceVariant = Color(0xFFC4C8BE),

    outline = Color(0xFF8E9286),
    outlineVariant = Color(0xFF43483F),

    surfaceContainerLowest = Color(0xFF121410),
    surfaceContainerLow = Color(0xFF1F211E),
    surfaceContainer = Color(0xFF232522),
    surfaceContainerHigh = Color(0xFF2D2F2C),
    surfaceContainerHighest = Color(0xFF383A36),

    inverseSurface = Color(0xFFE2E3DD),
    inverseOnSurface = Color(0xFF30312E)
)

/**
 * 面向上年纪用户的字号：比 Material3 默认整体抬一档。
 *
 * 默认排版是按 20–40 岁设计的（正文 16sp、辅助 12sp），实测对 65+ 偏小。
 * 这里只覆盖实际用到的档位，其余仍走 Material3 默认值。
 * 行高同步放大，避免字号变大后行距被压缩、一片字糊在一起。
 */
private val ElderTypography = Typography(
    // 页面大标题、今日日期
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        letterSpacing = 0.sp
    ),
    // AppBar 标题
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp
    ),
    // 时刻、分组小标题
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.1.sp
    ),
    // 药名、正文
    bodyLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.2.sp
    ),
    // 剂量、规格、规则整句
    bodyMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.2.sp
    ),
    // 提示、辅助说明
    bodySmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.3.sp
    ),
    // 按钮文字
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.1.sp
    ),
    // 状态 chip
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.3.sp
    ),
    // 底部导航、默认/自定义角标
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp
    )
)

@Composable
fun PillTimeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    // 保持简单：暂不启用动态取色
    val colorScheme = if (darkTheme) DarkColors else LightColors

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ElderTypography,
        content = content
    )
}