package com.oliverarcher.clipvault.intake

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.oliverarcher.clipvault.ai.AiProcessingService
import com.oliverarcher.clipvault.data.repository.ImageRepository
import com.oliverarcher.clipvault.ui.theme.ClipVaultTheme
import com.oliverarcher.clipvault.util.FileUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TAG = "ShareReceiver"

@AndroidEntryPoint
class ShareReceiverActivity : ComponentActivity() {

    @Inject
    lateinit var repo: ImageRepository

    @Inject
    lateinit var imageImporter: ImageImporter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "onCreate: action=${intent?.action} callingPackage=$callingPackage")

        val sourcePackage = callingPackage
        val imageUris = resolveImageUris(intent)
        Log.d(TAG, "onCreate: resolved ${imageUris.size} URIs")

        setContent {
            ClipVaultTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    ShareReceiverContent(
                        imageUris = imageUris,
                        sourcePackage = sourcePackage,
                        repo = repo,
                        imageImporter = imageImporter,
                        contentResolver = contentResolver,
                        onFinish = { savedCount, message ->
                            Log.d(TAG, "onFinish: savedCount=$savedCount message=$message")
                            if (savedCount > 0) AiProcessingService.start(this)
                            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                            finish()
                        }
                    )
                }
            }
        }
    }

    private fun resolveImageUris(intent: Intent): List<Uri> {
        return when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            )
            Intent.ACTION_SEND_MULTIPLE ->
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
            else -> {
                Log.w(TAG, "Unknown action: ${intent.action}")
                emptyList()
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun ShareReceiverContent(
    imageUris: List<Uri>,
    sourcePackage: String?,
    repo: ImageRepository,
    imageImporter: ImageImporter,
    contentResolver: ContentResolver,
    onFinish: (savedCount: Int, message: String) -> Unit
) {
    val scope = rememberCoroutineScope()

    var savedCount by remember { mutableIntStateOf(0) }
    var savedImageIds by remember { mutableStateOf<List<String>>(emptyList()) }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val deleted = result.resultCode == Activity.RESULT_OK
        scope.launch {
            if (deleted) {
                savedImageIds.forEach { id ->
                    val img = repo.getById(id)
                    if (img != null) {
                        repo.update(img.copy(sourceDeleted = true))
                    }
                }
                onFinish(savedCount, "已收藏 $savedCount 张图片，原图已删除")
            } else {
                onFinish(savedCount, "已收藏 $savedCount 张图片")
            }
        }
    }

    LaunchedEffect(imageUris) {
        if (imageUris.isEmpty()) {
            onFinish(0, "未找到图片")
            return@LaunchedEffect
        }

        val result = imageImporter.importUris(
            uris = imageUris,
            sourcePackage = sourcePackage,
            resolver = contentResolver
        )
        savedCount = result.saved
        savedImageIds = result.savedIds

        if (result.mediaStoreUris.isNotEmpty()) {
            val intentSender = FileUtils.createDeleteRequest(contentResolver, result.mediaStoreUris)
            if (intentSender != null) {
                deleteLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                return@LaunchedEffect
            }
        }
        onFinish(result.saved, buildMessage(result.saved, result.duplicates))
    }
}

private fun buildMessage(saved: Int, dups: Int): String {
    val parts = mutableListOf<String>()
    if (saved > 0) parts.add("已收藏 $saved 张图片")
    if (dups > 0) parts.add("跳过 $dups 张重复")
    return if (parts.isEmpty()) "未保存任何图片" else parts.joinToString("，")
}
