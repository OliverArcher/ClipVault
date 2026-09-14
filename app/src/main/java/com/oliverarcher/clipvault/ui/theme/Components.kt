package com.oliverarcher.clipvault.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 全 App 统一的文本框样式：圆角填充、无描边、无底部指示线。
 * 替代 OutlinedTextField 的方正描边盒，搜索页 / 设置页 / 详情页共用。
 * 容器取 surfaceContainerHigh（中性高度色），深浅色自动适配。
 */
val ClipVaultTextFieldShape = RoundedCornerShape(24.dp)

@Composable
fun clipVaultTextFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    errorIndicatorColor = Color.Transparent,
)
