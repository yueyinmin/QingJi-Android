package com.qingji.app.data.local

import android.content.Context
import java.io.File

/**
 * 本地图片目录名与清理逻辑（TASK-03）。
 *
 * 以前「写」和「清」各写一份字符串：进度照片落在 filesDir/progress，
 * 恢复出厂的清理清单却只有 filesDir/images 和 cacheDir/images，
 * 结果点了恢复出厂，进度照片文件还留在私有目录里。
 * 现在两处都引用同一组常量，清单里也补上 progress。
 *
 * 边界：
 * - 备份目录 getExternalFilesDir/backup 不在这份清单里，永远不清；
 * - clearRecords 是按记录里的路径删单文件（deleteImageFile），头像要豁免。
 * 抽成独立对象是为了单测能直接拿 Robolectric 的临时目录验证，
 * 不必构造 QingJiRepository（它硬编码 AppDatabase.get(context)，无法注入内存 Room）。
 */
object PhotoDirs {
    const val PROGRESS_DIR = "progress"
    const val IMAGES_DIR = "images"
    /** v1.6：自定义食物组封面，存应用私有目录，避免相册临时 URI 失效。 */
    const val FOOD_GROUP_DIR = "food_group_covers"
    /** AI 管家聊天附件图。 */
    const val CHAT_IMAGES_DIR = "chat_images"
    /** AI 识别任务上传级图（1024，任务专属，终结清理）。 */
    const val RECOGNITION_DIR = "recognition"
    /** v1.5.4 自定义人格人物图。 */
    const val PERSONA_DIR = "persona_images"
    /** v1.5.7 饮食贴纸抠图（透明 PNG，长边 512）。进备份、删餐连带删、设置可清。 */
    const val STICKERS_DIR = "stickers"

    /**
     * 恢复出厂要整目录重建的图片目录清单，沿用 deleteRecursively() + mkdirs() 写法。
     * includeProgress 默认 true：恢复出厂时进度照片一起清。
     */
    fun clearDirs(context: Context, includeProgress: Boolean = true) {
        val dirs = mutableListOf(
            File(context.filesDir, IMAGES_DIR),
            File(context.cacheDir, IMAGES_DIR),
            // QJ-NEXT-A：自定义食物组封面也是图片附件，恢复出厂必须一起清
            File(context.filesDir, FOOD_GROUP_DIR),
            // A2：聊天附件图也是用户数据，恢复出厂必须一起清
            File(context.filesDir, CHAT_IMAGES_DIR),
            File(context.filesDir, RECOGNITION_DIR),
            File(context.filesDir, PERSONA_DIR),
            File(context.filesDir, STICKERS_DIR)
        )
        if (includeProgress) dirs.add(File(context.filesDir, PROGRESS_DIR))
        dirs.forEach { dir ->
            runCatching { dir.deleteRecursively() }
            runCatching { dir.mkdirs() }
        }
    }

    /**
     * P1-9：图片路径白名单根目录。备份无签名，恢复进库的图片路径不可信：
     * 只有 canonical 路径严格落在这几个本 App 图片目录内的文件，才允许
     * 被当作图片删除 / 打包导出 / 在旧 JSON 恢复时保留引用。
     * 数据库、备份包、设置文件等沙箱内其它文件一律不在白名单内。
     */
    fun allowedImageRoots(context: Context): List<File> = listOf(
        File(context.filesDir, IMAGES_DIR),
        File(context.filesDir, PROGRESS_DIR),
        File(context.filesDir, FOOD_GROUP_DIR),
        File(context.filesDir, CHAT_IMAGES_DIR),
        File(context.filesDir, RECOGNITION_DIR),
        File(context.filesDir, PERSONA_DIR),
        File(context.filesDir, STICKERS_DIR),
        File(context.cacheDir, IMAGES_DIR)
    )

    /** canonical 白名单判定：解析 .. 与符号链接后必须严格在某个根目录之内（根目录本身不算）。 */
    fun isAllowedImagePath(path: String?, roots: List<File>): Boolean {
        if (path.isNullOrBlank() || roots.isEmpty()) return false
        val canonical = runCatching { File(path).canonicalPath }.getOrNull() ?: return false
        return roots.any { root ->
            val rootCanonical = runCatching { root.canonicalPath }.getOrNull() ?: return@any false
            canonical.startsWith(rootCanonical + File.separator)
        }
    }

    fun isAllowedImagePath(context: Context, path: String?): Boolean =
        isAllowedImagePath(path, allowedImageRoots(context))

    /** 删一张记录图；头像路径要放过，白名单外的路径（可能来自恶意备份）绝不删。 */
    fun deleteImageFile(context: Context, path: String, avatarPath: String) {
        if (path.isBlank()) return
        if (avatarPath.isNotBlank() && path == avatarPath) return
        if (!isAllowedImagePath(context, path)) return
        runCatching { File(path).takeIf { it.exists() }?.delete() }
    }
}
