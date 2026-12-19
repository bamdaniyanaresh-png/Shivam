package com.shivam.ai.device

import android.content.Context
import android.content.Intent
import com.shivam.ai.data.Settings

/** Launches ONLY apps the user allowlisted, never protected (payment/banking) apps. Launch only; no control. */
class AppLauncher(private val ctx: Context, private val settings: Settings, private val audit: AuditLog) {
    private val pkgRe = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    fun isProtected(pkg: String): Boolean {
        val p = pkg.lowercase()
        return pkg in settings.protectedSet() || KEYWORDS.any { p.contains(it) }
    }

    fun launch(pkg: String): String {
        fun deny(why: String): Nothing { audit.log("launch_app", pkg, "DENIED: $why"); throw PolicyException(why) }
        if (!settings.deviceToolsEnabled) deny("Device tools are OFF")
        if (!pkgRe.matches(pkg)) deny("Invalid package id")
        if (isProtected(pkg)) deny("Protected (payment/banking) apps cannot be opened by the AI")
        if (pkg !in settings.appSet()) deny("App is not in the allowed-apps list")
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: deny("App is not installed or has no launcher activity")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        audit.log("launch_app", pkg, "launched")
        return "Launched $pkg (launch only; Shivam cannot control it)"
    }

    companion object {
        val KEYWORDS = listOf("upi", "bank", "paytm", "phonepe", "paisa", "bhim", "wallet", "payment", "gpay",
            "razorpay", "paypal", "mobikwik", "freecharge", "finance", "loan", "credit", "pay")
    }
}
