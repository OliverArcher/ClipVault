package com.oliverarcher.clipvault.data.repository

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.oliverarcher.clipvault.data.db.AppDatabase
import com.oliverarcher.clipvault.data.db.ImageDao
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.PendingRemoteDeletion
import com.oliverarcher.clipvault.util.FileUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImageRepository @Inject constructor(
    private val dao: ImageDao,
    private val database: AppDatabase,
    @ApplicationContext private val context: Context
) {
    fun observeAll(): Flow<List<CollectedImage>> = dao.observeAll()

    suspend fun getAll(): List<CollectedImage> = dao.getAll()

    fun observePublic(): Flow<List<CollectedImage>> = dao.observePublic()

    fun observePrivate(): Flow<List<CollectedImage>> = dao.observePrivate()

    suspend fun setPrivacy(ids: Collection<String>, value: Boolean) {
        if (ids.isEmpty()) return
        dao.setPrivacy(ids.toList(), value, System.currentTimeMillis())
    }

    fun search(query: String): Flow<List<CollectedImage>> = dao.search(query)

    fun observeById(id: String): Flow<CollectedImage?> = dao.observeById(id)

    suspend fun getById(id: String): CollectedImage? = dao.getById(id)

    suspend fun getLatest(): CollectedImage? = dao.getLatest()

    suspend fun findByHash(hash: String): CollectedImage? = dao.findByHash(hash)

    suspend fun insert(image: CollectedImage) = dao.insert(image)

    suspend fun update(image: CollectedImage) = dao.update(image)

    /**
     * 原子提交删除意图：先在同一事务内写云端墓碑并删数据库条目，再清理文件。
     * 文件清理失败不会让已删除条目重新出现在 UI；Worker 会按墓碑再次幂等清理。
     */
    suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        val image = dao.getById(id) ?: return@withContext true
        database.withTransaction {
            dao.enqueueRemoteDeletion(PendingRemoteDeletion.from(image))
            dao.delete(image.id)
        }
        deleteLocalFile(image.relativePath)
        Log.d("ImageRepository", "Delete committed: ${image.id.take(8)}")
        true
    }

    suspend fun deleteAll(ids: Set<String>): Int = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext 0
        val images = ids.mapNotNull { dao.getById(it) }
        if (images.isEmpty()) return@withContext 0
        database.withTransaction {
            images.forEach { image ->
                dao.enqueueRemoteDeletion(PendingRemoteDeletion.from(image))
                dao.delete(image.id)
            }
        }
        images.forEach { deleteLocalFile(it.relativePath) }
        images.size
    }

    /**
     * 仅清理本地记录与文件，不写入云端删除墓碑（用于消费云端删除台账）。
     */
    suspend fun deleteLocalOnly(image: CollectedImage): Boolean = withContext(Dispatchers.IO) {
        dao.delete(image.id)
        if (!dao.hasLiveImageAtPath(image.relativePath)) {
            deleteLocalFile(image.relativePath)
        }
        Log.d("ImageRepository", "Local-only delete applied from cloud ledger: ${image.id.take(8)}")
        true
    }

    suspend fun getPendingRemoteDeletions(): List<PendingRemoteDeletion> =
        dao.getPendingRemoteDeletions()

    suspend fun completeRemoteDeletion(imageId: String) =
        dao.completeRemoteDeletion(imageId)

    suspend fun getPendingRemoteDeletionCount(): Int =
        dao.getPendingRemoteDeletionCount()

    suspend fun hasPendingRemoteDeletion(fileName: String): Boolean =
        dao.hasPendingRemoteDeletion(fileName)

    suspend fun hasLiveImageAtPath(relativePath: String): Boolean =
        dao.hasLiveImageAtPath(relativePath)

    /** 远端下载落库前的最终事务闸门，避免删除与同步竞态使条目复活。 */
    suspend fun insertUnlessPendingRemoteDeletion(image: CollectedImage): Boolean =
        database.withTransaction {
            if (dao.hasPendingRemoteDeletion(image.fileName)) {
                false
            } else {
                dao.insert(image)
                true
            }
        }

    private fun deleteLocalFile(relativePath: String): Boolean {
        val file = java.io.File(context.filesDir, relativePath)
        val deleted = !file.exists() || FileUtils.deleteFile(context, relativePath)
        if (!deleted) Log.w("ImageRepository", "Local file delete pending: $relativePath")
        return deleted
    }

    suspend fun getPendingAi(): List<CollectedImage> = dao.getPendingAi()

    suspend fun getLatestPendingAi(): CollectedImage? = dao.getLatestPendingAi()

    fun observeAiPendingCount(): Flow<Int> = dao.observeAiPendingCount()

    fun observeAiFailedCount(): Flow<Int> = dao.observeAiFailedCount()

    fun observeLastAiError(): Flow<String?> = dao.observeLastAiError()

    /** @return true 表示成功抢占这张图的处理权 */
    suspend fun claimAiProcessing(id: String): Boolean = dao.claimAi(id) == 1

    suspend fun recoverStuckProcessing() = dao.recoverStuckProcessing()

    suspend fun retryFailedAi() = dao.retryFailedAi()

    suspend fun retryAiForImage(id: String) = dao.retryAiForImage(id)

    suspend fun getPendingSync(): List<CollectedImage> = dao.getPendingSync()
}
