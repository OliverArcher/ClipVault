package com.oliverarcher.clipvault.sync

import com.oliverarcher.clipvault.data.model.AiSource
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.SyncStatus
import org.json.JSONArray
import org.json.JSONObject

object ImageSidecar {
    fun fileName(imageName: String): String = imageName.substringBeforeLast('.') + ".json"

    fun encode(image: CollectedImage): String = JSONObject().apply {
        put("schemaVersion", 1)
        put("id", image.id)
        put("fileName", image.fileName)
        put("fileHash", image.fileHash)
        put("mimeType", image.mimeType)
        put("collectedAt", image.collectedAt)
        put("sourcePackage", image.sourcePackage)
        put("sourceDeleted", image.sourceDeleted)
        put("originalName", image.originalName)
        put("aiStatus", image.aiStatus.name)
        put("aiSource", image.aiSource?.name)
        put("tags", JSONArray(image.tags))
        put("ocrText", image.ocrText)
        put("aiProcessedAt", image.aiProcessedAt)
    }.toString(2)

    fun decode(json: String, relativePath: String, fallbackName: String, fallbackHash: String): CollectedImage {
        val o = JSONObject(json)
        val tagsArray = o.optJSONArray("tags")
        val tags = buildList {
            if (tagsArray != null) for (i in 0 until tagsArray.length()) {
                tagsArray.optString(i).trim().takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        val status = runCatching { AiStatus.valueOf(o.optString("aiStatus")) }.getOrDefault(
            if (tags.isNotEmpty()) AiStatus.DONE else AiStatus.PENDING
        )
        val source = o.optString("aiSource").takeIf { it.isNotBlank() && it != "null" }
            ?.let { runCatching { AiSource.valueOf(it) }.getOrNull() }
        return CollectedImage(
            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
            fileName = fallbackName,
            relativePath = relativePath,
            fileHash = o.optString("fileHash").ifBlank { fallbackHash },
            mimeType = o.optString("mimeType").ifBlank { guessMime(fallbackName) },
            collectedAt = o.optLong("collectedAt", System.currentTimeMillis()),
            sourcePackage = o.optString("sourcePackage").takeIf { it.isNotBlank() && it != "null" },
            sourceDeleted = o.optBoolean("sourceDeleted", false),
            originalName = o.optString("originalName").takeIf { it.isNotBlank() && it != "null" },
            syncStatus = SyncStatus.SYNCED,
            lastSyncedAt = System.currentTimeMillis(),
            aiStatus = status,
            aiSource = source,
            tags = tags,
            ocrText = o.optString("ocrText").takeIf { it.isNotBlank() && it != "null" },
            aiProcessedAt = if (o.isNull("aiProcessedAt")) null else o.optLong("aiProcessedAt")
        )
    }

    fun merge(local: CollectedImage, remote: CollectedImage): CollectedImage {
        val useRemoteAi = (remote.aiProcessedAt ?: 0L) > (local.aiProcessedAt ?: 0L) ||
            (local.tags.isEmpty() && remote.tags.isNotEmpty())
        return if (useRemoteAi) local.copy(
            aiStatus = remote.aiStatus,
            aiSource = remote.aiSource,
            tags = remote.tags,
            ocrText = remote.ocrText,
            aiProcessedAt = remote.aiProcessedAt,
            syncStatus = SyncStatus.SYNCED,
            lastSyncedAt = System.currentTimeMillis()
        ) else local.copy(syncStatus = SyncStatus.SYNCED, lastSyncedAt = System.currentTimeMillis())
    }

    private fun guessMime(name: String) = when {
        name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".webp", true) -> "image/webp"
        name.endsWith(".gif", true) -> "image/gif"
        else -> "image/png"
    }
}
