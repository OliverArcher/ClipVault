package com.oliverarcher.clipvault

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.oliverarcher.clipvault.ai.AiProcessingService
import com.oliverarcher.clipvault.ai.AiWorkerRequester
import com.oliverarcher.clipvault.data.repository.ImageRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltAndroidApp
class ClipVaultApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var aiWorkerRequester: AiWorkerRequester

    @Inject
    lateinit var imageRepository: ImageRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

        appScope.launch {
            cleanupLegacyLocalModels()
            // 仅在进程冷启动时恢复一次中断的 PROCESSING 状态，避免页面跳转误打断运行中任务
            imageRepository.recoverStuckProcessing()
            aiWorkerRequester.enqueue()
        }
    }

    private fun cleanupLegacyLocalModels() {
        val legacyFiles = listOf(
            "MiniCPM-V-4_6-Q4_K_M.gguf",
            "MiniCPM-V-4_6-Q4_K_M.gguf.part",
            "mmproj-model-f16.gguf",
            "mmproj-model-f16.gguf.part",
            ".import.tmp.gguf"
        )
        legacyFiles.forEach { name ->
            val file = File(filesDir, name)
            if (file.exists()) {
                val deleted = file.delete()
                Log.i("ClipVaultApp", "Removed legacy local model file $name: $deleted")
            }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
