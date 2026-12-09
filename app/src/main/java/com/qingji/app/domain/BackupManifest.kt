package com.qingji.app.domain

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 备份 V2（.qjbackup，本质是 ZIP）的清单定义。
 *
 * 设计要点：
 * - 清单只描述「包里有什么怎么校验」，业务数据仍放在 payload.json，
 *   因此现有 parseBackup() / BackupFormat v1~v9 一行都不用改；
 * - payloadChecksum 是 payload.json **原始字节**的 SHA-256，改一个空格都会被发现；
 * - attachments 里的 sourcePath 是导出设备上 DB 记录的旧路径，恢复时用它做重映射。
 */
object BackupManifestSpec {
    const val FORMAT_VERSION = 2
    const val PAYLOAD_FORMAT_VERSION = 10
    const val MANIFEST_FILE = "manifest.json"
    const val PAYLOAD_FILE = "payload.json"
    const val ATTACHMENTS_ROOT = "attachments"

    const val MAX_ENTRIES = 5000
    const val MAX_SINGLE_BYTES = 50L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 500L * 1024 * 1024
}

data class BackupAttachment(
    val relativePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val sourcePath: String,
    val domain: String
)

data class BackupManifest(
    val formatVersion: Int = BackupManifestSpec.FORMAT_VERSION,
    val appVersionName: String = "",
    val appVersionCode: Int = 0,
    val dbSchemas: Map<String, Int> = emptyMap(),
    val createdAt: String = "",
    val exportedDomains: List<String> = emptyList(),
    val payloadChecksum: String = "",
    val attachments: List<BackupAttachment> = emptyList(),
    val warnings: List<String> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("formatVersion", formatVersion)
        put("appVersionName", appVersionName)
        put("appVersionCode", appVersionCode)
        put("dbSchemas", JSONObject().apply {
            dbSchemas.forEach { (k, v) -> put(k, v) }
        })
        put("createdAt", createdAt)
        put("exportedDomains", JSONArray().apply { exportedDomains.forEach { put(it) } })
        put("payloadChecksum", payloadChecksum)
        put("payloadFormatVersion", BackupManifestSpec.PAYLOAD_FORMAT_VERSION)
        put("attachments", JSONArray().apply {
            attachments.forEach { a ->
                put(JSONObject().apply {
                    put("relativePath", a.relativePath)
                    put("sizeBytes", a.sizeBytes)
                    put("sha256", a.sha256)
                    put("sourcePath", a.sourcePath)
                    put("domain", a.domain)
                })
            }
        })
        put("warnings", JSONArray().apply { warnings.forEach { put(it) } })
    }

    companion object {
        fun fromJson(obj: JSONObject): BackupManifest {
            val schemas = mutableMapOf<String, Int>()
            obj.optJSONObject("dbSchemas")?.let { s ->
                s.keys().forEach { key -> schemas[key] = s.optInt(key) }
            }
            val attachments = mutableListOf<BackupAttachment>()
            obj.optJSONArray("attachments")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    attachments += BackupAttachment(
                        relativePath = o.optString("relativePath"),
                        sizeBytes = o.optLong("sizeBytes"),
                        sha256 = o.optString("sha256"),
                        sourcePath = o.optString("sourcePath"),
                        domain = o.optString("domain", "unknown")
                    )
                }
            }
            val warnings = mutableListOf<String>()
            obj.optJSONArray("warnings")?.let { arr ->
                for (i in 0 until arr.length()) warnings += arr.optString(i)
            }
            val domains = mutableListOf<String>()
            obj.optJSONArray("exportedDomains")?.let { arr ->
                for (i in 0 until arr.length()) domains += arr.optString(i)
            }
            return BackupManifest(
                formatVersion = obj.optInt("formatVersion"),
                appVersionName = obj.optString("appVersionName"),
                appVersionCode = obj.optInt("appVersionCode"),
                dbSchemas = schemas,
                createdAt = obj.optString("createdAt"),
                exportedDomains = domains,
                payloadChecksum = obj.optString("payloadChecksum"),
                attachments = attachments,
                warnings = warnings
            )
        }

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}
