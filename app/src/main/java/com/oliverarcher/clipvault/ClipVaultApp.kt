package com.oliverarcher.clipvault

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.oliverarcher.clipvault.ai.AiProcessingService
import com.oliverarcher.clipvault.ai.AiWorkerRequester
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class ClipVaultApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var aiWorkerRequester: AiWorkerRequester

    override fun onCreate() {
        super.onCreate()
        // AI 处理通知通道（LOW 重要性，无声）
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                AiProcessingService.CHANNEL_ID,
                "AI 处理",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "AI 图片处理进度"; setShowBadge(false) }
        )
        // 启动时补跑上次未完成的 AI 队列（Worker 会拉起前台服务）。
        aiWorkerRequester.enqueue()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
