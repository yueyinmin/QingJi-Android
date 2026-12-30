package com.qingji.app.ui.guide

import androidx.compose.ui.geometry.Rect
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spotlight 底座：状态机、目录口径、锚点可见性、持久化与启动门禁静态断言。 */
class SpotlightGuideTest {
    private fun src(path: String): String {
        val candidates = listOf(File(path), File("app/$path"), File("../$path"))
        return candidates.first { it.exists() }.readText()
    }

    @Test
    fun `状态机缺锚点跳步全部缺失安全结束`() {
        var state = GuideStateMachine.start(2)
        assertEquals(GuideState.Waiting(0), state)
        state = GuideStateMachine.anchorMissing(state, 2)
        assertEquals(GuideState.Waiting(1), state)
        state = GuideStateMachine.anchorMissing(state, 2)
        assertEquals(GuideState.Done, state)
        assertEquals(GuideState.Done, GuideStateMachine.start(0))
    }

    @Test
    fun `状态机下一步上一步跳过`() {
        var state: GuideState = GuideStateMachine.anchorReady(GuideStateMachine.start(2))
        assertEquals(GuideState.Showing(0), state)
        state = GuideStateMachine.next(state, 2)
        assertEquals(GuideState.Waiting(1), state)
        state = GuideStateMachine.anchorReady(state)
        state = GuideStateMachine.previous(state)
        assertEquals(GuideState.Waiting(0), state)
        assertEquals(GuideState.Done, GuideStateMachine.skip())
        assertEquals(
            GuideState.Done,
            GuideStateMachine.next(GuideState.Showing(1), 2)
        )
    }

    @Test
    fun `目录八页齐全且口径正确`() {
        assertEquals(GuideId.entries.toSet(), GuideCatalog.steps.keys)
        GuideCatalog.steps.values.forEach { steps ->
            assertTrue(steps.isNotEmpty())
            steps.forEach { assertTrue(it.anchor.isNotBlank()) }
        }
        val all = GuideCatalog.steps.values.flatten().joinToString { it.title + it.body }
        assertTrue(all.contains("近三十天"))
        assertFalse(all.contains("180"))
        assertFalse(all.contains("一百八十"))
        assertTrue(all.contains("语音默认"))
        assertTrue(all.contains("AI 转写"))
        assertTrue(all.contains("没填 API Key"))
        // Backup 高危只单步，不强拦多步
        assertEquals(1, GuideCatalog.steps.getValue(GuideId.BACKUP).size)
    }

    @Test
    fun `锚点离屏不可见屏内可见`() {
        GuideAnchors.rootWidth = 1000f
        GuideAnchors.rootHeight = 2000f
        assertTrue(GuideAnchors.isVisible(Rect(100f, 100f, 400f, 300f)))
        assertFalse(GuideAnchors.isVisible(Rect(100f, 2100f, 400f, 2300f)))
        assertFalse(GuideAnchors.isVisible(Rect(100f, -500f, 400f, -100f)))
        assertFalse(GuideAnchors.isVisible(Rect(0f, 0f, 0f, 0f)))
        // 大半离屏也不展示
        assertFalse(GuideAnchors.isVisible(Rect(100f, 1900f, 400f, 2300f)))
    }

    @Test
    fun `完成集持久化与重看只清聚光标记`() {
        val store = src("src/main/java/com/qingji/app/data/prefs/SettingsStore.kt")
        assertTrue(store.contains("completed_guides"))
        assertTrue(store.contains("markGuideCompleted"))
        assertTrue(store.contains("resetGuide"))
        assertTrue(store.contains("resetGuides"))
        // reset 不得动首次设置完成标记
        val resetBlock = store.substringAfter("suspend fun resetGuides")
            .substringBefore("suspend fun completeOnboarding")
        assertFalse(resetBlock.contains("ONBOARDING"))
        assertFalse(resetBlock.contains("onboardingDone ="))
    }

    @Test
    fun `冷启动未就绪不分流到首次引导`() {
        val main = src("src/main/java/com/qingji/app/MainActivity.kt")
        val gate = main.indexOf("if (loadedSettings == null)")
        assertTrue(gate >= 0)
        // 门禁必须在 splash 与 Root 分流之前
        assertTrue(gate < main.indexOf("QingJiSplash"))
    }

