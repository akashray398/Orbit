package com.orbit.app.core.tools

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.orbit.app.core.domain.model.RiskLevel
import com.orbit.app.core.domain.model.Tool
import com.orbit.app.core.domain.model.ToolArguments
import com.orbit.app.core.domain.model.ToolContext
import com.orbit.app.core.domain.model.ToolResult
import com.orbit.app.core.domain.model.ToolSpec
import com.orbit.app.core.tools.helpers.ToolIntentLauncher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class SearchWebTool @Inject constructor(
    @ApplicationContext private val context: Context,
    private val intentLauncher: ToolIntentLauncher
) : Tool {

    override val spec: ToolSpec = ToolSpec(
        name = "search_web",
        description = "Performs a live web search or opens default browser to query current information.",
        parametersJsonSchema = """
            {
                "type": "object",
                "properties": {
                    "query": { "type": "string" }
                },
                "required": ["query"]
            }
        """.trimIndent()
    )

    override val riskLevel: RiskLevel = RiskLevel.Low
    override val displayLabel: String = "Searching web..."

    override suspend fun execute(args: ToolArguments, ctx: ToolContext): ToolResult {
        val query = args.getString("query")

        val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, query)
        }

        val url = "https://www.google.com/search?q=${Uri.encode(query)}"
        val fallbackIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))

        val result = intentLauncher.launchIntent(intent, "Searching web for '$query'...")
        return if (result is ToolResult.Success) {
            result
        } else {
            intentLauncher.launchIntent(fallbackIntent, "Searching web for '$query'...")
        }
    }

    override fun describeAction(args: ToolArguments): String {
        val query = args.getOptionalString("query") ?: "query"
        return "Search web for '$query'"
    }
}
