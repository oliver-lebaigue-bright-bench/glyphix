package com.glyphix.app.ui.PrimaryScreens

import android.appwidget.AppWidgetManager
import android.app.StatusBarManager
import android.graphics.drawable.Icon as AndroidIcon
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.glyphix.app.logic.device.DeviceReading
import com.glyphix.app.logic.device.DeviceSnapshot
import com.glyphix.app.ui.*
import com.glyphix.app.widget.EssentialsWidget
import com.glyphix.app.service.EssentialsTileService
import com.glyphix.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class SetupStep(val id: String, val title: String, val detail: String, val action: String)
private val setupSteps = listOf(
    SetupStep("display", "Make the display yours", "Refresh rate, colour and screen timeout", Settings.ACTION_DISPLAY_SETTINGS),
    SetupStep("notifications", "Choose what interrupts you", "Review notification preferences", Settings.ACTION_APP_NOTIFICATION_SETTINGS),
    SetupStep("battery", "Set up battery care", "Check charging and power-saving options", Settings.ACTION_BATTERY_SAVER_SETTINGS),
    SetupStep("security", "Review device security", "Screen lock and security options", Settings.ACTION_SECURITY_SETTINGS),
    SetupStep("update", "Check for system updates", "Open the Android system update screen", Settings.ACTION_SYSTEM_UPDATE_SETTINGS)
)

