package com.oliverarcher.clipvault.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.oliverarcher.clipvault.data.settings.sanitizeSecret
import kotlinx.coroutines.CompletableDeferred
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
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

private const val TAG = "CloudVlm"

/**
 * 云端 VLM API 客户端。
 *
 * 兼容 OpenAI Vision API 格式：
 * POST {apiUrl}/v1/chat/completions
 *
 * 图片处理：长边缩放到 2048px 以内 → JPEG 85 → base64 data URI。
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

    sealed class ProcessOutcome {
        data class Success(val tags: List<String>, val ocrText: String?) : ProcessOutcome()
        data class Failure(val reason: String, val retryable: Boolean) : ProcessOutcome()
    }

    @Volatile
    private var config: Config? = null

    private val initialized = CompletableDeferred<Unit>()

    private val _configured = MutableStateFlow(false)
    val configured: StateFlow<Boolean> = _configured.asStateFlow()

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    fun configure(apiUrl: String, apiKey: String, model: String) {
        val trimmedUrl = apiUrl.trim()
        val key = sanitizeSecret(apiKey)
        val m = model.trim()
        val endpoint = if (trimmedUrl.isBlank()) "" else buildEndpoint(trimmedUrl)
        if (endpoint.isBlank() || key.isBlank() || m.isBlank()) {
            config = null
            _configured.value = false
            initialized.complete(Unit)
            Log.d(TAG, "configure cleared (empty endpoint/key/model)")
            return
        }
        config = Config(endpoint, key, m)
        _configured.value = true
        initialized.complete(Unit)
        Log.d(TAG, "configured: ${config?.apiUrl} model=${config?.model}")
    }

    suspend fun awaitInitialized() {
        initialized.await()
    }

    fun isConfigured(): Boolean = config != null

    /**
     * 测试连通性：复用 OkHttpClient 与 JSONObject，避免手工拼串与密钥未清洗问题。
     */
    suspend fun testConnection(apiUrl: String, apiKey: String, model: String): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            val trimmedUrl = apiUrl.trim()
            if (trimmedUrl.isBlank()) return@withContext false to "请填写 API 地址"
            val key = sanitizeSecret(apiKey)
            val m = model.trim().ifBlank { "test" }
            val endpoint = buildEndpoint(trimmedUrl)
            try {
                val body = JSONObject().apply {
                    put("model", m)
                    put(
                        "messages",
                        JSONArray().put(
                            JSONObject().apply {
                                put("role", "user")
                                put("content", "hi")
                            }
                        )
                    )
                    put("max_tokens", 1)
                }.toString()

                val request = Request.Builder()
                    .url("$endpoint/chat/completions")
                    .header("Authorization", "Bearer $key")
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) {
                        true to "连接成功 (HTTP ${resp.code})"
                    } else {
                        false to "连接失败 (${classifyHttpCode(resp.code)})"
                    }
                }
            } catch (e: SocketTimeoutException) {
                false to "连接超时"
            } catch (e: UnknownHostException) {
                false to "无法解析域名"
            } catch (e: Exception) {
                false to "错误: ${e.message ?: "未知"}"
            }
        }

    /**
     * 调用云端 API 处理单张图片，返回结构化结果或可重试性明确的失败原因。
     */
    suspend fun processImage(imagePath: String): ProcessOutcome = withContext(Dispatchers.IO) {
        val cfg = config ?: return@withContext ProcessOutcome.Failure("云端 API 未配置", retryable = false)
        try {
            val dataUri = toDataUri(imagePath)
                ?: return@withContext ProcessOutcome.Failure("图片文件不可读", retryable = false)

            val body = JSONObject().apply {
                put("model", cfg.model)
                put("max_tokens", 4096)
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
                    val code = resp.code
                    val retryable = code == 429 || code >= 500
                    Log.w(TAG, "HTTP $code")
                    return@withContext ProcessOutcome.Failure(classifyHttpCode(code), retryable = retryable)
                }
                val respBody = resp.body?.string()
                    ?: return@withContext ProcessOutcome.Failure("服务端返回空响应", retryable = true)
                Log.d(TAG, "response: ${respBody.take(300)}")
                val parsed = parseVlmResponse(respBody)
                if (parsed == null || parsed.tags.isEmpty()) {
                    return@withContext ProcessOutcome.Failure("模型返回格式异常或无有效标签", retryable = true)
                }
                ProcessOutcome.Success(parsed.tags, parsed.ocrText)
            }
        } catch (e: SocketTimeoutException) {
            Log.e(TAG, "processImage timeout", e)
            ProcessOutcome.Failure("请求超时", retryable = true)
        } catch (e: UnknownHostException) {
            Log.e(TAG, "processImage unknown host", e)
            ProcessOutcome.Failure("无法连接服务器", retryable = true)
        } catch (e: IOException) {
            Log.e(TAG, "processImage IO error", e)
            ProcessOutcome.Failure("网络异常：${e.message ?: "连接中断"}", retryable = true)
        } catch (e: Exception) {
            Log.e(TAG, "processImage failed", e)
            ProcessOutcome.Failure(e.message ?: "未知错误", retryable = true)
        }
    }

    internal fun parseVlmResponse(json: String): VlmResult? {
        return try {
            val msg = JSONObject(json)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
            val contentRaw = nonNullText(msg.optString("content"))
            val reasoningRaw = nonNullText(msg.optString("reasoning_content"))
                ?: nonNullText(msg.optString("reasoning"))
            val content = contentRaw ?: reasoningRaw.orEmpty()
            var s = stripMarkdownFence(content.trim())
            extractLastJsonObject(s)?.let { candidate ->
                parseModelJson(candidate)?.let { return it }
            }
            // content 非空但解析失败时，再兜底尝试从 reasoning_content / reasoning 提取
            if (contentRaw != null && reasoningRaw != null) {
                val r = stripMarkdownFence(reasoningRaw.trim())
                extractLastJsonObject(r)?.let { candidate ->
                    parseModelJson(candidate)?.let { return it }
                }
                rescueTags(r)?.let { return it }
            }
            val tags = rescueTags(s)
            if (tags != null) return tags
            Log.w(
                TAG,
                "no complete JSON in response: contentLen=${contentRaw?.length ?: 0}, reasoningLen=${reasoningRaw?.length ?: 0}, tail=${s.takeLast(200)}"
            )
            null
        } catch (e: Exception) {
            Log.e(TAG, "parse response failed", e)
            null
        }
    }

    private fun nonNullText(value: String?): String? =
        value?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }

    private fun stripMarkdownFence(raw: String): String {
        var s = raw
        if (s.startsWith("```")) {
            s = s.removePrefix("```json").removePrefix("```")
            val nl = s.indexOf('\n')
            if (nl >= 0) s = s.substring(nl + 1)
            val lastTriple = s.lastIndexOf("```")
            if (lastTriple >= 0) s = s.substring(0, lastTriple)
        }
        return s.trim()
    }

    /**
     * 从文本末尾反向匹配最外层完整 JSON 对象，避免思考文本前面提到的示例 `{...}` 干扰。
     */
    private fun extractLastJsonObject(text: String): String? {
        val end = text.lastIndexOf('}')
        if (end < 0) return null
        var depth = 0
        var inString = false
        for (i in end downTo 0) {
            val c = text[i]
            if (c == '"') {
                var backslashes = 0
                var j = i - 1
                while (j >= 0 && text[j] == '\\') {
                    backslashes++
                    j--
                }
                if (backslashes % 2 == 0) {
                    inString = !inString
                }
                continue
            }
            if (!inString) {
                if (c == '}') depth++
                else if (c == '{') {
                    depth--
                    if (depth == 0) return text.substring(i, end + 1)
                }
            }
        }
        val start = text.indexOf('{')
        return if (start in 0 until end) text.substring(start, end + 1) else null
    }

    private fun parseModelJson(raw: String): VlmResult? {
        try {
            return extractFromJson(raw)
        } catch (_: Exception) {
        }
        val sanitized = raw.replace(Regex("[\\x00-\\x1F]"), " ")
        try {
            return extractFromJson(sanitized)
        } catch (e: Exception) {
            Log.e(TAG, "parse sanitized json failed", e)
        }
        val tags = rescueTags(raw)
        if (tags != null) return tags
        Log.e(TAG, "all parse passes failed")
        return null
    }

    private fun rescueTags(raw: String): VlmResult? {
        val m = Regex("\"tags\"\\s*:\\s*\\[(.*?)\\]", RegexOption.DOT_MATCHES_ALL).find(raw)
        if (m == null) return null
        val tags = Regex("\"([^\"]*)\"").findAll(m.groupValues[1])
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .toList()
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
            val bitmap = downscale(file, MAX_EDGE) ?: return null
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

    private fun downscale(file: File, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        if (maxDim <= 0) return null
        var sample = 1
        while (maxDim / sample > maxEdge) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun classifyHttpCode(code: Int): String = when (code) {
        401, 403 -> "认证失败 (HTTP $code)，请检查 API Key"
        404 -> "接口或模型不存在 (HTTP 404)"
        429 -> "请求过于频繁 (HTTP 429)"
        in 500..599 -> "服务端错误 (HTTP $code)"
        else -> "HTTP $code"
    }

    companion object {
        // 控 payload 不超中转站限制（base64 后约 3MB），同时保留足够分辨率供 2.5~8x 放大不糊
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