    @Test
    fun `AiConfig静态三步说明已删改聚光锚点`() {
        val screen = src("src/main/java/com/qingji/app/ui/screen/AiConfigScreen.kt")
        assertFalse(screen.contains("showGuide"))
        assertTrue(screen.contains("guideAnchor(\"ai_config_add\")"))
        assertTrue(screen.contains("guideAnchor(\"ai_config_key\")"))
        assertTrue(screen.contains("resetGuide(context, \"ai_config\")"))
    }

    @Test
    fun `各页锚点与目录一一对应`() {
        val anchors = GuideCatalog.steps.values.flatten().map { it.anchor }
        val sources = listOf(
            "src/main/java/com/qingji/app/ui/screen/AiConfigScreen.kt",
            "src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt",
            "src/main/java/com/qingji/app/ui/screen/aichat/ChatMessageList.kt",
            "src/main/java/com/qingji/app/ui/screen/FoodCalendarContent.kt",
            "src/main/java/com/qingji/app/ui/screen/FoodGravityPile.kt",
            "src/main/java/com/qingji/app/ui/screen/HomeCards.kt",
            "src/main/java/com/qingji/app/ui/navigation/BottomBar.kt",
            "src/main/java/com/qingji/app/ui/screen/ProgressScreen.kt",
            "src/main/java/com/qingji/app/ui/screen/FastingScreen.kt",
            "src/main/java/com/qingji/app/ui/screen/training/TrainingCenterScreen.kt",
            "src/main/java/com/qingji/app/ui/screen/BackupScreen.kt"
        ).joinToString("\n") { src(it) }
        anchors.forEach { anchor ->
            assertTrue("missing anchor $anchor", sources.contains("guideAnchor(\"$anchor\")"))
        }
    }

    @Test
    fun `说明卡定位上半屏放下方下半屏放上方且不压锚点`() {
        // 锚点在上半屏 -> 卡在下方，顶边在锚点底边之下
        val below = GuidePlacement.place(
            holeTop = 200f, holeBottom = 400f, containerHeight = 2000f,
            cardHeight = 350f, safeTop = 60f, safeBottom = 1900f, gap = 24f, margin = 32f
        )
        assertEquals(GuideCardSide.BELOW, below.side)
        assertTrue(below.y >= 400f)
        // 锚点在下半屏 -> 卡在上方，底边在锚点顶边之上
        val above = GuidePlacement.place(
            holeTop = 1500f, holeBottom = 1700f, containerHeight = 2000f,
            cardHeight = 350f, safeTop = 60f, safeBottom = 1900f, gap = 24f, margin = 32f
        )
        assertEquals(GuideCardSide.ABOVE, above.side)
        assertTrue(above.y + 350f <= 1500f)
        // 日历网格占大半屏、上面放不下 -> 放下面（mulin 原话场景）
        val calendar = GuidePlacement.place(
            holeTop = 280f, holeBottom = 1250f, containerHeight = 2000f,
            cardHeight = 350f, safeTop = 60f, safeBottom = 1900f, gap = 24f, margin = 32f
        )
        assertEquals(GuideCardSide.BELOW, calendar.side)
        assertTrue(calendar.y >= 1250f)
    }

    @Test
    fun `两侧都放不下选空间大侧限高且不进安全区`() {
        // 锚点几乎占满：下方空间 126、上方 188 -> 选上方限高，不压状态栏
        val p = GuidePlacement.place(
            holeTop = 300f, holeBottom = 1700f, containerHeight = 2000f,
            cardHeight = 350f, safeTop = 60f, safeBottom = 1900f, gap = 24f, margin = 32f
        )
        assertEquals(GuideCardSide.ABOVE, p.side)
        assertTrue(p.maxHeight < 350f)
        assertTrue(p.y >= 60f + 32f)
        assertTrue(p.y + p.maxHeight <= 300f)
        // IME 抬高 safeBottom 后卡片不进键盘区
        val ime = GuidePlacement.place(
            holeTop = 200f, holeBottom = 400f, containerHeight = 2000f,
            cardHeight = 350f, safeTop = 60f, safeBottom = 1100f, gap = 24f, margin = 32f
        )
        assertTrue(ime.y + minOf(350f, ime.maxHeight) <= 1100f)
    }

