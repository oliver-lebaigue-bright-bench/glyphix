package com.glyphix.app.ui.PrimaryScreens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.glyphix.app.logic.mesh.AndroidMeshHostController
import com.glyphix.app.ui.MainViewModel
import com.glyphix.app.ui.MockupCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Phone-to-phone/TV visual-only host, opt-in and cleared when leaving this tab or pausing. */
@Composable
internal fun LiveMeshHostCard(viewModel: MainViewModel, active: Boolean) {
    val controller = remember { AndroidMeshHostController() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    var expanded by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var test by remember { mutableStateOf(true) }
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Not sharing") }
    var running by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var peers by remember { mutableIntStateOf(0) }
    val staticVisuals = remember { floatArrayOf(.15f,.25f,.40f,.55f,.65f,.45f,.30f,.20f) }

    fun stop() {
        controller.stop(); code = ""; status = "Not sharing"; running = false; starting = false; peers = 0
    }
    DisposableEffect(controller, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) stop()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); controller.close() }
    }
    LaunchedEffect(active) { if (!active) { expanded = false; stop() } }
    LaunchedEffect(expanded, active) {
        if (!expanded || !active) return@LaunchedEffect
        if (address.isBlank()) address = withContext(Dispatchers.IO) { AndroidMeshHostController.localAddresses().firstOrNull().orEmpty() }
        while (true) {
            running = controller.isHosting; starting = controller.starting
            code = controller.invitation; peers = controller.peers; status = controller.pairingStatus
            if (running) {
                if (test) controller.publish(staticVisuals)
                else if (viewModel.runningState.value && viewModel.fftState.value.isNotEmpty()) controller.publish(viewModel.fftState.value)
                else { stop(); status = "Capture ended. Sharing stopped." }
            }
            delay(100)
        }
    }

    MockupCard {
        Text("Host Live Mesh", style = MaterialTheme.typography.titleLarge)
        Text("Share eight visual levels with explicitly paired nearby viewers. No audio or recordings are sent, and hosting never starts capture or lights.", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { expanded = !expanded; if (!expanded) stop() }) { Text(if (expanded) "Close host" else "Open host") }
        if (expanded) {
            OutlinedTextField(value = address, onValueChange = { address = it.take(15) }, enabled = !starting && !running,
                modifier = Modifier.fillMaxWidth(), label = { Text("Local Wi-Fi IPv4") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = test, onClick = { test = true }, enabled = !starting && !running, label = { Text("Test pattern") })
                FilterChip(selected = !test, onClick = { test = false }, enabled = !starting && !running, label = { Text("Existing capture") })
            }
            if (!test) Text("Start your normal visualizer before hosting. When capture stops, sharing stops.", style = MaterialTheme.typography.bodySmall)
            Button(enabled = !starting && !running && address.isNotBlank(), onClick = {
                if (!test && (!viewModel.runningState.value || viewModel.fftState.value.isEmpty())) status = "Start the visualizer first."
                else { controller.start(address.trim()); starting = controller.starting }
            }) { Text("Start host and create invitation") }
            if (running) {
                Text("$peers viewer(s) paired")
                if (code.isNotBlank()) {
                    OutlinedTextField(value = code, onValueChange = {}, readOnly = true, singleLine = true,
                        label = { Text("Private one-use code") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { val clip = ClipData.newPlainText("Glyphix private invitation", code); clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }; clipboard?.setPrimaryClip(clip) }) { Text("Copy code privately") }
                } else {
                    OutlinedButton(enabled = peers < 8, onClick = { controller.invite() }) { Text("Create another invitation") }
                }
            }
            OutlinedButton(enabled = starting || running, onClick = { stop() }) { Text("Stop sharing") }
            Text(status, style = MaterialTheme.typography.bodySmall)
        }
    }
}
