package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.ai.agent.AgentConclusion
import com.qingji.app.ai.agent.AgentResult
import com.qingji.app.ai.agent.AgentToolExecution
import com.qingji.app.ai.agent.TrustLabel
import com.qingji.app.domain.ai.AiAnalysisLauncher
import com.qingji.app.data.ai.AiChatStore
import com.qingji.app.data.ai.AiConversationSummary
import com.qingji.app.data.ai.PersistedChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.UUID

private class FakeAiChatStore(private val suppressConversationFlow: Boolean = false) : AiChatStore {
    private val conversationsFlow = MutableStateFlow<List<AiConversationSummary>>(emptyList())
    private val messages = LinkedHashMap<String, MutableList<PersistedChatMessage>>()
    private val messageFlows = LinkedHashMap<String, MutableStateFlow<List<PersistedChatMessage>>>()

    override fun observeConversations(): Flow<List<AiConversationSummary>> =
        if (suppressConversationFlow) flow { } else conversationsFlow

    override suspend fun conversationsOnce(): List<AiConversationSummary> = conversationsFlow.value

    fun conversationCount(): Int = conversationsFlow.value.size

    override fun observeMessages(conversationId: String): Flow<List<PersistedChatMessage>> =
        messageFlows.getOrPut(conversationId) { MutableStateFlow(emptyList()) }

    override suspend fun ensureConversation(entryPage: String): AiConversationSummary =
        conversationsFlow.value.firstOrNull { it.entryPage == entryPage } ?: createConversation(entryPage)

    override suspend fun createConversation(
        entryPage: String,
        persona: com.qingji.app.domain.ai.persona.PersonaSnapshot
    ): AiConversationSummary {
        val summary = AiConversationSummary(
            id = UUID.randomUUID().toString(),
            title = "新对话",
            entryPage = entryPage,
            updatedAt = System.currentTimeMillis(),
            persona = persona
        )
        conversationsFlow.value = listOf(summary) + conversationsFlow.value
        messages[summary.id] = mutableListOf()
        messageFlows[summary.id] = MutableStateFlow(emptyList())
        return summary
    }

    override suspend fun updateConversationPersona(
        id: String,
        persona: com.qingji.app.domain.ai.persona.PersonaSnapshot
    ) {
        conversationsFlow.value = conversationsFlow.value.map {
            if (it.id == id) it.copy(persona = persona) else it
        }
    }

    override suspend fun appendUserMessage(
        id: String,
        conversationId: String,
        text: String,
        clientMessageId: String,
        imagePath: String,
        imageMime: String
    ) {
        if (messages[conversationId].orEmpty().any { it.clientMessageId == clientMessageId }) return
        add(
            PersistedChatMessage(
                id, conversationId, nextSequence(conversationId), "user", text,
                clientMessageId = clientMessageId, imagePath = imagePath, imageMime = imageMime
            )
        )
    }

    override suspend fun appendAssistantMessage(id: String, conversationId: String, result: AgentResult) {
        add(
            PersistedChatMessage(
                id = id,
                conversationId = conversationId,
                sequence = nextSequence(conversationId),
                role = "assistant",
                text = result.answer,
                conclusions = result.conclusions,
                tools = result.toolExecutions,
                warnings = result.warnings
            )
        )
    }

    override suspend fun appendErrorMessage(id: String, conversationId: String, text: String) {
        add(
            PersistedChatMessage(
                id,
                conversationId,
                nextSequence(conversationId),
                "assistant",
                text,
                isError = true
            )
        )
    }

    override suspend fun deleteMessage(id: String) {
        messages.forEach { (conversationId, list) ->
            if (list.removeAll { it.id == id }) refresh(conversationId)
        }
    }

    override suspend fun renameConversation(id: String, title: String) {
        conversationsFlow.value = conversationsFlow.value.map {
            if (it.id == id) it.copy(title = title, updatedAt = System.currentTimeMillis()) else it
        }
    }

    override suspend fun deleteConversation(id: String, dropMemories: Boolean) {
        conversationsFlow.value = conversationsFlow.value.filterNot { it.id == id }
        messages.remove(id)
        messageFlows.remove(id)
    }

    override suspend fun countMemoriesFrom(conversationId: String): Int = 0

    private fun add(message: PersistedChatMessage) {
        messages.getOrPut(message.conversationId) { mutableListOf() }.add(message)
        refresh(message.conversationId)
        conversationsFlow.value = conversationsFlow.value.map {
            if (it.id == message.conversationId) it.copy(updatedAt = System.currentTimeMillis()) else it
        }
    }

    private fun refresh(conversationId: String) {
        messageFlows.getOrPut(conversationId) { MutableStateFlow(emptyList()) }.value =
            messages[conversationId].orEmpty().toList()
    }

