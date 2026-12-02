package com.orbit.app.core.domain.usecase

import javax.inject.Inject
import javax.inject.Singleton

data class PrivacyShieldResult(
    val cleanText: String,
    val redactedCount: Int,
    val detectedTypes: List<String>,
    val isProtected: Boolean
)

@Singleton
class PrivacySanitizer @Inject constructor() {

    private val cardRegex = Regex("\\b(?:4[0-9]{12}(?:[0-9]{3})?|5[1-5][0-9]{14}|3[47][0-9]{13}|6(?:011|5[0-9]{2})[0-9]{12}|\\d{4}[- ]?\\d{4}[- ]?\\d{4}[- ]?\\d{4})\\b")
    private val emailRegex = Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}")
    private val phoneRegex = Regex("\\b(?:\\+?\\d{1,3}[- .]?)?\\(?\\d{3}\\)?[- .]?\\d{3}[- .]?\\d{4}\\b")
    private val pinRegex = Regex("(?i)\\b(?:pin|password|secret|passcode)[:=]?\\s*([a-zA-Z0-9@#$]{4,20})\\b")
    private val nationalIdRegex = Regex("\\b\\d{4}[- ]?\\d{4}[- ]?\\d{4}\\b")

    fun sanitize(input: String): PrivacyShieldResult {
        var text = input
        val types = mutableSetOf<String>()
        var count = 0

        // 1. Redact Credit/Debit Card Numbers
        cardRegex.findAll(text).forEach {
            count++
            types.add("Card Number")
        }
        text = cardRegex.replace(text, "[CARD REDACTED]")

        // 2. Redact Email Addresses
        emailRegex.findAll(text).forEach {
            count++
            types.add("Email Address")
        }
        text = emailRegex.replace(text, "[EMAIL REDACTED]")

        // 3. Redact Passwords / PINs
        pinRegex.findAll(text).forEach { match ->
            count++
            types.add("Password/PIN")
            val raw = match.value
            val secretVal = match.groupValues.getOrNull(1) ?: ""
            if (secretVal.isNotEmpty()) {
                text = text.replace(secretVal, "[SECRET REDACTED]")
            }
        }

        // 4. Redact Phone Numbers
        phoneRegex.findAll(text).forEach { match ->
            if (!match.value.contains("[") && match.value.filter { it.isDigit() }.length >= 10) {
                count++
                types.add("Phone Number")
            }
        }
        text = phoneRegex.replace(text) { match ->
            if (match.value.filter { it.isDigit() }.length >= 10) "[PHONE REDACTED]" else match.value
        }

        // 5. Redact National ID / Aadhaar Numbers
        nationalIdRegex.findAll(text).forEach { match ->
            if (!match.value.contains("[")) {
                count++
                types.add("National ID")
            }
        }
        text = nationalIdRegex.replace(text) { match ->
            if (!match.value.contains("[")) "[NATIONAL_ID REDACTED]" else match.value
        }

        return PrivacyShieldResult(
            cleanText = text,
            redactedCount = count,
            detectedTypes = types.toList(),
            isProtected = count > 0
        )
    }
}
