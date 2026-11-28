package com.oliverarcher.clipvault.sync

import android.util.Log
import at.bitfire.dav4jvm.DavCollection
import at.bitfire.dav4jvm.DavResource
import at.bitfire.dav4jvm.Property
import at.bitfire.dav4jvm.Response
import at.bitfire.dav4jvm.exception.NotFoundException
import at.bitfire.dav4jvm.property.GetContentLength
import at.bitfire.dav4jvm.property.GetETag
import at.bitfire.dav4jvm.property.GetLastModified
import com.oliverarcher.clipvault.data.settings.sanitizeSecret
import kotlinx.coroutines.CompletableDeferred
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

private const val TAG = "WebDavClient"

class WebDavClient {

    @Volatile
    private var httpClient: OkHttpClient? = null

    @Volatile
    private var baseUrl: String? = null

    private val initialized = CompletableDeferred<Unit>()

    fun isConfigured(): Boolean = httpClient != null && baseUrl != null

    suspend fun awaitInitialized() {
        initialized.await()
    }

    fun configure(url: String, user: String, password: String) {
        val cleanUrl = url.trim().trimEnd('/')
        if (cleanUrl.isBlank()) {
            baseUrl = null
            httpClient = null
            initialized.complete(Unit)
            Log.d(TAG, "Configuration cleared (blank URL)")
            return
        }
        baseUrl = cleanUrl
        val cleanUser = user.trim()
        // 防御性：即使 SettingsRepository 写入时已清洗过，configure 这里再清洗一遍
        val cleanPwd = sanitizeSecret(password)
        Log.d(TAG, "Configured: baseUrl=$baseUrl user='$cleanUser' pwdLen=${cleanPwd.length}")
        // 用 OkHttp 的 Authenticator 支持 Basic + Digest 自动协商
        httpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .authenticator(object : okhttp3.Authenticator {
                override fun authenticate(route: okhttp3.Route?, response: okhttp3.Response): okhttp3.Request? {
                    if (response.request.header("Authorization") != null) return null
                    val credential = okhttp3.Credentials.basic(cleanUser, cleanPwd)
                    return response.request.newBuilder()
                        .header("Authorization", credential)
                        .build()
                }
            })
            .addInterceptor { chain ->
                val credential = okhttp3.Credentials.basic(cleanUser, cleanPwd)
                val request = chain.request().newBuilder()
                    .header("Authorization", credential)
                    .build()
                chain.proceed(request)
            }
            .build()
        initialized.complete(Unit)
    }

    data class RemoteFile(
        val name: String,
        val path: String,
        val lastModified: Long?,
        val size: Long?,
        val etag: String? = null
    )

    data class UploadTextResult(
        val success: Boolean,
        val etag: String? = null
    )

    /**
     * 测试连接：尝试 MKCOL 创建 smartclip 目录。
     * 201=创建成功，405=已存在，都算连接成功。401=认证失败。
     */
    fun testConnection(): Pair<Boolean, String> {
        val client = httpClient ?: return Pair(false, "未配置")
        val url = "$baseUrl/smartclip".toHttpUrl()
        val collection = DavCollection(client, url)
        return try {
            collection.mkCol(null) { }
            Pair(true, "连接成功（目录已创建）")
        } catch (e: at.bitfire.dav4jvm.exception.UnauthorizedException) {
            Pair(false, "认证失败 (401)：检查用户名密码")
        } catch (e: at.bitfire.dav4jvm.exception.HttpException) {
            if (e.code == 405) {
                Pair(true, "连接成功")
            } else {
                Pair(false, "HTTP ${e.code}: ${e.message}")
            }
        } catch (e: java.net.UnknownHostException) {
            Pair(false, "无法解析域名")
        } catch (e: java.net.ConnectException) {
            Pair(false, "无法连接服务器")
        } catch (e: javax.net.ssl.SSLException) {
            Pair(false, "SSL 错误: ${e.message}")
        } catch (e: Exception) {
            Pair(false, "错误: ${e.message ?: "未知"}")
        }
    }

