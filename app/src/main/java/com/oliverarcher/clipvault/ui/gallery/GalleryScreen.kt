package com.oliverarcher.clipvault.ui.gallery

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oliverarcher.clipvault.ui.common.ImageGridCard
import com.oliverarcher.clipvault.ui.common.getFileProviderUri
import com.oliverarcher.clipvault.ui.common.shareImages
import com.oliverarcher.clipvault.ui.icon.AppIcons
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    onImageClick: (String) -> Unit,
    onSearchClick: () -> Unit,
    onMenuClick: () -> Unit,
    onNavigateToSettings: () -> Unit,
    viewModel: GalleryViewModel = hiltViewModel()
) {
    val images by viewModel.images.collectAsStateWithLifecycle()
    val aiPendingCount by viewModel.aiPendingCount.collectAsStateWithLifecycle()
    val aiFailedCount by viewModel.aiFailedCount.collectAsStateWithLifecycle()
    val lastAiError by viewModel.lastAiError.collectAsStateWithLifecycle()
    val aiProgress by viewModel.aiProgress.collectAsStateWithLifecycle()
    val aiConfigured by viewModel.aiConfigured.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAiRetryDialog by remember { mutableStateOf(false) }

    var backPressTime by remember { mutableLongStateOf(0L) }
    val snackbarHostState = remember { SnackbarHostState() }
    BackHandler(enabled = true) {
        if (selectionMode) {
            selectionMode = false
            selectedIds = emptySet()
        } else {
            val now = System.currentTimeMillis()
            if (now - backPressTime < 2000) {
                (context as? Activity)?.finish()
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
                            shareImages(context, uris)
                        }) { Icon(Icons.Filled.Share, contentDescription = "分享") }

                        IconButton(onClick = {
                            viewModel.moveSelectedToPrivate(selectedIds)
                            selectionMode = false
                            selectedIds = emptySet()
                        }) {
                            Icon(
                                painter = painterResource(AppIcons.privacyRes),
                                contentDescription = "移到隐私",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "删除",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.82f)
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
                        val aiChipModifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.78f))
                        val isRunning = aiProgress.total > 0
                        val aiError = aiFailedCount > 0 || (aiPendingCount > 0 && !aiConfigured)

                        if (isRunning) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = aiChipModifier
                                    .clickable { viewModel.processAiQueue() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "AI 处理中 (${aiProgress.done}/${aiProgress.total})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else if (aiError) {
                            val label = if (!aiConfigured) "AI 未配置" else "AI 失败 $aiFailedCount"
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = aiChipModifier
                                    .clickable { showAiRetryDialog = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Warning,
                                    contentDescription = label,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        } else if (aiPendingCount > 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = aiChipModifier
                                    .clickable { viewModel.processAiQueue() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "AI 等待中 ($aiPendingCount)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = {
                            viewModel.sync { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(
                                painter = painterResource(AppIcons.syncRes),
                                contentDescription = "同步",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f)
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
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "还没有收藏的图片",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "从任意 app 分享图片到这里即可收藏",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                    ImageGridCard(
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

    if (showAiRetryDialog) {
        if (!aiConfigured) {
            AlertDialog(
                onDismissRequest = { showAiRetryDialog = false },
                title = { Text("云端 AI 未配置") },
                text = { Text("请先在设置中填写 API 地址、Key 和模型名称，保存后会自动识别待处理图片。") },
                confirmButton = {
                    TextButton(onClick = {
                        showAiRetryDialog = false
                        onNavigateToSettings()
                    }) { Text("去设置") }
                },
                dismissButton = {
                    TextButton(onClick = { showAiRetryDialog = false }) { Text("取消") }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = { showAiRetryDialog = false },
                title = { Text("云端 AI 识别失败") },
                text = {
                    val detail = lastAiError?.takeIf { it.isNotBlank() }?.let { "\n最近原因：$it" } ?: ""
                    Text("当前有 $aiFailedCount 张图片识别失败，是否重新提交云端识别？$detail")
                },
                confirmButton = {
                    TextButton(onClick = {
                        showAiRetryDialog = false
                        viewModel.retryFailedAi()
                    }) { Text("重试全部") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            showAiRetryDialog = false
                            onNavigateToSettings()
                        }) { Text("去设置") }
                        TextButton(onClick = { showAiRetryDialog = false }) { Text("取消") }
                    }
                }
            )
        }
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
