package com.glyphix.app.ui.PrimaryScreens

import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.glyphix.app.logic.studio.LightTimeline
import com.glyphix.app.logic.studio.StudioDraftAutosave
import com.glyphix.app.logic.studio.StudioDraftStore
import com.glyphix.app.logic.studio.StudioEditor
import com.glyphix.app.logic.studio.StudioProject
import com.glyphix.app.logic.studio.StudioProjectCodec
import com.glyphix.app.ui.MockupCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

/** Settings entry point. The latest valid draft is restored from private, no-backup storage. */
@Composable
internal fun StudioPreviewCard() {
    var opened by remember { mutableStateOf(false) }
    MockupCard {
        Text("Studio", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text("Design a visual show with editable channels, keyframes and a safe on-screen preview. Save and open visual-only project files.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        Button(onClick = { opened = true }) { Text("Open Studio") }
    }
    if (opened) {
        Dialog(
            onDismissRequest = { opened = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize().systemBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Glyphix Studio", style = MaterialTheme.typography.headlineSmall)
                        TextButton(onClick = { opened = false }) { Text("Close") }
                    }
                    HorizontalDivider()
                    StudioDraftHost(Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}

/** Alternative standalone navigation destination; does not activate any physical lights or sound. */
@Composable
internal fun StudioScreen(modifier: Modifier = Modifier) {
    StudioDraftHost(modifier)
}

/** The process uses one writer, even when the editor closes and reopens during a pending save. */
private object StudioDrafts {
    private var instance: StudioDraftAutosave? = null

    @Synchronized
    fun get(context: Context): StudioDraftAutosave =
        instance ?: StudioDraftAutosave(StudioDraftStore(context.applicationContext.noBackupFilesDir)).also {
            instance = it
        }
}

@Composable
private fun StudioDraftHost(modifier: Modifier) {
    val context = LocalContext.current
    val autosave = remember(context.applicationContext) { StudioDrafts.get(context) }
    var editor by remember(autosave) { mutableStateOf<StudioEditor?>(null) }
    var restoreStatus by remember { mutableStateOf("Private draft autosave ready. Save creates a portable project file.") }
    var restoreError by remember { mutableStateOf(false) }
    LaunchedEffect(autosave) {
        try {
            val restored = withContext(Dispatchers.IO) { autosave.restore().get() }
            if (restored != null) {
                editor = StudioEditor(restored)
                restoreStatus = "Latest local draft restored. Save to create a portable project file."
            } else editor = StudioEditor()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            restoreStatus = "Could not restore the previous draft. It has not been overwritten. Your next valid edit will start a new local draft."
            restoreError = true
            editor = StudioEditor()
        }
    }
    val readyEditor = editor
    if (readyEditor == null) {
        Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Opening Studio…")
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    } else {
        StudioEditorContent(readyEditor, modifier, autosave, restoreStatus, restoreError)
    }
}

@Composable
private fun StudioEditorContent(
    editor: StudioEditor,
    modifier: Modifier,
    autosave: StudioDraftAutosave,
    restoreStatus: String,
    restoreError: Boolean
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var project by remember(editor) { mutableStateOf(editor.project()) }
    var selectedZone by remember(editor) { mutableStateOf(project.timeline().tracks().firstOrNull()?.zone ?: "") }
    var cursor by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(restoreStatus) }
    var error by remember { mutableStateOf(restoreError) }
    var draftState by remember(autosave) { mutableStateOf(autosave.state()) }
    var busy by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<StudioProject?>(null) }
    var pendingImport by remember { mutableStateOf<StudioProject?>(null) }
    var title by remember(project) { mutableStateOf(project.title()) }
    var creator by remember(project) { mutableStateOf(project.creator()) }
    var duration by remember(project) { mutableStateOf(project.timeline().durationMs().toString()) }
    var channelName by remember(selectedZone) { mutableStateOf(selectedZone) }
    var newChannel by remember { mutableStateOf("") }
    var keyTime by remember { mutableStateOf("0") }
    var keyValue by remember { mutableFloatStateOf(.5f) }
    var editingKey by remember { mutableStateOf<Long?>(null) }
    var page by remember { mutableIntStateOf(0) }
    var previewPage by remember { mutableIntStateOf(0) }
    var confirmNew by remember { mutableStateOf(false) }

    fun notice(message: String, isError: Boolean = false) { status = message; error = isError }
    fun clearKeySelection() { editingKey = null; keyTime = cursor.toString(); page = 0 }
    fun syncProject() {
        project = editor.project()
        val timeline = project.timeline()
        cursor = cursor.coerceIn(0L, timeline.durationMs())
        if (timeline.tracks().none { it.zone == selectedZone })
            selectedZone = timeline.tracks().firstOrNull()?.zone.orEmpty()
        clearKeySelection()
        previewPage = previewPage.coerceIn(0, ((timeline.tracks().size - 1).coerceAtLeast(0)) / 8)
    }
    fun edit(success: String, action: () -> Unit) {
        playing = false
        try {
            action()
            syncProject()
            autosave.submit(project)
            draftState = autosave.state()
            notice(success)
        } catch (_: IllegalArgumentException) {
            notice("Edit rejected. Check your values, channel names, timeline length and duplicate keyframe times.", true)
        }
    }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            playing = false
            busy = true
            scope.launch {
                try {
                    val read = withContext(Dispatchers.IO) {
                        val input = context.contentResolver.openInputStream(uri)
                            ?: throw IllegalArgumentException("Cannot open file")
                        input.use { StudioProjectCodec.read(it) }
                    }
                    pendingImport = read
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    notice("Cannot open this project. The file may be invalid, too large or unsupported. Your draft was not changed.", true)
                } finally { busy = false }
            }
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val snapshot = pendingExport
        pendingExport = null
        if (uri != null && snapshot != null) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val bytes = StudioProjectCodec.encode(snapshot)
                        val stream = context.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IllegalArgumentException("Cannot write file")
                        stream.use { it.write(bytes) }
                    }
                    notice("Project saved. Share this .glyphixshow file through your file manager.")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    notice("The project could not be saved. Check the destination and try again.", true)
                } finally { busy = false }
            }
        }
    }

    val timeline = project.timeline()
    val tracks = timeline.tracks()
    val selected = tracks.firstOrNull { it.zone == selectedZone }
    val durationMs = timeline.durationMs()
    val keys = selected?.keyframes().orEmpty()

    DisposableEffect(owner, autosave) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                playing = false
                autosave.flush()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            playing = false
            autosave.flush()
        }
    }
    LaunchedEffect(autosave) {
        while (true) {
            draftState = autosave.state()
            delay(300)
        }
    }
    LaunchedEffect(playing, project) {
        if (!playing) return@LaunchedEffect
        val start = SystemClock.elapsedRealtime() - cursor
        while (playing) {
            delay(500)
            cursor = (SystemClock.elapsedRealtime() - start).coerceIn(0, durationMs)
            if (cursor >= durationMs) { playing = false; break }
        }
    }

    if (confirmNew) {
        AlertDialog(
            onDismissRequest = { confirmNew = false },
            title = { Text("New show?") },
            text = { Text("This replaces the current local draft with a new example. Save a portable copy first if you want to keep both. You can also undo this change during this session.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmNew = false
                    edit("Created a new draft.") { editor.replace(StudioEditor.example()) }
                    cursor = 0
                    clearKeySelection()
                }) { Text("New show") }
            },
            dismissButton = { TextButton(onClick = { confirmNew = false }) { Text("Cancel") } }
        )
    }

    pendingImport?.let { imported ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Open imported project?") },
            text = {
                Text(imported.title() + "\nCreator credit: " +
                    imported.creator().ifBlank { "Not supplied" } + "\n" +
                    imported.timeline().tracks().size + " channels.\n\nCreator credit is self-reported, not verified. Only visual data will be opened.")
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    edit("Project opened.") { editor.replace(imported) }
                    cursor = 0
                    clearKeySelection()
                }) { Text("Open") }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } }
        )
    }

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Studio workspace", style = MaterialTheme.typography.titleLarge)
        Text("Create a visual timeline, independent of music playback. Preview is low-refresh and screen-only; it never changes the torch, Glyph LEDs or connected lights.", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = { playing = false; confirmNew = true }) { Text("New") }
            OutlinedButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = {
                playing = false
                try { importPicker.launch(arrayOf("*/*")) }
                catch (_: Exception) { notice("File picker unavailable.", true) }
            }) { Text("Open") }
            Button(modifier = Modifier.weight(1f), enabled = !busy, onClick = {
                playing = false
                pendingExport = editor.project()
                try { exportPicker.launch("Glyphix-Show.glyphixshow") }
                catch (_: Exception) { pendingExport = null; notice("File picker unavailable.", true) }
            }) { Text("Save") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(modifier = Modifier.weight(1f), enabled = editor.canUndo() && !busy, onClick = {
                edit("Last edit undone.") { editor.undo() }
            }) { Text("Undo") }
            OutlinedButton(modifier = Modifier.weight(1f), enabled = editor.canRedo() && !busy, onClick = {
                edit("Edit restored.") { editor.redo() }
            }) { Text("Redo") }
        }
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        val draftLabel = when (draftState) {
            StudioDraftAutosave.State.IDLE -> "Private autosave ready"
            StudioDraftAutosave.State.PENDING -> "Draft changes pending…"
            StudioDraftAutosave.State.SAVING -> "Saving local draft…"
            StudioDraftAutosave.State.SAVED -> "Local draft saved"
            StudioDraftAutosave.State.FAILED -> "Local autosave failed. Your draft is still in memory; save a file or retry."
        }
        Text(draftLabel, style = MaterialTheme.typography.bodySmall,
            color = if (draftState == StudioDraftAutosave.State.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        if (draftState == StudioDraftAutosave.State.FAILED) {
            OutlinedButton(onClick = { autosave.flush(); draftState = autosave.state() }) { Text("Retry autosave") }
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant
        ) {
            Text(
                status,
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        MockupCard {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Project information", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    title, { title = it.take(StudioProject.MAX_TEXT_BYTES) }, Modifier.fillMaxWidth(),
                    label = { Text("Show title") }, singleLine = true, enabled = !busy
                )
                OutlinedTextField(
                    creator, { creator = it.take(StudioProject.MAX_TEXT_BYTES) }, Modifier.fillMaxWidth(),
                    label = { Text("Creator credit (optional)") }, singleLine = true, enabled = !busy
                )
                Text("Credit travels in the file. It is not a verified account identity.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(enabled = !busy, onClick = {
                    edit("Project information updated.") { editor.metadata(title, creator) }
                }) { Text("Apply details") }
                OutlinedTextField(
                    duration, { duration = it.filter(Char::isDigit).take(7) }, Modifier.fillMaxWidth(),
                    label = { Text("Duration (milliseconds)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = !busy
                )
                Text("Up to 2 hours. A shorter duration cannot remove existing keyframes.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(enabled = !busy, onClick = {
                    edit("Timeline duration updated.") { editor.duration(duration.toLongOrNull() ?: 0L) }
                }) { Text("Apply duration") }
            }
        }

        MockupCard {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Visual preview", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = tracks.isNotEmpty() && !busy, onClick = {
                        if (playing) playing = false
                        else { if (cursor >= durationMs) cursor = 0; playing = true }
                    }) { Text(if (playing) "Pause" else "Preview") }
                    OutlinedButton(onClick = { playing = false; cursor = 0 }) { Text("Reset playhead") }
                    Text("${cursor} ms", style = MaterialTheme.typography.labelLarge)
                }
                Slider(
                    value = cursor.toFloat(),
                    onValueChange = { playing = false; cursor = it.roundToLong().coerceIn(0, durationMs) },
                    valueRange = 0f..durationMs.toFloat(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Screen-only meters · 2 Hz playback update", style = MaterialTheme.typography.bodySmall)
                if (tracks.isEmpty()) Text("Add a channel to preview.")
                val visible = tracks.drop(previewPage * 8).take(8)
                for (track in visible) {
                    val value = if (cursor < durationMs) track.valueAt(cursor) else 0f
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(track.zone.take(16), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(104.dp), maxLines = 1)
                        Box(Modifier.weight(1f).height(8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp))) {
                            Box(Modifier.fillMaxWidth(value.coerceIn(0f,1f) * .3f).fillMaxHeight().background(
                                MaterialTheme.colorScheme.secondary.copy(alpha = .55f), RoundedCornerShape(4.dp)
                            ))
                        }
                        Text("${(value * 100).roundToLong()}%", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp))
                    }
                }
                if (tracks.size > 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = previewPage > 0, onClick = { previewPage-- }) { Text("Previous") }
                        Text("${previewPage + 1} / ${(tracks.size + 7) / 8}", style = MaterialTheme.typography.labelMedium)
                        TextButton(enabled = (previewPage + 1) * 8 < tracks.size, onClick = { previewPage++ }) { Text("Next") }
                    }
                }
            }
        }

        StudioMeshShowCard(project)

        MockupCard {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Channels • ${tracks.size}/${LightTimeline.MAX_TRACKS}", style = MaterialTheme.typography.titleMedium)
                if (tracks.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tracks.forEach { track ->
                            FilterChip(
                                selected = selectedZone == track.zone,
                                onClick = { playing = false; selectedZone = track.zone; clearKeySelection() },
                                label = { Text(track.zone) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    newChannel, { newChannel = it.take(48) }, Modifier.fillMaxWidth(),
                    label = { Text("New channel name") }, singleLine = true, enabled = !busy
                )
                Text("Use letters, numbers, underscores or hyphens.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(enabled = newChannel.isNotBlank() && tracks.size < LightTimeline.MAX_TRACKS && !busy, onClick = {
                    val name = newChannel.trim()
                    edit("Channel added.") { editor.addTrack(name); selectedZone = name; newChannel = "" }
                }) { Text("Add channel") }
                if (selected != null) {
                    OutlinedTextField(channelName, { channelName = it.take(48) }, Modifier.fillMaxWidth(),
                        label = { Text("Rename selected channel") }, singleLine = true, enabled = !busy)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = channelName.isNotBlank() && !busy, onClick = {
                            val name = channelName.trim()
                            edit("Channel renamed.") { editor.renameTrack(selected.zone, name); selectedZone = name }
                        }) { Text("Rename") }
                        TextButton(enabled = !busy, onClick = {
                            edit("Channel removed. Undo to restore it.") { editor.removeTrack(selected.zone) }
                        }) { Text("Remove") }
                    }
                }
            }
        }

        if (selected != null) MockupCard {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Timeline • ${selected.zone}", style = MaterialTheme.typography.titleMedium)
                Text("Tap the lane to scrub. Dots mark individual keyframes in shorter tracks; longer tracks use a sampled curve.", style = MaterialTheme.typography.bodySmall)
                StudioTimelineLane(selected, durationMs, cursor) { at ->
                    playing = false
                    cursor = at
                    editingKey = null
                    keyTime = at.toString()
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("0 ms", style = MaterialTheme.typography.labelSmall)
                    Text("$durationMs ms", style = MaterialTheme.typography.labelSmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (editingKey == null) "New / update key" else "Edit key at ${editingKey} ms", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = { editingKey = null; keyTime = cursor.toString(); keyValue = selected.valueAt(cursor) }) { Text("At playhead") }
                }
                OutlinedTextField(
                    keyTime, { keyTime = it.filter(Char::isDigit).take(7) }, Modifier.fillMaxWidth(),
                    label = { Text("Keyframe time (milliseconds)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = !busy
                )
                Text("Visual level ${(keyValue * 100).roundToLong()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = keyValue, onValueChange = { keyValue = it }, valueRange = 0f..1f, enabled = !busy)
                Button(enabled = !busy, onClick = {
                    val from = editingKey
                    val at = keyTime.toLongOrNull() ?: -1
                    edit("Keyframe saved.") {
                        if (from != null) editor.moveKey(selected.zone, from, at, keyValue)
                        else editor.putKey(selected.zone, at, keyValue)
                        cursor = at
                    }
                }) { Text(if (editingKey == null) "Add / update keyframe" else "Save keyframe") }
                Text("${keys.size} keyframes", style = MaterialTheme.typography.titleSmall)
                if (keys.isEmpty()) Text("No keyframes yet.", style = MaterialTheme.typography.bodySmall)
                keys.drop(page * 10).take(10).forEach { key ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${key.atMs} ms · ${(key.intensity * 100).roundToLong()}%", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(enabled = !busy, onClick = {
                            playing = false
                            editingKey = key.atMs
                            keyTime = key.atMs.toString()
                            keyValue = key.intensity
                            cursor = key.atMs
                        }) { Text("Edit") }
                        TextButton(enabled = !busy, onClick = {
                            edit("Keyframe removed. Undo to restore it.") { editor.removeKey(selected.zone, key.atMs) }
                        }) { Text("Remove") }
                    }
                }
                if (keys.size > 10) Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = page > 0, onClick = { page-- }) { Text("Previous") }
                    Text("${page + 1} / ${(keys.size + 9) / 10}", style = MaterialTheme.typography.labelMedium)
                    TextButton(enabled = (page + 1) * 10 < keys.size, onClick = { page++ }) { Text("Next") }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun StudioTimelineLane(track: LightTimeline.Track, durationMs: Long, cursor: Long, onSeek: (Long) -> Unit) {
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = .14f)
    val wave = MaterialTheme.colorScheme.primary.copy(alpha = .72f)
    val playhead = MaterialTheme.colorScheme.secondary
    val background = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .5f)
    val latestOnSeek by rememberUpdatedState(onSeek)
    Canvas(Modifier.fillMaxWidth().height(100.dp)
        .pointerInput(durationMs) {
            detectTapGestures { point ->
                latestOnSeek((point.x / size.width.coerceAtLeast(1) * durationMs).roundToLong().coerceIn(0L, durationMs))
            }
        }
    ) {
        drawRect(background)
        for (i in 0..4) {
            val x = size.width * i / 4f
            val y = size.height * i / 4f
            drawLine(grid, Offset(x, 0f), Offset(x, size.height))
            drawLine(grid, Offset(0f, y), Offset(size.width, y))
        }
        val pad = 7.dp.toPx()
        fun x(at: Long): Float = size.width * (at.toDouble() / durationMs).toFloat()
        fun y(value: Float): Float = pad + (size.height - 2 * pad).coerceAtLeast(1f) * (1f - value)
        val path = Path()
        val keys = track.keyframes()
        path.moveTo(0f, y(0f))
        if (keys.size <= 180) {
            if (keys.isNotEmpty()) path.lineTo(x(keys.first().atMs), y(0f))
            keys.forEach { key ->
                path.lineTo(x(key.atMs), y(key.intensity))
                drawCircle(wave, radius = 3.dp.toPx(), center = Offset(x(key.atMs), y(key.intensity)))
            }
            if (keys.isNotEmpty()) path.lineTo(size.width, y(keys.last().intensity))
            else path.lineTo(size.width, y(0f))
        } else {
            // Bounded draw work even when a file contains ten thousand keyframes.
            for (i in 0..180) {
                val at = (durationMs * i / 180)
                path.lineTo(x(at), y(track.valueAt(at)))
            }
        }
        drawPath(path, wave, style = Stroke(width = 2.dp.toPx()))
        drawLine(playhead, start = Offset(x(cursor), 0f), end = Offset(x(cursor), size.height), strokeWidth = 2.dp.toPx())
    }
}
