package com.oliverarcher.clipvault.ai

import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 端侧模型管理：下载 / 导入 / 校验 / 状态。
 *
 * 需要两个文件（都在 app 私有目录 filesDir）：
 * - 语言+视觉主模型 LLM.gguf（约 504MB）
 * - 视觉投影器 mmproj.gguf（几十~几百 MB）
 *
 * 下载走 HuggingFace resolve 直链，支持进度回调与取消。
 * 导入走 SAF（系统文件选择器），复制进 app 目录后统一校验 SHA-256。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ModelManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    data class ModelStatus(
        val downloading: Boolean = false,
        val importing: Boolean = false,
        val verifying: Boolean = false,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val error: String? = null,
        val llmReady: Boolean = false,
        val mmprojReady: Boolean = false
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val cancelFlag = AtomicBoolean(false)
    private val _status = MutableStateFlow(ModelStatus())
    val status: StateFlow<ModelStatus> = _status.asStateFlow()

    val llmFile: File get() = File(context.filesDir, LLM_FILENAME)
    val mmprojFile: File get() = File(context.filesDir, MMPROJ_FILENAME)

    /** 刷新本地文件状态（启动时调用） */
    fun refreshLocalStatus() {
        _status.value = _status.value.copy(
            llmReady = llmFile.exists() && llmFile.length() > 10_000_000,
            mmprojReady = mmprojFile.exists() && mmprojFile.length() > 1_000_000
        )
    }

    /** 下载 LLM 主模型 */
    suspend fun downloadLlm(): Result<Unit> = downloadWithStatus(LLM_URL, llmFile, LLM_SHA256)

    /** 下载 mmproj 视觉投影器 */
    suspend fun downloadMmproj(): Result<Unit> = downloadWithStatus(MMPROJ_URL, mmprojFile, MMPROJ_SHA256)

    private suspend fun downloadWithStatus(url: String, target: File, sha: String?): Result<Unit> =
        withContext(Dispatchers.IO) {
            _status.value = _status.value.copy(downloading = true, downloadedBytes = 0, totalBytes = 0, error = null)
            val r = download(url, target, sha) { done, total ->
                _status.value = _status.value.copy(downloadedBytes = done, totalBytes = total)
            }
            _status.value = _status.value.copy(downloading = false, error = r.exceptionOrNull()?.message)
            refreshLocalStatus()
            r
        }

    /** 从 SAF Uri 导入模型到 app 私有目录（先校验 hash 判断是 LLM 还是 mmproj） */
    suspend fun importFrom(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        _status.value = _status.value.copy(importing = true, error = null)
        val tmp = File(context.filesDir, ".import.tmp.gguf")
        tmp.delete()
        val r = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                input.copyTo(tmp.outputStream())
            } ?: error("无法打开所选文件")
            val sha = sha256(tmp)
            val target: File = when (sha) {
                LLM_SHA256 -> llmFile
                MMPROJ_SHA256 -> mmprojFile
                else -> {
                    tmp.delete()
                    throw Exception("文件校验失败：不是官方 Q4_K_M 或 mmproj-model-f16.gguf")
                }
            }
            if (target.exists()) target.delete()
            tmp.renameTo(target)
            target.absolutePath
        }
        tmp.delete()
        _status.value = _status.value.copy(importing = false, error = r.exceptionOrNull()?.message)
        refreshLocalStatus()
        r
    }

    fun cancelDownload() { cancelFlag.set(true) }

    fun clearError() { _status.value = _status.value.copy(error = null) }

    private fun download(url: String, target: File, expectedSha: String?, onProgress: (Long, Long) -> Unit): Result<Unit> =
        runCatching {
            if (target.exists() && target.length() > 10_000_000 && (expectedSha == null || sha256(target) == expectedSha)) {
                return@runCatching // 已有且校验通过
            }
            cancelFlag.set(false)
            val part = File(context.filesDir, target.name + ".part")
            part.delete()
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw Exception("下载失败 HTTP ${resp.code}")
                val total = resp.body?.contentLength() ?: 0L
                resp.body?.byteStream()?.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            if (cancelFlag.get()) throw Exception("已取消")
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress(done, total)
                        }
                    }
                }
                if (expectedSha != null) {
                    val sha = sha256(part)
                    if (sha != expectedSha) {
                        part.delete()
                        throw Exception("SHA-256 校验失败，文件可能损坏")
                    }
                }
                if (target.exists()) target.delete()
                part.renameTo(target)
            }
        }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            var n: Int
            while (input.read(buf).also { n = it } > 0) md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val LLM_FILENAME = "MiniCPM-V-4_6-Q4_K_M.gguf"
        const val MMPROJ_FILENAME = "mmproj-model-f16.gguf"

        const val LLM_URL = "https://huggingface.co/openbmb/MiniCPM-V-4.6-gguf/resolve/main/MiniCPM-V-4_6-Q4_K_M.gguf?download=true"
        const val LLM_SHA256 = "6b0c74962c44bc6bf4b655b9b02c13eda9d5a0491543ae976d1ac18e4b7892e2"
        const val MMPROJ_URL = "https://huggingface.co/openbmb/MiniCPM-V-4.6-gguf/resolve/main/mmproj-model-f16.gguf?download=true"
        const val MMPROJ_SHA256 = "ca931d861d0801d9003e50697cd764721a334107c0e0415a51168ee1938462de"
    }
}
