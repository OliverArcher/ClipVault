package com.oliverarcher.clipvault.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

private const val TAG = "CloudVlm"

/**
 * 云端 VLM API 客户端。
 *
 * 兼容 OpenAI Vision API 格式：
 * POST {apiUrl}/v1/chat/completions
 *
 * 图片处理：长边缩放到 1568px 以内 → JPEG 85 → base64 data URI。
 * 输出解析：要求模型返回严格 JSON {tags, ocr_text}，容错处理 markdown 代码块包裹。
 */
@Singleton
class CloudVlmClient {

    data class Config(
        val apiUrl: String,
        val apiKey: String,
        val model: String
    )

    data class VlmResult(
        val tags: List<String>,
        val ocrText: String?
    )

    private var config: Config? = null

    private val _configured = MutableStateFlow(false)
    val configured: StateFlow<Boolean> = _configured.asStateFlow()

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    fun configure(apiUrl: String, apiKey: String, model: String) {
        val endpoint = buildEndpoint(apiUrl)
        val key = apiKey.trim()
        val m = model.trim()
        if (endpoint.isBlank() || key.isBlank() || m.isBlank()) {
            // 不完全配置：清除状态，避免服务跑去打空 url / 拿个 "default" 模型名
            config = null
            _configured.value = false
            Log.d(TAG, "configure skipped (empty endpoint/key/model)")
            return
        }
        config = Config(endpoint, key, m)
        _configured.value = true
        Log.d(TAG, "configured: ${config?.apiUrl} model=${config?.model}")
    }

    fun isConfigured(): Boolean = config != null

