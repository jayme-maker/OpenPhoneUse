package com.phoneuse.memory

/** Whether a tip is a way that worked in the app ([SUCCESS]) or an attempt that got stuck there ([DEAD_END]). */
enum class TipKind { SUCCESS, DEAD_END }

/**
 * How a device task was done in one app: [task] is a short summary of it (see [AppTips.task]; never the user's
 * message verbatim), [steps] the actions with what each did (never typed text). [kind] says whether the attempt
 * worked ([TipKind.SUCCESS]) or got stuck ([TipKind.DEAD_END], e.g. a failed finish or a run that ran out of
 * steps). A new task in the same app gets the best few as hints, so it takes fewer turns and repeats neither.
 */
data class AppTip(val id: Long, val packageName: String, val task: String, val steps: String, val createdAt: Long, val kind: TipKind = TipKind.SUCCESS)

interface AppTipStore {
    /** Stores a tip; the same task in the same app replaces the older one (of either kind). Each app keeps its newest [PER_APP]. */
    suspend fun add(packageName: String, task: String, steps: String, kind: TipKind = TipKind.SUCCESS): Long

    /** The [n] tips of [packageName] that best match [query], newer first among equals. */
    suspend fun top(packageName: String, query: String, n: Int = 3): List<AppTip>
    suspend fun count(): Int
    suspend fun deleteAllTips()

    companion object {
        const val PER_APP = 30
        const val MAX_TASK = 80
        const val MAX_STEPS = 400
    }
}

object AppTips {
    private val QUOTED = Regex("\"[^\"]*\"|'[^']*'|“[^”]*”|‘[^’]*’|「[^」]*」")

    /**
     * The task as kept in a tip: the first sentence of finish's [summary], quoted parts (often the text that was
     * sent or typed) replaced by "…", at most [AppTipStore.MAX_TASK] characters. Null when nothing is left.
     */
    fun task(summary: String): String? {
        val first = summary.lineSequence().firstOrNull { it.isNotBlank() } ?: return null
        val cleaned = QUOTED.replace(first, "…").replace(Regex("\\s+"), " ").trim()
        val sentence = Regex("^.*?[.!?。](\\s|$)").find(cleaned)?.value?.trim() ?: cleaned
        return sentence.take(AppTipStore.MAX_TASK).trim().takeIf { it.isNotEmpty() }
    }

    /** Ranks [tips] for [query] by the terms their task and steps share with it, newer first among equals. */
    fun rank(query: String, tips: List<AppTip>, n: Int): List<AppTip> {
        val terms = MemoryText.terms(query)
        return tips.sortedWith(
            compareByDescending<AppTip> { t -> terms.count { it in (t.task + " " + t.steps).lowercase() } }
                .thenByDescending { it.createdAt }
                .thenByDescending { it.id },
        ).take(n)
    }

    /** Actions of a run joined into one line, cut to [AppTipStore.MAX_STEPS]. */
    fun steps(actions: List<String>): String {
        val line = actions.joinToString(" → ") { it.replace(Regex("\\s+"), " ").trim() }
        return if (line.length <= AppTipStore.MAX_STEPS) line else line.take(AppTipStore.MAX_STEPS - 1) + "…"
    }

    /** The note added to the model input when a task reaches [packageName]: what worked there before and what got stuck; null when there is nothing to say. */
    fun note(packageName: String, tips: List<AppTip>): String? {
        val worked = tips.filter { it.kind == TipKind.SUCCESS }.take(SHOWN_WORKED)
        val stuck = tips.filter { it.kind == TipKind.DEAD_END }.take(SHOWN_STUCK)
        if (worked.isEmpty() && stuck.isEmpty()) return null
        return buildString {
            append("[앱 조작 요령 · ").append(packageName).append("] 전에 이 앱에서 해본 방법이에요. 성공한 방법과 실패한 방법(피하세요)이고, 화면이 다르면 무시하세요.")
            for (t in worked) append("\n- 성공: ").append(t.task).append(": ").append(t.steps)
            for (t in stuck) append("\n- 실패·하지 마라: ").append(t.task).append(": ").append(t.steps)
        }
    }

    /** How many tips of each kind the note shows; the lookup asks for both kinds together (see AgentRunner). */
    const val SHOWN_WORKED = 3
    const val SHOWN_STUCK = 2
}
