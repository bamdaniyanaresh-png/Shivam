package com.shivam.ai.data

import java.io.File
import java.nio.file.Paths

/** Import-based file dependency map for Kotlin/Java, Python and JS/TS. Resolves only imports that point at project files. */
object DepMap {
    private val KT_IMPORT = Regex("^\\s*import\\s+(?:static\\s+)?([\\w.]+)", RegexOption.MULTILINE)
    private val PKG = Regex("^\\s*package\\s+([\\w.]+)", RegexOption.MULTILINE)
    private val PY_IMPORT = Regex("^\\s*(?:from\\s+([\\w.]+)\\s+import|import\\s+([\\w.]+))", RegexOption.MULTILINE)
    private val JS_IMPORT = Regex("(?:from\\s+|require\\()\\s*['\"](\\.{1,2}/[^'\"]+)['\"]")

    private fun norm(parent: String, rel: String): String? {
        val p = Paths.get(parent, rel).normalize().toString().replace('\\', '/')
        return if (p.startsWith("..")) null else p
    }

    fun build(root: File, files: List<String>): Map<String, Set<String>> {
        val set = files.toSet(); val fq = HashMap<String, String>()
        val texts = HashMap<String, String>()
        for (f in files) {
            val ext = f.substringAfterLast('.', "").lowercase()
            if (ext !in setOf("kt", "java", "py", "js", "ts", "mjs")) continue
            val file = File(root, f); if (!file.isFile || file.length() > 300_000) continue
            val t = file.readText(); texts[f] = t
            if (ext == "kt" || ext == "java") {
                val pkg = PKG.find(t)?.groupValues?.get(1)
                fq[(pkg?.let { "$it." } ?: "") + File(f).nameWithoutExtension] = f
            }
        }
        val out = LinkedHashMap<String, Set<String>>()
        for ((f, t) in texts) {
            val ext = f.substringAfterLast('.').lowercase(); val dir = f.substringBeforeLast('/', "")
            val deps = LinkedHashSet<String>()
            when (ext) {
                "kt", "java" -> KT_IMPORT.findAll(t).forEach { m ->
                    var name = m.groupValues[1]
                    repeat(3) { fq[name]?.let { d -> deps += d; return@repeat }; if (name.contains('.')) name = name.substringBeforeLast('.') }
                }
                "py" -> PY_IMPORT.findAll(t).forEach { m ->
                    val mod = (m.groupValues[1].ifEmpty { m.groupValues[2] }).replace('.', '/')
                    for (cand in listOf("$mod.py", "$mod/__init__.py")) {
                        listOfNotNull(norm("", cand), norm(dir, cand)).firstOrNull { it in set }?.let { deps += it }
                    }
                }
                else -> JS_IMPORT.findAll(t).forEach { m ->
                    for (suffix in listOf("", ".js", ".ts", ".mjs", ".json", "/index.js", "/index.ts")) {
                        val c = norm(dir, m.groupValues[1] + suffix); if (c != null && c in set) { deps += c; break }
                    }
                }
            }
            deps.remove(f)
            if (deps.isNotEmpty()) out[f] = deps
        }
        return out
    }

    fun render(map: Map<String, Set<String>>, only: String? = null, maxLines: Int = 200): String {
        if (map.isEmpty()) return "No resolvable imports between project files were found."
        val lines = map.entries.filter { only == null || it.key == only || only in it.value }
            .map { (k, v) -> "$k -> ${v.joinToString(", ")}" }
        return lines.take(maxLines).joinToString("\n").ifEmpty { "No dependencies found for $only" }
    }
}
