package com.oliverarcher.clipvault.ai

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

private const val TAG = "AiWorker"

/**
 * 后台 AI 队列补跑任务：直接在 WorkManager 协程内运行 [AiQueueRunner]，
 * 避免 Android 14+ 后台拉起 dataSync 前台服务被系统限制。
 */
@HiltWorker
class AiProcessingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val queueRunner: AiQueueRunner
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val summary = queueRunner.run()
        if (!summary.configured) {
            Log.d(TAG, "cloud API not configured, skip")
        }
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "smartclip_ai_processing"
    }
}
