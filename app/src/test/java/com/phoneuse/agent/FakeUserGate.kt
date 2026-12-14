package com.phoneuse.agent

import com.phoneuse.risk.RiskCategory

class FakeUserGate : UserGate {
    var confirmResult = true
    var askResult = ""
    val confirms = mutableListOf<Pair<RiskCategory, String>>()
    val asks = mutableListOf<Pair<String, List<String>>>()
    val handoffs = mutableListOf<String>()

    /** Set instead of [confirmResult] per call, for a gate that changes its mind (a takeover, then a yes). */
    var confirmHook: ((RiskCategory, String) -> Boolean)? = null

    /** The executor's taint callback, kept so a test can fire 직접입력 from inside [confirmHook]. */
    private var takeover: (() -> Unit)? = null

    override fun onTakeover(cb: () -> Unit) {
        takeover = cb
    }

    /** Fires the stored [onTakeover] callback, as a card's 직접입력 button does. */
    fun fireTakeover(summary: String) {
        takeover?.invoke()
        handoffs += summary
    }

    override suspend fun confirm(category: RiskCategory, summary: String): Boolean {
        confirms += category to summary
        return confirmHook?.invoke(category, summary) ?: confirmResult
    }

    override suspend fun ask(question: String, options: List<String>): String {
        asks += question to options
        return askResult
    }

    override suspend fun handToUser(reason: String) {
        handoffs += reason
    }
}
