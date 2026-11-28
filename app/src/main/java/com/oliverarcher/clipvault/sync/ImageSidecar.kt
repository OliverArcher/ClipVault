package com.oliverarcher.clipvault.sync

import com.oliverarcher.clipvault.data.model.AiSource
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.SyncStatus
import org.json.JSONArray
import org.json.JSONObject

object ImageSidecar {
    const val CURRENT_SCHEMA_VERSION = 2

    data class DecodedSidecar(
        val image: CollectedImage,
        val schemaVersion: Int,
        val hasPrivacyField: Boolean
    )

    data class MergeResult(
        val merged: CollectedImage,
        val localChanged: Boolean,
        val remoteNeedsUpload: Boolean
    )

    fun fileName(imageName: String): String = imageName.substringBeforeLast('.') + ".json"

    fun encode(image: CollectedImage): String = JSONObject().apply {
        put("schemaVersion", CURRENT_SCHEMA_VERSION)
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
        put("isPrivate", image.isPrivate)
        put("metadataUpdatedAt", effectiveUpdatedAt(image))
    }.toString(2)

    fun decodeWithMeta(
        json: String,
        relativePath: String,
        fallbackName: String,
        fallbackHash: String
    ): DecodedSidecar {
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
        val collectedAt = o.optLong("collectedAt", System.currentTimeMillis())
        val aiProcessedAt = if (o.isNull("aiProcessedAt")) null else o.optLong("aiProcessedAt")
        val metadataUpdatedAt = if (o.has("metadataUpdatedAt") && !o.isNull("metadataUpdatedAt")) {
            o.optLong("metadataUpdatedAt", aiProcessedAt ?: collectedAt)
        } else {
            aiProcessedAt ?: collectedAt
        }
        val hasPrivacyField = o.has("isPrivate") && !o.isNull("isPrivate")
        val isPrivate = if (hasPrivacyField) o.optBoolean("isPrivate", false) else false
        val image = CollectedImage(
            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
            fileName = fallbackName,
            relativePath = relativePath,
            fileHash = o.optString("fileHash").ifBlank { fallbackHash },
            mimeType = o.optString("mimeType").ifBlank { guessMime(fallbackName) },
            collectedAt = collectedAt,
            sourcePackage = o.optString("sourcePackage").takeIf { it.isNotBlank() && it != "null" },
            sourceDeleted = o.optBoolean("sourceDeleted", false),
            originalName = o.optString("originalName").takeIf { it.isNotBlank() && it != "null" },
            syncStatus = SyncStatus.SYNCED,
            lastSyncedAt = System.currentTimeMillis(),
            aiStatus = status,
            aiSource = source,
            tags = tags,
            ocrText = o.optString("ocrText").takeIf { it.isNotBlank() && it != "null" },
            aiProcessedAt = aiProcessedAt,
            isPrivate = isPrivate,
            metadataUpdatedAt = metadataUpdatedAt
        )
        return DecodedSidecar(
            image = image,
            schemaVersion = o.optInt("schemaVersion", 1),
            hasPrivacyField = hasPrivacyField
        )
    }

    fun decode(
        json: String,
        relativePath: String,
        fallbackName: String,
        fallbackHash: String
    ): CollectedImage = decodeWithMeta(json, relativePath, fallbackName, fallbackHash).image

    /**
     * 双机元数据合并：
     * - 已识别完成的 AI 结果优先于未识别的 PENDING/FAILED 结果
     * - 双方都有有效结果（或都在编辑标签/隐私状态）时，以 metadataUpdatedAt 更新的一方为准
     * - 返回合并结果及是否需要写回本地 / 上传更新云端
     */
    fun merge(
        local: CollectedImage,
        remoteSidecar: DecodedSidecar,
        now: Long = System.currentTimeMillis()
    ): MergeResult {
        val remote = remoteSidecar.image
        val localHasAi = local.aiStatus == AiStatus.DONE && local.tags.isNotEmpty()
        val remoteHasAi = remote.aiStatus == AiStatus.DONE && remote.tags.isNotEmpty()
        val localUpdatedAt = effectiveUpdatedAt(local)
        val remoteUpdatedAt = effectiveUpdatedAt(remote)

        val useRemoteAi = when {
            remoteHasAi && !localHasAi -> true
            localHasAi && !remoteHasAi -> false
            else -> remoteUpdatedAt > localUpdatedAt
        }

        val useRemotePrivacy = when {
            !remoteSidecar.hasPrivacyField -> false
            else -> remoteUpdatedAt > localUpdatedAt
        }

        val mergedAiStatus = if (useRemoteAi) remote.aiStatus else local.aiStatus
        val mergedAiSource = if (useRemoteAi) remote.aiSource else local.aiSource
        val mergedTags = if (useRemoteAi) remote.tags else local.tags
        val mergedOcr = if (useRemoteAi) remote.ocrText else local.ocrText
        val mergedProcessedAt = if (useRemoteAi) remote.aiProcessedAt else local.aiProcessedAt
        val mergedPrivacy = if (useRemotePrivacy) remote.isPrivate else local.isPrivate
        val mergedUpdatedAt = maxOf(localUpdatedAt, remoteUpdatedAt)

        val merged = local.copy(
            aiStatus = mergedAiStatus,
            aiSource = mergedAiSource,
            tags = mergedTags,
            ocrText = mergedOcr,
            aiProcessedAt = mergedProcessedAt,
            aiError = if (mergedAiStatus == AiStatus.DONE) null else local.aiError,
            isPrivate = mergedPrivacy,
            metadataUpdatedAt = mergedUpdatedAt,
            syncStatus = SyncStatus.SYNCED,
            lastSyncedAt = now
        )

        val localChanged = merged.aiStatus != local.aiStatus ||
            merged.aiSource != local.aiSource ||
            merged.tags != local.tags ||
            merged.ocrText != local.ocrText ||
            merged.aiProcessedAt != local.aiProcessedAt ||
            merged.isPrivate != local.isPrivate ||
            merged.metadataUpdatedAt != local.metadataUpdatedAt

        val remoteNeedsUpload = merged.aiStatus != remote.aiStatus ||
            merged.aiSource != remote.aiSource ||
            merged.tags != remote.tags ||
            merged.ocrText != remote.ocrText ||
            merged.aiProcessedAt != remote.aiProcessedAt ||
            merged.isPrivate != remote.isPrivate ||
            merged.metadataUpdatedAt != remote.metadataUpdatedAt ||
            remoteSidecar.schemaVersion < CURRENT_SCHEMA_VERSION ||
            !remoteSidecar.hasPrivacyField

        return MergeResult(
            merged = merged,
            localChanged = localChanged,
            remoteNeedsUpload = remoteNeedsUpload
        )
    }

    fun merge(local: CollectedImage, remote: CollectedImage): CollectedImage =
        merge(
            local = local,
            remoteSidecar = DecodedSidecar(remote, CURRENT_SCHEMA_VERSION, hasPrivacyField = true)
        ).merged

    private fun effectiveUpdatedAt(image: CollectedImage): Long =
        image.metadataUpdatedAt.takeIf { it > 0L }
            ?: image.aiProcessedAt
            ?: image.collectedAt

    private fun guessMime(name: String) = when {
        name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".webp", true) -> "image/webp"
        name.endsWith(".gif", true) -> "image/gif"
        else -> "image/png"
    }
}
