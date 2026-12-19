package com.shivam.ai

import com.shivam.ai.device.PhonePolicy
import com.shivam.ai.device.PhoneSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhonePolicyTest {
    private val own = "com.shivam.ai"
    private val allowed = setOf("com.whatsapp", "com.example.notes", "com.termux", "com.android.settings", "com.some.bankapp", "com.google.android.apps.messaging")

    private fun check(pkg: String?) = PhonePolicy.check(pkg, own, allowed, emptySet())

    @Test fun allowsAllowlistedApp() = assertNull(check("com.whatsapp"))
    @Test fun refusesAppNotOnAllowlist() = assertNotNull(check("com.random.app"))
    @Test fun refusesNullOrBlank() { assertNotNull(check(null)); assertNotNull(check("")) }
    @Test fun neverControlsItself() = assertNotNull(PhonePolicy.check(own, own, allowed + own, emptySet()))
    @Test fun hardBlocksEvenIfAllowlisted() {
        assertNotNull(check("com.termux"))
        assertNotNull(check("com.android.settings"))
        assertNotNull(check("com.google.android.apps.messaging"))
        assertNotNull(check("com.android.systemui"))
    }
    @Test fun keywordBlocksEvenIfAllowlisted() = assertNotNull(check("com.some.bankapp"))
    @Test fun protectedListBlocks() = assertNotNull(PhonePolicy.check("com.whatsapp", own, allowed, setOf("com.whatsapp")))
    @Test fun prefixIsNotSubstringOfOtherPackage() = assertNotNull(PhonePolicy.check("com.termuxfake", own, allowed, emptySet()))   // not allowlisted -> still refused

    @Test fun sessionExpiresAndCountsActions() {
        var t = 0L
        val s = PhoneSession { t }
        assertFalse(s.active())
        s.start(1, 2)
        assertTrue(s.active())
        assertNull(s.consume()); assertNull(s.consume())
        assertNotNull(s.consume())          // budget used up
        assertFalse(s.active())
        s.start(1, 5)
        t += 61_000
        assertNotNull(s.consume())          // time expired
        assertFalse(s.active())
    }

    @Test fun endClosesSession() {
        val s = PhoneSession { 0L }
        s.start(5, 10); s.end()
        assertFalse(s.active()); assertEquals(0, s.actionsLeft)
    }
}
