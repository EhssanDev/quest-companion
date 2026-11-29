@file:OptIn(ExperimentalMaterial3Api::class)

package dev.ehssan.questcompanion.phone

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme { Surface() }
        }
    }
}

@Composable
private fun Surface() {
    var connectedTo by remember { mutableStateOf<Saved?>(null) }
    var screen by remember { mutableIntStateOf(0) } // 0 = send, 1 = keyboard
    var target by remember { mutableStateOf(Client.targetLabel) }
    var live by remember { mutableStateOf(Client.status == 2) }

    DisposableEffect(Unit) {
        Client.onFocusChanged = { target = it }
        Client.onStatus = { live = Client.status == 2 }
        onDispose {
            Client.onFocusChanged = null
            Client.onStatus = null
            Client.close()
        }
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (connectedTo == null) {
            PairScreen(onConnected = { connectedTo = it })
        } else {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(connectedTo!!.name, fontWeight = FontWeight.SemiBold)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.Wifi,
                                        null,
                                        modifier = Modifier.size(13.dp),
                                        tint = if (live) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    )
                                    Spacer(Modifier.size(4.dp))
                                    Text(
                                        if (live) "Connected" else "Reconnecting…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = {
                                Client.close()
                                connectedTo = null
                            }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                        },
                    )
                },
                bottomBar = {
                    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { screen = 0 }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Send, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Send")
                        }
                        FilledTonalButton(onClick = { screen = 1 }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.KeyboardReturn, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Keyboard")
                        }
                    }
                },
            ) { inner ->
                Box(Modifier.padding(inner)) {
                    if (screen == 0) SendScreen() else KeyboardScreen(target)
                }
            }
        }
    }
}

@Composable
private fun PairScreen(onConnected: (Saved) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val finder = remember { Finder(ctx) {} }
    var found by remember { mutableStateOf(listOf<Pair<String, Pair<String, Int>>>()) }
    var code by remember { mutableStateOf("") }
    var pickedHost by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var pickedName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var connecting by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        finder.start()
        onDispose { finder.stop() }
    }
    // Poll the finder's map for UI updates (simple and reliable across recompositions).
    LaunchedEffectPoll { found = finder.found.map { it.key to it.value } }

    val saved = remember { Store.all(ctx) }

    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Quest Companion", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Pick your headset below, or tap it in the list once discovered on the same Wi-Fi.",
            style = MaterialTheme.typography.bodyMedium,
        )

        if (saved.isNotEmpty()) {
            Text("Paired before", style = MaterialTheme.typography.titleMedium)
            saved.forEach { s ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.name, Modifier.weight(1f))
                        Button(onClick = {
                            connecting = true
                            Client.connect(s.host, s.port, Build.MODEL, s.secret, null) { ok, msg, name, newSecret ->
                                connecting = false
                                if (ok) {
                                    Store.save(ctx, Saved(name.ifBlank { s.name }, s.host, s.port, s.secret))
                                    onConnected(Saved(name.ifBlank { s.name }, s.host, s.port, s.secret))
                                } else error = msg
                            }
                        }) { Text("Connect") }
                    }
                }
            }
        }

        Text("Found on the network", style = MaterialTheme.typography.titleMedium)
        if (found.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
                Text("Searching…")
            }
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(found) { (name, hp) ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f))
                        OutlinedButton(onClick = { pickedHost = hp; pickedName = name }) { Text("Pair") }
                    }
                }
            }
        }

        if (pickedHost != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter the 6-digit code shown on the headset:")
                OutlinedTextField(value = code, onValueChange = { if (it.length <= 6) code = it.filter(Char::isDigit) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = code.length == 6 && !connecting,
                        onClick = {
                            connecting = true
                            val (h, p) = pickedHost!!
                            Client.connect(h, p, Build.MODEL, null, code) { ok, msg, name, newSecret ->
                                connecting = false
                                if (ok && newSecret != null) {
                                    Store.save(ctx, Saved(name.ifBlank { pickedName }, h, p, newSecret))
                                    onConnected(Saved(name.ifBlank { pickedName }, h, p, newSecret))
                                } else error = msg
                            }
                        },
                    ) { Text("Pair & connect") }
                    TextButton(onClick = { pickedHost = null; code = "" }) { Text("Cancel") }
                }
            }
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun SendScreen() {
    var text by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(listOf<String>()) }
    val clipboard = LocalClipboardManager.current

    fun send() {
        if (text.isNotBlank()) {
            Client.sendToFeed(text)
            sent = listOf(text) + sent
            text = ""
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Send text or a link to the headset. It shows up in the feed there — links open in one tap.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2, maxLines = 6,
            placeholder = { Text("Text or a link…") },
            trailingIcon = {
                IconButton(onClick = { send() }, enabled = text.isNotBlank()) { Icon(Icons.Rounded.Send, "Send") }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { clipboard.getText()?.text?.let { text = it } }) {
                Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Paste")
            }
            if (sent.isNotEmpty()) {
                TextButton(onClick = { sent = emptyList() }) { Text("Clear history") }
            }
        }
        if (sent.isEmpty()) {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Text(
                    "Nothing sent yet. Whatever you send shows up as a card in the headset's feed.",
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(sent) { s ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (s.startsWith("http")) Icon(Icons.Rounded.Link, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(s, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyboardScreen(target: String) {
    var text by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    // A new focused field on the headset starts empty — don't carry over whatever was typed
    // for the previous one.
    LaunchedEffect(target) { text = "" }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (target.isBlank()) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
            ),
        ) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (target.isBlank()) Icons.Rounded.Warning else Icons.Rounded.CheckCircle,
                    null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    if (target.isBlank()) "Tap a text box on the headset first, then type here" else "Typing into: $target",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Text(
            "What you type here fills the focused field on the headset live — no hand controllers needed.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = text,
            onValueChange = { new ->
                text = new
                Client.sendSync(new)
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
            minLines = 4,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { Client.sendBackspace() }) { Icon(Icons.Rounded.Backspace, "Backspace") }
            OutlinedButton(onClick = { Client.sendEnter() }) { Icon(Icons.Rounded.KeyboardReturn, "Enter") }
            OutlinedButton(onClick = {
                clipboard.getText()?.text?.let { pasted ->
                    val new = text + pasted
                    text = new
                    Client.sendSync(new)
                }
            }) { Icon(Icons.Rounded.ContentPaste, "Paste") }
            OutlinedButton(onClick = { text = ""; Client.sendClear() }) { Text("Clear") }
        }
    }
}

/** Tiny polling helper so the discovered-devices map (a plain LinkedHashMap, not Compose state) refreshes the UI. */
@Composable
private fun LaunchedEffectPoll(tick: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            tick()
            delay(700)
        }
    }
}
