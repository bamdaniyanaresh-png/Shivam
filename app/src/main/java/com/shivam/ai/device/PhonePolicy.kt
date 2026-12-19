package com.shivam.ai.device

/**
 * Pure (Android-free) safety rules for AI phone control, so they can be unit-tested.
 *
 * The approach (accessibility-based control with blocked sensitive windows and fields) is modelled on the open-source
 * Joyride project (MIT, Copyright (c) 2026 Thomas Dimson and contributors). See THIRD_PARTY_LICENSES.md.
 * Shivam is stricter: it additionally requires an explicit per-app allowlist.
 */
object PhonePolicy {
    /** Packages (prefix match) the AI may never read or touch, even if the user allow-lists them by mistake. */
    val HARD_BLOCK_PREFIXES = listOf(
        "com.termux",                                   // would bypass CommandPolicy
        "com.android.settings", "com.samsung.android.settings",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.android.systemui",                         // notification shade can show OTPs
        "com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging", // SMS / OTP
        "com.google.android.gms"                        // Google account / password manager dialogs
    )

    /** Keywords in a package id that are always refused (same idea as AppLauncher's keyword block, plus credentials). */
    val KEYWORDS = listOf(
        "upi", "bank", "wallet", "pay", "finance", "credit", "loan", "invest", "trading", "crypto",
        "otp", "authenticator", "password", "passwd", "keepass", "bitwarden", "lastpass", "1password", "vault"
    )

    /** Returns null when the AI may operate [pkg], otherwise a human-readable reason. */
    fun check(pkg: String?, ownPackage: String, allowed: Set<String>, protectedApps: Set<String>): String? {
        if (pkg.isNullOrBlank()) return "No active app window (screen locked, off, or showing a secure screen)"
        if (pkg == ownPackage) return "Shivam's own screen (including approval dialogs) can never be controlled by the AI"
        if (HARD_BLOCK_PREFIXES.any { pkg == it || pkg.startsWith("$it.") }) return "'$pkg' is permanently blocked for AI control"
        val lower = pkg.lowercase()
        if (pkg in protectedApps || KEYWORDS.any { lower.contains(it) }) return "'$pkg' is a protected app (payments, banking or credentials)"
        if (pkg !in allowed) return "'$pkg' is not in the Allowed apps list (Device tab). Ask the user to add it if they want that."
        return null
    }
}

/** Time- and action-limited approval window. Expires on its own; every action consumes budget. */
class PhoneSession(private val now: () -> Long = { System.currentTimeMillis() }) {
    private var deadline = 0L
    private var left = 0

    val actionsLeft: Int get() = left
    fun active(): Boolean = left > 0 && now() < deadline

    fun start(minutes: Int, actions: Int) {
        deadline = now() + minutes.coerceIn(1, 30) * 60_000L
        left = actions.coerceIn(1, 200)
    }

    fun end() { deadline = 0L; left = 0 }

    /** Uses one action. Returns null if allowed, else the reason it was refused. */
    fun consume(): String? {
        if (now() >= deadline) { end(); return "Phone-control session expired. Ask the user to start a new one." }
        if (left <= 0) { end(); return "Phone-control action budget used up. Ask the user to start a new session." }
        left--
        return null
    }
}
