package com.oliverarcher.clipvault.ai

import android.content.Context
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AI 处理任务入队器。
 *
 * APPEND_EXISTING：新任务追加到已有唯一任务之后，
 * 保证多张图片快速连续收藏时不会互相覆盖。
 */
@Singleton
class AiWorkerRequester @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun enqueue() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<AiProcessingWorker>()
            .setConstraints(constraints)
            .addTag("clipvault-ai")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            AiProcessingWorker.WORK_NAME,
            ExistingWorkPolicy.APPEND,
            request
        )
    }
}
