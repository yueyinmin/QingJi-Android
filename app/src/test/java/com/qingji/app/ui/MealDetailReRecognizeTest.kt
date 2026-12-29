package com.qingji.app.ui

import com.qingji.app.ui.viewmodel.refinedImagePath
import com.qingji.app.ui.viewmodel.selectRefinePhotoPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 餐详情重新识别（2026-12-17 mulin 反馈）：更多里点重新识别应打开与
 * 识别任务页同一套识别设置弹窗输入参数，本餐已有照片直接用原图，
 * 后悔不用重新拍照录入；旧弹窗默认塞「正常/家常炒」一并去掉。
 */
class MealDetailReRecognizeTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test
    fun `餐详情与任务页共用同一套识别设置弹窗`() {
        val detail = sourceOf("app/src/main/java/com/qingji/app/ui/screen/MealDetailScreen.kt")
        val task = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/record/RecognitionTaskScreen.kt"
        )
        assertTrue("餐详情应复用共用弹窗", detail.contains("RecognitionSettingsSheet("))
        assertTrue("任务页应复用共用弹窗", task.contains("RecognitionSettingsSheet("))
        assertFalse("餐详情不应再有旧参数弹窗", detail.contains("RefineDialog"))
        assertFalse("不应再引用旧 RefineOptions", detail.contains("RefineOptions"))
    }

    @Test
    fun `重新识别优先用本餐原图且不超三张`() {
        val paths = selectRefinePhotoPaths(
            logImagePaths = listOf("/a.jpg", "/a.jpg", "/gone.jpg"),
            taskImagePaths = listOf("/b.jpg", "/c.jpg", "/d.jpg")
        ) { it != "/gone.jpg" }
        assertEquals(listOf("/a.jpg", "/b.jpg", "/c.jpg"), paths)
    }

    @Test
    fun `无照片时选图为空走文字描述`() {
        assertEquals(
            emptyList<String>(),
            selectRefinePhotoPaths(listOf("", "  "), emptyList()) { true }
        )
    }

    @Test
    fun `新条目按来源图下标绑回原图`() {
        val paths = listOf("/a.jpg", "/b.jpg")
        assertEquals("/b.jpg", refinedImagePath(paths, 1))
        // 多图无图号/越界不回退首图（无图走极简/emoji，不借别人的图）
        assertNull(refinedImagePath(paths, -1))
        assertNull(refinedImagePath(paths, 9))
        // 单图无图号绑唯一那张，无歧义
        assertEquals("/a.jpg", refinedImagePath(listOf("/a.jpg"), -1))
        assertNull(refinedImagePath(emptyList(), 0))
    }
}
