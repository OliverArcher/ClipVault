package com.oliverarcher.clipvault.ui.detail

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oliverarcher.clipvault.ai.AiProcessingService
import com.oliverarcher.clipvault.ai.CloudVlmClient
import com.oliverarcher.clipvault.data.model.CollectedImage
import com.oliverarcher.clipvault.data.model.SyncStatus
import com.oliverarcher.clipvault.data.repository.ImageRepository
import com.oliverarcher.clipvault.sync.ImageDeletionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class DetailScope { Public, Private }

@HiltViewModel
class ImageDetailViewModel @Inject constructor(
    private val repo: ImageRepository,
    private val deletionManager: ImageDeletionManager,
    private val cloudClient: CloudVlmClient,
    @ApplicationContext private val context: Context
) : ViewModel() {

    fun getImage(id: String): Flow<CollectedImage?> = repo.observeById(id)

    // 左右滑动切换：仅当前作用域可见的子集，避免跨主页/隐私误跳转。
    val publicImages = repo.observePublic()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val privateImages = repo.observePrivate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 调用方等待本地事务提交成功后再退页，避免页面销毁取消删除协程。 */
    suspend fun deleteImage(id: String): Boolean = deletionManager.delete(id)

    fun updateTags(id: String, newTags: List<String>) {
        viewModelScope.launch {
            val img = repo.getById(id) ?: return@launch
            val clean = newTags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (clean == img.tags) return@launch
            val now = System.currentTimeMillis()
            repo.update(
                img.copy(
                    tags = clean,
                    aiProcessedAt = now,
                    metadataUpdatedAt = now,
                    syncStatus = SyncStatus.LOCAL_ONLY
                )
            )
        }
    }

    /**
     * 对单张识别失败的图片发起云端重试。
     * @return true 表示已入队并触发识别；false 表示云端 API 未配置
     */
    fun retryAi(id: String): Boolean {
        if (!cloudClient.isConfigured()) return false
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.retryAiForImage(id) }
            AiProcessingService.start(context)
        }
        return true
    }
}
