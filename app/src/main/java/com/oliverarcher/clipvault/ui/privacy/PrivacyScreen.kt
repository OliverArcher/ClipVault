package com.oliverarcher.clipvault.ui.privacy

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/**
 * 隐私目录。视觉与主页一致，仅数据源不同（observePrivate），
 * 使用独立的 PrivacyViewModel，避免切入时触发主页初始化副作用。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(
    onImageClick: (String) -> Unit,
    onMenuClick: () -> Unit,
    viewModel: PrivacyViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }

    val images by viewModel.images.collectAsStateWithLifecycle()

    BackHandler(enabled = selectionMode) {
        selectionMode = false
        selectedIds = emptySet()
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
                            val uris = selected.mapNotNull { getFileProviderUri(context, it.relativePath) }
                            shareImages(context, uris)
                        }) { Icon(Icons.Filled.Share, contentDescription = "分享") }
                        IconButton(onClick = {
                            viewModel.moveSelectedToPublic(selectedIds)
                            selectionMode = false
                            selectedIds = emptySet()
                        }) {
                            Icon(
                                painter = painterResource(AppIcons.galleryRes),
                                contentDescription = "移回主页"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.82f)
                    )
                )
            } else {
                TopAppBar(
                    title = { Text("隐私", style = MaterialTheme.typography.titleMedium) },
                    navigationIcon = {
                        IconButton(onClick = onMenuClick) {
                            Icon(Icons.Filled.Menu, contentDescription = "菜单")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f)
                    )
                )
            }
        }
    ) { padding ->
        if (images.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "还没有隐私图片",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
}
