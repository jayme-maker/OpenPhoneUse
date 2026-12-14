package com.phoneuse.agent

import com.phoneuse.model.InputItem
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.UiNode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Snapshot-refs on two fake screens: a ref acts on the live element it was captured from, and refuses
 * (STALE_REF, AMBIGUOUS_TARGET, INVALID_ARGS) before it touches the screen when it cannot. The envelope is what
 * the model reads first; [ToolResult.output] stays the prose the app logs.
 */
class RefResolutionTest {
    private fun button(text: String, y: Int) = UiNode(
        windowId = 0, path = listOf(y), className = "android.widget.Button", text = text,
        contentDescription = null, hint = null, viewId = null,
        bounds = Bounds(100, y, 300, y + 60), clickable = true,
    )

    private fun snap(vararg labels: String, truncated: Boolean = false) = ScreenSnapshot(
        "com.app", 1080, 2400, labels.mapIndexed { i, l -> button(l, 100 + i * 100) }, truncated = truncated,
    )

    private val before = snap("확인", "취소", "저장")
    private val after = snap("확인", "취소", "저장")

    private fun call(name: String, args: String) = InputItem.FunctionCall("c1", name, args)

    private fun envelope(r: ToolResult) = Json.parseToJsonElement(r.envelope ?: error("no envelope")).jsonObject

    private fun code(r: ToolResult) = envelope(r)["error"]!!.jsonObject["code"]?.jsonPrimitive?.content

    @Test fun screenLinesCarryRefsAndAnEnvelope() = runTest {
        val r = ToolExecutor(FakeDeviceController(listOf(before)), FakeUserGate())
            .execute(call("get_screen", "{}"), null)
        val first = envelope(r)
        assertEquals("true", first["ok"]?.jsonPrimitive?.content)
        assertEquals("get_screen", first["command"]?.jsonPrimitive?.content)
        val data = first["data"]!!.jsonObject
        assertEquals("s1", data["snapshot"]?.jsonPrimitive?.content)
        assertEquals("3", data["nodes_observed"]?.jsonPrimitive?.content)
        assertEquals("true", data["complete"]?.jsonPrimitive?.content)
        assertTrue(r.output, r.output.contains("@s1:e1"))
        assertTrue(r.output, r.output.contains("@s1:e3"))
        // The envelope leads the model's copy only; what the app logs stays prose.
        assertFalse(r.output.startsWith("{"))
    }

    @Test fun aTruncatedReadSaysSoInsteadOfHidingIt() = runTest {
        val r = ToolExecutor(FakeDeviceController(listOf(snap("확인", truncated = true))), FakeUserGate())
            .execute(call("get_screen", "{}"), null)
        val data = envelope(r)["data"]!!.jsonObject
        assertEquals("false", data["complete"]?.jsonPrimitive?.content)
        assertEquals("true", data["truncated"]?.jsonPrimitive?.content)
    }

    @Test fun aRefActsOnTheElementItWasCapturedFrom() = runTest {
        val dev = FakeDeviceController(listOf(before, after))
        val ex = ToolExecutor(dev, FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("tap", """{"ref":"@s1:e2"}"""), null)
        assertEquals("true", envelope(r)["ok"]?.jsonPrimitive?.content)
        assertEquals("tap", envelope(r)["command"]?.jsonPrimitive?.content)
        val disposition = envelope(r)["data"]!!.jsonObject["disposition"]!!.jsonObject
        assertEquals("delivered_unverified", disposition["delivery"]?.jsonPrimitive?.content)
        assertEquals("unsafe", disposition["retry"]?.jsonPrimitive?.content)
        assertTrue(dev.calls.toString(), dev.calls.any { it == "tap(200,230)" }) // 취소, where it was captured
    }

