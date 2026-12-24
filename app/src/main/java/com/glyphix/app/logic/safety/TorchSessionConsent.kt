package com.glyphix.app.logic.safety

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Explicit foreground confirmation only. Never persist or restore a torch grant. */
object TorchSessionConsent {
    private val grant = MutableStateFlow(false)
    val enabled = grant.asStateFlow()
    internal fun userConfirmedEnable() { grant.value = true }
    @JvmStatic fun isAllowed(): Boolean = grant.value
    @JvmStatic fun revoke() { grant.value = false }
}
