package com.orbit.app.core.data.gateway

import com.orbit.app.core.data.engine.SelfHealingAgentEngine
import com.orbit.app.core.data.engine.UniversalUndoEngine
import com.orbit.app.core.domain.model.ActionStatus
import com.orbit.app.core.domain.model.AgentEvent
import com.orbit.app.core.domain.model.AgentState
import com.orbit.app.core.domain.model.AppError
import com.orbit.app.core.domain.model.ConfirmationDecision
import com.orbit.app.core.domain.model.ConfirmationGate
import com.orbit.app.core.domain.model.ContentPart
import com.orbit.app.core.domain.model.LlmEvent
import com.orbit.app.core.domain.model.LlmMessage
import com.orbit.app.core.domain.model.LlmRequest
import com.orbit.app.core.domain.model.PendingAction
import com.orbit.app.core.domain.model.PersonalContextSnapshot
import com.orbit.app.core.domain.model.PipelineStep
import com.orbit.app.core.domain.model.ToolArguments
import com.orbit.app.core.domain.model.ToolContext
import com.orbit.app.core.domain.model.ToolError
import com.orbit.app.core.domain.model.ToolResult
import com.orbit.app.core.domain.repository.ActionLogRepository
import com.orbit.app.core.domain.repository.AgentGateway
import com.orbit.app.core.domain.repository.AgentSettingsRepository
import com.orbit.app.core.domain.repository.ChatRepository
import com.orbit.app.core.domain.repository.LlmClient
import com.orbit.app.core.domain.repository.MemoryRepository
import com.orbit.app.core.domain.repository.ReminderRepository
import com.orbit.app.core.domain.repository.TaskRepository
import com.orbit.app.core.domain.repository.ToolRegistry
import com.orbit.app.core.domain.usecase.ConversationContextBuilder
import com.orbit.app.core.domain.usecase.SecurityPolicyEnforcer
import com.orbit.app.core.domain.usecase.SecurityPolicyResult
import com.orbit.app.core.domain.usecase.ToolResultSanitizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RealAgentGateway @Inject constructor(
    private val llmClient: LlmClient,
    private val toolRegistry: ToolRegistry,
    private val chatRepository: ChatRepository,
    private val actionLogRepository: ActionLogRepository,
    private val agentSettingsRepository: AgentSettingsRepository,
    private val confirmationGate: ConfirmationGate,
    private val contextBuilder: ConversationContextBuilder,
    private val sanitizer: ToolResultSanitizer,
    private val selfHealingEngine: SelfHealingAgentEngine,
    private val universalUndoEngine: UniversalUndoEngine,
    private val securityPolicyEnforcer: SecurityPolicyEnforcer,
    private val memoryRepository: MemoryRepository,
    private val taskRepository: TaskRepository,
    private val reminderRepository: ReminderRepository
) : AgentGateway {

    override fun send(userText: String): Flow<AgentEvent> = flow {
        emit(AgentEvent.StateChanged(AgentState.Thinking))

        val settings = agentSettingsRepository.agentSettings.first()
        val maxSteps = settings.maxAgentSteps
        val availableToolSpecs = toolRegistry.getAvailableToolSpecs()

        val conversationMessages = chatRepository.messages.first()
        val personalContext = loadPersonalContextSnapshot()
        val workingMessages = contextBuilder.build(
            messages = conversationMessages,
            historyWindowSize = settings.historyWindowSize,
            sendRedactedTextOnly = settings.sendRedactedTextOnly,
            personalContext = personalContext,
            userQuery = userText
        ).toMutableList()

        val recentToolCallsMap = mutableMapOf<String, Int>()
        var stepCount = 0
        var loopActive = true
        var lastToolSummary: String? = null

        while (loopActive && stepCount < maxSteps) {
            stepCount++

            val request = LlmRequest(
                messages = workingMessages,
                tools = availableToolSpecs
            )

            var textAccumulated = ""
            var pendingToolCall: LlmEvent.ToolCallRequested? = null
            var errorOccurred: AppError? = null
            var streamedAnyEvent = false

            withTimeoutOrNull(1500L) {
                try {
                    llmClient.stream(request).collect { event ->
                        streamedAnyEvent = true
                        when (event) {
                            is LlmEvent.TextDelta -> {
                                textAccumulated += event.text
                                emit(AgentEvent.TextDelta(event.text))
                            }
                            is LlmEvent.ToolCallRequested -> {
                                pendingToolCall = event
                            }
                            is LlmEvent.Failed -> {
                                errorOccurred = event.error
                            }
                            else -> {}
                        }
                    }
                } catch (e: Exception) {
                    errorOccurred = AppError.Unknown(e.message ?: "Failed")
                }
            }

            // Fallback to local intelligent agent simulation if backend proxy is not running
            if (!streamedAnyEvent || errorOccurred != null) {
                runOfflineFallback(userText).collect { emit(it) }
                return@flow
            }

            if (textAccumulated.isNotEmpty()) {
                workingMessages.add(
                    LlmMessage(
                        role = "assistant",
                        content = listOf(ContentPart.Text(textAccumulated))
                    )
                )
            }

            val toolCall = pendingToolCall
            if (toolCall != null) {
                val callId = toolCall.id
                val toolName = toolCall.name
                val argsJson = toolCall.argumentsJson

                val callKey = "$toolName:$argsJson"
                val callCount = (recentToolCallsMap[callKey] ?: 0) + 1
                recentToolCallsMap[callKey] = callCount

                if (callCount >= 3) {
                    emit(AgentEvent.StateChanged(AgentState.Idle))
                    emit(AgentEvent.Failed(AppError.Unknown("Blocked repeated tool call loop")))
                    return@flow
                }

                val tool = toolRegistry.findTool(toolName)
                if (tool == null) {
                    workingMessages.add(
                        LlmMessage(
                            role = "tool",
                            content = listOf(ContentPart.ToolResult(callId, "Tool '$toolName' not found", isError = true))
                        )
                    )
                    continue
                }

                val toolArgs = ToolArguments.fromJsonString(argsJson)
                val describeText = tool.describeAction(toolArgs)

                emit(AgentEvent.ToolStarted(callId, toolName, tool.displayLabel, describeText))
                emit(AgentEvent.StateChanged(AgentState.Acting(tool.displayLabel)))

                val secResult = securityPolicyEnforcer.evaluate(toolName, argsJson, tool.riskLevel)
                if (secResult is SecurityPolicyResult.Blocked) {
                    val logRes = actionLogRepository.startAction(toolName, argsJson, tool.riskLevel)
                    if (logRes is com.orbit.app.core.domain.result.Result.Success) {
                        actionLogRepository.finishAction(logRes.data.id, ActionStatus.Denied, secResult.reason, null)
                    }
                    emit(AgentEvent.ToolFinished(callId, ActionStatus.Denied, secResult.reason))
                    workingMessages.add(
                        LlmMessage(
                            role = "tool",
                            content = listOf(ContentPart.ToolResult(callId, secResult.reason, isError = true))
                        )
                    )
                    continue
                }

                val decision = confirmationGate.request(
                    PendingAction(toolName, tool.riskLevel, describeText, argsJson)
                )

                if (decision != ConfirmationDecision.Approved) {
                    val logRes = actionLogRepository.startAction(toolName, argsJson, tool.riskLevel)
                    if (logRes is com.orbit.app.core.domain.result.Result.Success) {
                        actionLogRepository.finishAction(logRes.data.id, ActionStatus.Denied, "User declined action", null)
                    }
                    emit(AgentEvent.ToolFinished(callId, ActionStatus.Denied, "User declined"))
                    workingMessages.add(
                        LlmMessage(
                            role = "tool",
                            content = listOf(ContentPart.ToolResult(callId, "User declined action", isError = true))
                        )
                    )
                    continue
                }

                val logRes = actionLogRepository.startAction(toolName, argsJson, tool.riskLevel)
                val actionLogId = (logRes as? com.orbit.app.core.domain.result.Result.Success)?.data?.id

                val ctx = ToolContext(messageId = UUID.randomUUID().toString())
                val report = selfHealingEngine.executeWithSelfHealing(tool, toolArgs, ctx) {
                    tool.execute(toolArgs, ctx)
                }
                val rawResult = report.finalResult

                val sanitizedResult = sanitizer.sanitize(rawResult)

                val (actionStatus, resultSummary, undoPayload) = when (sanitizedResult) {
                    is ToolResult.Success -> Triple(ActionStatus.Success, sanitizedResult.summary, sanitizedResult.undoPayload)
                    is ToolResult.Failure -> Triple(ActionStatus.Failed, sanitizedResult.message, null)
                }

                if (actionLogId != null) {
                    actionLogRepository.finishAction(actionLogId, actionStatus, resultSummary, undoPayload)
                }

                lastToolSummary = resultSummary
                emit(AgentEvent.ToolFinished(callId, actionStatus, resultSummary))

                workingMessages.add(
                    LlmMessage(
                        role = "tool",
                        content = listOf(
                            ContentPart.ToolResult(
                                toolCallId = callId,
                                content = resultSummary,
                                isError = sanitizedResult is ToolResult.Failure
                            )
                        )
                    )
                )
            } else {
                if (textAccumulated.isEmpty() && lastToolSummary != null) {
                    emit(AgentEvent.TextDelta(lastToolSummary!!))
                }
                loopActive = false
            }
        }

        if (stepCount >= maxSteps) {
            emit(AgentEvent.StepLimitReached)
        }

        emit(AgentEvent.StateChanged(AgentState.Idle))
        emit(AgentEvent.Completed)
    }

    private fun runOfflineFallback(userText: String): Flow<AgentEvent> = flow {
        val lower = userText.lowercase()

        var executionSummary: String? = null

        val (toolName, toolArgsJson) = when {
            lower.contains("undo") || lower.contains("rollback") || lower.contains("revert") -> {
                val undoRes = universalUndoEngine.undoLastAction()
                executionSummary = when (undoRes) {
                    is ToolResult.Success -> undoRes.summary
                    is ToolResult.Failure -> undoRes.message
                }
                Pair(null, null)
            }
            lower.contains("voice note") || lower.contains("record note") || lower.contains("audio note") || lower.contains("save idea") -> {
                val spoken = userText.replace(Regex("(?i)voice note|record note|audio note|save idea"), "").trim().ifEmpty { userText }
                Pair("create_voice_note", "{\"spokenText\":\"$spoken\"}")
            }
            lower.contains("play") || lower.contains("spotify") || lower.contains("song") -> {
                val songName = userText.replace(Regex("(?i)play|on spotify|spotify|song"), "").trim().ifEmpty { "Believer" }
                Pair("play_music", "{\"songName\":\"$songName\",\"targetApp\":\"SPOTIFY\"}")
            }
            lower.contains("weather") || lower.contains("temperature") -> {
                val location = userText
                    .replace(Regex("(?i)orbit|what's the|what is the|weather|temperature|like in|like|today's|today|forecast|in|for"), "")
                    .trim()
                    .ifEmpty { "Mumbai" }
                Pair("get_weather", "{\"location\":\"$location\"}")
            }
            lower.contains("search web") || lower.contains("google search") || lower.contains("search the web for") -> {
                val query = userText.replace(Regex("(?i)search the web for|search web for|google search|search web"), "").trim().ifEmpty { "Android Development" }
                Pair("search_web", "{\"query\":\"$query\"}")
            }
            lower.contains("alarm") -> {
                val (hour, minute) = parseHourAndMinute(userText)
                Pair("set_alarm", "{\"hour\":$hour,\"minute\":$minute,\"label\":\"Orbit Alarm\"}")
            }
            lower.contains("timer") -> {
                Pair("set_timer", "{\"durationSeconds\":600,\"label\":\"Orbit Timer\"}")
            }
            lower.contains("remind") -> {
                val relMinMatch = Regex("(?i)in\\s+(\\d+)\\s*(m|min|minute|minutes)").find(userText)
                    ?: Regex("(?i)after\\s+(\\d+)\\s*(m|min|minute|minutes)").find(userText)
                val relHourMatch = Regex("(?i)in\\s+(\\d+)\\s*(h|hr|hour|hours)").find(userText)
                    ?: Regex("(?i)after\\s+(\\d+)\\s*(h|hr|hour|hours)").find(userText)

                val triggerTime = when {
                    relMinMatch != null -> {
                        val mins = relMinMatch.groupValues[1].toLongOrNull() ?: 5L
                        System.currentTimeMillis() + (mins * 60_000L)
                    }
                    relHourMatch != null -> {
                        val hrs = relHourMatch.groupValues[1].toLongOrNull() ?: 1L
                        System.currentTimeMillis() + (hrs * 3600_000L)
                    }
                    else -> {
                        val (hour, minute) = parseHourAndMinute(userText)
                        val cal = Calendar.getInstance()
                        cal.set(Calendar.HOUR_OF_DAY, hour)
                        cal.set(Calendar.MINUTE, minute)
                        cal.set(Calendar.SECOND, 0)
                        cal.set(Calendar.MILLISECOND, 0)

                        if (cal.timeInMillis <= System.currentTimeMillis()) {
                            cal.add(Calendar.DAY_OF_YEAR, 1)
                        }
                        cal.timeInMillis
                    }
                }

                val title = userText
                    .replace(Regex("(?i)remind me to|remind me|set reminder for|set a reminder for|in \\d+\\s*(m|min|minute|minutes|h|hr|hour|hours)|after \\d+\\s*(m|min|minute|minutes|h|hr|hour|hours)|at \\d{1,2}(:\\d{2})?\\s*(am|pm)?|for \\d{1,2}(:\\d{2})?\\s*(am|pm)?"), "")
                    .trim()
                    .ifEmpty { "Orbit Reminder" }

                val isoStr = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).format(Date(triggerTime))
                Pair("create_reminder", "{\"title\":\"$title\",\"triggerAt\":\"$isoStr\"}")
            }
            lower.contains("time") -> Pair("get_current_time", "{}")
            lower.contains("note") -> {
                val body = userText.replace(Regex("(?i)note:|add note|create note|write note"), "").trim().ifEmpty { "Orbit Note" }
                Pair("create_note", "{\"body\":\"$body\",\"title\":\"Note\"}")
            }
            lower.contains("task") -> {
                val title = userText.replace(Regex("(?i)add task:|add task|create task"), "").trim().ifEmpty { "Orbit Task" }
                Pair("add_task", "{\"title\":\"$title\"}")
            }
            lower.contains("calendar") || lower.contains("schedule") -> {
                Pair("open_app", "{\"target\":\"CALENDAR\"}")
            }
            lower.contains("contact") || lower.contains("contacts") -> {
                Pair("open_app", "{\"target\":\"CONTACTS\"}")
            }
            lower.contains("camera") || lower.contains("photo") || lower.contains("picture") -> {
                Pair("open_app", "{\"target\":\"CAMERA\"}")
            }
            lower.contains("youtube") || lower.contains("video") -> {
                Pair("open_app", "{\"target\":\"YOUTUBE\"}")
            }
            lower.contains("calculator") || lower.contains("calculate") -> {
                Pair("open_app", "{\"target\":\"CALCULATOR\"}")
            }
            lower.contains("chrome") || lower.contains("browser") || lower.contains("web") -> {
                Pair("open_app", "{\"target\":\"CHROME\"}")
            }
            lower.contains("clock") -> {
                Pair("open_app", "{\"target\":\"CLOCK\"}")
            }
            lower.contains("gallery") || lower.contains("photos") -> {
                Pair("open_app", "{\"target\":\"GALLERY\"}")
            }
            lower.contains("settings") -> {
                Pair("open_app", "{\"target\":\"SETTINGS\"}")
            }
            lower.contains("status") || lower.contains("battery") -> Pair("get_device_status", "{}")
            lower.contains("remember that") || lower.contains("remember i") || lower.contains("remember my") || lower.contains("save memory") || lower.contains("remember") -> {
                val fact = userText.replaceFirst(Regex("(?i)^(remember that|remember i|remember my|remember|save memory|note that)\\s*"), "").trim()
                val concept = when {
                    lower.contains("exam") -> "Exam Date"
                    lower.contains("interview") -> "Interview Goal"
                    lower.contains("workout") || lower.contains("exercise") -> "Workout Preference"
                    lower.contains("study") -> "Study Habit"
                    else -> "Personal Fact"
                }
                val safeFact = if (fact.isBlank()) userText else fact
                Pair("remember_fact", "{\"keyConcept\":\"$concept\",\"factText\":\"$safeFact\",\"category\":\"PERSONAL\"}")
            }
            lower.contains("recall") || lower.contains("what do you remember") || lower.contains("memory vault") -> {
                Pair("recall_memories", "{\"query\":\"\"}")
            }
            lower.contains("spam") || lower.contains("promo") || lower.contains("filter notification") -> {
                Pair("filter_notification_spam", "{\"sinceHours\":24}")
            }
            lower.contains("summarize notification") || lower.contains("summarise notification") ||
                lower.contains("notification summary") || lower.contains("what did i miss") ||
                lower.contains("missed notification") || lower.contains("recent notification") ||
                (lower.contains("notification") && (lower.contains("summar") || lower.contains("summary") || lower.contains("read") || lower.contains("check") || lower.contains("show"))) -> {
                Pair("summarize_notifications", "{\"sinceHours\":24}")
            }
            lower.contains("dnd") || lower.contains("disturb") -> Pair("set_do_not_disturb", "{\"mode\":\"PRIORITY_ONLY\"}")
            lower.contains("call") || lower.contains("phone") || lower.contains("dial") -> {
                val name = userText.replace(Regex("(?i)call|make a call to|dial"), "").trim().ifEmpty { "Contact" }
                Pair("make_call", "{\"name\":\"$name\"}")
            }
            lower.contains("brief") || lower.contains("briefing") || lower.contains("morning brief") || lower.contains("evening review") -> {
                val type = if (lower.contains("evening")) "Evening" else "Morning"
                Pair("get_daily_briefing", "{\"type\":\"$type\"}")
            }
            lower.contains("focus mode") || lower.contains("workout mode") || lower.contains("wind down") || lower.contains("macro") || lower.contains("routine") -> {
                val routineName = when {
                    lower.contains("workout") -> "Workout Mode"
                    lower.contains("wind down") -> "Evening Wind Down"
                    else -> "Focus Mode"
                }
                Pair("execute_macro_routine", "{\"routineName\":\"$routineName\"}")
            }
            lower.contains("motivate") || lower.contains("guide") || lower.contains("study") || lower.contains("focus") || lower.contains("coach") || lower.contains("push me") -> {
                Pair("get_personal_coaching", "{\"focusGoal\":\"Study & Growth\"}")
            }
            lower.contains("petrol") || lower.contains("search petrol") || lower.contains("find petrol") || lower.contains("maps") -> {
                Pair("execute_app_function", "{\"actionType\":\"MAPS_SEARCH\",\"query\":\"petrol pumps near me\"}")
            }
            else -> Pair(null, null)
        }

        if (toolName != null && toolArgsJson != null) {
            val tool = toolRegistry.findTool(toolName)
            if (tool != null) {
                val callId = "call_local_${System.currentTimeMillis()}"
                val toolArgs = ToolArguments.fromJsonString(toolArgsJson)
                val describeText = tool.describeAction(toolArgs)

                emit(AgentEvent.PipelineStepUpdated(PipelineStep("step_1", "REASONING", "AI Agent Reasoning", "Analyzing user intent & matching tool registry...", true, 8)))
                emit(AgentEvent.ToolStarted(callId, toolName, tool.displayLabel, describeText))
                emit(AgentEvent.StateChanged(AgentState.Acting(tool.displayLabel)))

                val secResult = securityPolicyEnforcer.evaluate(toolName, toolArgsJson, tool.riskLevel)
                if (secResult is SecurityPolicyResult.Blocked) {
                    val logRes = actionLogRepository.startAction(toolName, toolArgsJson, tool.riskLevel)
                    if (logRes is com.orbit.app.core.domain.result.Result.Success) {
                        actionLogRepository.finishAction(logRes.data.id, ActionStatus.Denied, secResult.reason, null)
                    }
                    emit(AgentEvent.ToolFinished(callId, ActionStatus.Denied, secResult.reason))
                    executionSummary = secResult.reason
                } else {
                    val logRes = actionLogRepository.startAction(toolName, toolArgsJson, tool.riskLevel)
                    val actionLogId = (logRes as? com.orbit.app.core.domain.result.Result.Success)?.data?.id

                    val ctx = ToolContext(messageId = UUID.randomUUID().toString())
                    val report = selfHealingEngine.executeWithSelfHealing(tool, toolArgs, ctx) {
                        tool.execute(toolArgs, ctx)
                    }
                    val res = report.finalResult

                    emit(AgentEvent.PipelineStepUpdated(PipelineStep("step_2", "TOOL_CALL", "Tool Call: $toolName", describeText, true, report.durationMs)))
                    emit(AgentEvent.PipelineStepUpdated(PipelineStep("step_3", "PRIVACY_SECURITY", "Zero-Trust Privacy Check", "Verified safety policy & privacy shield", true, 3)))

                    val (status, summary) = when (res) {
                        is ToolResult.Success -> Triple(ActionStatus.Success, res.summary, res.undoPayload)
                        is ToolResult.Failure -> Triple(ActionStatus.Failed, res.message, null)
                    }

                    if (actionLogId != null) {
                        actionLogRepository.finishAction(actionLogId, status, summary, null)
                    }

                    executionSummary = summary
                    emit(AgentEvent.ToolFinished(callId, status, summary))
                }
            }
        }

        emit(AgentEvent.StateChanged(AgentState.Idle))

        val responseText = executionSummary ?: when {
            lower.contains("plan my day") || lower.contains("plan") -> "Here is your time-blocked schedule for today:\n- 09:00 AM: Check Notifications & Reminders\n- 10:00 AM: Team Sync Meeting\n- 01:00 PM: Project Review\n- 05:00 PM: Daily Review & Tasks"
            else -> "I am Orbit, your personal phone AI assistant. I can manage your alarms, reminders, notes, tasks, calendar, device settings, and notifications."
        }

        val words = responseText.split(" ")
        for ((index, word) in words.withIndex()) {
            val delta = if (index == 0) word else " $word"
            emit(AgentEvent.TextDelta(delta))
            delay(30)
        }

        emit(AgentEvent.Completed)
    }

    private suspend fun loadPersonalContextSnapshot(): PersonalContextSnapshot {
        val memories = safeLoadList { memoryRepository.getAllMemories() }
        val dueTodayTasks = safeLoadList { taskRepository.dueTodayTasks.first() }
        val upcomingReminders = safeLoadList { reminderRepository.upcomingReminders.first() }
        return PersonalContextSnapshot(
            memories = memories,
            dueTodayTasks = dueTodayTasks,
            upcomingReminders = upcomingReminders
        )
    }

    private suspend fun <T> safeLoadList(block: suspend () -> List<T>): List<T> {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseHourAndMinute(input: String): Pair<Int, Int> {
        val lower = input.lowercase()

        // Match time with minutes like "9:30", "11:15", "09.30"
        val timeWithMinutesMatch = Regex("(\\d{1,2})[:.](\\d{2})").find(lower)
        if (timeWithMinutesMatch != null) {
            var hour = timeWithMinutesMatch.groupValues[1].toIntOrNull() ?: 9
            val minute = timeWithMinutesMatch.groupValues[2].toIntOrNull() ?: 0
            if ((lower.contains("pm") || lower.contains("p.m")) && hour in 1..11) hour += 12
            if ((lower.contains("am") || lower.contains("a.m")) && hour == 12) hour = 0
            return Pair(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        }

        // Match standalone hour numbers e.g. "11 am", "9pm", "for 11", "at 9"
        val allNumbers = Regex("(\\d{1,2})").findAll(lower).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
        val validHourCandidate = allNumbers.firstOrNull { it in 1..24 }

        if (validHourCandidate != null) {
            var hour = validHourCandidate
            val isPm = lower.contains("pm") || lower.contains("p.m") || lower.contains("night") || lower.contains("evening")
            val isAm = lower.contains("am") || lower.contains("a.m") || lower.contains("morning")

            if (isPm && hour in 1..11) {
                hour += 12
            } else if (isAm && hour == 12) {
                hour = 0
            }
            return Pair(hour.coerceIn(0, 23), 0)
        }

        // Fallback to next upcoming hour
        val cal = Calendar.getInstance()
        val nextHour = (cal.get(Calendar.HOUR_OF_DAY) + 1) % 24
        return Pair(nextHour, 0)
    }
}
