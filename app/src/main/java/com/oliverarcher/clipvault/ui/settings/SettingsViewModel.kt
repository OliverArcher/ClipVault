package com.oliverarcher.clipvault.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oliverarcher.clipvault.ai.CloudVlmClient
import com.oliverarcher.clipvault.ai.AiProcessingService
import com.oliverarcher.clipvault.ai.ModelManager
import com.oliverarcher.clipvault.data.repository.ImageRepository
import com.oliverarcher.clipvault.data.settings.SettingsRepository
import com.oliverarcher.clipvault.sync.WebDavClient
import com.oliverarcher.clipvault.sync.WebDavSyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepo: SettingsRepository,
    private val webDavClient: WebDavClient,
    private val syncManager: WebDavSyncManager,
    private val cloudVlmClient: CloudVlmClient,
    private val modelManager: ModelManager,
    private val imageRepo: ImageRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {

    // 本地输入状态（用户编辑时实时更新，点保存时才持久化）
    private val _webDavUrl = MutableStateFlow("")
    val webDavUrl = _webDavUrl.asStateFlow()

    private val _webDavUser = MutableStateFlow("")
    val webDavUser = _webDavUser.asStateFlow()

    private val _webDavPassword = MutableStateFlow("")
    val webDavPassword = _webDavPassword.asStateFlow()

    private val _cloudApiUrl = MutableStateFlow("")
    val cloudApiUrl = _cloudApiUrl.asStateFlow()

    private val _cloudApiKey = MutableStateFlow("")
    val cloudApiKey = _cloudApiKey.asStateFlow()

    private val _cloudModel = MutableStateFlow("")
    val cloudModel = _cloudModel.asStateFlow()

    private val _localModelPath = MutableStateFlow("")
    val localModelPath = _localModelPath.asStateFlow()

    // 测试连接状态
    private val _webDavTestResult = MutableStateFlow<String?>(null)
    val webDavTestResult = _webDavTestResult.asStateFlow()

    private val _apiTestResult = MutableStateFlow<String?>(null)
    val apiTestResult = _apiTestResult.asStateFlow()

    private val _syncResult = MutableStateFlow<String?>(null)
    val syncResult = _syncResult.asStateFlow()

    private val _isTesting = MutableStateFlow(false)

    // 端侧模型
    val modelStatus = modelManager.status

    init {
        modelManager.refreshLocalStatus()
    }

    fun downloadLlm() { viewModelScope.launch { modelManager.downloadLlm() } }
    fun downloadMmproj() { viewModelScope.launch { modelManager.downloadMmproj() } }
    fun importModel(uri: Uri) { viewModelScope.launch { modelManager.importFrom(uri) } }
    fun clearModelError() { modelManager.clearError() }
    val isTesting = _isTesting.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing = _isSyncing.asStateFlow()

    init {
        // 一次性从 DataStore 加载到 _state，不再持续 collect。避免用户输入的过程中被 DataStore 回调反向覆盖。
        viewModelScope.launch {
            _webDavUrl.value = settingsRepo.webDavUrl.first()
            _webDavUser.value = settingsRepo.webDavUser.first()
            _webDavPassword.value = settingsRepo.webDavPassword.first()
            _cloudApiUrl.value = settingsRepo.cloudApiUrl.first()
            _cloudApiKey.value = settingsRepo.cloudApiKey.first()
            _cloudModel.value = settingsRepo.cloudModel.first()
            _localModelPath.value = settingsRepo.localModelPath.first()
        }
    }

    fun setWebDavUrl(v: String) { _webDavUrl.value = v }
    fun setWebDavUser(v: String) { _webDavUser.value = v }
    fun setWebDavPassword(v: String) { _webDavPassword.value = v }
    fun setCloudApiUrl(v: String) { _cloudApiUrl.value = v }
    fun setCloudApiKey(v: String) { _cloudApiKey.value = v }
    fun setCloudModel(v: String) { _cloudModel.value = v }
    fun setLocalModelPath(v: String) { _localModelPath.value = v }

    // 保存 WebDAV 配置
    fun saveWebDavConfig() {
        viewModelScope.launch {
            settingsRepo.setWebDavUrl(_webDavUrl.value)
            settingsRepo.setWebDavUser(_webDavUser.value)
            settingsRepo.setWebDavPassword(_webDavPassword.value)
        }
    }

    // 保存 AI API 配置
    fun saveApiConfig() {
        viewModelScope.launch {
            settingsRepo.setCloudApiUrl(_cloudApiUrl.value)
            settingsRepo.setCloudApiKey(_cloudApiKey.value)
            settingsRepo.setCloudModel(_cloudModel.value)
            cloudVlmClient.configure(_cloudApiUrl.value, _cloudApiKey.value, _cloudModel.value)
            if (cloudVlmClient.isConfigured()) {
                // 用户重新配置云端 AI 即表示重试：恢复无标签失败项并立即重启云端队列。
                withContext(Dispatchers.IO) { imageRepo.retryFailedAi() }
                AiProcessingService.start(context)
            }
        }
    }

    // 测试 WebDAV 连接
    fun testWebDavConnection() {
        if (_webDavUrl.value.isBlank()) {
            _webDavTestResult.value = "请填写服务器地址"
            return
        }
        _isTesting.value = true
        _webDavTestResult.value = null
        viewModelScope.launch {
            try {
                webDavClient.configure(
                    _webDavUrl.value,
                    _webDavUser.value,
                    _webDavPassword.value
                )
                val (success, message) = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    webDavClient.testConnection()
                }
                _webDavTestResult.value = message
            } catch (e: Exception) {
                _webDavTestResult.value = "错误: ${e.message ?: "未知"}"
            } finally {
                _isTesting.value = false
            }
        }
    }

    // 测试 AI API 连接（简单发一个 text 请求）
    fun testApiConnection() {
        if (_cloudApiUrl.value.isBlank()) {
            _apiTestResult.value = "请填写 API 地址"
            return
        }
        _isTesting.value = true
        _apiTestResult.value = null
        viewModelScope.launch {
            _apiTestResult.value = withContext(Dispatchers.IO) {
                try {
                    val url = java.net.URL("${CloudVlmClient.buildEndpoint(_cloudApiUrl.value)}/chat/completions")
                    val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15000
                        readTimeout = 15000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("Authorization", "Bearer ${_cloudApiKey.value.trim()}")
                    }
                    val body = """{"model":"${_cloudModel.value.trim().ifBlank { "test" }}","messages":[{"role":"user","content":"hi"}],"max_tokens":1}"""
                    conn.outputStream.use { it.write(body.toByteArray()) }
                    val code = conn.responseCode
                    conn.disconnect()
                    if (code in 200..299) "连接成功 (HTTP $code)" else "连接失败 (HTTP $code)"
                } catch (e: Exception) {
                    "错误: ${e.message ?: "未知"}"
                }
            }
            _isTesting.value = false
        }
    }

    // 手动触发同步
    fun triggerSync() {
        _isSyncing.value = true
        _syncResult.value = null
        viewModelScope.launch {
            // 先确保 WebDAV 配置已应用
            webDavClient.configure(
                _webDavUrl.value,
                _webDavUser.value,
                _webDavPassword.value
            )
            val result = syncManager.sync()
            _syncResult.value = result.message
            _isSyncing.value = false
        }
    }
}
