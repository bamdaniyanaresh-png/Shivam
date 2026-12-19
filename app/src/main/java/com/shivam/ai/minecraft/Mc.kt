package com.shivam.ai.minecraft

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.stream.JsonReader
import java.io.File
import java.io.OutputStream
import java.io.StringReader
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class PackKind { RESOURCE, BEHAVIOR }
data class Issue(val level: String, val file: String, val message: String) // level: ERROR | WARN | INFO

/**
 * Bedrock pack helpers. Version numbers are INPUTS, not assumptions: min_engine_version and script module
 * versions must come from the user (check Minecraft Creator docs for the installed game version).
 */
object Mc {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val UUID_RE = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val VALID_MODULE_TYPES = setOf("resources", "data", "script", "client_data", "interface", "world_template", "skin_pack")

    fun newUuid(): String = UUID.randomUUID().toString()
    fun parseVersion(s: String): List<Int>? =
        s.trim().split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 && it.all { n -> n >= 0 } }

    private fun arr(v: List<Int>) = JsonArray().also { a -> v.forEach { a.add(it) } }

    class Created(val dir: File, val headerUuid: String)

    /** Writes a new pack folder. Refuses to overwrite an existing folder. */
    fun createPack(
        parent: File, folderName: String, kind: PackKind, name: String, description: String,
        minEngine: List<Int>, scriptApiVersion: String? = null, dependsOnResourceUuid: String? = null
    ): Created {
        require(Regex("^[A-Za-z0-9._-]{1,64}$").matches(folderName)) { "Invalid folder name" }
        require(minEngine.size == 3) { "min_engine_version must be 3 numbers" }
        val dir = File(parent, folderName)
        require(!dir.exists()) { "Folder already exists: $folderName (existing projects are never overwritten)" }
        dir.mkdirs()
        val header = newUuid()
        val m = JsonObject()
        m.addProperty("format_version", 2)
        m.add("header", JsonObject().apply {
            addProperty("name", name); addProperty("description", description); addProperty("uuid", header)
            add("version", arr(listOf(1, 0, 0))); add("min_engine_version", arr(minEngine))
        })
        val modules = JsonArray()
        modules.add(JsonObject().apply {
            addProperty("type", if (kind == PackKind.RESOURCE) "resources" else "data")
            addProperty("uuid", newUuid()); add("version", arr(listOf(1, 0, 0)))
        })
        val deps = JsonArray()
        if (kind == PackKind.BEHAVIOR && scriptApiVersion != null) {
            modules.add(JsonObject().apply {
                addProperty("type", "script"); addProperty("language", "javascript"); addProperty("uuid", newUuid())
                add("version", arr(listOf(1, 0, 0))); addProperty("entry", "scripts/main.js")
            })
            deps.add(JsonObject().apply { addProperty("module_name", "@minecraft/server"); addProperty("version", scriptApiVersion) })
            File(dir, "scripts").mkdirs()
            File(dir, "scripts/main.js").writeText("import { world } from \"@minecraft/server\";\n\n// TODO: add your logic. Verify API names against the Minecraft Creator docs for your API version.\nconsole.warn(\"Shivam pack loaded\");\n")
        }
        if (dependsOnResourceUuid != null) deps.add(JsonObject().apply { addProperty("uuid", dependsOnResourceUuid); add("version", arr(listOf(1, 0, 0))) })
        m.add("modules", modules)
        if (deps.size() > 0) m.add("dependencies", deps)
        File(dir, "manifest.json").writeText(gson.toJson(m))
        listOf("texts", "textures").forEach { if (kind == PackKind.RESOURCE) File(dir, it).mkdirs() }
        if (kind == PackKind.BEHAVIOR) listOf("entities", "items", "blocks", "recipes", "loot_tables", "functions").forEach { File(dir, it).mkdirs() }
        return Created(dir, header)
    }

    /** Strict parse first; falls back to lenient parse and reports a warning (Bedrock tolerates comments in many files). */
    fun parseJson(text: String): Pair<JsonElement?, String?> {
        return try {
            val r = JsonReader(StringReader(text)); r.isLenient = false
            val e = gson.getAdapter(JsonElement::class.java).read(r)
            if (r.peek() != com.google.gson.stream.JsonToken.END_DOCUMENT) throw JsonParseException("trailing data")
            e to null
        } catch (strict: Exception) {
            try { val r = JsonReader(StringReader(text)); r.isLenient = true; gson.getAdapter(JsonElement::class.java).read(r) to "not strict JSON (comments/trailing commas?): ${strict.message?.take(80)}" }
            catch (e: Exception) { null to (e.message?.take(120) ?: "invalid JSON") }
        }
    }

    fun validatePack(dir: File, knownUuids: MutableSet<String> = mutableSetOf()): List<Issue> =
        try { validateInner(dir, knownUuids) } catch (e: Exception) { listOf(Issue("ERROR", "", "Unexpected manifest structure: ${e.javaClass.simpleName} ${e.message?.take(100)}")) }

    private fun validateInner(dir: File, knownUuids: MutableSet<String>): List<Issue> {
        val out = mutableListOf<Issue>()
        fun err(f: String, m: String) { out.add(Issue("ERROR", f, m)) }
        fun warn(f: String, m: String) { out.add(Issue("WARN", f, m)) }
        val mf = File(dir, "manifest.json")
        if (!mf.isFile) { err("manifest.json", "missing"); return out }
        val (root, perr) = parseJson(mf.readText())
        if (root == null || !root.isJsonObject) { err("manifest.json", "invalid JSON: $perr"); return out }
        if (perr != null) warn("manifest.json", perr)
        val o = root.asJsonObject
        if (!o.has("format_version")) err("manifest.json", "format_version missing")
        val header = o.getAsJsonObject("header")
        val ids = mutableListOf<String>()
        fun checkVersion(obj: JsonObject, key: String, where: String, required: Boolean) {
            val v = obj.get(key)
            if (v == null) { if (required) err("manifest.json", "$where.$key missing") else warn("manifest.json", "$where.$key missing"); return }
            val okArr = v.isJsonArray && v.asJsonArray.size() == 3 && v.asJsonArray.all { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            if (!okArr && !(v.isJsonPrimitive && v.asJsonPrimitive.isString)) err("manifest.json", "$where.$key must be [major,minor,patch]")
        }
        if (header == null) err("manifest.json", "header missing") else {
            for (k in listOf("name", "description")) if (header.get(k)?.isJsonPrimitive != true) err("manifest.json", "header.$k missing")
            val u = header.get("uuid")?.takeIf { it.isJsonPrimitive }?.asString
            if (u == null || !UUID_RE.matches(u)) err("manifest.json", "header.uuid missing or not a valid UUID") else ids += u.lowercase()
            checkVersion(header, "version", "header", true)
            checkVersion(header, "min_engine_version", "header", false)
        }
        val modules = o.getAsJsonArray("modules")
        if (modules == null || modules.size() == 0) err("manifest.json", "modules missing or empty")
        else modules.forEachIndexed { i, m ->
            val mo = m.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEachIndexed err("manifest.json", "modules[$i] is not an object")
            val type = mo.get("type")?.asString
            if (type == null || type !in VALID_MODULE_TYPES) err("manifest.json", "modules[$i].type invalid: $type")
            val u = mo.get("uuid")?.takeIf { it.isJsonPrimitive }?.asString
            if (u == null || !UUID_RE.matches(u)) err("manifest.json", "modules[$i].uuid invalid") else ids += u.lowercase()
            checkVersion(mo, "version", "modules[$i]", true)
            if (type == "script") {
                val entry = mo.get("entry")?.asString
                if (entry == null) err("manifest.json", "script module needs 'entry'")
                else if (entry.startsWith("/") || entry.split('/').any { it == ".." }) err("manifest.json", "unsafe script entry path")
                else if (!File(dir, entry).isFile) err("manifest.json", "script entry not found: $entry")
                val deps = o.getAsJsonArray("dependencies")
                if (deps == null || deps.none { d -> d.isJsonObject && d.asJsonObject.get("module_name")?.asString?.startsWith("@minecraft/") == true })
                    warn("manifest.json", "script module present but no @minecraft/* dependency declared")
                val declared = deps?.mapNotNull { d -> d.takeIf { x -> x.isJsonObject }?.asJsonObject?.get("module_name")?.asString }?.toSet() ?: emptySet()
                File(dir, "scripts").walkTopDown().filter { f -> f.isFile && f.extension in setOf("js", "mjs") }.take(300).forEach { f ->
                    Regex("from\\s+[\"'](@minecraft/[\\w-]+)[\"']").findAll(f.readText().take(200_000)).forEach { mt ->
                        if (mt.groupValues[1] !in declared) warn(f.relativeTo(dir).path, "imports ${mt.groupValues[1]} but it is not declared in manifest dependencies")
                    }
                }
            }
        }
        o.getAsJsonArray("dependencies")?.forEachIndexed { i, d ->
            val dobj = d.takeIf { it.isJsonObject }?.asJsonObject
            if (dobj == null) { err("manifest.json", "dependencies[$i] is not an object"); return@forEachIndexed }
            val hasU = dobj.has("uuid"); val hasM = dobj.has("module_name")
            if (hasU == hasM) err("manifest.json", "dependencies[$i] needs exactly one of uuid / module_name")
            if (hasU && !UUID_RE.matches(dobj.get("uuid").asString)) err("manifest.json", "dependencies[$i].uuid invalid")
            if (!dobj.has("version")) err("manifest.json", "dependencies[$i].version missing")
        }
        val dup = ids.groupBy { it }.filter { it.value.size > 1 }.keys
        dup.forEach { err("manifest.json", "duplicate UUID inside pack: $it") }
        ids.filter { !knownUuids.add(it) && it !in dup }.forEach { err("manifest.json", "UUID reused by another pack: $it") }
        if (!File(dir, "pack_icon.png").isFile) warn("pack_icon.png", "missing (pack shows a default icon)")
        dir.walkTopDown().filter { it.isFile && it.extension.lowercase() == "json" && it.name != "manifest.json" }.take(2000).forEach { f ->
            val rel = f.relativeTo(dir).path
            if (f.length() > 5_000_000) { warn(rel, "skipped (very large)"); return@forEach }
            val (e, pe) = parseJson(f.readText())
            if (e == null) err(rel, "invalid JSON: $pe") else if (pe != null) warn(rel, pe)
        }
        if (out.none { it.level == "ERROR" }) out.add(Issue("INFO", "", "Structural checks passed. This does NOT prove the pack loads in your Minecraft version."))
        return out
    }

    fun packKind(dir: File): PackKind? {
        val o = parseJson(File(dir, "manifest.json").takeIf { it.isFile }?.readText() ?: return null).first?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val types = o.getAsJsonArray("modules")?.mapNotNull { runCatching { it.asJsonObject.get("type").asString }.getOrNull() } ?: return null
        return when { "data" in types || "script" in types -> PackKind.BEHAVIOR; "resources" in types -> PackKind.RESOURCE; else -> null }
    }

    /** Reads header.min_engine_version as "1.21.0" (used to pre-fill template format versions). */
    fun readMinEngine(dir: File): String? = try {
        val o = parseJson(File(dir, "manifest.json").readText()).first!!.asJsonObject
        o.getAsJsonObject("header").getAsJsonArray("min_engine_version").joinToString(".") { it.asInt.toString() }
    } catch (e: Exception) { null }

    /** Cross-pack dependency check: uuid dependencies should point at packs in this project (or be installed separately). */
    fun checkDependencies(dirs: List<File>): List<Issue> = try {
        val out = mutableListOf<Issue>()
        val manifests = dirs.mapNotNull { d ->
            val f = File(d, "manifest.json")
            if (!f.isFile) null else parseJson(f.readText()).first?.takeIf { it.isJsonObject }?.asJsonObject?.let { d to it }
        }
        val headers = HashSet<String>()
        manifests.forEach { (_, o) -> o.getAsJsonObject("header")?.get("uuid")?.asString?.let { headers += it.lowercase() } }
        manifests.forEach { (d, o) ->
            o.getAsJsonArray("dependencies")?.forEach { dep ->
                val u = dep.takeIf { it.isJsonObject }?.asJsonObject?.get("uuid")?.asString?.lowercase()
                if (u != null && u !in headers) out += Issue("WARN", d.name + "/manifest.json", "depends on pack $u which is not in this project (it must be installed separately)")
            }
        }
        out
    } catch (e: Exception) { listOf(Issue("ERROR", "", "dependency check failed: ${e.message?.take(100)}")) }

    /** Writes a template file; never overwrites an existing file. */
    fun writeTemplate(packDir: File, t: Template): File {
        require(!t.relPath.startsWith("/") && t.relPath.split('/').none { it == ".." }) { "Unsafe template path" }
        val f = File(packDir, t.relPath)
        require(!f.exists()) { "${t.relPath} already exists (not overwritten)" }
        f.parentFile?.mkdirs(); f.writeText(t.content)
        return f
    }

    private fun zipDir(z: ZipOutputStream, dir: File, prefix: String) {
        dir.walkTopDown().filter { it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) }.forEach { f ->
            val rel = f.relativeTo(dir).path.replace(File.separatorChar, '/')
            z.putNextEntry(ZipEntry(prefix + rel)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
        }
    }

    /** .mcpack = zip with manifest.json at the archive root. Refuses to export a pack that fails validation. */
    fun exportMcpack(dir: File, out: OutputStream) {
        val errs = validatePack(dir).filter { it.level == "ERROR" }
        require(errs.isEmpty()) { "Validation errors: ${errs.joinToString { it.file + ": " + it.message }}" }
        ZipOutputStream(out.buffered()).use { zipDir(it, dir, "") }
    }

    /** .mcaddon = zip containing one folder per pack. */
    fun exportMcaddon(dirs: List<File>, out: OutputStream) {
        require(dirs.isNotEmpty()) { "No packs selected" }
        val seen = mutableSetOf<String>()
        dirs.forEach { d ->
            val errs = validatePack(d, seen).filter { it.level == "ERROR" }
            require(errs.isEmpty()) { "${d.name}: ${errs.joinToString { it.file + ": " + it.message }}" }
        }
        ZipOutputStream(out.buffered()).use { z -> dirs.forEach { zipDir(z, it, it.name + "/") } }
    }
}
