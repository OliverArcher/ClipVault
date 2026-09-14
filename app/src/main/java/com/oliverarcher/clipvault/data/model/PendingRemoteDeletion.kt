package com.oliverarcher.clipvault.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 云端删除墓碑。
 *
 * 与 images 记录在同一个 Room 事务内写入，确保本地条目消失后仍能恢复、重试云端删除。
 */
@Entity(tableName = "pending_remote_deletions")
data class PendingRemoteDeletion(
    @PrimaryKey val imageId: String,
    val fileName: String,
    val relativePath: String,
    val collectedAt: Long,
    val createdAt: Long = System.currentTimeMillis()
) {
    companion object {
        fun from(image: CollectedImage) = PendingRemoteDeletion(
            imageId = image.id,
            fileName = image.fileName,
            relativePath = image.relativePath,
            collectedAt = image.collectedAt
        )
    }
}
