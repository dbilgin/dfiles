package com.dbilgin.dfiles.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.dbilgin.dfiles.data.sftp.*
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

@Composable
internal fun ServerList(model: FileViewModel, settings: Boolean, onSelect: (Server?) -> Unit) {
    val servers by model.remote.store.servers.collectAsState()
    var removing by remember { mutableStateOf<Server?>(null) }
    val scope = rememberCoroutineScope()
    var failure by remember { mutableStateOf<String?>(null) }
    if (!settings) Text("Remote storage", Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    if (model.remote.store.unreadable) {
        Text("Could not unlock saved servers on this device.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
    }
    servers.forEach { server ->
        ListItem(
            headlineContent = { Text(server.name) },
            supportingContent = { Text(server.address) },
            leadingContent = { Icon(Icons.Default.Dns, null) },
            trailingContent = {
                if (settings) IconButton(onClick = { removing = server }) {
                    Icon(Icons.Default.DeleteOutline, "Remove ${server.name}")
                }
            },
            modifier = Modifier.clickable { onSelect(server) }
        )
    }
    ListItem(
        headlineContent = { Text("Add SFTP server") },
        leadingContent = { Icon(Icons.Default.Add, null) },
        modifier = Modifier.clickable { onSelect(null) }
    )
    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    removing?.let { server ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Remove ${server.name}?") },
            text = { Text("Forget this connection, its trusted host key and saved credentials on this device. Files on the server will stay in place.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                model.remote.store.save(server, null)
                                model.remote.sessions.forget(server.id)
                            }
                            model.forgetLocation(server)
                        } catch (e: Exception) { failure = e.sftpMessage() }
                    }
                }) { Text("Remove") }
            }, dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } })
    }
}

private data class Verification(val server: Server, val save: Boolean)

