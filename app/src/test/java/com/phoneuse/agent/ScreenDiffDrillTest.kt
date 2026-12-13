package com.phoneuse.agent

import com.phoneuse.model.InputItem
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.UiNode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D5 on two fake screens: `since` lists the lines that changed since a snapshot (added +, gone −, moved ~,
 * each with its ref), and `root` drills to one element's subtree with the lines as they are. The envelope
 * stays additive and the screen stays readable; a gone snapshot or a bad root refuses before anything else.
 */
class ScreenDiffDrillTest {
    private fun button(text: String, y: Int, path: List<Int> = listOf(y)) = UiNode(
        windowId = 0, path = path, className = "android.widget.Button", text = text,
        contentDescription = null, hint = null, viewId = null,
        bounds = Bounds(100, y, 300, y + 60), clickable = true,
    )

    private fun snap(vararg labels: String) = ScreenSnapshot(
        "com.app", 1080, 2400, labels.mapIndexed { i, l -> button(l, 100 + i * 100) },
    )

    private val before = snap("확인", "취소", "저장")
    private val swapped = snap("취소", "확인", "저장")
    private val grown = snap("확인", "취소", "저장", "공유")

    /** Two branches of one window: root0 (path [0]) holds 확인/취소, root1 (path [1]) holds 저장. */
    private val nested = ScreenSnapshot(
        "com.app", 1080, 2400,
        listOf(
            UiNode(0, listOf(0), "android.widget.LinearLayout", "목록", null, null, null, Bounds(0, 0, 1080, 400),
                clickable = true, children = listOf(button("확인", 100, listOf(0, 0)), button("취소", 200, listOf(0, 1)))),
            UiNode(0, listOf(1), "android.widget.LinearLayout", "하단", null, null, null, Bounds(0, 400, 1080, 800),
                clickable = true, children = listOf(button("저장", 500, listOf(1, 0)))),
        ),
    )

    /** One app window (확인) and one system window (the clock) — the chain has one link of each kind. */
    private val chainy = ScreenSnapshot(
        "com.app", 1080, 2400,
        listOf(
            button("확인", 100, listOf(0)),
            UiNode(1, listOf(0), "android.widget.TextView", "0:12", null, null, null, Bounds(0, 0, 100, 60)),
        ),
        systemWindowIds = setOf(1),
    )

    private fun call(name: String, args: String) = InputItem.FunctionCall("c1", name, args)

    private fun envelope(r: ToolResult) = Json.parseToJsonElement(r.envelope ?: error("no envelope")).jsonObject

    private fun data(r: ToolResult) = envelope(r)["data"]!!.jsonObject

    @Test fun sinceListsTheLinesThatChanged() = runTest {
        val ex = ToolExecutor(FakeDeviceController(listOf(before, swapped)), FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("get_screen", """{"since":"s1"}"""), null)
        assertEquals("true", envelope(r)["ok"]?.jsonPrimitive?.content)
        val d = data(r)
        assertEquals("s1", d["since"]?.jsonPrimitive?.content)
        assertEquals("2", d["moved"]?.jsonPrimitive?.content)
        assertEquals("0", d["added"]?.jsonPrimitive?.content)
        assertEquals("0", d["gone"]?.jsonPrimitive?.content)
        assertTrue(r.output, r.output.contains("# Diff since @s1"))
        assertTrue(r.output, r.output.contains("~ [1]"))
        assertTrue(r.output, r.output.contains("was @s1:e2"))
    }

    @Test fun sinceSeesAddedAndGoneLines() = runTest {
        val ex = ToolExecutor(FakeDeviceController(listOf(before, grown)), FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("get_screen", """{"since":"s1"}"""), null)
        val d = data(r)
        assertEquals("1", d["added"]?.jsonPrimitive?.content)
        assertEquals("0", d["gone"]?.jsonPrimitive?.content)
        assertTrue(r.output, r.output.contains("+ [4]"))
        assertTrue(r.output, r.output.contains("@s2:e4"))
    }

