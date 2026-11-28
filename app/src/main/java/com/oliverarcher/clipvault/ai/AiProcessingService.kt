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
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TAG = "AiService"

/**
 * AI 处理前台服务：带常驻通知保活，具体调度委托给 [AiQueueRunner]。
 */
@AndroidEntryPoint
class AiProcessingService : Service() {

    @Inject
    lateinit var queueRunner: AiQueueRunner

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var processingJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startForeground(NOTIF_ID, buildNotification("AI 处理", "准备中...", true))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (processingJob?.isActive != true) {
            processingJob = scope.launch { runQueue() }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runQueue() {
        val summary = queueRunner.run { done, total ->
            showNotification("AI 处理中", "($done/$total)", true)
        }
        if (summary.skippedBusy) return

        stopForeground(STOP_FOREGROUND_REMOVE)
        if (!summary.configured) {
            stopSelf()
            return
        }

        if (summary.done > 0 || summary.failed > 0) {
            val text = buildString {
                if (summary.done > 0) append("已处理 ${summary.done} 张")
                if (summary.failed > 0) {
                    if (isNotEmpty()) append("，")
                    append("失败 ${summary.failed} 张（可点击重试）")
                }
            }
            showNotification("AI 处理完成", text, false)
        }
        stopSelf()
    }

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "AI 处理", NotificationManager.IMPORTANCE_LOW).apply {
                description = "AI 图片处理进度"
                setShowBadge(false)
            }
        )
    }

    private fun showNotification(title: String, text: String, ongoing: Boolean) {
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(NOTIF_ID, buildNotification(title, text, ongoing))
    }

    private fun buildNotification(title: String, text: String, ongoing: Boolean): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val b = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_gallery)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
        if (launch != null) {
            val pi = PendingIntent.getActivity(
                this, 0, launch,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            b.setContentIntent(pi)
        }
        return b.build()
    }

    companion object {
        const val CHANNEL_ID = "ai_processing"
        const val NOTIF_ID = 1001

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, AiProcessingService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "start failed (background restriction?)", e)
            }
        }
    }
}
