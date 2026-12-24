package com.glyphix.app.spotify

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.browser.customtabs.CustomTabsIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import com.google.gson.Gson
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Manages Spotify OAuth 2.0 PKCE Authentication flow.
 */
class SpotifyAuthManager private constructor(private val context: Context) {

    companion object {
        private const val TAG = "SpotifyAuthManager"
        private const val PREFS_NAME = "glyphix_spotify_auth"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_CODE_VERIFIER = "code_verifier"
        private const val KEY_AUTH_STATE = "oauth_state"
        private const val KEY_AUTH_STARTED_AT = "oauth_started_at"
        private const val KEY_AUTH_CLIENT_ID = "oauth_client_id"
        private const val KEY_TOKEN_CLIENT_ID = "token_client_id"
        private const val KEY_CLIENT_ID = "custom_client_id"

        // Historical public client identifier retained only for an already-issued legacy session.
        // New sign-in requires a maintainer-supplied, authorized registered client with REDIRECT_URI.
        private val OBFUSCATED_CLIENT_PAYLOAD = byteArrayOf(
            0x6B, 0x07, 0x79, 0x1D, 0x78, 0x51, 0x7F, 0x77,
            0x62, 0x01, 0x7A, 0x4D, 0x73, 0x5B, 0x41, 0x72,
            0x63, 0x08, 0x69, 0x2D, 0x79, 0x53, 0x73, 0x22,
            0x38, 0x5E, 0x2A, 0x1F, 0x7A, 0x57, 0x49, 0x22
        )
        private val OBFUSCATION_SALT = byteArrayOf(0x5A, 0x3F, 0x1C, 0x7E, 0x4B, 0x62, 0x29, 0x11)

        fun getDefaultClientId(): String {
            val decoded = ByteArray(OBFUSCATED_CLIENT_PAYLOAD.size) { i ->
                (OBFUSCATED_CLIENT_PAYLOAD[i].toInt() xor OBFUSCATION_SALT[i % OBFUSCATION_SALT.size].toInt()).toByte()
            }
            return String(decoded, Charsets.UTF_8)
        }

        const val REDIRECT_URI = "glyphix://spotify-callback"

        const val SCOPES = "user-read-private user-read-email user-read-playback-state user-modify-playback-state " +
                "user-read-currently-playing playlist-read-private playlist-read-collaborative playlist-modify-public playlist-modify-private user-library-read " +
                "user-top-read user-read-recently-played app-remote-control streaming"

        @Volatile
        private var INSTANCE: SpotifyAuthManager? = null

        fun getInstance(context: Context): SpotifyAuthManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SpotifyAuthManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val httpClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    private val gson = Gson()
    private val scope = CoroutineScope(Dispatchers.IO)
    private val authLock = Any()
    private var generation = 0L

    private data class Exchange(val code: String, val verifier: String, val clientId: String, val generation: Long)
    private data class Refresh(val token: String, val clientId: String, val generation: Long)

    private fun SharedPreferences.Editor.clearPending(): SharedPreferences.Editor =
        remove(KEY_CODE_VERIFIER).remove(KEY_AUTH_STATE).remove(KEY_AUTH_STARTED_AT).remove(KEY_AUTH_CLIENT_ID)

    private val _isLoggedIn = MutableStateFlow(hasValidToken())
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _isAuthenticating = MutableStateFlow(false)
    val isAuthenticating: StateFlow<Boolean> = _isAuthenticating.asStateFlow()

    fun getClientId(): String {
        return prefs.getString(KEY_CLIENT_ID, null)?.takeIf { it.isNotBlank() } ?: getDefaultClientId()
    }

    /** Do not prefill a new login with the unverified legacy client identifier. */
    fun getConfiguredClientId(): String = prefs.getString(KEY_CLIENT_ID, null).orEmpty()

    fun setClientId(clientId: String) {
        synchronized(authLock) {
            // Keep an existing session tied to the client that issued it.
            val editor = prefs.edit()
            if (hasValidToken() && prefs.getString(KEY_TOKEN_CLIENT_ID, null) == null)
                editor.putString(KEY_TOKEN_CLIENT_ID, getClientId())
            generation++
            editor.clearPending().putString(KEY_CLIENT_ID, clientId.trim()).commit()
            _isAuthenticating.value = false
        }
    }

    fun getAccessToken(): String? {
        return prefs.getString(KEY_ACCESS_TOKEN, null)
    }

    fun hasValidToken(): Boolean {
        val token = prefs.getString(KEY_ACCESS_TOKEN, null)
        val refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null)
        return !token.isNullOrEmpty() || !refreshToken.isNullOrEmpty()
    }

