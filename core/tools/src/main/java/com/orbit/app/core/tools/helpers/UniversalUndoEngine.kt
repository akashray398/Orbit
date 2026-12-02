package com.orbit.app.core.tools.helpers

import com.orbit.app.core.domain.model.ActionStatus
import com.orbit.app.core.domain.model.ToolError
import com.orbit.app.core.domain.model.ToolResult
import com.orbit.app.core.domain.repository.ActionLogRepository
import com.orbit.app.core.domain.repository.ToolRegistry
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UniversalUndoEngine @Inject constructor(
    private val actionLogRepository: ActionLogRepository,
    private val toolRegistry: ToolRegistry
) {
    suspend fun undoLastAction(): ToolResult {
        val list = actionLogRepository.timeline.first()
        val lastAction = list.firstOrNull { it.undoPayloadJson != null && it.status != ActionStatus.Undone }
            ?: return ToolResult.Failure(ToolError.NotFound, "No reversible action found to undo.")

        val tool = toolRegistry.findTool(lastAction.toolName)
            ?: return ToolResult.Failure(ToolError.NotFound, "Tool '${lastAction.toolName}' not found for undo.")

        val payload = lastAction.undoPayloadJson ?: return ToolResult.Failure(ToolError.InvalidArguments, "Empty undo payload")

        val undoRes: ToolResult = try {
            tool.undo(payload) ?: ToolResult.Failure(ToolError.Unknown("Undo not supported"), "Undo not supported for this action.")
        } catch (e: Exception) {
            ToolResult.Failure(ToolError.Unknown(e.message ?: "Undo failed"), "Failed to execute atomic rollback.")
        }

        if (undoRes is ToolResult.Success) {
            actionLogRepository.markUndone(lastAction.id)
        }

        return undoRes
    }
}
