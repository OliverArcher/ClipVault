package com.example.minicpm_v_demo

import android.content.Context
import android.util.Log
import java.io.Closeable
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * ClipVault 对 OpenBMB 官方 Android JNI 的窄封装。
 * 类名和包名保持与上游 JNI 符号一致，方便后续同步原生实现。
 */
class LlamaEngine(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val dispatcher = Executors.newSingleThreadExecutor { r -> Thread(r, "clipvault-local-vlm") }
        .asCoroutineDispatcher()

    @Volatile private var initialized = false
    @Volatile private var loaded = false
    private var hasAnalyzed = false

    private external fun init(nativeLibDir: String)
    private external fun load(modelPath: String): Int
    private external fun loadMmproj(mmprojPath: String, imageMaxSliceNums: Int): Int
    private external fun setMinicpmvVersionNative(version: Int)
    private external fun setEnableThinkingNative(enable: Boolean)
    private external fun prepare(): Int
    private external fun systemInfo(): String
    private external fun processUserPrompt(userPrompt: String, predictLength: Int): Int
    private external fun generateNextToken(): String?
    private external fun prefillImage(imageData: ByteArray, imageSize: Int): Int
    private external fun fullReset()
    private external fun unload()
    private external fun shutdown()

    suspend fun loadModel(model: File, mmproj: File) = withContext(dispatcher) {
        require(model.isFile && model.canRead()) { "语言模型不可读：${model.absolutePath}" }
        require(mmproj.isFile && mmproj.canRead()) { "视觉投影器不可读：${mmproj.absolutePath}" }
        if (!initialized) {
            System.loadLibrary("minicpm_v_demo")
            init(appContext.applicationInfo.nativeLibraryDir)
            initialized = true
            Log.i(TAG, "Native ready: ${systemInfo()}")
        }
        if (!loaded) {
            check(load(model.absolutePath) == 0) { "语言模型加载失败" }
            check(loadMmproj(mmproj.absolutePath, IMAGE_MAX_SLICES) == 0) { "视觉投影器加载失败" }
            setMinicpmvVersionNative(46)
            setEnableThinkingNative(false)
            check(prepare() == 0) { "推理上下文初始化失败" }
            loaded = true
        }
    }

    fun analyze(imageBytes: ByteArray, prompt: String, maxTokens: Int = 256): Flow<String> = flow {
        check(loaded) { "端侧模型尚未加载" }
        if (hasAnalyzed) fullReset()
        check(prefillImage(imageBytes, imageBytes.size) == 0) { "图片编码失败" }
        check(processUserPrompt(prompt, maxTokens) == 0) { "提示词处理失败" }
        while (true) {
            val token = generateNextToken() ?: break
            if (token.isNotEmpty()) emit(token)
        }
        hasAnalyzed = true
    }.flowOn(dispatcher)

    fun isLoaded(): Boolean = loaded

    suspend fun release() {
        withContext(dispatcher) {
            if (loaded) runCatching { unload() }
            if (initialized) runCatching { shutdown() }
            loaded = false
            initialized = false
            hasAnalyzed = false
        }
        dispatcher.close()
    }

    override fun close() {
        if (loaded) runCatching { unload() }
        if (initialized) runCatching { shutdown() }
        loaded = false
        initialized = false
        dispatcher.close()
    }

    companion object {
        private const val TAG = "ClipVaultLocalVlm"
        private const val IMAGE_MAX_SLICES = 4
    }
}
