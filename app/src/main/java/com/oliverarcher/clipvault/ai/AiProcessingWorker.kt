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
 * 后台触发器：app 在后台时由 WorkManager 调度，
 * 负责拉起 AiProcessingService（FGS 有 WorkManager 启动豁免）执行实际处理。
 */
@HiltWorker
class AiProcessingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val cloudClient: CloudVlmClient
) : CoroutineWorker(appContext, params) {

    private val ctx: Context = appContext

    override suspend fun doWork(): Result {
        if (!cloudClient.isConfigured()) {
            Log.d(TAG, "cloud API not configured, skip")
            return Result.success()
        }
        AiProcessingService.start(ctx)
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "smartclip_ai_processing"
    }
}
