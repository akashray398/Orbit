package com.orbit.app.core.tools

import com.orbit.app.core.data.database.daos.UserMemoryDao
import com.orbit.app.core.data.database.entities.UserMemoryEntity
import com.orbit.app.core.domain.model.RiskLevel
import com.orbit.app.core.domain.model.Tool
import com.orbit.app.core.domain.model.ToolArguments
import com.orbit.app.core.domain.model.ToolContext
import com.orbit.app.core.domain.model.ToolResult
import com.orbit.app.core.domain.model.ToolSpec
import java.util.UUID
import javax.inject.Inject

class RememberFactTool @Inject constructor(
    private val userMemoryDao: UserMemoryDao
) : Tool {

    override val spec: ToolSpec = ToolSpec(
        name = "remember_fact",
        description = "Saves a personal fact, preference, exam date, or goal into Orbit's long-term memory vault.",
        parametersJsonSchema = """
            {
                "type": "object",
                "properties": {
                    "keyConcept": { "type": "string", "maxLength": 100 },
                    "factText": { "type": "string", "maxLength": 300 },
                    "category": { "type": "string", "enum": ["CAREER", "PREFERENCE", "GOAL", "PERSONAL"], "default": "PERSONAL" }
                },
                "required": ["keyConcept", "factText"]
            }
        """.trimIndent()
    )

    override val riskLevel: RiskLevel = RiskLevel.Low
    override val displayLabel: String = "Saving to Memory Vault..."

    override suspend fun execute(args: ToolArguments, ctx: ToolContext): ToolResult {
        val keyConcept = args.getString("keyConcept")
        val factText = args.getString("factText")
        val category = args.getOptionalString("category") ?: "PERSONAL"

        val entity = UserMemoryEntity(
            id = UUID.randomUUID().toString(),
            keyConcept = keyConcept,
            factText = factText,
            category = category
        )

        userMemoryDao.insertMemory(entity)

        return ToolResult.Success(summary = "Saved to Memory Vault: '$keyConcept' -> '$factText'")
    }

    override fun describeAction(args: ToolArguments): String {
        val keyConcept = args.getOptionalString("keyConcept") ?: "Fact"
        return "Remember '$keyConcept'"
    }
}
