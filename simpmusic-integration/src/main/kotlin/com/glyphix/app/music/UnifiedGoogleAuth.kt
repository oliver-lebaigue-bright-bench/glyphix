// SPDX-License-Identifier: GPL-3.0-only
package com.glyphix.app.music

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.view.ViewGroup
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import androidx.datastore.preferences.core.edit
import com.glyphix.app.ui.MainViewModel
import com.glyphix.app.ui.NDot55FontFamily
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.domain.repository.AccountRepository
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.constants.AccountChannelHandleKey
import moe.rukamori.archivetune.constants.AccountEmailKey
import moe.rukamori.archivetune.constants.AccountNameKey
import moe.rukamori.archivetune.constants.DataSyncIdKey
import moe.rukamori.archivetune.constants.InnerTubeCookieKey
import moe.rukamori.archivetune.constants.UseLoginForBrowse
import moe.rukamori.archivetune.constants.VisitorDataKey
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.utils.dataStore

/**
 * Optional, explicitly connected local music-service sessions, not Google/Firebase identity.
 * Each music engine keeps only its existing active session; no third unified cookie store
 * or copied account credential records. Never forwards cookies to Glyphix/Firebase.
 */
class UnifiedGoogleAuthManager(
    context: Context,
    private val simpDataStore: () -> DataStoreManager,
    private val simpAccountRepo: () -> AccountRepository,
) {
    companion object {
        private const val LEGACY_PREFS = "glyphix_unified_google_auth"
        private const val GOOGLE_LOGIN_URL =
            "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"
    }

    private val context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val changes = Mutex()
    private val generation = AtomicLong(0)
    private val _account = MutableStateFlow(UnifiedGoogleAccount())
    val account: StateFlow<UnifiedGoogleAccount> = _account.asStateFlow()
    private val _showLoginDialog = MutableStateFlow(false)
    val showLoginDialog: StateFlow<Boolean> = _showLoginDialog.asStateFlow()
    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    init {
        scope.launch {
            changes.withLock {
                // Remove the redundant legacy unified copy without exposing its contents.
                context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE).edit { clear() }
                refreshSavedSessions()
            }
        }
    }

    fun openLogin() {
        generation.incrementAndGet()
        _syncMessage.value = null
        _showLoginDialog.value = true
    }

    fun dismissLogin() {
        generation.incrementAndGet()
        _showLoginDialog.value = false
    }

    fun clearSyncMessage() { _syncMessage.value = null }

    private suspend fun publish(account: UnifiedGoogleAccount) {
        _account.value = account
        withContext(Dispatchers.Main) {
            // MainViewModel treats this only as a music UI signal, not as Firebase login.
            MainViewModel.instance?.onUnifiedGoogleAccountUpdated(account)
        }
    }

    /** Startup checks only what is locally saved. No provider calls or cross-engine copying. */
    private suspend fun refreshSavedSessions() {
        val jp = runCatching { context.dataStore.data.first() }.getOrNull()
        val jpCookie = MusicSessionPolicy.scopedSessionCookies(jp?.get(InnerTubeCookieKey))
        val smCookie = MusicSessionPolicy.scopedSessionCookies(
            runCatching { simpDataStore().cookie.first() }.getOrNull()
        )
        publish(UnifiedGoogleAccount(
            isSignedIn = jpCookie != null || smCookie != null,
            displayName = if (jpCookie != null) jp?.get(AccountNameKey)?.take(100) else null,
            isMusicSynced = jpCookie != null && jpCookie == smCookie,
        ))
    }

    private fun connectMusicSession(cookie: String, onComplete: (Boolean) -> Unit) {
        val request = generation.get()
        scope.launch {
            var success = false
            try {
                changes.withLock {
                    if (generation.get() == request) success = applyVerifiedSession(cookie, request)
                }
            } catch (_: Exception) {
                _syncMessage.value = "Could not connect music sessions. Existing or guest playback is still available."
            }
            withContext(Dispatchers.Main) {
                if (generation.get() == request) {
                    if (success) _showLoginDialog.value = false
                    onComplete(success)
                }
            }
        }
    }

    private suspend fun applyVerifiedSession(raw: String, request: Long): Boolean {
        val cookie = MusicSessionPolicy.scopedSessionCookies(raw) ?: return false
        // Verify, then restore the temporary runtime state until persistence is confirmed.
        val oldCookie = YouTube.cookie
        val oldVisitor = YouTube.visitorData
        val oldSync = YouTube.dataSyncId
        val jpInfo = try {
            YouTube.cookie = cookie
            YouTube.visitorData = null
            YouTube.dataSyncId = null
            withTimeoutOrNull(12_000) { YouTube.accountInfo().getOrNull() }
                ?.takeIf { it.name.isNotBlank() }
        } finally {
            YouTube.cookie = oldCookie
            YouTube.visitorData = oldVisitor
            YouTube.dataSyncId = oldSync
        }

        // SimpMusic account lookup is request-scoped in our pinned upstream patch.
        val smAccounts = withTimeoutOrNull(12_000) {
            runCatching { simpAccountRepo().getAccountInfo(cookie).first() }.getOrNull()
        }.orEmpty().filter { it.name.isNotBlank() && it.email.isNotBlank() }
        val jpEmail = jpInfo?.email?.takeIf { it.isNotBlank() }
        val smPrimary = if (jpEmail != null) {
            smAccounts.firstOrNull { it.email.equals(jpEmail, ignoreCase = true) }
        } else smAccounts.singleOrNull()

        if (generation.get() != request) return false
        if (jpInfo == null && smPrimary == null) {
            _syncMessage.value = "Music service verification failed or multiple accounts were ambiguous. No session was saved."
            return false
        }

        val jpSaved = jpInfo != null && runCatching {
            context.dataStore.edit { settings ->
                settings[InnerTubeCookieKey] = cookie
                settings.remove(VisitorDataKey)
                settings.remove(DataSyncIdKey)
                settings[AccountNameKey] = jpInfo.name.take(100)
                settings.remove(AccountEmailKey)
                settings.remove(AccountChannelHandleKey)
                // Enable this only after a provider response verifies the session.
                settings[UseLoginForBrowse] = true
            }
            YouTube.cookie = cookie
            YouTube.visitorData = null
            YouTube.dataSyncId = null
        }.isSuccess

        // Save a single active SimpMusic session; do not copy credentials into per-account rows.
        val smSaved = smPrimary != null && runCatching {
            val ds = simpDataStore()
            // Remove stale account-specific identifiers before committing the new session.
            ds.setVisitorData("")
            ds.setDataSyncId("")
            ds.setCookie(cookie, smPrimary.pageId ?: "", smPrimary.authUser)
            ds.setLoggedIn(true)
            runCatching {
                ds.putString("AccountName", smPrimary.name.take(100))
                ds.putString("AccountThumbUrl", "")
            }
        }.isSuccess

        if (!jpSaved && !smSaved) {
            _syncMessage.value = "A music session was verified but could not be saved."
            refreshSavedSessions()
            return false
        }
        publish(UnifiedGoogleAccount(
            isSignedIn = true,
            displayName = (if (jpSaved) jpInfo?.name else smPrimary?.name)?.take(100),
            // Do not surface the provider email or avatar outside its own service.
            isMusicSynced = jpSaved && smSaved,
        ))
        _syncMessage.value = if (jpSaved && smSaved) "Music sessions connected locally."
            else "One music engine connected. The other could not be verified or saved."
        return true
    }

    fun signOut() {
        generation.incrementAndGet()
        _showLoginDialog.value = false
        scope.launch {
            changes.withLock {
                val jpCookie = runCatching { context.dataStore.data.first()[InnerTubeCookieKey] }.getOrNull()
                val smCookie = runCatching { simpDataStore().cookie.first() }.getOrNull()
                runCatching {
                    context.dataStore.edit { settings ->
                        settings.remove(InnerTubeCookieKey)
                        settings.remove(DataSyncIdKey)
                        settings.remove(VisitorDataKey)
                        settings.remove(AccountNameKey)
                        settings.remove(AccountEmailKey)
                        settings.remove(AccountChannelHandleKey)
                        settings[UseLoginForBrowse] = false
                    }
                    YouTube.cookie = null
                    YouTube.visitorData = null
                    YouTube.dataSyncId = null
                }
                runCatching {
                    val ds = simpDataStore()
                    ds.setLoggedIn(false)
                    ds.setCookie("", null)
                    ds.setVisitorData("")
                    ds.setDataSyncId("")
                    ds.putString("AccountName", "")
                    ds.putString("AccountThumbUrl", "")
                    // Clear only active or duplicate legacy music account rows. Preserve unrelated
                    // inactive accounts independently saved in the upstream engine.
                    val repo = simpAccountRepo()
                    repo.getGoogleAccounts().first().orEmpty().filter { account ->
                        account.isUsed || (!account.cache.isNullOrBlank() &&
                            (account.cache == jpCookie || account.cache == smCookie))
                    }.forEach { repo.deleteGoogleAccount(it.email) }
                }
                context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE).edit { clear() }
                withContext(Dispatchers.Main) { expireMusicCookies() }
                refreshSavedSessions()
                _syncMessage.value = if (_account.value.isSignedIn)
                    "Some local music sessions could not be cleared. Try disconnecting again."
                else "Music sessions disconnected. Glyphix account is unchanged."
            }
        }
    }

    /** Limit removal to known music cookies, never blanket-delete all WebView cookies or Google auth. */
    private fun expireMusicCookies() {
        val manager = CookieManager.getInstance()
        MusicSessionPolicy.sessionCookieNames().forEach { name ->
            runCatching {
                val expired = "$name=; Max-Age=0; Path=/; Secure"
                manager.setCookie(MusicSessionPolicy.MUSIC_ORIGIN, expired)
                manager.setCookie(MusicSessionPolicy.MUSIC_ORIGIN, "$expired; Domain=youtube.com")
            }
        }
        scope.launch { runCatching { manager.flush() } }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    fun LoginDialog(onSignedIn: () -> Unit = {}) {
        val visible by showLoginDialog.collectAsState()
        if (!visible) return
        val message by syncMessage.collectAsState()
        var isFinishing by remember { mutableStateOf(false) }
        var ready by remember { mutableStateOf(false) }
        var blocked by remember { mutableStateOf(false) }
        var renderFailed by remember { mutableStateOf(false) }
        var webView by remember { mutableStateOf<WebView?>(null) }

        DisposableEffect(Unit) {
            onDispose {
                // No retained WebView or JavaScript bridge. Remove only first-party music cookies
                // best-effort; the Android WebView cookie store is shared within the application.
                webView?.stopLoading()
                webView?.destroy()
                expireMusicCookies()
            }
        }

        Dialog(
            onDismissRequest = { dismissLogin() },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { dismissLogin() }) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                    Column(Modifier.weight(1f)) {
                        Text("CONNECT MUSIC SESSION", style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = NDot55FontFamily, letterSpacing = 1.5.sp))
                        Text("JusPlayer and SimpMusic only. This is not a Glyphix account login.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (isFinishing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                Text("If the provider blocks this embedded sign-in, close it and use guest or local playback. No browser identity is imitated.",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                if (blocked) Text("A navigation outside the supported secure music sign-in pages was blocked.",
                    Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                if (!message.isNullOrBlank()) Text(message.orEmpty(), Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Button(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    enabled = ready && !isFinishing,
                    onClick = {
                        // Only an explicit tap on a verified first-party music origin can connect.
                        val current = webView?.url
                        val cookie = if (MusicSessionPolicy.isMusicOrigin(current))
                            MusicSessionPolicy.scopedSessionCookies(
                                CookieManager.getInstance().getCookie(MusicSessionPolicy.MUSIC_ORIGIN))
                            else null
                        ready = cookie != null
                        if (cookie != null) {
                            isFinishing = true
                            clearSyncMessage()
                            connectMusicSession(cookie) { success ->
                                isFinishing = false
                                if (success) onSignedIn()
                            }
                        }
                    }
                ) { Text("Connect music session on this device") }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (renderFailed) {
                        Text("The sign-in page stopped unexpectedly. Close this window and retry when ready.", Modifier.padding(16.dp))
                    } else AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                webView = this
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    allowFileAccess = false
                                    allowContentAccess = false
                                    @Suppress("DEPRECATION")
                                    allowFileAccessFromFileURLs = false
                                    @Suppress("DEPRECATION")
                                    allowUniversalAccessFromFileURLs = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    cacheMode = WebSettings.LOAD_NO_CACHE
                                    javaScriptCanOpenWindowsAutomatically = false
                                    setSupportMultipleWindows(false)
                                    mediaPlaybackRequiresUserGesture = true
                                    safeBrowsingEnabled = true
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        val permitted = MusicSessionPolicy.permitsNavigation(request.url.toString())
                                        if (!permitted && request.isForMainFrame) { ready = false; blocked = true }
                                        return !permitted
                                    }

                                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        ready = false
                                        if (!MusicSessionPolicy.permitsNavigation(url)) {
                                            blocked = true
                                            view.stopLoading()
                                        }
                                    }

                                    override fun onPageFinished(view: WebView, url: String?) {
                                        super.onPageFinished(view, url)
                                        if (MusicSessionPolicy.isMusicOrigin(url) &&
                                            MusicSessionPolicy.isMusicOrigin(view.url)) {
                                            val manager = CookieManager.getInstance()
                                            ready = MusicSessionPolicy.scopedSessionCookies(
                                                manager.getCookie(MusicSessionPolicy.MUSIC_ORIGIN)
                                            ) != null
                                        }
                                    }

                                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                        ready = false
                                        renderFailed = true
                                        if (webView === view) webView = null
                                        (view.parent as? ViewGroup)?.removeView(view)
                                        view.destroy()
                                        return true
                                    }

                                    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                                        ready = false
                                        blocked = true
                                        handler.cancel()
                                    }
                                }
                                loadUrl(GOOGLE_LOGIN_URL)
                            }
                        },
                    )
                }
            }
        }
    }
}
