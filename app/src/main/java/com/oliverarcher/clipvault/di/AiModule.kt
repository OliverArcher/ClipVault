package com.oliverarcher.clipvault.di

import android.content.Context
import com.oliverarcher.clipvault.ai.CloudVlmClient
import com.oliverarcher.clipvault.data.settings.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AiModule {

    @Provides
    @Singleton
    fun provideCloudVlmClient(
        @ApplicationContext context: Context,
        settingsRepo: SettingsRepository
    ): CloudVlmClient {
        val client = CloudVlmClient()
        // 冷启动时从 DataStore 加载配置；之后任何一项变更都会重配置 client，
        // 避免“保存后重启App → client 未被重新喂值 → 云端 AI 提示未配置”这种状态丢失。
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            settingsRepo.cloudApiUrl.collect { url ->
                if (url.isNotBlank()) {
                    val key = settingsRepo.cloudApiKey.first()
                    val model = settingsRepo.cloudModel.first()
                    client.configure(url, key, model)
                }
            }
        }
        return client
    }
}
