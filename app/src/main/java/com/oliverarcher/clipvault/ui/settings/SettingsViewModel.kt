package com.oliverarcher.clipvault.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oliverarcher.clipvault.ai.AiProcessingService
import com.oliverarcher.clipvault.ai.CloudVlmClient
import com.oliverarcher.clipvault.data.repository.ImageRepository
import com.oliverarcher.clipvault.data.settings.SettingsRepository
import com.oliverarcher.clipvault.sync.WebDavClient
import com.oliverarcher.clipvault.sync.WebDavSyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepo: SettingsRepository,
    private val webDavClient: WebDavClient,
    private val syncManager: WebDavSyncManager,
    private val cloudVlmClient: CloudVlmClient,
    private val imageRepo: ImageRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {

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

    private val _webDavTestResult = MutableStateFlow<String?>(null)
    val webDavTestResult = _webDavTestResult.asStateFlow()

    private val _apiTestResult = MutableStateFlow<String?>(null)
    val apiTestResult = _apiTestResult.asStateFlow()

    private val _syncResult = MutableStateFlow<String?>(null)
    val syncResult = _syncResult.asStateFlow()

    private val _isTesting = MutableStateFlow(false)
    val isTesting = _isTesting.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing = _isSyncing.asStateFlow()

    init {
        viewModelScope.launch {
            _webDavUrl.value = settingsRepo.webDavUrl.first()
            _webDavUser.value = settingsRepo.webDavUser.first()
            _webDavPassword.value = settingsRepo.webDavPassword.first()
            _cloudApiUrl.value = settingsRepo.cloudApiUrl.first()
            _cloudApiKey.value = settingsRepo.cloudApiKey.first()
            _cloudModel.value = settingsRepo.cloudModel.first()
        }
    }

    fun setWebDavUrl(v: String) { _webDavUrl.value = v }
    fun setWebDavUser(v: String) { _webDavUser.value = v }
    fun setWebDavPassword(v: String) { _webDavPassword.value = v }
    fun setCloudApiUrl(v: String) { _cloudApiUrl.value = v }
    fun setCloudApiKey(v: String) { _cloudApiKey.value = v }
    fun setCloudModel(v: String) { _cloudModel.value = v }

    fun saveWebDavConfig() {
        viewModelScope.launch {
            settingsRepo.setWebDavUrl(_webDavUrl.value)
            settingsRepo.setWebDavUser(_webDavUser.value)
            settingsRepo.setWebDavPassword(_webDavPassword.value)
            webDavClient.configure(_webDavUrl.value, _webDavUser.value, _webDavPassword.value)
        }
    }

    fun saveApiConfig() {
        viewModelScope.launch {
            settingsRepo.setCloudApiUrl(_cloudApiUrl.value)
            settingsRepo.setCloudApiKey(_cloudApiKey.value)
            settingsRepo.setCloudModel(_cloudModel.value)
            cloudVlmClient.configure(_cloudApiUrl.value, _cloudApiKey.value, _cloudModel.value)
            if (cloudVlmClient.isConfigured()) {
                withContext(Dispatchers.IO) { imageRepo.retryFailedAi() }
                AiProcessingService.start(context)
            }
        }
    }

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
                val (_, message) = withContext(Dispatchers.IO) {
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

    fun testApiConnection() {
        _isTesting.value = true
        _apiTestResult.value = null
        viewModelScope.launch {
            val (_, message) = cloudVlmClient.testConnection(
                _cloudApiUrl.value,
                _cloudApiKey.value,
                _cloudModel.value
            )
            _apiTestResult.value = message
            _isTesting.value = false
        }
    }

    fun triggerSync() {
        _isSyncing.value = true
        _syncResult.value = null
        viewModelScope.launch {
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
