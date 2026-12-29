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
    /** 与 payload.json 的 version 同口径（曾写死 11 与实际 12 矛盾，导入门禁要靠它比对）。 */
    const val PAYLOAD_FORMAT_VERSION = BackupFormat.VERSION
    const val MANIFEST_FILE = "manifest.json"
    const val PAYLOAD_FILE = "payload.json"
    const val ATTACHMENTS_ROOT = "attachments"

    const val MAX_ENTRIES = 5000
    const val MAX_SINGLE_BYTES = 50L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 500L * 1024 * 1024

    /** manifest.json 本身的预留量（条目上限时约 1.5MB，取 2MB 留余量）。 */
    const val MANIFEST_RESERVE_BYTES = 2L * 1024 * 1024
}

/**
 * FIX-02 · 导出侧容量预算，与导入侧 unpack 的三重上限同口径。
 *
 * 旧导出只查单文件、且读进内存后才查：附件总量可以超过导入的 500MB
 * 总上限，导出的包自己都导不回来，还不报警告。现在导出前逐个附件过
 * 预算：单文件 / 条目数 / 总量（含 payload 与 manifest 预留）任一超限
 * 就跳过该附件并进 warnings 明示，绝不生成注定导入失败的包。
 */
object BackupExportBudget {

    enum class Decision { ACCEPT, SKIP_SINGLE_TOO_LARGE, SKIP_TOTAL_TOO_LARGE, SKIP_TOO_MANY_ENTRIES }

    /**
     * @param attachmentBytes 待加入附件的字节数（用 File.length 预判，不先读内存）
     * @param acceptedCount 已接受附件数（manifest + payload 另占 2 个条目）
     * @param acceptedBytes 已接受附件总字节
     * @param payloadBytes payload.json 字节数
     */
    fun decide(
        attachmentBytes: Long,
        acceptedCount: Int,
        acceptedBytes: Long,
        payloadBytes: Long,
        maxSingleBytes: Long = BackupManifestSpec.MAX_SINGLE_BYTES,
        maxTotalBytes: Long = BackupManifestSpec.MAX_TOTAL_BYTES,
        maxEntries: Int = BackupManifestSpec.MAX_ENTRIES,
        manifestReserveBytes: Long = BackupManifestSpec.MANIFEST_RESERVE_BYTES
    ): Decision {
        if (attachmentBytes > maxSingleBytes) return Decision.SKIP_SINGLE_TOO_LARGE
        if (acceptedCount + 2 >= maxEntries) return Decision.SKIP_TOO_MANY_ENTRIES
        val projected = payloadBytes + manifestReserveBytes + acceptedBytes + attachmentBytes
        if (projected > maxTotalBytes) return Decision.SKIP_TOTAL_TOO_LARGE
        return Decision.ACCEPT
    }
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
    /** payload.json 的格式版本；旧清单没这个字段时为 0（不当未来版本）。 */
    val payloadFormatVersion: Int = 0,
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
        put("payloadFormatVersion", if (payloadFormatVersion > 0) payloadFormatVersion else BackupManifestSpec.PAYLOAD_FORMAT_VERSION)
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
                payloadFormatVersion = obj.optInt("payloadFormatVersion"),
                attachments = attachments,
                warnings = warnings
            )
        }

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}