@Composable
internal fun ServerEditor(existing: Server?, model: FileViewModel, onDismiss: () -> Unit, onSaved: (Server) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var host by remember { mutableStateOf(existing?.host.orEmpty()) }
    var port by remember { mutableStateOf(existing?.port?.toString() ?: "22") }
    var username by remember { mutableStateOf(existing?.username.orEmpty()) }
    var directory by remember { mutableStateOf(existing?.directory ?: "/") }
    var useKey by remember { mutableStateOf(existing?.useKey ?: false) }
    var password by remember { mutableStateOf("") }
    var key by remember { mutableStateOf<ByteArray?>(null) }
    val profileId = remember { existing?.id ?: java.util.UUID.randomUUID().toString() }
    val auth = remember(password, useKey, key) { Credentials(password, if (useKey) key else null) }
    var saved by remember { mutableStateOf(false) }
    DisposableEffect(auth) {
        onDispose { if (!saved) model.remote.discardTest(profileId, auth) }
    }
    var persist by remember { mutableStateOf(existing?.remember ?: false) }
    var pin by remember(host, port) {
        mutableStateOf(existing?.takeIf { it.host == host.trim() && it.port == port.toIntOrNull() }?.fingerprint.orEmpty())
    }
    var pending by remember { mutableStateOf<Verification?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var tested by remember(host, port, username, directory, password, key, useKey) { mutableStateOf(false) }
    val scroll = rememberScrollState()

    fun report(message: String) {
        error = message
        scope.launch { scroll.animateScrollTo(0) }
    }

    val importKey = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            key = null
            try {
                key = withContext(Dispatchers.IO) {
                    check(uri.scheme == "content")
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            require(out.size() + n <= 128 * 1024)
                            out.write(buffer, 0, n)
                        }
                        out.toByteArray()
                    }
                }
                error = null
            } catch (_: Exception) { report("Choose a readable private key under 128 KB") }
            finally { busy = false }
        }
    }

    fun connect(save: Boolean) {
        if (busy) return
        busy = true
        tested = false
        error = null
        scope.launch {
            try {
                val server = Server(id = profileId, name = name.trim().ifBlank { host.trim() }, host = host.trim(),
                    port = port.toIntOrNull() ?: 0, username = username.trim(), directory = directory.trim().ifEmpty { "/" },
                    useKey = useKey, remember = persist, fingerprint = pin)
                try {
                    withContext(Dispatchers.IO) {
                        model.remote.sessions.open(server, auth).use { it.children(server.root) }
                        ensureActive()
                        if (save) model.remote.store.save(server, auth)
                    }
                    if (save) {
                        saved = true
                        existing?.let {
                            if (it.host != server.host || it.port != server.port || it.username != server.username ||
                                it.directory != server.directory || it.fingerprint != server.fingerprint) {
                                model.forgetLocation(it)
                            }
                        }
                        onSaved(server)
                    } else tested = true
                } catch (e: UnknownHostKey) {
                    pending = Verification(server.copy(fingerprint = e.fingerprint), save)
                }
            } catch (e: Exception) { report(e.sftpMessage()) }
            finally { busy = false }
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.padding(16.dp).widthIn(max = 500.dp).fillMaxWidth().imePadding(),
            shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (existing == null) "Add SFTP server" else "SFTP connection", style = MaterialTheme.typography.headlineSmall)
                Column(Modifier.weight(1f, fill = false).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("Name (optional)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(host, { host = it }, Modifier.weight(1f), enabled = !busy,
                            label = { Text("Host") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        OutlinedTextField(port, { port = it }, Modifier.width(92.dp), enabled = !busy,
                            label = { Text("Port") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("Username") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(useKey, { useKey = it; password = ""; key = null }, enabled = !busy)
                        Text("Use SSH private key", Modifier.padding(start = 12.dp))
                    }
                    if (useKey) OutlinedButton(onClick = { importKey.launch(arrayOf("*/*")) }, enabled = !busy) {
                        Text(if (key == null) "Choose private key" else "Change private key")
                    }
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text(if (useKey) "Passphrase (optional)" else "Password") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    OutlinedTextField(directory, { directory = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("Initial folder") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(persist, { persist = it }, enabled = !busy)
                        Text("Remember credentials")
                    }
                    Text(if (persist) "Encrypted on this device using Android Keystore."
                        else "You’ll sign in again when you restart dfiles.", style = MaterialTheme.typography.bodySmall)
                    Text("If the server requests a verification code, you’ll enter it during sign-in. Codes are never saved.",
                        style = MaterialTheme.typography.bodySmall)
                    if (pin.isNotEmpty()) SelectionContainer {
                        Text("Trusted SSH fingerprint\n$pin", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (tested) Text("Connection successful", color = MaterialTheme.colorScheme.primary)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(enabled = !busy, onClick = { connect(false) }) { Text("Test") }
                    Button(enabled = !busy, onClick = { connect(true) }) { Text("Save") }
                }
            }
        }
    }
    pending?.let { verification ->
        AlertDialog(onDismissRequest = { pending = null }, title = { Text("Verify SSH host key") },
            text = { SelectionContainer { Text("Compare this fingerprint with the one from your server before trusting it.\n\n${verification.server.host}:${verification.server.port}\n\n${verification.server.fingerprint}") } },
            confirmButton = { TextButton(onClick = {
                pin = verification.server.fingerprint
                pending = null
                connect(verification.save)
            }) { Text("Trust and connect") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } })
    }
}

@Composable
internal fun TransferDialog(model: FileViewModel, refresh: () -> Unit) {
    val remote = model.remote
    val progress by remote.progress.collectAsState()
    val error by remote.error.collectAsState()
    progress?.let { p ->
        AlertDialog(onDismissRequest = {}, title = { Text("File operation") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(p.name, maxLines = 2)
                if (p.size <= 0L) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    val fraction = (p.done.toFloat() / p.size).coerceIn(0f, 1f)
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    Text("${(fraction * 100).toInt()}%")
                }
            }
        }, confirmButton = {
            TextButton(onClick = { remote.cancel(); refresh() }) { Text("Cancel") }
        })
    }
    error?.let { message ->
        fun close() { remote.dismiss(); refresh() }
        AlertDialog(onDismissRequest = ::close, title = { Text("File operation failed") },
            text = { Text(message) }, confirmButton = {
                TextButton(onClick = { remote.retry() }) { Text("Retry") }
            }, dismissButton = { TextButton(onClick = ::close) { Text("Close") } })
    }
}

@Composable
internal fun VerificationDialog(model: FileViewModel) {
    val challenge by model.remote.sessions.challenge.collectAsState()
    val request = challenge ?: return
    var code by remember(request) { mutableStateOf("") }
    fun complete(answer: String?) {
        code = ""
        request.respond(answer)
    }
    AlertDialog(
        onDismissRequest = { complete(null) },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("SFTP verification") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(request.address)
                Text("Enter the current code from your authenticator app.")
                OutlinedTextField(code, { code = it.trim() }, Modifier.fillMaxWidth(),
                    label = { Text("Verification code") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            }
        },
        confirmButton = {
            Button(onClick = { complete(code) }, enabled = code.isNotBlank()) { Text("Verify") }
        },
        dismissButton = { TextButton(onClick = { complete(null) }) { Text("Cancel") } }
    )
}
