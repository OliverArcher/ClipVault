package com.oliverarcher.clipvault.sync

import com.oliverarcher.clipvault.data.model.AiSource
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageSidecarTest {

    private fun baseImage(
        aiStatus: AiStatus = AiStatus.PENDING,
        aiSource: AiSource? = null,
        tags: List<String> = emptyList(),
        ocrText: String? = null,
        aiProcessedAt: Long? = null,
        isPrivate: Boolean = false,
        metadataUpdatedAt: Long = 1000L
    ) = CollectedImage(
        id = "img-1",
        fileName = "20261128_120000_0123456789abcdef.png",
        relativePath = "images/2026-11/20261128_120000_0123456789abcdef.png",
        fileHash = "0123456789abcdef",
        mimeType = "image/png",
        collectedAt = 1000L,
        sourcePackage = null,
        sourceDeleted = false,
        originalName = "test.png",
        syncStatus = SyncStatus.LOCAL_ONLY,
        lastSyncedAt = null,
        aiStatus = aiStatus,
        aiSource = aiSource,
        tags = tags,
        ocrText = ocrText,
        aiProcessedAt = aiProcessedAt,
        isPrivate = isPrivate,
        metadataUpdatedAt = metadataUpdatedAt
    )

    @Test
    fun encodeAndDecode_roundTripsPrivacyAndTimestamp() {
        val original = baseImage(
            aiStatus = AiStatus.DONE,
            aiSource = AiSource.CLOUD,
            tags = listOf("风景", "旅行"),
            ocrText = "Hello",
            aiProcessedAt = 2000L,
            isPrivate = true,
            metadataUpdatedAt = 3000L
        )
        val json = ImageSidecar.encode(original)
        val decoded = ImageSidecar.decodeWithMeta(
            json = json,
            relativePath = original.relativePath,
            fallbackName = original.fileName,
            fallbackHash = original.fileHash
        )
        assertEquals(2, decoded.schemaVersion)
        assertTrue(decoded.hasPrivacyField)
        assertTrue(decoded.image.isPrivate)
        assertEquals(3000L, decoded.image.metadataUpdatedAt)
        assertEquals(listOf("风景", "旅行"), decoded.image.tags)
    }

    @Test
    fun decode_ignoresLegacyLocalAiSourceGracefully() {
        val v1Json = """
            {
              "schemaVersion": 1,
              "id": "img-1",
              "fileHash": "0123456789abcdef",
              "collectedAt": 1000,
              "aiStatus": "DONE",
              "aiSource": "LOCAL",
              "tags": ["旧标签"],
              "aiProcessedAt": 1500
            }
        """.trimIndent()
        val decoded = ImageSidecar.decodeWithMeta(
            json = v1Json,
            relativePath = "images/2026-11/test.png",
            fallbackName = "test.png",
            fallbackHash = "0123456789abcdef"
        )
        assertEquals(1, decoded.schemaVersion)
        assertFalse(decoded.hasPrivacyField)
        assertNull(decoded.image.aiSource)
        assertFalse(decoded.image.isPrivate)
        assertEquals(1500L, decoded.image.metadataUpdatedAt)
    }

    @Test
    fun merge_prefersDoneAiOverPendingEvenIfPendingHasNewerPrivacyChange() {
        val local = baseImage(
            aiStatus = AiStatus.PENDING,
            isPrivate = true,
            metadataUpdatedAt = 5000L
        )
        val remote = ImageSidecar.DecodedSidecar(
            image = baseImage(
                aiStatus = AiStatus.DONE,
                aiSource = AiSource.CLOUD,
                tags = listOf("猫咪"),
                aiProcessedAt = 2000L,
                isPrivate = false,
                metadataUpdatedAt = 2000L
            ),
            schemaVersion = 2,
            hasPrivacyField = true
        )

        val result = ImageSidecar.merge(local, remote, now = 6000L)
        assertEquals(AiStatus.DONE, result.merged.aiStatus)
        assertEquals(listOf("猫咪"), result.merged.tags)
        assertTrue(result.merged.isPrivate)
        assertEquals(5000L, result.merged.metadataUpdatedAt)
        assertTrue(result.localChanged)
        assertTrue(result.remoteNeedsUpload)
    }
}
