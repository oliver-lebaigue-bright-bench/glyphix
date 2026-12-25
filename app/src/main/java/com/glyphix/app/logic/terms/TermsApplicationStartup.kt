package com.glyphix.app.logic.terms

/** Unified builds can defer optional third-party runtime until local terms are acknowledged. */
interface TermsApplicationStartup {
    fun initializeAfterTerms()
}
