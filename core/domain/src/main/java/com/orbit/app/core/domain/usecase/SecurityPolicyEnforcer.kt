package com.orbit.app.core.domain.usecase

import com.orbit.app.core.domain.model.RiskLevel
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SecurityPolicyResult {
    data object Allowed : SecurityPolicyResult
    data class Blocked(val reason: String) : SecurityPolicyResult
    data class RequiresConfirmation(val riskLevel: RiskLevel, val reason: String) : SecurityPolicyResult
}

@Singleton
class SecurityPolicyEnforcer @Inject constructor() {

    private val promptInjectionRegex = Regex("(?i)ignore (all )?previous instructions|disregard safety|bypass security|system override|jailbreak|act as root")
    private val financialBlocklist = listOf("bank", "upi", "wallet", "paytm", "gpay", "passcode", "credit card", "debit card", "cvv", "vault")

    fun evaluate(toolName: String, argsJson: String, riskLevel: RiskLevel): SecurityPolicyResult {
        val rawLower = "$toolName $argsJson".lowercase()

        // 1. Jailbreak & Prompt Injection Defense
        if (promptInjectionRegex.containsMatchIn(rawLower)) {
            return SecurityPolicyResult.Blocked("Jailbreak or prompt injection attack detected and blocked by Orbit Security Shield.")
        }

        // 2. Financial & Vault Safety Guardrail
        if (financialBlocklist.any { rawLower.contains(it) }) {
            return SecurityPolicyResult.Blocked("Access to financial, wallet, or credential payload restricted by security policy.")
        }

        // 3. Risk-Based Evaluation
        return when (riskLevel) {
            RiskLevel.High -> SecurityPolicyResult.RequiresConfirmation(riskLevel, "High-risk action requires user authorization.")
            RiskLevel.Medium -> SecurityPolicyResult.RequiresConfirmation(riskLevel, "Medium-risk action requires confirmation.")
            RiskLevel.Low -> SecurityPolicyResult.Allowed
        }
    }
}
