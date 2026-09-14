package com.oliverarcher.clipvault.ui

import android.Manifest
import android.content.ClipDescription
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import com.oliverarcher.clipvault.ai.AiProcessingService
import com.oliverarcher.clipvault.intake.ImageImporter
import com.oliverarcher.clipvault.ui.navigation.AppNavigation
import com.oliverarcher.clipvault.ui.theme.ClipVaultTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalFoundationApi::class)
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var imageImporter: ImageImporter

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 结果不影响功能 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClipVaultTheme {
                val scope = rememberCoroutineScope()
                val dropTarget = remember {
                    object : DragAndDropTarget {
                        override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                            val androidEvent = event.toAndroidDragEvent()
                            val clipData = androidEvent.clipData ?: return false
                            val uris = (0 until clipData.itemCount)
                                .mapNotNull { clipData.getItemAt(it).uri }
                            if (uris.isEmpty()) return false

                            // 跨应用 content:// URI 的临时读取授权。复制完成后立即释放。
                            val permission = requestDragAndDropPermissions(androidEvent)
                            scope.launch {
                                try {
                                    val result = imageImporter.importUris(uris)
                                    if (result.saved > 0) AiProcessingService.start(this@MainActivity)
                                    val message = buildString {
                                        if (result.saved > 0) append("已收藏 ${result.saved} 张图片")
                                        if (result.duplicates > 0) {
                                            if (isNotEmpty()) append("，")
                                            append("跳过 ${result.duplicates} 张重复")
                                        }
                                        if (result.failed > 0) {
                                            if (isNotEmpty()) append("，")
                                            append("失败 ${result.failed} 张")
                                        }
                                        if (isEmpty()) append("未找到可导入图片")
                                    }
                                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
                                } finally {
                                    permission?.release()
                                }
                            }
                            return true
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .dragAndDropTarget(
                            shouldStartDragAndDrop = { event ->
                                event.mimeTypes().any { mime ->
                                    mime == ClipDescription.MIMETYPE_TEXT_URILIST ||
                                        mime.startsWith("image/")
                                }
                            },
                            target = dropTarget
                        ),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavigation()

                    // Android 13+ 运行时申请通知权限（AI 处理进度通知用）
                    LaunchedEffect(Unit) {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }
            }
        }
    }
}
