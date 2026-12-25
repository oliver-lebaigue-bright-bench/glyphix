package com.glyphix.app.ui.assistant

import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.glyphix.app.logic.assistant.AssistantCommands
import com.glyphix.app.logic.assistant.AssistantCommands.Action
import com.glyphix.app.logic.device.DeviceReading
import com.glyphix.app.logic.terms.TermsStore
import com.glyphix.app.ui.MainActivity
import java.util.Date

/** Optional system assistant. No voice service, background capture, screen context or model. */
class GlyphixAssistantActivity : ComponentActivity() {
    private var accepted by mutableStateOf(false)
    private var unlocked by mutableStateOf(false)
    private var roleStatus by mutableStateOf(RoleStatus.UNAVAILABLE)
    private var invocation by mutableIntStateOf(0)

    private enum class RoleStatus { SELECTED, AVAILABLE, UNAVAILABLE }

    private val requestAssistant = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updateState() // Query the actual role; do not infer success from the result alone.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ACTION_ASSIST may carry foreground-app context. We never inspect or forward it.
        discardIncomingIntent()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        updateState()
        setContent {
            val context = LocalContext.current
            val dark = isSystemInDarkTheme()
            val colours = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colours) {
                Surface(Modifier.fillMaxSize()) {
                    key(invocation) { AssistantContent() }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        discardIncomingIntent()
        invocation++
        updateState()
    }

    override fun onResume() {
        super.onResume()
        updateState()
    }

    override fun onStop() {
        // Clear transient text and cancel the composition-scoped optional inference when leaving.
        invocation++
        super.onStop()
    }

    private fun discardIncomingIntent() {
        setIntent(Intent(this, GlyphixAssistantActivity::class.java))
    }

    private fun phoneUnlocked(): Boolean = runCatching {
        getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
    }.getOrDefault(false)

    private fun updateState() {
        accepted = TermsStore.hasAccepted(this)
        unlocked = phoneUnlocked()
        roleStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runCatching {
            val manager = getSystemService(RoleManager::class.java)
            if (manager == null || !manager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) RoleStatus.UNAVAILABLE
            else if (manager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) RoleStatus.SELECTED
            else RoleStatus.AVAILABLE
        }.getOrDefault(RoleStatus.UNAVAILABLE) else RoleStatus.UNAVAILABLE
    }

    private fun canUse(): Boolean = TermsStore.hasAccepted(this) && phoneUnlocked()

    private fun openTerms() {
        if (phoneUnlocked()) startActivity(Intent(this, MainActivity::class.java))
    }

    private fun chooseDefault(): String {
        if (!canUse()) return "Unlock the phone and review Glyphix terms first."
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && roleStatus == RoleStatus.AVAILABLE) {
            val prompted = runCatching {
                val manager = getSystemService(RoleManager::class.java) ?: error("Role manager unavailable")
                requestAssistant.launch(manager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
            }.isSuccess
            if (prompted) return "Android will ask you to confirm your choice."
        }
        // Default-app settings also allows the user to restore their previous assistant.
        return openAndroidSettings(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
    }

    private fun openAndroidSettings(action: String): String {
        if (!canUse()) return "Unlock the phone and review Glyphix terms first."
        return if (runCatching { startActivity(Intent(action)) }.isSuccess) {
            "Opened Android settings. Nothing was changed automatically."
        } else "That settings screen is unavailable on this device."
    }

    private fun openGlyphix(action: String): String {
        if (!canUse()) return "Unlock the phone and review Glyphix terms first."
        return if (runCatching {
            startActivity(Intent(this, MainActivity::class.java).setAction(action))
        }.isSuccess) "Opened Glyphix." else "Glyphix could not open that screen."
    }

    private fun execute(command: String): String {
        if (!canUse()) return "Unlock the phone and review Glyphix terms first."
        return when (AssistantCommands.parse(command)) {
            Action.HELP -> "Try battery, time, date, open device hub, open visualizer, Glyphix settings, Wi-Fi settings, Bluetooth settings, display settings, sound settings, storage settings or battery settings."
            Action.BATTERY -> batteryText()
            Action.TIME -> DateFormat.getTimeFormat(this).format(Date())
            Action.DATE -> DateFormat.getLongDateFormat(this).format(Date())
            Action.DEVICE -> openGlyphix(MainActivity.ACTION_OPEN_DEVICE)
            Action.VISUALIZER -> openGlyphix(MainActivity.ACTION_OPEN_VISUALIZER)
            Action.GLYPHIX_SETTINGS -> openGlyphix(MainActivity.ACTION_OPEN_SETTINGS)
            Action.SYSTEM_SETTINGS -> openAndroidSettings(Settings.ACTION_SETTINGS)
            Action.WIFI_SETTINGS -> openAndroidSettings(Settings.ACTION_WIFI_SETTINGS)
            Action.BLUETOOTH_SETTINGS -> openAndroidSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            Action.DISPLAY_SETTINGS -> openAndroidSettings(Settings.ACTION_DISPLAY_SETTINGS)
            Action.SOUND_SETTINGS -> openAndroidSettings(Settings.ACTION_SOUND_SETTINGS)
            Action.STORAGE_SETTINGS -> openAndroidSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            Action.BATTERY_SETTINGS -> openAndroidSettings(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            Action.UNSUPPORTED -> "I don't recognise that command. Type help to see what this local helper can do."
        }
    }

    private fun batteryText(): String {
        return runCatching {
            val reading = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val percent = DeviceReading.percent(
                reading?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)?.toLong() ?: -1,
                reading?.getIntExtra(BatteryManager.EXTRA_SCALE, -1)?.toLong() ?: -1
            )
            if (percent >= 0) "Battery: $percent%." else "Battery level is unavailable."
        }.getOrDefault("Battery level is unavailable.")
    }

    @Composable
    private fun AssistantContent() {
        // No rememberSaveable or command history. Nothing is sent to a service.
        var input by remember { mutableStateOf("") }
        var answer by remember { mutableStateOf("") }
        fun submit(command: String) {
            if (command.isNotBlank()) answer = execute(command)
            input = ""
        }
        Column(
            Modifier.fillMaxSize().systemBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Glyphix Assistant", style = MaterialTheme.typography.headlineMedium)
            Text("Local command helper · Preview", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
            Text("The command helper and optional local text model are separate. Glyphix processes only text you submit; it does not read other apps, record audio or send commands to a cloud service.",
                style = MaterialTheme.typography.bodyMedium)
            when {
                !unlocked -> Text("Unlock your phone, then try again.")
                !accepted -> {
                    Text("Review and accept the current Glyphix terms before using the assistant or requesting the Android assistant role.")
                    Button(onClick = ::openTerms) { Text("Review Glyphix terms") }
                }
                else -> {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Android default assistant", style = MaterialTheme.typography.titleMedium)
                            Text(when (roleStatus) {
                                RoleStatus.SELECTED -> "Glyphix is selected."
                                RoleStatus.AVAILABLE -> "Glyphix is not selected."
                                RoleStatus.UNAVAILABLE -> "Direct role selection is unavailable; your device may offer this in default-app settings."
                            })
                            Text("Android and Nothing OS decide which gesture opens the assistant. Long-press power is not guaranteed. You can change back in default-app settings.", style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = { answer = chooseDefault() }) {
                                Text(if (roleStatus == RoleStatus.AVAILABLE) "Choose default assistant" else "Manage default apps")
                            }
                        }
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it.take(128) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Type a command") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit(input) })
                    )
                    Button(onClick = { submit(input) }, enabled = input.isNotBlank()) { Text("Run command") }
                    Text("Quick commands", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SuggestionChip(onClick = { submit("battery") }, label = { Text("Battery") })
                        SuggestionChip(onClick = { submit("time") }, label = { Text("Time") })
                        SuggestionChip(onClick = { submit("help") }, label = { Text("Help") })
                    }
                    if (answer.isNotBlank()) Card(Modifier.fillMaxWidth()) {
                        Text(answer, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SuggestionChip(onClick = { submit("open device hub") }, label = { Text("Device hub") })
                        SuggestionChip(onClick = { submit("wifi settings") }, label = { Text("Wi-Fi") })
                    }
                    OutlinedButton(onClick = {
                        if (canUse()) startActivity(Intent(this@GlyphixAssistantActivity, GlyphixLocalAiActivity::class.java))
                    }) { Text("Ask local AI (experimental)") }
                }
            }
            TextButton(onClick = { finish() }) { Text("Close assistant") }
        }
    }

}
