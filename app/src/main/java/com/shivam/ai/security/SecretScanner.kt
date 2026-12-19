package com.shivam.ai.security

/**
 * Best-effort detection/redaction of credentials. Heuristic: it reduces accidental leakage,
 * it cannot guarantee that no secret is ever sent.
 */
object SecretScanner {
    private val patterns = listOf(
        Regex("sk-[A-Za-z0-9_\\-]{16,}"),
        Regex("AIza[0-9A-Za-z_\\-]{30,}"),
        Regex("gh[pousr]_[A-Za-z0-9]{30,}"),
        Regex("xox[baprs]-[A-Za-z0-9\\-]{10,}"),
        Regex("AKIA[0-9A-Z]{16}"),
        Regex("(?i)bearer\\s+[A-Za-z0-9._\\-]{20,}"),
        Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"),
        Regex("(?i)(password|passwd|pwd|secret|api[_-]?key|token|upi[_-]?pin|cvv)\\s*[:=]\\s*\\S{4,}"),
        Regex("(?i)\\b(otp|one[- ]time (pass)?code)\\b\\D{0,12}\\d{4,8}"),
        Regex("\\b(?:\\d[ -]?){13,19}\\b") // possible card number
    )

    fun containsSecret(text: String) = patterns.any { it.containsMatchIn(text) }

    fun redact(text: String): String =
        patterns.fold(text) { acc, p -> p.replace(acc, "[REDACTED]") }
}
