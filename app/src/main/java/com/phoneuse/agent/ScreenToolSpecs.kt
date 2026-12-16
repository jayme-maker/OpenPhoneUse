package com.phoneuse.agent

import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.PermissionMode
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/*
 * The screen tools' specs. Their logic is ToolExecutor's own screen module (it shares the executor's screen
 * state); delegate is run by AgentLoop's helper and is offered only while that helper works.
 */

private val index = prop("integer", "Element number shown as [n] on the screen.")
private val refProp = prop(
    "string",
    "Qualified ref @s1:e3 ending a screen line: resolves on the live screen by window, class and label, or " +
        "refuses with its reason. Use it instead of index.",
)
private val coordX = prop("integer", "X pixel coordinate.")
private val coordY = prop("integer", "Y pixel coordinate.")

internal const val MAX_LINK_LABEL_LENGTH = 120

private val direction = enumProp("Scroll direction.", listOf("up", "down", "left", "right"))

private val batchActions = buildJsonObject {
    put("type", "array")
    put(
        "description",
        "Steps run in order. Allowed tools: tap, long_press, type_text, scroll, swipe, pinch, rotate, two_finger_swipe, press_key, " +
            "open_app, open_uri, wait. Use rotate or two_finger_swipe only as the first step, with coordinates and no args.target. " +
            "A step that names an element uses args.index (on the screen you saw), args.ref (@s1:e3) or " +
            "args.target, the element's visible label (button text, tab name, field hint). target works on screens " +
            "you have not seen yet: the step waits up to 3 s for the label to appear, so one batch can run through " +
            "several screens. A step that pays, sends, deletes or changes a setting carries risk and effect in its " +
            "args like the single tool. Stops where a target never appears, an index is gone or a step fails, and " +
            "returns the screen there. A step can also be said in words: tool \"say\" with args.text, one line of " +
            "natural language — it acts on nothing and comes back in the result for you to read.",
    )
    putJsonObject("items") {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("tool") { put("type", "string") }
            putJsonObject("args") { put("type", "object") }
        }
        putJsonArray("required") {
            add(JsonPrimitive("tool"))
            add(JsonPrimitive("args"))
        }
    }
}

internal object ScreenToolSpecs {
    /**
     * The write tools [PermissionMode.AUTO] lets run without a card (오너 답 ⑧, §5-d): tap, type, scroll, swipe,
     * the two-finger family, opening apps and links, and wait. send_sms and the deleting family are not among
     * them — they keep their cards whatever the mode says.
     */
    val AUTO_TOOLS: Set<String> = setOf(
        "tap", "long_press", "type_text", "scroll", "swipe", "pinch", "rotate", "two_finger_swipe",
        "open_app", "open_uri", "wait",
    )

    /**
     * The line appended to a tool's description in a non-CONSERVATIVE mode, so the model knows which tools run
     * without asking and which may still show a card (the MCP surface serves the same specs, §5-d).
     */
    fun modeNote(tool: String, mode: PermissionMode): String? = when (mode) {
        PermissionMode.CONSERVATIVE -> null
        PermissionMode.AUTO -> if (tool in AUTO_TOOLS)
            " Auto mode: runs without a card unless the screen says it sends, pays, deletes or grants access."
        else " Auto mode: this tool may still show an approval card."
        PermissionMode.FULL -> " Full mode: runs without a card while the send and money limits hold; past them a card returns."
        PermissionMode.CUSTOM -> if (tool in AUTO_TOOLS)
            " Custom mode: runs without a card unless the screen says it sends, pays, deletes or grants access you chose to confirm."
        else " Custom mode: this tool may still show an approval card."
    }

