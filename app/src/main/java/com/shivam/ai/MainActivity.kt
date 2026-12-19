package com.shivam.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shivam.ai.ui.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ShivamTheme { Root() } }
    }
}

private val TABS = listOf("Chat" to Icons.Default.Chat, "Voice" to Icons.Default.Mic, "Research" to Icons.Default.Search,
    "Files" to Icons.Default.Folder, "Memory" to Icons.Default.Memory, "Minecraft" to Icons.Default.Extension,
    "Device" to Icons.Default.Build, "Settings" to Icons.Default.Settings)

@Composable
fun Root() {
    val g = LocalContext.current.graph
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val vm: ChatViewModel = viewModel()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp, containerColor = MaterialTheme.colorScheme.surface) {
                TABS.forEachIndexed { i, (label, icon) ->
                    Tab(selected = tab == i, onClick = { tab = i }, icon = { Icon(icon, label) }, text = { Text(label, fontSize = 10.sp, maxLines = 1) })
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> ChatScreen(vm)
                1 -> VoiceScreen(vm)
                2 -> ResearchScreen(vm) { tab = 0 }
                3 -> WorkspaceScreen()
                4 -> MemoryScreen()
                5 -> MinecraftScreen()
                6 -> DeviceScreen()
                else -> SettingsScreen(vm)
            }
        }
    }
    ApprovalDialog(g)
}

@Composable
fun ApprovalDialog(g: Graph) {
    val req by g.approvals.pending.collectAsState()
    val r = req ?: return
    AlertDialog(
        onDismissRequest = { g.approvals.answer(false) },
        title = { Text(r.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 380.dp)) {
                SelectionContainer { Text(r.detail, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
            }
        },
        confirmButton = { Button(onClick = { g.approvals.answer(true) }) { Text("Approve") } },
        dismissButton = { OutlinedButton(onClick = { g.approvals.answer(false) }) { Text("Deny") } }
    )
}
