package com.qingji.app.data.recognition

import com.qingji.app.domain.RecognitionRequestBuilder
import com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 识别占位链路阶段 1：参数快照/图片清单编解码、上传图清理后清路径，
 * 以及首页占位行与图片提交接线的源码断言（防回退到内存 BackgroundRecognition）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RecognitionTaskFilesTest {

    @Test
    fun settingsRoundTripKeepsAllFields() {
        val settings = RecognitionSettings(
            note = "少油",
            deep = true,
            sugar = "偏低",
            oil = "正常",
            salt = null,
            cooking = "蒸",
            sauce = false,
            state = "熟的",
            noSideDishes = true,
            rinsed = true
        )
        assertEquals(settings, RecognitionSettingsJson.decode(RecognitionSettingsJson.encode(settings)))
        assertEquals(RecognitionSettings(), RecognitionSettingsJson.decode("{}"))
        assertEquals(RecognitionSettings(), RecognitionSettingsJson.decode("not json"))
    }

    @Test
    fun imagePathsRoundTripAndClearUploads() {
        val refs = listOf(
            RecognitionImageRef("/files/images/food_1.jpg", "/files/recognition/t1/upload_0.jpg"),
            RecognitionImageRef("/files/images/food_2.jpg", "/files/recognition/t1/upload_1.jpg")
        )
        val json = RecognitionImagePaths.encode(refs)
        assertEquals(refs, RecognitionImagePaths.decode(json))
        val cleared = RecognitionImagePaths.decode(RecognitionImagePaths.withoutUploads(json))
        assertEquals(listOf("/files/images/food_1.jpg", "/files/images/food_2.jpg"),
            cleared.map { it.archivePath })
        assertTrue(cleared.all { it.uploadPath.isEmpty() })
        assertTrue(RecognitionImagePaths.decode("[]").isEmpty())
        assertTrue(RecognitionImagePaths.decode("broken").isEmpty())
    }

    @Test
    fun imageSubmitCreatesTaskAndPlaceholderWiringExists() {
        val imageScreen = source("ui/screen/record/ImageRecordScreen.kt")
        assertTrue(imageScreen.contains("submitImageTask"))
        assertTrue(imageScreen.contains("onSubmitted(date, task.id)"))
        assertFalse(
            "图片页不应再消费内存 BackgroundRecognition 结果",
            imageScreen.contains("BackgroundRecognition.consume")
        )
        val homeCards = source("ui/screen/HomeCards.kt")
        assertTrue(homeCards.contains("RecognitionPlaceholderRow"))
        assertTrue(homeCards.contains("recognitionTasks"))
        // 占位行不显示热量/营养，未确认不计统计
        val placeholder = homeCards.substringAfter("fun RecognitionPlaceholderRow")
        assertFalse(placeholder.contains("千卡"))
        val executor = source("notify/RecognitionExecutor.kt")
        assertTrue(executor.contains("claimTask"))
        assertTrue(executor.contains("completeWithCandidates"))
        assertTrue(executor.contains("recognition:\$taskId"))
        val taskScreen = source("ui/screen/record/RecognitionTaskScreen.kt")
        assertTrue(taskScreen.contains("EditableFoodList"))
        // A 版确认只剩底部固定保存，参数只剩备注弹窗
        assertTrue(taskScreen.contains("RecognitionSettingsSheet"))
        assertTrue(taskScreen.contains("confirmAll"))
    }

    @Test
    fun textVoiceSubmitCreatesTaskAndExecutorBranches() {
        val textScreen = source("ui/screen/record/TextAiScreen.kt")
        val voiceScreen = source("ui/screen/record/VoiceRecordScreen.kt")
        assertTrue(textScreen.contains("submitTextTask"))
        assertTrue(textScreen.contains("onSubmitted(date, task.id)"))
        assertFalse(textScreen.contains("BackgroundRecognition.consume"))
        assertTrue(voiceScreen.contains("submitTextTask"))
        assertTrue(voiceScreen.contains("\"VOICE\""))
        assertFalse(voiceScreen.contains("BackgroundRecognition.consume"))
        val executor = source("notify/RecognitionExecutor.kt")
        assertTrue(executor.contains("recognizeText"))
        assertTrue(executor.contains("task.textInput"))
        val taskScreen = source("ui/screen/record/RecognitionTaskScreen.kt")
        assertTrue(taskScreen.contains("current.textInput"))
        val homeCards = source("ui/screen/HomeCards.kt")
        assertTrue(homeCards.contains("task.inputSummary"))
    }

    @Test
    fun mergedNoteKeepsBothLegacyEntriesOnce() {
        // 任务页只留一个补充说明：旧特殊说明与补充一句合并，相同内容不重复
        assertEquals(
            "不吃配菜；上面是鸡肉",
            RecognitionRequestBuilder.mergeNote("不吃配菜", "上面是鸡肉")
        )
        assertEquals("不吃配菜", RecognitionRequestBuilder.mergeNote("不吃配菜", "不吃配菜"))
        assertEquals("上面是鸡肉", RecognitionRequestBuilder.mergeNote("", "上面是鸡肉"))
        assertEquals("", RecognitionRequestBuilder.mergeNote(" ", ""))
        // 快捷词点一下填入、再点移除，填入后可手改
        assertEquals("不吃配菜", RecognitionRequestBuilder.toggleQuickWord("", "不吃配菜"))
        assertEquals(
            "少饭、不吃配菜",
            RecognitionRequestBuilder.toggleQuickWord("少饭", "不吃配菜")
        )
        assertEquals("少饭", RecognitionRequestBuilder.toggleQuickWord("少饭、不吃配菜", "不吃配菜"))
        assertEquals("", RecognitionRequestBuilder.toggleQuickWord("不吃配菜", "不吃配菜"))
    }

    @Test
    fun taskScreenSettingsLiveInSheetWithSingleNoteEntry() {
        val taskScreen = source("ui/screen/record/RecognitionTaskScreen.kt")
        val sheet = source("ui/components/RecognitionSettingsSheet.kt")
        val camera = source("ui/screen/record/ImageRecordScreen.kt")
        assertTrue(taskScreen.contains("RecognitionSettingsSheet"))
        assertTrue(sheet.contains("ModalBottomSheet"))
        // 重新识别只留备注：糖/油/盐/烹饪/酱料/状态参数组三处都不再出现
        assertTrue(sheet.contains("备注（可选）"))
        listOf(sheet, camera, taskScreen).forEach { src ->
            listOf("含糖量", "含油量", "含盐量", "烹饪方式", "是否添加酱料", "食物状态")
                .forEach { assertFalse(src.contains("s(\"$it\")")) }
        }
        assertFalse(sheet.contains("特殊说明（可选）"))
        assertFalse(sheet.contains("补充一句（可选）"))
        // A 版：确认只剩底部固定保存，取消/删除收进右上角菜单，旧结果只读
        assertTrue(taskScreen.contains("s(\"全部保存\")"))
        assertFalse(taskScreen.contains("全部保存（"))
        assertFalse(taskScreen.contains("确认记录"))
        assertTrue(taskScreen.contains("AppDropdownMenu"))
        assertTrue(taskScreen.contains("enabled = !running"))
        assertTrue(taskScreen.contains("多道菜才用：重新拆分"))
        // 旧参数不进提示词，备注约束少量酱料不拆卡
        val hint = RecognitionSettings(
            note = "还有一点辣椒酱", sugar = "偏高", salt = "偏高", sauce = true
        ).toHint()
        assertTrue(hint.contains("备注：还有一点辣椒酱"))
        assertFalse(hint.contains("含糖量"))
        assertFalse(hint.contains("含盐量"))
        val text = RecognitionRequestBuilder.visionText(
            RecognitionRequestBuilder.Context(
                taskId = "t", date = "2026-12-17", mealType = "dinner", hint = hint
            )
        )
        assertTrue(text.contains("少量酱料/调味默认并入主食物"))
        assertTrue(text.contains("不要因为补充了一句就把原来的一道菜重新拆成两道"))
    }

    private fun source(relative: String): String {
        val candidates = listOf(
            File("app/src/main/java/com/qingji/app/$relative"),
            File("src/main/java/com/qingji/app/$relative")
        )
        return candidates.first { it.exists() }.readText()
    }
}
