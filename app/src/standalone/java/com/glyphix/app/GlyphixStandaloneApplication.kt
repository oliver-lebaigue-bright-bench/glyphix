// SPDX-License-Identifier: MIT
package com.glyphix.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/** Standalone Application class used when building :app without the dual-music integration. */
@HiltAndroidApp
class GlyphixStandaloneApplication : Application()
