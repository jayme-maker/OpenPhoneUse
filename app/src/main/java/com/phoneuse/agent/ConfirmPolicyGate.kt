package com.phoneuse.agent

import com.phoneuse.risk.PermissionMode
import com.phoneuse.risk.RiskCategory
import com.phoneuse.risk.RiskGuard

/**
 * The confirmations Settings "메시지 보내기 전 확인" can switch off: SEND (messages, mail, posts) and CHANGE (alarm,
 * wallpaper). MONEY, SECURITY and DELETE are the user's own always-confirm scope and always ask here; the one
 * exception is upstream: ToolExecutor lets a DELETE through without reaching the gate when the user asked for
 * that deletion and the AI judge calls it that single recoverable item (see ToolExecutor.deleteSkips).
 */
object ConfirmPolicy {
    val SWITCHABLE: Set<RiskCategory> = RiskGuard.SWITCHABLE

    /** Whether [category] asks the user, given whether confirmations are required ([confirmSend]). */
    fun asks(category: RiskCategory, confirmSend: Boolean): Boolean = confirmSend || category !in SWITCHABLE
}

/**
 * The policy gate (DESIGN-CLICKPHONE §3): [inner], except that what the category×mode table lets through
 * passes without a card. [confirmSend] is the old switch-and-taint mix, read at each confirmation, so taint
 * a run picks up on the way turns the cards back on at once. [mode] picks the table; in [PermissionMode.AUTO]
 * an approval already given for the same contact, app and action ([memory]) skips the card again while the run
 * is clean and unwatched; in [PermissionMode.FULL] everything goes within [limits] and the card returns —
 * told, never quiet — beyond them. [watching] (a sensitive app in front, §5-a) turns the skips back into
 * cards and marks them "감독 중".
 *
 * A SEND is skipped only for a call that claimed user_authorized ([claimed], see [forClaim]): the user's own
 * message fixed the recipient and the content. A send whose content the model wrote always asks, switch or not.
 */
class ConfirmPolicyGate(
    private val inner: UserGate,
    private val claimed: Boolean = false,
    private val confirmSend: () -> Boolean,
    private val mode: () -> PermissionMode = { PermissionMode.CONSERVATIVE },
    private val custom: () -> Set<RiskCategory> = { emptySet() },
    private val tainted: () -> Boolean = { false },
    private val memory: Approvals? = null,
    private val limits: FullLimits? = null,
    private val watching: () -> Boolean = { false },
    private val pkg: () -> String? = { null },
    private val onHandoff: () -> Unit = {},
) : UserGate {
    /** This gate for one call: [userAuthorized] is whether that call claimed user_authorized. */
    fun forClaim(userAuthorized: Boolean): ConfirmPolicyGate =
        if (userAuthorized == claimed) this
        else ConfirmPolicyGate(inner, userAuthorized, confirmSend, mode, custom, tainted, memory, limits, watching, pkg, onHandoff)

    override fun onTakeover(cb: () -> Unit) = inner.onTakeover(cb)

    override suspend fun confirm(category: RiskCategory, summary: String): Boolean {
        // Full mode first: within the caps every step goes on its own, a send included; beyond them the card returns.
        if (mode() == PermissionMode.FULL) return fullStep(category, summary)
        // The approval memory comes next: a step the user already approved for this contact, app and action
        // skips its card even before the SEND-always-asks rule, while the run is clean and unwatched.
        if (mode() == PermissionMode.AUTO && !tainted() && !watching() &&
            memory?.hit(category, summary, pkg()) == true
        ) return true
        // Custom mode asks only for the categories the user checked (a tainted run still asks).
        if (mode() == PermissionMode.CUSTOM) {
            return if (RiskGuard.carded(category, PermissionMode.CUSTOM, false, tainted(), custom())) carded(category, summary) else true
        }
        return when {
            category == RiskCategory.SEND && !claimed -> carded(category, summary)
            RiskGuard.carded(category, mode(), confirmSend(), tainted()) -> carded(category, summary)
            else -> true
        }
    }

    /** The card path, with watch mode's "감독 중" mark in front of what the user reads. */
    private suspend fun carded(category: RiskCategory, summary: String): Boolean {
        val noted = if (watching()) "감독 중 · $summary" else summary
        val ok = inner.confirm(category, noted)
        if (ok && mode() == PermissionMode.AUTO && memory != null) memory.remember(category, summary, pkg())
        return ok
    }

    /**
     * Full mode's step: within the caps it goes and is counted; beyond them the card returns — told, never
     * quiet — and an approval joins the day's sums.
     */
    private suspend fun fullStep(category: RiskCategory, summary: String): Boolean {
        val l = limits ?: return true
        if (l.within(category, summary)) {
            l.record(category, summary)
            return true
        }
        val noted = if (watching()) "감독 중 · $summary" else summary
        val ok = inner.confirm(category, noted)
        if (ok) l.record(category, summary)
        return ok
    }

    override suspend fun ask(question: String, options: List<String>): String = inner.ask(question, options)

    override suspend fun handToUser(reason: String) {
        inner.handToUser(reason)
        onHandoff()
    }
}