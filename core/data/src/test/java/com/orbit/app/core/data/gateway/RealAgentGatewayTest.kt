package com.orbit.app.core.data.gateway

import com.orbit.app.core.data.engine.SelfHealingAgentEngine
import com.orbit.app.core.data.engine.UniversalUndoEngine
import com.orbit.app.core.data.network.FakeLlmClient
import com.orbit.app.core.data.repository.InMemoryChatRepositoryImpl
import com.orbit.app.core.domain.model.AgentEvent
import com.orbit.app.core.domain.model.AgentSettings
import com.orbit.app.core.domain.model.ConfirmationDecision
import com.orbit.app.core.domain.model.ContentPart
import com.orbit.app.core.domain.model.LlmEvent
import com.orbit.app.core.domain.model.LlmRequest
import com.orbit.app.core.domain.model.Reminder
import com.orbit.app.core.domain.model.Task
import com.orbit.app.core.domain.model.TaskPriority
import com.orbit.app.core.domain.model.UserMemory
import com.orbit.app.core.domain.repository.ActionLogRepository
import com.orbit.app.core.domain.repository.AgentSettingsRepository
import com.orbit.app.core.domain.repository.LlmClient
import com.orbit.app.core.domain.repository.MemoryRepository
import com.orbit.app.core.domain.repository.ReminderRepository
import com.orbit.app.core.domain.repository.TaskRepository
import com.orbit.app.core.domain.repository.ToolRegistry
import com.orbit.app.core.domain.result.Result
import com.orbit.app.core.domain.tools.EchoDebugTool
import com.orbit.app.core.domain.tools.GetCurrentTimeTool
import com.orbit.app.core.domain.usecase.ConversationContextBuilder
import com.orbit.app.core.domain.usecase.SecurityPolicyEnforcer
import com.orbit.app.core.domain.usecase.ToolResultSanitizer
import com.orbit.app.core.testing.FakeConfirmationGate
import com.orbit.app.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RealAgentGatewayTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val fakeLlmClient = FakeLlmClient()
    private val toolRegistry = ToolRegistry(setOf(GetCurrentTimeTool(), EchoDebugTool()))
    private val chatRepository = InMemoryChatRepositoryImpl()
    private val fakeConfirmationGate = FakeConfirmationGate(ConfirmationDecision.Approved)
    private val contextBuilder = ConversationContextBuilder()
    private val sanitizer = ToolResultSanitizer()
    private val selfHealingEngine = SelfHealingAgentEngine()
    private val securityPolicyEnforcer = SecurityPolicyEnforcer()

    private val fakeActionLogRepo = object : ActionLogRepository {
        override val timeline: Flow<List<com.orbit.app.core.domain.model.ActionLog>> = flowOf(emptyList())
        override fun observeById(id: String) = flowOf(null)
        override suspend fun startAction(toolName: String, argumentsJson: String, riskLevel: com.orbit.app.core.domain.model.RiskLevel) =
            Result.Success(com.orbit.app.core.domain.model.ActionLog("log_1", toolName, argumentsJson, "Pending"))
        override suspend fun finishAction(id: String, status: com.orbit.app.core.domain.model.ActionStatus, summary: String, undoPayloadJson: String?) =
            Result.Success(Unit)
        override suspend fun markUndone(id: String) = Result.Success(Unit)
        override suspend fun getPendingCount() = Result.Success(0)
        override suspend fun purgeOlderThan(days: Int) = Result.Success(0)
    }

    private val fakeAgentSettingsRepo = object : AgentSettingsRepository {
        override val agentSettings = flowOf(AgentSettings(maxAgentSteps = 4))
        override suspend fun setMaxAgentSteps(steps: Int) {}
        override suspend fun setConfirmMediumRisk(confirm: Boolean) {}
        override suspend fun setHistoryWindowSize(size: Int) {}
        override suspend fun setSendRedactedTextOnly(redact: Boolean) {}
        override suspend fun setRetentionDays(days: Int) {}
    }

    private fun fakeMemoryRepo(items: List<UserMemory> = emptyList()) = object : MemoryRepository {
        override val memories: Flow<List<UserMemory>> = flowOf(items)
        override suspend fun getAllMemories(): List<UserMemory> = items
        override suspend fun searchMemories(query: String): List<UserMemory> =
            items.filter { it.keyConcept.contains(query, true) || it.factText.contains(query, true) }
        override suspend fun saveMemory(keyConcept: String, factText: String, category: String): Result<UserMemory> =
            Result.Success(UserMemory("m_new", keyConcept, factText, category))
        override suspend fun deleteMemory(id: String): Result<Unit> = Result.Success(Unit)
        override suspend fun clearAllMemories(): Result<Unit> = Result.Success(Unit)
    }

    private fun fakeTaskRepo(dueToday: List<Task> = emptyList()) = object : TaskRepository {
        override val openTasks: Flow<List<Task>> = flowOf(dueToday)
        override val completedTasks: Flow<List<Task>> = flowOf(emptyList())
        override val dueTodayTasks: Flow<List<Task>> = flowOf(dueToday)
        override suspend fun createTask(title: String, notes: String?, dueAt: Long?, priority: TaskPriority) =
            Result.Success(Task("t_new", title, notes, dueAt, priority))
        override suspend fun updateTask(task: Task) = Result.Success(Unit)
        override suspend fun completeTask(id: String) = Result.Success(Unit)
        override suspend fun reopenTask(id: String) = Result.Success(Unit)
        override suspend fun deleteTask(id: String) = Result.Success(Unit)
        override suspend fun createWithReminder(taskTitle: String, notes: String?, triggerAt: Long) =
            Result.Success(Task("t_new", taskTitle, notes, triggerAt) to Reminder("r_new", taskTitle, triggerAt))
    }

    private fun fakeReminderRepo(upcoming: List<Reminder> = emptyList()) = object : ReminderRepository {
        override val upcomingReminders: Flow<List<Reminder>> = flowOf(upcoming)
        override suspend fun createReminder(title: String, triggerAt: Long, repeatRule: String?) =
            Result.Success(Reminder("r_new", title, triggerAt, repeatRule))
        override suspend fun markFired(id: String) = Result.Success(Unit)
        override suspend fun cancelReminder(id: String) = Result.Success(Unit)
        override suspend fun findById(id: String) = Result.Success<Reminder?>(null)
    }

    private val universalUndoEngine = UniversalUndoEngine(fakeActionLogRepo, toolRegistry)

    @Test
    fun agentGateway_executes_simple_text_streaming_flow() = runTest {
        val gateway = RealAgentGateway(
            llmClient = fakeLlmClient,
            toolRegistry = toolRegistry,
            chatRepository = chatRepository,
            actionLogRepository = fakeActionLogRepo,
            agentSettingsRepository = fakeAgentSettingsRepo,
            confirmationGate = fakeConfirmationGate,
            contextBuilder = contextBuilder,
            sanitizer = sanitizer,
            selfHealingEngine = selfHealingEngine,
            universalUndoEngine = universalUndoEngine,
            securityPolicyEnforcer = securityPolicyEnforcer,
            memoryRepository = fakeMemoryRepo(),
            taskRepository = fakeTaskRepo(),
            reminderRepository = fakeReminderRepo()
        )

        val events = gateway.send("Hello Orbit").toList()
        assertTrue(events.any { it is AgentEvent.StateChanged })
        assertTrue(events.any { it is AgentEvent.TextDelta })
        assertTrue(events.last() is AgentEvent.Completed)
    }

    @Test
    fun agentGateway_injects_memories_tasks_and_reminders_into_llm_request() = runTest {
        var capturedRequest: LlmRequest? = null
        val capturingLlmClient = object : LlmClient {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                capturedRequest = request
                emit(LlmEvent.TextDelta("Got it!"))
                emit(LlmEvent.Done("end_turn"))
            }
        }

        val gateway = RealAgentGateway(
            llmClient = capturingLlmClient,
            toolRegistry = toolRegistry,
            chatRepository = chatRepository,
            actionLogRepository = fakeActionLogRepo,
            agentSettingsRepository = fakeAgentSettingsRepo,
            confirmationGate = fakeConfirmationGate,
            contextBuilder = contextBuilder,
            sanitizer = sanitizer,
            selfHealingEngine = selfHealingEngine,
            universalUndoEngine = universalUndoEngine,
            securityPolicyEnforcer = securityPolicyEnforcer,
            memoryRepository = fakeMemoryRepo(
                listOf(UserMemory("m1", "Study Habit", "Always studies from 6 AM to 9 AM", "PREFERENCE"))
            ),
            taskRepository = fakeTaskRepo(
                listOf(Task("t1", "Finish OS assignment", priority = TaskPriority.High))
            ),
            reminderRepository = fakeReminderRepo(
                listOf(Reminder("r1", "Doctor appointment", triggerAt = 1_700_000_000_000L))
            )
        )

        gateway.send("Plan my study morning").toList()

        val request = capturedRequest
        assertNotNull(request)
        val systemMsg = request!!.messages.first()
        assertEquals("system", systemMsg.role)
        val systemText = (systemMsg.content.first() as ContentPart.Text).text
        assertTrue(systemText.contains("Study Habit"))
        assertTrue(systemText.contains("Finish OS assignment"))
        assertTrue(systemText.contains("Doctor appointment"))
    }
}
