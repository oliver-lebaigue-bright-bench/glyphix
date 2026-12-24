package com.glyphix.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.os.Build
import android.os.SystemClock
import android.os.Vibrator
import android.os.VibratorManager
import android.graphics.Bitmap
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.glyphix.app.BuildConfig
import com.glyphix.app.R
import com.glyphix.app.logic.*
import com.glyphix.app.model.*
import com.glyphix.app.service.AudioCaptureService
import com.glyphix.app.util.AnalyticsHelper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.palette.graphics.Palette
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.pow
import kotlin.math.sqrt

enum class Tab(val label: String, val labelRes: Int) {
    Music("Music", R.string.tab_music),
    Audio("Audio", R.string.tab_audio), 
    Leaderboard("Leaderboard", R.string.tab_leaderboard),
    Glyphs("Glyphs", R.string.tab_glyphs), 
    Spotify("Spotify", R.string.tab_spotify),
    Info("Info", R.string.tab_info),
    Haptics("Haptics", R.string.tab_haptics), 
    Flashlight("Flashlight", R.string.tab_flashlight), 
    Settings("Settings", R.string.tab_settings);
}

data class AudioRoute(
    val storageKey: String,
    val displayName: String,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        var instance: MainViewModel? = null
            private set
    }


    private var authStateListener: FirebaseAuth.AuthStateListener? = null
    val ctx = application
    val communityRepository = CommunityRepository()
    val announcementRepository = AnnouncementRepository()
    val leaderboardRepository = LeaderboardRepository()
    val globalStatsRepository = GlobalStatsRepository()
    val userRepository = UserRepository()
    val analytics = AnalyticsHelper(application)
    val spotifyAuthManager = com.glyphix.app.spotify.SpotifyAuthManager.getInstance(application)
    val spotifyRepository = com.glyphix.app.spotify.SpotifyRepository.getInstance(application)

    val _isSpotifyInputActive = MutableStateFlow(false)
    val isSpotifyInputActive: StateFlow<Boolean> = _isSpotifyInputActive.asStateFlow()

    fun setSpotifyInputActive(active: Boolean) {
        _isSpotifyInputActive.value = active
    }

    val hasHapticMotor: Boolean by lazy {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vibratorManager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator?.hasVibrator() == true
    }

    val hasFlashlight: Boolean by lazy {
        ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
    }

    val _flashlightIntensityLevels = MutableStateFlow(FlashlightEngine.detectTorchIntensityLevels(application))
    val flashlightIntensityLevels = _flashlightIntensityLevels.asStateFlow()

    val _flashlightLevel = MutableStateFlow(0)
    val flashlightLevel = _flashlightLevel.asStateFlow()

    val _userProfile = MutableStateFlow<UserProfile?>(null)
    val userProfile = _userProfile.asStateFlow()

    val _totalVisualizedTime = MutableStateFlow(0L)
    val totalVisualizedTime = _totalVisualizedTime.asStateFlow()

    val _networkPacketsReceived = MutableStateFlow(0)
    val networkPacketsReceived = _networkPacketsReceived.asStateFlow()

    fun setNetworkPacketsReceived(count: Int) {
        _networkPacketsReceived.value = count
    }

    val _pcPacketsSent = MutableStateFlow(0)
    val pcPacketsSent = _pcPacketsSent.asStateFlow()

    val _desktopSyncDirection = MutableStateFlow("PHONE_TO_PC")
    val desktopSyncDirection = _desktopSyncDirection.asStateFlow()

    val _pcCompanionIp = MutableStateFlow("")
    val pcCompanionIp = _pcCompanionIp.asStateFlow()

    val _isPcStreamingActive = MutableStateFlow(false)
    val isPcStreamingActive = _isPcStreamingActive.asStateFlow()

    fun setPcPacketsSent(count: Int) {
        _pcPacketsSent.value = count
    }

    fun setDesktopSyncDirection(direction: String) {
        _desktopSyncDirection.value = direction
    }

    fun setPcCompanionIp(ip: String) {
        _pcCompanionIp.value = ip
    }

    fun setPcStreamingActive(active: Boolean) {
        _isPcStreamingActive.value = active
    }

    val _totalIdleTime = MutableStateFlow(0L)
    val totalIdleTime = _totalIdleTime.asStateFlow()

    val _totalActiveTime = MutableStateFlow(0L)
    val totalActiveTime = _totalActiveTime.asStateFlow()

    val _totalGlyphTime = MutableStateFlow(0L)
    val totalGlyphTime = _totalGlyphTime.asStateFlow()

    val _totalHapticTime = MutableStateFlow(0L)
    val totalHapticTime = _totalHapticTime.asStateFlow()

    val _totalFlashlightTime = MutableStateFlow(0L)
    val totalFlashlightTime = _totalFlashlightTime.asStateFlow()

    val _todayUsageMs = MutableStateFlow(0L)
    val todayUsageMs = _todayUsageMs.asStateFlow()

    val _weeklyUsageMs = MutableStateFlow(0L)
    val weeklyUsageMs = _weeklyUsageMs.asStateFlow()

    val _userNickname = MutableStateFlow("Anonymous")
    val userNickname = _userNickname.asStateFlow()

    val _userId = MutableStateFlow<String?>(null)
    val userId = _userId.asStateFlow()

    val _isAnonymous = MutableStateFlow(true)
    val isAnonymous = _isAnonymous.asStateFlow()

    val _unifiedGoogleAccount = MutableStateFlow(com.glyphix.app.music.UnifiedGoogleAccount())
    val unifiedGoogleAccount = _unifiedGoogleAccount.asStateFlow()

    fun onUnifiedGoogleAccountUpdated(account: com.glyphix.app.music.UnifiedGoogleAccount) {
        _unifiedGoogleAccount.value = account
        val firebaseSignedIn = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.let { !it.isAnonymous } == true
        _isAnonymous.value = !account.isSignedIn && !firebaseSignedIn
        if (account.isSignedIn) {
            val name = account.displayName?.takeIf { it.isNotBlank() } ?: _userNickname.value
            _userNickname.value = name
            val current = _userProfile.value
            _userProfile.value = current?.copy(
                displayName = name,
                profilePictureUrl = account.avatarUrl ?: current.profilePictureUrl,
            ) ?: UserProfile(
                userId = _userId.value ?: "google_${account.email ?: name}",
                displayName = name,
                profilePictureUrl = account.avatarUrl,
                totalVisualizedTime = _totalVisualizedTime.value,
                createdAt = System.currentTimeMillis(),
            )
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE).edit {
                putString("user_nickname", name)
            }
        } else if (!firebaseSignedIn) {
            _userNickname.value = "Anonymous"
            _userProfile.value = null
        }
    }

    fun runGlyphTestSweep() {
        MainActivity.serviceStatic?.runGlyphTestSweep()
    }

    sealed class AppUpdateStatus {
        object Idle : AppUpdateStatus()
        object Checking : AppUpdateStatus()
        data class Available(
            val version: String,
            val url: String,
            val apkUrl: String? = null,
            val title: String? = null,
            val changelog: String? = null
        ) : AppUpdateStatus()
        data class Downloading(val progress: Float) : AppUpdateStatus()
        object UpToDate : AppUpdateStatus()
        data class Error(val message: String) : AppUpdateStatus()
    }
    private val _appUpdateStatus = MutableStateFlow<AppUpdateStatus>(AppUpdateStatus.Idle)
    val appUpdateStatus = _appUpdateStatus.asStateFlow()

    sealed class LicenseStatus {
        object Loading : LicenseStatus()
        data class Success(val content: String) : LicenseStatus()
        data class Error(val message: String) : LicenseStatus()
    }
    private fun loadBundledLicense(): String {
        return try {
            ctx.assets.open("LICENSE").bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            ""
        }
    }

    private val _licenseStatus = MutableStateFlow<LicenseStatus>(
        loadBundledLicense().takeIf { it.isNotBlank() }?.let { LicenseStatus.Success(it) } ?: LicenseStatus.Loading
    )
    val licenseStatus = _licenseStatus.asStateFlow()

    private val _isShowingLicense = MutableStateFlow(false)
    val isShowingLicense = _isShowingLicense.asStateFlow()
    fun showLicense() { 
        _isShowingLicense.value = true 
        if (_licenseStatus.value !is LicenseStatus.Success) {
            fetchLicense()
        }
    }
    fun hideLicense() { _isShowingLicense.value = false }

    fun fetchLicense() {
        viewModelScope.launch(Dispatchers.IO) {
            if (_licenseStatus.value !is LicenseStatus.Success) {
                _licenseStatus.value = LicenseStatus.Loading
            }
            var connection: HttpURLConnection? = null
            try {
                val url = URL("https://raw.githubusercontent.com/oliver-lebaigue-bright-bench/glyphix/main/LICENSE?t=${System.currentTimeMillis()}")
                connection = url.openConnection() as HttpURLConnection
                connection.useCaches = false
                connection.connectTimeout = 5000
                connection.readTimeout = 5000

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val content = connection.inputStream.bufferedReader().use { it.readText() }
                    if (content.isNotBlank()) {
                        _licenseStatus.value = LicenseStatus.Success(content)
                    }
                } else if (_licenseStatus.value !is LicenseStatus.Success) {
                    val bundled = loadBundledLicense()
                    if (bundled.isNotBlank()) {
                        _licenseStatus.value = LicenseStatus.Success(bundled)
                    } else {
                        _licenseStatus.value = LicenseStatus.Error("Failed to load license: ${connection.responseCode}")
                    }
                }
            } catch (e: Exception) {
                if (_licenseStatus.value !is LicenseStatus.Success) {
                    val bundled = loadBundledLicense()
                    if (bundled.isNotBlank()) {
                        _licenseStatus.value = LicenseStatus.Success(bundled)
                    } else {
                        _licenseStatus.value = LicenseStatus.Error(e.message ?: "Unknown error")
                    }
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private val _isShowingCommunity = MutableStateFlow(false)
    val isShowingCommunity = _isShowingCommunity.asStateFlow()
    fun showCommunity() { _isShowingCommunity.value = true }
    fun hideCommunity() { _isShowingCommunity.value = false }

    private val _isShowingEditor = MutableStateFlow(false)
    val isShowingEditor = _isShowingEditor.asStateFlow()
    private val _editingPresetKey = MutableStateFlow<String?>(null)
    val editingPresetKey = _editingPresetKey.asStateFlow()

    fun showEditor(presetKey: String? = null) {
        _editingPresetKey.value = presetKey
        _isShowingEditor.value = true
    }
    fun hideEditor() {
        _editingPresetKey.value = null
        _isShowingEditor.value = false
    }

    private val _isShowingProfileSetup = MutableStateFlow(false)
    val isShowingProfileSetup = _isShowingProfileSetup.asStateFlow()
    fun showProfileSetup() { _isShowingProfileSetup.value = true }
    fun hideProfileSetup() { _isShowingProfileSetup.value = false }

    private val _isShowingProfile = MutableStateFlow(false)
    val isShowingProfile = _isShowingProfile.asStateFlow()
    fun showProfile() { _isShowingProfile.value = true }
    fun hideProfile() { _isShowingProfile.value = false }

    private val _isShowingAbout = MutableStateFlow(false)
    val isShowingAbout = _isShowingAbout.asStateFlow()
    fun showAbout() { _isShowingAbout.value = true }
    fun hideAbout() { _isShowingAbout.value = false }

    private val _isShowingStats = MutableStateFlow(false)
    val isShowingStats = _isShowingStats.asStateFlow()
    fun showStats() { _isShowingStats.value = true }
    fun hideStats() { _isShowingStats.value = false }

    fun updateDisplayName(name: String) {
        val current = _userProfile.value
        val updated = current?.copy(displayName = name) ?: UserProfile(
            userId = userId.value ?: "anon",
            displayName = name,
            createdAt = System.currentTimeMillis()
        )
        _userProfile.value = updated
        _userNickname.value = name
        viewModelScope.launch(Dispatchers.IO) {
            userRepository.saveUserProfile(updated)
        }
    }

    fun updateProfile(name: String) = updateDisplayName(name)

    private val _isHamburgerMenuOpen = MutableStateFlow(false)
    val isHamburgerMenuOpen = _isHamburgerMenuOpen.asStateFlow()
    fun setHamburgerMenuOpen(open: Boolean) { _isHamburgerMenuOpen.value = open }
    fun toggleHamburgerMenu() { _isHamburgerMenuOpen.value = !_isHamburgerMenuOpen.value }

    private val _isFabMenuExpanded = MutableStateFlow(false)
    val isFabMenuExpanded = _isFabMenuExpanded.asStateFlow()
    fun setFabMenuExpanded(expanded: Boolean) { _isFabMenuExpanded.value = expanded }
    fun toggleFabMenu() { _isFabMenuExpanded.value = !_isFabMenuExpanded.value }


    private val _flashlightMultiIntensityForced = MutableStateFlow(false)
    val flashlightMultiIntensityForced = _flashlightMultiIntensityForced.asStateFlow()
    fun setFlashlightMultiIntensityForced(forced: Boolean) {
        _flashlightMultiIntensityForced.value = forced
        MainActivity.serviceStatic?.setFlashlightMultiIntensityForced(forced)
        MainActivity.serviceStatic?.let {
            setFlashlightIntensityLevels(it.flashlightIntensityLevels)
        }
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("flashlight_multi_intensity_forced", forced) }
        }
    }

    private val _m3eEnabled = MutableStateFlow(true)
    val m3eEnabled = _m3eEnabled.asStateFlow()
    fun setM3EEnabled(enabled: Boolean) {
        _m3eEnabled.value = enabled
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("m3e_enabled", enabled) }
        }
    }

    private val _uiAmplitudeSyncEnabled = MutableStateFlow(true)
    val uiAmplitudeSyncEnabled = _uiAmplitudeSyncEnabled.asStateFlow()
    fun setUiAmplitudeSyncEnabled(enabled: Boolean) {
        _uiAmplitudeSyncEnabled.value = enabled
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("ui_amplitude_sync_enabled", enabled) }
        }
    }

    private val _bananaModeEnabled = MutableStateFlow(false)
    val bananaModeEnabled = _bananaModeEnabled.asStateFlow()
    fun setBananaModeEnabled(enabled: Boolean) {
        _bananaModeEnabled.value = enabled
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("banana_mode_enabled", enabled) }
        }
    }

    private val _hideNoveltyMode = MutableStateFlow(false)
    val hideNoveltyMode = _hideNoveltyMode.asStateFlow()
    fun setHideNoveltyMode(hidden: Boolean) {
        _hideNoveltyMode.value = hidden
        ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
            .edit { putBoolean("hide_novelty_mode", hidden) }
    }

    private val _overlayWidth = MutableStateFlow(120)
    val overlayWidth = _overlayWidth.asStateFlow()
    fun setOverlayWidth(width: Int) {
        _overlayWidth.value = width
        MainActivity.serviceStatic?.setOverlayWidth(width)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putInt("overlay_width", width) }
        }
    }

    private val _overlayTopEnabled = MutableStateFlow(true)
    val overlayTopEnabled = _overlayTopEnabled.asStateFlow()
    fun setOverlayTopEnabled(enabled: Boolean) {
        _overlayTopEnabled.value = enabled
        MainActivity.serviceStatic?.setOverlayTopEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("overlay_top_enabled", enabled) }
        }
    }

    private val _overlayBottomEnabled = MutableStateFlow(false)
    val overlayBottomEnabled = _overlayBottomEnabled.asStateFlow()
    fun setOverlayBottomEnabled(enabled: Boolean) {
        _overlayBottomEnabled.value = enabled
        MainActivity.serviceStatic?.setOverlayBottomEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("overlay_bottom_enabled", enabled) }
        }
    }

    private val _overlayHeight = MutableStateFlow(12)
    val overlayHeight = _overlayHeight.asStateFlow()
    fun setOverlayHeight(height: Int) {
        _overlayHeight.value = height
        MainActivity.serviceStatic?.setOverlayHeight(height)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putInt("overlay_height", height) }
        }
    }

    private val _overlayHeightBottom = MutableStateFlow(12)
    val overlayHeightBottom = _overlayHeightBottom.asStateFlow()
    fun setOverlayHeightBottom(height: Int) {
        _overlayHeightBottom.value = height
        MainActivity.serviceStatic?.setOverlayHeightBottom(height)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putInt("overlay_height_bottom", height) }
        }
    }

    private val _overlayYOffset = MutableStateFlow(2)
    val overlayYOffset = _overlayYOffset.asStateFlow()
    fun setOverlayYOffset(offset: Int) {
        _overlayYOffset.value = offset
        MainActivity.serviceStatic?.setOverlayYOffset(offset)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putInt("overlay_y_offset", offset) }
        }
    }

    private val _overlaySensitivity = MutableStateFlow(1.0f)
    val overlaySensitivity = _overlaySensitivity.asStateFlow()
    fun setOverlaySensitivity(sensitivity: Float) {
        _overlaySensitivity.value = sensitivity
        MainActivity.serviceStatic?.setOverlaySensitivity(sensitivity)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("overlay_sensitivity", sensitivity) }
        }
    }

    private val _overlaySensitivityBottom = MutableStateFlow(1.0f)
    val overlaySensitivityBottom = _overlaySensitivityBottom.asStateFlow()
    fun setOverlaySensitivityBottom(sensitivity: Float) {
        _overlaySensitivityBottom.value = sensitivity
        MainActivity.serviceStatic?.setOverlaySensitivityBottom(sensitivity)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("overlay_sensitivity_bottom", sensitivity) }
        }
    }

    private val _edgeVisualizerEnabled = MutableStateFlow(false)
    val edgeVisualizerEnabled = _edgeVisualizerEnabled.asStateFlow()
    fun setEdgeVisualizerEnabled(enabled: Boolean) {
        _edgeVisualizerEnabled.value = enabled
        MainActivity.serviceStatic?.setEdgeVisualizerEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("edge_visualizer_enabled", enabled) }
        }
    }

    private val _edgeThickness = MutableStateFlow(12)
    val edgeThickness = _edgeThickness.asStateFlow()
    fun setEdgeThickness(thickness: Int) {
        _edgeThickness.value = thickness
        MainActivity.serviceStatic?.setEdgeThickness(thickness)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putInt("edge_thickness", thickness) }
        }
    }

    private val _edgeSensitivity = MutableStateFlow(1.0f)
    val edgeSensitivity = _edgeSensitivity.asStateFlow()
    fun setEdgeSensitivity(sensitivity: Float) {
        _edgeSensitivity.value = sensitivity
        MainActivity.serviceStatic?.setEdgeSensitivity(sensitivity)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("edge_sensitivity", sensitivity) }
        }
    }

    private val _edgeBarCountHoriz = MutableStateFlow(20)
    val edgeBarCountHoriz = _edgeBarCountHoriz.asStateFlow()
    fun setEdgeBarCountHoriz(count: Int) {
        _edgeBarCountHoriz.value = count
        MainActivity.serviceStatic?.setEdgeBarCounts(count, _edgeBarCountVert.value)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putInt("edge_bar_count_horiz", count) }
        }
    }

    private val _edgeBarCountVert = MutableStateFlow(40)
    val edgeBarCountVert = _edgeBarCountVert.asStateFlow()
    fun setEdgeBarCountVert(count: Int) {
        _edgeBarCountVert.value = count
        MainActivity.serviceStatic?.setEdgeBarCounts(_edgeBarCountHoriz.value, count)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putInt("edge_bar_count_vert", count) }
        }
    }

    private val _edgeCornerRadius = MutableStateFlow(2f)
    val edgeCornerRadius = _edgeCornerRadius.asStateFlow()
    fun setEdgeCornerRadius(radius: Float) {
        _edgeCornerRadius.value = radius
        MainActivity.serviceStatic?.setEdgeCornerRadius(radius)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("edge_corner_radius", radius) }
        }
    }

    private val _edgeTopEnabled = MutableStateFlow(true)
    val edgeTopEnabled = _edgeTopEnabled.asStateFlow()
    fun setEdgeTopEnabled(enabled: Boolean) {
        _edgeTopEnabled.value = enabled
        MainActivity.serviceStatic?.setEdgeTopEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("edge_top_enabled", enabled) }
        }
    }

    private val _edgeBottomEnabled = MutableStateFlow(true)
    val edgeBottomEnabled = _edgeBottomEnabled.asStateFlow()
    fun setEdgeBottomEnabled(enabled: Boolean) {
        _edgeBottomEnabled.value = enabled
        MainActivity.serviceStatic?.setEdgeBottomEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("edge_bottom_enabled", enabled) }
        }
    }

    private val _lensVisualizerEnabled = MutableStateFlow(false)
    val lensVisualizerEnabled = _lensVisualizerEnabled.asStateFlow()
    fun setLensVisualizerEnabled(enabled: Boolean) {
        _lensVisualizerEnabled.value = enabled
        MainActivity.serviceStatic?.setLensVisualizerEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("lens_visualizer_enabled", enabled) }
        }
    }

    private val _lensVisualizerRadius = MutableStateFlow(16f)
    val lensVisualizerRadius = _lensVisualizerRadius.asStateFlow()
    fun setLensVisualizerRadius(radius: Float) {
        _lensVisualizerRadius.value = radius
        MainActivity.serviceStatic?.setLensVisualizerRadius(radius)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("lens_visualizer_radius", radius) }
        }
    }

    private val _lensVisualizerX = MutableStateFlow(0.50f)
    val lensVisualizerX = _lensVisualizerX.asStateFlow()
    fun setLensVisualizerX(x: Float) {
        _lensVisualizerX.value = x
        MainActivity.serviceStatic?.setLensVisualizerX(x)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("lens_visualizer_x", x) }
        }
    }

    private val _lensVisualizerY = MutableStateFlow(0.03f)
    val lensVisualizerY = _lensVisualizerY.asStateFlow()
    fun setLensVisualizerY(y: Float) {
        _lensVisualizerY.value = y
        MainActivity.serviceStatic?.setLensVisualizerY(y)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("lens_visualizer_y", y) }
        }
    }

    private val _lensVisualizerBarWidth = MutableStateFlow(1f)
    val lensVisualizerBarWidth = _lensVisualizerBarWidth.asStateFlow()
    fun setLensVisualizerBarWidth(width: Float) {
        _lensVisualizerBarWidth.value = width
        MainActivity.serviceStatic?.setLensVisualizerBarWidth(width)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("lens_visualizer_bar_width", width) }
        }
    }

    private val _lensVisualizerMaxHeight = MutableStateFlow(5f)
    val lensVisualizerMaxHeight = _lensVisualizerMaxHeight.asStateFlow()
    fun setLensVisualizerMaxHeight(height: Float) {
        _lensVisualizerMaxHeight.value = height
        MainActivity.serviceStatic?.setLensVisualizerMaxHeight(height)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("lens_visualizer_max_height", height) }
        }
    }

    private val _lensVisualizerBarCount = MutableStateFlow(35)
    val lensVisualizerBarCount = _lensVisualizerBarCount.asStateFlow()
    fun setLensVisualizerBarCount(count: Int) {
        _lensVisualizerBarCount.value = count
        MainActivity.serviceStatic?.setLensVisualizerBarCount(count)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putInt("lens_visualizer_bar_count", count) }
        }
    }

    private val _lensVisualizerSensitivity = MutableStateFlow(0.32f)
    val lensVisualizerSensitivity = _lensVisualizerSensitivity.asStateFlow()
    fun setLensVisualizerSensitivity(sensitivity: Float) {
        _lensVisualizerSensitivity.value = sensitivity
        MainActivity.serviceStatic?.setLensVisualizerSensitivity(sensitivity)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("lens_visualizer_sensitivity", sensitivity) }
        }
    }

    private val _selectedTheme = MutableStateFlow("Default")
    val selectedTheme = _selectedTheme.asStateFlow()
    fun setSelectedTheme(theme: String) {
        _selectedTheme.value = theme
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("selected_theme", theme) }
        }
    }

    private val _selectedFont = MutableStateFlow("Rondana")
    val selectedFont = _selectedFont.asStateFlow()
    fun setSelectedFont(font: String) {
        _selectedFont.value = font
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("selected_font", font) }
        }
    }

    suspend fun fetchGitHubReleases(): List<Announcement> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL("https://api.github.com/repos/oliver-lebaigue-bright-bench/glyphix/releases?per_page=10")
            connection = url.openConnection() as HttpURLConnection
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Glyphix-App")
            connection.connectTimeout = 10000
            connection.readTimeout = 15000

            val responseCode = connection.responseCode
            if (responseCode == HttpURLConnection.HTTP_OK) {
                val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                val jsonArray = JSONArray(responseText)
                val releases = mutableListOf<Announcement>()
                for (i in 0 until jsonArray.length()) {
                    val relObj = jsonArray.getJSONObject(i)
                    val tagName = relObj.optString("tag_name", "")
                    val name = relObj.optString("name", "").ifBlank { tagName }
                    val body = relObj.optString("body", "")
                    val htmlUrl = relObj.optString("html_url", "")
                    val publishedAt = relObj.optString("published_at", "")
                    val id = "gh_rel_${relObj.optLong("id", System.currentTimeMillis())}"

                    var timestamp = System.currentTimeMillis()
                    if (publishedAt.isNotBlank()) {
                        timestamp = try {
                            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
                            sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
                            sdf.parse(publishedAt)?.time ?: System.currentTimeMillis()
                        } catch (_: Exception) {
                            System.currentTimeMillis()
                        }
                    }

                    var apkUrl: String? = null
                    var bestRank = Int.MAX_VALUE
                    val assets = relObj.optJSONArray("assets")
                    if (assets != null) {
                        for (j in 0 until assets.length()) {
                            val asset = assets.getJSONObject(j)
                            val candidate = asset.optString("browser_download_url")
                            val rank = com.glyphix.app.logic.update.ReleaseAssets.rank(asset.optString("name"), android.os.Build.SUPPORTED_ABIS)
                            if (rank < bestRank && com.glyphix.app.logic.update.UpdatePolicy.allowedAsset(candidate)) {
                                apkUrl = candidate
                                bestRank = rank
                            }
                        }
                    }

                    releases.add(
                        Announcement(
                            id = id,
                            title = name,
                            message = body.ifBlank { "New release $tagName is available on GitHub." },
                            timestamp = timestamp,
                            style = "UPDATE",
                            link = htmlUrl.takeIf { it.isNotBlank() },
                            linkText = "View on GitHub",
                            apkUrl = apkUrl,
                            version = tagName
                        )
                    )
                }
                releases
            } else {
                Log.w("MainViewModel", "Failed to fetch GitHub releases: HTTP $responseCode")
                emptyList()
            }
        } catch (e: Exception) {
            Log.e("MainViewModel", "Error fetching GitHub releases", e)
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean =
        com.glyphix.app.logic.update.ReleaseVersion.isNewer(remoteVersion, currentVersion)

    fun checkAppUpdate(userInitiated: Boolean = true) {
        viewModelScope.launch {
            _appUpdateStatus.value = AppUpdateStatus.Checking
            try {
                val releases = fetchGitHubReleases()
                if (releases.isNotEmpty()) {
                    _gitHubReleases.value = releases
                    val latestRelease = releases.firstOrNull()
                    if (latestRelease != null && latestRelease.version != null && isNewerVersion(latestRelease.version, BuildConfig.VERSION_NAME)) {
                        _appUpdateStatus.value = AppUpdateStatus.Available(
                            version = latestRelease.version,
                            url = latestRelease.link ?: "https://github.com/oliver-lebaigue-bright-bench/glyphix/releases",
                            apkUrl = latestRelease.apkUrl,
                            title = latestRelease.title,
                            changelog = latestRelease.message
                        )

                        val sharedPrefs = ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                        val lastSeenId = sharedPrefs.getString("last_seen_announcement_id", "")
                        if (latestRelease.id != lastSeenId) {
                            _latestAnnouncement.value = latestRelease
                            _showAnnouncementModal.value = true
                        }
                    } else {
                        _appUpdateStatus.value = AppUpdateStatus.UpToDate
                    }
                } else {
                    if (userInitiated) {
                        _appUpdateStatus.value = AppUpdateStatus.Error("Failed to fetch releases")
                    } else {
                        _appUpdateStatus.value = AppUpdateStatus.UpToDate
                    }
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Update check failed", e)
                if (userInitiated) {
                    _appUpdateStatus.value = AppUpdateStatus.Error(e.message ?: "Failed to check for updates")
                } else {
                    _appUpdateStatus.value = AppUpdateStatus.UpToDate
                }
            }
        }
    }

    fun downloadAndInstallUpdate(apkUrl: String, versionName: String) {
        if (_appUpdateStatus.value is AppUpdateStatus.Downloading) return
        _appUpdateStatus.value = AppUpdateStatus.Downloading(0f)
        viewModelScope.launch(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            var partial: File? = null
            var keep = false
            try {
                require(com.glyphix.app.logic.update.UpdatePolicy.allowedAsset(apkUrl)) {
                    "Update must come from the official Glyphix GitHub release."
                }
                var currentUrl = apkUrl
                var ready = false
                repeat(6) {
                    if (!ready) {
                        require(com.glyphix.app.logic.update.UpdatePolicy.allowedRedirect(currentUrl)) { "Untrusted update redirect." }
                        val conn = URL(currentUrl).openConnection() as HttpURLConnection
                        connection = conn
                        conn.instanceFollowRedirects = false
                        conn.setRequestProperty("User-Agent", "Glyphix-App")
                        conn.connectTimeout = 15000
                        conn.readTimeout = 60000
                        val status = conn.responseCode
                        if (status in listOf(301, 302, 303, 307, 308)) {
                            val location = conn.getHeaderField("Location") ?: error("Missing redirect.")
                            currentUrl = java.net.URI(currentUrl).resolve(location).toString()
                            conn.disconnect()
                            connection = null
                        } else {
                            require(status == HttpURLConnection.HTTP_OK) { "Download failed: HTTP $status" }
                            ready = true
                        }
                    }
                }
                val conn = connection?.takeIf { ready } ?: error("Too many redirects.")
                val fileLength = conn.contentLengthLong
                val limit = com.glyphix.app.logic.update.UpdatePolicy.MAX_BYTES
                require(fileLength <= limit) { "Update exceeds the download size limit." }
                val updates = File(ctx.cacheDir, "verified_updates").apply { mkdirs() }
                val destination = File.createTempFile("glyphix-update-", ".apk", updates)
                partial = destination
                var total = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(destination).use { output ->
                        val buffer = ByteArray(32768)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= limit) { "Update exceeds the download size limit." }
                            output.write(buffer, 0, n)
                            if (fileLength > 0) _appUpdateStatus.value = AppUpdateStatus.Downloading((total.toDouble()/fileLength).toFloat().coerceIn(0f,1f))
                        }
                    }
                }
                require(total > 0 && (fileLength <= 0 || total == fileLength)) { "Incomplete update download." }
                require(verifyUpdatePackage(destination, versionName)) {
                    "This APK does not match the installed Glyphix package, signing certificate, or requested release version."
                }
                withContext(Dispatchers.Main) {
                    if (installApk(destination)) {
                        keep = true
                        _appUpdateStatus.value = AppUpdateStatus.Idle
                    } else _appUpdateStatus.value = AppUpdateStatus.Error("Unable to open Android's package installer.")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _appUpdateStatus.value = AppUpdateStatus.Idle
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    val error = e.message ?: "Update verification failed"
                    Toast.makeText(ctx, error, Toast.LENGTH_SHORT).show()
                    _appUpdateStatus.value = AppUpdateStatus.Error(error)
                }
            } finally {
                connection?.disconnect()
                if (!keep) partial?.delete()
            }
        }
    }

    /** PackageManager inspects the archive; the system installer independently enforces signing. */
    @Suppress("DEPRECATION")
    private fun verifyUpdatePackage(file: File, requestedVersion: String): Boolean {
        return try {
            val pm = ctx.packageManager
            val modern = android.os.Build.VERSION.SDK_INT >= 28
            val flags = if (modern) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
            val installed = pm.getPackageInfo(ctx.packageName, flags)
            val candidate = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
            fun code(info: android.content.pm.PackageInfo): Long = if (modern) info.longVersionCode else info.versionCode.toLong()
            fun signers(info: android.content.pm.PackageInfo): Set<String> {
                val signatures = if (modern) info.signingInfo?.apkContentsSigners else info.signatures
                return signatures.orEmpty().map { signature ->
                    java.security.MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 0xff) }
                }.toSet()
            }
            val flagsInArchive = candidate.applicationInfo?.flags ?: return false
            com.glyphix.app.logic.update.UpdatePolicy.allowedPackage(installed.packageName, candidate.packageName,
                code(installed), code(candidate), requestedVersion, candidate.versionName,
                flagsInArchive and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0,
                signers(installed), signers(candidate))
        } catch (_: Exception) { false }
    }

    private fun installApk(file: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e("MainViewModel", "Installation failed", e)
            Toast.makeText(ctx, "Installation failed", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private val _isShowingLeaderboard = MutableStateFlow(false)
    val isShowingLeaderboard = _isShowingLeaderboard.asStateFlow()
    fun showLeaderboard() { _isShowingLeaderboard.value = true }
    fun hideLeaderboard() { _isShowingLeaderboard.value = false }

    private val _isShowingGlyphs = MutableStateFlow(false)
    val isShowingGlyphs = _isShowingGlyphs.asStateFlow()
    fun showGlyphs() { _isShowingGlyphs.value = true }
    fun hideGlyphs() { _isShowingGlyphs.value = false }

    private val _isShowingHaptics = MutableStateFlow(false)
    val isShowingHaptics = _isShowingHaptics.asStateFlow()
    fun showHaptics() { _isShowingHaptics.value = true }
    fun hideHaptics() { _isShowingHaptics.value = false }

    private val _isShowingFlashlight = MutableStateFlow(false)
    val isShowingFlashlight = _isShowingFlashlight.asStateFlow()
    fun showFlashlight() { _isShowingFlashlight.value = true }
    fun hideFlashlight() { _isShowingFlashlight.value = false }

    private val _isShowingSpotify = MutableStateFlow(false)
    val isShowingSpotify = _isShowingSpotify.asStateFlow()
    fun showSpotify() { _isShowingSpotify.value = true }
    fun hideSpotify() { _isShowingSpotify.value = false }

    private val _isShowingVisuals = MutableStateFlow(false)
    val isShowingVisuals = _isShowingVisuals.asStateFlow()
    fun showVisuals() { _isShowingVisuals.value = true }
    fun hideVisuals() { _isShowingVisuals.value = false }


    fun deleteCustomPreset(key: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val currentText = AudioCaptureService.loadZonesConfigText(ctx)
                if (!currentText.isNullOrBlank()) {
                    val root = JSONObject(currentText)
                    if (root.has(key)) {
                        root.remove(key)
                        val file = File(ctx.filesDir, "zones.config")
                        file.writeText(root.toString(2))
                        
                        refreshPresetsInternal()
                        if (_selectedPreset.value == key) {
                            val nextPreset = _presetInfos.value.firstOrNull()?.key ?: "default"
                            _selectedPreset.value = nextPreset
                        }
                        MainActivity.serviceStatic?.reloadConfig()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(ctx, "Custom preset deleted", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to delete preset", e)
            }
        }
    }

    fun loadPresetZones(key: String): Pair<String, List<AudioProcessor.ZoneSpec>>? {
        return try {
            val text = AudioCaptureService.loadZonesConfigText(ctx) ?: return null
            val root = JSONObject(text)
            val p = root.optJSONObject(key) ?: return null
            val desc = p.optString("description", key).removePrefix("Custom: ")
            val zonesArray = p.optJSONArray("zones") ?: return null
            val list = mutableListOf<AudioProcessor.ZoneSpec>()
            for (i in 0 until zonesArray.length()) {
                val z = zonesArray.getJSONArray(i)
                val low = z.getDouble(0).toFloat()
                val high = z.getDouble(1).toFloat()
                val lowP = if (z.length() > 3) z.optDouble(3, Double.NaN).toFloat() else Float.NaN
                val highP = if (z.length() > 4) z.optDouble(4, Double.NaN).toFloat() else Float.NaN
                list.add(AudioProcessor.ZoneSpec(low, high, lowP, highP))
            }
            Pair(desc, list)
        } catch (e: Exception) {
            Log.e("MainViewModel", "Failed to load preset zones for $key", e)
            null
        }
    }

    fun saveCustomPreset(
        name: String,
        zones: List<AudioProcessor.ZoneSpec>,
        presetKey: String? = null,
        decayAlpha: Double = 0.8
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val currentText = AudioCaptureService.loadZonesConfigText(ctx)
                val root = if (!currentText.isNullOrBlank()) JSONObject(currentText) else JSONObject()
                
                val key = presetKey ?: ("custom_" + System.currentTimeMillis().toString().takeLast(6))
                val presetObj = JSONObject().apply {
                    put("description", if (name.startsWith("Custom:")) name else "Custom: $name")
                    put("phone_model", phoneModelForDevice(selectedDevice.value))
                    put("decay-alpha", decayAlpha)
                    
                    val zonesArr = JSONArray()
                    zones.forEach { z ->
                        val zArr = JSONArray()
                        zArr.put(z.lowHz.toDouble())
                        zArr.put(z.highHz.toDouble())
                        zArr.put(0)
                        if (!z.lowPercent.isNaN() && !z.highPercent.isNaN()) {
                            zArr.put(z.lowPercent.toDouble())
                            zArr.put(z.highPercent.toDouble())
                        }
                        zonesArr.put(zArr)
                    }
                    put("zones", zonesArr)
                }
                root.put(key, presetObj)
                
                val file = File(ctx.filesDir, "zones.config")
                file.writeText(root.toString(2))
                
                refreshPresetsInternal()
                _selectedPreset.value = key
                MainActivity.serviceStatic?.reloadConfig()
                
                withContext(Dispatchers.Main) {
                    Toast.makeText(ctx, "Custom preset saved & applied!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to save custom preset", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(ctx, "Failed to save preset: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // ── AI Preset Generation (OpenRouter) ──────────────────────────────────
    val openRouterService = OpenRouterService(ctx)
    private val _isGeneratingAiPreset = MutableStateFlow(false)
    val isGeneratingAiPreset = _isGeneratingAiPreset.asStateFlow()

    private val _aiGenerationError = MutableStateFlow<String?>(null)
    val aiGenerationError = _aiGenerationError.asStateFlow()

    fun generatePresetWithAi(
        prompt: String,
        device: Int = selectedDevice.value,
        onResult: (AiPresetResult) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            _isGeneratingAiPreset.value = true
            _aiGenerationError.value = null
            try {
                val res = openRouterService.generatePreset(prompt, device)
                res.onSuccess { preset ->
                    withContext(Dispatchers.Main) {
                        _isGeneratingAiPreset.value = false
                        onResult(preset)
                    }
                }.onFailure { err ->
                    withContext(Dispatchers.Main) {
                        _isGeneratingAiPreset.value = false
                        _aiGenerationError.value = err.message ?: "Failed to generate preset."
                        Toast.makeText(ctx, "AI Error: ${err.message}", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "AI preset generation failed", e)
                withContext(Dispatchers.Main) {
                    _isGeneratingAiPreset.value = false
                    _aiGenerationError.value = e.message ?: "Unexpected error"
                    Toast.makeText(ctx, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun checkRemoteConfigVersion() {
        viewModelScope.launch(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                Log.d("MainViewModel", "Checking remote config version...")
                val url =
                    URL("https://raw.githubusercontent.com/oliver-lebaigue-bright-bench/glyphix/main/zones.config?t=${System.currentTimeMillis()}")
                connection = url.openConnection() as HttpURLConnection
                connection.useCaches = false
                connection.connectTimeout = 5000
                connection.readTimeout = 5000

                val responseCode = connection.responseCode
                if (responseCode == HttpURLConnection.HTTP_OK) {
                    val content = connection.inputStream.bufferedReader().use { it.readText() }
                    if (content.isBlank()) {
                        Log.w("MainViewModel", "Remote config content is empty")
                        return@launch
                    }
                    val json = JSONObject(content)
                    val remoteVersion = json.optString("version", "Unknown")
                    Log.d("MainViewModel", "Remote config version: $remoteVersion")
                    _remoteConfigVersion.value = remoteVersion
                } else {
                    Log.w("MainViewModel", "Failed to check remote version: HTTP $responseCode")
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to check remote version", e)
            } finally {
                connection?.disconnect()
            }
        }
    }
    fun importZonesConfig(uri: Uri) {
        _configUpdateStatus.value = ConfigUpdateStatus.Updating

        viewModelScope.launch {
            try {
                val success = withContext(Dispatchers.IO) {
                    val content = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    if (content == null) return@withContext false

                    // Basic validation
                    JSONObject(content)

                    val file = File(ctx.filesDir, "zones.config")
                    file.writeText(content)

                    // Refresh presets (file IO)
                    refreshPresetsInternal()

                    val newVersion = AudioCaptureService.loadZonesConfigVersion(ctx)
                    _configVersion.value = newVersion
                    _remoteConfigVersion.value = null // Clear remote version since we are on local

                    // Force running service to reload its config from disk
                    MainActivity.serviceStatic?.reloadConfig()
                    true
                }

                if (success) {
                    _configUpdateStatus.value = ConfigUpdateStatus.Success(ctx.getString(R.string.config_import_success))
                } else {
                    _configUpdateStatus.value = ConfigUpdateStatus.Error(ctx.getString(R.string.config_import_error))
                }
            } catch (e: Exception) {
                _configUpdateStatus.value = ConfigUpdateStatus.Error(ctx.getString(R.string.config_error_importing, e.message))
            }
        }
    }
    fun updateZonesConfig() {
        // 1. Set loading state immediately on Main Thread
        _configUpdateStatus.value = ConfigUpdateStatus.Updating

        viewModelScope.launch {
            try {
                // 2. Perform network/download on IO Thread
                val success = withContext(Dispatchers.IO) {
                    performUpdateAction()
                }

                // 3. Back on Main Thread automatically after withContext
                if (success) {
                    _configUpdateStatus.value = ConfigUpdateStatus.Success(ctx.getString(R.string.config_update_success))
                }
                // Errors are handled inside performUpdateAction setting the status directly now,
                // or we could return Result object. To keep it simple with existing code:
            } catch (e: Exception) {
                // Catch unexpected errors
                _configUpdateStatus.value = ConfigUpdateStatus.Error(ctx.getString(R.string.config_error_updating, e.message))
            }
        }
    }
    private suspend fun performUpdateAction(): Boolean {
        // This runs on Dispatchers.IO (called from withContext(IO) above)
        var connection: HttpURLConnection? = null
        return try {
            Log.d("MainViewModel", "Performing zones.config update...")
            val url = URL("https://raw.githubusercontent.com/oliver-lebaigue-bright-bench/glyphix/main/zones.config?t=${System.currentTimeMillis()}")
            connection = withContext(Dispatchers.IO) {
                url.openConnection()
            } as HttpURLConnection
            connection.useCaches = false
            connection.connectTimeout = 10000
            connection.readTimeout = 10000

            val responseCode = connection.responseCode
            if (responseCode == HttpURLConnection.HTTP_OK) {
                val content = connection.inputStream.bufferedReader().use { it.readText() }
                if (content.isBlank()) {
                    throw Exception("Downloaded content is empty")
                }
                
                // Basic validation
                try {
                    JSONObject(content)
                } catch (e: Exception) {
                    throw Exception("Invalid JSON format in zones.config")
                }

                val file = File(ctx.filesDir, "zones.config")
                file.writeText(content)
                Log.d("MainViewModel", "zones.config updated and saved to ${file.absolutePath}")

                // Refresh presets (file IO)
                refreshPresetsInternal()

                val newVersion = AudioCaptureService.loadZonesConfigVersion(ctx)
                _configVersion.value = newVersion
                _remoteConfigVersion.value = newVersion

                // Force running service to reload its config from disk
                MainActivity.serviceStatic?.reloadConfig()
                true
            } else {
                Log.e("MainViewModel", "Update failed with HTTP $responseCode")
                withContext(Dispatchers.Main) {
                    _configUpdateStatus.value = ConfigUpdateStatus.Error(ctx.getString(R.string.config_download_error, responseCode))
                }
                false
            }
        } catch (e: Exception) {
            Log.e("MainViewModel", "Error during performUpdateAction", e)
            withContext(Dispatchers.Main) {
                _configUpdateStatus.value = ConfigUpdateStatus.Error(ctx.getString(R.string.config_error_updating, e.message))
            }
            false
        } finally {
            connection?.disconnect()
        }
    }
    // Profile logic now managed via Google Sign-in / Firebase

    private val _overlayEnabled = MutableStateFlow(false)
    val overlayEnabled = _overlayEnabled.asStateFlow()

    fun setOverlayEnabled(enabled: Boolean) {
        _overlayEnabled.value = enabled
        MainActivity.serviceStatic?.setOverlayEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("overlay_enabled", enabled) }
        }
    }

    val _idleBreathingEnabled = MutableStateFlow(false)
    val idleBreathingEnabled = _idleBreathingEnabled.asStateFlow()

    fun setIdleBreathingEnabled(enabled: Boolean) {
        _idleBreathingEnabled.value = enabled
        MainActivity.serviceStatic?.setIdleBreathingEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("idle_breathing_enabled", enabled) }
        }
    }

    private val _aodEnabled = MutableStateFlow(false)
    val aodEnabled = _aodEnabled.asStateFlow()

    fun setAodEnabled(enabled: Boolean) {
        _aodEnabled.value = enabled
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("aod_enabled", enabled) }
        }
    }

    val _idlePattern = MutableStateFlow("pulse")
    val idlePattern = _idlePattern.asStateFlow()

    fun setIdlePattern(pattern: String) {
        _idlePattern.value = pattern
        MainActivity.serviceStatic?.setIdlePattern(pattern)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("idle_pattern", pattern) }
        }
    }

    val _strobeEnabled = MutableStateFlow(false)
    val strobeEnabled = _strobeEnabled.asStateFlow()

    fun setStrobeEnabled(enabled: Boolean) {
        _strobeEnabled.value = enabled
        MainActivity.serviceStatic?.setStrobeEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("strobe_enabled", enabled) }
        }
    }

    val _disableGlyphsWhenSilent = MutableStateFlow(false)
    val disableGlyphsWhenSilent = _disableGlyphsWhenSilent.asStateFlow()

    fun setDisableGlyphsWhenSilent(enabled: Boolean) {
        _disableGlyphsWhenSilent.value = enabled
        MainActivity.serviceStatic?.setDisableGlyphsWhenSilent(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("disable_glyphs_when_silent", enabled) }
        }
    }

    val _musicThemeColor = MutableStateFlow(Color(0xFFD71921))
    val musicThemeColor = _musicThemeColor.asStateFlow()

    fun setMusicArtwork(bitmap: Bitmap?) {
        if (bitmap == null) {
            _musicThemeColor.value = Color(0xFFD71921)
            return
        }
        Palette.from(bitmap).generate { palette ->
            // Try to get a good color in order of preference
            val extracted = palette?.let { p ->
                p.getVibrantColor(0).takeIf { it != 0 }
                    ?: p.getDarkVibrantColor(0).takeIf { it != 0 }
                    ?: p.getLightVibrantColor(0).takeIf { it != 0 }
                    ?: p.getMutedColor(0).takeIf { it != 0 }
                    ?: p.getDominantColor(0).takeIf { it != 0 }
            } ?: 0xFFD71921.toInt()

            _musicThemeColor.value = Color(extracted)
        }
    }

    val _isAdmin = MutableStateFlow(false)
    val isAdmin = _isAdmin.asStateFlow()

    fun syncStats(explicitUid: String? = null) {
        val uid = explicitUid ?: _userId.value ?: return
        viewModelScope.launch {
            try {
                val prefs = ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                val localTime = _totalVisualizedTime.value
                var profile = userRepository.getUserProfile(uid)
                
                if (profile == null) {
                    profile = UserProfile(
                        userId = uid,
                        displayName = _userNickname.value,
                        totalVisualizedTime = localTime,
                        createdAt = System.currentTimeMillis()
                    )
                    userRepository.saveUserProfile(profile)
                    // New user!
                    globalStatsRepository.incrementUserCount()
                } else {
                    // Reconcile: Take the maximum to avoid progress loss
                    if (localTime > profile.totalVisualizedTime) {
                        profile = profile.copy(totalVisualizedTime = localTime)
                        userRepository.saveUserProfile(profile)
                    } else if (profile.totalVisualizedTime > localTime) {
                        _totalVisualizedTime.value = profile.totalVisualizedTime
                        prefs.edit().putLong("total_visualized_time", profile.totalVisualizedTime).apply()
                    }
                }
                
                _userProfile.value = profile
                _userNickname.value = profile.displayName ?: "Anonymous"
                
                // If the user has signed in but hasn't set up their profile yet, show the setup dialog
                if (!_isAnonymous.value && (profile.displayName.isNullOrBlank() || profile.displayName == "Anonymous")) {
                    showProfileSetup()
                }

                // Update internal UID if needed (though AuthListener should handle it)
                if (explicitUid != null) {
                    _userId.value = explicitUid
                }

                // Check if admin
                _isAdmin.value = uid == "acLuGkDEBNNhtIkuWDzlKuFhDI92" || uid == "hOQwgxRFB2fjko5mUaZraIcYRnl1"
                
                analytics.logStatsSynced(
                    _totalVisualizedTime.value,
                    0, 0, 0 
                )
                
                updateLeaderboard()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to sync stats", e)
            }
        }
    }

    fun updateProfile(nickname: String, profilePictureBase64: String? = null) {
        val uid = _userId.value ?: return
        viewModelScope.launch {
            try {
                val currentProfile = _userProfile.value ?: UserProfile(
                    userId = uid,
                    displayName = _userNickname.value,
                    createdAt = System.currentTimeMillis()
                )
                val updatedProfile = currentProfile.copy(
                    displayName = nickname,
                    profilePictureUrl = profilePictureBase64 ?: currentProfile.profilePictureUrl
                )
                userRepository.saveUserProfile(updatedProfile)
                _userProfile.value = updatedProfile
                _userNickname.value = nickname
                
                // Update leaderboard as well
                updateLeaderboard()
                
                analytics.logProfileUpdate(if (profilePictureBase64 != null) "avatar" else "nickname")
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to update profile", e)
            }
        }
    }

    fun uploadProfilePicture(uri: android.net.Uri) {
        val uid = _userId.value ?: return
        viewModelScope.launch {
            try {
                val base64 = userRepository.uploadProfilePicture(uid, uri, ctx)
                updateProfile(_userNickname.value, base64)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to upload profile picture", e)
            }
        }
    }

    fun updateLeaderboard() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (uid != _userId.value) return
        val updatedTime = _totalVisualizedTime.value
        if (updatedTime <= 0) return

        viewModelScope.launch {
            try {
                val currentProfile = _userProfile.value ?: UserProfile(
                    userId = uid,
                    displayName = _userNickname.value,
                    totalVisualizedTime = updatedTime,
                    createdAt = System.currentTimeMillis()
                )
                
                // Update User Profile as well so it's persistent
                val updatedProfile = currentProfile.copy(totalVisualizedTime = updatedTime)
                userRepository.saveUserProfile(updatedProfile)
                _userProfile.value = updatedProfile

                val entry = LeaderboardEntry(
                    userId = uid,
                    name = nicknameForLeaderboard(updatedProfile.displayName),
                    profilePictureUrl = updatedProfile.profilePictureUrl,
                    totalTimeMs = updatedTime,
                    lastUpdated = System.currentTimeMillis()
                )
                leaderboardRepository.updateScore(entry)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to update leaderboard", e)
            }
        }
    }

    fun saveStatsLocally() {
        val prefs = ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
        prefs.edit()
                .putLong("total_visualized_time", _totalVisualizedTime.value)
                .putLong("total_idle_time", _totalIdleTime.value)
                .putLong("total_active_time", _totalActiveTime.value)
                .putLong("total_glyph_time", _totalGlyphTime.value)
                .putLong("total_haptic_time", _totalHapticTime.value)
                .putLong("total_flashlight_time", _totalFlashlightTime.value)
                .apply()
    }

    private fun nicknameForLeaderboard(name: String): String {
        return if (name.isBlank() || name == "Anonymous") "Anonymous User" else name
    }

    fun isNotificationAccessGranted(): Boolean {
        val flat = android.provider.Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
        return flat?.contains(ctx.packageName) == true
    }


    private val _notificationButtonSet = MutableStateFlow("presets")
    val notificationButtonSet = _notificationButtonSet.asStateFlow()

    fun setNotificationButtonSet(set: String) {
        _notificationButtonSet.value = set
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("notification_button_set", set) }
        }
        MainActivity.serviceStatic?.reloadConfig()
    }

    val _devPassword = MutableStateFlow<String?>(null)

    fun verifyDeveloperPassword(input: String): Boolean {
        if (input.isBlank()) return false
        val encrypted = _devPassword.value ?: return false
        val decrypted = try {
            String(Base64.decode(encrypted, Base64.DEFAULT))
        } catch (e: Exception) {
            ""
        }
        return input == decrypted
    }

    val _thanksMessage = MutableStateFlow<String?>(null)
    val thanksQueue = mutableListOf<String>()

    fun dismissThanksMessage() {
        if (thanksQueue.isNotEmpty()) {
            _thanksMessage.value = thanksQueue.removeAt(0)
        } else {
            _thanksMessage.value = null
        }
    }

    fun showThanks(message: String) {
        if (_thanksMessage.value == null) {
            _thanksMessage.value = message
        } else {
            thanksQueue.add(message)
        }
    }

    val _favoritePresets = MutableStateFlow<Set<String>>(emptySet())
    val favoritePresets = _favoritePresets.asStateFlow()

    val _captureSource = MutableStateFlow(AudioCaptureService.CaptureSource.INTERNAL)
    val captureSource = _captureSource.asStateFlow()

    val _latestAnnouncement = MutableStateFlow<Announcement?>(null)
    val latestAnnouncement = _latestAnnouncement.asStateFlow()

    val _showAnnouncementModal = MutableStateFlow(false)
    val showAnnouncementModal = _showAnnouncementModal.asStateFlow()

    val _showAnnouncementEditor = MutableStateFlow(false)
    val showAnnouncementEditor = _showAnnouncementEditor.asStateFlow()

    val _showAnnouncementHistory = MutableStateFlow(false)
    val showAnnouncementHistory = _showAnnouncementHistory.asStateFlow()

    val _showSpoofingSettings = MutableStateFlow(false)
    val showSpoofingSettings = _showSpoofingSettings.asStateFlow()

    fun setShowSpoofingSettings(show: Boolean) {
        _showSpoofingSettings.value = show
        analytics.logSettingChanged("show_spoofing_settings", show)
    }

    fun showAnnouncementEditor() { 
        _showAnnouncementEditor.value = true
        analytics.logScreenView("announcement_editor")
    }
    fun hideAnnouncementEditor() { _showAnnouncementEditor.value = false }

    fun showAnnouncementHistory() { 
        _showAnnouncementHistory.value = true
        analytics.logScreenView("announcement_history")
        if (_gitHubReleases.value.isEmpty()) {
            checkAppUpdate(userInitiated = false)
        }
    }
    fun hideAnnouncementHistory() { _showAnnouncementHistory.value = false }

    fun dismissAnnouncement() {
        val announcement = _latestAnnouncement.value ?: return
        _showAnnouncementModal.value = false
        analytics.logAnnouncementClicked(announcement.id.toString(), "dismiss")
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("last_seen_announcement_id", announcement.id.toString()) }
        }
    }

    fun postAnnouncement(title: String, message: String, style: String, link: String? = null, linkText: String? = null) {
        viewModelScope.launch {
            try {
                val announcement = Announcement(
                    id = System.currentTimeMillis().toString(),
                    title = title,
                    message = message,
                    style = style,
                    link = link.takeIf { it?.isNotBlank() == true },
                    linkText = linkText.takeIf { it?.isNotBlank() == true },
                    timestamp = System.currentTimeMillis()
                )
                announcementRepository.postAnnouncement(announcement)
                _showAnnouncementEditor.value = false
                withContext(Dispatchers.Main) {
                    Toast.makeText(ctx, ctx.getString(R.string.announcement_posted), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(ctx, ctx.getString(R.string.failed_to_post, e.message), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val _gitHubReleases = MutableStateFlow<List<Announcement>>(emptyList())
    val gitHubReleases = _gitHubReleases.asStateFlow()

    private val _clearedAnnouncementTimestamp = MutableStateFlow(
        ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE).getLong("cleared_announcements_timestamp", 0L)
    )
    val clearedAnnouncementTimestamp = _clearedAnnouncementTimestamp.asStateFlow()

    private val _clearedAnnouncementIds = MutableStateFlow<Set<String>>(
        ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE).getStringSet("cleared_announcement_ids", emptySet()) ?: emptySet()
    )
    val clearedAnnouncementIds = _clearedAnnouncementIds.asStateFlow()

    val hasClearedNews: StateFlow<Boolean> = combine(_clearedAnnouncementTimestamp, _clearedAnnouncementIds) { ts, ids ->
        ts > 0L || ids.isNotEmpty()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val announcementHistory: StateFlow<List<Announcement>> = combine(
        announcementRepository.getAnnouncementHistory(),
        _gitHubReleases,
        _clearedAnnouncementTimestamp,
        _clearedAnnouncementIds
    ) { firebaseList, githubList, clearedTime, clearedIds ->
        (firebaseList + githubList)
            .distinctBy { it.id }
            .filter { announcement ->
                announcement.id !in clearedIds && announcement.timestamp > clearedTime
            }
            .sortedByDescending { it.timestamp }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun clearAllAnnouncements() {
        val now = System.currentTimeMillis()
        _clearedAnnouncementTimestamp.value = now
        _clearedAnnouncementIds.value = emptySet()
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit {
                    putLong("cleared_announcements_timestamp", now)
                    putStringSet("cleared_announcement_ids", emptySet())
                }
        }
    }

    fun clearSingleAnnouncement(id: String) {
        val updated = _clearedAnnouncementIds.value + id
        _clearedAnnouncementIds.value = updated
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit {
                    putStringSet("cleared_announcement_ids", updated)
                }
        }
    }

    fun restoreClearedNews() {
        _clearedAnnouncementTimestamp.value = 0L
        _clearedAnnouncementIds.value = emptySet()
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit {
                    remove("cleared_announcements_timestamp")
                    remove("cleared_announcement_ids")
                }
        }
    }

    val leaderboardEntries = leaderboardRepository.getTopUsers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val globalStats = globalStatsRepository.getGlobalStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GlobalStats())

    val _spoofLocale = MutableStateFlow<String?>(null)
    val spoofLocale = _spoofLocale.asStateFlow()

    private fun startObservers() {
        val prefs = ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
        _favoritePresets.value = prefs.getStringSet("favorite_presets", emptySet()) ?: emptySet()
        
        val savedSourceName = prefs.getString("capture_source", AudioCaptureService.CaptureSource.SMART.name)
        _captureSource.value = com.glyphix.app.util.PreferenceValues.enumOrDefault(
            AudioCaptureService.CaptureSource::class.java,
            savedSourceName,
            AudioCaptureService.CaptureSource.SMART,
        )

        _uiAmplitudeSyncEnabled.value = prefs.getBoolean("ui_amplitude_sync_enabled", true)
        _aodEnabled.value = prefs.getBoolean("aod_enabled", false)
        _bananaModeEnabled.value = prefs.getBoolean("banana_mode_enabled", false)
        _hideNoveltyMode.value = prefs.getBoolean("hide_novelty_mode", false)

        _totalVisualizedTime.value = prefs.getLong("total_visualized_time", 0L)
        _totalIdleTime.value = prefs.getLong("total_idle_time", 0L)
        _totalActiveTime.value = prefs.getLong("total_active_time", 0L)
        _totalGlyphTime.value = prefs.getLong("total_glyph_time", 0L)
        _totalHapticTime.value = prefs.getLong("total_haptic_time", 0L)
        _totalFlashlightTime.value = prefs.getLong("total_flashlight_time", 0L)
        _userNickname.value = prefs.getString("user_nickname", "Anonymous") ?: "Anonymous"
        _spoofLocale.value = prefs.getString("spoof_locale", null)

        val auth = FirebaseAuth.getInstance()
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            val unifiedSignedIn = _unifiedGoogleAccount.value.isSignedIn
            if (user != null) {
                _userId.value = user.uid
                _isAnonymous.value = user.isAnonymous && !unifiedSignedIn
                analytics.setUserId(user.uid)
                prefs.edit().putString("user_id", user.uid).apply()

                // If not anonymous, fetch/sync profile
                if (!user.isAnonymous) {
                    syncStats(user.uid)
                }
            } else {
                _userId.value = null
                _isAnonymous.value = !unifiedSignedIn
                if (!unifiedSignedIn) {
                    _userProfile.value = null
                    _userNickname.value = "Anonymous"
                }
                analytics.setUserId(null)
                prefs.edit().remove("user_id").apply()
            }
        }

        authStateListener = listener
        auth.addAuthStateListener(listener)

        if (auth.currentUser == null) {
            // Defer authing-in anonymously until after we've had a chance to
            // sign in with a real provider. This avoids race conditions where
            // the init logic immediately re-creates an anonymous account
            // before the user gets a chance to log in again.
            viewModelScope.launch {
                delay(500)
                // Only auto sign-in if the listener still hasn't reported a user.
                if (FirebaseAuth.getInstance().currentUser == null) {
                    auth.signInAnonymously().addOnFailureListener { e ->
                        Log.e("MainViewModel", "Firebase Auth failed", e)
                        // Keep offline progress local until Firebase authenticates a real UID.
                        // A fabricated UID cannot satisfy server-side ownership rules.
                        _userId.value = null
                    }
                }
            }
        } else {
            _userId.value = auth.currentUser?.uid
        }

        // Disable Haptic Tile if no motor
        try {
            val hapticTileComponent = ComponentName(ctx, "com.glyphix.app.service.HapticsTileService")
            ctx.packageManager.setComponentEnabledSetting(
                hapticTileComponent,
                if (hasHapticMotor) PackageManager.COMPONENT_ENABLED_STATE_ENABLED 
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        } catch (e: Exception) {
            Log.e("MainViewModel", "Failed to disable HapticsTileService", e)
        }

        // Track app openings and show thanks messages
        val openCount = prefs.getInt("app_open_count", 0) + 1
        prefs.edit().putInt("app_open_count", openCount).apply()
        analytics.logAppOpen(openCount)

        // Time tracking & Global Stats Syncing
        viewModelScope.launch {
            val prefs = ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
            var lastLeaderboardSyncMs = 0L
            
            while (true) {
                delay(500)
                MainActivity.serviceStatic?.let { s ->
                    // If we haven't captured bases yet (e.g. app just opened while service was running)
                    if (baseVisualized == 0L && s.sessionTimeMs > 0) {
                        baseVisualized = prefs.getLong("total_visualized_time", 0L) - s.sessionTimeMs
                        baseActive = prefs.getLong("total_active_time", 0L) - s.sessionActiveMs
                        baseIdle = prefs.getLong("total_idle_time", 0L) - s.sessionIdleMs
                        baseGlyph = prefs.getLong("total_glyph_time", 0L) - s.sessionGlyphMs
                        baseHaptic = prefs.getLong("total_haptic_time", 0L) - s.sessionHapticMs
                        baseFlashlight = prefs.getLong("total_flashlight_time", 0L) - s.sessionFlashlightMs
                    }

                    _totalVisualizedTime.value = (baseVisualized + s.sessionTimeMs).coerceAtLeast(0L)
                    _totalActiveTime.value = (baseActive + s.sessionActiveMs).coerceAtLeast(0L)
                    _totalIdleTime.value = (baseIdle + s.sessionIdleMs).coerceAtLeast(0L)
                    _totalGlyphTime.value = (baseGlyph + s.sessionGlyphMs).coerceAtLeast(0L)
                    _totalHapticTime.value = (baseHaptic + s.sessionHapticMs).coerceAtLeast(0L)
                    _totalFlashlightTime.value = (baseFlashlight + s.sessionFlashlightMs).coerceAtLeast(0L)

                    // Compute Today & Weekly usage with live session
                    val sdf = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                    val cal = java.util.Calendar.getInstance()
                    val todayKey = "usage_day_" + sdf.format(cal.time)
                    val todayStored = prefs.getLong(todayKey, 0L)
                    _todayUsageMs.value = todayStored + s.sessionTimeMs

                    var weekSum = s.sessionTimeMs
                    for (d in 0 until 7) {
                        val k = "usage_day_" + sdf.format(cal.time)
                        weekSum += prefs.getLong(k, 0L)
                        cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
                    }
                    _weeklyUsageMs.value = weekSum

                    // Update leaderboard periodically (every 60s) while running
                    val nowRealtime = SystemClock.elapsedRealtime()
                    if (nowRealtime - lastLeaderboardSyncMs >= 60000L) {
                        lastLeaderboardSyncMs = nowRealtime
                        updateLeaderboard()
                    }
                } ?: run {
                    // Service not running, reset bases for next session and show latest from prefs
                    baseVisualized = 0L; baseActive = 0L; baseIdle = 0L
                    baseGlyph = 0L; baseHaptic = 0L; baseFlashlight = 0L
                    
                    _totalVisualizedTime.value = prefs.getLong("total_visualized_time", 0L)
                    _totalActiveTime.value = prefs.getLong("total_active_time", 0L)
                    _totalIdleTime.value = prefs.getLong("total_idle_time", 0L)
                    _totalGlyphTime.value = prefs.getLong("total_glyph_time", 0L)
                    _totalHapticTime.value = prefs.getLong("total_haptic_time", 0L)
                    _totalFlashlightTime.value = prefs.getLong("total_flashlight_time", 0L)

                    val sdf = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                    val cal = java.util.Calendar.getInstance()
                    val todayKey = "usage_day_" + sdf.format(cal.time)
                    _todayUsageMs.value = prefs.getLong(todayKey, 0L)

                    var weekSum = 0L
                    for (d in 0 until 7) {
                        val k = "usage_day_" + sdf.format(cal.time)
                        weekSum += prefs.getLong(k, 0L)
                        cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
                    }
                    _weeklyUsageMs.value = weekSum
                }
            }
        }

        viewModelScope.launch {
            if (!hasFlashlight) return@launch
            while (true) {
                MainActivity.serviceStatic?.let { s ->
                    _flashlightIntensityLevels.value = s.flashlightIntensityLevels
                    _flashlightLevel.value = s.flashlightCurrentLevel
                }
                delay(100)
            }
        }

        viewModelScope.launch {
            announcementRepository.getLatestAnnouncement().collect { announcement ->
                if (announcement != null) {
                    _latestAnnouncement.value = announcement
                    val prefs = ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                    val lastSeenId = prefs.getString("last_seen_announcement_id", "")
                    if (announcement.id != lastSeenId) {
                        _showAnnouncementModal.value = true
                    }
                }
            }
        }

        checkAppUpdate(userInitiated = false)
    }

    // ── Tab ───────────────────────────────────────────────────────────────────
    val _selectedTab = MutableStateFlow(Tab.Audio)
    val selectedTab = _selectedTab.asStateFlow()
    private val tabHistory = mutableListOf<Tab>()

    fun selectTab(tab: Tab, recordHistory: Boolean = true) {
        if (selectedDevice.value == DeviceProfile.DEVICE_UNKNOWN && tab == Tab.Glyphs) return
        if (!hasHapticMotor && tab == Tab.Haptics) return
        if (!hasFlashlight && tab == Tab.Flashlight) return
        
        if (recordHistory && _selectedTab.value != tab) {
            tabHistory.add(_selectedTab.value)
            if (tabHistory.size > 20) tabHistory.removeAt(0)
        }
        
        _selectedTab.value = tab
        analytics.logTabSelected(tab.name)
    }

    fun navigateBack(): Boolean {
        // First check for overlays (order by visual precedence - top-most first)
        if (_showAnnouncementModal.value) { dismissAnnouncement(); return true }
        if (_showAnnouncementEditor.value) { hideAnnouncementEditor(); return true }
        if (_isShowingLeaderboard.value) { hideLeaderboard(); return true }
        if (_isShowingGlyphs.value) { hideGlyphs(); return true }
        if (_isShowingHaptics.value) { hideHaptics(); return true }
        if (_isShowingFlashlight.value) { hideFlashlight(); return true }
        if (_isShowingSpotify.value) { hideSpotify(); return true }
        if (_isShowingVisuals.value) { hideVisuals(); return true }
        if (_showAnnouncementHistory.value) { hideAnnouncementHistory(); return true }
        if (_isShowingCommunity.value) { hideCommunity(); return true }
        if (_isShowingProfileSetup.value) { hideProfileSetup(); return true }
        if (_isShowingStats.value) { hideStats(); return true }
        if (_isShowingAbout.value) { hideAbout(); return true }
        if (_isShowingLicense.value) { hideLicense(); return true }
        if (_isShowingEditor.value) { hideEditor(); return true }

        // Then check tab history
        if (tabHistory.isNotEmpty()) {
            val previousTab = tabHistory.removeAt(tabHistory.size - 1)
            selectTab(previousTab, recordHistory = false)
            return true
        }
        return false
    }

    fun setCaptureSource(source: AudioCaptureService.CaptureSource) {
        _captureSource.value = source
        MainActivity.serviceStatic?.setCaptureSource(source)
        analytics.logCaptureSourceChanged(source.name)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("capture_source", source.name) }
        }
    }

    // ── Device ────────────────────────────────────────────────────────────────
    // Exposed as MutableStateFlow (not just a val) so the Activity can always
    // read the latest device synchronously when binding the service.
    val selectedDevice = MutableStateFlow(DeviceProfile.DEVICE_NP2)

    val _developerModeEnabled = MutableStateFlow(false)
    val developerModeEnabled = _developerModeEnabled.asStateFlow()

    val _spoofedDevice = MutableStateFlow(DeviceProfile.DEVICE_NP1)
    val spoofedDevice = _spoofedDevice.asStateFlow()

    fun setDeveloperModeEnabled(enabled: Boolean) {
        _developerModeEnabled.value = enabled
        analytics.logSettingChanged("developer_mode", enabled)
        updateSelectedDevice()
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("developer_mode_v2", enabled) }
        }
    }

    fun setSpoofedDevice(device: Int) {
        _spoofedDevice.value = device
        analytics.logDeviceSpoofed(phoneModelForDevice(device))
        if (_developerModeEnabled.value) {
            updateSelectedDevice()
        }
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putInt("spoofed_device", device) }
        }
    }

    fun setSpoofLocale(localeTag: String?) {
        _spoofLocale.value = localeTag
        val appLocales = if (localeTag == null) {
            androidx.core.os.LocaleListCompat.getEmptyLocaleList()
        } else {
            androidx.core.os.LocaleListCompat.forLanguageTags(localeTag)
        }
        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(appLocales)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("spoof_locale", localeTag) }
        }
    }

    fun updateSelectedDevice() {
        val actualDevice = DeviceProfile.detectDevice()
        val targetDevice = if (_developerModeEnabled.value) _spoofedDevice.value else actualDevice

        selectedDevice.value = targetDevice
        if (targetDevice == DeviceProfile.DEVICE_UNKNOWN && _selectedTab.value == Tab.Glyphs) {
            _selectedTab.value = Tab.Audio
        }
        refreshPresets()
        reloadLatencyForCurrentRoute()
        // Forward to service if bound
        MainActivity.serviceStatic?.setDevice(targetDevice)
    }

    // ── Latency ───────────────────────────────────────────────────────────────
    private val latencyWizard = LatencyWizard()
    private val _latencyWizardState = MutableStateFlow<LatencyWizard.State>(LatencyWizard.State.Idle)
    val latencyWizardState = _latencyWizardState.asStateFlow()

    fun runLatencyWizard() {
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        
        viewModelScope.launch {
            val result = latencyWizard.measureLatency(audioManager) { state ->
                _latencyWizardState.value = state
            }
            _latencyWizardState.value = result
            if (result is LatencyWizard.State.Success) {
                setLatencyMs(result.latencyMs)
            }
        }
    }

    fun resetLatencyWizard() {
        _latencyWizardState.value = LatencyWizard.State.Idle
    }

    val _latencyMs = MutableStateFlow(0)
    val latencyMs = _latencyMs.asStateFlow()

    val _latencyPresets = MutableStateFlow(listOf(0, 150, 300, 500))
    val latencyPresets = _latencyPresets.asStateFlow()

    /**
     * Updates the current system latency and persists it to disk.
     */
    fun setLatencyMs(value: Int) {
        _latencyMs.value = value
        analytics.logLatencyChanged(value, activeLatencyRouteKey())
        viewModelScope.launch(Dispatchers.IO) {
            val key = activeLatencyRouteKey()
            if (key != null) {
                ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                    .edit { putInt("latency_$key", value) }
            }
        }
        MainActivity.serviceStatic?.setLatencyMs(value)
    }

    val _autoDeviceMemorize = MutableStateFlow(true)
    val autoDeviceMemorize = _autoDeviceMemorize.asStateFlow()

    fun setAutoDeviceMemorize(enabled: Boolean) {
        _autoDeviceMemorize.value = enabled
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("auto_device_memorize", enabled) }
        }
    }

    // ── Gamma ─────────────────────────────────────────────────────────────────
    val _gammaValue = MutableStateFlow(1.0f)
    val gammaValue = _gammaValue.asStateFlow()

    fun setGammaValue(value: Float) {
        _gammaValue.value = value
        MainActivity.serviceStatic?.setGamma(value)
    }

    val _spectrumGain = MutableStateFlow(1.0f)
    val spectrumGain = _spectrumGain.asStateFlow()

    fun setSpectrumGain(value: Float) {
        _spectrumGain.value = value
        MainActivity.serviceStatic?.setSpectrumGain(value)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("spectrum_gain", value) }
        }
    }

    val _fftReadMethod = MutableStateFlow(AudioProcessor.ReadMethod.MAX)
    val fftReadMethod = _fftReadMethod.asStateFlow()

    fun setFftReadMethod(method: AudioProcessor.ReadMethod) {
        _fftReadMethod.value = method
        MainActivity.serviceStatic?.setReadMethod(method)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("fft_read_method", method.name) }
        }
    }

    val _maxBrightness = MutableStateFlow(4095)
    val maxBrightness = _maxBrightness.asStateFlow()

    val _glyphsEnabled = MutableStateFlow(true)
    val glyphsEnabled = _glyphsEnabled.asStateFlow()

    fun setGlyphsEnabled(enabled: Boolean) {
        _glyphsEnabled.value = enabled
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("glyphs_enabled", enabled) }
        }
        // If disabling, we might want to also tell the service to stop pushing frames
        // but the tab visibility change will be the main effect for the user
    }

    fun setMaxBrightness(value: Int) {
        val clamped = value.coerceIn(0, 4095)
        _maxBrightness.value = clamped
        MainActivity.serviceStatic?.setMaxBrightness(clamped)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putInt("max_brightness", clamped) }
        }
    }

    val _runningState = MutableStateFlow(false)
    val runningState = _runningState.asStateFlow()

    private var baseVisualized = 0L
    private var baseActive = 0L
    private var baseIdle = 0L
    private var baseGlyph = 0L
    private var baseHaptic = 0L
    private var baseFlashlight = 0L

    fun setRunning(running: Boolean) {
        if (running && !_runningState.value) {
            // Start of a session
            val prefs = ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
            baseVisualized = prefs.getLong("total_visualized_time", 0L)
            baseActive = prefs.getLong("total_active_time", 0L)
            baseIdle = prefs.getLong("total_idle_time", 0L)
            baseGlyph = prefs.getLong("total_glyph_time", 0L)
            baseHaptic = prefs.getLong("total_haptic_time", 0L)
            baseFlashlight = prefs.getLong("total_flashlight_time", 0L)

            viewModelScope.launch {
                globalStatsRepository.incrementStats(sessions = 1)
            }
        }
        _runningState.value = running
        if (!running) {
            saveStatsLocally()
            updateLeaderboard()
        }
    }

    val _selectedPreset = MutableStateFlow("Default")
    val selectedPreset = _selectedPreset.asStateFlow()

    // ── Auto Preset ───────────────────────────────────────────────────────────
    val _isAutoPresetEnabled = MutableStateFlow(false)
    val isAutoPresetEnabled = _isAutoPresetEnabled.asStateFlow()
    val autoPresetState = AutoPresetEngine.getInstance().state
    val _autoPresetSensitivity = MutableStateFlow(AutoPresetEngine.SwitchSensitivity.BALANCED)
    val autoPresetSensitivity = _autoPresetSensitivity.asStateFlow()

    fun setAutoPresetEnabled(enabled: Boolean) {
        _isAutoPresetEnabled.value = enabled
        AutoPresetEngine.getInstance().setEnabled(enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("auto_preset_enabled", enabled) }
        }
        if (enabled) {
            val autoPreset = AutoPresetEngine.getInstance().state.value.activePresetKey
            if (autoPreset.isNotEmpty()) {
                setSelectedPreset(autoPreset)
            }
        } else {
            val manualPreset = _selectedPreset.value
            if (manualPreset.isNotEmpty()) {
                setSelectedPreset(manualPreset)
            }
        }
    }

    fun setAutoPresetSensitivity(sensitivity: AutoPresetEngine.SwitchSensitivity) {
        _autoPresetSensitivity.value = sensitivity
        AutoPresetEngine.getInstance().setSensitivity(sensitivity)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("auto_preset_sensitivity", sensitivity.name) }
        }
    }

    fun forceAutoPresetAnalyze() {
        AutoPresetEngine.getInstance().forceAnalyzeNow()
    }

    fun currentPreset() = _selectedPreset.value

    fun setSelectedPreset(preset: String) {
        _selectedPreset.value = preset
        analytics.logPresetSelected(preset, false)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("selected_preset", preset) }
        }
        MainActivity.serviceStatic?.setSelectedPreset(preset)
    }

    val _presetInfos = MutableStateFlow<List<AudioCaptureService.PresetInfo>>(emptyList())
    val presetInfos = _presetInfos.asStateFlow()

    // ── Haptics ───────────────────────────────────────────────────────────────
    val _hapticMotorEnabled = MutableStateFlow(false)
    val hapticMotorEnabled = _hapticMotorEnabled.asStateFlow()

    val _hapticMode = MutableStateFlow(HapticMode.BASS_TO_AMPLITUDE)
    val hapticMode = _hapticMode.asStateFlow()

    val _hapticFreqMin = MutableStateFlow(20f)
    val hapticFreqMin = _hapticFreqMin.asStateFlow()

    val _hapticFreqMax = MutableStateFlow(250f)
    val hapticFreqMax = _hapticFreqMax.asStateFlow()

    val _hapticMultiplier = MutableStateFlow(1.0f)
    val hapticMultiplier = _hapticMultiplier.asStateFlow()

    val _hapticAudioGain = MutableStateFlow(1.0f)
    val hapticAudioGain = _hapticAudioGain.asStateFlow()

    val _hapticGamma = MutableStateFlow(2.0f)
    val hapticGamma = _hapticGamma.asStateFlow()

    val _hapticBeatSensitivity = MutableStateFlow(1.5f)
    val hapticBeatSensitivity = _hapticBeatSensitivity.asStateFlow()

    val _hapticBeatGamma = MutableStateFlow(8.0f)
    val hapticBeatGamma = _hapticBeatGamma.asStateFlow()

    fun setHapticMotorEnabled(enabled: Boolean) {
        _hapticMotorEnabled.value = enabled
        analytics.logSettingChanged("haptic_motor_enabled", enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("haptic_motor_enabled", enabled) }
        }
        MainActivity.serviceStatic?.setHapticMotorEnabled(enabled)
    }

    fun setHapticMode(mode: HapticMode) {
        _hapticMode.value = mode
        analytics.logSettingChanged("haptic_mode", mode.name)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("haptic_mode", mode.name) }
        }
        MainActivity.serviceStatic?.setHapticMode(mode)
    }

    fun setHapticFreqRange(min: Float, max: Float) {
        _hapticFreqMin.value = min
        _hapticFreqMax.value = max
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit {
                    putInt("haptic_freq_min", min.toInt())
                    putInt("haptic_freq_max", max.toInt())
                }
        }
        MainActivity.serviceStatic?.setHapticFreqRange(min, max)
    }

    fun setHapticMultiplier(value: Float) {
        _hapticMultiplier.value = value
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("haptic_multiplier", value) }
        }
        MainActivity.serviceStatic?.setHapticMultiplier(value)
    }

    fun setHapticAudioGain(value: Float) {
        _hapticAudioGain.value = value
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("haptic_audio_gain", value) }
        }
        MainActivity.serviceStatic?.setHapticAudioGain(value)
    }

    fun setHapticGamma(value: Float) {
        _hapticGamma.value = value
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("haptic_gamma", value) }
        }
        MainActivity.serviceStatic?.setHapticGamma(value)
    }

    fun setHapticBeatSensitivity(value: Float) {
        _hapticBeatSensitivity.value = value
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("haptic_beat_sensitivity", value) }
        }
        MainActivity.serviceStatic?.setHapticBeatSensitivity(value)
    }

    fun setHapticBeatGamma(value: Float) {
        _hapticBeatGamma.value = value
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("haptic_beat_gamma", value) }
        }
        MainActivity.serviceStatic?.setHapticBeatGamma(value)
    }

    // ── Flashlight ────────────────────────────────────────────────────────────
    val _flashlightEnabled = MutableStateFlow(false)
    val flashlightEnabled = _flashlightEnabled.asStateFlow()

    val _flashlightMode = MutableStateFlow(TorchMode.AMPLITUDE)
    val flashlightMode = _flashlightMode.asStateFlow()

    val _flashlightFreqMin = MutableStateFlow(20f)
    val flashlightFreqMin = _flashlightFreqMin.asStateFlow()

    val _flashlightFreqMax = MutableStateFlow(250f)
    val flashlightFreqMax = _flashlightFreqMax.asStateFlow()

    val _flashlightThreshold = MutableStateFlow(0.15f)
    val flashlightThreshold = _flashlightThreshold.asStateFlow()

    val _flashlightSpeedMs = MutableStateFlow(80f)
    val flashlightSpeedMs = _flashlightSpeedMs.asStateFlow()

    val _flashlightBeatSensitivity = MutableStateFlow(1.5f)
    val flashlightBeatSensitivity = _flashlightBeatSensitivity.asStateFlow()

    fun setFlashlightEnabled(enabled: Boolean) {
        _flashlightEnabled.value = enabled
        analytics.logSettingChanged("flashlight_enabled", enabled)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putBoolean("flashlight_enabled", enabled) }
        }
        MainActivity.serviceStatic?.setFlashlightEnabled(enabled)
    }

    fun setFlashlightMode(mode: TorchMode) {
        _flashlightMode.value = mode
        analytics.logSettingChanged("flashlight_mode", mode.name)
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putString("flashlight_mode", mode.name) }
        }
        MainActivity.serviceStatic?.setFlashlightMode(mode)
    }

    fun setFlashlightFreqRange(min: Float, max: Float) {
        _flashlightFreqMin.value = min
        _flashlightFreqMax.value = max
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit {
                    putInt("flashlight_freq_min", min.toInt())
                    putInt("flashlight_freq_max", max.toInt())
                }
        }
        MainActivity.serviceStatic?.setFlashlightFreqRange(min, max)
    }

    fun setFlashlightThreshold(value: Float) {
        _flashlightThreshold.value = value
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("flashlight_threshold", value) }
        }
        MainActivity.serviceStatic?.setFlashlightThreshold(value)
    }

    fun setFlashlightSpeedMs(value: Float) {
        _flashlightSpeedMs.value = value
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("flashlight_speed_ms", value) }
        }
        MainActivity.serviceStatic?.setFlashlightSpeedMs(value)
    }

    fun setFlashlightBeatSensitivity(value: Float) {
        _flashlightBeatSensitivity.value = value
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("flashlight_beat_sensitivity", value) }
        }
        MainActivity.serviceStatic?.setFlashlightBeatSensitivity(value)
    }

    fun setFlashlightIntensityLevels(levels: Int) {
        _flashlightIntensityLevels.value = levels
        reloadFlashlightSpeedForLevels()
    }

    fun reloadFlashlightSpeedForLevels() {
        val prefs = ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
        val defaultVal = if (_flashlightIntensityLevels.value > 1) 350f else 80f
        val saved = prefs.getFloat("flashlight_speed_ms", defaultVal)

        val min = if (_flashlightIntensityLevels.value > 1) 150f else 20f
        val max = if (_flashlightIntensityLevels.value > 1) 700f else 150f

        _flashlightSpeedMs.value = saved.coerceIn(min, max)
    }

    fun flashlightSpeedForUi(gamma: Float): Float {
        val min = if (_flashlightIntensityLevels.value > 1) 150f else 20f
        val max = if (_flashlightIntensityLevels.value > 1) 700f else 150f
        val normalized = (gamma - min) / (max - min)

        // For binary (1 level), lower = faster.
        // For multi (e.g. NP2), higher = longer fade out.
        if (_flashlightIntensityLevels.value <= 1) {
            return 150f - (normalized * 130f)
        }
        return gamma.coerceIn(20f, 150f)
    }

    // ── Logic ─────────────────────────────────────────────────────────────────
    val _visualizerState = MutableStateFlow(floatArrayOf())
    val visualizerState = _visualizerState.asStateFlow()

    fun setVisualizerState(state: FloatArray) {
        _visualizerState.value = state
    }

    val _hapticAmplitude = MutableStateFlow(0f)
    val hapticAmplitude = _hapticAmplitude.asStateFlow()

    val _uiAmplitude = MutableStateFlow(1f)
    val uiAmplitude = _uiAmplitude.asStateFlow()

    val _flashlightAmplitude = MutableStateFlow(0f)
    val flashlightAmplitude = _flashlightAmplitude.asStateFlow()

    val _isBeatDetected = MutableStateFlow(false)
    val isBeatDetected = _isBeatDetected.asStateFlow()

    val _isFlashlightBeatDetected = MutableStateFlow(false)
    val isFlashlightBeatDetected = _isFlashlightBeatDetected.asStateFlow()

    val hapticBeatDetector = BeatDetector()
    val flashlightBeatDetector = BeatDetector()

    var smoothedUiAmplitude = 1f
    var smoothedHapticAmplitude = 0f
    private var uiDynamicGain = 1.0f
    private var uiPeakValue = 0.1f

    val _fftState = MutableStateFlow(floatArrayOf())
    val fftState = _fftState.asStateFlow()

    val _fftRawState = MutableStateFlow(floatArrayOf())
    val fftRawState = _fftRawState.asStateFlow()

    fun setFftState(decayed: FloatArray, raw: FloatArray) {
        _fftState.value = decayed
        _fftRawState.value = raw
    }

    fun setFftStateEmpty() {
        _fftState.value = floatArrayOf()
        _fftRawState.value = floatArrayOf()
    }

    private fun restorePreferencesAndStartFft() {
        viewModelScope.launch(Dispatchers.Default) {
            fftState.collect { magnitude ->
                val service = MainActivity.serviceStatic
                
                val target = if (magnitude.isEmpty() || service == null) {
                    _hapticAmplitude.value = 0f
                    _flashlightAmplitude.value = 0f
                    _isBeatDetected.value = false
                    1.0f
                } else {
                    // Use pre-calculated peaks from the service to avoid re-scanning bins
                    val hapticPeak = service.latestHapticPeak
                    val uiPeak = service.latestUiPeak
                    val flashlightPeak = service.latestFlashlightPeak

                    val targetHaptic = (hapticPeak * _hapticAudioGain.value * 12f).coerceIn(0f, 1.0f).toDouble().pow(_hapticGamma.value.toDouble()).toFloat()

                    // Asymmetric smoothing for haptics
                    if (targetHaptic > smoothedHapticAmplitude) {
                        smoothedHapticAmplitude = smoothedHapticAmplitude * 0.15f + targetHaptic * 0.85f
                    } else {
                        smoothedHapticAmplitude = smoothedHapticAmplitude * 0.7f + targetHaptic * 0.3f
                    }

                    val finalValue = (smoothedHapticAmplitude * _hapticMultiplier.value)
                    _hapticAmplitude.value = finalValue.coerceIn(0f, 1.2f)

                    // Flashlight Amplitude using the pre-calculated flashlightPeak
                    val fTarget = (flashlightPeak * 16.0f).coerceIn(0f, 1.2f)
                    val fCur = Math.pow(fTarget.toDouble(), 2.2).toFloat()
                    val fDelta = (fCur - _flashlightAmplitude.value).coerceAtLeast(0f)
                    _flashlightAmplitude.value = (fCur + fDelta * 1.5f).coerceIn(0f, 1.2f)
                }

                _uiAmplitude.value = 1.0f

                if (magnitude.isEmpty()) return@collect
                
                val hzPerBin = 44100f / 2048f
                val binLo = (_hapticFreqMin.value / hzPerBin).toInt().coerceIn(0, magnitude.lastIndex)
                val binHi = (_hapticFreqMax.value / hzPerBin).toInt().coerceIn(binLo, magnitude.lastIndex)

                // 2. Beat Detection
                if (_hapticMode.value == HapticMode.BEAT_DETECTION) {
                    hapticBeatDetector.sensitivity = _hapticBeatSensitivity.value
                    if (hapticBeatDetector.detect(magnitude, binLo, binHi)) {
                        _isBeatDetected.value = true
                        viewModelScope.launch {
                            delay(50)
                            _isBeatDetected.value = false
                        }
                    }
                } else {
                    _isBeatDetected.value = false
                }

                if (_flashlightMode.value == TorchMode.BEAT_DETECTION) {
                    val fBinLo = (_flashlightFreqMin.value / hzPerBin).toInt().coerceIn(0, magnitude.lastIndex)
                    val fBinHi = (_flashlightFreqMax.value / hzPerBin).toInt().coerceIn(fBinLo, magnitude.lastIndex)
                    flashlightBeatDetector.sensitivity = _flashlightBeatSensitivity.value
                    if (flashlightBeatDetector.detect(magnitude, fBinLo, fBinHi)) {
                        _isFlashlightBeatDetected.value = true
                        viewModelScope.launch {
                            delay(50)
                            _isFlashlightBeatDetected.value = false
                        }
                    }
                } else {
                    _isFlashlightBeatDetected.value = false
                }
            }
        }

        val prefs = ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
        _developerModeEnabled.value = prefs.getBoolean("developer_mode_v2", false)
        _spoofedDevice.value = prefs.getInt("spoofed_device", DeviceProfile.DEVICE_NP1)
        _autoDeviceMemorize.value = prefs.getBoolean("auto_device_memorize", true)
        _m3eEnabled.value = prefs.getBoolean("m3e_enabled", true)
        _gammaValue.value = prefs.getFloat("gamma_value", 1.0f)
        _spectrumGain.value = prefs.getFloat("spectrum_gain", 1.0f)
        _maxBrightness.value = prefs.getInt("max_brightness", 4095)
        _fftReadMethod.value = com.glyphix.app.util.PreferenceValues.enumOrDefault(AudioProcessor.ReadMethod::class.java, prefs.getString("fft_read_method", null), AudioProcessor.ReadMethod.MAX)
        _glyphsEnabled.value = prefs.getBoolean("glyphs_enabled", true)
        _selectedPreset.value = prefs.getString("selected_preset", "Default") ?: "Default"
        val autoPreset = prefs.getBoolean("auto_preset_enabled", false)
        _isAutoPresetEnabled.value = autoPreset
        AutoPresetEngine.getInstance().setEnabled(autoPreset)
        val sensName = prefs.getString("auto_preset_sensitivity", AutoPresetEngine.SwitchSensitivity.BALANCED.name)
        val sensitivity = try {
            AutoPresetEngine.SwitchSensitivity.valueOf(sensName ?: AutoPresetEngine.SwitchSensitivity.BALANCED.name)
        } catch (_: Exception) {
            AutoPresetEngine.SwitchSensitivity.BALANCED
        }
        _autoPresetSensitivity.value = sensitivity
        AutoPresetEngine.getInstance().setSensitivity(sensitivity)
        AutoPresetEngine.getInstance().addOnPresetAutoSelectedListener { presetKey ->
            _selectedPreset.value = presetKey
            MainActivity.serviceStatic?.setSelectedPreset(presetKey)
            viewModelScope.launch(Dispatchers.IO) {
                prefs.edit().putString("selected_preset", presetKey).apply()
            }
        }
        viewModelScope.launch {
            AutoPresetEngine.getInstance().state.collect { state ->
                if (state.isEnabled && state.activePresetKey.isNotEmpty() && state.activePresetKey != _selectedPreset.value) {
                    _selectedPreset.value = state.activePresetKey
                    MainActivity.serviceStatic?.setSelectedPreset(state.activePresetKey)
                }
            }
        }
        _selectedTheme.value = prefs.getString("selected_theme", "Default") ?: "Default"
        _selectedFont.value = prefs.getString("selected_font", "Rondana") ?: "Rondana"
        _flashlightMultiIntensityForced.value = prefs.getBoolean("flashlight_multi_intensity_forced", false)
        _notificationButtonSet.value = prefs.getString("notification_button_set", "presets") ?: "presets"

        _hapticMotorEnabled.value = prefs.getBoolean("haptic_motor_enabled", false)
        _hapticMode.value = com.glyphix.app.util.PreferenceValues.enumOrDefault(HapticMode::class.java, prefs.getString("haptic_mode", null), HapticMode.BASS_TO_AMPLITUDE)
        _hapticFreqMin.value = prefs.getInt("haptic_freq_min", 20).toFloat()
        _hapticFreqMax.value = prefs.getInt("haptic_freq_max", 250).toFloat()
        _hapticMultiplier.value = prefs.getFloat("haptic_multiplier", 1.0f)
        _hapticAudioGain.value = prefs.getFloat("haptic_audio_gain", 1.0f)
        _hapticGamma.value = prefs.getFloat("haptic_gamma", 2.0f)
        _hapticBeatSensitivity.value = prefs.getFloat("haptic_beat_sensitivity", 1.5f)
        _hapticBeatGamma.value = prefs.getFloat("haptic_beat_gamma", 8.0f)

        _flashlightEnabled.value = prefs.getBoolean("flashlight_enabled", false)
        _flashlightMode.value = com.glyphix.app.util.PreferenceValues.enumOrDefault(TorchMode::class.java, prefs.getString("flashlight_mode", null), TorchMode.AMPLITUDE)
        _flashlightFreqMin.value = prefs.getInt("flashlight_freq_min", 20).toFloat()
        _flashlightFreqMax.value = prefs.getInt("flashlight_freq_max", 250).toFloat()
        _flashlightThreshold.value = prefs.getFloat("flashlight_threshold", 0.15f)
        _flashlightBeatSensitivity.value = prefs.getFloat("flashlight_beat_sensitivity", 1.5f)

        _idleBreathingEnabled.value = prefs.getBoolean("idle_breathing_enabled", false)
        _idlePattern.value = prefs.getString("idle_pattern", "pulse") ?: "pulse"
        _strobeEnabled.value = prefs.getBoolean("strobe_enabled", false)
        _disableGlyphsWhenSilent.value = prefs.getBoolean("disable_glyphs_when_silent", false)
        _overlayEnabled.value = prefs.getBoolean("overlay_enabled", false)
        _overlayTopEnabled.value = prefs.getBoolean("overlay_top_enabled", true)
        _overlayBottomEnabled.value = prefs.getBoolean("overlay_bottom_enabled", false)
        _overlayWidth.value = prefs.getInt("overlay_width", 120)
        _overlayHeight.value = prefs.getInt("overlay_height", 12)
        _overlayHeightBottom.value = prefs.getInt("overlay_height_bottom", 12)
        _overlayYOffset.value = prefs.getInt("overlay_y_offset", 2)
        _overlaySensitivity.value = prefs.getFloat("overlay_sensitivity", 1.0f)
        _overlaySensitivityBottom.value = prefs.getFloat("overlay_sensitivity_bottom", 1.0f)
        _edgeVisualizerEnabled.value = prefs.getBoolean("edge_visualizer_enabled", false)
        _edgeThickness.value = prefs.getInt("edge_thickness", 12)
        _edgeSensitivity.value = prefs.getFloat("edge_sensitivity", 1.0f)
        _edgeBarCountHoriz.value = prefs.getInt("edge_bar_count_horiz", 20)
        _edgeBarCountVert.value = prefs.getInt("edge_bar_count_vert", 40)
        _edgeCornerRadius.value = prefs.getFloat("edge_corner_radius", 2f)
        _edgeTopEnabled.value = prefs.getBoolean("edge_top_enabled", true)
        _edgeBottomEnabled.value = prefs.getBoolean("edge_bottom_enabled", true)

        _lensVisualizerEnabled.value = prefs.getBoolean("lens_visualizer_enabled", false)
        _lensVisualizerRadius.value = prefs.getFloat("lens_visualizer_radius", 16f)
        _lensVisualizerX.value = prefs.getFloat("lens_visualizer_x", 0.50f)
        _lensVisualizerY.value = prefs.getFloat("lens_visualizer_y", 0.03f)
        _lensVisualizerBarWidth.value = prefs.getFloat("lens_visualizer_bar_width", 1f)
        _lensVisualizerMaxHeight.value = prefs.getFloat("lens_visualizer_max_height", 5f)
        _lensVisualizerBarCount.value = prefs.getInt("lens_visualizer_bar_count", 35)
        _lensVisualizerSensitivity.value = prefs.getFloat("lens_visualizer_sensitivity", 0.32f)

        reloadFlashlightSpeedForLevels()

        updateSelectedDevice()
        refreshPresets()
        initDatabase()
    }

    fun initDatabase() {
        // Mock
    }

    fun phoneModelForDevice(device: Int): String {
        return when (device) {
            DeviceProfile.DEVICE_NP1 -> "Nothing Phone (1)"
            DeviceProfile.DEVICE_NP2 -> "Nothing Phone (2)"
            DeviceProfile.DEVICE_NP2A -> "Nothing Phone (2a)"
            DeviceProfile.DEVICE_NP3A -> "Nothing Phone (3a)"
            DeviceProfile.DEVICE_NP3APRO -> "Nothing Phone (3a) Pro"
            DeviceProfile.DEVICE_NP4APRO -> "Nothing Phone (4a) Pro"
            DeviceProfile.DEVICE_NP4A -> "Nothing Phone (4a)"
            DeviceProfile.DEVICE_NP3 -> "Nothing Phone (3)"
            DeviceProfile.DEVICE_NP4B -> "Nothing Phone (4b)"
            else -> "Unknown Device"
        }
    }

    // ── Updates ───────────────────────────────────────────────────────────────
    val _configVersion = MutableStateFlow("Unknown")
    val configVersion = _configVersion.asStateFlow()

    val _remoteConfigVersion = MutableStateFlow<String?>(null)
    val remoteConfigVersion = _remoteConfigVersion.asStateFlow()

    sealed class ConfigUpdateStatus {
        object Idle : ConfigUpdateStatus()
        object Updating : ConfigUpdateStatus()
        data class Success(val message: String) : ConfigUpdateStatus()
        data class Error(val message: String) : ConfigUpdateStatus()
    }
    val _configUpdateStatus = MutableStateFlow<ConfigUpdateStatus>(ConfigUpdateStatus.Idle)
    val configUpdateStatus = _configUpdateStatus.asStateFlow()

    fun resetConfigUpdateStatus() { _configUpdateStatus.value = ConfigUpdateStatus.Idle }

    fun refreshPresets() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                refreshPresetsInternal()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Presets refresh failed, pulling from remote", e)
                // If we are already updating, don't trigger another one
                if (_configUpdateStatus.value !is ConfigUpdateStatus.Updating) {
                    withContext(Dispatchers.Main) {
                        updateZonesConfig()
                    }
                }
            }
        }
    }

    fun refreshPresetsInternal() {
        try {
            val json = AudioCaptureService.loadZonesConfigText(ctx)
            if (json != null) {
                try {
                    val root = JSONObject(json)
                    val version = root.optString("version", "Unknown")
                    _configVersion.value = version
                    
                    // If it's a "simple" fallback config, don't show any presets in the UI
                    // to encourage the user to update to the full version.
                    if (version.contains(".simple")) {
                        Log.d("MainViewModel", "Simple config detected (v$version), clearing preset list")
                        _presetInfos.value = emptyList()
                    } else {
                        val list = AudioCaptureService.loadPresetInfos(ctx, selectedDevice.value)
                        Log.d("MainViewModel", "Loaded ${list.size} presets from zones.config (v$version)")
                        _presetInfos.value = list
                        AutoPresetEngine.getInstance().setAvailablePresets(list)
                        // Automatically replace invalid/"Default" preset keys with the real device default
                        val cur = _selectedPreset.value
                        if (list.isNotEmpty() && (cur.isBlank() || cur.equals("Default", ignoreCase = true) || list.none { it.key == cur })) {
                            val preferred = when (selectedDevice.value) {
                                DeviceProfile.DEVICE_NP3A, DeviceProfile.DEVICE_NP3APRO -> list.firstOrNull { it.key == "np3a" }
                                DeviceProfile.DEVICE_NP2 -> list.firstOrNull { it.key == "np2" }
                                DeviceProfile.DEVICE_NP2A -> list.firstOrNull { it.key == "np2a" }
                                DeviceProfile.DEVICE_NP1 -> list.firstOrNull { it.key == "np1" }
                                DeviceProfile.DEVICE_NP4A -> list.firstOrNull { it.key == "np4a" }
                                DeviceProfile.DEVICE_NP4APRO -> list.firstOrNull { it.key == "np4ap-spectrum" }
                                DeviceProfile.DEVICE_NP3 -> list.firstOrNull { it.key == "np3test" }
                                DeviceProfile.DEVICE_NP4B -> list.firstOrNull { it.key == "np4b" }
                                else -> null
                            } ?: list.first()
                            _selectedPreset.value = preferred.key
                            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                                .edit { putString("selected_preset", preferred.key) }
                            MainActivity.serviceStatic?.setSelectedPreset(preferred.key)
                        }
                    }
                } catch (e: JSONException) {
                    Log.e("MainViewModel", "Invalid JSON in zones.config", e)
                    _configVersion.value = "Invalid JSON"
                    _presetInfos.value = emptyList()
                }
            } else {
                Log.w("MainViewModel", "zones.config text is null")
                _configVersion.value = "Missing"
                _presetInfos.value = emptyList()
            }
        } catch (e: Exception) {
            Log.e("MainViewModel", "Failed to refresh presets internally", e)
            _presetInfos.value = emptyList()
        }
    }

    fun updateLatencyPresets(newPresets: List<Int>) {
        _latencyPresets.value = newPresets
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit {
                    putString("latency_presets", newPresets.joinToString(","))
                }
        }
    }

    fun persistGamma(gamma: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
                .edit { putFloat("gamma_value", gamma) }
        }
    }

    fun reloadLatencyForCurrentRoute(): Int {
        val key = activeLatencyRouteKey()
        if (key != null) {
            val prefs = ctx.getSharedPreferences("viz_prefs", Context.MODE_PRIVATE)
            val saved = prefs.getInt("latency_$key", 0)
            _latencyMs.value = saved
            return saved
        }
        return 0
    }

    fun activeLatencyRouteKey(): String? {
        return MainActivity.serviceStatic?.getActiveAudioRouteKey()
    }

    fun signOut() {
        FirebaseAuth.getInstance().signOut()
        com.glyphix.app.music.MusicIntegration.feature?.signOutGoogle()
        onUnifiedGoogleAccountUpdated(com.glyphix.app.music.UnifiedGoogleAccount(isSignedIn = false))
    }

    fun signInWithEmail(email: String, password: String, onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                Log.d("MainViewModel", "Signing in with email: $email")
                FirebaseAuth.getInstance().signInWithEmailAndPassword(email, password).await()
                withContext(Dispatchers.Main) {
                    Toast.makeText(ctx, "Signed in!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Email sign in failed", e)
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Sign in failed") }
            }
        }
    }

    fun signUpWithEmail(email: String, password: String, onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                Log.d("MainViewModel", "Creating account for: $email")
                FirebaseAuth.getInstance().createUserWithEmailAndPassword(email, password).await()
                withContext(Dispatchers.Main) {
                    Toast.makeText(ctx, "Account created!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Email sign up failed", e)
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Sign up failed") }
            }
        }
    }

    fun linkWithCredential(credential: AuthCredential) {
        val auth = FirebaseAuth.getInstance()
        val currentUser = auth.currentUser
        
        // If there isn't an active user or the user is already signed into a permanent account,
        // sign in directly with the credential.
        if (currentUser == null || !currentUser.isAnonymous) {
            signInWithCredential(credential)
            return
        }

        viewModelScope.launch {
            try {
                Log.d("MainViewModel", "Linking anonymous user with credential...")
                val result = currentUser.linkWithCredential(credential).await()
                val firebaseUser = result.user
                
                // Update profile from firebase user info
                if (firebaseUser != null) {
                    val profile = _userProfile.value?.copy(
                        displayName = firebaseUser.displayName ?: _userNickname.value,
                        profilePictureUrl = firebaseUser.photoUrl?.toString() ?: _userProfile.value?.profilePictureUrl
                    ) ?: UserProfile(
                        userId = firebaseUser.uid,
                        displayName = firebaseUser.displayName ?: "Anonymous",
                        profilePictureUrl = firebaseUser.photoUrl?.toString(),
                        createdAt = System.currentTimeMillis()
                    )
                    userRepository.saveUserProfile(profile)
                    _userProfile.value = profile
                    _userNickname.value = profile.displayName ?: "Anonymous"
                }
                
                syncStats(firebaseUser?.uid)
                withContext(Dispatchers.Main) {
                    Toast.makeText(ctx, "Google account linked!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Linking failed", e)
                
                // If linking fails because credential is in use on another device / already registered:
                val isCollision = e is FirebaseAuthUserCollisionException ||
                        (e is FirebaseAuthException && (
                            e.errorCode == "ERROR_CREDENTIAL_ALREADY_IN_USE" ||
                            e.errorCode == "ERROR_EMAIL_ALREADY_IN_USE" ||
                            e.errorCode == "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL"
                        ))
                val msg = e.message ?: ""
                val msgMatches = msg.contains("provider already linked", ignoreCase = true) || 
                    msg.contains("already in use", ignoreCase = true) ||
                    msg.contains("credential_already_associated", ignoreCase = true) ||
                    msg.contains("account exists", ignoreCase = true) ||
                    msg.contains("already associated", ignoreCase = true)
                
                if (isCollision || msgMatches) {
                    Log.d("MainViewModel", "Credential already linked/registered, signing in instead...")
                    signInWithCredential(credential)
                } else {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ctx, "Linking failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    fun signInWithCredential(credential: AuthCredential) {
        viewModelScope.launch {
            try {
                Log.d("MainViewModel", "Signing in with credential...")
                val result = FirebaseAuth.getInstance().signInWithCredential(credential).await()
                val firebaseUser = result.user
                if (firebaseUser != null) {
                    // Try to fetch existing profile
                    var profile = userRepository.getUserProfile(firebaseUser.uid)
                    if (profile == null) {
                        val newProfile = UserProfile(
                            userId = firebaseUser.uid,
                            displayName = firebaseUser.displayName ?: "Anonymous",
                            profilePictureUrl = firebaseUser.photoUrl?.toString(),
                            createdAt = System.currentTimeMillis()
                        )
                        userRepository.saveUserProfile(newProfile)
                        profile = newProfile
                    } else if (profile.displayName == "Anonymous") {
                        // If existing profile has default name, try to use Google name
                        val googleName = firebaseUser.displayName
                        if (!googleName.isNullOrBlank()) {
                            val updatedProfile = profile.copy(displayName = googleName)
                            userRepository.saveUserProfile(updatedProfile)
                            profile = updatedProfile
                        }
                    }
                    _userProfile.value = profile
                    _userNickname.value = profile.displayName
                    
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ctx, "Welcome, ${profile.displayName}!", Toast.LENGTH_SHORT).show()
                    }
                }
                syncStats(firebaseUser?.uid)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Sign in failed", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(ctx, "Sign in failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun onDevDepressed() {
        // Mock
    }

    override fun onCleared() {
        authStateListener?.let { FirebaseAuth.getInstance().removeAuthStateListener(it) }
        authStateListener = null
        saveStatsLocally()
        if (instance === this) instance = null
        super.onCleared()
    }

    // All StateFlows must exist before listeners/coroutines can observe or mutate them.
    init {
        instance = this
        restorePreferencesAndStartFft()
        startObservers()
    }
}
