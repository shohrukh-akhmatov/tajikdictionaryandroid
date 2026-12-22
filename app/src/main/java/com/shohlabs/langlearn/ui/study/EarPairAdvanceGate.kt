package com.shohlabs.langlearn.ui.study

/** A stale Ear Trainer control cannot act on a newer mounted pair. */
internal class EarPairAdvanceGate {
    private var current = Any()

    fun ticket(): Any = current

    fun owns(ticket: Any): Boolean = current === ticket

    fun renew() {
        current = Any()
    }

    fun consume(ticket: Any): Boolean {
        if (!owns(ticket)) return false
        renew()
        return true
    }
}
