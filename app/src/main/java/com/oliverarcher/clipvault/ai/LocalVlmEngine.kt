package com.oliverarcher.clipvault.ai

import android.content.Context
import com.example.minicpm_v_demo.LlamaEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** ClipVault 的 MiniCPM-V 4.6 端侧单图推理入口。 */
@Singleton
class LocalVlmEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelManager: ModelManager
) {
    data class VlmResult(
        val tags: List<String>,
        val ocrText: String?,
        val rawResponse: String,
        val loadMs: Long,
        val inferMs: Long
    )

    private val mutex = Mutex()
    @Volatile private var running = false

    suspend fun processImage(imagePath: String): VlmResult = mutex.withLock {
        val image = File(imagePath)
        require(image.isFile && image.canRead()) { "图片不可读：$imagePath" }
        require(modelManager.llmFile.isFile) { "语言模型未就绪" }
        require(modelManager.mmprojFile.isFile) { "视觉投影器未就绪" }

        val localEngine = LlamaEngine(context)
        running = true
        try {
            val loadStart = System.currentTimeMillis()
            localEngine.loadModel(modelManager.llmFile, modelManager.mmprojFile)
            val loadMs = System.currentTimeMillis() - loadStart

            val inferStart = System.currentTimeMillis()
            val raw = localEngine.analyze(image.readBytes(), PROMPT, MAX_TOKENS).toList().joinToString("")
            val inferMs = System.currentTimeMillis() - inferStart
            parse(raw, loadMs, inferMs)
        } finally {
            localEngine.release()
            running = false
        }
    }

    fun isModelLoaded(): Boolean = running

    private fun parse(raw: String, loadMs: Long, inferMs: Long): VlmResult {
        val cleaned = raw
            .replace(Regex("```(?:json)?", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        require(start >= 0 && end > start) { "模型没有返回 JSON：${cleaned.take(300)}" }
        val obj = JSONObject(cleaned.substring(start, end + 1))
        val arr = obj.optJSONArray("tags")
        val tags = buildList {
            if (arr != null) for (i in 0 until arr.length()) {
                val tag = arr.optString(i).trim().take(10)
                if (tag.isNotBlank() && tag !in this) add(tag)
                if (size == 4) break
            }
        }
        require(tags.isNotEmpty()) { "模型返回的 tags 为空：${cleaned.take(300)}" }
        val ocr = obj.optString("ocr_text").trim().takeIf { it.isNotBlank() && it != "null" }
        return VlmResult(tags, ocr, cleaned, loadMs, inferMs)
    }

    companion object {
        private const val MAX_TOKENS = 256
        private val PROMPT = """
            分析这张图片，仅输出一个合法 JSON 对象，不要 Markdown，不要解释。
            格式：{"tags":["中文短标签1","中文短标签2","中文短标签3"],"ocr_text":"图片中可辨认的全部文字"}
            要求：tags 只给 3 到 4 个短中文关键词，彼此不得重复；ocr_text 没有文字时填空字符串；忠实识别，不要臆测。
        """.trimIndent()
    }
}