    /**
     * 调用云端 API 处理单张图片。
     * @return tags + ocr_text，失败返回 null
     */
    suspend fun processImage(imagePath: String): VlmResult? = withContext(Dispatchers.IO) {
        val cfg = config ?: run {
            Log.w(TAG, "not configured")
            return@withContext null
        }
        try {
            val dataUri = toDataUri(imagePath) ?: run {
                Log.w(TAG, "image unreadable: $imagePath")
                return@withContext null
            }

            val body = JSONObject().apply {
                put("model", cfg.model)
                put("max_tokens", 2000)
                put("temperature", 0.2)
                // qwen3 思考模型：禁用思考链。OpenAI 兼容层里标准走 chat_template_kwargs
                put(
                    "chat_template_kwargs",
                    JSONObject().put("enable_thinking", false)
                )
                put(
                    "messages",
                    JSONArray().put(
                        JSONObject().apply {
                            put("role", "user")
                            put(
                                "content",
                                JSONArray()
                                    .put(JSONObject().put("type", "text").put("text", PROMPT))
                                    .put(
                                        JSONObject().put("type", "image_url").put(
                                            "image_url",
                                            JSONObject().put("url", dataUri)
                                        )
                                    )
                            )
                        }
                    )
                )
            }.toString()

            val request = Request.Builder()
                .url("${cfg.apiUrl}/chat/completions")
                .header("Authorization", "Bearer ${cfg.apiKey}")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "HTTP ${resp.code}")
                    return@withContext null
                }
                val respBody = resp.body?.string()
                if (respBody == null) return@withContext null
                Log.d(TAG, "response: ${respBody.take(300)}")
                parseVlmResponse(respBody)
            }
        } catch (e: Exception) {
            Log.e(TAG, "processImage failed", e)
            null
        }
    }

    private fun parseVlmResponse(json: String): VlmResult? {
        return try {
            val msg = JSONObject(json)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
            // 兼容路径：qwen3 思考模型可能 content=null、答案在 reasoning；
            // 服务端也可能走 enable_thinking=false 后 content 有值
            val content = msg.optString("content").ifEmpty { msg.optString("reasoning") }
            // 思考模型 output_tokens 超出 max_tokens 时整个 content 会被 reasoning 占满
            // → content 是冗长的"思考过程"而没有最终 JSON；此时从 reasoning 末尾抢 JSON
            var s = content.trim()
            // 去掉 markdown 代码块包裹
            if (s.startsWith("```")) {
                s = s.removePrefix("```json").removePrefix("```")
                val nl = s.indexOf('\n')
                if (nl >= 0) s = s.substring(nl + 1)
                val lastTriple = s.lastIndexOf("```")
                if (lastTriple >= 0) s = s.substring(0, lastTriple)
            }
            // 先从整个串里定位最近一个完整 JSON 对象
            val start = s.indexOf('{')
            val end = s.lastIndexOf('}')
            if (start < 0 || end <= start) {
                // 思考串太长 + 被 max_tokens 截断，JSON 可能不闭合；rescue tags 数组
                val tags = rescueTags(s)
                if (tags != null) return tags
                Log.w(TAG, "no complete JSON in response (truncated?)")
                return null
            }
            parseModelJson(s.substring(start, end + 1))
        } catch (e: Exception) {
            Log.e(TAG, "parse response failed", e)
            null
        }
    }

    private fun parseModelJson(raw: String): VlmResult? {
        // 第一遍：原样解析
        try {
            return extractFromJson(raw)
        } catch (_: Exception) {
        }
        // 第二遍：模型常在字符串值里输出真实换行/制表符（非法 JSON 控制字符），替换成空格重试
        val sanitized = raw.replace(Regex("[\\x00-\\x1F]"), " ")
        try {
            return extractFromJson(sanitized)
        } catch (e: Exception) {
            Log.e(TAG, "parse sanitized json failed", e)
        }
        // 第三遍：JSON 被截断，救 tags 数组（tags 在 ocr_text 前面，通常完整）
        val tags = rescueTags(raw)
        if (tags != null) return tags
        Log.e(TAG, "all parse passes failed")
        return null
    }

    private fun rescueTags(raw: String): VlmResult? {
        val m = Regex("\"tags\"\\s*:\\s*\\[(.*?)\\]", RegexOption.DOT_MATCHES_ALL).find(raw)
        if (m == null) return null
        val tags = Regex("\"([^\"]*)\"").findAll(m.groupValues[1]).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()
        return if (tags.isEmpty()) null else VlmResult(tags, null)
    }

    private fun extractFromJson(raw: String): VlmResult {
        val obj = JSONObject(raw)
        val tagsArr = obj.optJSONArray("tags")
        val tags = if (tagsArr != null) {
            (0 until tagsArr.length()).map { tagsArr.getString(it).trim() }.filter { it.isNotEmpty() }
        } else emptyList()
        val ocrRaw = obj.optString("ocr_text")
        val ocr = ocrRaw.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        return VlmResult(tags, ocr)
    }

    private fun toDataUri(path: String): String? {
        val file = File(path)
        if (!file.exists()) return null
        return try {
            val bitmap = downscale(file, MAX_EDGE)
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            bitmap.recycle()
            val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            Log.d(TAG, "image size: ${b64.length / 1.024 / 1024}KB (base64)")
            "data:image/jpeg;base64,$b64"
        } catch (e: Exception) {
            Log.e(TAG, "toDataUri failed", e)
            null
        }
    }

    private fun downscale(file: File, maxEdge: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxDim / sample > maxEdge) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    companion object {
        // 控 payload 不超中转站限制（base64 后约 3MB），同时保留足够分辫率供 2.5~8x 放大不糊
        private const val MAX_EDGE = 2048

        /**
         * URL 归一化：用户可填 base / base/v1 / base/v1/chat/completions，
         * 统一输出 base/v1（调用方再拼 /chat/completions）。
         */
        fun buildEndpoint(baseUrl: String): String {
            var u = baseUrl.trim().trimEnd('/')
            when {
                u.endsWith("/v1/chat/completions") -> u = u.removeSuffix("/v1/chat/completions")
                u.endsWith("/chat/completions") -> u = u.removeSuffix("/chat/completions")
                u.endsWith("/v1") -> u = u.removeSuffix("/v1")
            }
            return "$u/v1"
        }

        const val PROMPT = """你是图像内容分析助手。分析这张图片，只输出严格的 JSON，不要输出任何其他文字、解释或 markdown 代码块标记：
{"tags": ["关键词", "关键词", "关键词"], "ocr_text": "图中所有可见文字"}
要求：
- tags: 3~4 个简短中文关键词，覆盖图片主体、场景、风格；图中出现品牌名、产品名、人名时必须包含，不要凑数
- ocr_text: 转录图中文字（截图、文档、聊天记录、商品图等）；超过 400 字时保留开头部分并以省略号结尾；图中没有文字时填 null"""
    }
}
