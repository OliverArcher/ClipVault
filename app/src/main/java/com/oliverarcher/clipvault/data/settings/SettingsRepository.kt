package com.oliverarcher.clipvault.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "smartclip_settings")

/**
 * 清除从 1Password 等密码管理器复制粘贴时可能带入的不可见字符。
 * 1Password 复制时常带零宽空格、零宽连接符、BOM 等，String.trim() 不会去掉这些，
 * 它们会被原样写入 Basic Auth，服务器收到的密码与原始不一致 → 401。
 *
 * 清掉：零宽字符族 (U+200B/C/D, U+2060, U+FEFF) + 各种空格变体 (NBSP、em/en space、ideographic space)
 *      + ASCII 控制字符 (U+0000-U+001F, U+007F)
 * 保留：普通空格 U+0020（用户可能真用空格当密码）、可打印 ASCII、Unicode 文字
 */
internal fun sanitizeSecret(s: String): String {
    return s.replace(Regex("[\\u0000-\\u001F\\u007F\\u00A0\\u1680\\u200B-\\u200D\\u2028\\u2029\\u202F\\u205F\\u2060\\u3000\\uFEFF]"), "")
        .trim()
}

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    // WebDAV
    val webDavUrl: Flow<String> = context.dataStore.data.map { it[KEY_WEBDAV_URL] ?: "" }
    val webDavUser: Flow<String> = context.dataStore.data.map { it[KEY_WEBDAV_USER] ?: "" }
    val webDavPassword: Flow<String> = context.dataStore.data.map { it[KEY_WEBDAV_PASSWORD] ?: "" }

    // AI API
    val cloudApiUrl: Flow<String> = context.dataStore.data.map { it[KEY_CLOUD_API_URL] ?: "" }
    val cloudApiKey: Flow<String> = context.dataStore.data.map { it[KEY_CLOUD_API_KEY] ?: "" }
    val cloudModel: Flow<String> = context.dataStore.data.map { it[KEY_CLOUD_MODEL] ?: "" }

    // 端侧模型
    val localModelPath: Flow<String> = context.dataStore.data.map { it[KEY_LOCAL_MODEL_PATH] ?: "" }

    suspend fun setWebDavUrl(v: String) { context.dataStore.edit { it[KEY_WEBDAV_URL] = v.trim() } }
    suspend fun setWebDavUser(v: String) { context.dataStore.edit { it[KEY_WEBDAV_USER] = v.trim() } }
    suspend fun setWebDavPassword(v: String) { context.dataStore.edit { it[KEY_WEBDAV_PASSWORD] = sanitizeSecret(v) } }
    suspend fun setCloudApiUrl(v: String) { context.dataStore.edit { it[KEY_CLOUD_API_URL] = v.trim() } }
    suspend fun setCloudApiKey(v: String) { context.dataStore.edit { it[KEY_CLOUD_API_KEY] = sanitizeSecret(v) } }
    suspend fun setCloudModel(v: String) { context.dataStore.edit { it[KEY_CLOUD_MODEL] = v.trim() } }
    suspend fun setLocalModelPath(v: String) { context.dataStore.edit { it[KEY_LOCAL_MODEL_PATH] = v.trim() } }

    companion object {
        private val KEY_WEBDAV_URL = stringPreferencesKey("webdav_url")
        private val KEY_WEBDAV_USER = stringPreferencesKey("webdav_user")
        private val KEY_WEBDAV_PASSWORD = stringPreferencesKey("webdav_password")
        private val KEY_CLOUD_API_URL = stringPreferencesKey("cloud_api_url")
        private val KEY_CLOUD_API_KEY = stringPreferencesKey("cloud_api_key")
        private val KEY_CLOUD_MODEL = stringPreferencesKey("cloud_model")
        private val KEY_LOCAL_MODEL_PATH = stringPreferencesKey("local_model_path")
    }
}
