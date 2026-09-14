package com.oliverarcher.clipvault.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.oliverarcher.clipvault.R
import com.oliverarcher.clipvault.data.model.AiSource
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.repository.ImageRepository
import dagger.hilt.android.AndroidEntryPoint
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 用户主动触发的端侧兜底队列；不参与默认导入路径。 */
@AndroidEntryPoint
class LocalAiProcessingService : Service() {
    @Inject lateinit var repo: ImageRepository
    @Inject lateinit var localEngine: LocalVlmEngine

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(AiProcessingService.CHANNEL_ID, "AI 处理", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(NOTIF_ID, notification("端侧 AI 准备中", true))
        scope.launch { runQueue() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private suspend fun runQueue() {
        val candidates = repo.getLocalFallbackCandidates()
        val total = candidates.size
        var done = 0
        var failed = 0
        for (image in candidates) {
            if (!repo.claimLocalAiProcessing(image.id)) continue
            notify("端侧 AI 处理中 (${done + failed + 1}/$total)", true)
            runCatching {
                localEngine.processImage(File(filesDir, image.relativePath).absolutePath)
            }.onSuccess { result ->
                repo.update(image.copy(
                    aiStatus = AiStatus.DONE,
                    aiSource = AiSource.LOCAL,
                    tags = result.tags.distinct().take(4),
                    ocrText = result.ocrText,
                    aiProcessedAt = System.currentTimeMillis()
                ))
                done++
            }.onFailure { e ->
                Log.e(TAG, "Local AI failed: ${image.fileName}", e)
                repo.update(image.copy(aiStatus = AiStatus.FAILED))
                failed++
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        notify("端侧 AI 完成：$done 张" + if (failed > 0) "，失败 $failed 张" else "", false)
        stopSelf()
    }

    private fun notify(text: String, ongoing: Boolean) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(text, ongoing))
    }

    private fun notification(text: String, ongoing: Boolean): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        return Notification.Builder(this, AiProcessingService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_gallery)
            .setContentTitle("ClipVault")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .apply {
                if (launch != null) setContentIntent(PendingIntent.getActivity(this@LocalAiProcessingService, 0, launch,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }.build()
    }

    companion object {
        private const val TAG = "LocalAiService"
        private const val NOTIF_ID = 1002
        fun start(context: Context) = context.startForegroundService(Intent(context, LocalAiProcessingService::class.java))
    }
}
