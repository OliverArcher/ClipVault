package com.oliverarcher.clipvault.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.ui.icon.AppIcons
import com.oliverarcher.clipvault.ui.theme.ClipVaultTextFieldShape
import com.oliverarcher.clipvault.ui.theme.clipVaultTextFieldColors
import com.oliverarcher.clipvault.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 详情页悬浮顶栏：
 * - 左侧：单圆钮返回
 * - 右侧：分享 + 删除合并胶囊
 */
@Composable
fun DetailTopBar(
    onBack: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    hasImage: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FloatingCircleIconButton(
            iconRes = AppIcons.backRes,
            contentDescription = "返回",
            onClick = onBack
        )

        Spacer(modifier = Modifier.weight(1f))

        if (hasImage) {
            CombinedCapsuleBar(
                actions = listOf(
                    CapsuleAction(AppIcons.shareRes, "分享", onShare),
                    CapsuleAction(AppIcons.deleteRes, "删除", onDelete)
                )
            )
        }
    }
}

private data class CapsuleAction(
    val iconRes: Int,
    val contentDescription: String,
    val onClick: () -> Unit
)

@Composable
private fun CombinedCapsuleBar(actions: List<CapsuleAction>) {
    val shape = RoundedCornerShape(50)
    val container = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
    val onContainer = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .clip(shape)
            .background(container)
            .border(0.75.dp, borderColor, shape)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        actions.forEach { action ->
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = action.onClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(action.iconRes),
                    contentDescription = action.contentDescription,
                    tint = onContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun FloatingCircleIconButton(
    iconRes: Int,
    contentDescription: String,
    size: Dp = 40.dp,
    onClick: () -> Unit
) {
    val shape = CircleShape
    val container = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
    val onContainer = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(container)
            .border(0.75.dp, borderColor, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = onContainer,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * 底部详情卡片：默认完全隐藏（progress = 0f），上滑跟手展开，下滑跟手隐藏。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailBottomPanel(
    img: CollectedImage?,
    context: android.content.Context,
    progress: Float,
    editable: Boolean = false,
    onTagsChange: (List<String>) -> Unit = {},
    onRetryAi: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val clamped = progress.coerceIn(0f, 1f)
    val barBg = MaterialTheme.colorScheme.surfaceContainer
    val subtle = MaterialTheme.colorScheme.onSurfaceVariant

    val imgId = img?.id ?: ""
    var draftTags by remember(imgId, editable) { mutableStateOf(img?.tags ?: emptyList()) }
    LaunchedEffect(img?.tags, editable) {
        if (!editable) draftTags = img?.tags ?: emptyList()
    }
    var adding by remember(imgId) { mutableStateOf(false) }

    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd EEE HH:mm", Locale.CHINA) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .background(barBg)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 顶部拖拽条，提示可下拉隐藏
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(subtle.copy(alpha = 0.35f))
            )
        }

        if (img == null) return@Column

        val localPath = remember(img.relativePath) {
            File(context.filesDir, img.relativePath).absolutePath
        }
        val fileSize by produceState<Long?>(initialValue = null, key1 = localPath) {
            value = withContext(Dispatchers.IO) { FileUtils.getFileSize(localPath) }
        }
        val dimensions by produceState<Pair<Int, Int>?>(initialValue = null, key1 = localPath) {
            value = withContext(Dispatchers.IO) { FileUtils.getImageDimensions(localPath) }
        }

        Text(
            dateFormat.format(Date(img.collectedAt)),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        if (clamped > 0.08f) {
            Text(
                text = localPath,
                style = MaterialTheme.typography.bodySmall,
                color = subtle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val typeStr = FileUtils.inferType(img.originalName)
            val sizeStr = fileSize?.let { formatFileSize(it) } ?: ""
            val resStr = dimensions?.let { "${it.first}×${it.second}" } ?: ""
            Text(
                text = listOf(typeStr, listOf(sizeStr, resStr).filter { it.isNotBlank() }.joinToString(" "))
                    .filter { it.isNotBlank() }
                    .joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = subtle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (clamped > 0.35f) {
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    draftTags.forEach { tag ->
                        RemovableTag(
                            text = tag,
                            editable = editable,
                            subtle = subtle,
                            onRemove = {
                                val newTags = draftTags - tag
                                draftTags = newTags
                                onTagsChange(newTags)
                            }
                        )
                    }
                    if (editable) {
                        AddTagChip(onClick = { adding = true })
                    }
                }
                if (adding) {
                    Spacer(modifier = Modifier.height(6.dp))
                    AddTagInlineInput(
                        onConfirm = { tag ->
                            if (tag.isNotBlank() && tag !in draftTags) {
                                val newTags = draftTags + tag
                                draftTags = newTags
                                onTagsChange(newTags)
                            }
                            adding = false
                        },
                        onCancel = { adding = false }
                    )
                }
            }

            when (img.aiStatus) {
                AiStatus.PENDING, AiStatus.PROCESSING ->
                    Text("AI 分析处理中…", style = MaterialTheme.typography.bodySmall, color = subtle)
                AiStatus.FAILED -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val reason = img.aiError?.takeIf { it.isNotBlank() }?.let { "：$it" } ?: ""
                        Text(
                            text = "AI 分析失败$reason",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .clickable(onClick = onRetryAi)
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text(
                                "点击重试",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun RemovableTag(
    text: String,
    editable: Boolean,
    subtle: Color,
    onRemove: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .clickable(enabled = editable, onClick = onRemove)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.labelSmall, color = subtle)
            if (editable) {
                Spacer(modifier = Modifier.size(4.dp))
                Text("×", style = MaterialTheme.typography.labelMedium, color = subtle)
            }
        }
    }
}

@Composable
private fun AddTagChip(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Transparent)
            .clickable(onClick = onClick)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            "+ 添加",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AddTagInlineInput(
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text("新标签", style = MaterialTheme.typography.labelMedium) },
            singleLine = true,
            shape = ClipVaultTextFieldShape,
            colors = clipVaultTextFieldColors(),
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onCancel) { Text("取消") }
        TextButton(onClick = { onConfirm(text.trim()) }) { Text("添加") }
    }
}

private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
    bytes >= 1_000 -> String.format(Locale.US, "%.0f KB", bytes / 1_000.0)
    else -> "$bytes B"
}
