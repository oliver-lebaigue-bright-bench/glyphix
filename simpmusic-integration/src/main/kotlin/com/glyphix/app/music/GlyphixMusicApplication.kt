// SPDX-License-Identifier: GPL-3.0-only
package com.glyphix.app.music

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.glyphix.app.BuildConfig
import com.maxrave.common.AppIdentity
import com.maxrave.data.di.loader.loadAllModules
import com.maxrave.domain.manager.DataStoreManager
import com.maxrave.simpmusic.BuildKonfig
import com.maxrave.simpmusic.di.viewModelModule
import com.maxrave.simpmusic.service.backup.AutoBackupScheduler
import com.maxrave.simpmusic.utils.VersionManager
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.App as JusPlayerApp
import moe.rukamori.archivetune.JusPlayerHostBridge
import multiplatform.network.cmptoast.AppContext
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.mp.KoinPlatform.getKoin
import org.simpmusic.crashlytics.configCrashlytics
import org.simpmusic.lastfm.configLastfm

/**
 * Unified Application host initialising both native music engines in the same process:
 *  1. JusPlayer (Greeny-Goblins / ArchiveTune) via Hilt (@HiltAndroidApp) — Primary engine
 *  2. SimpMusic (maxrave-dev) via Koin — Seamless fallback / alternative engine
 */
@HiltAndroidApp
class GlyphixMusicApplication :
    Application(),
    SingletonImageLoader.Factory {

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var jusPlayerRuntime: JusPlayerApp

    override fun onCreate() {
        super.onCreate()

        // 1. Initialize JusPlayer (Greeny-Goblins) runtime & host routing
        JusPlayerHostBridge.hostActivityClass = com.glyphix.app.ui.MainActivity::class.java
        jusPlayerRuntime = JusPlayerApp.attachAndInitialize(this)

        // 2. Initialize SimpMusic Koin graph (fallback / switchable engine)
        AppContext.set(applicationContext)
        startKoin {
            androidContext(this@GlyphixMusicApplication)
            loadAllModules(
                AppIdentity(
                    applicationId = BuildConfig.APPLICATION_ID,
                    versionName = BuildConfig.VERSION_NAME,
                    platform = "Android ${Build.VERSION.RELEASE}",
                    isDevBuild = BuildConfig.DEBUG,
                ),
            )
            modules(viewModelModule)
        }
        configLastfm(BuildKonfig.lastfmApiKey, BuildKonfig.lastfmSecret)
        if (BuildKonfig.sentryDsn.isNotBlank()) configCrashlytics(this, BuildKonfig.sentryDsn)
        applicationScope.launch {
            runCatching {
                AutoBackupScheduler(
                    this@GlyphixMusicApplication,
                    getKoin().get<DataStoreManager>(),
                ).observeAndSchedule()
            }
        }
        VersionManager.initialize(BuildConfig.VERSION_NAME)

        // 3. Install the unified dual-engine feature into Glyphix
        MusicIntegration.install(NativeMusicFeature(this))
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::jusPlayerRuntime.isInitialized) {
            jusPlayerRuntime.handleTrimMemory(level)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        if (::jusPlayerRuntime.isInitialized) {
            jusPlayerRuntime.createImageLoader(context)
        } else {
            ImageLoader.Builder(this).build()
        }
}
