package com.shivam.ai

import com.shivam.ai.security.SecretScanner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretScannerTest {
    @Test fun detectsCommonSecrets() {
        assertTrue(SecretScanner.containsSecret("key = sk-abcdefghijklmnopqrstuvwxyz123456"))
        assertTrue(SecretScanner.containsSecret("password: hunter22"))
        assertTrue(SecretScanner.containsSecret("Your OTP is 482913"))
        assertTrue(SecretScanner.containsSecret("card 4111 1111 1111 1111"))
    }
    @Test fun leavesNormalTextAlone() {
        assertFalse(SecretScanner.containsSecret("fun main() { println(\"hello\") }"))
    }
    @Test fun redactsInsteadOfLeaking() {
        val r = SecretScanner.redact("use sk-abcdefghijklmnopqrstuvwxyz123456 now")
        assertFalse(r.contains("sk-abcdef")); assertTrue(r.contains("[REDACTED]"))
    }
}
