// SPDX-License-Identifier: GPL-3.0-only
package com.glyphix.app.music

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import androidx.datastore.preferences.core.edit
import com.glyphix.app.ui.MainViewModel
import com.glyphix.app.ui.NDot55FontFamily
import com.maxrave.domain.data.entities.GoogleAccountEntity
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.domain.repository.AccountRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
 * Single Unified Google Sign-In shared across Glyphix, JusPlayer, and SimpMusic.
 * Signing in once syncs YouTube Music cookies, visitor data, and Google account identity
 * into BOTH music engines and Glyphix's profile without any Play Services SHA-1 mismatch errors.
 */
class UnifiedGoogleAuthManager(
    private val context: Context,
    private val simpDataStore: () -> DataStoreManager,
    private val simpAccountRepo: () -> AccountRepository,
) {
    companion object {
        private const val TAG = "GlyphixUnifiedAuth"
        private const val PREFS = "glyphix_unified_google_auth"
        private const val KEY_SIGNED_IN = "signed_in"
        private const val KEY_NAME = "name"
        private const val KEY_EMAIL = "email"
        private const val KEY_AVATAR = "avatar"
        private const val KEY_COOKIE = "cookie"
        private const val KEY_VISITOR_DATA = "visitor_data"
        private const val KEY_DATA_SYNC_ID = "data_sync_id"
        private const val GOOGLE_LOGIN_URL =
            "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"
        private val COOKIE_URLS = listOf(
            "https://music.youtube.com",
            "https://www.youtube.com",
            "https://youtube.com",
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private val _account = MutableStateFlow(loadSavedAccount())
    val account: StateFlow<UnifiedGoogleAccount> = _account.asStateFlow()

    private val _showLoginDialog = MutableStateFlow(false)
    val showLoginDialog: StateFlow<Boolean> = _showLoginDialog.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    init {
        // Reconcile any existing session across JusPlayer and SimpMusic on startup
        scope.launch {
            reconcileExistingSession()
        }
    }

    private fun loadSavedAccount(): UnifiedGoogleAccount {
        val signedIn = prefs.getBoolean(KEY_SIGNED_IN, false)
        return UnifiedGoogleAccount(
            isSignedIn = signedIn,
            displayName = prefs.getString(KEY_NAME, null),
            email = prefs.getString(KEY_EMAIL, null),
            avatarUrl = prefs.getString(KEY_AVATAR, null),
            isMusicSynced = signedIn && !prefs.getString(KEY_COOKIE, null).isNullOrBlank(),
        )
    }

    fun openLogin() {
        _showLoginDialog.value = true
    }

    fun dismissLogin() {
        _showLoginDialog.value = false
    }

    fun clearSyncMessage() {
        _syncMessage.value = null
    }

    /** If either SimpMusic or JusPlayer already has a Google cookie, mirror it to both & Glyphix. */
    private suspend fun reconcileExistingSession() {
        runCatching {
            val savedCookie = prefs.getString(KEY_COOKIE, null)?.takeIf { it.contains("SAPISID=") }
            val jpPrefs = context.dataStore.data.first()
            val jpCookie = jpPrefs[InnerTubeCookieKey]?.takeIf { it.contains("SAPISID=") }
            val smCookie = runCatching { simpDataStore().cookie.first() }.getOrNull()?.takeIf { it.contains("SAPISID=") }

            val bestCookie = savedCookie ?: smCookie ?: jpCookie
            if (!bestCookie.isNullOrBlank()) {
                val visitor = prefs.getString(KEY_VISITOR_DATA, null)
                    ?: jpPrefs[VisitorDataKey]
                    ?: runCatching { simpDataStore().visitorData.first() }.getOrNull()
                val syncId = prefs.getString(KEY_DATA_SYNC_ID, null)
                    ?: jpPrefs[DataSyncIdKey]
                    ?: runCatching { simpDataStore().dataSyncId.first() }.getOrNull()

                // Apply into JusPlayer runtime immediately
                YouTube.cookie = bestCookie
                if (!visitor.isNullOrBlank()) YouTube.visitorData = visitor
                if (!syncId.isNullOrBlank()) YouTube.dataSyncId = syncId

                // Ensure both engines hold the exact same session
                if (jpCookie != bestCookie || smCookie != bestCookie || savedCookie == null) {
                    applySessionToBothEngines(bestCookie, visitor, syncId, notifyUi = false)
                } else {
                    withContext(Dispatchers.Main) {
                        MainViewModel.instance?.onUnifiedGoogleAccountUpdated(_account.value)
                    }
                }
            }
        }.onFailure {
            Log.w(TAG, "Reconcile existing Google session skipped", it)
        }
    }

    fun onWebSessionCaptured(
        cookie: String,
        visitorData: String?,
        dataSyncId: String?,
        onComplete: () -> Unit,
    ) {
        scope.launch {
            applySessionToBothEngines(cookie, visitorData, dataSyncId, notifyUi = true)
            withContext(Dispatchers.Main) {
                _showLoginDialog.value = false
                onComplete()
            }
        }
    }

    private suspend fun applySessionToBothEngines(
        cookie: String,
        visitorData: String?,
        dataSyncId: String?,
        notifyUi: Boolean,
    ) {
        // 1. Activate cookie on JusPlayer InnerTube client and fetch Google profile info
        YouTube.cookie = cookie
        if (!visitorData.isNullOrBlank()) YouTube.visitorData = visitorData
        if (!dataSyncId.isNullOrBlank()) YouTube.dataSyncId = dataSyncId

        val jpInfo = runCatching { YouTube.accountInfo().getOrNull() }.getOrNull()
        val smAccounts = runCatching { simpAccountRepo().getAccountInfo(cookie).lastOrNull() }.getOrNull().orEmpty()
        val smPrimary = smAccounts.firstOrNull()

        val displayName = jpInfo?.name?.takeIf { it.isNotBlank() }
            ?: smPrimary?.name?.takeIf { it.isNotBlank() }
            ?: prefs.getString(KEY_NAME, null)
            ?: "Google Account"
        val email = jpInfo?.email?.takeIf { it.isNotBlank() }
            ?: smPrimary?.email?.takeIf { it.isNotBlank() }
            ?: prefs.getString(KEY_EMAIL, null)
        val avatar = jpInfo?.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: smPrimary?.thumbnails?.lastOrNull()?.url?.takeIf { it.isNotBlank() }
            ?: prefs.getString(KEY_AVATAR, null)
        val handle = jpInfo?.channelHandle.orEmpty()

        // 2. Persist into JusPlayer DataStore
        runCatching {
            context.dataStore.edit { settings ->
                settings[InnerTubeCookieKey] = cookie
                if (!visitorData.isNullOrBlank()) settings[VisitorDataKey] = visitorData
                if (!dataSyncId.isNullOrBlank()) settings[DataSyncIdKey] = dataSyncId
                settings[AccountNameKey] = displayName
                if (!email.isNullOrBlank()) settings[AccountEmailKey] = email
                if (handle.isNotBlank()) settings[AccountChannelHandleKey] = handle
                settings[UseLoginForBrowse] = true
            }
        }.onFailure { Log.w(TAG, "Failed saving JusPlayer auth", it) }

        // 3. Persist into SimpMusic DataStore & AccountRepository
        runCatching {
            val ds = simpDataStore()
            ds.setCookie(cookie, smPrimary?.pageId ?: "", smPrimary?.authUser ?: 0)
            ds.setLoggedIn(true)
            if (!visitorData.isNullOrBlank()) ds.setVisitorData(visitorData)
            if (!dataSyncId.isNullOrBlank()) ds.setDataSyncId(dataSyncId)
            ds.putString("AccountName", displayName)
            ds.putString("AccountThumbUrl", avatar.orEmpty())
            val repo = simpAccountRepo()
            smAccounts.forEachIndexed { idx, acc ->
                runCatching {
                    repo.insertGoogleAccount(
                        GoogleAccountEntity(
                            email = acc.email,
                            name = acc.name,
                            thumbnailUrl = acc.thumbnails.lastOrNull()?.url.orEmpty(),
                            cache = cookie,
                            isUsed = idx == 0,
                            netscapeCookie = "",
                            pageId = acc.pageId,
                            authUser = acc.authUser,
                        ),
                    ).lastOrNull()
                }
            }
        }.onFailure { Log.w(TAG, "Failed saving SimpMusic auth", it) }

        // 4. Persist unified Glyphix state
        prefs.edit {
            putBoolean(KEY_SIGNED_IN, true)
            putString(KEY_NAME, displayName)
            putString(KEY_EMAIL, email)
            putString(KEY_AVATAR, avatar)
            putString(KEY_COOKIE, cookie)
            if (!visitorData.isNullOrBlank()) putString(KEY_VISITOR_DATA, visitorData)
            if (!dataSyncId.isNullOrBlank()) putString(KEY_DATA_SYNC_ID, dataSyncId)
        }

        val updated = UnifiedGoogleAccount(
            isSignedIn = true,
            displayName = displayName,
            email = email,
            avatarUrl = avatar,
            isMusicSynced = true,
        )
        _account.value = updated
        if (notifyUi) {
            _syncMessage.value = "Signed in as $displayName"
        }
        withContext(Dispatchers.Main) {
            MainViewModel.instance?.onUnifiedGoogleAccountUpdated(updated)
        }
    }

    fun signOut() {
        scope.launch {
            runCatching {
                YouTube.cookie = null
                YouTube.dataSyncId = null
                context.dataStore.edit { settings ->
                    settings.remove(InnerTubeCookieKey)
                    settings.remove(DataSyncIdKey)
                    settings.remove(AccountNameKey)
                    settings.remove(AccountEmailKey)
                    settings.remove(AccountChannelHandleKey)
                    settings[UseLoginForBrowse] = false
                }
            }
            runCatching {
                val ds = simpDataStore()
                ds.setCookie("", null)
                ds.setLoggedIn(false)
                ds.putString("AccountName", "")
                ds.putString("AccountThumbUrl", "")
            }
            withContext(Dispatchers.Main) {
                runCatching {
                    val cm = CookieManager.getInstance()
                    cm.removeAllCookies(null)
                    cm.flush()
                }
            }
            prefs.edit { clear() }
            val cleared = UnifiedGoogleAccount(isSignedIn = false)
            _account.value = cleared
            withContext(Dispatchers.Main) {
                MainViewModel.instance?.onUnifiedGoogleAccountUpdated(cleared)
            }
        }
    }

    fun mergeCookies(cookieManager: CookieManager, currentUrl: String?): String? {
        val pairs = LinkedHashMap<String, String>()
        val urls = buildList {
            if (!currentUrl.isNullOrBlank()) add(currentUrl)
            addAll(COOKIE_URLS)
        }
        urls.forEach { url ->
            val raw = runCatching { cookieManager.getCookie(url) }.getOrNull() ?: return@forEach
            raw.split(";").forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val k = part.substring(0, idx).trim()
                    val v = part.substring(idx + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) pairs[k] = v
                }
            }
        }
        return pairs.takeIf { it.isNotEmpty() }?.entries?.joinToString("; ") { "${it.key}=${it.value}" }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    fun LoginDialog(onSignedIn: () -> Unit = {}) {
        val visible by showLoginDialog.collectAsState()
        if (!visible) return

        var isFinishing by remember { mutableStateOf(false) }
        var capturedVisitor by remember { mutableStateOf<String?>(null) }
        var capturedSyncId by remember { mutableStateOf<String?>(null) }
        var handled by remember { mutableStateOf(false) }

        Dialog(
            onDismissRequest = { dismissLogin() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { dismissLogin() }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GOOGLE SIGN IN",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = NDot55FontFamily,
                                letterSpacing = 1.5.sp,
                            ),
                        )
                        Text(
                            text = "Syncs Glyphix, JusPlayer & SimpMusic together",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isFinishing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                val cm = CookieManager.getInstance()
                                cm.setAcceptCookie(true)
                                cm.setAcceptThirdPartyCookies(this, true)
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    allowFileAccess = false
                                    allowContentAccess = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                }
                                addJavascriptInterface(
                                    object {
                                        @JavascriptInterface
                                        fun onVisitor(v: String?) {
                                            if (!v.isNullOrBlank()) capturedVisitor = v
                                        }

                                        @JavascriptInterface
                                        fun onSyncId(d: String?) {
                                            if (!d.isNullOrBlank()) capturedSyncId = d
                                        }
                                    },
                                    "GlyphixAuth",
                                )
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView, url: String?) {
                                        super.onPageFinished(view, url)
                                        val isYtMusic = url?.contains("music.youtube.com", ignoreCase = true) == true
                                        if (isYtMusic) {
                                            view.evaluateJavascript(
                                                "(function(){try{var c=window.ytcfg;if(c&&c.get){var v=c.get('VISITOR_DATA');if(v)GlyphixAuth.onVisitor(v);var d=c.get('DATASYNC_ID');if(d)GlyphixAuth.onSyncId(d);}}catch(e){}})()",
                                                null,
                                            )
                                        }
                                        val merged = mergeCookies(cm, url)
                                        if (!handled && isYtMusic && merged != null && merged.contains("SAPISID=")) {
                                            handled = true
                                            isFinishing = true
                                            cm.flush()
                                            onWebSessionCaptured(merged, capturedVisitor, capturedSyncId, onSignedIn)
                                        }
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
