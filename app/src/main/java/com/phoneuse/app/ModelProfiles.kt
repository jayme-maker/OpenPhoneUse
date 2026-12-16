package com.phoneuse.app

import com.phoneuse.model.ModelClient
import com.phoneuse.model.ModelException
import com.phoneuse.model.ModelTurn
import com.phoneuse.model.InputItem
import com.phoneuse.model.ToolSpec
import com.phoneuse.model.WebSearchCall
import kotlinx.coroutines.CancellationException

/** One address+key+model the main chain may fall back through; order in the stored list is the chain order (0 = main). */
data class ModelProfile(
    val id: String,
    val label: String,
    /** OpenAI-compatible base URL; empty for provider-default modes (see SettingsStore migration). */
    val baseUrl: String,
    val model: String,
)

/** Feature slots that may point at a profile instead of following the main chain head. */
enum class ModelSlot { MAIN, LIGHT, SAFETY }

/**
 * The fallback chain for a slot: the slot's profile first, then the main chain in stored order, ids de-duplicated.
 * A null/unknown [slotProfileId] follows the main chain unchanged.
 */
internal fun resolveChain(profiles: List<ModelProfile>, slotProfileId: String?): List<ModelProfile> {
    if (profiles.isEmpty()) return emptyList()
    val head = profiles.firstOrNull { it.id == slotProfileId }
    val ordered = if (head == null) profiles else listOf(head) + profiles
    return ordered.distinctBy { it.id }
}

/** Whether [e] is worth trying the next profile for: 429/5xx/404/408/409/425, credential rejects, network/timeout (status null). 400-class request errors stay. */
internal fun isFallbackEligible(e: ModelException): Boolean {
    if (e.code == ModelException.PLAN_USAGE_LIMIT) return false
    val s = e.status ?: return true
    return s == 401 || s == 403 || s == 404 || s == 408 || s == 409 || s == 425 || s == 429 || s in 500..599
}

/**
 * Tries each client in order; an eligible failure moves to the next profile. No fallback once output already
 * streamed (a retry would duplicate it) or the failure says output was produced. Cancellation always propagates.
 */
class FallbackModelClient(
    private val clients: List<ModelClient>,
    private val onFallback: (nextIndex: Int, error: Throwable) -> Unit = { _, _ -> },
) : ModelClient {
    init { require(clients.isNotEmpty()) { "FallbackModelClient needs at least one client" } }

    override suspend fun next(
        instructions: String,
        input: List<InputItem>,
        tools: List<ToolSpec>,
        onTextDelta: (String) -> Unit,
    ): ModelTurn {
        var streamed = false
        return runChain(blocked = { streamed }) { it.next(instructions, input, tools) { d -> streamed = true; onTextDelta(d) } }
    }

    override suspend fun next(
        instructions: String,
        input: List<InputItem>,
        tools: List<ToolSpec>,
        onTextDelta: (String) -> Unit,
        onSearch: (WebSearchCall) -> Unit,
    ): ModelTurn {
        var streamed = false
        var searched = false
        return runChain(blocked = { streamed || searched }) {
            it.next(instructions, input, tools, { d -> streamed = true; onTextDelta(d) }, { s -> searched = true; onSearch(s) })
        }
    }

    private suspend fun runChain(blocked: () -> Boolean, call: suspend (ModelClient) -> ModelTurn): ModelTurn {
        var last: Throwable? = null
        clients.forEachIndexed { i, client ->
            try {
                return call(client)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ModelException) {
                if (i == clients.lastIndex || blocked() || e.afterOutput || !isFallbackEligible(e)) throw e
                last = e
                onFallback(i + 1, e)
            } catch (e: Exception) {
                // SDK/IO failures not wrapped as ModelException: another profile is still worth one try.
                if (i == clients.lastIndex || blocked()) throw e
                last = e
                onFallback(i + 1, e)
            }
        }
        throw last ?: IllegalStateException("no client ran")
    }
}

private const val FIELD_SEP = "\u001F"
private const val RECORD_SEP = "\u001E"

/** Stored order = chain order; separators are control chars a label/url/model never needs (sanitized on encode). */
internal fun encodeProfiles(profiles: List<ModelProfile>): String =
    profiles.joinToString(RECORD_SEP) { p ->
        listOf(p.id, p.label, p.baseUrl, p.model).joinToString(FIELD_SEP) {
            it.replace(FIELD_SEP, " ").replace(RECORD_SEP, " ").replace("\n", " ").replace("\r", " ")
        }
    }

internal fun decodeProfiles(raw: String?): List<ModelProfile>? {
    if (raw.isNullOrEmpty()) return null
    return raw.split(RECORD_SEP).mapNotNull { rec ->
        val f = rec.split(FIELD_SEP)
        if (f.size != 4 || f[0].isBlank()) null else ModelProfile(f[0], f[1], f[2], f[3])
    }.ifEmpty { null }
}
