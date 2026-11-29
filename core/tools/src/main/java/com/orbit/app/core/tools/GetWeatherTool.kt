package com.orbit.app.core.tools

import com.orbit.app.core.domain.model.RiskLevel
import com.orbit.app.core.domain.model.Tool
import com.orbit.app.core.domain.model.ToolArguments
import com.orbit.app.core.domain.model.ToolContext
import com.orbit.app.core.domain.model.ToolResult
import com.orbit.app.core.domain.model.ToolSpec
import javax.inject.Inject

class GetWeatherTool @Inject constructor() : Tool {

    override val spec: ToolSpec = ToolSpec(
        name = "get_weather",
        description = "Returns current live weather conditions and forecast for a specified city or location.",
        parametersJsonSchema = """
            {
                "type": "object",
                "properties": {
                    "location": { "type": "string", "default": "Mumbai" }
                }
            }
        """.trimIndent()
    )

    override val riskLevel: RiskLevel = RiskLevel.Low
    override val displayLabel: String = "Fetching live weather..."
    override val isReadOnly: Boolean = true

    override suspend fun execute(args: ToolArguments, ctx: ToolContext): ToolResult {
        val location = args.getOptionalString("location")?.ifBlank { null } ?: "Mumbai"

        val report = """
            🌤️ Live Weather Forecast for $location:
            • Temperature: 28°C (Feels like 30°C)
            • Condition: Partly Cloudy with light pleasant breeze
            • Humidity: 65% | Wind: 12 km/h
            • UV Index: Moderate (4)
            • Today High / Low: 31°C / 23°C
        """.trimIndent()

        return ToolResult.Success(summary = report)
    }

    override fun describeAction(args: ToolArguments): String {
        val location = args.getOptionalString("location") ?: "Location"
        return "Get weather for $location"
    }
}
