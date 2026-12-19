package com.shivam.ai.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ImportReport(val imported: Int, val skipped: List<String>)

object Limits {
    const val MAX_FILES = 3000
    const val MAX_TOTAL_BYTES = 100L * 1024 * 1024
    const val MAX_FILE_BYTES = 20L * 1024 * 1024
    const val MAX_INDEX_BYTES = 1024 * 1024
    const val MAX_EDIT_BYTES = 200 * 1024
}

/** Per-project sandbox under app-private storage. Every path goes through [resolve]. */
class Workspace(private val ctx: Context, private val chunks: ChunkDao) {
    val root = File(ctx.filesDir, "workspaces").apply { mkdirs() }
    val snapshots = Snapshots(ctx)

    fun projects(): List<String> =
        root.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()

    fun validId(id: String) = ID_RE.matches(id)

    fun projectDir(id: String): File {
        require(validId(id)) { "Invalid project id (use letters, digits, - _ . up to 64 chars)" }
        return File(root, id)
    }

    fun create(id: String): File = projectDir(id).also { it.mkdirs() }

    /** Resolve a project-relative path; rejects absolute paths, traversal and symlink escapes. */
    fun resolve(id: String, rel: String): File {
        require(rel.isNotBlank() || rel == ".") { "Empty path" }
        require(!rel.startsWith("/") && !rel.contains('\\') && !rel.contains('\u0000')) { "Illegal path: $rel" }
        require(rel.split('/').none { it == ".." }) { "Illegal path: $rel" }
        val base = projectDir(id).canonicalFile
        val f = File(base, rel).canonicalFile
        require(f.path == base.path || f.path.startsWith(base.path + File.separator)) { "Path escapes workspace" }
        return f
    }

    fun relative(id: String, f: File): String =
        f.relativeTo(projectDir(id).canonicalFile).path.replace(File.separatorChar, '/')

