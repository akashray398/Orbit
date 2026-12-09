package com.orbit.app.core.domain.model

data class PipelineStep(
    val id: String,
    val stepType: String, // REASONING, TOOL_CALL, PRIVACY_SECURITY, COMPLETED
    val title: String,
    val description: String,
    val isCompleted: Boolean = false,
    val durationMs: Long = 0L
)

sealed interface AgentEvent {
    data class StateChanged(val state: AgentState) : AgentEvent
    data class TextDelta(val delta: String) : AgentEvent
    data class ToolStarted(
        val callId: String,
        val toolName: String,
        val label: String,
        val describeText: String
    ) : AgentEvent
    data class ToolFinished(
        val callId: String,
        val status: ActionStatus,
        val summary: String
    ) : AgentEvent
    data class PipelineStepUpdated(val step: PipelineStep) : AgentEvent
    data object StepLimitReached : AgentEvent
    data object Completed : AgentEvent
    data class Failed(val error: AppError) : AgentEvent
}
