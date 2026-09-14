package com.oliverarcher.clipvault.ui.gallery

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oliverarcher.clipvault.ai.AiProcessingService
import com.oliverarcher.clipvault.ai.CloudVlmClient
import com.oliverarcher.clipvault.ai.LocalAiProcessingService
import com.oliverarcher.clipvault.ai.ModelManager
import com.oliverarcher.clipvault.data.repository.ImageRepository
import com.oliverarcher.clipvault.sync.ImageDeletionManager
import com.oliverarcher.clipvault.sync.WebDavClient
import com.oliverarcher.clipvault.sync.WebDavSyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val TAG = "GalleryVM"

@HiltViewModel
class GalleryViewModel @Inject constructor(
    private val repo: ImageRepository,
    private val syncManager: WebDavSyncManager,
    private val deletionManager: ImageDeletionManager,
    private val webDavClient: WebDavClient,
    private val cloudClient: CloudVlmClient,
    private val modelManager: ModelManager,
    @ApplicationContext private val context: Context
) : ViewModel() {
    val images = repo.observePublic()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** PrivacyScreen 复用本 ViewModel 但只看私有列表。 */
    val privateImagesForScreen = repo.observePrivate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val aiPendingCount = repo.observeAiPendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val aiFailedCount = repo.observeAiFailedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // 本次会话进度：AiProcessingService 会重置 total、逐张 incrementDone。
    val aiProgress = com.oliverarcher.clipvault.ai.AiProgress.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000),
            com.oliverarcher.clipvault.ai.AiProgress.Snapshot(done = 0, total = 0))

    val localAiProcessingCount = repo.observeLocalAiProcessingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val localModelStatus = modelManager.status

    // 云端 API 配置就绪状态（冷启动时 DataStore 异步加载）
    private val _aiConfigured = MutableStateFlow(false)
    val aiConfigured = _aiConfigured.asStateFlow()

    init {
        // 恢复上次中断卡住的 PROCESSING 状态
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.recoverStuckProcessing() }
        }
        modelManager.refreshLocalStatus()
        viewModelScope.launch {
            cloudClient.configured.collect { _aiConfigured.value = it }
        }
    }

    fun deleteImages(ids: Set<String>) {
        viewModelScope.launch { deletionManager.deleteAll(ids) }
    }

    /** 将选中的图片迁到隐私分类。文件不移动，只是从主页与多选里消失。 */
    fun moveSelectedToPrivate(ids: Set<String>) {
        viewModelScope.launch {
            repo.setPrivacy(ids, true)
        }
    }

    /** 将选中的图片移回主页公开分类。 */
    fun moveSelectedToPublic(ids: Set<String>) {
        viewModelScope.launch {
            repo.setPrivacy(ids, false)
        }
    }

    fun sync(onResult: (String) -> Unit) {
        viewModelScope.launch {
            if (!webDavClient.isConfigured()) {
                onResult("WebDAV 未配置")
                return@launch
            }
            onResult("同步中...")
            val result = withContext(Dispatchers.IO) { syncManager.sync() }
            onResult(result.message)
        }
    }

    /**
     * 触发 AI 处理前台服务（通知保活，单张失败不中断）。
     */
    fun processAiQueue() {
        if (!cloudClient.isConfigured()) {
            Log.d(TAG, "AI not configured")
            return
        }
        AiProcessingService.start(context)
    }

    fun processWithLocalAi(): Boolean {
        val ready = modelManager.status.value.let { it.llmReady && it.mmprojReady }
        if (!ready) return false
        LocalAiProcessingService.start(context)
        return true
    }
}
