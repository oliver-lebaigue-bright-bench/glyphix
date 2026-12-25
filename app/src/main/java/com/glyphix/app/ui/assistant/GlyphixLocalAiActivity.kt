package com.glyphix.app.ui.assistant

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.ui.platform.LocalContext
import com.glyphix.app.logic.terms.TermsStore
import com.glyphix.app.ui.PrimaryScreens.LocalAiPanel

/** Separate activity keeps system document-picker state independent of the assist invocation. */
class GlyphixLocalAiActivity : ComponentActivity() {
    private fun allowed() = TermsStore.hasAccepted(this) && getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!allowed()) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val context = LocalContext.current
            val dark = isSystemInDarkTheme()
            val colours = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colours) { LocalAiPanel { finish() } }
        }
    }
    override fun onResume() { super.onResume(); if (!allowed()) finish() }
}
