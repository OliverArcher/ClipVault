package com.oliverarcher.clipvault.ui.privacy

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.oliverarcher.clipvault.ui.gallery.GalleryViewModel
import java.io.File

/**
 * 隐私目录。视觉与主页一致，仅数据源不同（observePrivate），
 * 且多选只允许「移回主页」，没有 AI chip / 删除按钮。
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PrivacyScreen(
    onImageClick: (String) -> Unit,
    onMenuClick: () -> Unit,
    viewModel: GalleryViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }

    // 复用主页 ViewModel，但只读其私有列表。
    val images = remember { mutableStateOf<List<CollectedImage>>(emptyList()) }
    val privateImages by viewModel.privateImagesForScreen.collectAsStateWithLifecycle()
    LaunchedEffect(privateImages) { images.value = privateImages }

    androidx.activity.compose.BackHandler(enabled = selectionMode) {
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
                            val selected = images.value.filter { it.id in selectedIds }
                            val uris = selected.mapNotNull { getFileProviderUri(context, it.relativePath) }
                            if (uris.isNotEmpty()) shareImages(context, uris, uris.size > 1)
                        }) { Icon(Icons.Filled.Share, contentDescription = "分享") }
                        IconButton(onClick = {
                            // 「移回主页」就是 isPrivate = false；同一个 ViewModel 接口。
                            viewModel.moveSelectedToPublic(selectedIds)
                            selectionMode = false
                            selectedIds = emptySet()
                        }) {
                            Icon(
                                androidx.compose.ui.res.painterResource(
                                    com.oliverarcher.clipvault.ui.icon.AppIcons.galleryRes
                                ),
                                contentDescription = "移回主页"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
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
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            }
        }
    ) { padding ->
        if (images.value.isEmpty()) {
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
                items(items = images.value, key = { it.id }) { image ->
                    val isSelected = image.id in selectedIds
                    PrivacyCard(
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PrivacyCard(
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
            .combinedClickable(onClick = onClick, onLongClick = { onLongClick(); true })
    ) {
        AsyncImage(
            model = absolutePath,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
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
                    Icon(
                        Icons.Filled.Check, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

private fun getFileProviderUri(context: android.content.Context, relativePath: String): Uri? =
    try {
        val file = File(context.filesDir, relativePath)
        if (file.exists()) FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        ) else null
    } catch (e: Exception) { null }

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