package com.shivam.ai.device

import android.content.Context
import com.shivam.ai.security.SecretScanner
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local-only audit trail of device actions. Secrets are redacted before writing. */
class AuditLog(ctx: Context) {
    private val file = File(ctx.filesDir, "audit.log")
    val recent = MutableStateFlow(load())

    private fun load(): List<String> =
        if (file.exists()) file.readLines().takeLast(50).reversed() else emptyList()

    @Synchronized
    fun log(action: String, detail: String, outcome: String) {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val line = SecretScanner.redact("$ts | $action | ${detail.take(300).replace('\n', ' ')} | $outcome")
        file.appendText(line + "\n")
        recent.value = (listOf(line) + recent.value).take(50)
    }

    fun clear() { file.delete(); recent.value = emptyList() }
}
