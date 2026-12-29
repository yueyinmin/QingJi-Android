package com.qingji.app.domain

/**
 * 未来版本备份导入门禁（v1.5.9 系统 P1）。
 *
 * 此前 manifest 写了 appVersionCode / dbSchemas、payload 写了 version，
 * 导入却一个都不比对：新版备份导进旧版 App 时，旧版不认识的新域被
 * 静默丢掉，覆盖恢复还会把本机数据换成一份残缺副本。
 *
 * 口径：任一版本高于本机就整份拒绝（预览阶段就拦，导入再复核一遍），
 * 提示先升级 App 再导入；等于或低于本机正常走两段导入与旧段门禁。
 * 旧备份缺字段（appVersionCode=0、dbSchemas 为空、payloadFormatVersion=0）
 * 不当未来版本误杀，按旧版兼容路径走。
 */
object BackupVersionGate {

    /** 本机版本基线：调用方从 BuildConfig / 各库 SCHEMA_VERSION 填入。 */
    data class LocalVersions(
        val appVersionCode: Int,
        val dbSchemas: Map<String, Int>,
        val payloadVersion: Int = BackupFormat.VERSION,
        val formatVersion: Int = BackupManifestSpec.FORMAT_VERSION
    )

    enum class Reason { APP_VERSION, DB_SCHEMA, PAYLOAD_VERSION, FORMAT_VERSION }

    /** 一条拒绝理由；detail 是技术明细（如 "main 39>38"），不含用户内容。 */
    data class Rejection(val reason: Reason, val detail: String)

    /**
     * 比对备份与本机版本，返回全部超限项（空 = 可导入）。
     *
     * @param manifest V2 清单；旧版 JSON 无清单传 null，只比 payload 版本
     * @param payloadVersion payload.json 里的 version（ParsedBackup.version）
     */
    fun evaluate(
        manifest: BackupManifest?,
        payloadVersion: Int,
        local: LocalVersions
    ): List<Rejection> {
        val rejections = mutableListOf<Rejection>()
        if (payloadVersion > local.payloadVersion) {
            rejections += Rejection(
                Reason.PAYLOAD_VERSION,
                "payload $payloadVersion>${local.payloadVersion}"
            )
        }
        if (manifest == null) return rejections

        if (manifest.formatVersion > local.formatVersion) {
            rejections += Rejection(
                Reason.FORMAT_VERSION,
                "format ${manifest.formatVersion}>${local.formatVersion}"
            )
        }
        if (manifest.appVersionCode > 0 && manifest.appVersionCode > local.appVersionCode) {
            rejections += Rejection(
                Reason.APP_VERSION,
                "app ${manifest.appVersionCode}>${local.appVersionCode}"
            )
        }
        if (manifest.payloadFormatVersion > local.payloadVersion) {
            rejections += Rejection(
                Reason.PAYLOAD_VERSION,
                "manifest payload ${manifest.payloadFormatVersion}>${local.payloadVersion}"
            )
        }
        manifest.dbSchemas.forEach { (name, schema) ->
            val localSchema = local.dbSchemas[name]
            when {
                // 本机不认识的库：新版新增的域，旧版导入必然丢数据，拒绝。
                localSchema == null && schema > 0 -> rejections += Rejection(
                    Reason.DB_SCHEMA, "$name $schema>?"
                )
                localSchema != null && schema > localSchema -> rejections += Rejection(
                    Reason.DB_SCHEMA, "$name $schema>$localSchema"
                )
            }
        }
        return rejections
    }

    fun isFutureVersion(
        manifest: BackupManifest?,
        payloadVersion: Int,
        local: LocalVersions
    ): Boolean = evaluate(manifest, payloadVersion, local).isNotEmpty()
}
