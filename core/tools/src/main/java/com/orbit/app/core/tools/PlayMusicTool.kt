package com.orbit.app.core.tools

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import com.orbit.app.core.domain.model.RiskLevel
import com.orbit.app.core.domain.model.Tool
import com.orbit.app.core.domain.model.ToolArguments
import com.orbit.app.core.domain.model.ToolContext
import com.orbit.app.core.domain.model.ToolResult
import com.orbit.app.core.domain.model.ToolSpec
import com.orbit.app.core.tools.helpers.ToolIntentLauncher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class PlayMusicTool @Inject constructor(
    @ApplicationContext private val context: Context,
    private val intentLauncher: ToolIntentLauncher
) : Tool {

    override val spec: ToolSpec = ToolSpec(
        name = "play_music",
        description = "Plays a specified song or artist on Spotify or default music app.",
        parametersJsonSchema = """
            {
                "type": "object",
                "properties": {
                    "songName": { "type": "string" },
                    "targetApp": { "type": "string", "enum": ["SPOTIFY", "YOUTUBE_MUSIC"], "default": "SPOTIFY" }
                },
                "required": ["songName"]
            }
        """.trimIndent()
    )

    override val riskLevel: RiskLevel = RiskLevel.Low
    override val displayLabel: String = "Playing song on Spotify..."

    override suspend fun execute(args: ToolArguments, ctx: ToolContext): ToolResult {
        val songName = args.getString("songName")
        val targetApp = args.getOptionalString("targetApp") ?: "SPOTIFY"

        val pm = context.packageManager
        val spotifyPkg = "com.spotify.music"
        val ytMusicPkg = "com.google.android.apps.youtube.music"

        val selectedPkg = if (targetApp.equals("YOUTUBE_MUSIC", ignoreCase = true)) ytMusicPkg else spotifyPkg

        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(SearchManager.QUERY, songName)
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/audio")
            putExtra(MediaStore.EXTRA_MEDIA_TITLE, songName)
            if (pm.getLaunchIntentForPackage(selectedPkg) != null) {
                setPackage(selectedPkg)
            }
        }

        val fallbackUrl = "https://open.spotify.com/search/${Uri.encode(songName)}"
        val fallbackIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))

        val result = intentLauncher.launchIntent(intent, "Opening Spotify and playing '$songName'...")
        return if (result is ToolResult.Success) {
            result
        } else {
            intentLauncher.launchIntent(fallbackIntent, "Searching Spotify for '$songName'...")
        }
    }

    override fun describeAction(args: ToolArguments): String {
        val song = args.getOptionalString("songName") ?: "song"
        return "Play '$song' on Spotify"
    }
}
