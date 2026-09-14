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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.model.CollectedImage
import androidx.compose.foundation.layout.ExperimentalLayoutApi as ExperimentalLayoutApiAlias
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 详情页悬浮顶栏：
 * - 左侧：单圆钮返回（中性 surface 取色：surfaceContainerHigh 底 / onSurface 图标）
 * - 右侧：分享+删除合并胶囊，同色同源 + 标准 elevation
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
            // 状态栏间距由调用方（ImageDetailScreen）用锁定值统一处理，
            // 这里不能再挂 statusBarsPadding()：它是响应式的，状态栏瞬态显隐会让按钮跟着滑动。
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FloatingCircleIconButton(
            iconRes = com.oliverarcher.clipvault.ui.icon.AppIcons.backRes,
            contentDescription = "返回",
            onClick = onBack
        )

        Spacer(modifier = Modifier.weight(1f))

        if (hasImage) {
            CombinedCapsuleBar(
                actions = listOf(
                    CapsuleAction(com.oliverarcher.clipvault.ui.icon.AppIcons.shareRes, "分享", onShare),
                    CapsuleAction(com.oliverarcher.clipvault.ui.icon.AppIcons.deleteRes, "删除", onDelete)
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

/**
 * 合并胶囊：中性 surface 取色（方案 B）——工具按钮不抢强调色，
 * surfaceContainerHigh 是 neutral 调色板，无色相漂移，深浅色自动适配
 */
@Composable
private fun CombinedCapsuleBar(actions: List<CapsuleAction>) {
    val shape = RoundedCornerShape(50)
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    val onContainer = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .shadow(elevation = 6.dp, shape = shape, clip = false)
            .clip(shape)
            .background(container)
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
                    painter = androidx.compose.ui.res.painterResource(action.iconRes),
                    contentDescription = action.contentDescription,
                    tint = onContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * 详情页返回圆按钮：中性 surface 取色（方案 B），与胶囊同源
 */
@Composable
private fun FloatingCircleIconButton(
    iconRes: Int,
    contentDescription: String,
    size: Dp = 40.dp,
    onClick: () -> Unit
) {
    val shape = CircleShape
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    val onContainer = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(size)
            .shadow(elevation = 6.dp, shape = shape, clip = false)
            .clip(shape)
            .background(container)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = androidx.compose.ui.res.painterResource(iconRes),
            contentDescription = contentDescription,
            tint = onContainer,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * 底部属性栏：贴底、整体高度由 progress 决定；图片区高度 = 总高 - 收起高度
 *
 * progress: 1f 展开 / 0f 收起。带 transition。
 */
@OptIn(ExperimentalLayoutApiAlias::class)
@Composable
fun DetailBottomPanel(
    img: CollectedImage?,
    context: android.content.Context,
    progress: Float,
    editable: Boolean = false,
    onTagsChange: (List<String>) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val clamped = progress.coerceIn(0f, 1f)
    // 全部走 colorScheme，不再硬编码分叉深浅色
    val barBg = MaterialTheme.colorScheme.surfaceContainer
    val subtle = MaterialTheme.colorScheme.onSurfaceVariant

    // 展开后才进入可编辑态，编辑中可变状态
    val imgId = img?.id ?: ""
    var draftTags by remember(imgId, editable) { mutableStateOf(img?.tags ?: emptyList()) }
    // 面板重新展开且不是编辑态时，同步重置为最新值
    LaunchedEffect(img?.tags, editable) {
        if (!editable) draftTags = img?.tags ?: emptyList()
    }
    var adding by remember(imgId) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .background(barBg)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (img == null) return@Column

        val curFile = File(context.filesDir, img.relativePath)
        val localPath = curFile.absolutePath
        val fileSize = remember(img.relativePath) {
            com.oliverarcher.clipvault.util.FileUtils.getFileSize(localPath)
        }
        val dimensions = remember(img.relativePath) {
            com.oliverarcher.clipvault.util.FileUtils.getImageDimensions(localPath)
        }

        val dateFormat = SimpleDateFormat("yyyy-MM-dd EEE HH:mm", Locale.CHINA)
        Text(
            dateFormat.format(Date(img.collectedAt)),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        if (clamped > 0.05f) {
            Text(
                text = localPath,
                style = MaterialTheme.typography.bodySmall,
                color = subtle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val typeStr = com.oliverarcher.clipvault.util.FileUtils.inferType(img.originalName)
            val sizeStr = formatFileSize(fileSize)
            val resStr = dimensions?.let { "${it.first}×${it.second}" } ?: ""
            Text(
                text = listOf(typeStr, "$sizeStr $resStr").filter { it.isNotBlank() }.joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = subtle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // 标签区：面板收起时只读（progress 低）都不渲染 chips；展开时可编辑
            val showChips = clamped > 0.5f
            if (showChips) {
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
                        existing = draftTags,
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
                AiStatus.FAILED ->
                    Text("AI 分析失败", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
        Text("+ 添加", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddTagInlineInput(
    existing: List<String>,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        androidx.compose.material3.TextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text("新标签", style = MaterialTheme.typography.labelMedium) },
            singleLine = true,
            shape = com.oliverarcher.clipvault.ui.theme.ClipVaultTextFieldShape,
            colors = com.oliverarcher.clipvault.ui.theme.clipVaultTextFieldColors(),
            modifier = Modifier.weight(1f)
        )
        androidx.compose.material3.TextButton(onClick = onCancel) { Text("取消") }
        androidx.compose.material3.TextButton(
            onClick = { onConfirm(text.trim()) }
        ) { Text("添加") }
    }
}

/**
 * 收起态高度（高度几乎只剩一行日期），与 progress 相乘得到实际高度
 */
val COLLAPSED_PANEL_HEIGHT: Dp = 56.dp

private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
    bytes >= 1_000 -> String.format(Locale.US, "%.0f KB", bytes / 1_000.0)
    else -> "$bytes B"
}