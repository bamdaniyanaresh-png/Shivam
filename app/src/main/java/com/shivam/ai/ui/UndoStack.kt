package com.shivam.ai.ui

/** Undo/redo history for the editor. Rapid typing within [groupMs] collapses into one step. */
class UndoStack(initial: String, private val limit: Int = 200, private val groupMs: Long = 800) {
    private val items = ArrayList<String>().apply { add(initial) }
    private var idx = 0
    private var lastAt = 0L

    fun record(t: String, now: Long = System.currentTimeMillis()) {
        if (t == items[idx]) return
        while (items.size > idx + 1) items.removeAt(items.size - 1)
        if (now - lastAt < groupMs && idx > 0) items[idx] = t
        else { items.add(t); idx++; if (items.size > limit) { items.removeAt(0); idx-- } }
        lastAt = now
    }
    fun canUndo() = idx > 0
    fun canRedo() = idx < items.size - 1
    fun undo(): String { if (idx > 0) idx--; lastAt = 0; return items[idx] }
    fun redo(): String { if (idx < items.size - 1) idx++; lastAt = 0; return items[idx] }
}
