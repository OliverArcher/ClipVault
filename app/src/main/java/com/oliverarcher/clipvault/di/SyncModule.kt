package com.oliverarcher.clipvault.di

import com.oliverarcher.clipvault.data.settings.SettingsRepository
import com.oliverarcher.clipvault.sync.WebDavClient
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
object SyncModule {

    @Provides
    @Singleton
    fun provideWebDavClient(
        settingsRepo: SettingsRepository
    ): WebDavClient {
        val client = WebDavClient()
        // 同时监听地址、账号、密码，任意一项修改或清空都会即时更新客户端。
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            combine(
                settingsRepo.webDavUrl,
                settingsRepo.webDavUser,
                settingsRepo.webDavPassword
            ) { url, user, password -> Triple(url, user, password) }
                .collect { (url, user, password) ->
                    client.configure(url, user, password)
                }
        }
        return client
    }
}
