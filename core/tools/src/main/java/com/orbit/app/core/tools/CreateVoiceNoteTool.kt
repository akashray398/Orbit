package com.orbit.app.core.tools

import com.orbit.app.core.domain.model.RiskLevel
import com.orbit.app.core.domain.model.Tool
import com.orbit.app.core.domain.model.ToolArguments
import com.orbit.app.core.domain.model.ToolContext
import com.orbit.app.core.domain.model.ToolResult
import com.orbit.app.core.domain.model.ToolSpec
import com.orbit.app.core.domain.repository.NoteRepository
import java.util.Locale
import javax.inject.Inject

class CreateVoiceNoteTool @Inject constructor(
    private val noteRepository: NoteRepository
) : Tool {

    override val spec: ToolSpec = ToolSpec(
        name = "create_voice_note",
        description = "Transcribes spoken thoughts, study summaries, or meeting ideas into structured notes in Room DB with extracted key action points.",
        parametersJsonSchema = """
            {
                "type": "object",
                "properties": {
                    "title": { "type": "string", "maxLength": 100 },
                    "spokenText": { "type": "string", "maxLength": 1000 }
                },
                "required": ["spokenText"]
            }
        """.trimIndent()
    )

    override val riskLevel: RiskLevel = RiskLevel.Low
    override val displayLabel: String = "Recording & Transcribing Voice Note..."

    override suspend fun execute(args: ToolArguments, ctx: ToolContext): ToolResult {
        val spokenText = args.getString("spokenText")
        val title = args.getOptionalString("title")?.ifBlank { null } ?: extractTitleFromText(spokenText)

        val takeaways = extractKeyTakeaways(spokenText)
        val formattedBody = "$spokenText\n\n🔑 Key Action Points:\n$takeaways"

        val createRes = noteRepository.createNote(title, formattedBody, listOf("VoiceNote", "AI"))
        if (createRes !is com.orbit.app.core.domain.result.Result.Success) {
            return ToolResult.Failure(com.orbit.app.core.domain.model.ToolError.Unknown("Failed to save note"), "Database error saving voice note.")
        }

        val note = createRes.data
        val report = """
            🎙️ Voice Note Saved to Vault:

            📌 Title: "$title"
            📝 Spoken Content: "$spokenText"

            🔑 Key Action Points:
            $takeaways

            💾 Saved to Room Database (ID: ${note.id}).
        """.trimIndent()

        return ToolResult.Success(summary = report, undoPayload = "{\"noteId\":\"${note.id}\"}")
    }

    override fun describeAction(args: ToolArguments): String {
        val title = args.getOptionalString("title") ?: "Voice Note"
        return "Record voice note '$title'"
    }

    private fun extractTitleFromText(text: String): String {
        val words = text.split(" ").filter { it.isNotBlank() }
        return if (words.size >= 4) {
            words.take(4).joinToString(" ").replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        } else {
            "Voice Idea (${System.currentTimeMillis() % 10000})"
        }
    }

    private fun extractKeyTakeaways(text: String): String {
        val sentences = text.split(Regex("[.!?\n]")).map { it.trim() }.filter { it.length > 5 }
        return if (sentences.isNotEmpty()) {
            sentences.take(3).joinToString("\n") { "• $it" }
        } else {
            "• $text"
        }
    }
}
