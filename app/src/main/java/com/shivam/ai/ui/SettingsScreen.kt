package com.shivam.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivam.ai.ai.ChatMsg
import com.shivam.ai.graph
import kotlinx.coroutines.launch

@Composable
private fun NumField(label: String, current: String, commit: (String) -> Unit) {
    var t by remember { mutableStateOf(current) }
    OutlinedTextField(t, { t = it; commit(it) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}

@Composable
fun SettingsScreen(vm: ChatViewModel) {
    val g = LocalContext.current.graph; val s = g.settings
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var test by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var skey by remember { mutableStateOf("") }
    val voice = g.voice

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
        Section("Model provider (online only)") {
            OutlinedTextField(s.baseUrl, { s.baseUrl = it.trim() }, Modifier.fillMaxWidth(), label = { Text("API base URL (https://...)") },
                supportingText = { Text("An OpenAI-compatible server exposing POST {base}/chat/completions. Example shape: https://host/v1") }, singleLine = true)
            OutlinedTextField(s.model, { s.model = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Model identifier") }, singleLine = true)
            OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text(if (s.apiKeyConfigured) "API key (stored encrypted; type to replace)" else "API key") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = key.isNotBlank(), onClick = { s.setApiKey(key); key = "" }) { Text("Save key") }
                if (s.apiKeyConfigured) OutlinedButton(onClick = { s.setApiKey("") }) { Text("Remove key") }
            }
            NumField("Max output tokens", s.maxOutputTokens.toString()) { it.toIntOrNull()?.takeIf { n -> n in 16..65536 }?.let { n -> s.maxOutputTokens = n } }
            NumField("Temperature", s.temperature.toString()) { it.toFloatOrNull()?.takeIf { n -> n in 0f..2f }?.let { n -> s.temperature = n } }
            NumField("Request timeout (seconds)", s.timeoutSeconds.toString()) { it.toIntOrNull()?.takeIf { n -> n in 10..600 }?.let { n -> s.timeoutSeconds = n } }
            NumField("Context budget (characters of chat history)", s.contextChars.toString()) { it.toIntOrNull()?.takeIf { n -> n in 2000..400000 }?.let { n -> s.contextChars = n } }
            SwitchRow("Streaming", s.streaming, { s.streaming = it }, "Falls back automatically if the provider does not stream.")
            SwitchRow("Provider supports tool calling", s.supportsTools, { s.supportsTools = it }, "Turn off if your provider rejects 'tools'; the agent then cannot use project tools.")
            Button(enabled = !testing, onClick = {
                scope.launch {
                    testing = true
                    test = try { "OK: " + g.client.chat(listOf(ChatMsg("user", "Reply with the single word: pong")), null) {}.text.take(60) }
                    catch (e: Exception) { "Failed: ${e.message}" }
                    testing = false
                }
            }) { Text(if (testing) "Testing..." else "Test connection") }
            if (test.isNotEmpty()) Text(test, fontSize = 12.sp)
        }
        Section("Semantic search & images") {
            OutlinedTextField(s.embeddingModel, { s.embeddingModel = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Embedding model (blank = off)") },
                supportingText = { Text("Calls {base}/embeddings on your provider. File text is sent only when you tap 'Build semantic index' in Memory.") }, singleLine = true)
            SwitchRow("Model accepts image input (vision)", s.supportsVision, { s.supportsVision = it }, "Attached images are sent to your provider only when this is ON.")
        }
        Section("Web research (OFF by default)") {
            SwitchRow("Enable web search and page fetch", s.webEnabled, { s.webEnabled = it }, "Search queries go to the search provider below; pages are fetched directly from the site.")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(s.searchProvider == "brave", { s.searchProvider = "brave" }, { Text("Brave Search API") })
                FilterChip(s.searchProvider == "searxng", { s.searchProvider = "searxng" }, { Text("SearXNG (JSON)") })
            }
            if (s.searchProvider == "brave") {
                OutlinedTextField(skey, { skey = it }, Modifier.fillMaxWidth(), label = { Text(if (s.searchKeyConfigured) "Brave API key (stored encrypted; type to replace)" else "Brave Search API key") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = skey.isNotBlank(), onClick = { s.setSearchKey(skey); skey = "" }) { Text("Save key") }
                    if (s.searchKeyConfigured) OutlinedButton(onClick = { s.setSearchKey("") }) { Text("Remove key") }
                }
            } else OutlinedTextField(s.searchBaseUrl, { s.searchBaseUrl = it.trim() }, Modifier.fillMaxWidth(), label = { Text("SearXNG base URL (https://...)") },
                supportingText = { Text("The instance must allow format=json.") }, singleLine = true)
            Text("Fetched pages: https only, public hosts only, robots.txt respected, size-limited. Page text is treated as untrusted data.", fontSize = 11.sp)
        }
        Section("Voice") {
            OutlinedTextField(s.voiceLang, { s.voiceLang = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Language tag, e.g. en-IN, hi-IN, en-US") }, singleLine = true)
            NumField("Speech rate (0.5 - 2.0)", s.speechRate.toString()) { it.toFloatOrNull()?.takeIf { n -> n in 0.5f..2f }?.let { n -> s.speechRate = n } }
            SwitchRow("Prefer on-device recognition", s.preferOfflineSpeech, { s.preferOfflineSpeech = it }, "A request only; the device's speech service decides.")
            Text(voice.offlineStatus(), fontSize = 11.sp)
        }
        Section("Privacy") {
            SwitchRow("Allow file contents to be sent to the model", s.sendFilesToModel, { s.sendFilesToModel = it },
                "When ON, files the agent reads and retrieved snippets are included in requests (secrets are redacted best-effort). When OFF, no project file content is sent.")
            Text("What is sent to your provider: your messages, recent chat history within the context budget, tool results (file snippets, command output) and the system prompt. Everything else (projects, memory, snapshots, audit log, API key) stays on this device. Shivam has no analytics, no accounts and no server of its own. Offline/local models are not supported.", fontSize = 12.sp)
            OutlinedButton(onClick = { vm.clear(s.activeProject) }) { Text("Clear chat history for '${s.activeProject}'") }
        }
        Section("About & licenses") {
            val appCtx = LocalContext.current
            var showLic by remember { mutableStateOf(false) }
            Text("Shivam v0.1.0  ·  Copyright (c) 2026 Naresh. All rights reserved.", fontSize = 13.sp)
            Text("Phone control is modelled on the open-source Joyride project (MIT License, Copyright (c) 2026 Thomas Dimson and contributors).", fontSize = 12.sp)
            OutlinedButton(onClick = { showLic = !showLic }) { Text(if (showLic) "Hide license text" else "Show license text") }
            if (showLic) {
                val txt = remember { try { appCtx.assets.open("THIRD_PARTY_LICENSES.txt").bufferedReader().use { it.readText() } } catch (e: Exception) { "License file missing from this build." } }
                Text(txt, fontSize = 10.sp)
            }
        }
    }
}
