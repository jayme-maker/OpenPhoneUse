package com.phoneuse.agent

import com.phoneuse.risk.RiskCategory

interface UserGate {
    suspend fun confirm(category: RiskCategory, summary: String): Boolean
    suspend fun ask(question: String, options: List<String>): String

    /** Returns once the user presses the done button. */
    suspend fun handToUser(reason: String)

    /**
     * Set once by the executor: [cb] runs when the user takes over from a card with 직접입력, before the
     * handoff bar shows, so the run is tainted from there on (the words after a handoff are not the user's).
     */
    fun onTakeover(cb: () -> Unit) { }
}
