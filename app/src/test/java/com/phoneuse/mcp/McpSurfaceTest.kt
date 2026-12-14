package com.phoneuse.mcp

import com.phoneuse.agent.FakeDeviceController
import com.phoneuse.agent.FakeUserGate
import com.phoneuse.agent.ToolExecutor
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.UiNode
import com.phoneuse.service.servedDevice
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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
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
 * the served specs are the app's specs untouched, a stale ref refuses through the surface exactly as it
 * does in the model's run — envelope first, not_delivered/safe, nothing touched — and the shot a read takes
 * rides out as an image block after the text, under a cap of its own.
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
        (this["content"] as JsonArray).mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }.joinToString("\n")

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
        assertEquals(2, (tapped["content"] as JsonArray).size) // the refusal comes with the screen it judged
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

    /** 이미지 블록: the shot the run took rides out after the text as an image block; the text block is the same text. */
    @Test fun theShotRidesOutAsAnImageBlockAfterTheText() = runTest {
        val shots = mutableListOf<String>()
        val served = McpSurface(ToolExecutor(FakeDeviceController(listOf(before)), FakeUserGate()), measure = { shots += it })
            .handle(call("get_screen", "{}"))!!["result"]!!.jsonObject
        val content = served["content"] as JsonArray
        assertEquals(2, content.size)
        val text = content[0].jsonObject
        assertEquals("text", text["type"]!!.jsonPrimitive.content)
        val prose = text["text"]!!.jsonPrimitive.content
        assertTrue(prose.startsWith("{\"ok\":true"))
        val image = content[1].jsonObject
        assertEquals("image", image["type"]!!.jsonPrimitive.content)
        assertEquals("image/jpeg", image["mimeType"]!!.jsonPrimitive.content)
        assertEquals("AQID", image["data"]!!.jsonPrimitive.content) // the fake's byteArrayOf(1,2,3) in base64
        // 텍스트 경로: a text-only run (the 글자만 setting) serves the same text plus the one line that
        // reminds the model of the ask — and nothing after it.
        val bare = McpSurface(
            ToolExecutor(FakeDeviceController(listOf(before)), FakeUserGate(), screenshots = false),
            measure = { shots += it },
        ).handle(call("get_screen", "{}"))!!["result"]!!.jsonObject
        assertEquals(1, (bare["content"] as JsonArray).size)
        assertTrue(bare.text(), bare.text().startsWith(prose))
        assertTrue(bare.text(), bare.text().endsWith("screenshot:true)"))
        // 측정 로그: the served call is measured — the text's size and lines, the image's state.
        assertEquals("MCP_MEASURE: get_screen text=${prose.length}chars lines=${prose.lines().size} image=4chars", shots[0])
        assertTrue(shots[1], shots[1].endsWith(" image=none"))
    }

    /** 별개 절단: the cap is the image's own rule — over it the block is left out whole (never cut), the text stays. */
    @Test fun anImageOverTheCapIsLeftOutWholeNotCut() = runTest {
        val shots = mutableListOf<String>()
        val dev = FakeDeviceController(listOf(before)).apply { screenshotResult = ByteArray(750_001) }
        val served = McpSurface(ToolExecutor(dev, FakeUserGate()), measure = { shots += it })
            .handle(call("get_screen", "{}"))!!["result"]!!.jsonObject
        val content = served["content"] as JsonArray
        assertEquals(1, content.size) // the text only — the image is out whole, not cut
        assertTrue(content[0].jsonObject["text"]!!.jsonPrimitive.content.startsWith("{\"ok\":true"))
        assertTrue(shots.single(), shots.single().contains("image=1000004chars omitted"))
    }

    /** 서빙 트리: the served screen is the app's own tree — the served read keeps the windows the model's read skips. */
    @Test fun theServedScreenIsTheAppsOwnTree() = runTest {
        val live = FakeDeviceController(listOf(snap("홈", "설정"))) // the model's view: own windows skipped
        val served = servedDevice(live) { snap("확인", "취소", "저장") } // the served read: own included
        val result = McpSurface(ToolExecutor(served, FakeUserGate())).handle(call("get_screen", "{}"))!!["result"]!!.jsonObject
        val text = result.text()
        assertTrue(text, text.contains("확인") && text.contains("취소") && text.contains("저장"))
        assertFalse(text, text.contains("홈"))
        assertFalse(text, text.contains("설정"))
        // 모델 사본 불변: the live device's own snapshot() is what the model's read rides; the wrap only serves.
        assertFalse(live.calls.any { it.startsWith("snapshot()") })
        // 서피스·트레이스: the served envelope carries the app, the chain and the trace too.
        val envelope = Json.parseToJsonElement(text.lineSequence().first()).jsonObject
        val d = envelope["data"]!!.jsonObject
        assertEquals("com.app", d["app"]?.jsonPrimitive?.content)
        val chain = d["chain"]!!.jsonArray
        assertEquals("app", chain[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("3", chain[0].jsonObject["nodes"]?.jsonPrimitive?.content)
        val trace = d["trace"]!!.jsonArray
        assertEquals(1, trace.size)
        assertEquals("3", trace[0].jsonObject["change"]!!.jsonObject["added"]?.jsonPrimitive?.content)
    }
}