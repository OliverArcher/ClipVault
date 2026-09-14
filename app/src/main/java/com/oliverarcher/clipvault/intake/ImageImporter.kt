package com.oliverarcher.clipvault.intake

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.SyncStatus
import com.oliverarcher.clipvault.data.repository.ImageRepository
import com.oliverarcher.clipvault.util.FileUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 分享接收与系统拖入共用的图片导入器：计算 hash、去重、复制到私有目录并写 Room。
 * 不负责 MediaStore 原图删除；只有 ShareReceiverActivity 的显式分享流程会弹系统删除确认。
 */
@Singleton
class ImageImporter @Inject constructor(
    private val repo: ImageRepository,
    @ApplicationContext private val context: Context
) {
    data class Result(
        val saved: Int,
        val duplicates: Int,
        val failed: Int
    )

    suspend fun importUris(
        uris: List<Uri>,
        sourcePackage: String? = null,
        resolver: ContentResolver = context.contentResolver
    ): Result = withContext(Dispatchers.IO) {
        var saved = 0
        var duplicates = 0
        var failed = 0

        uris.distinct().forEach { uri ->
            try {
                val mime = resolver.getType(uri)
                if (mime != null && !mime.startsWith("image/")) {
                    failed++
                    return@forEach
                }
                val hash = FileUtils.calculateHash(resolver, uri)
                if (hash == null) {
                    failed++
                    return@forEach
                }
                if (repo.findByHash(hash) != null) {
                    duplicates++
                    return@forEach
                }
                val stored = FileUtils.copyToStorage(context, resolver, uri, hash)
                if (stored == null) {
                    failed++
                    return@forEach
                }
                repo.insert(
                    CollectedImage(
                        id = UUID.randomUUID().toString(),
                        fileName = stored.fileName,
                        relativePath = stored.relativePath,
                        fileHash = hash,
                        mimeType = stored.mimeType,
                        collectedAt = System.currentTimeMillis(),
                        sourcePackage = sourcePackage,
                        sourceDeleted = false,
                        originalName = FileUtils.getOriginalName(resolver, uri),
                        syncStatus = SyncStatus.LOCAL_ONLY,
                        lastSyncedAt = null,
                        aiStatus = AiStatus.PENDING,
                        aiSource = null,
                        tags = emptyList(),
                        ocrText = null,
                        aiProcessedAt = null,
                        isPrivate = false
                    )
                )
                saved++
            } catch (e: Exception) {
                Log.e(TAG, "drag/share import failed: $uri", e)
                failed++
            }
        }
        Result(saved, duplicates, failed)
    }

    private companion object {
        const val TAG = "ImageImporter"
    }
}
