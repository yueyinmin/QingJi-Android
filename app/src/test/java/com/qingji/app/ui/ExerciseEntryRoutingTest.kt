package com.qingji.app.ui

import com.qingji.app.ui.navigation.QingJiRoutes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-SPORTS-ENTRY-FINAL-01：首页七天运动消耗「+ 记一次」必须和「记一笔」共用
 * 同一个运动二级选择弹层，而不是直接跳旧 ExercisePickerScreen。
 *
 * 这里直接校验导航层的接线；分支行为由真机 UI 验收覆盖。
 */
class ExerciseEntryRoutingTest {

    private val rootSource: String by lazy {
        val relative = "app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt"
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) return@lazy candidate.readText()
            dir = dir.parentFile ?: return@lazy throw AssertionError("找不到 $relative")
        }
        throw AssertionError("向上 6 层仍找不到 $relative，user.dir=${System.getProperty("user.dir")}")
    }

    private fun sourceOf(relative: String): String {
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: throw AssertionError("找不到 $relative")
        }
        throw AssertionError("向上 6 层仍找不到 $relative，user.dir=${System.getProperty("user.dir")}")
    }

    @Test
    fun weeklyCardUsesSharedExerciseChoiceEntry() {
        val homeBlock = rootSource
            .substringAfter("composable(QingJiTab.Home.route)")
            .substringBefore("composable(QingJiTab.Progress.route)")

        assertTrue(
            "首页七天卡应复用共享的 openExerciseChoiceSheet",
            homeBlock.contains("onOpenExercise = openExerciseChoiceSheet")
        )
        assertFalse(
            "首页七天卡不得再直接跳 ExercisePicker",
            homeBlock.contains("onOpenExercise = { navController.navigate(QingJiRoutes.ExercisePicker) }")
        )
    }

    @Test
    fun addRecordSheetUsesSharedExerciseChoiceEntry() {
        assertTrue(
            "记一笔的运动入口也应走同一个 lambda",
            rootSource.contains("showAddSheet = false") &&
                rootSource.contains("openExerciseChoiceSheet()")
        )
    }

    @Test
    fun aerobicLibraryIsFullScreenWithoutMainBottomBar() {
        assertTrue(
            "有氧库是二级页，必须隐藏主导航底栏",
            QingJiRoutes.AerobicLibrary in QingJiRoutes.fullScreenRoutes
        )
    }

    @Test
    fun ciUnpacksCardioPngAssets() {
        val relative = ".github/workflows/build-apk.yml"
        var dir = java.io.File(System.getProperty("user.dir"))
        var workflow: String? = null
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) {
                workflow = candidate.readText()
                return@repeat
            }
            dir = dir.parentFile ?: throw AssertionError("找不到 $relative")
        }
        val text = workflow ?: throw AssertionError("向上 6 层仍找不到 $relative")
        assertTrue(
            "CI 必须解压 22 条有氧单帧 PNG，否则正式包里有氧库会显示首字占位",
            text.contains("docs/exercise-cardio-22/exercises_cardio_png.zip") &&
                text.contains("unzip -qo docs/exercise-cardio-22/exercises_cardio_png.zip")
        )
    }

    @Test
    fun addRecordSheetHasDirectAerobicAndTrainingCards() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/AddRecordSheet.kt")
        assertTrue("记一笔应保留记录有氧直达卡", source.contains("SheetWideCard(s(\"记录有氧\")"))
        assertTrue("记一笔应保留开始训练直达卡", source.contains("SheetWideCard(s(\"开始训练\")"))
        assertFalse("记一笔不应再把运动合成一个二级入口", source.contains("SheetWideCard(s(\"运动\")"))
    }

    @Test
    fun emptyMealHidesDishCountHint() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        val marker = "s(\"查看明细\")"
        val idx = source.indexOf(marker)
        assertTrue("找不到餐次明细文案", idx >= 0)
        val before = source.substring(maxOf(0, idx - 900), idx)
        assertTrue("空餐次必须隐藏「0 道菜」文案", before.contains("if (items.isNotEmpty())"))
    }

    @Test
    fun reviewEntriesDailyHomeWeeklyProgress() {
        val home = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt")
        assertTrue("首页今日记录应有复盘今日入口", home.contains("onOpenDailyReview"))
        assertTrue("首页应显示复盘今日", home.contains("复盘今日"))

        val progress = sourceOf("app/src/main/java/com/qingji/app/ui/screen/ProgressScreen.kt")
        assertFalse("进展页不应再有复盘今日入口", progress.contains("Text(\"复盘今日\""))
        assertTrue("进展页应有复盘本周入口", progress.contains("text = \"✦ \" + s(\"复盘本周\")"))
        assertTrue("复盘今日应传所选日期", home.contains("onOpenDailyReview(state.date)"))
        // 右上胶囊（复盘今日/回到今天）与居中人格胶囊同高，配色按
        // 轻断食胶囊：极浅中性半透底+深灰字+细描边，字体不带主题
        // 蓝/绿（2026-12-27 mulin）。
        assertTrue(
            "首页右上胶囊应走组件默认卡片底，不再显式传更透的 SurfaceTranslucent",
            !home.contains("backgroundColor = SurfaceTranslucent")
        )
        assertTrue(
            "进展页复盘本周应走组件默认卡片底",
            !progress.contains("backgroundColor = SurfaceTranslucent") &&
                !progress.contains("QingJiGreenLight")
        )
        val capsule = sourceOf(
            "app/src/main/java/com/qingji/app/ui/components/QingJiCapsuleButton.kt"
        )
        assertTrue(
            "胶囊组件默认应与人格胶囊同功能层底+深灰字",
            capsule.contains("backgroundColor: Color = SurfaceFloating") &&
                capsule.contains("contentColor: Color = TextSecondary")
        )
        assertTrue(
            "胶囊组件默认字色不应带主题色",
            !capsule.contains("QingJiGreenDark")
        )
        assertTrue(
            "胶囊描边悬浮与人格胶囊同极浅边、卡内保留22%",
            capsule.contains("OutlineVariantColor") && capsule.contains("alpha = 0.22f")
        )
        // 2026-12-27 mulin：训练计划/补记按钮没改——PageTopBar 右上胶囊
        // 与全仓 OutlinedButton 曾漏在统一之外（主题蓝字/蓝框）。
        val widgets = sourceOf(
            "app/src/main/java/com/qingji/app/ui/components/FormWidgets.kt"
        )
        assertTrue(
            "PageTopBar 右上操作应走统一胶囊组件",
            widgets.contains("QingJiCapsuleButton(") &&
                !widgets.contains("color = QingJiGreenDark,\n                fontWeight = FontWeight.Medium")
        )
        assertTrue(
            "次级描边按钮应收口 QingJiOutlinedButton 卡片底深灰字",
            capsule.contains("fun QingJiOutlinedButton") &&
                capsule.contains("containerColor = CardWhite") &&
                capsule.contains("contentColor = TextSecondary")
        )
        listOf(
            "app/src/main/java/com/qingji/app/ui/screen/training/TrainingDiaryContent.kt",
            "app/src/main/java/com/qingji/app/ui/screen/training/TrainingLibraryScreens.kt",
            "app/src/main/java/com/qingji/app/ui/screen/training/TrainingComponents.kt",
            "app/src/main/java/com/qingji/app/ui/screen/training/TrainingActiveScreen.kt",
            "app/src/main/java/com/qingji/app/ui/screen/cycle/CycleScreen.kt",
            "app/src/main/java/com/qingji/app/ui/components/DiaryPrivacyGate.kt"
        ).forEach { path ->
            val src = sourceOf(path)
            assertTrue(
                "$path 不应直用 Material OutlinedButton（主题蓝框）",
                !src.contains("material3.OutlinedButton") &&
                    !Regex("(?<!QingJi)OutlinedButton\\(").containsMatchIn(src)
            )
        }
        assertTrue(
            "首页右上胶囊应与人格胶囊同高",
            home.split("Modifier.height(44.dp)").size - 1 >= 2
        )
    }

    @Test
    fun recognitionConfirmUiIsTidy() {
        val confirm = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/RecordConfirm.kt")
        assertFalse("语音入口不应再显示突兀的免费字样", confirm.contains("语音输入（免费）"))
        assertTrue("营养字段应默认折叠", confirm.contains("营养详情"))
        assertFalse("识别结果不应每条铺满三行输入", confirm.contains("label = \"实际吃了 g\""))
    }

    @Test
    fun lowConfidenceFoodIsVerifiable() {
        val cards = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        assertTrue("待核对芯片点击后应进明细", cards.contains("lowConfidence") && cards.contains("onOpenDetail(log.id)"))

        val detail = sourceOf("app/src/main/java/com/qingji/app/ui/screen/MealDetailScreen.kt")
        assertTrue("明细页待核对整行进核对", detail.contains("needsVerify") && detail.contains("onVerify(log)"))
        assertTrue("明细页应可直接修改条目", detail.contains("修改这道菜"))
        val repo = sourceOf("app/src/main/java/com/qingji/app/data/repository/QingJiRepository.kt")
        assertTrue("重新识别参数应带入 user 消息", repo.contains("用户确认的口味与做法") && repo.contains("AiMessage.user(userText)"))
        assertFalse("明细页不应再显示图片不在这里的提示", detail.contains("照片不在这里显示"))
    }

    @Test
    fun choiceBranchesDoNotUseLegacyPickerRoute() {
        val choiceBlock = rootSource
            .substringAfter("if (showExerciseChoiceSheet)")
            .substringBefore("// V2 工单：统一的喝水记录弹层")

        assertTrue(choiceBlock.contains("QingJiRoutes.AerobicLibrary"))
        assertTrue(choiceBlock.contains("QingJiRoutes.TrainingActive"))
        assertFalse(choiceBlock.contains("QingJiRoutes.ExercisePicker"))
        assertNotEquals(QingJiRoutes.ExercisePicker, QingJiRoutes.AerobicLibrary)
        assertNotEquals(QingJiRoutes.ExercisePicker, QingJiRoutes.TrainingActive)
    }
    @Test
    fun repairDirectSportCardsAreWiredInRoot() {
        val root = sourceOf("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
        val addBlock = root.substringAfter("if (showAddSheet)")
            .substringBefore("if (showExerciseChoiceSheet)")
        assertTrue("记一笔记录有氧必须真实接线", addBlock.contains("onAerobic = { navController.navigate(QingJiRoutes.AerobicLibrary) }"))
        assertTrue("记一笔开始训练必须真实接线", addBlock.contains("onStartTraining = { navController.navigate(QingJiRoutes.TrainingActive) }"))
    }

    @Test
    fun repairProgressExerciseEntryUsesSharedSheet() {
        val root = sourceOf("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
        val progressBlock = root.substringAfter("composable(QingJiTab.Progress.route)")
            .substringBefore("composable(QingJiTab.Diary.route)")
        assertTrue("进展页运动入口不得再回退旧 ExercisePicker", !progressBlock.contains("onOpenExercise = { navController.navigate(QingJiRoutes.ExercisePicker) }"))
        assertTrue("进展页运动入口应复用共享二级弹层", progressBlock.contains("onOpenExercise = openExerciseChoiceSheet"))
    }

    @Test
    fun repairPublicLibrariesExcludeCustomExercises() {
        val strength = sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/TrainingLibraryScreens.kt")
        val aerobic = sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/AerobicLibraryScreen.kt")
        assertTrue("力训公共库必须按 isBuiltIn 过滤", strength.contains(".filter { it.isBuiltIn }"))
        // QJ-CUSTOM-EXERCISE-FIX-V1：记一笔有氧库必须包含自建动作并置顶，
        // 创建了却找不到是真实用户反馈的问题；自建力量动作走统一选择器。
        assertTrue("有氧记录库不得再过滤自建动作", !aerobic.contains("it.isBuiltIn && AerobicLibrary.isAerobic(it)"))
        assertTrue("自建有氧动作必须置顶", aerobic.contains("compareBy({ it.isBuiltIn }"))
    }

    @Test
    fun trainingEditorTitleUsesOriginalNameWithoutTypePrefix() {
        val active = sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/TrainingActiveScreen.kt")
        assertTrue("训练页标题不得拼分类前缀", !active.contains("typeLabel · " + "$" + "{draft.name}"))
        assertTrue("训练页标题应显示动作原名", active.contains("Text(draft.name"))
    }

    @Test
    fun repairRecognitionDateAndAiContext() {
        val text = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/TextAiScreen.kt")
        val image = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/ImageRecordScreen.kt")
        val voice = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/VoiceRecordScreen.kt")
        assertTrue(text.contains("vm.submitTextTask("))
        // 阶段 1：图片提交建持久化任务（日期/餐次随任务），不再页面内直调识别
        assertTrue(image.contains("vm.submitImageTask("))
        assertTrue(image.contains("date = date"))
        assertTrue(image.contains("mealType = meal"))
        assertTrue(voice.contains("vm.submitTextTask("))
        val root = sourceOf("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
        assertTrue(root.contains("AiAnalysisLauncher.contextFor(target)"))
        assertTrue(root.contains("AiAnalysisLauncher.contextFor(date)"))
    }

    @Test
    fun repairRecognitionGuardsAndTiming() {
        val guard = sourceOf("app/src/main/java/com/qingji/app/ui/viewmodel/RecognitionRequestGuard.kt")
        assertTrue(guard.contains("AtomicBoolean") && guard.contains("cancel()"))
        val perf = sourceOf("app/src/main/java/com/qingji/app/data/remote/RecognitionPerf.kt")
        assertTrue(perf.contains("RecognitionPerf") && perf.contains("stage"))
        val confirm = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/RecordConfirm.kt")
        assertTrue(confirm.contains("op.clientId == change.clientId && op.op == change.op"))
    }

}
