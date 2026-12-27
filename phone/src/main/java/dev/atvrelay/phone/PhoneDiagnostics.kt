package dev.atvrelay.phone

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.atvrelay.protocol.clearDiagnostics
import dev.atvrelay.protocol.diagnosticReport
import dev.atvrelay.protocol.shareDiagnostics
import kotlinx.coroutines.launch

@Composable
internal fun PhoneDiagnostics(m: PhoneModel, input: String, close: () -> Unit) {
    val activity = requireNotNull(LocalActivity.current)
    val scope = rememberCoroutineScope()
    var address by remember(input) { mutableStateOf(input) }
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ConnectionResult?>(null) }
    var events by remember { mutableStateOf(diagnosticReport(activity, false)) }
    val host = tvAddress(address)
    val issue = m.lastIssue?.takeIf { it.host == host }
    val previous = remember(issue, result) { issue?.report() }
    val report = listOfNotNull(events, previous, result?.let { "Connection check\n" + it.report() })
        .joinToString("\n\n")

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val focus = LocalFocusManager.current
        Surface(Modifier.padding(14.dp).widthIn(max = 500.dp).imePadding(),
            shape = MaterialTheme.shapes.extraLarge, color = Panel) {
            Column(Modifier.padding(18.dp), verticalArrangement = stack) {
                Row(full, verticalAlignment = Alignment.CenterVertically) {
                    Heading("Diagnostics", 22)
                    Spacer(Modifier.weight(1f))
                    IconAction("Close", Icons.Default.Close, action = close)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = stack) {
                    if (!m.lanAvailable) {
                        Hint("Nearby devices is blocked. Allow it in Permissions to reach your TV.", color = Rose)
                        Action("Open app settings", full) {
                            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + activity.packageName)))
                        }
                    }
                    OutlinedTextField(address, { address = it.take(80); result = null }, full,
                        label = { Text("TV address") }, placeholder = { Text("192.168.1.20") },
                        singleLine = true, enabled = !running, isError = address.isNotBlank() && host == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    if (host == null) Hint("Enter the private IPv4 address shown on the TV.")
                    Action(if (running) "Checking…" else if (result == null) "Run check" else "Run again",
                        full, primary = true, enabled = host != null && !running && m.lanAvailable) {
                        val target = host ?: return@Action
                        focus.clearFocus()
                        val pin = m.remembered.firstOrNull { it.host == target }?.pin
                        val state = networkState(activity, target, target in m.nearby)
                        running = true
                        result = null
                        scope.launch {
                            try {
                                result = checkConnection(target, pin, state)
                                events = diagnosticReport(activity, false)
                            } finally { running = false }
                        }
                    }
                    if (running) LinearProgressIndicator(modifier = full)
                    result?.let {
                        Text(it.advice())
                        Hint(it.report())
                    } ?: Hint("Tests only the TV address above. Keep ATVRelay open on the TV. No pairing or login required.")
                    previous?.let { HorizontalDivider(color = Border); Hint(it) }
                    HorizontalDivider(color = Border)
                    Hint(events)
                }
                Hint("Share includes results and events. Addresses, names and pairing details stay private.")
                Row(full, horizontalArrangement = stack) {
                    Action("Clear", Modifier.weight(1f), enabled = !running) {
                        clearDiagnostics()
                        m.lastIssue = null
                        result = null
                        events = diagnosticReport(activity, false)
                    }
                    Action("Share", Modifier.weight(1f), enabled = !running) { shareDiagnostics(activity, report) }
                }
            }
        }
    }
}
