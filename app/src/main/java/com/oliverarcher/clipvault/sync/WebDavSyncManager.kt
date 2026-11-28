package com.oliverarcher.clipvault.sync

import android.content.Context
import android.util.Log
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.PendingRemoteDeletion
import com.oliverarcher.clipvault.data.model.SyncStatus
import com.oliverarcher.clipvault.data.repository.ImageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "SyncManager"
private const val REMOTE_BASE_DIR = "smartclip"

/**
 * WebDAV 双机双向同步：
 * 1. 拉取云端删除台账 `smartclip/deleted.json`
 * 2. 排空本机删除墓碑：删云端原图与 sidecar，并把删除记录写入云端台账
 * 3. 按云端台账清理另一台设备已删除的本机旧图（若删除后重新收藏则撤销台账条目）
 * 4. 单次扫描远端目录，先拉取对方新增并合并双方共有元数据，再上传本机独有新增
 */
@Singleton
class WebDavSyncManager @Inject constructor(
    private val client: WebDavClient,
    private val repo: ImageRepository,
    private val cloudMutationLock: CloudMutationLock,
    @ApplicationContext private val context: Context
) {
    private suspend fun processPendingRemoteDeletionsLocked(
        initialLedger: RemoteDeletionLedger
    ): Pair<RemoteDeletionResult, RemoteDeletionLedger> {
        val pending = repo.getPendingRemoteDeletions()
        if (pending.isEmpty()) return RemoteDeletionResult() to initialLedger
        if (!client.isConfigured()) {
            Log.w(TAG, "Remote deletion blocked: WebDAV is not configured, pending=${pending.size}")
            return RemoteDeletionResult(pending = pending.size, blocked = true) to initialLedger
        }

        var ledger = initialLedger
        val succeeded = mutableListOf<PendingRemoteDeletion>()
        var failed = 0
        for (deletion in pending) {
            deleteLocalFileIfOrphaned(deletion)
            if (deleteRemoteFiles(deletion.fileName, deletion.collectedAt)) {
                val hash = extractHashFromName(deletion.fileName)
                ledger = ledger.recordDeletion(hash, deletion.fileName, deletion.createdAt)
                succeeded.add(deletion)
            } else {
                failed++
            }
        }

        if (succeeded.isNotEmpty()) {
            // 先把云端删除台账落盘成功，再清除本地墓碑，避免断网导致另一台手机把图复活
            val ledgerSaved = client.uploadText(
                RemoteDeletionLedger.encode(ledger),
                RemoteDeletionLedger.REMOTE_PATH
            ).success
            if (ledgerSaved) {
                succeeded.forEach { repo.completeRemoteDeletion(it.imageId) }
            } else {
                Log.w(TAG, "Failed to upload cloud deletion ledger; keeping ${succeeded.size} tombstones for retry")
                failed += succeeded.size
                return RemoteDeletionResult(
                    deleted = 0,
                    failed = failed,
                    pending = repo.getPendingRemoteDeletionCount()
                ) to initialLedger
            }
        }

        return RemoteDeletionResult(
            deleted = succeeded.size,
            failed = failed,
            pending = repo.getPendingRemoteDeletionCount()
        ) to ledger
    }

    private suspend fun deleteLocalFileIfOrphaned(deletion: PendingRemoteDeletion) {
        if (repo.hasLiveImageAtPath(deletion.relativePath)) return
        val file = File(context.filesDir, deletion.relativePath)
        if (file.exists() && !file.delete()) {
            Log.w(TAG, "Local file cleanup failed: ${deletion.relativePath}")
        }
    }

    private fun deleteRemoteFiles(fileName: String, collectedAt: Long): Boolean {
        val month = formatMonth(collectedAt)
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
        client.awaitInitialized()
        if (!client.isConfigured()) return SyncResult(skipped = true, message = "WebDAV 未配置")

        if (!client.ensureDirectory(REMOTE_BASE_DIR)) {
            return SyncResult(failed = 1, message = "WebDAV 连接失败，请检查地址/账号/密码")
        }

        // Step 0: 读取云端删除台账
        var ledger = RemoteDeletionLedger.decode(client.downloadText(RemoteDeletionLedger.REMOTE_PATH))
        var ledgerDirty = false

        // Step 1: 排空本机待删墓碑并同步写入云端台账
        val (remoteDeletion, updatedLedger) = processPendingRemoteDeletionsLocked(ledger)
        ledger = updatedLedger

        var uploaded = 0
        var downloaded = 0
        var deletedLocally = 0
        var failed = remoteDeletion.failed
        var jsonRefreshed = 0
        var jsonSkipped = 0

        // Step 2: 按云端台账清理另一台手机已删除的本地旧图；若是删除后重新收藏的新图则撤销台账
        for (localImage in repo.getAll()) {
            val entry = ledger.find(localImage.fileHash, localImage.fileName) ?: continue
            if (localImage.collectedAt <= entry.deletedAt) {
                repo.deleteLocalOnly(localImage)
                deletedLocally++
            } else {
                ledger = ledger.remove(entry)
                ledgerDirty = true
            }
        }

        val ensuredDirs = mutableSetOf(REMOTE_BASE_DIR)
        val remoteFiles = listAllRemoteFiles()
        val remotePaths = remoteFiles.mapTo(mutableSetOf()) { it.path }
        val remoteJsonByKey = remoteFiles
            .filter { it.name.endsWith(".json", ignoreCase = true) }
            .associateBy { remoteKey(extractMonthFromRemotePath(it.path), it.name.substringBeforeLast('.')) }

        val pendingRemotePaths = repo.getPendingRemoteDeletions()
            .map { remoteImagePath(it.fileName, it.collectedAt) }
            .toSet()

        val localByHash = repo.getAll().associateBy { it.fileHash }.toMutableMap()
        val reconciledLocalIds = mutableSetOf<String>()

        // Phase 1: 远端 -> 本地（先拉取对方上传的新图，并与本地已有图片先合并再决定是否上传）
        for (remoteImage in remoteFiles.filter { isImageFile(it.name) && it.path !in pendingRemotePaths }) {
            val month = extractMonthFromRemotePath(remoteImage.path)
            if (month.isBlank()) continue
            val stem = remoteImage.name.substringBeforeLast('.')
            val sidecarFile = remoteJsonByKey[remoteKey(month, stem)]
            val localPath = "images/$month/${remoteImage.name}"
            val hashFromName = extractHashFromName(remoteImage.name)

            val fastExisting = hashFromName?.let { localByHash[it] }
            if (fastExisting != null) {
                reconciledLocalIds.add(fastExisting.id)
                if (canFastSkip(fastExisting, sidecarFile)) {
                    jsonSkipped++
                    continue
                }
            }

            val sidecarText = sidecarFile?.let { client.downloadText(it.path) }
            val sidecarHash = sidecarText?.let { json ->
                runCatching { org.json.JSONObject(json).optString("fileHash") }.getOrNull()
            }
            val hash = hashFromName
                ?: sidecarHash?.takeIf { it.matches(Regex("[0-9a-fA-F]{16}")) }
                ?: continue

            val existing = localByHash[hash]
            val decodedSidecar = sidecarText?.let { json ->
                runCatching { ImageSidecar.decodeWithMeta(json, localPath, remoteImage.name, hash) }
                    .onFailure { Log.w(TAG, "Bad sidecar ${sidecarFile?.path}", it) }
                    .getOrNull()
            }

            if (existing != null) {
                reconciledLocalIds.add(existing.id)
                val now = System.currentTimeMillis()
                val jsonPath = "$REMOTE_BASE_DIR/$month/${ImageSidecar.fileName(existing.fileName)}"
                if (decodedSidecar == null) {
                    val uploadRes = uploadSidecarIfDirReady(existing, jsonPath, ensuredDirs)
                    if (uploadRes.success) {
                        repo.update(
                            existing.copy(
                                syncStatus = SyncStatus.SYNCED,
                                lastSyncedAt = now,
                                remoteJsonEtag = uploadRes.etag ?: existing.remoteJsonEtag
                            )
                        )
                        jsonRefreshed++
                    } else {
                        repo.update(existing.copy(syncStatus = SyncStatus.FAILED))
                        failed++
                    }
                    continue
                }

                val mergeResult = ImageSidecar.merge(existing, decodedSidecar, now)
                var finalEtag = sidecarFile.etag ?: existing.remoteJsonEtag
                var uploadOk = true
                if (mergeResult.remoteNeedsUpload) {
                    val uploadRes = uploadSidecarIfDirReady(mergeResult.merged, jsonPath, ensuredDirs)
                    uploadOk = uploadRes.success
                    if (uploadRes.success) {
                        finalEtag = uploadRes.etag ?: finalEtag
                        jsonRefreshed++
                    } else {
                        failed++
                    }
                } else {
                    jsonSkipped++
                }

                val updatedLocal = mergeResult.merged.copy(
                    syncStatus = if (uploadOk) SyncStatus.SYNCED else SyncStatus.FAILED,
                    lastSyncedAt = if (uploadOk) now else existing.lastSyncedAt,
                    remoteJsonEtag = finalEtag
                )
                repo.update(updatedLocal)
                localByHash[hash] = updatedLocal
                continue
            }

            // 如果远端残留着已被云端台账标记删除的旧图，跳过下载并补清远端残留
            val remoteCollectedAt = decodedSidecar?.image?.collectedAt ?: remoteImage.lastModified ?: 0L
            if (ledger.isDeletedAt(hash, remoteImage.name, remoteCollectedAt)) {
                client.deleteFile(remoteImage.path)
                sidecarFile?.let { client.deleteFile(it.path) }
                continue
            }

            // 远端新图：下载并落库（带墓碑闸门防止刚删就复活）
            val localFile = File(context.filesDir, localPath)
            localFile.parentFile?.mkdirs()
            if (!client.downloadFile(remoteImage.path, localFile)) {
                failed++
                continue
            }
            val now = System.currentTimeMillis()
            val imported = decodedSidecar?.image ?: CollectedImage(
                id = java.util.UUID.randomUUID().toString(),
                fileName = remoteImage.name,
                relativePath = localPath,
                fileHash = hash,
                mimeType = guessMimeType(remoteImage.name),
                collectedAt = remoteImage.lastModified ?: localFile.lastModified().takeIf { it > 0 } ?: now,
                sourcePackage = null,
                sourceDeleted = false,
                originalName = remoteImage.name,
                syncStatus = SyncStatus.SYNCED,
                lastSyncedAt = now,
                aiStatus = AiStatus.PENDING,
                aiSource = null,
                tags = emptyList(),
                ocrText = null,
                aiProcessedAt = null,
                isPrivate = false,
                metadataUpdatedAt = now
            )
            val ready = imported.copy(
                syncStatus = SyncStatus.SYNCED,
                lastSyncedAt = now,
                remoteJsonEtag = sidecarFile?.etag
            )
            if (repo.insertUnlessPendingRemoteDeletion(ready)) {
                localByHash[hash] = ready
                reconciledLocalIds.add(ready.id)
                downloaded++
            } else if (
                !repo.hasLiveImageAtPath(localPath) &&
                localFile.exists() &&
                !localFile.delete()
            ) {
                Log.w(TAG, "Discarding tombstoned download failed: $localPath")
            }
        }

        // Phase 2: 本地独有新增 -> 远端上传
        for (image in repo.getAll()) {
            if (image.id in reconciledLocalIds) continue
            if (repo.hasPendingRemoteDeletion(image.fileName) || repo.getById(image.id) == null) continue

            val localFile = File(context.filesDir, image.relativePath)
            if (!localFile.isFile) {
                repo.update(image.copy(syncStatus = SyncStatus.FAILED))
                failed++
                continue
            }

            val month = resolveMonth(image)
            val dir = "$REMOTE_BASE_DIR/$month"
            if (!ensureDirectoryCached(dir, ensuredDirs)) {
                repo.update(image.copy(syncStatus = SyncStatus.FAILED))
                failed++
                continue
            }

            val imagePath = "$dir/${image.fileName}"
            val jsonPath = "$dir/${ImageSidecar.fileName(image.fileName)}"
            val imageNeeded = image.syncStatus != SyncStatus.SYNCED || imagePath !in remotePaths
            val imageOk = !imageNeeded || client.uploadFile(localFile, imagePath)
            if (!imageOk) {
                repo.update(image.copy(syncStatus = SyncStatus.FAILED))
                failed++
                continue
            }

            val uploadRes = uploadSidecarIfDirReady(image, jsonPath, ensuredDirs)
            if (uploadRes.success) {
                repo.update(
                    image.copy(
                        syncStatus = SyncStatus.SYNCED,
                        lastSyncedAt = System.currentTimeMillis(),
                        remoteJsonEtag = uploadRes.etag ?: image.remoteJsonEtag
                    )
                )
                if (imageNeeded) uploaded++
                jsonRefreshed++
            } else {
                repo.update(image.copy(syncStatus = SyncStatus.FAILED))
                failed++
            }
        }

        if (ledgerDirty) {
            if (!client.uploadText(RemoteDeletionLedger.encode(ledger), RemoteDeletionLedger.REMOTE_PATH).success) {
                failed++
            }
        }

        val totalDeleted = remoteDeletion.deleted + deletedLocally
        val msg = buildString {
            if (totalDeleted > 0) append("同步删除 $totalDeleted 张")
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
                append("同步 $jsonRefreshed 条元数据")
            } else if (jsonSkipped > 0 && uploaded == 0 && downloaded == 0 && totalDeleted == 0) {
                if (isNotEmpty()) append("，")
                append("已是最新（$jsonSkipped 张）")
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
            deleted = totalDeleted,
            jsonRefreshed = jsonRefreshed,
            jsonSkipped = jsonSkipped,
            failed = failed,
            message = msg
        )
    }

    private fun canFastSkip(local: CollectedImage, sidecar: WebDavClient.RemoteFile?): Boolean {
        if (local.syncStatus != SyncStatus.SYNCED || sidecar == null) return false
        val localEtag = local.remoteJsonEtag
        val remoteEtag = sidecar.etag
        return !localEtag.isNullOrBlank() && !remoteEtag.isNullOrBlank() && localEtag == remoteEtag
    }

    private fun uploadSidecarIfDirReady(
        image: CollectedImage,
        jsonPath: String,
        ensuredDirs: MutableSet<String>
    ): WebDavClient.UploadTextResult {
        val dir = jsonPath.substringBeforeLast('/')
        if (!ensureDirectoryCached(dir, ensuredDirs)) return WebDavClient.UploadTextResult(false)
        return client.uploadText(ImageSidecar.encode(image), jsonPath)
    }

    private fun ensureDirectoryCached(dir: String, ensuredDirs: MutableSet<String>): Boolean {
        if (dir in ensuredDirs) return true
        return if (client.ensureDirectory(dir)) {
            ensuredDirs.add(dir)
            true
        } else {
            false
        }
    }

    private fun resolveMonth(image: CollectedImage): String {
        val parts = image.relativePath.split('/')
        if (parts.size >= 3 && parts[1].matches(Regex("\\d{4}-\\d{2}"))) {
            return parts[1]
        }
        return formatMonth(image.collectedAt)
    }

    private fun formatMonth(timestamp: Long): String =
        SimpleDateFormat("yyyy-MM", Locale.US).format(Date(timestamp))

    private fun remoteImagePath(fileName: String, collectedAt: Long): String =
        "$REMOTE_BASE_DIR/${formatMonth(collectedAt)}/$fileName"

    private fun extractMonthFromRemotePath(path: String): String =
        path.substringAfter("$REMOTE_BASE_DIR/", "").substringBefore('/')

    private fun remoteKey(month: String, stem: String): String = "$month/$stem"

    private fun listAllRemoteFiles(): List<WebDavClient.RemoteFile> {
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
        val deleted: Int = 0,
        val jsonRefreshed: Int = 0,
        val jsonSkipped: Int = 0,
        val failed: Int = 0,
        val skipped: Boolean = false,
        val message: String
    )
}
