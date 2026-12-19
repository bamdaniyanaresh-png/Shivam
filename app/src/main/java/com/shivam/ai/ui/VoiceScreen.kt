package com.shivam.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.shivam.ai.graph

@Composable
fun VoiceScreen(vm: ChatViewModel) {
    val ctx = LocalContext.current; val g = ctx.graph; val voice = g.voice
    var speakReplies by remember { mutableStateOf(true) }
    var awaitReply by remember { mutableStateOf(false) }
    var permitted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var denied by remember { mutableStateOf(false) }

    val onHeard: (String) -> Unit = { text -> awaitReply = true; vm.send(text) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        permitted = ok; denied = !ok
        if (ok) voice.start(onHeard)
    }

    LaunchedEffect(vm.busy) {
        if (!vm.busy && awaitReply) {
            awaitReply = false
            val last = vm.messages.lastOrNull()
            if (speakReplies && last != null && last.role == "assistant" && last.error == null) voice.speak(last.text)
        }
    }
    DisposableEffect(Unit) { onDispose { voice.cancel(); voice.stopSpeaking() } }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(if (voice.listening) Color(0xFFFF4444) else Color(0xFF555555)))
            Text(if (voice.listening) "MICROPHONE ACTIVE" else "Microphone off", fontSize = 13.sp)
        }
        Text(voice.status, fontSize = 13.sp)
        if (voice.partial.isNotEmpty()) Text("\"${voice.partial}\"", fontSize = 15.sp, color = MaterialTheme.colorScheme.secondary)
        Text(voice.offlineStatus(), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        if (!voice.sttAvailable()) Text("No speech recognition service found on this device. Text chat still works.", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        if (denied) Text("Microphone permission denied. Text chat still works; you can allow it in Android Settings > Apps > Shivam.", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = !vm.busy && voice.sttAvailable(), onClick = {
                when {
                    voice.listening -> voice.stop()
                    !permitted -> ask.launch(Manifest.permission.RECORD_AUDIO)
                    else -> voice.start(onHeard)
                }
            }) {
                Icon(if (voice.listening) Icons.Default.Stop else Icons.Default.Mic, null)
                Text(if (voice.listening) "  Done" else "  Tap to talk")
            }
            if (voice.listening) OutlinedButton(onClick = { voice.cancel() }) { Text("Cancel") }
            if (voice.speaking) OutlinedButton(onClick = { voice.stopSpeaking() }) { Text("Stop speaking") }
            if (vm.busy) OutlinedButton(onClick = { vm.stop() }) { Text("Stop AI") }
        }
        SwitchRow("Speak replies aloud", speakReplies, { speakReplies = it; if (!it) voice.stopSpeaking() },
            "Code blocks are skipped. Language/rate: Settings > Voice.")
        Divider()
        vm.messages.takeLast(4).forEach { m ->
            SelectionContainer { Text((if (m.role == "user") "You: " else "Shivam: ") + m.text.take(500) + (m.error?.let { "\n[Error: $it]" } ?: ""), fontSize = 13.sp) }
        }
    }
}
