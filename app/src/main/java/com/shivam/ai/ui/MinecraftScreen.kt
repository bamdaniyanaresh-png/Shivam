package com.shivam.ai.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivam.ai.graph
import com.shivam.ai.minecraft.Issue
import androidx.compose.foundation.horizontalScroll
import com.shivam.ai.minecraft.Mc
import com.shivam.ai.minecraft.McTemplates
import com.shivam.ai.minecraft.TemplateType
import com.shivam.ai.minecraft.PackKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun MinecraftScreen() {
    val ctx = LocalContext.current; val g = ctx.graph; val ws = g.workspace
    val scope = rememberCoroutineScope()
    val project = g.settings.activeProject
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableIntStateOf(2) } // 0 RP, 1 BP, 2 add-on
    var engine by remember { mutableStateOf("") }
    var scriptVer by remember { mutableStateOf("") }
    var report by remember { mutableStateOf("") }
    var packs by remember { mutableStateOf(listOf<String>()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var exportKind by remember { mutableStateOf("mcpack") }
    var tType by remember { mutableStateOf(TemplateType.ENTITY) }
    var tNs by remember { mutableStateOf("") }
    var tName by remember { mutableStateOf("") }
    var tFmt by remember { mutableStateOf("") }

    fun refresh() {
        val d = ws.projectDir(project)
        packs = d.listFiles()?.filter { it.isDirectory && File(it, "manifest.json").isFile }?.map { it.name }?.sorted() ?: emptyList()
        if (selected !in packs) selected = packs.firstOrNull()
    }
    LaunchedEffect(project) { refresh() }
    fun fmt(l: List<Issue>) = l.joinToString("\n") { "[${it.level}] ${it.file.ifEmpty { "-" }}: ${it.message}" }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) scope.launch {
            report = try {
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        if (exportKind == "mcpack") Mc.exportMcpack(ws.resolve(project, selected!!), out)
                        else Mc.exportMcaddon(packs.map { ws.resolve(project, it) }, out)
                    }
                }
                "Exported .$exportKind. Open the file with Minecraft to import it."
            } catch (e: Exception) { "Export blocked: ${e.message}" }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
        Section("New pack (in project '$project')") {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name (letters, digits, . _ -)") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Resource", "Behavior", "Add-on (both)").forEachIndexed { i, l -> FilterChip(kind == i, { kind = i }, { Text(l, fontSize = 12.sp) }) }
            }
            OutlinedTextField(engine, { engine = it }, Modifier.fillMaxWidth(), label = { Text("min_engine_version, e.g. 1.21.0") },
                supportingText = { Text("Required. Use your installed Minecraft version; Shivam does not guess it.") }, singleLine = true)
            if (kind != 0) OutlinedTextField(scriptVer, { scriptVer = it }, Modifier.fillMaxWidth(), label = { Text("@minecraft/server version (optional)") },
                supportingText = { Text("Leave empty for no scripting. Check the Creator docs for a version matching your game.") }, singleLine = true)
            Button(onClick = {
                scope.launch {
                    report = try {
                        val ev = Mc.parseVersion(engine) ?: error("min_engine_version must look like 1.21.0")
                        val sv = scriptVer.trim().ifBlank { null }
                        if (sv != null) require(Regex("^[0-9]+\\.[0-9]+\\.[0-9]+(-[a-z0-9.]+)?$").matches(sv)) { "Script API version looks invalid" }
                        val n = name.trim(); val base = ws.create(project)
                        val made = mutableListOf<String>()
                        var rpUuid: String? = null
                        if (kind != 1) { val c = Mc.createPack(base, n + "_RP", PackKind.RESOURCE, n, "$n resource pack", ev); rpUuid = c.headerUuid; made += c.dir.name }
                        if (kind != 0) { val c = Mc.createPack(base, n + "_BP", PackKind.BEHAVIOR, n, "$n behavior pack", ev, sv, if (kind == 2) rpUuid else null); made += c.dir.name }
                        ws.reindexAll(project); refresh()
                        "Created: ${made.joinToString()}\nAdd pack_icon.png (256x256 recommended) before distribution."
                    } catch (e: Exception) { "Not created: ${e.message}" }
                }
            }, enabled = name.isNotBlank() && engine.isNotBlank()) { Text("Create") }
        }
        Section("Packs in this project") {
            if (packs.isEmpty()) Text("No pack folders with manifest.json found at the top level of this project.", fontSize = 12.sp)
            packs.forEach { p -> Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(selected == p, { selected = p }); Text(p) } }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(enabled = selected != null, onClick = {
                    scope.launch { report = fmt(withContext(Dispatchers.IO) { Mc.validatePack(ws.resolve(project, selected!!)) }) }
                }) { Text("Validate") }
                Button(enabled = packs.isNotEmpty(), onClick = {
                    scope.launch {
                        val seen = mutableSetOf<String>()
                        report = withContext(Dispatchers.IO) {
                            packs.joinToString("\n\n") { "== $it ==\n" + fmt(Mc.validatePack(ws.resolve(project, it), seen)) } +
                                "\n\n== Dependencies ==\n" + fmt(Mc.checkDependencies(packs.map { ws.resolve(project, it) })).ifBlank { "All uuid dependencies resolve inside this project." }
                        }
                    }
                }) { Text("Validate all") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(enabled = selected != null, onClick = { exportKind = "mcpack"; exporter.launch("${selected}.mcpack") }) { Text("Export .mcpack") }
                OutlinedButton(enabled = packs.size > 1, onClick = { exportKind = "mcaddon"; exporter.launch("$project.mcaddon") }) { Text("Export .mcaddon") }
            }
            Text("Export refuses packs that fail validation. Passing validation checks structure only; it does not prove the pack loads in your Minecraft version.", fontSize = 11.sp)
        }
        Section("Add template to the selected behavior pack") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TemplateType.values().forEach { t -> FilterChip(tType == t, { tType = t }, { Text(t.label, fontSize = 12.sp) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(tNs, { tNs = it }, Modifier.weight(1f), label = { Text("namespace") }, singleLine = true)
                OutlinedTextField(tName, { tName = it }, Modifier.weight(1f), label = { Text("name") }, singleLine = true)
            }
            if (tType.usesFormat) OutlinedTextField(tFmt, { tFmt = it }, Modifier.fillMaxWidth(), label = { Text("format_version (blank = pack's min_engine_version)") },
                supportingText = { Text("Schemas change between versions; verify in the Creator docs.") }, singleLine = true)
            Button(enabled = selected != null && tNs.isNotBlank() && tName.isNotBlank(), onClick = {
                scope.launch {
                    report = try {
                        val dir = ws.resolve(project, selected!!)
                        require(Mc.packKind(dir) == PackKind.BEHAVIOR) { "Select a behavior pack (these templates are behavior-pack files)" }
                        val fmt = tFmt.trim().ifBlank { Mc.readMinEngine(dir) ?: "" }
                        val t = McTemplates.generate(tType, tNs.trim(), tName.trim(), fmt)
                        Mc.writeTemplate(dir, t); ws.reindexFile(project, "$selected/${t.relPath}")
                        "Created $selected/${t.relPath}\n${t.note}"
                    } catch (e: Exception) { "Not created: ${e.message}" }
                }
            }) { Text("Create file") }
        }
        if (report.isNotEmpty()) Section("Report") { SelectionContainer { Text(report, fontFamily = FontFamily.Monospace, fontSize = 12.sp) } }
        Section("Notes") {
            Text("Import: open the exported .mcpack/.mcaddon with Minecraft Bedrock (e.g. from your file manager).\n" +
                "Shaders: Java/OptiFine GLSL shaders do not work in Bedrock. Whether any custom rendering works depends on your game version and platform; check the official Minecraft Creator documentation before relying on it.\n" +
                "Use the Chat tab to ask for entities, items, blocks, recipes or scripts; every file the AI proposes is shown as a diff for your approval.", fontSize = 12.sp)
        }
    }
}
