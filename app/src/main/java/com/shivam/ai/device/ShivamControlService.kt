package com.shivam.ai.device

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Accessibility service that lets Shivam's agent read the screen as text and perform taps / typing / scrolling.
 * It does nothing by itself: every call comes from [PhoneControl], which enforces switches, session approval,
 * the app allowlist and the hard blocks BEFORE reaching this class.
 *
 * Gesture, text-entry and keyguard handling follow the approach of the open-source Joyride project
 * (MIT, Copyright (c) 2026 Thomas Dimson and contributors). See THIRD_PARTY_LICENSES.md.
 */
class ShivamControlService : AccessibilityService() {
    companion object {
        @Volatile
        var instance: ShivamControlService? = null
            private set
    }

    @Volatile private var last: List<AccessibilityNodeInfo> = emptyList()
    private var pill: TextView? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* read on demand only */ }
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean {
        hideStopPill(); last = emptyList(); instance = null
        return super.onUnbind(intent)
    }

    // ---------- state ----------
    fun foregroundPackage(): String? = rootInActiveWindow?.packageName?.toString()

    fun locked(): Boolean {
        val km = getSystemService(KeyguardManager::class.java)
        val pm = getSystemService(PowerManager::class.java)
        return (km?.isKeyguardLocked ?: true) || !(pm?.isInteractive ?: false)
    }

    private fun isSensitive(n: AccessibilityNodeInfo): Boolean {
        if (n.isPassword) return true
        val t = n.inputType
        val cls = t and InputType.TYPE_MASK_CLASS
        val v = t and InputType.TYPE_MASK_VARIATION
        return (cls == InputType.TYPE_CLASS_TEXT && (v == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
                (cls == InputType.TYPE_CLASS_NUMBER && v == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
    }

    // ---------- reading ----------
    /** Text outline of the visible screen. Elements get [index] numbers valid until the next dump. Password fields are hidden. */
    fun dump(maxNodes: Int = 120): String? {
        val root = rootInActiveWindow ?: return null
        val kept = ArrayList<AccessibilityNodeInfo>()
        val sb = StringBuilder()
        val dm = resources.displayMetrics
        sb.append("screen ${dm.widthPixels}x${dm.heightPixels}\n")
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (kept.size >= maxNodes || depth > 40) return
            if (n.isVisibleToUser) {
                val r = Rect(); n.getBoundsInScreen(r)
                val sensitive = isSensitive(n)
                val label = if (sensitive) "[hidden field]" else
                    listOfNotNull(n.text?.toString(), n.contentDescription?.toString(), n.hintText?.toString())
                        .firstOrNull { it.isNotBlank() }.orEmpty()
                val interesting = label.isNotBlank() || n.isClickable || n.isEditable || n.isScrollable || n.isCheckable
                if (interesting && r.width() > 0 && r.height() > 0) {
                    val flags = buildList {
                        if (n.isClickable) add("click"); if (n.isEditable) add("edit"); if (n.isScrollable) add("scroll")
                        if (n.isCheckable) add(if (n.isChecked) "checked" else "unchecked")
                    }.joinToString(",")
                    val cls = n.className?.toString()?.substringAfterLast('.').orEmpty()
                    val clean = label.replace('\n', ' ').replace('"', '\'').take(80)
                    sb.append("[${kept.size}] $cls \"$clean\" ${if (flags.isEmpty()) "" else "($flags) "}@${r.centerX()},${r.centerY()}\n")
                    kept += n
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        last = kept
        if (kept.size >= maxNodes) sb.append("(truncated at $maxNodes elements; scroll or narrow down)\n")
        return sb.toString()
    }

    /** A node from the last dump, refreshed; null if the screen changed and it no longer exists. */
    fun node(index: Int): AccessibilityNodeInfo? = last.getOrNull(index)?.takeIf { it.refresh() }

    fun center(index: Int): Pair<Int, Int>? {
        val n = node(index) ?: return null
        val r = Rect(); n.getBoundsInScreen(r)
        return r.centerX() to r.centerY()
    }

    // ---------- acting ----------
    fun clickNode(index: Int): Boolean {
        var c: AccessibilityNodeInfo? = node(index) ?: return false
        var hops = 0
        while (c != null && !c.isClickable && hops < 6) { c = c.parent; hops++ }
        return c != null && c.isClickable && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    suspend fun tapAt(x: Int, y: Int, longPress: Boolean = false): Boolean {
        val dm = resources.displayMetrics
        if (x !in 0 until dm.widthPixels || y !in 0 until dm.heightPixels) return false
        val p = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return gesture(p, if (longPress) 600L else 50L)
    }

    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long = 300L): Boolean {
        val p = Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }
        return gesture(p, ms)
    }

    private suspend fun gesture(path: Path, durationMs: Long): Boolean = suspendCancellableCoroutine { cont ->
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs)).build()
        val cb = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { if (cont.isActive) cont.resume(true) }
            override fun onCancelled(gestureDescription: GestureDescription?) { if (cont.isActive) cont.resume(false) }
        }
        val ok = try { dispatchGesture(g, cb, main) } catch (e: RuntimeException) { false }
        if (!ok && cont.isActive) cont.resume(false)
    }

    /** Returns null on success, otherwise an error message. Never writes into password fields. */
    fun setText(index: Int?, text: String, replace: Boolean): String? {
        val n = (if (index != null) node(index) else rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT))
            ?: return "No input field found. Tap a text field first, then call screen_read and phone_type again."
        if (!n.isEditable) return "That element is not an editable text field"
        if (isSensitive(n)) return "Refused: password / sensitive field. Ask the user to type it themselves."
        val existing = if (n.isShowingHintText) "" else n.text?.toString().orEmpty()
        val value = if (replace) text else existing + text
        if (!n.isFocused) n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        return if (n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) null else "The app rejected the text input"
    }

    suspend fun scroll(index: Int?, dir: String): Boolean {
        val target = if (index != null) node(index) else last.firstOrNull { it.isScrollable && it.refresh() }
        val act = when (dir) {
            "down" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
            "up" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
            "left" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
            "right" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
            else -> return false
        }
        if (target != null && target.performAction(act.id)) return true
        val dm = resources.displayMetrics; val w = dm.widthPixels; val h = dm.heightPixels
        return when (dir) {   // finger moves opposite to the content direction
            "down" -> swipe(w / 2, h * 7 / 10, w / 2, h * 3 / 10)
            "up" -> swipe(w / 2, h * 3 / 10, w / 2, h * 7 / 10)
            "right" -> swipe(w * 7 / 10, h / 2, w * 3 / 10, h / 2)
            else -> swipe(w * 3 / 10, h / 2, w * 7 / 10, h / 2)
        }
    }

    fun press(key: String): Boolean = when (key) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        else -> false
    }

    // ---------- visible STOP control ----------
    fun showStopPill(onStop: () -> Unit) {
        main.post {
            hideStopPillNow()
            val tv = TextView(this).apply {
                text = "● Shivam is controlling this phone · tap to STOP"
                setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0xE6C62828.toInt())
                textSize = 12f; setPadding(32, 14, 32, 14)
                setOnClickListener { onStop() }
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = 24 }
            try { getSystemService(WindowManager::class.java).addView(tv, lp); pill = tv } catch (e: RuntimeException) {}
        }
    }

    fun hideStopPill() { main.post { hideStopPillNow() } }

    private fun hideStopPillNow() {
        pill?.let { try { getSystemService(WindowManager::class.java).removeView(it) } catch (e: RuntimeException) {} }
        pill = null
    }
}
