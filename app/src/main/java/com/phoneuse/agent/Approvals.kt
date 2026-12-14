package com.phoneuse.agent

import android.content.Context
import android.content.SharedPreferences
import com.phoneuse.risk.PermissionMode
import com.phoneuse.risk.RiskCategory
import com.phoneuse.risk.RiskGuard
import java.time.LocalDate

/** How far an approval the user gave (the card's ㅇㅇ) is remembered in [PermissionMode.AUTO] (§2·§3). */
enum class ApprovalScope { TASK, APP, FOREVER }

/**
 * The approval memory and the sensitive-app answers (DESIGN-CLICKPHONE §3·§5-a). One instance per run holds
 * the TASK-scoped keys (they die with the run); the companion holds what outlives it: the APP and FOREVER
 * keys, and which apps the user called sensitive in the "이 앱 민감하게 볼까?" flow. With an app context the
 * FOREVER keys and the answers persist in a preferences file; without one (unit tests) it is memory only.
 *
 * A key names the contact, the app and the action: the package, the category and the summary's first line
 * with the typed quote stripped — for send_sms and a call that first line is the recipient, for a tap the
 * tool, its label and the dialog it sits in.
 */
class Approvals(private val scope: () -> ApprovalScope) {
    /** Keys approved in this run (TASK scope); gone with the executor. */
    private val here = mutableSetOf<String>()

    /** The memory key of one confirmation: package, category and the action's first line. */
    fun keyOf(category: RiskCategory, summary: String, pkg: String?): String =
        "${pkg.orEmpty()}|${category.name}|${summary.lineSequence().firstOrNull().orEmpty().replace(TRAILING_QUOTE, "")}"

    /** Whether this exact contact, app and action was approved before and still counts (scope and taint aside). */
    fun hit(category: RiskCategory, summary: String, pkg: String?): Boolean {
        // A FOREVER key is looked up without the package prefix too: it holds anywhere (§3).
        val k = keyOf(category, summary, pkg)
        if (k in here) return true
        if (ApprovalsStore.hit(k, pkg)) return true
        if (pkg != null) return ApprovalsStore.hit(keyOf(category, summary, null), null) &&
            ApprovalsStore.foreverContains(keyOf(category, summary, null))
        return false
    }

    /** Remembers an approval the user gave, in the configured scope. */
    fun remember(category: RiskCategory, summary: String, pkg: String?) {
        val k = keyOf(category, summary, pkg)
        here += k
        ApprovalsStore.remember(k, scope(), pkg)
        // A FOREVER approval holds anywhere: the same action is also stored without the package prefix (§3).
        if (scope() == ApprovalScope.FOREVER && pkg != null) {
            ApprovalsStore.remember(keyOf(category, summary, null), ApprovalScope.FOREVER, null)
        }
    }

    /** Whether the user's answers and the auto-estimate both leave this app's sensitivity unknown. */
    fun shouldSuggest(pkg: String): Boolean = ApprovalsStore.sensitive[pkg] == null && !RiskGuard.isSensitivePackage(pkg)

    /** Whether watch mode supervises [pkg]: the user said so, or the auto-estimate says so. */
    fun isSensitive(pkg: String): Boolean = ApprovalsStore.sensitive[pkg] == true || RiskGuard.isSensitivePackage(pkg)

    /** Records the answer to "이 앱 민감하게 볼까?" and keeps it. */
    fun setSensitive(pkg: String, on: Boolean) {
        ApprovalsStore.sensitive[pkg] = on
        ApprovalsStore.save()
    }

    private companion object {
        /** The typed quote cardControl appends (" — \"…\""): the body varies, the contact and the action do not. */
        val TRAILING_QUOTE = Regex(""" — "[^"]*"$""")
    }
}

/**
 * The full-mode ledger (§3): sends and money within the caps go without a card; beyond them the card
 * returns, told. Every SEND, MONEY and DELETE step counts once, and the card's largest money amount
 * ([RiskGuard.amountOf]) joins the sums. The per-day half is process-wide and resets when the day turns;
 * the per-run half lives in the executor.
 *
 * shortcut: the day counts die with the process — a restart re-fills the day; move them to DataStore if the
 * daily cap must survive it.
 */
class FullLimits {
    private var runCount = 0
    private var runAmount = 0L

    /** Whether one more step of [category] with [summary]'s money fits the caps (run and day). */
    fun within(category: RiskCategory, summary: String): Boolean {
        if (category !in COUNTED) return true
        val n = RiskGuard.amountOf(summary)
        Entries.rollDay()
        return runCount + 1 <= SENDS_PER_RUN && runAmount + n <= AMOUNT_PER_RUN &&
            Entries.count + 1 <= SENDS_PER_DAY && Entries.amount + n <= AMOUNT_PER_DAY
    }

