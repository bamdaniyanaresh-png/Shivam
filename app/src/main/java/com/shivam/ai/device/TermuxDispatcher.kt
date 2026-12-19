package com.shivam.ai.device

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.shivam.ai.agent.Approvals
import com.shivam.ai.data.Settings
import com.shivam.ai.security.SecretScanner
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The ONLY code path that talks to Termux. Every call re-checks the master switches, applies
 * [CommandPolicy], and requires explicit user approval showing the exact command.
 * Note: turning the switch OFF disables THIS app's dispatcher; Android's own permission grant for
 * com.termux.permission.RUN_COMMAND is controlled in system settings.
 */
class TermuxDispatcher(
    private val ctx: Context,
    private val settings: Settings,
    private val audit: AuditLog,
    private val approvals: Approvals
) {
    private val inFlight = mutableMapOf<CancellableContinuation<String>, () -> Unit>()

    private fun enabled() = settings.deviceToolsEnabled && settings.termuxEnabled

    fun installed(): Boolean = try { ctx.packageManager.getPackageInfo("com.termux", 0); true } catch (e: Exception) { false }
    fun permissionGranted() =
        ContextCompat.checkSelfPermission(ctx, "com.termux.permission.RUN_COMMAND") == PackageManager.PERMISSION_GRANTED

    /** Called when a switch is turned OFF or the user presses Stop: stop waiting for running commands. */
    @Synchronized
    fun cancelAll(reason: String = "Stopped by user") {
        approvals.answer(false)
        val items = inFlight.toMap()
        inFlight.clear()
        items.forEach { (c, cleanup) -> cleanup(); if (c.isActive) c.resumeWithException(PolicyException(reason)) }
        audit.log("termux", "cancelAll", reason)
    }

    suspend fun run(exe: String, args: List<String>, workdir: String): String {
        if (!enabled()) { audit.log("termux", "$exe ${args.joinToString(" ")}", "BLOCKED: switch OFF"); throw PolicyException("Termux / Device tools are OFF") }
        if (!installed()) throw PolicyException("Termux is not installed")
        if (!permissionGranted()) throw PolicyException("Android permission 'Run commands in Termux environment' is not granted to Shivam")
        val r = try {
            CommandPolicy.check(exe, args, workdir, settings.commandSet(), settings.rootList(), settings.allowProjectCode, settings.allowInstall, settings.allowDelete)
        } catch (e: PolicyException) { audit.log("termux", "$exe ${args.joinToString(" ")}", "REJECTED: ${e.message}"); throw e }

        val ok = approvals.ask("Run command in Termux (${r.kind})", r.display())
        if (!ok) { audit.log("termux", r.display(), "DENIED by user"); throw PolicyException("User denied the command") }
        if (!enabled()) { audit.log("termux", r.display(), "BLOCKED: switch turned OFF"); throw PolicyException("Termux / Device tools were switched OFF") }

        return try {
            val out = withTimeout(60_000) { dispatch(r) }
            audit.log("termux", r.display(), "completed")
            out
        } catch (e: Exception) {
            audit.log("termux", r.display(), "failed: ${e.message}"); throw e
        }
    }

    private suspend fun dispatch(r: CommandPolicy.Resolved): String = suspendCancellableCoroutine { cont ->
        val action = "com.shivam.ai.TERMUX_RESULT." + UUID.randomUUID()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                runCatching { ctx.unregisterReceiver(this) }
                synchronized(this@TermuxDispatcher) { inFlight.remove(cont) }
                val b = i.getBundleExtra("result")
                val text = if (b == null) "No result bundle returned by Termux" else {
                    val err = b.getInt("err", -1)
                    val msg = b.getString("errmsg").orEmpty()
                    "exit_code=${if (b.containsKey("exitCode")) b.getInt("exitCode") else "n/a"}" +
                        (if (err > 0 || msg.isNotEmpty()) "\ntermux_error=$err $msg" else "") +
                        "\nstdout:\n${b.getString("stdout").orEmpty().take(8000)}\nstderr:\n${b.getString("stderr").orEmpty().take(4000)}"
                }
                if (cont.isActive) cont.resume(SecretScanner.redact(text))
            }
        }
        ContextCompat.registerReceiver(ctx, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        synchronized(this) { inFlight[cont] = { runCatching { ctx.unregisterReceiver(receiver) } } }
        cont.invokeOnCancellation { runCatching { ctx.unregisterReceiver(receiver) }; synchronized(this) { inFlight.remove(cont) } }

        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(action).setPackage(ctx.packageName), PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        val intent = Intent().setClassName("com.termux", "com.termux.app.RunCommandService")
            .setAction("com.termux.RUN_COMMAND")
            .putExtra("com.termux.RUN_COMMAND_PATH", r.path)
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", r.args.toTypedArray())
            .putExtra("com.termux.RUN_COMMAND_WORKDIR", r.workdir)
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            .putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pi)
        try {
            ctx.startService(intent)
        } catch (e: Exception) {
            runCatching { ctx.unregisterReceiver(receiver) }
            if (cont.isActive) cont.resumeWithException(PolicyException("Could not reach Termux (${e.javaClass.simpleName}). Is allow-external-apps=true set?"))
        }
    }
}
