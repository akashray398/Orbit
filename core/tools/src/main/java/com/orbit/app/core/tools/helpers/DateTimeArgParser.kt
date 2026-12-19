package com.orbit.app.core.tools.helpers

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object DateTimeArgParser {

    fun parseIsoToEpochMillis(isoString: String, timeZoneId: String = TimeZone.getDefault().id): Long? {
        val trimmed = isoString.trim()

        // 1. Check if string is epoch milliseconds
        trimmed.toLongOrNull()?.let { epoch ->
            if (epoch > 1_000_000_000_000L) return epoch
        }

        // 2. Check for relative minute expressions e.g. "in 5 minutes", "in 10 mins", "5m"
        val minMatch = Regex("(?i)^(in\\s+)?(\\d+)\\s*(m|min|mins|minute|minutes)$").find(trimmed)
        if (minMatch != null) {
            val mins = minMatch.groupValues[2].toLongOrNull() ?: 0L
            return System.currentTimeMillis() + (mins * 60_000L)
        }

        // 3. Check for relative hour expressions e.g. "in 2 hours", "in 1 hr", "2h"
        val hrMatch = Regex("(?i)^(in\\s+)?(\\d+)\\s*(h|hr|hrs|hour|hours)$").find(trimmed)
        if (hrMatch != null) {
            val hrs = hrMatch.groupValues[2].toLongOrNull() ?: 0L
            return System.currentTimeMillis() + (hrs * 3600_000L)
        }

        // 4. Fallback to ISO formats
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd"
        )

        val tz = TimeZone.getTimeZone(timeZoneId)
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.timeZone = tz
                val date = sdf.parse(trimmed)
                if (date != null) return date.time
            } catch (_: Exception) {}
        }
        return null
    }

    fun formatEpochToIso(epochMillis: Long, timeZoneId: String = TimeZone.getDefault().id): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone(timeZoneId)
        return sdf.format(Date(epochMillis))
    }
}
