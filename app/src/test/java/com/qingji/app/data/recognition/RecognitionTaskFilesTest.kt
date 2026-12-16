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
        assertTrue(imageScreen.contains("onSubmitted(date)"))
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
        assertTrue(taskScreen.contains("RecognitionOptionGroup"))
        assertTrue(taskScreen.contains("confirmCandidate"))
    }

    @Test
    fun textVoiceSubmitCreatesTaskAndExecutorBranches() {
        val textScreen = source("ui/screen/record/TextAiScreen.kt")
        val voiceScreen = source("ui/screen/record/VoiceRecordScreen.kt")
        assertTrue(textScreen.contains("submitTextTask"))
        assertTrue(textScreen.contains("onSubmitted(date)"))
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
        // 弹窗已抽为共用组件（任务页与餐详情重新识别同用一套），断言跟到组件文件
        val sheet = source("ui/components/RecognitionSettingsSheet.kt")
        assertTrue(taskScreen.contains("RecognitionSettingsSheet"))
        assertTrue(sheet.contains("ModalBottomSheet"))
        assertTrue(sheet.contains("补充说明（可选）"))
        // 两个旧文字入口不再同时出现；烹饪/酱料各只渲染一次
        assertFalse(sheet.contains("特殊说明（可选）"))
        assertFalse(sheet.contains("补充一句（可选）"))
        assertEquals(1, sheet.split("s(\"烹饪方式\")").size - 1)
        assertEquals(1, sheet.split("s(\"是否添加酱料\")").size - 1)
        // 重新拆分降为次要文字入口，不再是整宽 SecondaryButton
        assertTrue(taskScreen.contains("多道菜才用：重新拆分"))
        assertFalse(taskScreen.contains("SecondaryButton(\n                            text = s(\"多道菜才用：重新拆分\")"))
    }

    private fun source(relative: String): String {
        val candidates = listOf(
            File("app/src/main/java/com/qingji/app/$relative"),
            File("src/main/java/com/qingji/app/$relative")
        )
        return candidates.first { it.exists() }.readText()
    }
}
