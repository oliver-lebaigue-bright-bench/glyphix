package com.glyphix.app.ui.PrimaryScreens

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.glyphix.app.logic.mesh.AndroidMeshHostController
import com.glyphix.app.logic.studio.StudioMeshEnvelope
import com.glyphix.app.logic.studio.StudioProject
import com.glyphix.app.ui.MockupCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Foreground-only silent show preview using the existing authenticated Live Mesh host. */
@Composable
internal fun StudioMeshShowCard(project: StudioProject) {
    val controller = remember { AndroidMeshHostController() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    var expanded by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var peers by remember { mutableIntStateOf(0) }
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Not sharing") }
    var started by remember { mutableLongStateOf(-1L) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var hostCreated by remember { mutableLongStateOf(-1L) }
    var show by remember { mutableStateOf<StudioMeshEnvelope?>(null) }

    fun stop(message: String = "Not sharing") {
        controller.stop(); show?.reset(); show = null; started = -1; elapsed = 0; hostCreated = -1
        code = ""; peers = 0; consent = false; sharing = false; starting = false; status = message
    }
    DisposableEffect(controller, lifecycle) {
        val listener = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) stop("Show stopped when app left the foreground.") }
        lifecycle.addObserver(listener)
        onDispose { lifecycle.removeObserver(listener); controller.close(); show?.reset() }
    }
    LaunchedEffect(expanded) {
        if (!expanded) return@LaunchedEffect
        if (address.isBlank()) address = withContext(Dispatchers.IO) { AndroidMeshHostController.localAddresses().firstOrNull().orEmpty() }
        while (true) {
            sharing = controller.isHosting; starting = controller.starting; code = controller.invitation; peers = controller.peers
            if (sharing || starting) status = controller.pairingStatus
            val now = SystemClock.elapsedRealtime()
            if (hostCreated >= 0 && now - hostCreated > StudioMeshEnvelope.MAX_SHOW_MS) stop("Host expired. Open a new session to continue.")
            else if (!sharing && !starting && hostCreated >= 0) {
                val reason = controller.pairingStatus; stop(reason)
            } else if (sharing && started >= 0) {
                val activeShow = show
                elapsed = (now - started).coerceAtLeast(0)
                when {
                    activeShow == null || peers == 0 -> stop("Viewer disconnected. Show stopped.")
                    activeShow.finished(elapsed) -> stop("Show complete. Viewers disconnected.")
                    else -> controller.publish(activeShow.sample(elapsed))
                }
            }
            delay(StudioMeshEnvelope.INTERVAL_MS)
        }
    }
    MockupCard {
        Text("Studio Live Show", style = MaterialTheme.typography.titleLarge)
        Text("Share your visual timeline to nearby, consenting Live Mesh viewers. Only eight dim visual levels are transmitted, never music, raw audio, personal details, or commands for physical lights. Preview ends when you leave Studio or stop sharing.", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { expanded = !expanded; if (!expanded) stop() }) { Text(if (expanded) "Close live show" else "Open live show") }
        if (expanded) {
            OutlinedTextField(address, { address = it.take(15) }, Modifier.fillMaxWidth(),
                enabled = !starting && !sharing, singleLine = true, label = { Text("Private Wi-Fi IPv4") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(checked = consent, enabled = !starting && !sharing, onCheckedChange = { consent = it })
                Text("Viewers have agreed to a screen-only local visual show.", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            }
            Button(enabled = consent && address.isNotBlank() && !starting && !sharing, onClick = {
                hostCreated = SystemClock.elapsedRealtime(); controller.start(address.trim()); starting = controller.starting
            }) { Text("Create private invitation") }
            if (sharing) {
                Text("Paired viewers: $peers")
                if (code.isNotBlank()) {
                    OutlinedTextField(code, {}, Modifier.fillMaxWidth(), readOnly = true, singleLine = true,
                        label = { Text("Private one-use code") }, visualTransformation = PasswordVisualTransformation())
                    OutlinedButton(onClick = {
                        val clip = ClipData.newPlainText("Glyphix private invitation", code)
                        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                        clipboard?.setPrimaryClip(clip)
                    }) { Text("Copy code privately") }
                } else OutlinedButton(enabled = peers < 8, onClick = { controller.invite() }) { Text("Invite another viewer") }
                Text("The current timeline is copied when Play is pressed; edits do not affect a running show. Session limited to 15 minutes.", style = MaterialTheme.typography.bodySmall)
                Button(enabled = peers > 0 && started < 0 && project.timeline().tracks().isNotEmpty(), onClick = {
                    show = StudioMeshEnvelope(project.timeline()); started = SystemClock.elapsedRealtime(); elapsed = 0
                }) { Text("Play synchronized preview") }
                if (started >= 0) Text("Playing ${elapsed / 1000}s of ${show?.durationMs()?.div(1000) ?: 0}s", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(enabled = sharing || starting, onClick = { stop() }) { Text("Stop show and disconnect") }
            Text(status, style = MaterialTheme.typography.bodySmall)
        }
    }
}
