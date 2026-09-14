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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

private const val TAG = "AiService"

/**
 * AI 处理前台服务：带常驻通知保活。
 *
 * - 前台触发：收藏完成 / 设置页保存 / 画廊点按指示器
 * - 后台触发：WorkManager Worker（有 FGS 启动豁免）
 * - 处理循环：claim → 云端 VLM → 写库，单张失败不中断，整批连续两轮失败才放弃
 */
@AndroidEntryPoint
class AiProcessingService : Service() {

    @Inject
    lateinit var repo: ImageRepository

    @Inject
    lateinit var cloudClient: CloudVlmClient

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        if (started) return
        started = true
        scope.launch { runQueue() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        started = false
        super.onDestroy()
    }

    private suspend fun runQueue() {
        // startForegroundService 后 5 秒内必须 startForeground
        startForeground(NOTIF_ID, buildNotification("AI 处理", "准备中...", true))

        if (!cloudClient.isConfigured()) {
            Log.w(TAG, "cloud API not configured, stop")
            stopForeground(true)
            stopSelf()
            return
        }

        var total = repo.getPendingAi().size
        if (total == 0) {
            Log.d(TAG, "queue empty")
            stopForeground(true)
            stopSelf()
            return
        }

        // 发布本次会话进度：UiProcess 总数 + 累计已完成
        AiProgress.reset(total)
        var totalDone = 0
        var stuckRounds = 0

        while (true) {
            val pending = repo.getPendingAi()
            if (pending.isEmpty()) break

            var progress = 0
            for (img in pending.take(10)) {
                if (!repo.claimAiProcessing(img.id)) continue
                val path = File(filesDir, img.relativePath).absolutePath
                val result = cloudClient.processImage(path)
                if (result != null && result.tags.isNotEmpty()) {
                    repo.update(
                        img.copy(
                            aiStatus = AiStatus.DONE,
                            aiSource = AiSource.CLOUD,
                            tags = result.tags,
                            ocrText = result.ocrText,
                            aiProcessedAt = System.currentTimeMillis()
                        )
                    )
                    totalDone++
                    AiProgress.incrementDone()
                    Log.d(TAG, "done: ${img.fileName} tags=${result.tags}")
                    showNotification("AI 处理中", "($totalDone/$total)", true)
                    progress++
                } else {
                    // 单张失败放回队列，继续处理其他
                    repo.update(img.copy(aiStatus = AiStatus.PENDING))
                    Log.w(TAG, "failed: ${img.fileName}, will retry")
                }
            }

            if (progress == 0) {
                if (stuckRounds >= 1) {
                    // 连续两轮零进展，放弃剩余
                    repo.getPendingAi().forEach {
                        repo.update(it.copy(aiStatus = AiStatus.FAILED))
                    }
                    break
                }
                stuckRounds++
                delay(8000)
            } else {
                stuckRounds = 0
            }
        }

        stopForeground(true)
        showNotification(
            "AI 处理完成",
            if (totalDone > 0) "已处理 $totalDone 张" else "没有可处理的图片",
            false
        )
        // 本次会话结束：清零进度，主页 chip恢复静态
        AiProgress.clear()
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