    fun listDirectory(dirPath: String): List<RemoteFile> {
        val client = httpClient ?: return emptyList()
        val url = "$baseUrl/${dirPath.trim('/')}".toHttpUrl()
        val collection = DavCollection(client, url)
        val results = mutableListOf<RemoteFile>()
        try {
            collection.propfind(
                1,
                *arrayOf<Property.Name>(
                    GetETag.NAME,
                    GetLastModified.NAME,
                    GetContentLength.NAME
                )
            ) { response, relation ->
                if (relation == Response.HrefRelation.MEMBER) {
                    val name = response.hrefName()
                    if (name.isNotEmpty()) {
                        val lastModified = response.get(GetLastModified::class.java)?.lastModified
                        val size = response.get(GetContentLength::class.java)?.contentLength
                        val etag = normalizeEtag(response.get(GetETag::class.java)?.eTag)
                        results.add(
                            RemoteFile(
                                name = name,
                                path = response.href.encodedPath,
                                lastModified = lastModified,
                                size = size,
                                etag = etag
                            )
                        )
                    }
                }
            }
        } catch (e: NotFoundException) {
            Log.d(TAG, "Directory not found: $dirPath")
        } catch (e: Exception) {
            Log.e(TAG, "listDirectory failed: $dirPath, ${e.javaClass.simpleName}: ${e.message}", e)
        }
        return results
    }

    fun uploadFile(localFile: File, remotePath: String): Boolean {
        val client = httpClient ?: return false
        val url = "$baseUrl/${remotePath.trim('/')}".toHttpUrl()
        val resource = DavResource(client, url)
        return try {
            val mediaType = "application/octet-stream".toMediaType()
            val body = localFile.asRequestBody(mediaType)
            Log.d(TAG, "PUT $url, ${localFile.length()} bytes")
            resource.put(body, "application/octet-stream", null, false) { response ->
                Log.d(TAG, "Upload response: ${response.code}")
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "uploadFile failed: $remotePath, ${e.javaClass.simpleName}: ${e.message}", e)
            false
        }
    }

    fun uploadText(text: String, remotePath: String): UploadTextResult {
        val client = httpClient ?: return UploadTextResult(false)
        val url = "$baseUrl/${remotePath.trim('/')}".toHttpUrl()
        val resource = DavResource(client, url)
        return try {
            var etag: String? = null
            resource.put(
                text.toRequestBody("application/json; charset=utf-8".toMediaType()),
                "application/json",
                null,
                false
            ) { response ->
                etag = normalizeEtag(response.header("ETag"))
            }
            UploadTextResult(success = true, etag = etag)
        } catch (e: Exception) {
            Log.e(TAG, "uploadText failed: $remotePath", e)
            UploadTextResult(false)
        }
    }

    fun downloadText(remotePath: String): String? {
        val client = httpClient ?: return null
        val url = "$baseUrl/${remotePath.trim('/')}".toHttpUrl()
        val resource = DavResource(client, url)
        return try {
            var text: String? = null
            resource.get("application/json", null) { response -> text = response.body?.string() }
            text
        } catch (e: NotFoundException) {
            null
        } catch (e: Exception) {
            Log.e(TAG, "downloadText failed: $remotePath", e)
            null
        }
    }

    fun downloadFile(remotePath: String, localFile: File): Boolean {
        val client = httpClient ?: return false
        val url = "$baseUrl/${remotePath.trim('/')}".toHttpUrl()
        val resource = DavResource(client, url)
        return try {
            resource.get("*/*", null) { response ->
                val body = response.body
                if (body != null) {
                    localFile.parentFile?.mkdirs()
                    body.byteStream().use { input ->
                        localFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
            true
        } catch (e: NotFoundException) {
            false
        } catch (e: Exception) {
            Log.e(TAG, "downloadFile failed: $remotePath", e)
            false
        }
    }

    fun deleteFile(remotePath: String): Boolean {
        val client = httpClient ?: return false
        val url = "$baseUrl/${remotePath.trim('/')}".toHttpUrl()
        val resource = DavResource(client, url)
        return try {
            Log.d(TAG, "DELETE $remotePath")
            resource.delete(null, null) { response ->
                Log.d(TAG, "Delete response: ${response.code}, path=$remotePath")
            }
            true
        } catch (e: NotFoundException) {
            true
        } catch (e: Exception) {
            Log.e(TAG, "deleteFile failed: $remotePath", e)
            false
        }
    }

    /**
     * 确保远端目录存在。
     */
    fun ensureDirectory(dirPath: String): Boolean {
        val client = httpClient ?: return false
        val url = "$baseUrl/${dirPath.trim('/')}".toHttpUrl()
        val collection = DavCollection(client, url)
        return try {
            collection.mkCol(null) { }
            Log.d(TAG, "Created directory: $dirPath")
            true
        } catch (e: at.bitfire.dav4jvm.exception.HttpException) {
            if (e.code == 405) {
                Log.d(TAG, "Directory exists: $dirPath")
                true
            } else {
                Log.e(TAG, "ensureDirectory failed: $dirPath, HTTP ${e.code}", e)
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "ensureDirectory failed: $dirPath", e)
            false
        }
    }

    private fun normalizeEtag(raw: String?): String? =
        raw?.trim()?.removePrefix("W/")?.trim('"')?.takeIf { it.isNotEmpty() }
}