    @Test fun aGoneSnapshotRefusesTheDiff() = runTest {
        val dev = FakeDeviceController(listOf(before, swapped))
        val ex = ToolExecutor(dev, FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("get_screen", """{"since":"s9"}"""), null)
        val error = envelope(r)["error"]!!.jsonObject
        assertEquals("STALE_REF", error["code"]?.jsonPrimitive?.content)
        val disposition = error["disposition"]!!.jsonObject
        assertEquals("not_delivered", disposition["delivery"]?.jsonPrimitive?.content)
        assertEquals("safe", disposition["retry"]?.jsonPrimitive?.content)
        assertTrue(r.output, r.output.contains("# Screen"))
    }

    @Test fun rootDrillsToTheSubtreeWithTheLinesAsTheyAre() = runTest {
        val ex = ToolExecutor(FakeDeviceController(listOf(nested)), FakeUserGate())
        val all = ex.execute(call("get_screen", "{}"), null)
        assertTrue(all.output, all.output.contains("[4]")) // 저장, under root1
        val r = ex.execute(call("get_screen", """{"root":"@s1:e1"}"""), null)
        assertEquals("true", envelope(r)["ok"]?.jsonPrimitive?.content)
        assertEquals("@s1:e1", data(r)["root"]?.jsonPrimitive?.content)
        assertEquals("3", data(r)["subtree"]?.jsonPrimitive?.content) // root0 + 확인 + 취소
        assertTrue(r.output, r.output.contains("[1]"))
        assertTrue(r.output, r.output.contains("[3]"))
        assertFalse(r.output, r.output.contains("[4]")) // 저장, under the other root
        assertTrue(r.output, r.output.contains("app: com.app")) // the header stays
    }

    @Test fun rootByNodeNumberDrillsTheSame() = runTest {
        val ex = ToolExecutor(FakeDeviceController(listOf(nested)), FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("get_screen", """{"root":"4"}"""), null)
        assertEquals("2", data(r)["subtree"]?.jsonPrimitive?.content) // root1 + 저장
        assertTrue(r.output, r.output.contains("[5]"))
        assertFalse(r.output, r.output.contains("[1]"))
    }

    @Test fun aBadRootRefuses() = runTest {
        val ex = ToolExecutor(FakeDeviceController(listOf(nested)), FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("get_screen", """{"root":"e2"}"""), null)
        assertEquals("INVALID_ARGS", envelope(r)["error"]!!.jsonObject["code"]?.jsonPrimitive?.content)
    }

    /** 체인·트레이스: the envelope carries the foreground app, the window chain, and the session's snapshot trace. */
    @Test fun theEnvelopeCarriesTheAppChainAndTheSessionTrace() = runTest {
        val ex = ToolExecutor(FakeDeviceController(listOf(chainy, grown)), FakeUserGate())
        val d0 = data(ex.execute(call("get_screen", "{}"), null))
        assertEquals("com.app", d0["app"]?.jsonPrimitive?.content)
        val chain = d0["chain"]!!.jsonArray
        assertEquals(2, chain.size)
        assertEquals("app", chain[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("1", chain[0].jsonObject["nodes"]?.jsonPrimitive?.content)
        assertEquals("system", chain[1].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("1", chain[1].jsonObject["nodes"]?.jsonPrimitive?.content)
        val trace = data(ex.execute(call("get_screen", "{}"), null))["trace"]!!.jsonArray
        assertEquals(2, trace.size)
        assertEquals("s1", trace[0].jsonObject["id"]?.jsonPrimitive?.content)
        assertEquals("s2", trace[1].jsonObject["id"]?.jsonPrimitive?.content)
        assertTrue(trace[0].jsonObject.containsKey("ms"))
        assertEquals("2", trace[0].jsonObject["change"]!!.jsonObject["added"]?.jsonPrimitive?.content)
        val change = trace[1].jsonObject["change"]!!.jsonObject
        assertEquals("3", change["added"]?.jsonPrimitive?.content)
        assertEquals("1", change["gone"]?.jsonPrimitive?.content)
        assertEquals("0", change["moved"]?.jsonPrimitive?.content)
    }
}