    @Test
    fun `说明卡实心不透明浅色纯白深色实心`() {
        val guide = src("src/main/java/com/qingji/app/ui/guide/SpotlightGuide.kt")
        assertTrue(guide.contains("background(SurfaceGuideCard)"))
        assertFalse(guide.contains("background(CardWhite)"))
        val color = src("src/main/java/com/qingji/app/ui/theme/Color.kt")
        val token = color.substringAfter("val SurfaceGuideCard").substringBefore("/** 底部弹层")
        assertTrue(token.contains("Color.White"))
        assertTrue(token.contains("alpha = 1f"))
        assertFalse(token.contains("cardAlpha"))
    }

    @Test
    fun `锚点范围收小只圈目标区域`() {
        val calendar = src("src/main/java/com/qingji/app/ui/screen/FoodCalendarContent.kt")
        assertTrue(calendar.contains("SectionCard(modifier = Modifier.guideAnchor(\"food_calendar_grid\"))"))
        val calendarScreen = src("src/main/java/com/qingji/app/ui/screen/FoodCalendarScreen.kt")
        assertFalse(calendarScreen.contains("food_calendar_grid"))
        val homeCards = src("src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        assertTrue(homeCards.contains("guideAnchor(\"home_remaining\")"))
        // 首页锚点挂在今日剩余卡上，营养素/饮水行在其后，不在锚内
        assertTrue(homeCards.indexOf("home_remaining") < homeCards.indexOf("NutrientSection("))
        val homeScreen = src("src/main/java/com/qingji/app/ui/screen/HomeScreen.kt")
        assertFalse(homeScreen.contains("home_remaining"))
        // AiChat 候选锚点只圈第一张候选卡，不圈整页列表
        val chatList = src("src/main/java/com/qingji/app/ui/screen/aichat/ChatMessageList.kt")
        assertTrue(chatList.contains("firstProposalGroupId"))
        val chatScreen = src("src/main/java/com/qingji/app/ui/screen/AiChatScreen.kt")
        assertFalse(chatScreen.contains("ai_chat_candidate"))
    }

    @Test
    fun `一步没展示不标完成重播nonce不被标记挡`() {
        assertFalse(GuideStateMachine.shouldMarkCompleted(0, userDismissed = false))
        assertTrue(GuideStateMachine.shouldMarkCompleted(0, userDismissed = true))
        assertTrue(GuideStateMachine.shouldMarkCompleted(1, userDismissed = false))
        GuideReplayRequests.request(GuideId.AI_CONFIG)
        assertTrue(GuideReplayRequests.hasPending(GuideId.AI_CONFIG))
        GuideReplayRequests.consume(GuideId.AI_CONFIG)
        assertFalse(GuideReplayRequests.hasPending(GuideId.AI_CONFIG))
        GuideReplayRequests.request(GuideId.AI_CONFIG)
        assertTrue(GuideReplayRequests.hasPending(GuideId.AI_CONFIG))
        GuideReplayRequests.consume(GuideId.AI_CONFIG)
    }

    @Test
    fun `AiConfig锚点对准添加按钮Key输入测试保存且有prepare`() {
        val steps = GuideCatalog.steps.getValue(GuideId.AI_CONFIG)
        assertEquals(
            listOf("ai_config_add", "ai_config_key", "ai_config_test_save"),
            steps.map { it.anchor }
        )
        val screen = src("src/main/java/com/qingji/app/ui/screen/AiConfigScreen.kt")
        assertTrue(screen.contains("RegisterGuidePrepare(GuideId.AI_CONFIG)"))
        assertTrue(screen.contains("guideAnchor(\"ai_config_test_save\")"))
        assertFalse(screen.contains("ai_config_voice"))
        // prepare 只在表单未开时展开，不冲用户已填内容
        assertTrue(screen.contains("if (editing == null && !isNew) openEditor(null, true)"))
        val guide = src("src/main/java/com/qingji/app/ui/guide/SpotlightGuide.kt")
        assertTrue(guide.contains("GuidePrepare.run(guideId, anchor)"))
        // 锚点表不用 snapshot，避免滚动逐帧重组宿主
        assertFalse(guide.contains("mutableStateMapOf<String, Rect>"))
    }

    @Test
    fun `三步引导已删聚光不再让路onboarding保留`() {
        val root = src("src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
        assertFalse(root.contains("Guide3Step"))
        assertTrue(root.contains("SpotlightGuideHost"))
        val store = src("src/main/java/com/qingji/app/data/prefs/SettingsStore.kt")
        assertFalse(store.contains("GUIDE_3STEP"))
        assertTrue(store.contains("ONBOARDING_DONE"))
        assertTrue(store.contains("completeOnboarding"))
    }
}
