package com.shivam.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivam.ai.device.CommandPolicy
import com.shivam.ai.graph
import kotlinx.coroutines.launch

@Composable
fun DeviceScreen() {
    val ctx = LocalContext.current; val g = ctx.graph; val s = g.settings
    val scope = rememberCoroutineScope()
    val audit by g.audit.recent.collectAsState()
    var installed by remember { mutableStateOf(g.termux.installed()) }
    var granted by remember { mutableStateOf(g.termux.permissionGranted()) }
    var testResult by remember { mutableStateOf("") }
    var svcUp by remember { mutableStateOf(g.phone.serviceConnected()) }
    val effective = s.deviceToolsEnabled && s.termuxEnabled

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
        Section("TERMUX / DEVICE TOOLS: ${if (effective) "ON" else "OFF"}") {
            SwitchRow("Device tools (master)", s.deviceToolsEnabled, {
                s.deviceToolsEnabled = it
                if (!it) g.termux.cancelAll("Device tools switched OFF")
            }, "OFF blocks every AI-initiated command and app launch from this app.")
            SwitchRow("Termux", s.termuxEnabled, {
                s.termuxEnabled = it
                if (!it) g.termux.cancelAll("Termux switched OFF")
            }, "Requires the master switch. Each command still needs your approval.")
            SwitchRow("Allow running project code (python3, node, gradle)", s.allowProjectCode, { s.allowProjectCode = it },
                "Separate permission. Imported code is never run automatically.")
            SwitchRow("Allow installing packages (pkg install / pip install)", s.allowInstall, { s.allowInstall = it }, "Separate permission. Package names are validated; each install still needs approval.")
            SwitchRow("Allow deleting files (rm)", s.allowDelete, { s.allowDelete = it }, "Separate permission. Only inside allowed folders; never the folder itself.")
            Button(onClick = { g.termux.cancelAll("Stopped by user") }) { Text("Stop current task") }
            Text("Note: this switch disables Shivam's dispatcher. It does not revoke Android permissions already granted; manage those in Android Settings > Apps > Shivam.", fontSize = 11.sp)
        }
        Section("PHONE CONTROL (accessibility): ${if (s.deviceToolsEnabled && s.phoneControlEnabled) "ON" else "OFF"}") {
            SwitchRow("Phone control", s.phoneControlEnabled, {
                s.phoneControlEnabled = it
                if (!it) g.phone.endSession("Phone control switched OFF")
            }, "Requires the master switch. The AI can read and operate ONLY apps in 'Allowed apps'. Every session needs your approval and is limited to ${s.phoneSessionMinutes} min / ${s.phoneMaxActions} actions.")
            Text("Accessibility service: ${if (svcUp) "running" else "not running"}", fontSize = 13.sp)
            TextButton(onClick = { svcUp = g.phone.serviceConnected() }) { Text("Re-check service") }
            OutlinedButton(onClick = { ctx.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Open Accessibility settings") }
            Button(onClick = { g.phone.endSession("Stopped by user") }) { Text("Stop phone control now") }
            Text("Setup (once): 1. Android Settings > Accessibility > Shivam Controls > turn ON. 2. If Android says 'Restricted setting' (sideloaded app): Settings > Apps > Shivam > three-dot menu > 'Allow restricted settings', then retry. 3. Add the apps you want to allow below. 4. Turn Phone control ON here. " +
                "Always blocked in code: Shivam itself, Termux, Android Settings, permission/installer screens, SMS apps, notification shade, banking/payment/password apps, password fields. Screen text of allowed apps is sent to your model provider while a session runs.", fontSize = 11.sp)
        }
        Section("Termux status") {
            Text("Installed: ${if (installed) "yes" else "no"}\nAndroid permission 'Run commands in Termux environment': ${if (granted) "granted" else "not granted"}", fontSize = 13.sp)
            OutlinedButton(onClick = { installed = g.termux.installed(); granted = g.termux.permissionGranted() }) { Text("Re-check") }
            Text("Setup (once):\n1. Install Termux (F-Droid or GitHub build).\n2. In Termux run: mkdir -p ~/.termux && echo 'allow-external-apps=true' >> ~/.termux/termux.properties, then fully restart Termux.\n3. Android Settings > Apps > Shivam > Permissions: allow 'Run commands in Termux environment'.\n4. Turn both switches ON, then press 'Test command'.", fontSize = 12.sp)
            Button(enabled = effective, onClick = {
                scope.launch {
                    testResult = try { g.termux.run("ls", listOf("-a"), s.rootList().firstOrNull() ?: "/") } catch (e: Exception) { "Failed: ${e.message}" }
                }
            }) { Text("Test command (ls -a)") }
            if (testResult.isNotEmpty()) Text(testResult, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
        Section("What the AI knows about Termux") {
            Text("Paths: HOME=/data/data/com.termux/files/home, PREFIX=/data/data/com.termux/files/usr. Packages: pkg (not apt). Shared storage: ~/storage after termux-setup-storage. " +
                "Commands run one program at a time with no shell: no pipes, &&, redirects or cd (use the working-directory field). " +
                "Reading/searching, mkdir/touch/cp/mv/unzip, git (read-only), find (-name/-type/-maxdepth), pkg list/search/show, gradle/python/node (with the project-code switch), " +
                "pkg/pip install (install switch) and rm (delete switch). Everything else is refused.", fontSize = 12.sp)
        }
        Section("Allowed Termux folders (one per line)") {
            OutlinedTextField(s.termuxRoots, { s.termuxRoots = it }, Modifier.fillMaxWidth(), minLines = 2)
            Text("Note: Termux cannot read Shivam's private workspace. Point this at a Termux-side folder (e.g. a git clone) and move files with Export ZIP / import.", fontSize = 11.sp)
        }
        Section("Allowed commands (one per line)") {
            OutlinedTextField(s.allowedCommands, { s.allowedCommands = it }, Modifier.fillMaxWidth(), minLines = 3)
            Text("Catalogue: ${CommandPolicy.KINDS.keys.joinToString()}. No shell: chaining, substitution, redirection and unknown flags are rejected.", fontSize = 11.sp)
        }
        Section("Allowed apps (package ids, one per line)") {
            OutlinedTextField(s.allowedApps, { s.allowedApps = it }, Modifier.fillMaxWidth(), minLines = 2)
        }
        Section("Protected apps (never launched by AI)") {
            OutlinedTextField(s.protectedApps, { s.protectedApps = it }, Modifier.fillMaxWidth(), minLines = 3)
            Text("Package names containing words like upi, bank, wallet, pay are also always blocked. Shivam never reads SMS/OTPs or notifications and has no payment features. It reads other apps' screens only during an approved Phone-control session, in allowed apps. Android itself cannot guarantee a system-wide block; this is an app-level control.", fontSize = 11.sp)
        }
        Section("Recent actions") {
            if (audit.isEmpty()) Text("No actions yet.", fontSize = 12.sp)
            audit.take(15).forEach { Text(it, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
            TextButton(onClick = { g.audit.clear() }) { Text("Clear log") }
        }
    }
}
