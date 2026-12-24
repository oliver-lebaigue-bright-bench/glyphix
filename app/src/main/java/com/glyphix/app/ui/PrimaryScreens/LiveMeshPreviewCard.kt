package com.glyphix.app.ui.PrimaryScreens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.glyphix.app.logic.mesh.MeshViewerController
import com.glyphix.app.ui.MockupCard
import kotlinx.coroutines.delay

/** Opt-in screen-only beta preview. Intentionally does not connect to Glyph, torch, microphone or other hardware. */
@Composable
internal fun LiveMeshPreviewCard(active: Boolean = true) {
    val controller = remember { MeshViewerController() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var expanded by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var state by remember { mutableStateOf(MeshViewerController.State.IDLE) }
    var levels by remember { mutableStateOf(FloatArray(8)) }

    DisposableEffect(controller, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                controller.stop()
                code = ""
                levels = FloatArray(8)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); controller.close() }
    }
    LaunchedEffect(active) {
        if (!active) { controller.stop(); expanded = false; code = ""; levels = FloatArray(8); state = controller.state() }
    }
    LaunchedEffect(expanded, controller, active) {
        if (!expanded || !active) return@LaunchedEffect
        while (true) {
            state = controller.state()
            levels = controller.preview()
            delay(500)
        }
    }

    MockupCard {
        Text("Live Mesh", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text("Preview incoming visual levels from a nearby, explicitly paired device. No recordings or physical lights are used.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = {
            expanded = !expanded
            if (!expanded) { controller.stop(); code = ""; levels = FloatArray(8); state = controller.state() }
        }) { Text(if (expanded) "Close preview" else "Open preview") }
        if (expanded) {
            Spacer(Modifier.height(12.dp))
            val connecting = state == MeshViewerController.State.CONNECTING || state == MeshViewerController.State.CALIBRATING
            val connected = state == MeshViewerController.State.CONNECTED
            OutlinedTextField(
                value = code, onValueChange = { code = it.take(180) }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Private pairing code") }, singleLine = true,
                enabled = !connecting && !connected,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(enabled = code.isNotBlank() && !connecting && !connected, onClick = {
                    controller.start(code.trim()); code = ""; state = controller.state(); levels = FloatArray(8)
                }) { Text("Pair & connect") }
                OutlinedButton(enabled = connecting || connected, onClick = {
                    controller.stop(); state = controller.state(); levels = FloatArray(8); code = ""
                }) { Text("Disconnect") }
            }
            Spacer(Modifier.height(8.dp))
            Text(when(state) {
                MeshViewerController.State.IDLE -> "Not connected"
                MeshViewerController.State.CONNECTING -> "Checking pairing identity…"
                MeshViewerController.State.CALIBRATING -> "Synchronising clocks…"
                MeshViewerController.State.CONNECTED -> "Paired • visual preview only"
                MeshViewerController.State.DISCONNECTED -> "Disconnected"
                MeshViewerController.State.ERROR -> "Could not pair. Ask the host for a new private code."
            }, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            levels.forEachIndexed { index, value ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${index + 1}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(20.dp))
                    LinearProgressIndicator(progress = { value.coerceIn(0f,1f) * .3f }, modifier = Modifier.weight(1f).height(5.dp))
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
