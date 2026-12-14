package com.phoneuse.agent

import com.phoneuse.screen.CompressedScreen
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/*
 * The snapshot-refs discipline of agent-desktop (Apache-2.0, vercel-labs), reproduced in Kotlin: a screen read
 * gets an id, its lines get qualified refs (@s1:e3), and an action on a ref re-identifies the element by its
 * capture proof (window, class, label — or place, when the label is blank) or refuses before it touches the
 * screen. Values and bounds are never identity: bounds name a blank label's place, not what it holds. The envelope (ok/command/data|error with a disposition) is additive: the prose the model already
 * reads stays below it.
 */

/** One observation and the refs allocated from it. [id] is what a ref's first half names. */
internal data class SnapshotRef(val id: String, val screen: CompressedScreen)

/** The diff of [now] against [since]: the changed lines with their refs, and how many of each. */
internal data class SnapshotDiff(val lines: List<String>, val added: Int, val gone: Int, val moved: Int)

/** A drill: one element's subtree lines as they read, and how many elements they are. */
internal data class Subtree(val lines: List<String>, val elements: Int)

internal sealed interface RefOutcome {
    data class Found(val index: Int) : RefOutcome

    data class Ambiguous(val count: Int) : RefOutcome

    data object Stale : RefOutcome

    data object Invalid : RefOutcome
}

/** A ref that could not be acted on: nothing was dispatched. [live] is the screen the refusal judges. */
internal class RefRefused(
    val tool: String, val ref: String, val outcome: RefOutcome, val live: CompressedScreen,
) : Exception(ref)

internal object Refs {
    private val PATTERN = Regex("""@s(\d+):e(\d+)""")

    /**
     * The capture proof of element [index]: window, class and label. A blank label proves nothing by itself, so
     * its place is its proof: window, class and bounds — the same place and class are the same element. (A MIUI
     * dialog's checkbox carries its label in the TextView beside it and reads blank here.)
     */
    fun keyOf(index: Int, screen: CompressedScreen): Triple<Int, String?, String>? {
        val node = screen.elements[index] ?: return null
        val label = screen.fullLabels[index]?.trim()
        if (label.isNullOrEmpty()) return Triple(node.windowId, node.className, "§" + node.bounds.toString())
        return Triple(node.windowId, node.className, label)
    }

    fun countOf(key: Triple<Int, String?, String>, screen: CompressedScreen): Int =
        screen.elements.keys.count { keyOf(it, screen) == key }

    /**
     * [text] as a qualified ref: its snapshot must still be held, the proof must be unique inside that
     * snapshot, then land on exactly one element of [live]. Zero matches is stale, two or more ambiguous;
     * both refuse before anything is sent.
     */
    fun resolve(text: String, store: Map<String, SnapshotRef>, live: CompressedScreen): RefOutcome {
        val match = PATTERN.matchEntire(text) ?: return RefOutcome.Invalid
        val snapshot = store["s" + match.groupValues[1]] ?: return RefOutcome.Stale
        val key = keyOf(match.groupValues[2].toInt(), snapshot.screen) ?: return RefOutcome.Stale
        val inSnapshot = countOf(key, snapshot.screen)
        if (inSnapshot > 1) return RefOutcome.Ambiguous(inSnapshot)
        val hits = live.elements.keys.filter { keyOf(it, live) == key }
        return when (hits.size) {
            0 -> RefOutcome.Stale
            1 -> RefOutcome.Found(hits[0])
            else -> RefOutcome.Ambiguous(hits.size)
        }
    }

    fun ok(command: String, data: JsonObject): String =
        buildJsonObject { put("ok", true); put("command", command); put("data", data) }.toString()

    /** A refusal: nothing was sent, so the retry is safe and the delivery never happened. */
    fun error(command: String, code: String, message: String, suggestion: String, recovery: String): String =
        buildJsonObject {
            put("ok", false)
            put("command", command)
            putJsonObject("error") {
                put("code", code)
                put("message", message)
                put("suggestion", suggestion)
                put("recovery", recovery)
                putJsonObject("disposition") { put("delivery", "not_delivered"); put("retry", "safe") }
            }
        }.toString()