    private fun nextSequence(conversationId: String): Int =
        (messages[conversationId]?.maxOfOrNull { it.sequence } ?: 0) + 1
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiChatViewModelTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val date = LocalDate.parse("2026-11-25")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun send_success_persistsUserAndAssistantMessages() = runTest {
        var seenQuestion = ""
        var seenContext = ""
        val store = FakeAiChatStore()
        val vm = AiChatViewModel(
            app,
            testStore = store,
            testRunner = { question, context ->
                seenQuestion = question
                seenContext = context
                AgentResult(
                    answer = "今天热量稳定。",
                    conclusions = listOf(
                        AgentConclusion("今日约 1800 kcal", TrustLabel.FACT, "今天")
                    ),
                    rounds = 1,
                    toolExecutions = listOf(
                        AgentToolExecution("c1", "get_today_summary", "{}", true)
                    )
                )
            },
            testClock = { date }
        )

        vm.setContext("饮食页")
        vm.onInputChange("我今天吃得怎么样？")
        vm.send()

        val state = vm.uiState.value
        assertEquals("我今天吃得怎么样？", seenQuestion)
        assertEquals("饮食页", seenContext)
        assertFalse(state.isRunning)
        assertEquals(2, state.messages.size)
        assertEquals(ChatRole.USER, state.messages[0].role)
        assertEquals(ChatRole.ASSISTANT, state.messages[1].role)
        assertEquals("今天热量稳定。", state.messages[1].text)
        assertEquals(TrustLabel.FACT, state.messages[1].conclusions[0].trust)
        assertEquals("get_today_summary", state.messages[1].tools[0].name)
        assertTrue(state.conversations.size >= 1)
    }

    @Test
    fun send_failure_showsStructuredErrorAndRetryReusesQuestion() = runTest {
        var attempts = 0
        val vm = AiChatViewModel(
            app,
            testStore = FakeAiChatStore(),
            testRunner = { _, _ ->
                attempts++
                if (attempts == 1) throw IllegalStateException("network down")
                AgentResult("好了", emptyList(), 1, emptyList())
            },
            testClock = { date }
        )

        vm.send("今天训练怎么样？")
        assertTrue(vm.uiState.value.messages.last().isError)
        assertTrue(vm.uiState.value.messages.last().text.contains("AI 服务异常，请稍后重试"))
        assertFalse(vm.uiState.value.messages.last().text.contains("network down"))

        vm.retry()
        assertFalse(vm.uiState.value.messages.last().isError)
        assertEquals("好了", vm.uiState.value.messages.last().text)
        assertEquals(2, attempts)
    }

    @Test
    fun newConversation_selectConversation_restoresMessages() = runTest {
        val vm = AiChatViewModel(
            app,
            testStore = FakeAiChatStore(),
            testRunner = { q, _ -> AgentResult(q, emptyList(), 1, emptyList()) },
            testClock = { date }
        )
        vm.send("问题一")
        val firstId = vm.uiState.value.activeConversationId!!

        vm.newConversation()
        val secondId = vm.uiState.value.activeConversationId!!
        assertTrue(firstId != secondId)
        assertEquals(1, vm.uiState.value.messages.size)

        vm.send("问题二")
        vm.selectConversation(firstId)

        assertEquals(firstId, vm.uiState.value.activeConversationId)
        assertEquals("问题一", vm.uiState.value.messages[0].text)
        assertEquals(2, vm.uiState.value.conversations.size)
    }

    @Test
    fun clear_createsNewConversationAndKeepsContext() = runTest {
        val vm = AiChatViewModel(
            app,
            testStore = FakeAiChatStore(),
            testRunner = { q, _ -> AgentResult(q, emptyList(), 1, emptyList()) },
            testClock = { date }
        )
        vm.setContext("训练页")
        vm.send("我的计划")
        val beforeClearId = vm.uiState.value.activeConversationId

        vm.clear()

        assertEquals("训练页", vm.uiState.value.context)
        assertEquals(1, vm.uiState.value.messages.size)
        assertEquals("welcome", vm.uiState.value.messages[0].id)
        assertTrue(vm.uiState.value.activeConversationId != beforeClearId)
    }

    @Test
    fun send_streamingRunner_updatesPendingTextBeforePersist() = runTest {
        val vm = AiChatViewModel(
            app,
            testStore = FakeAiChatStore(),
            testStreamRunner = { _, _, onDelta ->
                onDelta("正在")
                onDelta("查记录。")
                AgentResult("正在查记录。", emptyList(), 1, emptyList())
            },
            testClock = { date }
        )

        vm.send("今天怎么样")

        assertEquals("正在查记录。", vm.uiState.value.messages.last().text)
        assertFalse(vm.uiState.value.messages.last().pending)
    }

    @Test
    fun renameConversation_updatesChipTitle() = runTest {
        val vm = AiChatViewModel(
            app,
            testStore = FakeAiChatStore(),
            testRunner = { q, _ -> AgentResult(q, emptyList(), 1, emptyList()) },
            testClock = { date }
        )
        vm.send("问题")
        val id = vm.uiState.value.activeConversationId!!

        vm.renameConversation(id, "今日饮食复盘")

        assertEquals("今日饮食复盘", vm.uiState.value.conversations.first { it.id == id }.title)
    }

