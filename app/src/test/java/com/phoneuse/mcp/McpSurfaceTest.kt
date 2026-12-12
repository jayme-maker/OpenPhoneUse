package com.phoneuse.mcp

import com.phoneuse.agent.FakeDeviceController
import com.phoneuse.agent.FakeUserGate
import com.phoneuse.agent.ToolExecutor
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.UiNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phone as an MCP server: a real [McpClient] over real HTTP sees the app's own tools and reads them back,
 * the served specs are the app's specs untouched, and a stale ref refuses through the surface exactly as it
 * does in the model's run — envelope first, not_delivered/safe, nothing touched.
 */
class McpSurfaceTest {
    private fun button(text: String, y: Int) = UiNode(
        windowId = 0, path = listOf(y), className = "android.widget.Button", text = text,
        contentDescription = null, hint = null, viewId = null,
        bounds = Bounds(100, y, 300, y + 60), clickable = true,
    )

    private fun snap(vararg labels: String) = ScreenSnapshot(
        "com.app", 1080, 2400, labels.mapIndexed { i, l -> button(l, 100 + i * 100) },
    )

    private val before = snap("확인", "취소", "저장")
    private val after = snap("검색", "공유")

    private fun request(method: String, params: JsonObject? = null) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", 1)
        put("method", method)
        params?.let { put("params", it) }
    }

    private fun call(name: String, arguments: String) = request(
        "tools/call",
        buildJsonObject {
            put("name", name)
            put("arguments", Json.parseToJsonElement(arguments))
        },
    )

    private fun JsonObject.text(): String =
        (this["content"] as JsonArray).joinToString("\n") { it.jsonObject["text"]!!.jsonPrimitive.content }

    /** 표면 켜짐: an outside MCP client, over a real socket, is answered with the phone's own tools. */
    @Test fun theSurfaceTurnsOnAndServesThePhoneToolsToAClient() = runBlocking {
        val http = McpHttp(McpSurface(ToolExecutor(FakeDeviceController(listOf(before)), FakeUserGate())), 0)
        http.open()
        val scope = CoroutineScope(Dispatchers.IO + Job())
        scope.launch { http.serve() }
        try {
            val tools = McpClient(OkHttpClient(), "http://127.0.0.1:${http.localPort}/mcp").listTools()
            assertEquals(listOf("tap", "type_text", "wait", "batch", "get_screen"), tools.map { it.name })
            assertTrue(tools.all { it.description.isNotEmpty() && it.inputSchema.containsKey("properties") })
        } finally {
            scope.cancel()
            http.close()
        }
    }

    /** 도구 스펙: what is served is what the app's run uses — same names, descriptions and schemas, untouched. */
    @Test fun theServedSpecsAreTheAppsOwn() = runTest {
        val executor = ToolExecutor(FakeDeviceController(listOf(before)), FakeUserGate())
        val result = McpSurface(executor).handle(request("tools/list"))!!["result"]!!.jsonObject
        val tools = result["tools"] as JsonArray
        val served = tools.map { it.jsonObject }
        val own = executor.specs.filter { it.name in McpSurface.TOOLS }
        assertEquals(own.map { it.name }, served.map { it["name"]!!.jsonPrimitive.content })
        assertEquals(own.map { it.description }, served.map { it["description"]!!.jsonPrimitive.content })
        assertEquals(own.map { it.parameters }, served.map { it["inputSchema"]!!.jsonObject })
        // tap still takes the qualified ref: nothing about the served surface is a breaking change.
        val tap = served.single { it["name"]!!.jsonPrimitive.content == "tap" }
        assertTrue(tap["inputSchema"]!!.jsonObject["properties"]!!.jsonObject.containsKey("ref"))
    }

    /** 레프 거부: a gone ref refuses through the surface too — the envelope leads, safe to retry, screen untouched. */
    @Test fun aStaleRefRefusesThroughTheSurface() = runTest {
        val dev = FakeDeviceController(listOf(before, after))
        val surface = McpSurface(ToolExecutor(dev, FakeUserGate()))
        val seen = surface.handle(call("get_screen", "{}"))!!["result"]!!.jsonObject
        assertTrue(seen.text().startsWith("{\"ok\":true"))
        assertTrue(seen.text(), seen.text().contains("@s1:e1"))
        val tapped = surface.handle(call("tap", """{"ref":"@s1:e1"}"""))!!["result"]!!.jsonObject
        assertEquals(true, tapped["isError"]!!.jsonPrimitive.boolean)
        val text = tapped.text()
        assertTrue(text, text.startsWith("{\"ok\":false"))
        val envelope = Json.parseToJsonElement(text.lineSequence().first()).jsonObject
        assertEquals("tap", envelope["command"]!!.jsonPrimitive.content)
        val error = envelope["error"]!!.jsonObject
        assertEquals("STALE_REF", error["code"]!!.jsonPrimitive.content)
        val disposition = error["disposition"]!!.jsonObject
        assertEquals("not_delivered", disposition["delivery"]!!.jsonPrimitive.content)
        assertEquals("safe", disposition["retry"]!!.jsonPrimitive.content)
        assertFalse(dev.calls.any { it.startsWith("tap(") || it.startsWith("click(") })
    }
}