    /** What a call that dispatched says about itself: delivered, and the effect not proved. */
    fun actionData(action: String, ref: String?): JsonObject = buildJsonObject {
        put("action", action)
        if (ref != null) put("ref", ref)
        putJsonObject("disposition") { put("delivery", "delivered_unverified"); put("retry", "unsafe") }
    }

    fun screenData(snapshot: SnapshotRef?): JsonObject = buildJsonObject {
        val s = snapshot ?: return@buildJsonObject
        put("snapshot", s.id)
        put("complete", !s.screen.truncated && s.screen.omitted == 0)
        put("truncated", s.screen.truncated)
        put("nodes_observed", s.screen.nodesObserved)
        put("ref_form", "@${s.id}:e<N>")
    }

    /** The refusal the model reads: what is wrong, what to call instead, and how the call recovers. */
    fun refusal(tool: String, outcome: RefOutcome): String = when (outcome) {
        RefOutcome.Stale -> error(
            tool, "STALE_REF", "the ref names an element the live screen no longer shows",
            "call get_screen and take a new ref", "reobserve",
        )
        is RefOutcome.Ambiguous -> error(
            tool, "AMBIGUOUS_TARGET", "the ref's proof matches ${outcome.count} elements on the live screen",
            "read a wider get_screen and pick one of them by its own ref", "reobserve",
        )
        RefOutcome.Invalid -> error(
            tool, "INVALID_ARGS", "a ref looks like @s1:e3",
            "pass ref as @s1:e3, the snapshot id then the element number", "fix_args",
        )
        is RefOutcome.Found -> error(tool, "INVALID_ARGS", "unreachable", "", "fix_args")
    }

    /** The [n] of an element line ("[3] Button ..."); null for the header and the omitted tail. */
    fun lineIndex(line: String): Int? = LINE.find(line)?.groupValues?.get(1)?.toInt()

    private val LINE = Regex("""\[(\d+)\]""")

    /** [screen]'s element lines keyed by their [n]; the header and the omitted tail have none. */
    private fun lineMap(s: CompressedScreen): Map<Int, String> =
        s.refText.lines().mapNotNull { l -> lineIndex(l)?.let { it to l } }.toMap()

    /** The guard for an element [keyOf] cannot place — none today, since a blank label now proves by its bounds. */
    private fun posKey(i: Int): Triple<Int, String?, String> = Triple(-1 - i, null, "")

    /**
     * [now] against [since]: the lines that changed, each as it reads with its ref — added (+), gone (−, the old
     * line) and moved (~, the new line saying where it was). Identity is the capture proof, so an element whose
     * index shifted is the same element; a blank label keeps its position.
     */
    fun diff(since: SnapshotRef, now: SnapshotRef): SnapshotDiff {
        val oldKeys = HashMap<Triple<Int, String?, String>, Int>()
        for ((i, _) in since.screen.elements) oldKeys.putIfAbsent(keyOf(i, since.screen) ?: posKey(i), i)
        val newKeys = HashMap<Triple<Int, String?, String>, Int>()
        for ((i, _) in now.screen.elements) newKeys.putIfAbsent(keyOf(i, now.screen) ?: posKey(i), i)
        val lines = ArrayList<String>()
        var added = 0
        var moved = 0
        var gone = 0
        for ((i, line) in lineMap(now.screen)) {
            val old = oldKeys[keyOf(i, now.screen) ?: posKey(i)]
            when {
                old == null -> { lines += "+ $line"; added++ }
                old != i -> { lines += "~ $line was @${since.id}:e$old"; moved++ }
            }
        }
        for ((j, line) in lineMap(since.screen)) {
            if ((keyOf(j, since.screen) ?: posKey(j)) !in newKeys) { lines += "- $line"; gone++ }
        }
        return SnapshotDiff(lines, added, gone, moved)
    }

    /**
     * The subtree of element [root]: its own line and the lines of its descendants, as they read (same [n], same
     * refs), plus the header and the omitted tail. Descendants are the elements of the same window whose path
     * continues the root's.
     */
    fun subtree(screen: CompressedScreen, root: Int): Subtree {
        val node = screen.elements.getValue(root)
        val lines = screen.refText.lines().filter { l ->
            val i = lineIndex(l)
            i == null || (screen.elements.getValue(i).windowId == node.windowId &&
                screen.elements.getValue(i).path.take(node.path.size) == node.path)
        }
        return Subtree(lines, lines.count { lineIndex(it) != null })
    }
}