    val all: List<ToolSpec> = listOf(
        ToolSpec(
            "tap",
            "Tap an element by its ref (@s1:e3) or index, or a point by x and y. Set user_authorized only if the user explicitly asked for this send/post action.",
            schema(
                props = mapOf(
                    "index" to index, "x" to coordX, "y" to coordY, "ref" to refProp,
                    "user_authorized" to prop("boolean", "True if the user explicitly asked for this send/post action."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "long_press",
            "Long-press an element by its ref (@s1:e3) or index, or a point by x and y.",
            schema(props = mapOf("index" to index, "x" to coordX, "y" to coordY, "ref" to refProp) + RiskJudge.PROPS),
        ),
        ToolSpec(
            "type_text",
            "Type text into an editable element named by ref (@s1:e3) or index. Set submit to press the keyboard action key afterwards.",
            schema(
                required = listOf("text"),
                props = mapOf(
                    "index" to index,
                    "ref" to refProp,
                    "text" to prop("string", "Text to enter."),
                    "submit" to prop("boolean", "Press Enter/Search after typing."),
                    "user_authorized" to prop("boolean", "True if the user explicitly asked to send this text."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "scroll",
            "Scroll a scrollable element by index, or the screen center if no index is given.",
            schema(required = listOf("direction"), props = mapOf("index" to index, "direction" to direction)),
        ),
        ToolSpec(
            "swipe",
            "Swipe between two points. Start away from the screen edges: an edge start is the system back/home " +
                "gesture, so starts near an edge are moved inward. Prefer scroll for lists.",
            schema(
                required = listOf("x1", "y1", "x2", "y2"),
                props = mapOf(
                    "x1" to coordX, "y1" to coordY,
                    "x2" to coordX, "y2" to coordY,
                    "duration_ms" to prop("integer", "Swipe duration in milliseconds (default 300)."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "pinch",
            "Two-finger pinch centered on a point: zoom in (fingers spread) or out (fingers close) on a map, photo, " +
                "document or game board. Repeat it to zoom further.",
            schema(
                required = listOf("x", "y", "zoom"),
                props = mapOf(
                    "x" to coordX, "y" to coordY,
                    "zoom" to enumProp("in makes things bigger, out smaller.", listOf("in", "out")),
                ),
            ),
        ),
        ToolSpec(
            "rotate",
            "Turn a selected sticker or a map by twisting two fingers around (x, y). They start to the left and right of the pivot. " +
                "Choose a smaller spread_px to fit both fingers on a narrow target. Near an edge the pivot or spread may change. " +
                "The result reports the actual pivot and finger starts. Check the resulting screen before adjusting.",
            schema(
                required = listOf("x", "y", "direction", "degrees"),
                props = mapOf(
                    "x" to coordX, "y" to coordY,
                    "direction" to enumProp("Turn as viewed on screen.", listOf("clockwise", "counterclockwise")),
                    "degrees" to prop("integer", "Amount of rotation, from 1 to 180 degrees."),
                    "spread_px" to prop("integer", "Optional positive distance between finger starts in pixels. Defaults to about a third of the short screen side, also the maximum. Fitted to even pixels (minimum 2)."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "two_finger_swipe",
            "Move two fingers side by side in the same direction, keeping their spacing. The midpoint travels from (x1, y1) to (x2, y2). " +
                "Use it to pan a drawing canvas or tilt a 3D map when the app supports it. " +
                "Aim away from edges because both contacts can shift inward. Check the resulting screen.",
            schema(
                required = listOf("x1", "y1", "x2", "y2"),
                props = mapOf(
                    "x1" to coordX, "y1" to coordY, "x2" to coordX, "y2" to coordY,
                    "duration_ms" to prop("integer", "Duration in milliseconds, from 1 to 10000 (default 300)."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "press_key",
            "Press a system key.",
            schema(
                required = listOf("key"),
                props = mapOf(
                    "key" to enumProp(
                        "System key.",
                        listOf("back", "home", "recents", "notifications", "quick_settings"),
                    ),
                ),
            ),
        ),
        ToolSpec(
            "open_app",
            "Open an app by package name, or by a part of its label.",
            schema(
                props = mapOf(
                    "package" to prop("string", "Package name."),
                    "name" to prop("string", "App label or part of it."),
                    "fresh" to prop("boolean", "Start the app over at its start screen instead of where it was last left."),
                ),
            ),
        ),
        ToolSpec(
            "open_uri",
            "Open a URI: a web or app link (https:, tel:, geo:, ...), an intent: deep link " +
                "(intent://...#Intent;...;end), or a bare Settings action such as android.settings.DISPLAY_SETTINGS.",
            schema(
                required = listOf("uri"),
                props = mapOf(
                    "uri" to prop("string", "URI, intent: URI, or android.settings.* action name."),
                    "label" to prop("string", "Optional short action label for the chat in the user's language, up to $MAX_LINK_LABEL_LENGTH characters. " +
                        "Describe what you intend to do, for example ‘Find the train timetable’. Omit the URI and any claimed outcome."),
                ),
            ),
        ),
        ToolSpec(
            "list_apps",
            "List installed apps, optionally filtered by label or package.",
            schema(props = mapOf("query" to prop("string", "Case-insensitive filter."))),
        ),
        ToolSpec(
            "screenshot",
            "Capture a screenshot together with the current screen elements. Text is the default; call this when " +
                "the visual is the answer — colors, images, maps, layout.",
            schema(),
        ),
        ToolSpec(
            "wait",
            "Wait before looking at the screen again.",
            schema(required = listOf("ms"), props = mapOf("ms" to prop("integer", "Milliseconds, at most 5000."))),
        ),
        ToolSpec(
            "batch",
            "Run several steps, across several screens, in one call. Every call you save is seconds saved. " +
                "The result's first line echoes the goal you gave; it ends with learned: true/false, whether the steps are kept to replay next time.",
            schema(
                required = listOf("actions"),
                props = mapOf(
                    "actions" to batchActions,
                    "goal" to prop(
                        "string",
                        "The whole task in one line, kept in view: it comes back as the first line of the result.",
                    ),
                ),
            ),
        ),
        ToolSpec(
            "delegate",
            "Hand one mechanical, bounded piece of work in the open app to a fast helper model, e.g. scroll the " +
                "whole result list and collect each item's name and price, page through reviews, or repeat a tap. " +
                "The helper acts through the same safety checks, reports back with the screen it ended on, and you " +
                "keep every decision: what to pick, what to answer. Do not delegate judgement, sending or paying.",
            schema(
                required = listOf("task"),
                props = mapOf(
                    "task" to prop("string", "Exactly what to do and what to collect, in one or two sentences."),
                    "done_when" to prop("string", "When to stop, e.g. 'the list ends' or '30 items collected'."),
                    "max_steps" to prop("integer", "Helper model calls allowed (default 15, at most 30)."),
                ),
            ),
        ),
        ToolSpec(
            "get_screen",
            "Look at the phone's current screen (element tree), optionally with a screenshot. Call it when you need the phone state; the envelope adds the foreground app, the window chain and the session's snapshot trace.",
            schema(
                props = mapOf(
                    "screenshot" to prop(
                        "boolean",
                        "Also capture a screenshot. Text only is the default: set true when you need to check the " +
                            "visual — colors, images, maps, layout. The screenshot rides with the reply (slower, more tokens).",
                    ),
                    "since" to prop(
                        "string",
                        "Diff against an earlier snapshot (@s1, s1 or 1): the reply adds the lines that changed " +
                            "since it — added (+), gone (-), moved (~) — each with its ref.",
                    ),
                    "root" to prop(
                        "string",
                        "Show only one element's subtree: a ref (@s1:e3) or a node number as shown [n]. " +
                            "The lines keep their refs.",
                    ),
                ),
            ),
        ),
    )

    /** Offered only when a secret vault is present (ToolExecutor appends it to [all] then). */
    val useSecret: ToolSpec = ToolSpec(
        "use_secret",
        "Fill a sensitive value from the app's encrypted vault into an editable field named by ref or index. " +
            "You only know the vault entry's label; the app reads the value and types it in, and never shows it " +
            "to you. The user may get an approval card showing the label and the field. Set submit to press the " +
            "keyboard action key afterwards.",
        schema(
            required = listOf("label"),
            props = mapOf(
                "label" to prop("string", "The vault entry's label, e.g. \"집 주소\"."),
                "index" to index,
                "ref" to refProp,
                "submit" to prop("boolean", "Press Enter/Search after filling."),
                "user_authorized" to prop("boolean", "True if the user explicitly asked to send this."),
            ),
        ),
    )
}
