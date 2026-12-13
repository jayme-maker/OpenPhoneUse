package com.phoneuse.mcp

import com.phoneuse.BuildConfig
import com.phoneuse.agent.ToolExecutor
import com.phoneuse.agent.ToolResult
import com.phoneuse.i18n.tr
import com.phoneuse.model.InputItem
import com.phoneuse.model.ToolSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The phone as an MCP server surface (D3): the tools the app already runs — snapshot, click, type, batch, wait —
 * served to an outside agent over the protocol [McpClient] speaks. Nothing is copied: [specs] are the app's own
 * specs and [handle] runs a call through the same [ToolExecutor] the agent loop uses, so the envelope, the refs
 * discipline and every gate (confirm, send, taint) apply unchanged. [McpHttp] is the wire under it; the service
 * turns the surface on over adb (DEBUG_MCP) with the overlay's gate, so an outside agent's send still shows the
 * user a card. Every call answers with the same text it did, and — when the run took a shot — the shot itself as
 * an image block after it, under a cap of its own ([MAX_IMAGE_CHARS]); each served call is measured ([measure]).
 */
class McpSurface(
    private val executor: ToolExecutor,
    /** One measured line per served call (tool, served text size and lines, image state); the service logs it to logcat. */
    private val measure: (String) -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** The served tools in the executor's own order, with their own specs untouched (ToolSpecsPinTest pins them). */
    val specs: List<ToolSpec> get() = executor.specs.filter { it.name in TOOLS }

    /** The reply to [message], or null for a notification (consumed, nothing to send back). */
    suspend fun handle(message: JsonObject): JsonObject? {
        val method = (message["method"] as? JsonPrimitive)?.contentOrNull
        val id = message["id"]?.takeIf { it !is JsonNull }
        if (method == null) return fail(id, -32600, tr("The request has no method", "요청에 메서드가 없어요"))
        if (id == null) return null // a notification (notifications/initialized, ...): consumed
        return when (method) {
            "initialize" -> reply(
                id,
                buildJsonObject {
                    put("protocolVersion", McpClient.PROTOCOL_VERSION)
                    putJsonObject("capabilities") { putJsonObject("tools") {} }
                    putJsonObject("serverInfo") { put("name", "OpenPhoneUse"); put("version", BuildConfig.VERSION_NAME) }
                },
            )
            "tools/list" -> reply(id, buildJsonObject { putJsonArray("tools") { specs.forEach { add(item(it)) } } })
            "tools/call" -> call(message["params"] as? JsonObject ?: JsonObject(emptyMap()), id)
            else -> fail(id, -32601, tr("Unknown method: $method", "알 수 없는 메서드: $method"))
        }
    }

    private suspend fun call(params: JsonObject, id: JsonElement): JsonObject {
        val name = (params["name"] as? JsonPrimitive)?.contentOrNull
        if (name == null || name !in TOOLS) {
            return fail(id, -32602, tr("Unknown tool: ${name.orEmpty()}", "알 수 없는 도구: ${name.orEmpty()}"))
        }
        val arguments = when (val given = params["arguments"]) {
            null -> JsonObject(emptyMap())
            is JsonObject -> given
            else -> return fail(id, -32602, tr("The arguments are not an object", "인자가 객체가 아니에요"))
        }
        val callId = (id as? JsonPrimitive)?.contentOrNull ?: "mcp"
        val result = executor.execute(InputItem.FunctionCall(callId, name, arguments.toString()), null)
        val served = McpClient.truncate(text(result))
        val shot = result.screenshot?.let { java.util.Base64.getEncoder().encodeToString(it) }
        // The image cap is its own rule, apart from the text's cut at [McpClient.MAX_RESULT_CHARS]: an image over
        // the cap is left out whole, never cut (a cut base64 jpeg is not an image).
        val image = shot?.takeIf { it.length <= MAX_IMAGE_CHARS }
        measure(
            "MCP_MEASURE: $name text=${served.length}chars lines=${served.lines().size}" +
                when {
                    shot == null -> " image=none"
                    image != null -> " image=${shot.length}chars"
                    else -> " image=${shot.length}chars omitted"
                },
        )
        return reply(
            id,
            buildJsonObject {
                put("isError", failed(result))
                // The envelope leads, as in the model's own copy: what ran, whether it was delivered, retry or not.
                putJsonArray("content") {
                    add(buildJsonObject { put("type", "text"); put("text", served) })
                    // The shot the run took, after the text — the same jpeg the model's own copy attaches.
                    image?.let { add(buildJsonObject { put("type", "image"); put("data", it); put("mimeType", "image/jpeg") }) }
                }
            },
        )
    }

    /** The served text: the envelope over the prose ([ToolResult.output]), cut like any reply a client reads. */
    private fun text(result: ToolResult) = result.envelope?.let { "$it\n${result.output}" } ?: result.output

    /** isError: the envelope says ok=false (a refusal), or the prose is an ERROR line with no envelope. */
    private fun failed(result: ToolResult): Boolean {
        val envelope = result.envelope ?: return result.output.startsWith("ERROR")
        val ok = (json.parseToJsonElement(envelope) as? JsonObject)?.get("ok")
        return (ok as? JsonPrimitive)?.booleanOrNull == false
    }

    private fun item(spec: ToolSpec) = buildJsonObject {
        put("name", spec.name)
        put("description", spec.description)
        put("inputSchema", spec.parameters)
    }

    private fun reply(id: JsonElement, result: JsonObject) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", result)
    }

    private fun fail(id: JsonElement?, code: Int, message: String) = buildJsonObject {
        put("jsonrpc", "2.0")
        id?.let { put("id", it) }
        putJsonObject("error") {
            put("code", code)
            put("message", message)
        }
    }

    companion object {
        /** The app's tools the surface offers — snapshot, click, type, batch, wait — and nothing else yet. */
        val TOOLS = setOf("get_screen", "tap", "type_text", "batch", "wait")

        /** The image block's own cap in base64 characters (about a 750 KB jpeg), apart from the text's 20,000-char cut. */
        const val MAX_IMAGE_CHARS = 1_000_000
    }
}