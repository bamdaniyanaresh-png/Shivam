package com.shivam.ai.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import com.shivam.ai.security.SecretStore
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

class Pref<T : Any>(private val prefs: SharedPreferences, private val key: String, private val def: T) :
    ReadWriteProperty<Any?, T> {
    private val state = mutableStateOf(read())

    @Suppress("UNCHECKED_CAST")
    private fun read(): T = when (def) {
        is Boolean -> prefs.getBoolean(key, def) as T
        is Int -> prefs.getInt(key, def) as T
        is Float -> prefs.getFloat(key, def) as T
        is String -> (prefs.getString(key, def) ?: def) as T
        else -> error("unsupported pref type")
    }

    override fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        state.value = value
        val e = prefs.edit()
        when (value) {
            is Boolean -> e.putBoolean(key, value)
            is Int -> e.putInt(key, value)
            is Float -> e.putFloat(key, value)
            is String -> e.putString(key, value)
            else -> error("unsupported pref type")
        }
        e.apply()
    }
}

/** All user settings. Defaults are the most restrictive option. The API key lives in the Keystore-backed store. */
class Settings(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("shivam_settings", Context.MODE_PRIVATE)
    private val secrets = SecretStore(ctx)

    // --- Model provider (OpenAI-compatible /chat/completions, HTTPS only) ---
    var baseUrl by Pref(prefs, "baseUrl", "")
    var model by Pref(prefs, "model", "")
    var maxOutputTokens by Pref(prefs, "maxTokens", 2048)
    var temperature by Pref(prefs, "temperature", 0.2f)
    var timeoutSeconds by Pref(prefs, "timeout", 60)
    var streaming by Pref(prefs, "streaming", true)
    var supportsTools by Pref(prefs, "supportsTools", true)
    var contextChars by Pref(prefs, "contextChars", 24000)
    var embeddingModel by Pref(prefs, "embModel", "")          // blank = semantic search off
    var supportsVision by Pref(prefs, "vision", false)         // image input to the model

    // --- Web research (OFF by default; sends queries to the search provider you configure) ---
    var webEnabled by Pref(prefs, "webOn", false)
    var searchProvider by Pref(prefs, "searchProv", "brave")   // brave | searxng
    var searchBaseUrl by Pref(prefs, "searchBase", "")

    // --- Voice ---
    var voiceLang by Pref(prefs, "voiceLang", java.util.Locale.getDefault().toLanguageTag())
    var speechRate by Pref(prefs, "speechRate", 1.0f)
    var preferOfflineSpeech by Pref(prefs, "offSpeech", false)

    // --- Privacy ---
    /** If false, no file contents or retrieved snippets are ever placed in a request. */
    var sendFilesToModel by Pref(prefs, "sendFiles", true)
    var activeProject by Pref(prefs, "activeProject", "default")
    private var disabledMemoryProjects by Pref(prefs, "memOff", "")

    // --- Device tools (all OFF by default) ---
    var deviceToolsEnabled by Pref(prefs, "deviceTools", false)
    var termuxEnabled by Pref(prefs, "termux", false)
    var allowProjectCode by Pref(prefs, "projectCode", false)
    var allowInstall by Pref(prefs, "allowInstall", false)     // pkg/pip install
    var allowDelete by Pref(prefs, "allowDelete", false)       // rm
    var termuxRoots by Pref(prefs, "termuxRoots", "/data/data/com.termux/files/home/projects")
    var allowedCommands by Pref(prefs, "allowedCmds", "ls\ncat\nhead\ntail\nwc\ngrep\ngit\npwd\necho\nfind\ndiff\nwhich\npkg")
    // Phone control (accessibility). OFF by default; also requires the master device-tools switch.
    var phoneControlEnabled by Pref(prefs, "phoneControl", false)
    var phoneSessionMinutes by Pref(prefs, "phoneMinutes", 5)
    var phoneMaxActions by Pref(prefs, "phoneActions", 40)
    var allowedApps by Pref(prefs, "allowedApps", "")
    var protectedApps by Pref(prefs, "protectedApps", DEFAULT_PROTECTED.joinToString("\n"))

    var apiKeyConfigured by Pref(prefs, "hasKey", false)
        private set

    fun apiKey(): String? = secrets.get("apiKey")
    fun setApiKey(k: String) {
        if (k.isBlank()) { secrets.remove("apiKey"); apiKeyConfigured = false }
        else { secrets.put("apiKey", k.trim()); apiKeyConfigured = true }
    }

    var searchKeyConfigured by Pref(prefs, "hasSearchKey", false)
        private set
    fun searchKey(): String? = secrets.get("searchKey")
    fun setSearchKey(k: String) {
        if (k.isBlank()) { secrets.remove("searchKey"); searchKeyConfigured = false }
        else { secrets.put("searchKey", k.trim()); searchKeyConfigured = true }
    }

    fun isMemoryEnabled(project: String) = project !in lines(disabledMemoryProjects)
    fun setMemoryEnabled(project: String, on: Boolean) {
        val set = lines(disabledMemoryProjects).toMutableSet()
        if (on) set.remove(project) else set.add(project)
        disabledMemoryProjects = set.joinToString("\n")
    }

    fun commandSet() = lines(allowedCommands).toSet()
    fun appSet() = lines(allowedApps).toSet()
    fun protectedSet() = lines(protectedApps).toSet()
    fun rootList() = lines(termuxRoots)

    companion object {
        fun lines(s: String): List<String> = s.lines().map { it.trim() }.filter { it.isNotEmpty() }

        /** Defaults only; the user can edit the list. Keyword blocking in AppLauncher is always on. */
        val DEFAULT_PROTECTED = listOf(
            "com.google.android.apps.nbu.paisa.user", "com.phonepe.app", "net.one97.paytm",
            "in.org.npci.upiapp", "com.dreamplug.androidapp", "com.freecharge.android",
            "com.mobikwik_new", "com.sbi.upi", "com.csam.icici.bank.imobile", "com.snapwork.hdfc",
            "com.axis.mobile", "com.upi.axispay"
        )
    }
}
