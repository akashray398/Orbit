package com.orbit.app.core.tools.helpers

import com.orbit.app.core.domain.model.Tool
import com.orbit.app.core.domain.model.ToolArguments
import com.orbit.app.core.domain.model.ToolContext
import com.orbit.app.core.domain.model.ToolResult
import javax.inject.Inject
import javax.inject.Singleton

data class SelfHealingReport(
    val toolName: String,
    val isSelfHealed: Boolean,
    val primaryAttemptFailed: Boolean,
    val healingStrategy: String?,
    val finalResult: ToolResult,
    val durationMs: Long
)

@Singleton
class SelfHealingAgentEngine @Inject constructor() {

    suspend fun executeWithSelfHealing(
        tool: Tool,
        args: ToolArguments,
        ctx: ToolContext,
        fallbackAction: (suspend () -> ToolResult)? = null
    ): SelfHealingReport {
        val startTime = System.currentTimeMillis()

        // Primary Attempt
        val primaryResult = try {
            tool.execute(args, ctx)
        } catch (e: Exception) {
            ToolResult.Failure(com.orbit.app.core.domain.model.ToolError.Unknown(e.message ?: "Primary execution error"), e.message ?: "Error")
        }

        if (primaryResult is ToolResult.Success) {
            return SelfHealingReport(
                toolName = tool.spec.name,
                isSelfHealed = false,
                primaryAttemptFailed = false,
                healingStrategy = null,
                finalResult = primaryResult,
                durationMs = System.currentTimeMillis() - startTime
            )
        }

        // Self-Healing Secondary Attempt
        if (fallbackAction != null) {
            val healingResult = try {
                fallbackAction.invoke()
            } catch (e: Exception) {
                ToolResult.Failure(com.orbit.app.core.domain.model.ToolError.Unknown("Self-healing fallback failed"), "Fallback error")
            }

            if (healingResult is ToolResult.Success) {
                return SelfHealingReport(
                    toolName = tool.spec.name,
                    isSelfHealed = true,
                    primaryAttemptFailed = true,
                    healingStrategy = "Swapped to secondary package intent fallback",
                    finalResult = healingResult,
                    durationMs = System.currentTimeMillis() - startTime
                )
            }
        }

        return SelfHealingReport(
            toolName = tool.spec.name,
            isSelfHealed = false,
            primaryAttemptFailed = true,
            healingStrategy = "Execution unresolvable on current device configuration",
            finalResult = primaryResult,
            durationMs = System.currentTimeMillis() - startTime
        )
    }
}
