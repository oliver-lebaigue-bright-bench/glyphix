package com.glyphix.app.ui.PrimaryScreens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.glyphix.app.logic.localai.LocalAi
import com.glyphix.app.logic.localai.LocalAiPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Explicit experimental local text generation. Nothing runs until the user presses Ask. */
@Composable
fun LocalAiPanel(onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val supported = remember { LocalAi.supportedBuild() && LocalAi.compatibleArchitecture() }
    var imported by remember { mutableStateOf(LocalAi.imported(context)) }
    var prompt by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle) {
        val listener = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) job?.cancel() }
        lifecycle.addObserver(listener)
        onDispose { lifecycle.removeObserver(listener); job?.cancel() }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            // File picker grants access to the file the user selected, never the entire filesystem.
            busy = true
            job = scope.launch {
                status = "Verifying and importing…"
                try { LocalAi.importModel(context, uri); imported = true; status = "Verified model installed." }
                catch (cancelled: CancellationException) { status = "Import cancelled."; throw cancelled }
                catch (e: Exception) { status = e.message?.take(160) ?: "Model import failed." }
                finally { busy = false }
            }
        }
    }
    Dialog(onDismissRequest = { job?.cancel(); onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(12.dp), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.heightIn(max = 680.dp).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Local AI · Experimental", style = MaterialTheme.typography.titleLarge)
                Text("An optional small language model runs on your phone. It cannot access the internet, act on the device, or see your screen. Its answers may be wrong. No prompt or response is saved.")
                if (!supported) {
                    Text("The local inference runtime is not included in this build or the architecture is unsupported. Device commands still work independently.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (!imported) {
                    Text("Install the supported Qwen2 0.5B model (about 647 MB plus space for a temporary verified copy). Only the publisher's exact file is accepted. No model is downloaded automatically.")
                    TextButton(onClick = { uriHandler.openUri("https://huggingface.co/litert-community/Qwen2-0.5B-Instruct/blob/main/Qwen2_0.5B_Instruct.litertlm") }) { Text("Open model publisher") }
                    Button(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) { Text("Import downloaded model") }
                } else {
                    Text("Verified model installed · Qwen2 0.5B · CPU mode", style = MaterialTheme.typography.labelLarge)
                    OutlinedTextField(value = prompt, onValueChange = { prompt = it.take(LocalAiPolicy.MAX_INPUT) }, label = { Text("Ask a short question") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4, enabled = !busy)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy && LocalAiPolicy.validInput(prompt), onClick = {
                            val request = prompt
                            busy = true
                            answer = ""
                            job = scope.launch {
                                status = "Generating locally…"
                                try { answer = LocalAi.answer(context, request); status = "Generated on this device" }
                                catch (cancelled: CancellationException) { status = "Generation stopped."; throw cancelled }
                                catch (_: LinkageError) { status = "Native inference is unavailable on this device." }
                                catch (e: Exception) { status = e.message?.take(160) ?: "Local generation failed." }
                                finally { busy = false }
                            }
                        }) { Text("Ask") }
                        OutlinedButton(enabled = !busy, onClick = { confirmRemove = true }) { Text("Remove model") }
                    }
                    if (answer.isNotBlank()) Text(answer, style = MaterialTheme.typography.bodyLarge)
                }
                if (busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = { job?.cancel(); status = "Stopping…" }) { Text("Cancel") }
                }
                if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { job?.cancel(); onClose() }) { Text("Close") }
            }
        }
    }
    if (confirmRemove) AlertDialog(onDismissRequest = { confirmRemove = false }, title = { Text("Remove model?") }, text = { Text("This removes only the verified model copy and its local cache, not your original downloaded file.") }, confirmButton = {
        TextButton(onClick = {
            confirmRemove = false
            busy = true
            job = scope.launch {
                try { if (LocalAi.remove(context)) { imported = false; answer = ""; prompt = ""; status = "Local model removed." } else status = "Could not remove the model." }
                finally { busy = false }
            }
        }) { Text("Remove") }
    }, dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Keep") } })
}