private fun openSettings(context: Context, action: String) {
    val intent = Intent(action).apply {
        if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    }
    try { context.startActivity(intent) }
    catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(context, "This settings page is not available on your device.", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, "Android has restricted this settings page.", Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun EssentialsScreen(active: Boolean, padding: PaddingValues, onNavigate: (Tab) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val preferences = remember { context.applicationContext.getSharedPreferences("glyphix_essentials", Context.MODE_PRIVATE) }
    var completed by remember { mutableStateOf(preferences.getStringSet("setup", emptySet())?.toSet().orEmpty().intersect(setupSteps.map { it.id }.toSet())) }
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var snapshot by remember { mutableStateOf<DeviceSnapshot?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var showTest by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(active, foreground, refresh) {
        if (!active || !foreground) return@LaunchedEffect
        while (true) {
            snapshot = withContext(Dispatchers.IO) { DeviceSnapshot.read(context) }
            delay(10_000)
        }
    }
    LaunchedEffect(active, foreground) { if (!active || !foreground) showTest = false }
    val data = snapshot
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        MockupCard {
            Text("YOUR DEVICE", style = MaterialTheme.typography.labelSmall, color = mockupSubtextColor(), letterSpacing = 2.sp)
            Spacer(Modifier.height(6.dp))
            Text(data?.name ?: "Reading your device…", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = mockupTextColor())
            Text(data?.let { "Android ${it.android} · Security patch ${it.securityPatch}" } ?: "Local information only", color = mockupSubtextColor(), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(12.dp))
            Text("${data?.batteryPercent?.takeIf { it >= 0 }?.let { "$it%" } ?: "—"}", fontSize = 46.sp, fontWeight = FontWeight.Bold, color = mockupTextColor())
            Text(data?.charging ?: "Battery status unavailable", color = mockupSubtextColor())
            data?.batteryPercent?.takeIf { it >= 0 }?.let { level ->
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { level / 100f }, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(10.dp))
            val temperature = data?.temperature?.let { "${it}°C" } ?: "Not reported"
            Text("Temperature $temperature · ${data?.condition ?: "Condition not reported"}", color = mockupSubtextColor(), style = MaterialTheme.typography.bodySmall)
            Text("Battery condition is reported by Android, not a measured health percentage.", style = MaterialTheme.typography.bodySmall, color = mockupSubtextColor())
            Text("Battery saver: ${when (data?.powerSaver) { true -> "On"; false -> "Off"; null -> "Not reported" }}", style = MaterialTheme.typography.bodySmall, color = mockupSubtextColor())
            TextButton(onClick = { openSettings(context, Settings.ACTION_BATTERY_SAVER_SETTINGS) }) { Text("Battery settings") }
        }
        MockupCard {
            HubHeading("At a glance")
            val storageTotal = data?.storageTotal ?: -1
            val storageFree = data?.storageAvailable ?: -1
            val memoryTotal = data?.memoryTotal ?: -1
            val memoryFree = data?.memoryAvailable ?: -1
            HubMetric("Internal storage", storageFree, storageTotal, context, Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            HubMetric("Memory available", memoryFree, memoryTotal, context, null)
            HubLine("Display mode", data?.displayMode ?: "Not reported")
            HubLine("Connection", data?.network ?: "Not reported")
            HubLine("Glyph compatibility", data?.glyphSupport ?: "Checking model")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { refresh++ }) { Text("Refresh") }
                OutlinedButton(enabled = data != null, onClick = {
                    val d = data ?: return@OutlinedButton
                    // Deliberately omit serials, identifiers, accounts, location and network names.
                    val report = "Glyphix device report\n${d.name}\nAndroid ${d.android}\nSecurity patch ${d.securityPatch}\nBattery ${if (d.batteryPercent >= 0) "${d.batteryPercent}%" else "unknown"} (${d.charging})\nReported condition: ${d.condition}\nFree internal storage: ${formatSize(context, d.storageAvailable)}\nDisplay: ${d.displayMode}\nGlyph support: ${d.glyphSupport}"
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Glyphix device report", report))
                    Toast.makeText(context, "Device report copied; no identifiers included.", Toast.LENGTH_SHORT).show()
                }) { Text("Copy report") }
            }
        }
        MockupCard {
            HubHeading("Quick controls")
            HubAction(Icons.Rounded.Wifi, "Network & internet", "Wi-Fi, mobile data and VPN") { openSettings(context, Settings.ACTION_WIRELESS_SETTINGS) }
            HubAction(Icons.Rounded.Brightness6, "Display", "Brightness, refresh rate and appearance") { openSettings(context, Settings.ACTION_DISPLAY_SETTINGS) }
            HubAction(Icons.Rounded.Notifications, "Notifications", "Control Glyphix notifications") { openSettings(context, Settings.ACTION_APP_NOTIFICATION_SETTINGS) }
            HubAction(Icons.Rounded.DoNotDisturbOn, "Sound & focus", "Open Android sound and Do Not Disturb options") { openSettings(context, Settings.ACTION_SOUND_SETTINGS) }
            HubAction(Icons.Rounded.Security, "Security", "Lock screen and Android security") { openSettings(context, Settings.ACTION_SECURITY_SETTINGS) }
            HubAction(Icons.Rounded.Storage, "Storage", "Review files and installed-app storage") { openSettings(context, Settings.ACTION_INTERNAL_STORAGE_SETTINGS) }
            HubAction(Icons.Rounded.AccessibilityNew, "Accessibility", "Display, hearing and interaction options") { openSettings(context, Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        }
        MockupCard {
            HubHeading("Make it yours")
            Text("${completed.size} of ${setupSteps.size} reviewed · your checklist stays on this device", color = mockupSubtextColor(), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { completed.size.toFloat() / setupSteps.size }, modifier = Modifier.fillMaxWidth())
            setupSteps.forEach { step ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = step.id in completed, onCheckedChange = { checked ->
                        completed = if (checked) completed + step.id else completed - step.id
                        preferences.edit().putStringSet("setup", completed.toSet()).apply()
                    })
                    Column(Modifier.weight(1f).clickable { openSettings(context, step.action) }.padding(vertical = 8.dp)) {
                        Text(step.title, color = mockupTextColor(), fontWeight = FontWeight.Medium)
                        Text(step.detail, color = mockupSubtextColor(), style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { openSettings(context, step.action) }) { Icon(Icons.Rounded.ChevronRight, "Open ${step.title}") }
                }
            }
            Text("Review steps yourself; a tick is your record, not a claim that the system setting changed.", style = MaterialTheme.typography.bodySmall, color = mockupSubtextColor())
        }
        MockupCard {
            HubHeading("Built into your day")
            HubAction(Icons.Rounded.Widgets, "Home-screen widget", "Pin the last-reported battery level and hub shortcut") {
                val manager = AppWidgetManager.getInstance(context)
                if (Build.VERSION.SDK_INT >= 26 && manager.isRequestPinAppWidgetSupported) {
                    val requested = runCatching { manager.requestPinAppWidget(ComponentName(context, EssentialsWidget::class.java), null, null) }.getOrDefault(false)
                    if (!requested) Toast.makeText(context, "Add Glyphix Essentials from your launcher widgets.", Toast.LENGTH_LONG).show()
                } else Toast.makeText(context, "Long-press your home screen, choose Widgets and add Glyphix Essentials.", Toast.LENGTH_LONG).show()
            }
            HubAction(Icons.Rounded.Tune, "Quick Settings tile", "Open your dashboard from Android's shade") {
                if (Build.VERSION.SDK_INT >= 33) {
                    val statusBar = context.getSystemService(StatusBarManager::class.java)
                    val requested = runCatching {
                        requireNotNull(statusBar).requestAddTileService(
                            ComponentName(context, EssentialsTileService::class.java), "Glyphix Device",
                            AndroidIcon.createWithResource(context, R.drawable.ic_phone), context.mainExecutor
                        ) { result ->
                            val message = when (result) {
                                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Glyphix Device tile added"
                                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Glyphix Device tile already present"
                                else -> "You can add Glyphix Device in Quick Settings edit mode."
                            }
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        }
                    }.isSuccess
                    if (!requested) Toast.makeText(context, "Edit your Quick Settings tiles to add Glyphix Device.", Toast.LENGTH_LONG).show()
                } else Toast.makeText(context, "Edit your Quick Settings tiles to add Glyphix Device.", Toast.LENGTH_LONG).show()
            }
            HubAction(Icons.Rounded.Smartphone, "Display and touch check", "Manual static screen colours and touch targets") { showTest = true }
            HubAction(Icons.Rounded.Home, "Glyphix Home", "Preview and optionally choose Glyphix as your Android launcher") { context.startActivity(Intent(context, com.glyphix.app.ui.launcher.GlyphixLauncherActivity::class.java)) }
            HubAction(Icons.Rounded.Psychology, "Glyphix Assistant", "Local device commands and optional Android assistant role") { context.startActivity(Intent(context, com.glyphix.app.ui.assistant.GlyphixAssistantActivity::class.java)) }
            HubAction(Icons.Rounded.AutoAwesome, "Local AI (experimental)", "Optional on-device text model, no account required") { context.startActivity(Intent(context, com.glyphix.app.ui.assistant.GlyphixLocalAiActivity::class.java)) }
            HubAction(Icons.Rounded.GraphicEq, "Visualizer", "Everything from Glyphix 2") { onNavigate(Tab.Audio) }
        }
        Text("Only this screen refreshes device readings, while visible. No new location, account, accessibility or background permissions.", color = mockupSubtextColor(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp))
    }
    if (showTest) EssentialsDisplayCheck { showTest = false }
}

private fun formatSize(context: Context, bytes: Long) = if (bytes >= 0) Formatter.formatFileSize(context, bytes) else "Not reported"

@Composable private fun HubHeading(title: String) { Text(title, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = mockupTextColor()); Spacer(Modifier.height(8.dp)) }
@Composable private fun HubLine(label: String, value: String) { Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) { Text(label, fontWeight = FontWeight.SemiBold, color = mockupTextColor()); Text(value, style = MaterialTheme.typography.bodySmall, color = mockupSubtextColor()) } }
@Composable private fun HubMetric(title: String, available: Long, total: Long, context: Context, action: String?) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(title, color = mockupTextColor(), fontWeight = FontWeight.SemiBold)
        Text("${formatSize(context, available)} available · ${formatSize(context, total)} total", color = mockupSubtextColor(), style = MaterialTheme.typography.bodySmall)
        val used = DeviceReading.used(total, available)
        val percentage = DeviceReading.percent(used, total)
        if (percentage >= 0) { Spacer(Modifier.height(6.dp)); LinearProgressIndicator(progress = { percentage / 100f }, modifier = Modifier.fillMaxWidth()) }
        if (action != null) TextButton(onClick = { openSettings(context, action) }) { Text("Manage storage") }
    }
}
@Composable private fun HubAction(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = mockupAccentColor(), modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold, color = mockupTextColor()); Text(detail, color = mockupSubtextColor(), style = MaterialTheme.typography.bodySmall) }
        Icon(Icons.Rounded.ChevronRight, null, tint = mockupSubtextColor())
    }
}

