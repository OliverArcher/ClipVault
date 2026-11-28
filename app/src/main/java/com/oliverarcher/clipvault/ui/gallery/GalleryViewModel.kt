package com.oliverarcher.clipvault.ui.gallery

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oliverarcher.clipvault.ai.AiProcessingService
import com.oliverarcher.clipvault.ai.AiProgress
import com.oliverarcher.clipvault.ai.CloudVlmClient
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
    @ApplicationContext private val context: Context
) : ViewModel() {
    val images = repo.observePublic()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val aiPendingCount = repo.observeAiPendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val aiFailedCount = repo.observeAiFailedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val lastAiError = repo.observeLastAiError()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val aiProgress = AiProgress.state
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            AiProgress.Snapshot(done = 0, total = 0)
        )

    private val _aiConfigured = MutableStateFlow(false)
    val aiConfigured = _aiConfigured.asStateFlow()

    init {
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

    fun sync(onResult: (String) -> Unit) {
        viewModelScope.launch {
            webDavClient.awaitInitialized()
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
     * 触发云端 AI 处理前台服务（通知保活，单张失败不中断）。
     */
    fun processAiQueue() {
        if (!cloudClient.isConfigured()) {
            Log.d(TAG, "AI not configured")
            return
        }
        AiProcessingService.start(context)
    }

    /**
     * 一键重试所有云端识别失败的图片。
     */
    fun retryFailedAi() {
        if (!cloudClient.isConfigured()) {
            Log.d(TAG, "retry skipped: AI not configured")
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.retryFailedAi() }
            AiProcessingService.start(context)
        }
    }
}
