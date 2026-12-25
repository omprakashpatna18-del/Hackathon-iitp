package com.voiceos.app.data.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PiiSafeDisplayTest {
    @Test
    fun notificationSummaryRedactsContactAndOtpPatterns() {
        val safe = PiiSafeDisplay.notificationSummary(
            "Email alice@example.com, OTP: 123456, call +91 9876543210",
        )

        assertTrue(safe.contains("[email redacted]"))
        assertTrue(safe.contains("OTP [redacted]"))
        assertTrue(safe.contains("[phone redacted]"))
        assertFalse(safe.contains("alice@example.com"))
        assertFalse(safe.contains("123456"))
        assertFalse(safe.contains("9876543210"))
    }
}
