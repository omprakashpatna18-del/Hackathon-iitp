package com.voiceos.app.data.security

object PiiSafeDisplay {
    private val emailPattern = Regex("""(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b""")
    private val mobilePattern = Regex("""(?<!\d)(?:\+?91[\s.-]?)?[6-9](?:[\s.-]?\d){9}(?!\d)""")
    private val otpPattern = Regex(
        """(?i)\b(otp|verification code)\s*(?:is|:|-)?\s*\d{4,8}\b""",
    )

    fun notificationSummary(raw: String): String {
        val boundedInput = raw.take(MAX_INPUT_LENGTH)
        val noEmail = emailPattern.replace(boundedInput, "[email redacted]")
        val noMobile = mobilePattern.replace(noEmail, "[phone redacted]")
        return otpPattern.replace(noMobile) { match -> "${match.groupValues[1]} [redacted]" }
            .take(MAX_SUMMARY_LENGTH)
    }

    private const val MAX_INPUT_LENGTH = 10_000
    private const val MAX_SUMMARY_LENGTH = 1_500
}
