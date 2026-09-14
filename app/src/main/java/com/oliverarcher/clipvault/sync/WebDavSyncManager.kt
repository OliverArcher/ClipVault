package com.oliverarcher.clipvault.sync

import android.content.Context
import android.util.Log
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.PendingRemoteDeletion
import com.oliverarcher.clipvault.data.model.SyncStatus
import com.oliverarcher.clipvault.data.repository.ImageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "SyncManager"
private const val REMOTE_BASE_DIR = "smartclip"

/** WebDAV 双向同步：每张图片与同基名 JSON sidecar 视为一组。 */
@Singleton
class WebDavSyncManager @Inject constructor(
    private val client: WebDavClient,
    private val repo: ImageRepository,
    private val cloudMutationLock: CloudMutationLock,
    @ApplicationContext private val context: Context
) {
    private val dateFormat = SimpleDateFormat("yyyy-MM", Locale.US)

    /** 手动同步开始时排空云端删除墓碑；失败项保留到下次手动同步。 */
    private suspend fun processPendingRemoteDeletionsLocked(): RemoteDeletionResult {
        val pending = repo.getPendingRemoteDeletions()
        if (pending.isEmpty()) return RemoteDeletionResult()
        if (!client.isConfigured()) {
            Log.w(TAG, "Remote deletion blocked: WebDAV is not configured, pending=${pending.size}")
            return RemoteDeletionResult(pending = pending.size, blocked = true)
        }

        var deleted = 0
        var failed = 0
        for (deletion in pending) {
            deleteLocalFileIfOrphaned(deletion)
            if (deleteRemoteFiles(deletion.fileName, deletion.collectedAt)) {
                repo.completeRemoteDeletion(deletion.imageId)
                deleted++
            } else {
                failed++
            }
        }
        return RemoteDeletionResult(
            deleted = deleted,
            failed = failed,
            pending = repo.getPendingRemoteDeletionCount()
        )
    }

    private suspend fun deleteLocalFileIfOrphaned(deletion: PendingRemoteDeletion) {
        if (repo.hasLiveImageAtPath(deletion.relativePath)) return
        val file = File(context.filesDir, deletion.relativePath)
        if (file.exists() && !file.delete()) {
            Log.w(TAG, "Local file cleanup failed: ${deletion.relativePath}")
        }
    }

    private fun deleteRemoteFiles(fileName: String, collectedAt: Long): Boolean {
        val month = dateFormat.format(Date(collectedAt))
        val dir = "$REMOTE_BASE_DIR/$month"
        val imagePath = "$dir/$fileName"
        val jsonPath = "$dir/${ImageSidecar.fileName(fileName)}"
        val imageDeleted = client.deleteFile(imagePath)
        val jsonDeleted = client.deleteFile(jsonPath)
        if (!imageDeleted || !jsonDeleted) {
            Log.w(TAG, "Remote delete incomplete: image=$imageDeleted, json=$jsonDeleted, path=$imagePath")
        }
        return imageDeleted && jsonDeleted
    }

    suspend fun sync(): SyncResult = withContext(Dispatchers.IO) {
        cloudMutationLock.mutex.withLock { syncLocked() }
    }

    private suspend fun syncLocked(): SyncResult {
        if (!client.isConfigured()) return SyncResult(skipped = true, message = "WebDAV 未配置")
        val remoteDeletion = processPendingRemoteDeletionsLocked()
        if (!client.ensureDirectory(REMOTE_BASE_DIR)) {
            return SyncResult(failed = 1, message = "WebDAV 连接失败，请检查地址/账号/密码")
        }

        var uploaded = 0
        var downloaded = 0
        var failed = remoteDeletion.failed
        var jsonRefreshed = 0
        var jsonSkipped = 0
        val initialRemote = listAllRemoteFiles().associateBy { it.path }

        // 1. 本地 -> 远端。图片按需上传；JSON 每次手动同步都刷新。
        for (image in repo.getAll()) {
            // 列表取得后用户可能已删除该图；墓碑/主表任一不再允许上传。
            if (repo.hasPendingRemoteDeletion(image.fileName) || repo.getById(image.id) == null) continue
            val localFile = File(context.filesDir, image.relativePath)
            if (!localFile.isFile) {
                repo.update(image.copy(syncStatus = SyncStatus.FAILED))
                failed++
                continue
            }
            val month = dateFormat.format(Date(image.collectedAt))
            val dir = "$REMOTE_BASE_DIR/$month"
            if (!client.ensureDirectory(dir)) {
                repo.update(image.copy(syncStatus = SyncStatus.FAILED))
                failed++
                continue
            }
            val imagePath = "$dir/${image.fileName}"
            val jsonPath = "$dir/${ImageSidecar.fileName(image.fileName)}"
            val imageNeeded = image.syncStatus != SyncStatus.SYNCED || initialRemote[imagePath] == null
            val imageOk = !imageNeeded || client.uploadFile(localFile, imagePath)
            // JSON 只在内容不同才上传，避免手动同步时重复占用带宽。
            val jsonContent = ImageSidecar.encode(image)
            val jsonNeeded = run {
                val remote = runCatching { client.downloadText(jsonPath) }.getOrNull()
                remote == null || remote != jsonContent
            }
            val jsonOk = imageOk && (!jsonNeeded || client.uploadText(jsonContent, jsonPath))
            if (imageOk && jsonOk) {
                repo.update(image.copy(syncStatus = SyncStatus.SYNCED, lastSyncedAt = System.currentTimeMillis()))
                if (imageNeeded) uploaded++
                if (jsonNeeded) jsonRefreshed++ else jsonSkipped++
            } else {
                repo.update(image.copy(syncStatus = SyncStatus.FAILED))
                failed++
            }
        }

        // 2. 远端 -> 本地。按图片 basename 找同组 JSON。
        val remote = listAllRemoteFiles()
        // 云端删除暂时失败时，墓碑对应的图片也禁止下载，避免刚删掉又被同步复活。
        val pendingRemotePaths = repo.getPendingRemoteDeletions()
            .map { remoteImagePath(it.fileName, it.collectedAt) }
            .toSet()
        val jsonByStem = remote.filter { it.name.endsWith(".json", true) }
            .associateBy { it.name.substringBeforeLast('.') }
        for (remoteImage in remote.filter { isImageFile(it.name) && it.path !in pendingRemotePaths }) {
            val month = remoteImage.path.substringAfter("$REMOTE_BASE_DIR/").substringBefore('/')
            val localPath = "images/$month/${remoteImage.name}"
            val sidecar = jsonByStem[remoteImage.name.substringBeforeLast('.')]
            val sidecarJson = sidecar?.let { client.downloadText(it.path) }
            val sidecarHash = sidecarJson?.let { json ->
                runCatching { org.json.JSONObject(json).optString("fileHash") }.getOrNull()
            }
            val hash = extractHashFromName(remoteImage.name)
                ?: sidecarHash?.takeIf { it.matches(Regex("[0-9a-fA-F]{16}")) }
                ?: continue
            val existing = repo.findByHash(hash)
            val remoteMeta = sidecarJson?.let { json ->
                runCatching { ImageSidecar.decode(json, localPath, remoteImage.name, hash) }
                    .onFailure { Log.w(TAG, "Bad sidecar ${sidecar?.path}", it) }
                    .getOrNull()
            }

            if (existing != null) {
                if (remoteMeta != null) repo.update(ImageSidecar.merge(existing, remoteMeta))
                continue
            }

            val localFile = File(context.filesDir, localPath)
            localFile.parentFile?.mkdirs()
            if (!client.downloadFile(remoteImage.path, localFile)) {
                failed++
                continue
            }
            val imported = remoteMeta ?: CollectedImage(
                id = java.util.UUID.randomUUID().toString(),
                fileName = remoteImage.name,
                relativePath = localPath,
                fileHash = hash,
                mimeType = guessMimeType(remoteImage.name),
                collectedAt = remoteImage.lastModified ?: localFile.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis(),
                sourcePackage = null,
                sourceDeleted = false,
                originalName = remoteImage.name,
                syncStatus = SyncStatus.SYNCED,
                lastSyncedAt = System.currentTimeMillis(),
                aiStatus = AiStatus.PENDING,
                aiSource = null,
                tags = emptyList(),
                ocrText = null,
                aiProcessedAt = null
            )
            val ready = imported.copy(
                syncStatus = SyncStatus.SYNCED,
                lastSyncedAt = System.currentTimeMillis()
            )
            if (repo.insertUnlessPendingRemoteDeletion(ready)) {
                downloaded++
            } else if (
                !repo.hasLiveImageAtPath(localPath) &&
                localFile.exists() &&
                !localFile.delete()
            ) {
                Log.w(TAG, "Discarding tombstoned download failed: $localPath")
            }
        }

        val msg = buildString {
            if (remoteDeletion.deleted > 0) append("完成 ${remoteDeletion.deleted} 条删除同步")
            if (uploaded > 0) {
                if (isNotEmpty()) append("，")
                append("上传 $uploaded 张图")
            }
            if (downloaded > 0) {
                if (isNotEmpty()) append("，")
                append("下载 $downloaded 张图")
            }
            if (jsonRefreshed > 0) {
                if (isNotEmpty()) append("，")
                append("刷新 $jsonRefreshed 条元数据")
            } else if (jsonSkipped > 0 && uploaded == 0 && downloaded == 0) {
                // 仅在什么都没传的情况下报告“已同步”——避免用户看到 0 误以为没做事。
                if (isNotEmpty()) append("，")
                append("元数据已是最新（$jsonSkipped 条）")
            }
            if (failed > 0) {
                if (isNotEmpty()) append("，")
                append("失败 $failed")
            }
            if (isEmpty()) append("云端已是最新")
        }
        Log.d(TAG, "Sync done: $msg")
        return SyncResult(
            uploaded = uploaded,
            downloaded = downloaded,
            jsonRefreshed = jsonRefreshed,
            jsonSkipped = jsonSkipped,
            failed = failed,
            message = msg
        )
    }

    private fun remoteImagePath(fileName: String, collectedAt: Long): String {
        val month = dateFormat.format(Date(collectedAt))
        return "$REMOTE_BASE_DIR/$month/$fileName"
    }

    private suspend fun listAllRemoteFiles(): List<WebDavClient.RemoteFile> {
        val out = mutableListOf<WebDavClient.RemoteFile>()
        for (month in client.listDirectory(REMOTE_BASE_DIR)) {
            if (month.name.matches(Regex("\\d{4}-\\d{2}"))) {
                out += client.listDirectory("$REMOTE_BASE_DIR/${month.name}").map {
                    it.copy(path = "$REMOTE_BASE_DIR/${month.name}/${it.name}")
                }
            }
        }
        return out
    }

    private fun extractHashFromName(name: String): String? {
        val stem = name.substringBeforeLast('.')
        val hash = stem.substringAfterLast('_', "")
        return hash.takeIf { it.matches(Regex("[0-9a-fA-F]{16}")) }
    }

    private fun isImageFile(name: String) = listOf("jpg", "jpeg", "png", "webp", "gif")
        .any { name.endsWith(".$it", true) }

    private fun guessMimeType(name: String) = when {
        name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".gif", true) -> "image/gif"
        name.endsWith(".webp", true) -> "image/webp"
        else -> "image/png"
    }

    data class RemoteDeletionResult(
        val deleted: Int = 0,
        val failed: Int = 0,
        val pending: Int = 0,
        val blocked: Boolean = false
    )

    data class SyncResult(
        val uploaded: Int = 0,
        val downloaded: Int = 0,
        val jsonRefreshed: Int = 0,
        val jsonSkipped: Int = 0,
        val failed: Int = 0,
        val skipped: Boolean = false,
        val message: String
    )
}
