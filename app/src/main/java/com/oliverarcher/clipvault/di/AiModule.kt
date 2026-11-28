package com.oliverarcher.clipvault.di

import com.oliverarcher.clipvault.ai.CloudVlmClient
import com.oliverarcher.clipvault.data.settings.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AiModule {

    @Provides
    @Singleton
    fun provideCloudVlmClient(
        settingsRepo: SettingsRepository
    ): CloudVlmClient {
        val client = CloudVlmClient()
        // 同时监听 URL / Key / 模型名，任一项变更或清空都能即时刷新内存配置。
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            combine(
                settingsRepo.cloudApiUrl,
                settingsRepo.cloudApiKey,
                settingsRepo.cloudModel
            ) { url, key, model -> Triple(url, key, model) }
                .collect { (url, key, model) ->
                    client.configure(url, key, model)
                }
        }
        return client
    }
}