    /** Counts one step that went (within the caps or the user's card said so). */
    fun record(category: RiskCategory, summary: String) {
        if (category !in COUNTED) return
        val n = RiskGuard.amountOf(summary)
        runCount++
        runAmount += n
        Entries.add(1, n)
    }

    companion object {
        val COUNTED = setOf(RiskCategory.SEND, RiskCategory.MONEY, RiskCategory.DELETE)
        const val SENDS_PER_RUN = 10
        const val AMOUNT_PER_RUN = 100_000L
        const val SENDS_PER_DAY = 30
        const val AMOUNT_PER_DAY = 300_000L

        /** Test seam: empties the day's sums, so one test's sends do not reach the next. */
        fun resetDay() = Entries.reset()
    }

    /** The day's sums, shared by every run of the process; reset when [LocalDate] turns. */
    private object Entries {
        var day = LocalDate.now()
            private set
        var count = 0
            private set
        var amount = 0L
            private set

        fun rollDay() {
            val today = LocalDate.now()
            if (today != day) {
                day = today
                count = 0
                amount = 0
            }
        }

        fun add(n: Int, sum: Long) {
            rollDay()
            count += n
            amount += sum
        }

        fun reset() {
            day = LocalDate.now()
            count = 0
            amount = 0
        }
    }
}

/**
 * What outlives the run's [Approvals]: the remembered approvals (APP and FOREVER scopes) and the sensitive-app
 * answers, persisted in a preferences file once [attach] has a context. Keys are the strings
 * [Approvals.keyOf] makes; an APP key counts while its package is still the one in front.
 */
internal object ApprovalsStore {
    private val approvals = mutableMapOf<String, Entry>()
    val sensitive = mutableMapOf<String, Boolean>()
    private var prefs: SharedPreferences? = null
    private var loaded = false

    private class Entry(val scope: ApprovalScope, val pkg: String?)

    /** Loads the stored keys and answers once; [context] may be null in unit tests (memory only). */
    fun attach(context: Context?) {
        if (context == null || loaded) return
        loaded = true
        val p = context.getSharedPreferences("approvals", Context.MODE_PRIVATE)
        prefs = p
        p.getString("forever", "")!!.split("\n").forEach { line ->
            val (k, pkg) = line.split("|", limit = 2).let { it[0] to it.getOrNull(1).orEmpty() }
            if (k.isNotEmpty()) approvals[k] = Entry(ApprovalScope.FOREVER, pkg.ifEmpty { null })
        }
        p.getString("sensitive", "")!!.split("\n").forEach { line ->
            val parts = line.split("=", limit = 2)
            if (parts[0].isNotEmpty() && parts.size == 2) sensitive[parts[0]] = parts[1] == "1"
        }
    }

    fun remember(key: String, scope: ApprovalScope, pkg: String?) {
        when (scope) {
            ApprovalScope.TASK -> Unit // the run's own set holds it
            ApprovalScope.APP -> approvals[key] = Entry(scope, pkg)
            ApprovalScope.FOREVER -> approvals[key] = Entry(scope, pkg)
        }
        save()
    }

    /** Whether [key] is remembered and, for an APP-scope key, its package is still the one in front. */
    fun hit(key: String, pkgNow: String?): Boolean = approvals[key]?.let { entry ->
        entry.scope == ApprovalScope.FOREVER || entry.pkg == pkgNow
    } == true

    /** Whether [key] names a FOREVER-scope approval (it holds anywhere, any package). */
    fun foreverContains(key: String): Boolean = approvals[key]?.scope == ApprovalScope.FOREVER

    /** Writes the FOREVER keys and the answers back; APP keys die with the process (the app closes anyway). */
    fun save() {
        val p = prefs ?: return
        val forever = approvals.filterValues { it.scope == ApprovalScope.FOREVER }
            .entries.joinToString("\n") { (k, e) -> "$k|${e.pkg.orEmpty()}" }
        val sens = sensitive.entries.joinToString("\n") { (pkg, on) -> "$pkg=${if (on) "1" else "0"}" }
        p.edit().putString("forever", forever).putString("sensitive", sens).apply()
    }

    /** Test seam: drops everything, stored and live. */
    fun reset() {
        approvals.clear()
        sensitive.clear()
        prefs = null
        loaded = false
    }
}