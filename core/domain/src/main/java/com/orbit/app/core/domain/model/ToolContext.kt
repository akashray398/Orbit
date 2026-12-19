package com.orbit.app.core.domain.model

import java.util.TimeZone

data class ToolContext(
    val conversationId: String = "default_conversation",
    val messageId: String,
    val currentTimeMillis: Long = System.currentTimeMillis(),
    val timeZoneId: String = TimeZone.getDefault().id,
    val locale: String = "en-IN"
)
