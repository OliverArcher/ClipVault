package com.oliverarcher.clipvault.ui.gallery

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.oliverarcher.clipvault.data.model.CollectedImage
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    onImageClick: (String) -> Unit,
    onSearchClick: () -> Unit,
    onMenuClick: () -> Unit,
    viewModel: GalleryViewModel = hiltViewModel()
) {
    val images by viewModel.images.collectAsStateWithLifecycle()
    val aiPendingCount by viewModel.aiPendingCount.collectAsStateWithLifecycle()
    val aiFailedCount by viewModel.aiFailedCount.collectAsStateWithLifecycle()
    val aiProgress by viewModel.aiProgress.collectAsStateWithLifecycle()
    val localAiProcessingCount by viewModel.localAiProcessingCount.collectAsStateWithLifecycle()
    val aiConfigured by viewModel.aiConfigured.collectAsStateWithLifecycle()
    val localModelStatus by viewModel.localModelStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAiFallbackDialog by remember { mutableStateOf(false) }

    // 侧滑返回
    var backPressTime by remember { mutableStateOf(0L) }
    val snackbarHostState = remember { SnackbarHostState() }
    androidx.activity.compose.BackHandler(enabled = true) {
        if (selectionMode) {
            selectionMode = false
            selectedIds = emptySet()
        } else {
            val now = System.currentTimeMillis()
            if (now - backPressTime < 2000) {
                (context as? android.app.Activity)?.finish()
            } else {
                backPressTime = now
                scope.launch { snackbarHostState.showSnackbar("再按一次退出") }
            }
        }
    }

    Scaffold(
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = { Text("已选 ${selectedIds.size} 张") },
                    navigationIcon = {
                        IconButton(onClick = {
                            selectionMode = false
                            selectedIds = emptySet()
                        }) { Icon(Icons.Filled.Close, contentDescription = "退出多选") }
                    },
                    actions = {
                        IconButton(onClick = {
                            val selected = images.filter { it.id in selectedIds }
                            val uris = selected.mapNotNull { img ->
                                getFileProviderUri(context, img.relativePath)
                            }
                            if (uris.isNotEmpty()) shareImages(context, uris, uris.size > 1)
                        }) { Icon(Icons.Filled.Share, contentDescription = "分享") }

                        IconButton(onClick = {
                            // 多选态下点“移到隐私”：从主页公开里撤走，仅在隐私分类可见。
                            viewModel.moveSelectedToPrivate(selectedIds)
                            selectionMode = false
                            selectedIds = emptySet()
                        }) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(
                                    com.oliverarcher.clipvault.ui.icon.AppIcons.privacyRes
                                ),
                                contentDescription = "移到隐私",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "删除",
                                tint = MaterialTheme.colorScheme.error)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                )
            } else {
                TopAppBar(
                    title = { },
                    navigationIcon = {
                        IconButton(onClick = onMenuClick) {
                            Icon(Icons.Filled.Menu, contentDescription = "菜单")
                        }
                    },
                    actions = {
                        val aiError = aiFailedCount > 0 || (aiPendingCount > 0 && !aiConfigured)
                        // AI 状态统一收敛为 chip：圆角容器 + surfaceContainerHighest 底
                        val aiChipModifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        val aiDoneLabel = "AI 处理中 (${aiProgress.done}/${aiProgress.total})"
                        if (localAiProcessingCount > 0) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                modifier = aiChipModifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(aiDoneLabel, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                        } else if (aiError) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = aiChipModifier
                                    .clickable { showAiFallbackDialog = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Filled.Warning, contentDescription = "AI 处理失败",
                                    tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("AI ${aiFailedCount.coerceAtLeast(aiPendingCount)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error)
                            }
                        } else if (aiPendingCount > 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = aiChipModifier
                                    .clickable { viewModel.processAiQueue() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(aiDoneLabel, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        IconButton(onClick = {
                            viewModel.sync { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(
                                    com.oliverarcher.clipvault.ui.icon.AppIcons.syncRes
                                ),
                                contentDescription = "同步",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            }
        },
        floatingActionButton = {
            if (!selectionMode) {
                FloatingActionButton(
                    onClick = onSearchClick,
                    shape = CircleShape
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "搜索")
                }
            }
        },
        floatingActionButtonPosition = FabPosition.End,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        if (images.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("还没有收藏的图片", style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("从任意 app 分享图片到这里即可收藏", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(
                    start = 2.dp, end = 2.dp,
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding()
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items = images, key = { it.id }) { image ->
                    val isSelected = image.id in selectedIds
                    ImageCard(
                        image = image,
                        selectionMode = selectionMode,
                        isSelected = isSelected,
                        onClick = {
                            if (selectionMode) {
                                selectedIds = if (isSelected) selectedIds - image.id else selectedIds + image.id
                                if (selectedIds.isEmpty()) selectionMode = false
                            } else {
                                onImageClick(image.id)
                            }
                        },
                        onLongClick = {
                            if (!selectionMode) selectionMode = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            selectedIds = selectedIds + image.id
                        }
                    )
                }
            }
        }
    }

    // 进页面自动跑 AI 队列（有积压且配置就绪时；配置异步加载完成后也会触发）
    LaunchedEffect(aiPendingCount > 0, aiConfigured) {
        if (aiPendingCount > 0 && aiConfigured) viewModel.processAiQueue()
    }

    if (showAiFallbackDialog) {
        val localReady = localModelStatus.llmReady && localModelStatus.mmprojReady
        AlertDialog(
            onDismissRequest = { showAiFallbackDialog = false },
            title = { Text("在线 AI 未能完成处理") },
            text = {
                Text(if (localReady)
                    "是否用端侧 MiniCPM-V 依次处理所有尚未打标签的新图片？处理进度会继续显示在右上角。"
                else "端侧模型尚未完整下载，请先到设置中让 LLM 和 mmproj 都就绪。")
            },
            confirmButton = {
                TextButton(
                    enabled = localReady,
                    onClick = {
                        showAiFallbackDialog = false
                        if (!viewModel.processWithLocalAi()) Toast.makeText(context, "端侧模型未就绪", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("端侧处理") }
            },
            dismissButton = { TextButton(onClick = { showAiFallbackDialog = false }) { Text("取消") } }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.deleteImages(selectedIds)
                    selectionMode = false
                    selectedIds = emptySet()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") } },
            title = { Text("删除 ${selectedIds.size} 张图片？") },
            text = { Text("将立即从本地删除；下次手动同步时从云端删除，不可恢复。") }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ImageCard(
    image: CollectedImage,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val absolutePath = remember(image.relativePath) {
        File(context.filesDir, image.relativePath).absolutePath
    }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { onLongClick(); true }
            )
    ) {
        AsyncImage(
            model = absolutePath,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // 选中蒙层：整格 36% primary scrim，一眼可辨
        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.36f))
            )
        }

        if (selectionMode) {
            Box(
                modifier = Modifier
                    .padding(6.dp)
                    .size(24.dp)
                    .align(Alignment.TopStart)
                    .background(
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.scrim.copy(alpha = 0.3f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(Icons.Filled.Check, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

private fun getFileProviderUri(context: android.content.Context, relativePath: String): Uri? {
    return try {
        val file = File(context.filesDir, relativePath)
        if (file.exists()) {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } else null
    } catch (e: Exception) { null }
}

private fun shareImages(context: android.content.Context, uris: List<Uri>, multiple: Boolean) {
    val intent = if (!multiple) {
        Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, uris[0])
        }
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "分享图片"))
}
