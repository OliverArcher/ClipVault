package com.oliverarcher.clipvault.util

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文件操作工具。
 *
 * 存储策略：app 私有目录，数据库为唯一真相源。
 * - 文件存 app 私有 filesDir/images/yyyy-MM/
 * - 不依赖 MediaStore，不需要任何存储权限
 * - 分享/拖放时通过 FileProvider 生成临时 content:// URI
 * - 删除数据库记录时同步删除文件
 */
object FileUtils {

    private const val TAG = "FileUtils"
    private const val STORAGE_SUBDIR = "images"

    /**
     * 获取图片存储根目录。
     */
    fun getImageRoot(context: Context): File {
        return File(context.filesDir, STORAGE_SUBDIR).also { it.mkdirs() }
    }

    /**
     * 计算 SHA-256，取前 16 位 hex。
     */
    fun calculateHash(resolver: ContentResolver, uri: Uri): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            resolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    digest.update(buf, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }.take(16)
        } catch (e: Exception) {
            Log.e(TAG, "calculateHash failed", e)
            null
        }
    }

    data class SavedFile(
        val fileName: String,
        val absolutePath: String,
        val mimeType: String,
        val relativePath: String
    )

    /**
     * 将图片复制到 app 私有目录 filesDir/images/yyyy-MM/。
     */
    fun copyToStorage(
        context: Context,
        resolver: ContentResolver,
        sourceUri: Uri,
        hash: String
    ): SavedFile? {
        val now = System.currentTimeMillis()
        val dateStr = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date(now))
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date(now))

        val monthDir = File(getImageRoot(context), dateStr).also { it.mkdirs() }

        val mimeType = resolver.getType(sourceUri) ?: "image/png"
        val ext = mimeTypeToExtension(mimeType)
        val fileName = "${timestamp}_${hash}.$ext"
        val targetFile = File(monthDir, fileName)

        try {
            resolver.openInputStream(sourceUri)?.use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "copyToStorage failed", e)
            targetFile.delete()
            return null
        }

        val relativePath = "$STORAGE_SUBDIR/$dateStr/$fileName"

        return SavedFile(
            fileName = fileName,
            absolutePath = targetFile.absolutePath,
            mimeType = mimeType,
            relativePath = relativePath
        )
    }

    /**
     * 删除文件。传入 relativePath（相对于 filesDir）。
     */
    fun deleteFile(relativePath: String): Boolean {
        // 此方法需要 context，改为在 Repository 中直接用 File 删除
        return true
    }

    fun deleteFile(context: android.content.Context, relativePath: String): Boolean {
        return try {
            java.io.File(context.filesDir, relativePath).delete()
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 获取图片尺寸。
     */
    fun getImageDimensions(path: String): Pair<Int, Int>? {
        return try {
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(path, options)
            if (options.outWidth > 0 && options.outHeight > 0) {
                Pair(options.outWidth, options.outHeight)
            } else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 获取文件大小。
     */
    fun getFileSize(path: String): Long {
        return try {
            File(path).length()
        } catch (e: Exception) {
            0L
        }
    }

    /**
     * 推断图片类型标签。
     */
    fun inferType(originalName: String?): String {
        if (originalName == null) return "图片"
        val lower = originalName.lowercase()
        return when {
            lower.contains("screenshot") -> "截图"
            else -> "图片"
        }
    }

    /**
     * 判断 URI 是否来自 MediaStore（公共目录中的图片）。
     */
    fun isFromMediaStore(uri: Uri): Boolean {
        val authority = uri.authority ?: return false
        return authority == "media" || authority == "com.android.providers.media"
    }

    /**
     * 从 MediaStore URI 查询原始文件名。
     */
    fun getOriginalName(resolver: ContentResolver, uri: Uri): String? {
        return try {
            resolver.query(
                uri,
                arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME),
                null, null, null
            )?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 删除源文件，返回 IntentSender 供系统确认对话框。
     */
    fun createDeleteRequest(
        resolver: ContentResolver,
        uris: List<Uri>
    ): android.content.IntentSender? {
        return try {
            android.provider.MediaStore.createDeleteRequest(resolver, uris).intentSender
        } catch (e: Exception) {
            null
        }
    }

    private fun mimeTypeToExtension(mime: String): String = when (mime) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        "image/bmp" -> "bmp"
        else -> "png"
    }
}