    @Test fun aRefFollowsItsElementWhenTheIndicesShift() = runTest {
        val dev = FakeDeviceController(listOf(before, snap("취소", "확인", "저장")))
        val ex = ToolExecutor(dev, FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        ex.execute(call("tap", """{"ref":"@s1:e1"}"""), null)
        assertTrue(dev.calls.toString(), dev.calls.any { it == "tap(200,230)" }) // 확인 moved to the second line
    }

    @Test fun aGoneRefRefusesBeforeTouchingTheScreen() = runTest {
        val dev = FakeDeviceController(listOf(before, snap("검색", "공유")))
        val ex = ToolExecutor(dev, FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("tap", """{"ref":"@s1:e1"}"""), null)
        assertEquals("STALE_REF", code(r))
        val error = envelope(r)["error"]!!.jsonObject
        val disposition = error["disposition"]!!.jsonObject
        assertEquals("not_delivered", disposition["delivery"]?.jsonPrimitive?.content)
        assertEquals("safe", disposition["retry"]?.jsonPrimitive?.content)
        assertEquals(ActionFact.Failed, r.fact)
        assertFalse(dev.calls.any { it.startsWith("tap(") || it.startsWith("click(") })
    }

    @Test fun aRefMatchingTwiceIsAmbiguousAndRefused() = runTest {
        val dev = FakeDeviceController(listOf(before, snap("확인", "취소", "확인")))
        val ex = ToolExecutor(dev, FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("tap", """{"ref":"@s1:e1"}"""), null)
        assertEquals("AMBIGUOUS_TARGET", code(r))
        val message = envelope(r)["error"]!!.jsonObject["message"]!!.jsonPrimitive.content
        assertTrue(message, message.contains("2 elements"))
        assertFalse(dev.calls.any { it.startsWith("tap(") || it.startsWith("click(") })
    }

    @Test fun aBareNumberIsNotARef() = runTest {
        val dev = FakeDeviceController(listOf(before, after))
        val ex = ToolExecutor(dev, FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("tap", """{"ref":"e2"}"""), null)
        assertEquals("INVALID_ARGS", code(r))
        assertFalse(dev.calls.any { it.startsWith("tap(") })
    }

    private fun checkbox(y: Int, path: Int = y) = UiNode(
        windowId = 0, path = listOf(path), className = "android.widget.CheckBox", text = null,
        contentDescription = null, hint = null, viewId = null,
        bounds = Bounds(100, y, 148, y + 48), clickable = true, checkable = true,
    )

    private fun label(text: String, y: Int) = UiNode(
        windowId = 0, path = listOf(y), className = "android.widget.TextView", text = text,
        contentDescription = null, hint = null, viewId = null,
        bounds = Bounds(160, y, 900, y + 48),
    )

    /** The MIUI dialog pattern: the checkbox's label is the TextView beside it, so the checkbox reads blank. */
    private fun dialog(checkboxAt: Int, vararg labels: String) = ScreenSnapshot(
        "com.miui.securitycontainer", 1080, 2400,
        listOf(checkbox(checkboxAt)) + labels.mapIndexed { i, l -> label(l, 420 + i * 80) },
    )

    @Test fun aBlankLabelCheckBoxResolvesByItsPlace() = runTest {
        val screen = dialog(300, "동의합니다")
        val dev = FakeDeviceController(listOf(screen, screen))
        val ex = ToolExecutor(dev, FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("tap", """{"ref":"@s1:e1"}"""), null)
        assertEquals("true", envelope(r)["ok"]?.jsonPrimitive?.content)
        assertTrue(dev.calls.toString(), dev.calls.any { it == "tap(124,324)" }) // the checkbox, where it stood
    }

    @Test fun aCheckBoxThatMovedIsStaleByItsPlace() = runTest {
        val dev = FakeDeviceController(listOf(dialog(300, "동의합니다"), dialog(500, "동의합니다")))
        val ex = ToolExecutor(dev, FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("tap", """{"ref":"@s1:e1"}"""), null)
        assertEquals("STALE_REF", code(r))
        assertFalse(dev.calls.any { it.startsWith("tap(") || it.startsWith("click(") })
    }

    @Test fun twoBlankCheckboxesUnderOneSpotAreAmbiguous() = runTest {
        val screen = ScreenSnapshot("com.app", 1080, 2400, listOf(checkbox(300), checkbox(300, path = 9)))
        val dev = FakeDeviceController(listOf(screen, screen))
        val ex = ToolExecutor(dev, FakeUserGate())
        ex.execute(call("get_screen", "{}"), null)
        val r = ex.execute(call("tap", """{"ref":"@s1:e1"}"""), null)
        assertEquals("AMBIGUOUS_TARGET", code(r))
        assertFalse(dev.calls.any { it.startsWith("tap(") || it.startsWith("click(") })
    }
}