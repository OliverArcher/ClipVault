package com.oliverarcher.clipvault.sync

import com.oliverarcher.clipvault.data.repository.ImageRepository
import javax.inject.Inject
import javax.inject.Singleton

/** 单删、批量删除的统一入口；云端墓碑由下一次手动同步统一处理。 */
@Singleton
class ImageDeletionManager @Inject constructor(
    private val repo: ImageRepository
) {
    suspend fun delete(id: String): Boolean = repo.delete(id)

    suspend fun deleteAll(ids: Set<String>): Int = repo.deleteAll(ids)
}
