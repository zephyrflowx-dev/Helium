package com.helium.assistant.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.helium.assistant.HeliumViewModel
import com.helium.assistant.accessibility.HeliumAccessibilityService
import com.helium.assistant.llm.ModelManager
import com.helium.assistant.notifications.HeliumNotificationListenerService

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: HeliumViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val modelStatus by vm.modelStatus.collectAsState()
    val downloadProgress by vm.downloadProgress.collectAsState()
    val downloadLabel by vm.downloadLabel.collectAsState()
    val notes by vm.notes.collectAsState()

    var geminiKey by remember { mutableStateOf(vm.prefs.geminiApiKey) }
    var groqKey by remember { mutableStateOf(vm.prefs.groqApiKey) }
    var ttsEnabled by remember { mutableStateOf(vm.prefs.ttsEnabled) }
    var pitch by remember { mutableFloatStateOf(vm.prefs.voicePitch) }
    var rate by remember { mutableFloatStateOf(vm.prefs.voiceRate) }
    var basePrompt by remember { mutableStateOf(vm.prefs.useBaseModelPrompt) }
    var confirmActions by remember { mutableStateOf(vm.prefs.confirmSensitiveActions) }
    var lowBatteryAlert by remember { mutableStateOf(vm.prefs.lowBatteryAlertEnabled) }
    var missedCallAlert by remember { mutableStateOf(vm.prefs.missedCallAlertEnabled) }
    var threads by remember { mutableFloatStateOf(vm.prefs.threads.toFloat()) }

    val modelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) vm.importModel(uri)
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        Toast.makeText(context, "Permissions updated, sugar!", Toast.LENGTH_SHORT).show()
    }

    val adbCommands = """
        adb shell settings put secure assistant com.helium.assistant/.assistant.HeliumVoiceInteractionService
        adb shell settings put secure voice_interaction_service com.helium.assistant/.assistant.HeliumVoiceInteractionService
        adb shell cmd role add-role-holder android.app.role.ASSISTANT com.helium.assistant
    """.trimIndent()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Helium Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Model Section
            SectionCard("On-Phone Brain (GGUF)") {
                Text(modelStatus, style = MaterialTheme.typography.bodyMedium)
                if (downloadProgress != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(downloadLabel, style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(
                        progress = { downloadProgress ?: 0f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { modelPicker.launch(arrayOf("*/*")) }) {
                        Text("Pick .gguf File")
                    }
                    OutlinedButton(onClick = { vm.downloadBaseModel() }) {
                        Text("Get Base Qwen3.5-2B")
                    }
                }
                val models = remember(modelStatus) { ModelManager.listModels(context) }
                if (models.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Saved models:", style = MaterialTheme.typography.labelMedium)
                    models.forEach { file ->
                        OutlinedButton(
                            onClick = { vm.loadModel(file.absolutePath) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Load ${file.name}")
                        }
                    }
                }
                SwitchRow("Use Base Model System Prompt (Phase 2)", basePrompt) {
                    basePrompt = it
                    vm.prefs.useBaseModelPrompt = it
                }
                Text("CPU Threads: ${threads.toInt()}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = threads,
                    onValueChange = {
                        threads = it
                        vm.prefs.threads = it.toInt()
                    },
                    valueRange = 2f..6f,
                    steps = 3
                )
            }

            // 2. Voice Section
            SectionCard("Voice & Speech") {
                SwitchRow("Speak replies aloud (TTS)", ttsEnabled) {
                    ttsEnabled = it
                    vm.prefs.ttsEnabled = it
                }
                Text("Pitch: ${"%.2f".format(pitch)}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = pitch,
                    onValueChange = {
                        pitch = it
                        vm.prefs.voicePitch = it
                    },
                    valueRange = 0.8f..1.6f
                )
                Text("Speed: ${"%.2f".format(rate)}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = rate,
                    onValueChange = {
                        rate = it
                        vm.prefs.voiceRate = it
                    },
                    valueRange = 0.7f..1.4f
                )
                OutlinedButton(onClick = {
                    vm.voice.speak("Well hello there, sugar! How do I sound?")
                }) {
                    Text("Test Helium's Voice")
                }
            }

            // 3. Cloud Escalation API Keys
            SectionCard("Cloud Escalation ([ESCALATE])") {
                Text(
                    "Free-tier keys used only when Helium escalates coding, planning, writing, or current events.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = geminiKey,
                    onValueChange = {
                        geminiKey = it
                        vm.prefs.geminiApiKey = it
                    },
                    label = { Text("Gemini API Key (Primary)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = groqKey,
                    onValueChange = {
                        groqKey = it
                        vm.prefs.groqApiKey = it
                    },
                    label = { Text("Groq API Key (Backup)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 4. Confirmations & Alerts
            SectionCard("Confirmations & Alerts") {
                SwitchRow("Confirm before Call or SMS", confirmActions) {
                    confirmActions = it
                    vm.prefs.confirmSensitiveActions = it
                }
                SwitchRow("Low Battery Alert", lowBatteryAlert) {
                    lowBatteryAlert = it
                    vm.prefs.lowBatteryAlertEnabled = it
                }
                SwitchRow("Missed Call Alert", missedCallAlert) {
                    missedCallAlert = it
                    vm.prefs.missedCallAlertEnabled = it
                }
            }

            // 5. Power-Button Assistant, Accessibility & Restricted Settings
            SectionCard("Phone Setup & Permissions") {
                Button(
                    onClick = {
                        permLauncher.launch(
                            arrayOf(
                                Manifest.permission.RECORD_AUDIO,
                                Manifest.permission.READ_CONTACTS,
                                Manifest.permission.CALL_PHONE,
                                Manifest.permission.SEND_SMS,
                                Manifest.permission.READ_CALENDAR,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.POST_NOTIFICATIONS
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Grant Runtime Permissions")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Set Digital Assistant (Power-Button)")
                }
                Text(
                    "Phone setting: Settings -> Apps -> Default apps -> Digital assistant app -> Helium.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("ADB backup commands:", style = MaterialTheme.typography.labelMedium)
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Helium ADB", adbCommands))
                        Toast.makeText(context, "Copied ADB commands!", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy ADB commands")
                    }
                }
                Text(
                    adbCommands,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    "Sideloaded APK Note (Android 14+): Before enabling Accessibility or Notification Access, " +
                        "open App Info -> tap the 3-dot menu (top right) -> Allow restricted settings.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(i)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open Helium App Info (Allow Restricted Settings)")
                }
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val status = if (HeliumAccessibilityService.isEnabled()) "ON" else "OFF"
                    Text("Accessibility Service ($status)")
                }
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val status = if (HeliumNotificationListenerService.isEnabled()) "ON" else "OFF"
                    Text("Notification Listener ($status)")
                }
            }

            // 6. Local Notes & Chat History
            SectionCard("Saved Notes & History") {
                if (notes.isEmpty()) {
                    Text("No saved notes yet.", style = MaterialTheme.typography.bodySmall)
                } else {
                    notes.forEach { note ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "• ${note.content}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { vm.deleteNote(note.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete note")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        vm.clearChat()
                        Toast.makeText(context, "Chat history cleared, hon!", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Clear Chat History")
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
