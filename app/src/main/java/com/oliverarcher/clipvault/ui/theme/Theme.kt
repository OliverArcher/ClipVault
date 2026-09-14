package com.oliverarcher.clipvault.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// 深色：显式固定色板（不随壁纸漂移，分层可控）
// 背景不纯黑——纯黑上阴影与 surface 分层全部失效
// 五级 surfaceContainer 高度：Lowest → Highest 逐级提亮
private val FixedDark = darkColorScheme(
    primary = Color(0xFF9ECAFF),
    onPrimary = Color(0xFF003258),
    primaryContainer = Color(0xFF00497D),
    onPrimaryContainer = Color(0xFFD1E4FF),
    secondary = Color(0xFFBEC6DC),
    onSecondary = Color(0xFF283041),
    background = Color(0xFF0E0E11),
    onBackground = Color(0xFFE3E2E6),
    surface = Color(0xFF0E0E11),
    onSurface = Color(0xFFE3E2E6),
    surfaceVariant = Color(0xFF46464F),
    onSurfaceVariant = Color(0xFFC6C5D0),
    surfaceContainerLowest = Color(0xFF0A0A0D),
    surfaceContainerLow = Color(0xFF141418),
    surfaceContainer = Color(0xFF1A1A1F),
    surfaceContainerHigh = Color(0xFF222228),
    surfaceContainerHighest = Color(0xFF2B2B32),
)

@Composable
fun ClipVaultTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    // 浅色：Material You 动态取色（壁纸同源）
    // 深色：固定灰黑色板——动态取色在深色下基本退化成不可控的灰，
    // 改为显式固定后分层与对比度都可调
    val colorScheme = if (darkTheme) {
        FixedDark
    } else {
        dynamicLightColorScheme(context)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
