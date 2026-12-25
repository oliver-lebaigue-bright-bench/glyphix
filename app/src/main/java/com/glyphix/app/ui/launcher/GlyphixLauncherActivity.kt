package com.glyphix.app.ui.launcher

import android.app.Activity
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.glyphix.app.logic.terms.TermsStore
import com.glyphix.app.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private data class LauncherApp(val component: ComponentName, val label: String, val icon: Bitmap?, val canGate: Boolean) {
    val key: String get() = component.flattenToString()
    val packageName: String get() = component.packageName
}

/** Optional Android HOME activity. Does not read notifications, hide apps or bypass OS controls. */
class GlyphixLauncherActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("glyphix_home", Context.MODE_PRIVATE) }
    private var accepted by mutableStateOf(false)
    private var isHome by mutableStateOf(false)
    private var secureDevice by mutableStateOf(false)
    private var apps by mutableStateOf<List<LauncherApp>>(emptyList())
    private var loaded by mutableStateOf(false)
    private var loadFailed by mutableStateOf(false)
    private var favorites by mutableStateOf<Set<String>>(emptySet())
    private var gates by mutableStateOf<Set<String>>(emptySet())
    private var refreshJob: Job? = null
    private sealed interface Pending {
        data class Open(val component: ComponentName) : Pending
        data class ChangeGate(val packageName: String, val enabled: Boolean) : Pending
    }
    // Deliberately not saved/restored: process or activity recreation cancels a launch request.
    private var pending: Pending? = null

    private val credentialRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val request = pending
        pending = null
        if (!LauncherPolicy.authorize(request != null, result.resultCode == Activity.RESULT_OK,
                TermsStore.hasAccepted(this), credentialSecure())) return@registerForActivityResult
        when (request) {
            is Pending.Open -> {
                val app = apps.find { it.component == request.component }
                if (app != null && app.canGate && app.packageName in gates) launch(app.component)
            }
            is Pending.ChangeGate -> {
                // Recheck eligibility at the point of use; other launch destinations are never gated.
                if (apps.any { it.packageName == request.packageName && it.canGate }) {
                    gates = if (request.enabled) gates + request.packageName else gates - request.packageName
                    prefs.edit().putStringSet("gates", gates.toSet()).apply()
                }
            }
            null -> Unit
        }
    }
    private val roleRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { updateEnvironment() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        favorites = prefs.getStringSet("favorites", emptySet())?.toSet().orEmpty()
        gates = prefs.getStringSet("gates", emptySet())?.toSet().orEmpty()
        updateEnvironment()
        setContent {
            val dark = isSystemInDarkTheme()
            val context = LocalContext.current
            val colors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) {
                    if (accepted) LauncherHome(
                        apps, loaded, loadFailed, favorites, gates, isHome, secureDevice,
                        onChooseHome = ::chooseHome, onHomeSettings = ::openHomeSettings,
                        onGlyphix = ::openGlyphix, onAssistant = ::openAssistant, onLaunch = ::openApp,
                        onRefresh = ::loadApps,
                        onFavorite = ::toggleFavorite, onGate = ::toggleGate,
                        onExitPreview = { finish() }
                    ) else LauncherNeedsSetup(::openGlyphix, ::openHomeSettings, { finish() }, isHome)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateEnvironment()
        if (accepted) loadApps() else {
            refreshJob?.cancel()
            apps = emptyList()
            loaded = false
            pending = null
        }
    }

    private fun updateEnvironment() {
        accepted = TermsStore.hasAccepted(this)
        secureDevice = credentialSecure()
        isHome = runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val roles = getSystemService(RoleManager::class.java)
                if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) roles.isRoleHeld(RoleManager.ROLE_HOME)
                else homeResolvesToSelf()
            } else homeResolvesToSelf()
        }.getOrDefault(false)
    }

    private fun homeResolvesToSelf() = packageManager.resolveActivity(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY
    )?.activityInfo?.packageName == packageName

    private fun chooseHome() {
        if (!TermsStore.hasAccepted(this)) { openGlyphix(); return }
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                try { roleRequest.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)); return }
                catch (_: RuntimeException) { /* Fallback to Android's own settings. */ }
            }
        }
        openHomeSettings()
    }

    private fun openHomeSettings() {
        if (!tryStart(Intent(Settings.ACTION_HOME_SETTINGS)) && !tryStart(Intent(Settings.ACTION_SETTINGS))) {
            Toast.makeText(this, "Android Home settings are unavailable.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openGlyphix() {
        tryStart(Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_DEVICE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    private fun openAssistant() {
        if (TermsStore.hasAccepted(this)) tryStart(Intent(this, com.glyphix.app.ui.assistant.GlyphixAssistantActivity::class.java))
    }
    private fun tryStart(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: android.content.ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun loadApps() {
        if (!TermsStore.hasAccepted(this)) return
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { discoverApps() } }
            if (!TermsStore.hasAccepted(this@GlyphixLauncherActivity)) return@launch
            result.onSuccess { apps = it }.onFailure { if (!loaded) apps = emptyList() }
            loaded = true
            loadFailed = result.isFailure
        }
    }

    @Suppress("DEPRECATION")
    private fun discoverApps(): List<LauncherApp> {
        // Current user's normal launchable activities only, not a bulk installed-package scan.
        val launchable = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val found = packageManager.queryIntentActivities(launchable, 0).mapNotNull { item ->
            val info = item.activityInfo ?: return@mapNotNull null
            if (!info.enabled || !info.exported || !info.applicationInfo.enabled || info.packageName == packageName) return@mapNotNull null
            val component = ComponentName(info.packageName, info.name)
            val label = item.loadLabel(packageManager)?.toString()?.trim().orEmpty().ifBlank { info.packageName }
            val system = (info.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            val bitmap = runCatching { item.loadIcon(packageManager).toBitmap(width = 96, height = 96) }.getOrNull()
            LauncherApp(component, label, bitmap, LauncherPolicy.eligibleForGate(info.packageName, label, system))
        }.distinctBy { it.key }
        // If any launchable activity identifies itself as a system/security app, exempt the whole package.
        val exemptPackages = found.filterNot { it.canGate }.map { it.packageName }.toSet()
        return found.map { if (it.packageName in exemptPackages) it.copy(canGate = false) else it }
            .sortedWith(compareBy<LauncherApp> { it.label.lowercase(Locale.ROOT) }.thenBy { it.key })
    }

    private fun toggleFavorite(app: LauncherApp) {
        if (!TermsStore.hasAccepted(this) || apps.none { it.key == app.key }) return
        favorites = if (app.key in favorites) favorites - app.key else favorites + app.key
        prefs.edit().putStringSet("favorites", favorites.toSet()).apply()
    }

    private fun openApp(app: LauncherApp) {
        if (pending != null || !TermsStore.hasAccepted(this) || apps.none { it.key == app.key }) return
        if (app.canGate && app.packageName in gates) {
            confirm(Pending.Open(app.component), "Unlock ${app.label}")
        } else launch(app.component)
    }

    private fun launch(component: ComponentName) {
        // Always a normal Android launch. No shell, profile substitution or enforcement bypass.
        if (!TermsStore.hasAccepted(this)) return
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (!tryStart(intent)) {
            Toast.makeText(this, "This app cannot be opened right now.", Toast.LENGTH_SHORT).show()
            loadApps()
        }
    }

    private fun toggleGate(app: LauncherApp) {
        if (!app.canGate || pending != null || !TermsStore.hasAccepted(this)) return
        val enabled = app.packageName !in gates
        confirm(Pending.ChangeGate(app.packageName, enabled), if (enabled) "Require confirmation for ${app.label}" else "Remove confirmation for ${app.label}")
    }

    private fun credentialSecure(): Boolean = getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    @Suppress("DEPRECATION")
    private fun confirm(request: Pending, title: String) {
        val manager = getSystemService(KeyguardManager::class.java)
        if (manager?.isDeviceSecure != true) {
            Toast.makeText(this, "A secure Android screen lock is required.", Toast.LENGTH_LONG).show()
            return
        }
        // Public Android credential UI. The launcher never receives or stores the credential.
        val intent = manager.createConfirmDeviceCredentialIntent(title, "Only applies to apps opened from Glyphix Home.")
        if (intent == null) {
            Toast.makeText(this, "Device credential confirmation is unavailable.", Toast.LENGTH_SHORT).show()
            return
        }
        pending = request
        try { credentialRequest.launch(intent) } catch (_: RuntimeException) {
            pending = null
            Toast.makeText(this, "Could not open Android credential confirmation.", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun LauncherNeedsSetup(onSetup: () -> Unit, onHomeSettings: () -> Unit, onExit: () -> Unit, isHome: Boolean) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Glyphix Home", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(12.dp))
        Text("Complete the Glyphix safety setup before using the launcher. Your previous Android launcher remains available in Home settings.")
        Spacer(Modifier.height(24.dp))
        Button(onClick = onSetup, modifier = Modifier.fillMaxWidth()) { Text("Open Glyphix setup") }
        OutlinedButton(onClick = onHomeSettings, modifier = Modifier.fillMaxWidth()) { Text("Android Home settings") }
        if (!isHome) TextButton(onClick = onExit) { Text("Exit preview") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherHome(
    apps: List<LauncherApp>, loaded: Boolean, loadFailed: Boolean, favorites: Set<String>, gates: Set<String>,
    isHome: Boolean, secureDevice: Boolean, onChooseHome: () -> Unit, onHomeSettings: () -> Unit,
    onGlyphix: () -> Unit, onAssistant: () -> Unit, onLaunch: (LauncherApp) -> Unit, onRefresh: () -> Unit,
    onFavorite: (LauncherApp) -> Unit, onGate: (LauncherApp) -> Unit, onExitPreview: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var optionsKey by remember { mutableStateOf<String?>(null) }
    var today by remember { mutableStateOf(Date()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
        while (true) { today = Date(); delay(60_000) }
    } }
    BackHandler(enabled = query.isNotEmpty()) { query = "" }
    val visible = remember(apps, query) { apps.filter { LauncherPolicy.matches(it.label, query) } }
    val pinned = remember(visible, favorites) { visible.filter { it.key in favorites } }
    val unpinned = remember(visible, favorites) { visible.filterNot { it.key in favorites } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(DateFormat.getDateInstance(DateFormat.FULL).format(today), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(today), style = MaterialTheme.typography.displayMedium, maxLines = 1)
            }
            FilledTonalIconButton(onClick = onGlyphix) { Icon(Icons.Rounded.Home, "Open Glyphix device hub") }
            IconButton(onClick = onAssistant) { Icon(Icons.Rounded.Psychology, "Open Glyphix Assistant") }
            IconButton(onClick = onHomeSettings) { Icon(Icons.Rounded.Settings, "Android Home settings") }
        }
        if (!isHome) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(22.dp)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Launcher preview", style = MaterialTheme.typography.titleSmall)
                        Text("Your current home app is unchanged.", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = onChooseHome) { Text("Set as home") }
                }
            }
            TextButton(onClick = onExitPreview) { Text("Exit preview") }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it.take(128) }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, shape = RoundedCornerShape(28.dp), placeholder = { Text("Search apps") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Clear, "Clear search") } }
            } else null
        )
        if (!loaded) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (loadFailed) {
            Text("Apps could not be refreshed.", color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onRefresh) { Text("Retry") }
        }
        LazyVerticalGrid(columns = GridCells.Adaptive(86.dp), modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (pinned.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Text("Favourites", style = MaterialTheme.typography.titleMedium) }
                items(pinned, key = { "fav:" + it.key }) { app -> AppTile(app, app.canGate && app.packageName in gates, { onLaunch(app) }, { optionsKey = app.key }) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Text(if (query.isBlank()) "Apps" else "Search results", style = MaterialTheme.typography.titleMedium) }
            items(unpinned, key = { it.key }) { app -> AppTile(app, app.canGate && app.packageName in gates, { onLaunch(app) }, { optionsKey = app.key }) }
            if (visible.isEmpty() && loaded) item(span = { GridItemSpan(maxLineSpan) }) { Text(if (query.isBlank()) "No launchable apps were reported." else "No matching apps.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (query.isBlank()) item(span = { GridItemSpan(maxLineSpan) }) { Text("Touch and hold an app for favourites and launch confirmation. No apps are hidden.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    optionsKey?.let { key ->
        val app = apps.find { it.key == key }
        if (app != null) AlertDialog(onDismissRequest = { optionsKey = null }, title = { Text(app.label) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onFavorite(app); optionsKey = null }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (key in favorites) "Remove from favourites" else "Add to favourites")
                }
                if (app.canGate && secureDevice) OutlinedButton(onClick = { optionsKey = null; onGate(app) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (app.packageName in gates) "Remove launch confirmation" else "Require device unlock")
                }
                if (app.canGate) Text(if (secureDevice) "Confirmation only applies to opening apps from Glyphix Home, not other launchers, notifications or Android itself. System restrictions remain in effect." else "Set a secure screen lock in Android to enable launcher confirmation.", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { optionsKey = null }) { Text("Done") } })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppTile(app: LauncherApp, gated: Boolean, onOpen: () -> Unit, onOptions: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).semantics {
        customActions = listOf(CustomAccessibilityAction("App options") { onOptions(); true })
    }.combinedClickable(onClick = onOpen, onLongClick = onOptions, onLongClickLabel = "App options").padding(vertical = 8.dp, horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            if (app.icon != null) Image(app.icon.asImageBitmap(), null, Modifier.size(48.dp))
            else Surface(Modifier.size(44.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) { Box(contentAlignment = Alignment.Center) { Text(app.label.take(1).uppercase(Locale.ROOT)) } }
            if (gated) Surface(Modifier.align(Alignment.BottomEnd).size(20.dp), shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) { Icon(Icons.Rounded.Lock, "Launch confirmation", Modifier.padding(3.dp)) }
        }
        Text(app.label, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
    }
}
