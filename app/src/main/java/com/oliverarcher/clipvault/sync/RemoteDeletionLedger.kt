package com.oliverarcher.clipvault.sync

import org.json.JSONObject

/**
 * 云端删除台账（存放于 WebDAV `smartclip/deleted.json`）。
 *
 * 用于两台设备之间的删除同步：
 * - 手机 A 删除图片并同步时，除删除云端原图与 sidecar 外，会在台账中记录该图的删除时间；
 * - 手机 B 下次同步时，对 collectedAt <= deletedAt 的本地旧图执行本地清理，避免把已删图片重新传回云端；
 * - 若用户在删除之后重新收藏了同一张图（collectedAt > deletedAt），则撤销该条台账记录并正常上传。
 */
data class RemoteDeletionLedger(
    val entries: Map<String, Entry> = emptyMap()
) {
    data class Entry(
        val key: String,
        val fileName: String,
        val deletedAt: Long
    )

    fun find(fileHash: String?, fileName: String): Entry? {
        val hashKey = fileHash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (hashKey != null) {
            entries[hashKey]?.let { return it }
        }
        val nameKey = fileName.trim().lowercase()
        entries[nameKey]?.let { return it }
        return entries.values.firstOrNull { it.fileName.equals(fileName, ignoreCase = true) }
    }

    fun recordDeletion(fileHash: String?, fileName: String, deletedAt: Long): RemoteDeletionLedger {
        val key = normalizedKey(fileHash, fileName)
        val existing = entries[key]
        val finalDeletedAt = maxOf(existing?.deletedAt ?: 0L, deletedAt)
        val updated = entries.toMutableMap()
        updated[key] = Entry(key = key, fileName = fileName, deletedAt = finalDeletedAt)
        return copy(entries = updated)
    }

    fun remove(entry: Entry): RemoteDeletionLedger {
        if (entry.key !in entries) return this
        val updated = entries.toMutableMap()
        updated.remove(entry.key)
        return copy(entries = updated)
    }

    fun isDeletedAt(fileHash: String?, fileName: String, collectedAt: Long): Boolean {
        val entry = find(fileHash, fileName) ?: return false
        return collectedAt <= entry.deletedAt
    }

    companion object {
        const val REMOTE_PATH = "smartclip/deleted.json"
        private const val SCHEMA_VERSION = 1

        fun normalizedKey(fileHash: String?, fileName: String): String =
            fileHash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                ?: fileName.trim().lowercase()

        fun encode(ledger: RemoteDeletionLedger): String {
            val entriesObj = JSONObject()
            ledger.entries.values
                .sortedBy { it.key }
                .forEach { entry ->
                    entriesObj.put(
                        entry.key,
                        JSONObject().apply {
                            put("fileName", entry.fileName)
                            put("deletedAt", entry.deletedAt)
                        }
                    )
                }
            return JSONObject().apply {
                put("schemaVersion", SCHEMA_VERSION)
                put("entries", entriesObj)
            }.toString(2)
        }

        fun decode(json: String?): RemoteDeletionLedger {
            if (json.isNullOrBlank()) return RemoteDeletionLedger()
            return runCatching {
                val root = JSONObject(json)
                val entriesObj = root.optJSONObject("entries") ?: return@runCatching RemoteDeletionLedger()
                val map = mutableMapOf<String, Entry>()
                val keys = entriesObj.keys()
                while (keys.hasNext()) {
                    val rawKey = keys.next()
                    val obj = entriesObj.optJSONObject(rawKey) ?: continue
                    val fileName = obj.optString("fileName").ifBlank { rawKey }
                    val deletedAt = obj.optLong("deletedAt", 0L)
                    if (deletedAt <= 0L) continue
                    val key = rawKey.trim().lowercase()
                    map[key] = Entry(key = key, fileName = fileName, deletedAt = deletedAt)
                }
                RemoteDeletionLedger(map)
            }.getOrDefault(RemoteDeletionLedger())
        }
    }
}