    /**
     * Generates PKCE code challenge and opens Spotify OAuth in browser/app.
     */
    fun startAuthentication(activityContext: Context) {
        val codeVerifier = generateCodeVerifier()
        val codeChallenge = generateCodeChallenge(codeVerifier)
        val state = SpotifyOAuthPolicy.newState()
        val started = synchronized(authLock) {
            generation++
            val clientId = prefs.getString(KEY_CLIENT_ID, null)?.trim()?.takeIf { it.isNotBlank() }
            if (clientId == null) {
                prefs.edit().clearPending().commit()
                _isAuthenticating.value = false
                _authError.value = "Configure an authorized Spotify client ID with the registered Glyphix redirect URI first."
                return@synchronized null
            }
            val committed = prefs.edit().clearPending()
                .putString(KEY_CODE_VERIFIER, codeVerifier)
                .putString(KEY_AUTH_STATE, state)
                .putLong(KEY_AUTH_STARTED_AT, System.currentTimeMillis())
                .putString(KEY_AUTH_CLIENT_ID, clientId)
                .commit()
            _authError.value = if (committed) null else "Could not safely start Spotify sign-in."
            _isAuthenticating.value = committed
            if (committed) Pair(clientId, generation) else null
        } ?: return

        val authUri = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", started.first)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", SCOPES)
            .build()

