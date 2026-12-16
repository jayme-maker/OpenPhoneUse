package com.phoneuse.app

import com.phoneuse.auth.ApiKeyAuth
import com.phoneuse.auth.SettingsPlanStore
import com.phoneuse.model.ChatCompletionsClient
import com.phoneuse.model.ClaudeClient
import com.phoneuse.model.ModelAuth
import com.phoneuse.model.ModelClient
import com.phoneuse.model.ModelOptions
import com.phoneuse.model.OpenAiResponsesClient
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient

/** Where a run's model calls go, as the settings say (see [AgentRunner.resolveBackend]); [client] builds one. */
sealed interface ModelBackend {
    val mode: AuthMode

    /** A client for [options]. */
    fun client(options: ModelOptions, http: OkHttpClient): ModelClient

    /** The quick model for side calls (helper, suggestions, briefs); null = this provider has none, use the chosen one. */
    val lightModel: String?

    class OpenAi(
        override val mode: AuthMode,
        val auth: ModelAuth,
        override val lightModel: String? = ModelProviders.lightModel(mode),
    ) : ModelBackend {
        override fun client(options: ModelOptions, http: OkHttpClient): ModelClient =
            OpenAiResponsesClient(auth, options, http)
    }

    class Claude(private val apiKey: String, override val lightModel: String? = ModelProviders.lightModel(AuthMode.CLAUDE)) : ModelBackend {
        override val mode get() = AuthMode.CLAUDE

        // Fast mode is OpenAI's priority tier.
        override fun client(options: ModelOptions, http: OkHttpClient): ModelClient =
            ClaudeClient(ClaudeClient.sdkClient(apiKey), options.copy(fast = false))
    }

    class Chat(override val mode: AuthMode, private val endpoint: ChatCompletionsClient.Endpoint, private val apiKey: String) : ModelBackend {
        override val lightModel: String? get() = null

        override fun client(options: ModelOptions, http: OkHttpClient): ModelClient =
            ChatCompletionsClient(endpoint, apiKey, options.copy(fast = false, webSearch = false), http)
    }
}

/**
 * [primary] (the legacy chosen backend, i.e. profile 0) first, then each fallback profile's compatible backend with
 * its own model; a call priced for the LIGHT slot's model routes to the light chain instead. Every fallback switch
 * is logged. ChatGPT-plan mode never gets wrapped (see [chosenBackend]).
 */
class ChainedBackend(
    private val primary: ModelBackend,
    private val fallbacks: List<Pair<ModelBackend, String>>,
    private val lightChain: List<Pair<ModelBackend, String>> = emptyList(),
    private val lightSlotModel: String? = null,
    private val onFallback: (nextIndex: Int, model: String) -> Unit = { _, _ -> },
) : ModelBackend {
    override val mode: AuthMode get() = primary.mode
    override val lightModel: String? get() = lightSlotModel ?: primary.lightModel
    // shortcut: each fallback model is announced once per run; a second switch to it stays in the log only.
    private val announced = mutableSetOf<String>()

    override fun client(options: ModelOptions, http: OkHttpClient): ModelClient {
        val chain = if (lightSlotModel != null && options.model == lightSlotModel && lightChain.isNotEmpty()) {
            lightChain
        } else {
            listOf(primary to options.model) + fallbacks
        }
        val clients = chain.map { (backend, model) -> backend.client(options.copy(model = model), http) }
        if (clients.size == 1) return clients.single()
        return FallbackModelClient(clients) { next, e ->
            android.util.Log.w(TAG, "model fallback to profile #$next failed-over: ${e.message}")
            val model = chain[next].second
            synchronized(announced) {
                if (announced.add(model)) onFallback(next, model)
            }
        }
    }

    private companion object { const val TAG = "ModelChain" }
}

/**
 * The provider and sign-in these settings choose, or null when it has nothing configured (signed out, no key).
 * [planAuth] is the caller's one plan sign-in.
 */
internal suspend fun SettingsStore.chosenBackend(
    planAuth: ModelAuth,
    onFallback: (nextIndex: Int, model: String) -> Unit = { _, _ -> },
): ModelBackend? {
    val mode = authMode.first()
    val primary: ModelBackend = when (mode) {
        AuthMode.CHATGPT -> if (SettingsPlanStore(this).load() != null) ModelBackend.OpenAi(mode, planAuth, lightModel.first()) else return null
        AuthMode.API_KEY -> apiKey.first().takeIf { it.isNotBlank() }?.let { ModelBackend.OpenAi(mode, ApiKeyAuth(it), lightModel.first()) } ?: return null
        AuthMode.CLAUDE -> providerKey(mode).first().takeIf { it.isNotBlank() }?.let { ModelBackend.Claude(it, lightModel.first()) } ?: return null
        AuthMode.GROK, AuthMode.GEMINI -> providerKey(mode).first().takeIf { it.isNotBlank() }?.let { key ->
            ModelBackend.Chat(mode, ModelProviders.endpoint(mode)!!, key)
        } ?: return null
        // A local server may take no key; a server and a model are what it needs.
        AuthMode.COMPATIBLE -> compatibleBaseUrl.first().takeIf { it.isNotBlank() && model.first().isNotBlank() }?.let { base ->
            ModelBackend.Chat(mode, ModelProviders.compatibleEndpoint(base), providerKey(mode).first())
        } ?: return null
    }
    // Profile chains are address+key compatible backends only; the ChatGPT plan mode stays single-backend.
    if (mode == AuthMode.CHATGPT) return primary
    val profiles = modelProfiles.first()
    val mainId = profiles.firstOrNull()?.id
    suspend fun profileBackend(p: ModelProfile): Pair<ModelBackend, String>? =
        if (p.baseUrl.isBlank() || p.model.isBlank()) null
        else ModelBackend.Chat(AuthMode.COMPATIBLE, ModelProviders.compatibleEndpoint(p.baseUrl), profileKey(p.id) ?: "") to p.model

    val mainChain = resolveChain(profiles, slotProfileId(ModelSlot.MAIN))
    // Profile 0 is served by [primary] (the legacy settings); the rest of the chain follows as fallbacks.
    val fallbacks = mainChain.filter { it.id != mainId }.mapNotNull { profileBackend(it) }

    val lightId = slotProfileId(ModelSlot.LIGHT)
    val lightProfile = profiles.firstOrNull { it.id == lightId }
    val lightChain = if (lightProfile == null || lightProfile.id == mainId) {
        emptyList()
    } else {
        val head = profileBackend(lightProfile)
        val rest = resolveChain(profiles, lightId).filter { it.id != mainId && it.id != lightId }.mapNotNull { profileBackend(it) }
        listOfNotNull(head) + rest
    }
    if (fallbacks.isEmpty() && lightChain.isEmpty()) return primary
    // shortcut: a MAIN slot pointing off profile 0 puts that backend first among fallbacks behind primary; B40b owns slot UI semantics.
    return ChainedBackend(primary, fallbacks, lightChain, lightChain.firstOrNull()?.second, onFallback)
}
