package com.phoneuse.agent

import com.phoneuse.i18n.tr
import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import com.phoneuse.security.SecretKind
import com.phoneuse.security.SecretPolicy
import com.phoneuse.security.SecretVaultStore
import kotlinx.serialization.json.JsonObject

/**
 * What a run may do with the secret vault (DESIGN-TASK-MEMORY.md §3.4): save a value the user explicitly asked to
 * keep, or fill a vault value into a field (use_secret is ToolExecutor's screen tool). The model knows labels and
 * kinds only; a value is never echoed back, put in memory or written to the task summary.
 */
class VaultAccess(
    val store: SecretVaultStore,
    /** The run's routed gate: an approval card lands in the overlay or the chat and as a "needs your OK" notification. */
    val gate: UserGate,
    val taskId: Long? = null,
) {
    /** Entries already approved this task (ASK_ONCE_PER_TASK). */
    val askedThisTask: MutableSet<Long> = mutableSetOf()
}

internal class VaultModule(private val access: VaultAccess?) : ToolModule {
    override val specs: List<ToolSpec> = SPECS

    override val offered: Set<String> = if (access == null) emptySet() else setOf("save_secret")

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        val a = access ?: return fail("$name is not available")
        if (name != "save_secret") return fail("unknown tool $name")
        return try {
            val label = args.str("label")?.trim()?.takeIf { it.isNotEmpty() } ?: throw IllegalArgumentException("label required")
            val kind = SecretKind.fromWire(args.str("kind")) ?: throw IllegalArgumentException("kind must be one of address, card, account, id, other")
            val value = args.str("value")?.takeIf { it.isNotEmpty() } ?: throw IllegalArgumentException("value required")
            val policy = args.str("policy")?.let { SecretPolicy.fromWire(it) ?: throw IllegalArgumentException("policy must be ask_every_time, ask_once_per_task or allow") }
                ?: SecretPolicy.ASK_EVERY_TIME
            if (!a.gate.confirm(RiskCategory.SECURITY, tr("Save in the secret vault: $label (${kind.label})", "민감정보 금고에 저장: $label (${kind.label})"))) {
                return ToolResult("CANCELLED by user", null, null, null, fact = ActionFact.Declined)
            }
            a.store.put(label, kind, value, policy)
            ToolResult(
                "OK: '$label'을(를) 암호화 금고에 저장했어요. 값은 다시 보여주지 않아요. 필요할 때 use_secret으로 라벨만 불러 쓰세요.",
                null, null, null, fact = ActionFact.Returned,
            )
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        }
    }

    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null, fact = ActionFact.Failed)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "save_secret",
                "Save a sensitive value (address, card, account, ID) in the app's encrypted vault. Use only when the " +
                    "user explicitly asks you to keep it. The value stays in the vault; you will only see its label later. " +
                    "The user confirms the card first, and the value is never repeated back or saved in memory.",
                schema(
                    required = listOf("label", "kind", "value"),
                    props = mapOf(
                        "label" to prop("string", "A short name the user will recognize, e.g. \"집 주소\" or \"신한카드\"."),
                        "kind" to enumProp("What kind of value it is.", listOf("address", "card", "account", "id", "other")),
                        "value" to prop("string", "The value to keep encrypted."),
                        "policy" to enumProp("When to ask before using it (default ask_every_time).", listOf("ask_every_time", "ask_once_per_task", "allow")),
                    ),
                ),
            ),
        )
    }
}
