package com.oliverarcher.clipvault.ai

import android.content.Context
import android.util.Log
import com.oliverarcher.clipvault.data.model.AiSource
import com.oliverarcher.clipvault.data.model.AiStatus
import com.oliverarcher.clipvault.data.model.SyncStatus
import com.oliverarcher.clipvault.data.repository.ImageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "AiQueueRunner"
private const val MAX_ATTEMPTS_PER_IMAGE = 2

/**
 * 云端 AI 识别队列统一执行器（前台 Service 与后台 Worker 共用）。
 *
 * - 等待配置完成冷启动加载后再判断是否已配置
 * - 使用 Mutex 串行化，防止多入口重复抢占或并发跑队列
 * - 单张图独立计数重试，避免某张图失败连累同期新导入图片
 */
@Singleton
class AiQueueRunner @Inject constructor(
    private val repo: ImageRepository,
    private val cloudClient: CloudVlmClient,
    @ApplicationContext private val context: Context
) {
    data class RunSummary(
        val done: Int = 0,
        val failed: Int = 0,
        val configured: Boolean = true,
        val skippedBusy: Boolean = false
    )

    private val runMutex = Mutex()

    suspend fun run(
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): RunSummary {
        if (!runMutex.tryLock()) {
            Log.d(TAG, "queue already running, skip duplicate trigger")
            return RunSummary(skippedBusy = true)
        }
        try {
            cloudClient.awaitInitialized()
            if (!cloudClient.isConfigured()) {
                Log.w(TAG, "cloud API not configured, stop")
                return RunSummary(configured = false)
            }

            var totalDone = 0
            var totalFailed = 0
            var total = 0
            val attempts = mutableMapOf<String, Int>()

            while (true) {
                val pending = repo.getPendingAi()
                if (pending.isEmpty()) break

                total = maxOf(total, totalDone + pending.size)
                AiProgress.update(totalDone, total)

                var batchSucceeded = 0
                var hadRetryableFailure = false

                for (img in pending.take(10)) {
                    if (!repo.claimAiProcessing(img.id)) continue
                    val path = File(context.filesDir, img.relativePath).absolutePath
                    when (val outcome = cloudClient.processImage(path)) {
                        is CloudVlmClient.ProcessOutcome.Success -> {
                            val now = System.currentTimeMillis()
                            repo.update(
                                img.copy(
                                    aiStatus = AiStatus.DONE,
                                    aiSource = AiSource.CLOUD,
                                    tags = outcome.tags,
                                    ocrText = outcome.ocrText,
                                    aiError = null,
                                    aiProcessedAt = now,
                                    metadataUpdatedAt = now,
                                    syncStatus = SyncStatus.LOCAL_ONLY
                                )
                            )
                            totalDone++
                            batchSucceeded++
                            total = maxOf(total, totalDone)
                            AiProgress.update(totalDone, total)
                            onProgress(totalDone, total)
                            Log.d(TAG, "done: ${img.fileName} tags=${outcome.tags}")
                        }

                        is CloudVlmClient.ProcessOutcome.Failure -> {
                            val attempt = (attempts[img.id] ?: 0) + 1
                            attempts[img.id] = attempt
                            if (outcome.retryable && attempt < MAX_ATTEMPTS_PER_IMAGE) {
                                repo.update(
                                    img.copy(
                                        aiStatus = AiStatus.PENDING,
                                        aiError = outcome.reason
                                    )
                                )
                                hadRetryableFailure = true
                                Log.w(TAG, "retry scheduled ($attempt): ${img.fileName}, reason=${outcome.reason}")
                            } else {
                                repo.update(
                                    img.copy(
                                        aiStatus = AiStatus.FAILED,
                                        aiError = outcome.reason
                                    )
                                )
                                totalFailed++
                                Log.w(TAG, "failed permanently for this run: ${img.fileName}, reason=${outcome.reason}")
                            }
                        }
                    }
                }

                if (batchSucceeded == 0 && hadRetryableFailure) {
                    delay(3000)
                }
            }

            return RunSummary(done = totalDone, failed = totalFailed, configured = true)
        } finally {
            AiProgress.clear()
            runMutex.unlock()
        }
    }
}
