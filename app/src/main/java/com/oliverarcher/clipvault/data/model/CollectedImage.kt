package com.oliverarcher.clipvault.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

enum class SyncStatus { LOCAL_ONLY, SYNCING, SYNCED, FAILED }
enum class AiStatus { PENDING, PROCESSING, DONE, FAILED }
enum class AiSource { CLOUD }

/**
 * 收集的图片实体。数据库是唯一真相源。
 *
 * - 文件存 app 私有目录，路径用 relativePath 记录（相对于 filesDir）
 * - 不依赖 MediaStore，分享时通过 FileProvider 生成临时 content:// URI
 * - 删除记录时同步删除文件
 */
@Entity(tableName = "images")
data class CollectedImage(
    @PrimaryKey val id: String,
    val fileName: String,
    val relativePath: String,               // images/2026-08/xxx.png（相对于 filesDir）
    val fileHash: String,
    val mimeType: String,
    val collectedAt: Long,
    val sourcePackage: String?,
    val sourceDeleted: Boolean,
    val originalName: String?,

    // 同步
    val syncStatus: SyncStatus,
    val lastSyncedAt: Long?,

    // AI
    val aiStatus: AiStatus,
    val aiSource: AiSource?,
    val tags: List<String>,
    val ocrText: String?,
    val aiProcessedAt: Long?,

    // 隐私：true 表示该图片不出现在主页与 Pager 中，仅在「隐私」分类可见。
    val isPrivate: Boolean = false,

    // v5 新增：云端识别失败原因、元数据最后更新时间（双机合并基准）、远端 JSON ETag（增量跳过依据）
    val aiError: String? = null,
    @ColumnInfo(defaultValue = "0")
    val metadataUpdatedAt: Long = 0L,
    val remoteJsonEtag: String? = null,
)
