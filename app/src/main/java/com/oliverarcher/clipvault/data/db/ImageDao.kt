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

    /** 批量切换隐私标记；用于多选「移到隐私」或「移回主页」。 */
    @Query("UPDATE images SET isPrivate = :value WHERE id IN (:ids)")
    suspend fun setPrivacy(ids: List<String>, value: Boolean)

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

    @Query("SELECT COUNT(*) FROM images WHERE aiStatus = 'FAILED' AND tags = ''")
    fun observeAiFailedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM images WHERE aiStatus = 'DONE'")
    fun observeAiDoneCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM images WHERE aiStatus = 'PROCESSING' AND aiSource = 'LOCAL'")
    fun observeLocalAiProcessingCount(): Flow<Int>

    @Query("SELECT * FROM images WHERE tags = '' AND aiStatus IN ('PENDING', 'FAILED') ORDER BY collectedAt ASC")
    suspend fun getLocalFallbackCandidates(): List<CollectedImage>

    /** 原子抢占：PENDING → PROCESSING，affected rows=1 才说明抢到了 */
    @Query("UPDATE images SET aiStatus = 'PROCESSING' WHERE id = :id AND aiStatus = 'PENDING'")
    suspend fun claimAi(id: String): Int

    @Query("UPDATE images SET aiStatus = 'PROCESSING', aiSource = 'LOCAL' WHERE id = :id AND tags = '' AND aiStatus IN ('PENDING', 'FAILED')")
    suspend fun claimLocalAi(id: String): Int

    /** 恢复中断卡住的 PROCESSING（app 被杀/前次处理没写完） */
    @Query("UPDATE images SET aiStatus = 'PENDING' WHERE aiStatus = 'PROCESSING'")
    suspend fun recoverStuckProcessing()

    @Query("UPDATE images SET aiStatus = 'PENDING', aiSource = NULL WHERE aiStatus = 'FAILED' AND tags = ''")
    suspend fun retryFailedAi()

    @Query("SELECT * FROM images WHERE syncStatus != 'SYNCED' ORDER BY collectedAt ASC")
    suspend fun getPendingSync(): List<CollectedImage>
}
