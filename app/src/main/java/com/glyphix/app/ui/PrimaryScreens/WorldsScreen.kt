package com.glyphix.app.ui.PrimaryScreens

import android.animation.ValueAnimator
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.glyphix.app.logic.mesh.MeshViewerController
import com.glyphix.app.logic.mesh.MeshLocalHost
import com.glyphix.app.logic.worlds.StereoVisualPreview
import com.glyphix.app.logic.worlds.ProjectMPreview
import com.glyphix.app.logic.worlds.WorldEnvelope
import com.glyphix.app.logic.worlds.WorldGeometry
import com.glyphix.app.logic.worlds.WorldMotion
import com.glyphix.app.ui.GlyphixBackButton
import com.glyphix.app.ui.MockupCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A local, opt-in visual preview. Only bounded visual levels enter this UI.
 * No recording, microphone permission, raw audio, light controls or cloud services.
 */
@Composable
internal fun WorldsScreen(onDismiss: () -> Unit, localVisuals: () -> FloatArray = { floatArrayOf() }) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val viewer = remember { MeshViewerController() }
    val motion = remember { WorldMotion() }
    var sceneIndex by rememberSaveable { mutableIntStateOf(0) }
    var reduceMotion by rememberSaveable { mutableStateOf(true) }
    // Match Android's animation-off accessibility preference; never override it.
    var systemReduced by remember(context) { mutableStateOf(!ValueAnimator.areAnimatorsEnabled()) }
    var active by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var fromMesh by remember { mutableStateOf(false) }
    var fromLocal by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    // Never automatically enable the optional renderer, even across a recreation.
    var projectMEnabled by remember { mutableStateOf(false) }
    var projectMFrame by remember { mutableStateOf<Bitmap?>(null) }
    var projectMFailed by remember { mutableStateOf(false) }
    var demoLeft by rememberSaveable { mutableFloatStateOf(.65f) }
    var demoRight by rememberSaveable { mutableFloatStateOf(.35f) }
    var code by remember { mutableStateOf("") }
    var viewerState by remember { mutableStateOf(MeshViewerController.State.IDLE) }
    var envelope by remember { mutableStateOf(WorldEnvelope.silence()) }
    var frame by remember { mutableStateOf(motion.reset()) }
    val scene = WorldGeometry.Scene.values()[sceneIndex.coerceIn(0, 2)]
    val showProjectM = projectMEnabled && fromLocal && active && !paused
    val reduced = reduceMotion || systemReduced

    fun clear(disconnect: Boolean = true) {
        if (disconnect) viewer.stop()
        code = ""
        viewerState = viewer.state()
        envelope = WorldEnvelope.silence()
        frame = motion.reset()
        projectMFrame = null
    }
    fun leave() {
        clear()
        onDismiss()
    }

    BackHandler { leave() }
    DisposableEffect(lifecycle, viewer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                    systemReduced = !ValueAnimator.areAnimatorsEnabled()
                    active = true
                }
                Lifecycle.Event.ON_STOP -> {
                    active = false
                    paused = true
                    clear()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            viewer.close()
            motion.reset()
        }
    }

    DisposableEffect(active, paused, fromLocal) {
        StereoVisualPreview.setRequested(active && !paused && fromLocal)
        onDispose { StereoVisualPreview.setRequested(false) }
    }

    // One slow update loop, regardless of scene type or source. No animation clock or
    // external capture is started. The mesh controller clears expired visual data.
    LaunchedEffect(active, paused, fromMesh, fromLocal, reduced, viewer) {
        if (!active || paused) return@LaunchedEffect
        while (true) {
            systemReduced = !ValueAnimator.areAnimatorsEnabled()
            viewerState = viewer.state()
            envelope = if (fromMesh) {
                if (viewerState == MeshViewerController.State.CONNECTED) WorldEnvelope.mono(viewer.preview())
                else WorldEnvelope.silence()
            } else if (fromLocal) {
                val levels = localVisuals()
                if (levels.isEmpty()) WorldEnvelope.silence()
                else StereoVisualPreview.current(SystemClock.elapsedRealtime()) ?: WorldEnvelope.mono(MeshLocalHost.visualBands(levels))
            } else WorldEnvelope.sample(demoLeft, demoRight)
            frame = motion.update(envelope, SystemClock.elapsedRealtime(), reduceMotion || systemReduced)
            delay(WorldMotion.MIN_INTERVAL_MS)
        }
    }

    // The JNI worker owns the offscreen EGL context and always releases it on
    // cancellation, including when the app is backgrounded or the source changes.
    LaunchedEffect(showProjectM, reduced) {
        projectMFrame = null
        projectMFailed = false
        if (!showProjectM) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val engine = ProjectMPreview.open()
            if (engine == null) {
                withContext(Dispatchers.Main) { projectMFailed = true }
                return@withContext
            }
            try {
                do {
                    val energy = if (reduced) 0f else envelope.energy()
                    val pixels = engine.render(energy)
                    if (pixels == null) {
                        withContext(Dispatchers.Main) { projectMFailed = true; projectMFrame = null }
                        break
                    }
                    val bitmap = Bitmap.createBitmap(pixels, ProjectMPreview.WIDTH, ProjectMPreview.HEIGHT, Bitmap.Config.ARGB_8888)
                    withContext(Dispatchers.Main) { projectMFrame = bitmap }
                    if (reduced) break
                    delay(WorldMotion.MIN_INTERVAL_MS)
                } while (true)
            } finally { engine.close() }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlyphixBackButton(onClick = { leave() })
            Column {
                Text("Worlds", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Explore visual space", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        MockupCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(if (showProjectM && projectMFrame != null) "projectM" else worldTitle(scene), style = MaterialTheme.typography.titleLarge)
                    Text(if (showProjectM && projectMFrame != null) "Gentle visual-envelope preview" else worldDescription(scene), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(if (paused) "PAUSED" else if (reduced) "STILL" else "GENTLE", style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(12.dp))
            val nativeFrame = if (showProjectM) projectMFrame else null
            if (nativeFrame != null) {
                Image(
                    bitmap = nativeFrame.asImageBitmap(),
                    contentDescription = "Dim projectM screen-only preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(144.dp).clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF151B22))
                )
            } else WorldCanvas(scene, frame)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WorldGeometry.Scene.values().forEachIndexed { index, item ->
                    FilterChip(
                        selected = !showProjectM && sceneIndex == index,
                        onClick = { sceneIndex = index; projectMEnabled = false },
                        label = { Text(worldTitle(item)) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = {
                if (paused) {
                    paused = false
                } else {
                    paused = true
                    clear()
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(if (paused) "Resume preview" else "Stop preview") }
        }

        MockupCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Reduced motion", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (systemReduced) "Enabled by the system animation-off setting."
                        else "Keep the composition still. Gentle preview stays dim and never controls physical lights.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = reduced,
                    enabled = !systemReduced,
                    onCheckedChange = {
                        reduceMotion = it
                        if (it) frame = motion.reset()
                    }
                )
            }
        }

        MockupCard {
            Text("Visual source", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !fromMesh && !fromLocal, onClick = { clear(); fromMesh = false; fromLocal = false; projectMEnabled = false; paused = false }, label = { Text("Reference") })
                FilterChip(selected = fromLocal, onClick = { clear(); fromMesh = false; fromLocal = true; projectMEnabled = false; paused = false }, label = { Text("Capture") })
                FilterChip(selected = fromMesh, onClick = { clear(); fromMesh = true; fromLocal = false; projectMEnabled = false; paused = false }, label = { Text("Live Mesh") })
            }
            Spacer(Modifier.height(8.dp))
            if (fromLocal) {
                Text("Existing capture", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                FilterChip(
                    selected = projectMEnabled,
                    onClick = { projectMEnabled = !projectMEnabled; projectMFrame = null },
                    label = { Text("Optional projectM") }
                )
                Text(
                    when {
                        projectMEnabled && projectMFailed -> "Native projectM unavailable on this build or device. Showing the normal Worlds renderer."
                        projectMEnabled && projectMFrame == null -> "Preparing optional screen-only renderer…"
                        projectMEnabled -> "ProjectM preset · existing visual levels adjust dim brightness only. No raw audio, recording or light output."
                        else -> "Optional projectM preset preview. Available in native-enabled builds; otherwise normal Worlds is used."
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                Text("Uses already-computed visual levels. Start the regular visualizer first; silence is shown when capture stops. Real stereo is available only when the integrated SimpMusic source supplies two channels; other sources remain centred mono.", style = MaterialTheme.typography.bodySmall)
            } else if (!fromMesh) {
                Text("Static stereo reference", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Adjust two independent visual lanes to explore spatial balance. This reference neither captures nor plays audio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text("Left reference", style = MaterialTheme.typography.labelLarge)
                Slider(value = demoLeft.coerceIn(0f,1f), onValueChange = { demoLeft = it },
                    modifier = Modifier.semantics { contentDescription = "Left visual reference" }, valueRange = 0f..1f)
                Text("Right reference", style = MaterialTheme.typography.labelLarge)
                Slider(value = demoRight.coerceIn(0f,1f), onValueChange = { demoRight = it },
                    modifier = Modifier.semantics { contentDescription = "Right visual reference" }, valueRange = 0f..1f)
            } else {
                val connecting = viewerState == MeshViewerController.State.CONNECTING ||
                    viewerState == MeshViewerController.State.CALIBRATING
                val connected = viewerState == MeshViewerController.State.CONNECTED
                Text("Paired visual stream", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Use a fresh private invitation from a trusted Live Mesh host. The same host can be shared by multiple viewers. Mesh v1 supplies centred mono visual levels, not stereo or recordings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = code, onValueChange = { code = it.take(180) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Private pairing code") },
                    singleLine = true,
                    enabled = !connecting && !connected,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = code.isNotBlank() && !connecting && !connected,
                        onClick = {
                            paused = false
                            viewer.start(code.trim())
                            code = ""
                            viewerState = viewer.state()
                            frame = motion.reset()
                        }
                    ) { Text("Pair & view") }
                    OutlinedButton(enabled = connecting || connected, onClick = { clear() }) { Text("Disconnect") }
                }
                Spacer(Modifier.height(8.dp))
                Text(when (viewerState) {
                    MeshViewerController.State.IDLE -> "Not paired"
                    MeshViewerController.State.CONNECTING -> "Checking the host identity…"
                    MeshViewerController.State.CALIBRATING -> "Synchronising clocks…"
                    MeshViewerController.State.CONNECTED -> "Paired · screen-only visual stream"
                    MeshViewerController.State.DISCONNECTED -> "Disconnected"
                    MeshViewerController.State.ERROR -> "Pairing failed. Ask the host for a new code."
                }, style = MaterialTheme.typography.bodySmall)
            }
        }

        MockupCard {
            Text("Spatial balance", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val balance = envelope.balance()
            Text(
                if (paused) "Preview stopped" else if (!envelope.isStereo()) "Centred · mono source" else
                    when {
                        abs(balance) < .05f -> "Centred"
                        balance < 0f -> "${(abs(balance) * 100).roundToInt()}% left"
                        else -> "${(balance * 100).roundToInt()}% right"
                    },
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                if (!envelope.isStereo()) "Independent stereo lanes are unavailable in this source."
                else if (fromLocal) "Real independent left and right visual bands · local only"
                else "Two independent reference lanes · no sound",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("L  ${(envelope.leftLevel() * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                Text("R  ${(envelope.rightLevel() * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
            }
        }

        Text(
            "Worlds only draws this preview. It never turns on physical lights. Stop preview if movement is uncomfortable.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
    }
}

private fun worldTitle(scene: WorldGeometry.Scene) = when(scene) {
    WorldGeometry.Scene.ORBITAL -> "Orbital"
    WorldGeometry.Scene.TERRAIN -> "Terrain"
    WorldGeometry.Scene.PRISM -> "Prism"
}
private fun worldDescription(scene: WorldGeometry.Scene) = when(scene) {
    WorldGeometry.Scene.ORBITAL -> "Three projected orbits"
    WorldGeometry.Scene.TERRAIN -> "A signal-shaped landscape"
    WorldGeometry.Scene.PRISM -> "Geometric depth"
}

/**
 * All colours, widths, shapes count and background stay constant. Only bounded geometric
 * positions vary. The canvas is a small part of the screen and never flashes in response
 * to envelope amplitude.
 */
@Composable
private fun WorldCanvas(scene: WorldGeometry.Scene, frame: WorldMotion.Frame) {
    val lines = remember(scene, frame) { WorldGeometry.build(scene, frame) }
    val palette = listOf(Color(0xFF536C70), Color(0xFF688783), Color(0xFF526D8A))
    Canvas(
        Modifier.fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF151B22))
            .semantics { contentDescription = "${worldTitle(scene)} procedural visual scene" }
    ) {
        val side = minOf(size.width, size.height) * 1.03f
        val ox = (size.width-side)/2
        val oy = (size.height-side)/2
        fun p(point: WorldGeometry.Point) = Offset(ox + point.x*side, oy + point.y*side)
        val grid = Color(0xFF243039)
        repeat(5) { i ->
            val y = size.height * (.10f + i*.20f)
            drawLine(grid, Offset(size.width*.12f,y),Offset(size.width*.88f,y),strokeWidth = .7.dp.toPx())
        }
        repeat(5) { i ->
            val x = size.width * (.14f + i*.18f)
            drawLine(grid, Offset(x,size.height*.10f),Offset(x,size.height*.90f),strokeWidth = .7.dp.toPx())
        }
        lines.forEach { line ->
            drawLine(palette[line.layer], p(line.from),p(line.to),strokeWidth = 1.4.dp.toPx())
        }
        drawCircle(Color(0xFF40515B),radius = 3.dp.toPx(),center = Offset(size.width*.5f,size.height*.10f))
    }
}