    @Test
    fun attachImage_andVoiceResult_prepareInputWithoutWritingDb() = runTest {
        val vm = AiChatViewModel(
            app,
            testStore = FakeAiChatStore(),
            testRunner = { q, _ -> AgentResult(q, emptyList(), 1, emptyList()) },
            testClock = { date }
        )

        vm.attachImage("YWJj")
        vm.onVoiceResult("看看这张图")

        assertEquals("YWJj", vm.uiState.value.attachedImageBase64)
        assertEquals("看看这张图", vm.uiState.value.input)
    }

    /** 工单 QJ-AI-CHAT-UI-V2：输入区的「移除」只清待发送图片，不影响其它状态。 */
    @Test
    fun clearAttachment_removesPendingImageOnly() = runTest {
        val vm = AiChatViewModel(
            app,
            testStore = FakeAiChatStore(),
            testRunner = { q, _ -> AgentResult(q, emptyList(), 1, emptyList()) },
            testClock = { date }
        )

        vm.attachImage("YWJj", "image/png")
        vm.onInputChange("这张图吃了多少")
        vm.clearAttachment()

        assertEquals(null, vm.uiState.value.attachedImageBase64)
        assertEquals("image/jpeg", vm.uiState.value.attachedImageMime)
        assertEquals("这张图吃了多少", vm.uiState.value.input)
    }

    /**
     * 工单 QJ-AI-CHAT-UI-V2：失败气泡里的重试要按「那条失败消息」定位问题，
     * 不能简单重发最后一条用户消息。
     */
    @Test
    fun retryFrom_resendsQuestionBeforeThatErrorMessage() = runTest {
        var attempts = 0
        val vm = AiChatViewModel(
            app,
            testStore = FakeAiChatStore(),
            testRunner = { question, _ ->
                attempts++
                if (attempts <= 2) throw IllegalStateException("network down")
                AgentResult("答：$question", emptyList(), 1, emptyList())
            },
            testClock = { date }
        )

        vm.send("问题A")
        vm.send("问题B")
        assertEquals(4, vm.uiState.value.messages.size)

        val firstErrorId = vm.uiState.value.messages.first { it.isError }.id
        vm.retryFrom(firstErrorId)

        assertEquals("答：问题A", vm.uiState.value.messages.last().text)
        assertFalse(vm.uiState.value.messages.last().isError)
    }

    /** 会话 Flow 首帧未到时，setContext 必须读库复用同名会话，不能重复建一条。 */
    @Test
    fun setContext_reusesExistingConversationBeforeFlowEmit() = runTest {
        val store = FakeAiChatStore(suppressConversationFlow = true)
        val existing = store.createConversation("复盘:2026-11-25")
        val vm = AiChatViewModel(
            app,
            testStore = store,
            testRunner = { _, _ -> AgentResult("ok", emptyList(), 1, emptyList()) },
            testClock = { date }
        )

        vm.setContext("复盘:2026-11-25")

        assertEquals(1, store.conversationCount())
        assertEquals(existing.id, vm.uiState.value.activeConversationId)
    }
    @Test
    fun mealContext_autoSend_runsRealRequestAndPersistsAssistantReply() = runTest {
        var calls = 0
        var seenQuestion = ""
        val vm = AiChatViewModel(
            app,
            testStore = FakeAiChatStore(),
            testRunner = { q, _ ->
                calls++
                seenQuestion = q
                AgentResult("这一餐蛋白质略低", emptyList(), 1, emptyList())
            },
            testClock = { date }
        )
        val context = AiAnalysisLauncher.contextForMeal(date, "lunch")
        val question = vm.consumeAutoContext(context)
        assertNotNull(question)
        vm.send(question!!)
        assertEquals(1, calls)
        assertTrue(seenQuestion.contains("这一餐"))
        assertTrue(seenQuestion.contains("lunch"))
        val messages = vm.uiState.value.messages
        assertTrue(messages.size >= 2)
        assertEquals("ASSISTANT", messages.last().role.name)
        assertFalse(messages.last().isError)
        assertEquals("这一餐蛋白质略低", messages.last().text)
    }

    @Test
    fun mealContext_autoSend_isIdempotentPerContext() {
        val vm = AiChatViewModel(
            app,
            testStore = FakeAiChatStore(),
            testRunner = { q, _ -> AgentResult(q, emptyList(), 1, emptyList()) },
            testClock = { date }
        )
        val context = AiAnalysisLauncher.contextForMeal(date, "lunch")
        assertNotNull(vm.consumeAutoContext(context))
        assertNull(vm.consumeAutoContext(context))
    }

    @Test
    fun retryReusesClientMessageIdWithoutDuplicatingUserMessage() = runTest {
        val store = FakeAiChatStore()
        var calls = 0
        val vm = AiChatViewModel(
            app,
            testStore = store,
            testRunner = { q, _ ->
                calls++
                if (calls == 1) throw IllegalStateException("network down")
                AgentResult(q, emptyList(), 1, emptyList())
            },
            testClock = { date }
        )
        vm.send("今天怎么样？")
        assertTrue(vm.uiState.value.messages.last().isError)
        vm.retry()
        val userCount = vm.uiState.value.persistedMessages.count { it.role == ChatRole.USER }
        assertEquals(1, userCount)
    }

}
