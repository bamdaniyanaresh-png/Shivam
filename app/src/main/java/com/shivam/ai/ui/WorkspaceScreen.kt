package com.shivam.ai.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Undo
import com.shivam.ai.data.DepMap
import com.shivam.ai.data.Diff
import com.shivam.ai.data.ImportReport
import com.shivam.ai.data.Retriever
import com.shivam.ai.data.Workspace
import com.shivam.ai.graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
fun WorkspaceScreen() {
    val ctx = LocalContext.current
    val g = ctx.graph; val s = g.settings; val ws = g.workspace
    val scope = rememberCoroutineScope()
    val project = s.activeProject
    var projects by remember { mutableStateOf(ws.projects()) }
    var files by remember { mutableStateOf(listOf<String>()) }
    var snaps by remember { mutableStateOf(listOf<String>()) }
    var status by remember { mutableStateOf("") }
    var openFile by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(listOf<String>()) }
    var newName by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var diffTs by remember { mutableStateOf<String?>(null) }

    fun refresh() { projects = ws.projects(); files = ws.listFiles(project); snaps = ws.snapshots.list(project) }
    LaunchedEffect(project) { refresh() }
    fun report(r: ImportReport) = "Imported ${r.imported} file(s)." + if (r.skipped.isNotEmpty()) " Skipped ${r.skipped.size}: " + r.skipped.take(5).joinToString("; ") else ""

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) scope.launch { status = "Importing folder..."; status = report(withContext(Dispatchers.IO) { ws.importFolder(project, uri) }); refresh() }
    }
    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch { status = "Extracting archive..."; status = report(withContext(Dispatchers.IO) { ws.importZip(project, uri) }); refresh() }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) scope.launch { status = report(withContext(Dispatchers.IO) { ws.importFiles(project, uris) }); refresh() }
    }
    val exportZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) scope.launch {
            status = try {
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)?.use { ws.exportZip(project, it) } }
                "Exported project as ZIP"
            } catch (e: Exception) { "Export failed: ${e.message}" }
        }
    }

    val editing = openFile
    if (editing != null) {
        FileEditor(project, editing, onClose = { openFile = null; refresh() })
        return
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        item {
            Section("Project") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        OutlinedButton(onClick = { menu = true }) { Text(project) }
                        DropdownMenu(menu, { menu = false }) {
                            projects.forEach { p -> DropdownMenuItem(text = { Text(p) }, onClick = { s.activeProject = p; menu = false }) }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(newName, { newName = it }, Modifier.weight(1f), label = { Text("New project id") }, singleLine = true)
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        try { ws.create(newName.trim()); s.activeProject = newName.trim(); newName = ""; refresh() }
                        catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
                    }, enabled = newName.isNotBlank()) { Text("Create") }
                }
                SwitchRow("Project memory & indexing", s.isMemoryEnabled(project), { s.setMemoryEnabled(project, it) },
                    "When off, nothing from this project is retrieved or saved to memory.")
            }
        }
        item {
            Section("Import / export  (limits: ${Workspace.MAX_NOTE})") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { pickFolder.launch(null) }) { Text("Folder") }
                    Button(onClick = { pickZip.launch(arrayOf("*/*")) }) { Text("ZIP") }
                    Button(onClick = { pickFiles.launch(arrayOf("*/*")) }) { Text("Files") }
                    OutlinedButton(onClick = { scope.launch { status = "Reindexed ${withContext(Dispatchers.IO) { ws.reindexAll(project) }} file(s)" } }) { Text("Reindex") }
                    OutlinedButton(onClick = { exportZip.launch("$project.zip") }) { Text("Export ZIP") }
                    OutlinedButton(onClick = { scope.launch { status = withContext(Dispatchers.IO) { DepMap.render(DepMap.build(ws.projectDir(project), ws.listFiles(project))) } } }) { Text("Dependency map") }
                }
                if (status.isNotEmpty()) Text(status, fontSize = 12.sp)
                Text("Imported files are stored in app-private storage. Imported code is never executed automatically.", fontSize = 11.sp)
            }
        }
        item {
            Section("Search (lexical)") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, label = { Text("Keywords") })
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        scope.launch {
                            val hits = Retriever.rank(query, g.db.chunks().all(project), 10)
                            results = hits.map { it.path + ": " + it.text.trim().lineSequence().first().take(80) }.ifEmpty { listOf("No matches") }
                        }
                    }) { Text("Go") }
                }
                results.forEach { Text(it, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
            }
        }
        item { Text("Files (${files.size})", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.primary) }
        items(files.take(500)) { f ->
            Text(f, Modifier.fillMaxWidth().clickable { openFile = f }.padding(vertical = 6.dp), fontSize = 13.sp, fontFamily = FontFamily.Monospace)
        }
        item {
            Section("Snapshots (rollback)") {
                if (snaps.isEmpty()) Text("None yet. A snapshot is taken before every import, save and approved edit.", fontSize = 12.sp)
                snaps.forEach { ts ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(DateFormat.getDateTimeInstance().format(Date(ts.toLongOrNull() ?: 0L)), Modifier.weight(1f), fontSize = 12.sp)
                        TextButton(onClick = { diffTs = ts }) { Text("Diff") }
                        TextButton(onClick = {
                            scope.launch {
                                val n = withContext(Dispatchers.IO) { ws.snapshots.restore(project, ts, ws) }
                                ws.reindexAll(project); status = "Restored $n file(s) from snapshot"; refresh()
                            }
                        }) { Text("Restore") }
                    }
                }
            }
        }
    }

    diffTs?.let { ts ->
        val changes = remember(ts) { try { ws.snapshots.changes(project, ts, ws) } catch (e: Exception) { emptyList() } }
        AlertDialog(
            onDismissRequest = { diffTs = null },
            title = { Text("Snapshot vs current") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 420.dp)) {
                    if (changes.isEmpty()) Text("No differences: the files match this snapshot.", fontSize = 12.sp)
                    changes.forEach { c ->
                        Text(c.rel, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        Text(Diff.unified(c.before ?: "", c.after ?: ""), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                    Text("'-' = in snapshot only, '+' = in current files only.", fontSize = 10.sp)
                }
            },
            confirmButton = { TextButton(onClick = { diffTs = null }) { Text("Close") } }
        )
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete project '$project'?") },
        text = { Text("Files and index for this project are removed from this device. Export a ZIP first if you need a copy.") },
        confirmButton = { Button(onClick = { scope.launch { ws.deleteProject(project); s.activeProject = "default"; confirmDelete = false; refresh() } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
    )
}

@Composable
private fun FileEditor(project: String, rel: String, onClose: () -> Unit) {
    val ctx = LocalContext.current; val g = ctx.graph; val scope = rememberCoroutineScope()
    val f = remember(rel) { g.workspace.resolve(project, rel) }
    val editable = remember(rel) { g.workspace.isTextFile(f) }
    val initial = remember(rel) { if (editable) f.readText() else "" }
    val stack = remember(rel) { UndoStack(initial) }
    var text by remember(rel) { mutableStateOf(initial) }
    var saved by remember(rel) { mutableStateOf(initial) }
    var tick by remember(rel) { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE") val subscribe = tick   // re-evaluate undo/redo enabled state after each edit
    val ext = rel.substringAfterLast('.', "")
    Column(Modifier.fillMaxSize().padding(10.dp)) {
        Text(rel, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
        if (!editable) Text("Binary, very large or unsupported file type: preview/edit disabled (${f.length()} bytes).", color = MaterialTheme.colorScheme.error)
        else OutlinedTextField(text, { text = it; stack.record(it); tick++ }, Modifier.weight(1f).fillMaxWidth(),
            visualTransformation = HighlightTransformation(ext),
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            IconButton(enabled = editable && stack.canUndo(), onClick = { text = stack.undo(); tick++ }) { Icon(Icons.Default.Undo, "Undo") }
            IconButton(enabled = editable && stack.canRedo(), onClick = { text = stack.redo(); tick++ }) { Icon(Icons.Default.Redo, "Redo") }
            Button(enabled = editable && text != saved, onClick = {
                scope.launch {
                    val snap = g.workspace.snapshots.begin(project); snap.backup(rel, f); snap.finish()
                    f.writeText(text); saved = text; g.workspace.reindexFile(project, rel)
                    Toast.makeText(ctx, "Saved (snapshot taken)", Toast.LENGTH_SHORT).show()
                }
            }) { Text("Save") }
            OutlinedButton(enabled = editable && text != saved, onClick = { text = saved; stack.record(saved); tick++ }) { Text("Revert") }
            OutlinedButton(onClick = onClose) { Text("Close") }
        }
    }
}