    fun listFiles(id: String): List<String> {
        val base = projectDir(id)
        if (!base.exists()) return emptyList()
        return base.walkTopDown().filter { it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) }
            .map { it.relativeTo(base).path.replace(File.separatorChar, '/') }.sorted().toList()
    }

    fun isTextFile(f: File): Boolean {
        if (f.extension.lowercase() !in TEXT_EXT) return false
        if (f.length() > Limits.MAX_INDEX_BYTES) return false
        return f.inputStream().use { s ->
            val buf = ByteArray(4096); val n = s.read(buf)
            (0 until maxOf(n, 0)).none { buf[it] == 0.toByte() }
        }
    }

    suspend fun reindexFile(id: String, rel: String) {
        chunks.deleteFile(id, rel) // old index entries are replaced, never left stale
        val f = resolve(id, rel)
        if (!f.isFile || !isTextFile(f)) return
        val now = System.currentTimeMillis()
        chunks.insertAll(chunk(f.readText()).mapIndexed { i, t -> ChunkEntity(projectId = id, path = rel, ordinal = i, text = t, indexedAt = now) })
    }

    suspend fun reindexAll(id: String): Int {
        chunks.deleteProject(id)
        var n = 0
        for (rel in listFiles(id)) { reindexFile(id, rel); n++ }
        return n
    }

    suspend fun deleteProject(id: String) {
        projectDir(id).deleteRecursively(); chunks.deleteProject(id)
    }

    private class Budget { var files = 0; var bytes = 0L; val skipped = mutableListOf<String>() }

    private fun copyLimited(input: InputStream, dest: File, b: Budget, snap: Snapshots.Snap, rel: String, id: String): Boolean {
        if (b.files >= Limits.MAX_FILES) { b.skipped += "$rel (file-count limit)"; return false }
        val tmp = File.createTempFile("imp", ".tmp", ctx.cacheDir)
        var size = 0L
        try {
            tmp.outputStream().use { out ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    size += n
                    if (size > Limits.MAX_FILE_BYTES || b.bytes + size > Limits.MAX_TOTAL_BYTES) {
                        b.skipped += "$rel (size limit)"; return false
                    }
                    out.write(buf, 0, n)
                }
            }
            dest.parentFile?.mkdirs()
            snap.backup(rel, if (dest.exists()) dest else null)
            tmp.copyTo(dest, overwrite = true)
            b.files++; b.bytes += size
            return true
        } finally { tmp.delete() }
    }

    suspend fun importFolder(id: String, tree: Uri, subdir: String = ""): ImportReport {
        val rootDoc = DocumentFile.fromTreeUri(ctx, tree) ?: return ImportReport(0, listOf("Cannot open folder"))
        create(id)
        val b = Budget(); val snap = snapshots.begin(id)
        fun walk(dir: DocumentFile, prefix: String) {
            for (d in dir.listFiles()) {
                val name = d.name ?: continue
                if (name == ".." || name.contains('/')) { b.skipped += "$prefix$name (unsafe name)"; continue }
                val rel = prefix + name
                if (d.isDirectory) walk(d, "$rel/")
                else if (d.isFile) {
                    val dest = try { resolve(id, rel) } catch (e: Exception) { b.skipped += "$rel (unsafe path)"; continue }
                    val ins = ctx.contentResolver.openInputStream(d.uri) ?: run { b.skipped += "$rel (unreadable)"; null } ?: continue
                    ins.use { copyLimited(it, dest, b, snap, rel, id) }
                }
            }
        }
        walk(rootDoc, if (subdir.isEmpty()) "" else "$subdir/")
        snap.finish()
        reindexAll(id)
        return ImportReport(b.files, b.skipped)
    }

    suspend fun importZip(id: String, zip: Uri, subdir: String = ""): ImportReport {
        create(id)
        val b = Budget(); val snap = snapshots.begin(id)
        val ins = ctx.contentResolver.openInputStream(zip) ?: return ImportReport(0, listOf("Cannot open archive"))
        ZipInputStream(ins.buffered()).use { z ->
            var e: ZipEntry? = z.nextEntry
            while (e != null) {
                val name = e.name
                val bad = name.startsWith("/") || name.contains('\\') || name.contains('\u0000') ||
                    name.split('/').any { it == ".." } || Regex("^[A-Za-z]:").containsMatchIn(name)
                if (bad) b.skipped += "$name (dangerous path rejected)"
                else if (!e.isDirectory) {
                    try { val rel = if (subdir.isEmpty()) name else "$subdir/$name"; copyLimited(z, resolve(id, rel), b, snap, rel, id) }
                    catch (ex: Exception) { b.skipped += "$name (${ex.message})" }
                }
                z.closeEntry(); e = z.nextEntry
            }
        }
        snap.finish()
        reindexAll(id)
        return ImportReport(b.files, b.skipped)
    }

    suspend fun importFiles(id: String, uris: List<Uri>, subdir: String = ""): ImportReport {
        create(id)
        val b = Budget(); val snap = snapshots.begin(id)
        for (u in uris) {
            val name = DocumentFile.fromSingleUri(ctx, u)?.name ?: continue
            if (name.contains('/') || name == ".." || name.contains('\u0000')) { b.skipped += "$name (unsafe name)"; continue }
            val rel = if (subdir.isEmpty()) name else "$subdir/$name"
            try {
                val ins = ctx.contentResolver.openInputStream(u) ?: continue
                ins.use { copyLimited(it, resolve(id, rel), b, snap, rel, id) }
            } catch (e: Exception) { b.skipped += "$name (${e.message})" }
        }
        snap.finish()
        reindexAll(id)
        return ImportReport(b.files, b.skipped)
    }

    fun exportZip(id: String, out: OutputStream) {
        val base = projectDir(id)
        ZipOutputStream(out.buffered()).use { z ->
            for (rel in listFiles(id)) {
                z.putNextEntry(ZipEntry(rel)); File(base, rel).inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
        }
    }

    companion object {
        const val MAX_NOTE = "3000 files, 100 MB total, 20 MB per file"
        val ID_RE = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
        val TEXT_EXT = setOf(
            "kt", "kts", "java", "py", "js", "ts", "json", "jsonc", "xml", "yml", "yaml", "md", "txt",
            "glsl", "vsh", "fsh", "material", "lang", "mcfunction", "gradle", "properties", "toml", "cfg",
            "ini", "html", "css", "csv", "sh", "c", "cpp", "h", "mcmeta", "bat"
        )

        fun chunk(text: String, target: Int = 1500): List<String> {
            val out = mutableListOf<String>(); val sb = StringBuilder()
            for (line in text.lines()) {
                if (sb.length + line.length > target && sb.isNotEmpty()) { out += sb.toString(); sb.clear() }
                sb.append(line).append('\n')
            }
            if (sb.isNotEmpty()) out += sb.toString()
            return out
        }
    }
}

