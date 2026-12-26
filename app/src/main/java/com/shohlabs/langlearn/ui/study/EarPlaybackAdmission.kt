package com.shohlabs.langlearn.ui.study

/** One active Ear playback request. Only actual start may grant one scoring admission. */
internal class EarPlaybackAdmission {
    private var current: Any? = null
    private var started = false

    fun begin(): Any = Any().also {
        current = it
        started = false
    }

    fun isCurrent(request: Any): Boolean = current === request

    fun acknowledgeStart(request: Any): Boolean {
        if (!isCurrent(request)) return false
        started = true
        return true
    }

    fun canScore(request: Any): Boolean = isCurrent(request) && started

    fun consume(request: Any): Boolean {
        if (!canScore(request)) return false
        invalidate()
        return true
    }

    fun fail(request: Any): Boolean {
        if (!isCurrent(request)) return false
        invalidate()
        return true
    }

    fun invalidate() {
        current = null
        started = false
    }
}

/** The Ear drill keeps its US English voice and never queues a known nonlocal/uninstalled voice. */
internal fun isInstalledEarEnglishVoice(
    language: String,
    country: String,
    needsNetwork: Boolean,
    hasNotInstalledFlag: Boolean,
): Boolean = language == "en" && country == "US" && !needsNetwork && !hasNotInstalledFlag
