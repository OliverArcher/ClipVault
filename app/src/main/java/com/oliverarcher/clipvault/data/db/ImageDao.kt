package com.oliverarcher.clipvault.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.PendingRemoteDeletion
import kotlinx.coroutines.flow.Flow

@Dao
interface ImageDao {

    @Query("SELECT * FROM images ORDER BY collectedAt DESC")
    fun observeAll(): Flow<List<CollectedImage>>

    @Query("SELECT * FROM images ORDER BY collectedAt DESC")
    suspend fun getAll(): List<CollectedImage>

    @Query("SELECT * FROM images WHERE isPrivate = 0 ORDER BY collectedAt DESC")
    fun observePublic(): Flow<List<CollectedImage>>

    @Query("SELECT * FROM images WHERE isPrivate = 1 ORDER BY collectedAt DESC")
    fun observePrivate(): Flow<List<CollectedImage>>

    /** 批量切换隐私标记并更新元数据时间戳，确保隐私变化可随 WebDAV 同步到另一台设备。 */
    @Query("UPDATE images SET isPrivate = :value, metadataUpdatedAt = :updatedAt, syncStatus = 'LOCAL_ONLY' WHERE id IN (:ids)")
    suspend fun setPrivacy(ids: List<String>, value: Boolean, updatedAt: Long)

    @Query("SELECT * FROM images WHERE id = :id")
    fun observeById(id: String): Flow<CollectedImage?>

    @Query("SELECT * FROM images WHERE id = :id")
    suspend fun getById(id: String): CollectedImage?

    @Query("SELECT * FROM images ORDER BY collectedAt DESC LIMIT 1")
    suspend fun getLatest(): CollectedImage?

    @Query("SELECT * FROM images WHERE fileHash = :hash LIMIT 1")
    suspend fun findByHash(hash: String): CollectedImage?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(image: CollectedImage)

    @Update
    suspend fun update(image: CollectedImage)

    @Query("DELETE FROM images WHERE id = :id")
    suspend fun delete(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueRemoteDeletion(deletion: PendingRemoteDeletion)

    @Query("SELECT * FROM pending_remote_deletions ORDER BY createdAt ASC")
    suspend fun getPendingRemoteDeletions(): List<PendingRemoteDeletion>

    @Query("DELETE FROM pending_remote_deletions WHERE imageId = :imageId")
    suspend fun completeRemoteDeletion(imageId: String)

    @Query("SELECT COUNT(*) FROM pending_remote_deletions")
    suspend fun getPendingRemoteDeletionCount(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM pending_remote_deletions WHERE fileName = :fileName)")
    suspend fun hasPendingRemoteDeletion(fileName: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM images WHERE relativePath = :relativePath)")
    suspend fun hasLiveImageAtPath(relativePath: String): Boolean

    @Query("""
        SELECT * FROM images
        WHERE tags LIKE '%' || :query || '%'
           OR ocrText LIKE '%' || :query || '%'
        ORDER BY collectedAt DESC
    """)
    fun search(query: String): Flow<List<CollectedImage>>

    @Query("SELECT * FROM images WHERE aiStatus = 'PENDING' ORDER BY collectedAt ASC")
    suspend fun getPendingAi(): List<CollectedImage>

    @Query("SELECT * FROM images WHERE aiStatus = 'PENDING' ORDER BY collectedAt DESC LIMIT 1")
    suspend fun getLatestPendingAi(): CollectedImage?

    @Query("SELECT COUNT(*) FROM images WHERE aiStatus IN ('PENDING', 'PROCESSING')")
    fun observeAiPendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM images WHERE aiStatus = 'FAILED'")
    fun observeAiFailedCount(): Flow<Int>

    @Query("SELECT aiError FROM images WHERE aiStatus = 'FAILED' AND aiError IS NOT NULL ORDER BY collectedAt DESC LIMIT 1")
    fun observeLastAiError(): Flow<String?>

    @Query("SELECT COUNT(*) FROM images WHERE aiStatus = 'DONE'")
    fun observeAiDoneCount(): Flow<Int>

    /** 原子抢占：PENDING → PROCESSING，affected rows=1 才说明抢到了 */
    @Query("UPDATE images SET aiStatus = 'PROCESSING', aiError = NULL WHERE id = :id AND aiStatus = 'PENDING'")
    suspend fun claimAi(id: String): Int

    /** 恢复中断卡住的 PROCESSING（app 被杀/前次处理没写完） */
    @Query("UPDATE images SET aiStatus = 'PENDING' WHERE aiStatus = 'PROCESSING'")
    suspend fun recoverStuckProcessing()

    @Query("UPDATE images SET aiStatus = 'PENDING', aiSource = NULL, aiError = NULL WHERE aiStatus = 'FAILED'")
    suspend fun retryFailedAi()

    @Query("UPDATE images SET aiStatus = 'PENDING', aiSource = NULL, aiError = NULL WHERE id = :id AND aiStatus != 'PROCESSING'")
    suspend fun retryAiForImage(id: String)

    @Query("SELECT * FROM images WHERE syncStatus != 'SYNCED' ORDER BY collectedAt ASC")
    suspend fun getPendingSync(): List<CollectedImage>
}