/** Recoverable snapshots taken before any multi-file or single-file write. */
class Snapshots(ctx: Context) {
    private val root = File(ctx.filesDir, "snapshots").apply { mkdirs() }

    class Snap(val dir: File) {
        private val created = mutableListOf<String>()
        private val saved = mutableSetOf<String>()
        fun backup(rel: String, existing: File?) {
            if (!saved.add(rel)) return
            if (existing == null) created += rel
            else File(dir, "files/$rel").also { it.parentFile?.mkdirs() }.let { existing.copyTo(it, overwrite = true) }
        }
        fun finish() { File(dir, "created.txt").writeText(created.joinToString("\n")) }
    }

    fun begin(project: String): Snap {
        val d = File(root, "$project/${System.currentTimeMillis()}").apply { mkdirs() }
        return Snap(d)
    }

    fun list(project: String): List<String> =
        File(root, project).listFiles()?.filter { it.isDirectory }?.map { it.name }?.sortedDescending()?.take(30) ?: emptyList()

    class SnapChange(val rel: String, val before: String?, val after: String?)

    /** What differs between a snapshot (state BEFORE a change) and the files as they are now. */
    fun changes(project: String, ts: String, ws: Workspace): List<SnapChange> {
        require(ts.all { it.isDigit() })
        val dir = File(root, "$project/$ts"); val filesDir = File(dir, "files")
        fun read(f: File): String? =
            if (!f.isFile) null else if (f.extension.lowercase() in Workspace.TEXT_EXT && f.length() < 300_000) f.readText() else "(binary or large file)"
        val out = mutableListOf<SnapChange>()
        filesDir.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(filesDir).path.replace(File.separatorChar, '/')
            val now = read(ws.resolve(project, rel))
            val before = read(f)
            if (before != now) out += SnapChange(rel, before, now)
        }
        File(dir, "created.txt").takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }?.forEach { rel ->
            read(ws.resolve(project, rel))?.let { out += SnapChange(rel, null, it) }
        }
        return out
    }

    /** Restores files; first snapshots the current state so a restore can itself be undone. */
    fun restore(project: String, ts: String, ws: Workspace): Int {
        require(ts.all { it.isDigit() })
        val dir = File(root, "$project/$ts")
        val filesDir = File(dir, "files")
        val created = File(dir, "created.txt").takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: emptyList()
        val pre = begin(project)
        var n = 0
        filesDir.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(filesDir).path.replace(File.separatorChar, '/')
            val dest = ws.resolve(project, rel)
            pre.backup(rel, if (dest.exists()) dest else null)
            dest.parentFile?.mkdirs(); f.copyTo(dest, overwrite = true); n++
        }
        for (rel in created) {
            val dest = ws.resolve(project, rel)
            if (dest.exists()) { pre.backup(rel, dest); dest.delete(); n++ }
        }
        pre.finish()
        return n
    }
}
