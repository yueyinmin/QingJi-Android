package com.qingji.app.data.prefs

import java.io.File

/**
 * v1.5.6 B3 自定义人物头像文件管理（filesDir/persona_images）。
 *
 * 文件名带版本时间戳（`<id>_<毫秒>.jpg`，旧版是 `<id>.jpg`）：
 * - 换头像写新文件，首页 / AI 页 / 设置预览读同一路径，Coil 不会
 *   因同名覆盖拿到旧缓存图；
 * - 旧版本保留最近一份：历史会话快照存的是发送时的图片路径，
 *   立刻删旧文件会让历史会话头像变默认图。更早的版本在换图时清掉，
 *   免得反复换图攒一堆文件；
 * - 删人物时该 id 的全部版本一并删，不留孤儿图。
 *
 * 只做 java.io 文件操作（目录由调用方给），可单测；路径白名单
 * 仍由 PhotoDirs 管，本对象只碰 persona_images 目录内的文件。
 */
object PersonaImageStore {

    /** 换图后保留的旧版本数（给历史会话快照留的）。 */
    const val KEEP_PREVIOUS_VERSIONS = 1

    fun fileName(personaId: String, nowMs: Long): String = "${personaId}_$nowMs.jpg"

    /** 该文件名是否属于这个人物（新版带时间戳 / 旧版裸 id 两种都认）。 */
    fun belongsTo(fileName: String, personaId: String): Boolean {
        if (personaId.isBlank()) return false
        if (fileName == "$personaId.jpg") return true
        val prefix = "${personaId}_"
        if (!fileName.startsWith(prefix) || !fileName.endsWith(".jpg")) return false
        val stamp = fileName.removePrefix(prefix).removeSuffix(".jpg")
        return stamp.isNotEmpty() && stamp.all { it.isDigit() }
    }

    /** 写一份新的裁切结果，返回落盘文件。失败抛异常，调用方记日志并保留原图。 */
    fun write(dir: File, personaId: String, bytes: ByteArray, nowMs: Long): File {
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName(personaId, nowMs))
        file.writeBytes(bytes)
        return file
    }

    /** 这个人物的全部头像文件，新到旧（按文件名时间戳，旧版裸 id 排最后）。 */
    fun filesFor(dir: File, personaId: String): List<File> {
        val files = dir.listFiles()?.filter { it.isFile && belongsTo(it.name, personaId) }
            ?: return emptyList()
        return files.sortedByDescending { versionStamp(it.name, personaId) }
    }

    private fun versionStamp(fileName: String, personaId: String): Long {
        val stamp = fileName.removePrefix("${personaId}_").removeSuffix(".jpg")
        return stamp.toLongOrNull() ?: 0L
    }

    /**
     * 换图后清更早的旧版本：保留当前文件 + 最近 [KEEP_PREVIOUS_VERSIONS] 份。
     * 返回实际删掉的文件数。
     */
    fun pruneOldVersions(dir: File, personaId: String, keepPath: String): Int {
        val files = filesFor(dir, personaId)
        val keep = files.filter { it.absolutePath == keepPath }.toMutableList()
        keep += files.filter { it.absolutePath != keepPath }
            .take(KEEP_PREVIOUS_VERSIONS)
        return files.filter { it !in keep }.count { runCatching { it.delete() }.getOrDefault(false) }
    }

    /** 删人物：该 id 的全部头像文件一并删，返回实际删掉的文件数。 */
    fun deleteAll(dir: File, personaId: String): Int =
        filesFor(dir, personaId).count { runCatching { it.delete() }.getOrDefault(false) }

    /** 图片是否缺失：路径为空（恢复备份后图片不带过来）或文件已不在本机。 */
    fun isMissing(imagePath: String): Boolean =
        imagePath.isBlank() || !File(imagePath).isFile
}
