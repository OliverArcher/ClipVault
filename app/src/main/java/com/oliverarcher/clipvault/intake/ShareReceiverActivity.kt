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
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.SyncStatus
import com.oliverarcher.clipvault.data.repository.ImageRepository
import com.oliverarcher.clipvault.ui.theme.ClipVaultTheme
import com.oliverarcher.clipvault.util.FileUtils
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

private const val TAG = "ShareReceiver"

@AndroidEntryPoint
class ShareReceiverActivity : ComponentActivity() {

    @Inject
    lateinit var repo: ImageRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "onCreate: action=${intent?.action} callingPackage=$callingPackage")

        val sourcePackage = callingPackage
        val imageUris = resolveImageUris(intent)
        Log.d(TAG, "onCreate: resolved ${imageUris.size} URIs: $imageUris")

        setContent {
            ClipVaultTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    ShareReceiverContent(
                        imageUris = imageUris,
                        sourcePackage = sourcePackage,
                        repo = repo,
                        context = this@ShareReceiverActivity,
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
            Intent.ACTION_SEND -> {
                val uri = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                Log.d(TAG, "ACTION_SEND uri=$uri")
                listOfNotNull(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
                Log.d(TAG, "ACTION_SEND_MULTIPLE count=${uris.size}")
                uris
            }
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
    context: android.content.Context,
    contentResolver: ContentResolver,
    onFinish: (savedCount: Int, message: String) -> Unit
) {
    val scope = rememberCoroutineScope()

    var savedCount by remember { mutableIntStateOf(0) }
    var dupCount by remember { mutableIntStateOf(0) }
    var sourceUrisToDelete by remember { mutableStateOf<List<Uri>>(emptyList()) }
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

        var count = 0
        var dups = 0
        val toDelete = mutableListOf<Uri>()
        val imageIds = mutableListOf<String>()

        withContext(Dispatchers.IO) {
            for (uri in imageUris) {
                try {
                    Log.d(TAG, "Processing URI: $uri")
                    val hash = FileUtils.calculateHash(contentResolver, uri)
                    if (hash == null) {
                        Log.e(TAG, "Failed to calculate hash")
                        continue
                    }

                    if (repo.findByHash(hash) != null) {
                        Log.d(TAG, "Duplicate, skipping")
                        dups++
                        continue
                    }

                    val saved = FileUtils.copyToStorage(context, contentResolver, uri, hash)
                    if (saved == null) {
                        Log.e(TAG, "Failed to copy to storage")
                        continue
                    }
                    Log.d(TAG, "Saved: ${saved.fileName}")

                    val originalName = FileUtils.getOriginalName(contentResolver, uri)

                    val image = CollectedImage(
                        id = UUID.randomUUID().toString(),
                        fileName = saved.fileName,
                        relativePath = saved.relativePath,
                        fileHash = hash,
                        mimeType = saved.mimeType,
                        collectedAt = System.currentTimeMillis(),
                        sourcePackage = sourcePackage,
                        sourceDeleted = false,
                        originalName = originalName,
                        syncStatus = SyncStatus.LOCAL_ONLY,
                        lastSyncedAt = null,
                        aiStatus = AiStatus.PENDING,
                        aiSource = null,
                        tags = emptyList(),
                        ocrText = null,
                        aiProcessedAt = null,
                    )
                    repo.insert(image)
                    imageIds.add(image.id)
                    count++

                    if (FileUtils.isFromMediaStore(uri)) {
                        toDelete.add(uri)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error processing URI", e)
                }
            }
        }

        savedCount = count
        dupCount = dups
        savedImageIds = imageIds
        sourceUrisToDelete = toDelete

        if (toDelete.isNotEmpty()) {
            val intentSender = FileUtils.createDeleteRequest(contentResolver, toDelete)
            if (intentSender != null) {
                deleteLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            } else {
                onFinish(count, buildMessage(count, dups))
            }
        } else {
            onFinish(count, buildMessage(count, dups))
        }
    }
}

private fun buildMessage(saved: Int, dups: Int): String {
    val parts = mutableListOf<String>()
    if (saved > 0) parts.add("已收藏 $saved 张图片")
    if (dups > 0) parts.add("跳过 $dups 张重复")
    return if (parts.isEmpty()) "未保存任何图片" else parts.joinToString("，")
}
