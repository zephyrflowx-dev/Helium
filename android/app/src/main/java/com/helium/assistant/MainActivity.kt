package com.helium.assistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.helium.assistant.data.ChatMessageEntity
import com.helium.assistant.ui.AvatarState
import com.helium.assistant.ui.HeliumAvatar
import com.helium.assistant.ui.SettingsScreen
import com.helium.assistant.ui.theme.HeliumTheme

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_START_LISTENING = "com.helium.assistant.START_LISTENING"
    }

    private val vm: HeliumViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleLaunchIntent(intent)

        setContent {
            HeliumTheme {
                var showSettings by remember { mutableStateOf(false) }
                if (showSettings) {
                    SettingsScreen(vm = vm, onBack = { showSettings = false })
                } else {
                    HeliumChatScreen(
                        vm = vm,
                        onOpenSettings = { showSettings = true }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        val shouldListen = intent.getBooleanExtra(EXTRA_START_LISTENING, false) ||
            intent.action == Intent.ACTION_ASSIST ||
            intent.action == Intent.ACTION_VOICE_COMMAND
        if (shouldListen) {
            window.decorView.postDelayed({ vm.startListening() }, 250L)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeliumChatScreen(
    vm: HeliumViewModel,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val messages by vm.messages.collectAsState()
    val avatarState by vm.avatarState.collectAsState()
    val isListening by vm.voice.isListening.collectAsState()
    val partialText by vm.voice.partialText.collectAsState()
    val modelStatus by vm.modelStatus.collectAsState()
    val pending by vm.pendingConfirmation.collectAsState()

    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    pending?.let { p ->
        AlertDialog(
            onDismissRequest = { vm.cancelPendingAction() },
            title = { Text("Just checking, sugar") },
            text = { Text(p.summary) },
            confirmButton = {
                TextButton(onClick = { vm.confirmPendingAction() }) {
                    Text("Yes, do it")
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.cancelPendingAction() }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Helium", style = MaterialTheme.typography.titleLarge)
                        Text(modelStatus, style = MaterialTheme.typography.labelSmall)
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Animated 2D Character Header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                HeliumAvatar(state = avatarState, size = 104.dp)
                val statusLabel = when (avatarState) {
                    AvatarState.LISTENING -> if (partialText.isNotBlank()) "\"$partialText\"" else "Listening, sugar..."
                    AvatarState.THINKING -> "Thinking..."
                    AvatarState.TALKING -> "Speaking..."
                    AvatarState.IDLE -> "Ready whenever you are, hon!"
                }
                Text(
                    statusLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Chat History
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatBubble(
                        msg = msg,
                        onShareDraft = { text ->
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(share, "Share draft with..."))
                        },
                        onRetryCloud = { q -> vm.retryCloud(q) }
                    )
                }
            }

            // Input Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask Helium anything...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                FilledIconButton(
                    onClick = {
                        if (input.isNotBlank()) {
                            vm.sendUserMessage(input)
                            input = ""
                        }
                    }
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
                Spacer(Modifier.width(6.dp))
                FilledIconButton(
                    onClick = {
                        if (isListening) vm.voice.stopListening() else vm.startListening()
                    }
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = if (isListening) "Stop listening" else "Speak"
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    msg: ChatMessageEntity,
    onShareDraft: (String) -> Unit,
    onRetryCloud: (String) -> Unit
) {
    val isUser = msg.role == "user"
    Row(
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        modifier = Modifier.fillMaxWidth()
    ) {
        Surface(
            color = if (isUser) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.padding(horizontal = 4.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                if (!msg.actionLabel.isNullOrBlank()) {
                    Text(
                        msg.actionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    msg.text,
                    color = if (isUser) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                if (!isUser) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        AssistChip(
                            onClick = { onShareDraft(msg.text) },
                            label = { Text("Share") },
                            leadingIcon = {
                                Icon(Icons.Default.Share, contentDescription = "Share draft")
                            }
                        )
                        if (msg.canRetryCloud && !msg.originalUserQuery.isNullOrBlank()) {
                            AssistChip(
                                onClick = { onRetryCloud(msg.originalUserQuery) },
                                label = { Text("Retry") },
                                leadingIcon = {
                                    Icon(Icons.Default.Refresh, contentDescription = "Retry cloud")
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
