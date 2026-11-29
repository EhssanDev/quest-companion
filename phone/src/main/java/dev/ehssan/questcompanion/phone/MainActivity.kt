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
import androidx.compose.material.icons.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var connectedTo by remember { mutableStateOf<Saved?>(null) }
    var screen by remember { mutableIntStateOf(0) } // 0 = send, 1 = keyboard

    DisposableEffect(Unit) {
        onDispose { Client.close() }
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (connectedTo == null) {
            PairScreen(onConnected = { connectedTo = it })
        } else {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(connectedTo!!.name) },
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
                        FilledTonalButton(onClick = { screen = 0 }, modifier = Modifier.weight(1f)) { Text("Send") }
                        FilledTonalButton(onClick = { screen = 1 }, modifier = Modifier.weight(1f)) { Text("Keyboard") }
                    }
                },
            ) { inner ->
                Box(Modifier.padding(inner)) {
                    if (screen == 0) SendScreen() else KeyboardScreen()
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
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Send text or a link to the headset. It shows up in the feed there.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2, maxLines = 6,
            trailingIcon = {
                IconButton(onClick = {
                    if (text.isNotBlank()) { Client.sendToFeed(text); sent = listOf(text) + sent; text = "" }
                }) { Icon(Icons.Rounded.Send, "Send") }
            },
        )
        LazyColumn(Modifier.weight(1f)) {
            items(sent) { s ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (s.startsWith("http")) Icon(Icons.Rounded.Link, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(s)
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyboardScreen() {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Type here — it fills the focused field inside the headset live, character by character.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = text,
            onValueChange = { new ->
                if (new.length > text.length) {
                    Client.sendType(new.substring(text.length))
                } else if (new.length < text.length) {
                    repeat(text.length - new.length) { Client.sendBackspace() }
                }
                text = new
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
            minLines = 4,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { Client.sendBackspace() }) { Icon(Icons.Rounded.Backspace, "Backspace") }
            OutlinedButton(onClick = { Client.sendEnter() }) { Icon(Icons.Rounded.KeyboardReturn, "Enter") }
            OutlinedButton(onClick = { text = "" }) { Text("Clear") }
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