        val launched = try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(activityContext, authUri)
            true
        } catch (_: Exception) {
            try {
                activityContext.startActivity(Intent(Intent.ACTION_VIEW, authUri).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                })
                true
            } catch (_: Exception) { false }
        }
        if (!launched) synchronized(authLock) {
            if (generation == started.second) {
                prefs.edit().clearPending().commit()
                _isAuthenticating.value = false
                _authError.value = "No browser available to start Spotify sign-in."
            }
        }
    }

    /** Reject unsolicited callbacks and atomically consume a matching, fresh PKCE attempt before exchange. */
    fun handleAuthCallback(uri: Uri, onComplete: (Boolean) -> Unit = {}) {
        val callback = SpotifyOAuthPolicy.parseCallback(uri.toString())
        if (callback == null) {
            onComplete(false)
            return
        }
        scope.launch {
            val exchange = synchronized(authLock) {
                val expected = prefs.getString(KEY_AUTH_STATE, null)
                if (!SpotifyOAuthPolicy.matchesState(expected, callback.state)) {
                    // Ignore incorrect/duplicate callbacks; do not interrupt a genuine attempt or login.
                    return@synchronized null
                }
                val verifier = prefs.getString(KEY_CODE_VERIFIER, null)
                val started = prefs.getLong(KEY_AUTH_STARTED_AT, 0)
                val clientId = prefs.getString(KEY_AUTH_CLIENT_ID, null)
                // A matching callback can be consumed only once, including provider errors.
                if (!prefs.edit().clearPending().commit()) {
                    _isAuthenticating.value = false
                    _authError.value = "Could not securely complete Spotify sign-in. Please try again."
                    return@synchronized null
                }
                if (!SpotifyOAuthPolicy.fresh(started, System.currentTimeMillis()) ||
                    !SpotifyOAuthPolicy.validVerifier(verifier) || clientId.isNullOrBlank()) {
                    _isAuthenticating.value = false
                    _authError.value = "Spotify sign-in expired. Start a new sign-in."
                    return@synchronized null
                }
                if (callback.providerError || callback.code.isNullOrBlank()) {
                    _isAuthenticating.value = false
                    _authError.value = "Spotify sign-in was cancelled or declined."
                    return@synchronized null
                }
                _isAuthenticating.value = true
                Exchange(callback.code, verifier!!, clientId, generation)
            }
            if (exchange == null) {
                withContext(Dispatchers.Main) { onComplete(false) }
                return@launch
            }
            val success = exchangeCodeForToken(exchange)
            withContext(Dispatchers.Main) {
                val stillCurrent = synchronized(authLock) {
                    if (generation != exchange.generation) false else {
                        _isAuthenticating.value = false
                        // A failed new attempt must not sign out an existing account.
                        _isLoggedIn.value = hasValidToken()
                        true
                    }
                }
                onComplete(success && stillCurrent)
            }
        }
    }

    private fun failExchange(exchange: Exchange, message: String): Boolean {
        synchronized(authLock) {
            if (generation == exchange.generation) _authError.value = message
        }
        return false
    }

    private suspend fun exchangeCodeForToken(exchange: Exchange): Boolean = withContext(Dispatchers.IO) {
        try {
            val formBody = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", exchange.code)
                .add("redirect_uri", REDIRECT_URI)
                .add("client_id", exchange.clientId)
                .add("code_verifier", exchange.verifier)
                .build()
            val request = Request.Builder().url("https://accounts.spotify.com/api/token").post(formBody).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Spotify token exchange failed (HTTP ${response.code})")
                    return@withContext failExchange(exchange, "Spotify sign-in failed (HTTP ${response.code}).")
                }
                val tokenResponse = response.body?.let { body ->
                    if (body.contentLength() > 65_536) null else
                        body.string().takeIf { it.length <= 65_536 }?.let { gson.fromJson(it, SpotifyTokenResponse::class.java) }
                } ?: return@withContext failExchange(exchange, "Spotify returned an invalid token response.")
                val saved = synchronized(authLock) {
                    generation == exchange.generation && saveTokensLocked(tokenResponse, exchange.clientId)
                }
                if (!saved) failExchange(exchange, "Spotify sign-in could not be saved.")
                saved
            }
        } catch (_: Exception) {
            Log.w(TAG, "Spotify token exchange failed")
            failExchange(exchange, "Network error connecting to Spotify.")
        }
    }

    suspend fun refreshAccessToken(): String? = withContext(Dispatchers.IO) {
        val refresh = synchronized(authLock) {
            val token = prefs.getString(KEY_REFRESH_TOKEN, null) ?: return@synchronized null
            Refresh(token, prefs.getString(KEY_TOKEN_CLIENT_ID, null) ?: getClientId(), generation)
        } ?: return@withContext null
        try {
            val formBody = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refresh.token)
                .add("client_id", refresh.clientId)
                .build()
            val request = Request.Builder().url("https://accounts.spotify.com/api/token").post(formBody).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Spotify token refresh failed (HTTP ${response.code})")
                    return@withContext null
                }
                val tokenResponse = response.body?.let { body ->
                    if (body.contentLength() > 65_536) null else
                        body.string().takeIf { it.length <= 65_536 }?.let { gson.fromJson(it, SpotifyTokenResponse::class.java) }
                } ?: return@withContext null
                synchronized(authLock) {
                    if (generation == refresh.generation &&
                        prefs.getString(KEY_REFRESH_TOKEN, null) == refresh.token &&
                        saveTokensLocked(tokenResponse, refresh.clientId, refresh.token)) tokenResponse.accessToken
                    else null // A logout, account change or newer refresh won the race.
                }
            }
        } catch (_: Exception) {
            Log.w(TAG, "Spotify token refresh failed")
            null
        }
    }

    /** Caller holds authLock; never retain an old account's refresh token after a new successful login. */
    private fun saveTokensLocked(tokenResponse: SpotifyTokenResponse, clientId: String, defaultRefreshToken: String? = null): Boolean {
        if (tokenResponse.accessToken.isNullOrBlank() || tokenResponse.accessToken.length > 8192 ||
            !tokenResponse.tokenType.equals("Bearer", ignoreCase = true) ||
            tokenResponse.expiresIn !in 1L..86_400L) return false
        val refreshToken = tokenResponse.refreshToken ?: defaultRefreshToken
        if (refreshToken != null && (refreshToken.isBlank() || refreshToken.length > 8192)) return false
        val expiresAt = System.currentTimeMillis() + (tokenResponse.expiresIn * 1000L) - (60 * 1000L)
        val editor = prefs.edit()
            .putString(KEY_ACCESS_TOKEN, tokenResponse.accessToken)
            .putLong(KEY_EXPIRES_AT, expiresAt)
            .putString(KEY_TOKEN_CLIENT_ID, clientId)
        if (refreshToken != null) editor.putString(KEY_REFRESH_TOKEN, refreshToken)
        else editor.remove(KEY_REFRESH_TOKEN)
        val saved = editor.commit()
        if (saved) _isLoggedIn.value = true
        return saved
    }

    fun logout() {
        synchronized(authLock) {
            generation++ // Prevent in-flight token exchange or refresh from re-creating a logged-out session.
            val cleared = prefs.edit().clearPending()
                .remove(KEY_ACCESS_TOKEN)
                .remove(KEY_REFRESH_TOKEN)
                .remove(KEY_EXPIRES_AT)
                .remove(KEY_TOKEN_CLIENT_ID)
                .commit()
            _isLoggedIn.value = false
            _isAuthenticating.value = false
            _authError.value = if (cleared) null else "Could not persist the Spotify logout. Try again."
        }
    }

    private fun generateCodeVerifier(): String {
        val secureRandom = SecureRandom()
        val code = ByteArray(64)
        secureRandom.nextBytes(code)
        return Base64.encodeToString(code, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun generateCodeChallenge(verifier: String): String {
        val bytes = verifier.toByteArray(Charsets.US_ASCII)
        val messageDigest = MessageDigest.getInstance("SHA-256")
        messageDigest.update(bytes, 0, bytes.size)
        val digest = messageDigest.digest()
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