/** User-controlled static test; no flashing, brightness override, camera or capture. */
@Composable private fun EssentialsDisplayCheck(onClose: () -> Unit) {
    var colour by remember { mutableStateOf(Color(0xFF202020)) }
    var touched by remember { mutableStateOf(emptySet<Int>()) }
    BackHandler(onBack = onClose)
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Screen and touch check", style = MaterialTheme.typography.titleLarge)
                Text("Tap a colour to inspect the screen. No automatic changes or flashing. Tap each target to check touch response.")
                Box(Modifier.fillMaxWidth().height(160.dp).background(colour, RoundedCornerShape(12.dp)))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    listOf("Dark" to Color(0xFF202020), "Red" to Color(0xFF803030), "Green" to Color(0xFF308030), "Blue" to Color(0xFF303080), "Grey" to Color(0xFF808080)).forEach { (name, value) ->
                        TextButton(onClick = { colour = value }, contentPadding = PaddingValues(4.dp)) { Text(name, maxLines = 1) }
                    }
                }
                Text("Touch targets: ${touched.size}/9", fontWeight = FontWeight.SemiBold)
                repeat(3) { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) { col -> val index = row * 3 + col; FilledTonalButton(onClick = { touched = touched + index }, modifier = Modifier.weight(1f)) { Text(if (index in touched) "✓" else "${index + 1}") } }
                } }
                Text("This is a manual spot check, not a hardware certification.", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = { colour = Color(0xFF202020); touched = emptySet() }) { Text("Reset") }; Button(onClick = onClose) { Text("Done") } }
            }
        }
    }
}
