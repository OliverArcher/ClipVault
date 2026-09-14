package com.oliverarcher.clipvault.di

import android.content.Context
import com.oliverarcher.clipvault.data.settings.SettingsRepository
import com.oliverarcher.clipvault.sync.WebDavClient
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
object SyncModule {

    @Provides
    @Singleton
    fun provideWebDavClient(
        @ApplicationContext context: Context,
        settingsRepo: SettingsRepository
    ): WebDavClient {
        val client = WebDavClient()
        // 冷启动时从 DataStore 加载配置；之后任何一项变更都会重配置 client，
        // 避免“保存后重启App → client 未被重新喂值 → 同步提示未配置”这种状态丢失。
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            settingsRepo.webDavUrl.collect { url ->
                // 以 url 为驱动，其他两项在 DataStore 首次发射后再取一次即可
                if (url.isNotBlank()) {
                    val user = settingsRepo.webDavUser.first()
                    val password = settingsRepo.webDavPassword.first()
                    client.configure(url, user, password)
                }
            }
        }
        return client
    }
}
