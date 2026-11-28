package com.orbit.app.core.tools

import com.orbit.app.core.data.database.daos.UserMemoryDao
import com.orbit.app.core.domain.model.RiskLevel
import com.orbit.app.core.domain.model.Tool
import com.orbit.app.core.domain.model.ToolArguments
import com.orbit.app.core.domain.model.ToolContext
import com.orbit.app.core.domain.model.ToolResult
import com.orbit.app.core.domain.model.ToolSpec
import javax.inject.Inject

class RecallMemoriesTool @Inject constructor(
    private val userMemoryDao: UserMemoryDao
) : Tool {

    override val spec: ToolSpec = ToolSpec(
        name = "recall_memories",
        description = "Retrieves stored personal facts, preferences, exam dates, or goals from Orbit's memory vault.",
        parametersJsonSchema = """
            {
                "type": "object",
                "properties": {
                    "query": { "type": "string", "default": "" }
                }
            }
        """.trimIndent()
    )

    override val riskLevel: RiskLevel = RiskLevel.Low
    override val displayLabel: String = "Accessing Memory Vault..."
    override val isReadOnly: Boolean = true

    override suspend fun execute(args: ToolArguments, ctx: ToolContext): ToolResult {
        val query = args.getOptionalString("query") ?: ""

        val memories = if (query.isBlank()) {
            userMemoryDao.getAllMemories()
        } else {
            userMemoryDao.searchMemories(query)
        }

        if (memories.isEmpty()) {
            return ToolResult.Success(summary = "No saved memories found matching '$query'. Tell Orbit: \"Remember that...\" to save personal facts!")
        }

        val sb = StringBuilder("🧠 Saved Personal Memory Vault (${memories.size} entries):\n\n")
        memories.forEach { mem ->
            sb.append("• [${mem.keyConcept}]: ${mem.factText}\n")
        }

        return ToolResult.Success(summary = sb.toString())
    }

    override fun describeAction(args: ToolArguments): String = "Recall Personal Memory Vault"
}
