package com.shivam.ai.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivam.ai.data.Workspace
import com.shivam.ai.graph
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(vm: ChatViewModel) {
    val ctx = LocalContext.current
    val g = ctx.graph
    val s = g.settings
    val scope = rememberCoroutineScope()
    val project = s.activeProject
    LaunchedEffect(project) { vm.load(project) }
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.text?.length) {
        if (vm.messages.isNotEmpty()) listState.scrollToItem(vm.messages.lastIndex)
    }
    var saveCode by remember { mutableStateOf<String?>(null) }

    val attach = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) vm.attach(uris) }
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        // Status row: provider mode, connection indicator, Termux indicator
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val dot = when (g.client.connection) { true -> Color(0xFF4CAF50); false -> Color(0xFFFF6B6B); null -> Color(0xFF888888) }
            Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
            Text(if (s.model.isBlank()) "No model set" else "ONLINE | ${s.model}", fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
            val tx = s.deviceToolsEnabled && s.termuxEnabled
            AssistChip(onClick = {}, label = { Text(if (tx) "Termux ON" else "Termux OFF", fontSize = 11.sp) })
            Text(project, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary, maxLines = 1)
        }
        LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (vm.messages.isEmpty()) item {
                Text("Shivam is online-only: your prompts and any file snippets the agent reads are sent to the model provider you configure in Settings. Chats, memory and files are stored only on this device.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), modifier = Modifier.padding(8.dp))
            }
            items(vm.messages) { m -> Bubble(m) { code -> saveCode = code } }
        }
        if (vm.notice.isNotEmpty()) Text(vm.notice, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        if (vm.attachments.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            vm.attachments.toList().forEach { a -> AssistChip(onClick = { vm.attachments.remove(a) }, label = { Text(a.substringAfterLast('/').ifEmpty { a }, fontSize = 11.sp, maxLines = 1) }, trailingIcon = { Icon(Icons.Default.Close, "Remove", Modifier.size(14.dp)) }) }
        }
        val last = vm.messages.lastOrNull()
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!vm.busy && last?.error != null) TextButton(onClick = { vm.regenerate() }) { Icon(Icons.Default.Refresh, null); Text(" Retry") }
            if (!vm.busy && last?.role == "assistant" && last.error == null) TextButton(onClick = { vm.regenerate() }) { Icon(Icons.Default.Refresh, null); Text(" Regenerate") }
            if (!vm.busy && last != null) TextButton(onClick = { vm.takeLastUserForEdit()?.let { input = it } }) { Icon(Icons.Default.Edit, null); Text(" Edit last") }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
            IconButton(onClick = { vm.notice = ""; attach.launch(arrayOf("*/*")) }) { Icon(Icons.Default.AttachFile, "Attach files, images or ZIP") }
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Ask Shivam...") }, maxLines = 6)
            Spacer(Modifier.width(6.dp))
            if (vm.busy) FilledIconButton(onClick = { vm.stop() }) { Icon(Icons.Default.Stop, "Stop") }
            else FilledIconButton(onClick = { vm.send(input); input = "" }, enabled = input.isNotBlank()) { Icon(Icons.Default.Send, "Send") }
        }
    }

    saveCode?.let { code ->
        var path by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saveCode = null },
            title = { Text("Save code into project '$project'") },
            text = { OutlinedTextField(path, { path = it }, label = { Text("Relative path, e.g. src/Main.kt") }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val msg = try {
                            require(path.substringAfterLast('.', "").lowercase() in Workspace.TEXT_EXT) { "Unsupported file type" }
                            val f = g.workspace.resolve(project, path)
                            val snap = g.workspace.snapshots.begin(project); snap.backup(path, if (f.exists()) f else null); snap.finish()
                            f.parentFile?.mkdirs(); f.writeText(code); g.workspace.reindexFile(project, path)
                            "Saved $path"
                        } catch (e: Exception) { "Not saved: ${e.message}" }
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                        saveCode = null
                    }
                }, enabled = path.isNotBlank()) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { saveCode = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Bubble(m: UiMsg, onSave: (String) -> Unit) {
    val mine = m.role == "user"
    val bg = if (mine) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        Column(Modifier.clip(RoundedCornerShape(12.dp)).background(bg).padding(10.dp).fillMaxWidth(if (mine) 0.9f else 1f)) {
            if (!mine && m.origin.isNotEmpty()) Text(m.origin, fontSize = 10.sp, color = MaterialTheme.colorScheme.secondary)
            m.events.forEach { Text(it, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), maxLines = 2) }
            RichText(m.text, onSave)
            if (m.sources.isNotEmpty()) Text("Sources: " + m.sources.joinToString(", "), fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
            m.error?.let { Text("Error: $it", color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun RichText(text: String, onSave: (String) -> Unit) {
    val clip = LocalClipboardManager.current
    val parts = text.split("```")
    parts.forEachIndexed { i, part ->
        if (i % 2 == 0) { if (part.isNotBlank()) SelectionContainer { Text(part.trim()) } }
        else {
            val code = part.substringAfter('\n', part).trimEnd()
            val lang = part.substringBefore('\n', "").trim()
            Surface(color = Color(0xFF0A0D12), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(8.dp)) {
                    SelectionContainer { Text(Highlighter.highlight(code, lang), fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
                    Row {
                        TextButton(onClick = { clip.setText(AnnotatedString(code)) }) { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Text(" Copy") }
                        TextButton(onClick = { onSave(code) }) { Icon(Icons.Default.Save, null, Modifier.size(16.dp)); Text(" Save to project") }
                    }
                }
            }
        }
    }
}
