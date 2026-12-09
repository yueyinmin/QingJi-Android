package com.qingji.app.data.backup

import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.PhotoDirs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * QJ-NEXT-A：恢复出厂清理清单的可 JVM 验证部分。
 *
 * 其余项（AI 任务两表、WorkManager、通知栏、日记隐私锁）依赖 QingJiRepository
 * 内部的全局数据库单例，真机端到端验收标 BLOCKED；此处只锁住图片目录清单。
 */
@RunWith(RobolectricTestRunner::class)
class FactoryResetCoverageTest {

    @Test
    fun `清空图片目录时覆盖自定义食物组封面`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dirs = listOf(
            File(context.filesDir, PhotoDirs.IMAGES_DIR),
            File(context.cacheDir, PhotoDirs.IMAGES_DIR),
            File(context.filesDir, PhotoDirs.PROGRESS_DIR),
            File(context.filesDir, PhotoDirs.FOOD_GROUP_DIR)
        )
        val files = dirs.map { dir ->
            dir.mkdirs()
            File(dir, "sample.txt").apply { writeText("x") }
        }
        files.forEach { assertTrue(it.exists()) }

        PhotoDirs.clearDirs(context)

        files.forEach { assertFalse("恢复出厂后不应残留：$it", it.exists()) }
        dirs.forEach { assertTrue("目录本身要保留，避免后续判空", it.exists()) }
    }
}
