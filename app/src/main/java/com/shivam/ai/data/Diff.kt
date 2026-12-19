package com.shivam.ai.data

/** Small line diff (LCS) for the approval screen. Falls back to a size summary for very large files. */
object Diff {
    fun unified(old: String, new: String, maxLines: Int = 1500): String {
        val a = if (old.isEmpty()) emptyList() else old.lines()
        val b = new.lines()
        if (a.size > maxLines || b.size > maxLines) return "(diff too large to display: ${a.size} -> ${b.size} lines)"
        val dp = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.size - 1 downTo 0) for (j in b.size - 1 downTo 0)
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        val sb = StringBuilder(); var i = 0; var j = 0
        while (i < a.size && j < b.size) {
            when {
                a[i] == b[j] -> { i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> sb.append("- ").append(a[i++]).append('\n')
                else -> sb.append("+ ").append(b[j++]).append('\n')
            }
        }
        while (i < a.size) sb.append("- ").append(a[i++]).append('\n')
        while (j < b.size) sb.append("+ ").append(b[j++]).append('\n')
        return sb.toString().ifBlank { "(no changes)" }
    }
}
