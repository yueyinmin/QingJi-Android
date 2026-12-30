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
            "src/main/java/com/qingji/app/ui/screen/FoodCalendarScreen.kt",
            "src/main/java/com/qingji/app/ui/screen/FoodGravityPile.kt",
            "src/main/java/com/qingji/app/ui/screen/HomeScreen.kt",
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
}
