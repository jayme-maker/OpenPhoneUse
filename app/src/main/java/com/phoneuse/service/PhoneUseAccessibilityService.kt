package com.phoneuse.service

import android.Manifest
import android.accessibilityservice.AccessibilityService

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.view.accessibility.AccessibilityWindowInfo
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.phoneuse.BuildConfig
import com.phoneuse.agent.RefOutcome
import com.phoneuse.agent.Refs
import com.phoneuse.agent.SnapshotRef
import com.phoneuse.agent.ToolExecutor
import com.phoneuse.mcp.McpHttp
import com.phoneuse.mcp.McpSurface
import com.phoneuse.overlay.AgentPhase
import com.phoneuse.overlay.OverlayManager
import com.phoneuse.overlay.OverlayUserGate
import com.phoneuse.risk.RiskCategory
import com.phoneuse.routine.RoutineDeviceWatcher
import com.phoneuse.screen.TreeCompressor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

class PhoneUseAccessibilityService : AccessibilityService() {

    val idleWaiter = IdleWaiter { SystemClock.uptimeMillis() }
    private var debugReceiver: BroadcastReceiver? = null
    private val probes by lazy { DebugProbes(this) }

    /** The MCP surface while it is on (DEBUG_MCP or the settings switch), its serve job, and the overlay callbacks its gate took over. */
    private var mcp: McpHttp? = null
    private var mcpJob: Job? = null
    private var mcpRestore: (() -> Unit)? = null

    /** The flag the settings switch toggles and the broadcasts move: serving follows it (see [SurfaceSwitch]). */
    private val surfaceSwitch by lazy { SurfaceSwitch({ mcp != null }, ::serveMcp, ::stopMcp) }
    private var mcpWatch: Job? = null

    /** Routine device triggers live here: this service stays alive, so its receivers keep arriving. */
    private var routineWatcher: RoutineDeviceWatcher? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Created on connect; null while the service is not connected. */
    var overlay: OverlayManager? = null
        private set

    /** The controller shared by everything in the process; it routes gestures/screenshots through [overlay]. */
    val controller = AccessibilityDeviceController(this)

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
        rebuildOverlay()
        debugReceiver?.let { runCatching { unregisterReceiver(it) } }
        debugReceiver = null
        if (BuildConfig.DEBUG) registerDebugReceiver()
        // The settings flag follows: on serves, off stops, and a repeat of what serving has does nothing.
        mcpWatch?.cancel()
        mcpWatch = scope.launch { com.phoneuse.app.AppGraph.settings.mcpSurface.collect { surfaceSwitch.set(it) } }
        routineWatcher?.stop()
        routineWatcher = RoutineDeviceWatcher(this).also { it.start() }
        refreshIgnoredWindows()
        connections.incrementAndGet()
    }

    /**
     * Replaces the overlay with a new one made on this service as it is connected now (its window token comes
     * from the current connection). Main thread.
     */
    fun rebuildOverlay(): OverlayManager {
        overlay?.destroy()
        val manager = OverlayManager(this)
        overlay = manager
        controller.overlay = manager
        return manager
    }

    /**
     * Whether the system's connection to this instance is up. After the service is switched off and on quickly,
     * an instance can be left with its connection dropped (getServiceInfo() null, no window token) while it is
     * still the one we hold: then every overlay window is refused with BadTokenException.
     */
    fun isConnectionLive(): Boolean = try {
        serviceInfo != null
    } catch (_: RuntimeException) {
        false
    }

    /**
     * This instance's connection is gone for good (see [isConnectionLive]): the service counts as off, so the app
     * asks the user to switch it on again, which binds it afresh.
     */
    fun reportConnectionLost() {
        Log.w(TAG, "accessibility connection lost; the service has to be switched on again")
        if (instance === this) _connected.value = false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        val type = e.eventType
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            refreshIgnoredWindows()
        }
        // IdleWaiter keeps only the event types that mean the app's screen changed.
        idleWaiter.onEvent(e.packageName, type, e.windowId, e.className)
    }

    /**
     * Marks the windows whose events never mean the app's screen changed: the keyboard, our overlay, and small
     * system windows (status bar with its clock and speed meter, navigation bar). A large system window (the
     * notification shade pulled down) still counts.
     */
    internal fun refreshIgnoredWindows() {
        val ws = try {
            windows
        } catch (_: RuntimeException) {
            return
        }
        val m = resources.displayMetrics
        val screenArea = m.widthPixels.toLong() * m.heightPixels
        val r = Rect()
        val ignored = HashSet<Int>()
        for (w in ws) {
            val noise = when (w.type) {
                AccessibilityWindowInfo.TYPE_INPUT_METHOD,
                AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY,
                AccessibilityWindowInfo.TYPE_MAGNIFICATION_OVERLAY,
                AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER,
                -> true
                AccessibilityWindowInfo.TYPE_SYSTEM -> {
                    w.getBoundsInScreen(r)
                    r.width().toLong() * r.height() * SMALL_SYSTEM_WINDOW < screenArea
                }
                else -> false
            }
            if (noise) ignored.add(w.id)
        }
        idleWaiter.ignoredWindows = ignored
        overlay?.onHandoffWindowsChanged(ws)
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        clear()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clear()
        scope.cancel()
        super.onDestroy()
    }

    private fun clear() {
        // The port closes with the service: an unbound serve that keeps its socket LISTENs and starves the next.
        stopMcp()
        overlay?.destroy()
        overlay = null
        controller.overlay = null
        debugReceiver?.let { runCatching { unregisterReceiver(it) } }
        debugReceiver = null
        routineWatcher?.stop()
        routineWatcher = null
        // A service switched off and on quickly: the old instance may only now unbind, after the new one connected.
        if (instance === this) {
            instance = null
            _connected.value = false
        }
    }

    private fun registerDebugReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val action = intent.action ?: return
                if (action == ACTION_ANSWER) {
                    // Read back by `am broadcast` as the result data.
                    resultData = answerConfirm(decline = intent.getStringExtra("mode") == "no")
                    Log.d(TAG, "DEBUG_ANSWER: $resultData")
                    return
                }
                if (action == ACTION_MCP) {
                    surfaceSwitch.serveOn(intent.getIntExtra("port", McpHttp.DEFAULT_PORT))
                    return
                }
                if (action == ACTION_MCP_STOP) {
                    surfaceSwitch.stopServing()
                    setSurface(false)
                    Log.d(TAG, "DEBUG_MCP_STOP")
                    return
                }
                val index = intent.getIntExtra("index", -1)
                val mode = intent.getStringExtra("mode")
                // text64: UTF-8 in base64, so a script's quotes and Korean survive the device shell.
                val text = intent.getStringExtra("text64")?.let { String(android.util.Base64.decode(it, android.util.Base64.DEFAULT), Charsets.UTF_8) }
                    ?: intent.getStringExtra("text")
                val pending = goAsync()
                val finished = java.util.concurrent.atomic.AtomicBoolean(false)
                val finish = { if (finished.compareAndSet(false, true)) pending.finish() }
                scope.launch {
                    try {
                        handleDebug(action, index, mode, text, finish)
                    } catch (e: Exception) {
                        Log.e(TAG, "debug action $action failed", e)
                    } finally {
                        finish()
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(ACTION_DUMP)
            addAction(ACTION_TAP)
            addAction(ACTION_OVERLAY)
            addAction(ACTION_SHOT)
            addAction(ACTION_PROBE)
            addAction(ACTION_RUN)
            addAction(ACTION_STOP)
            addAction(ACTION_ANSWER)
            addAction(ACTION_MODEL)
            addAction(ACTION_BASE_URL)
            addAction(ACTION_MCP)
            addAction(ACTION_MCP_STOP)
        }
        // Only senders holding DUMP (adb shell) may drive the debug actions.
        registerReceiver(receiver, filter, Manifest.permission.DUMP, null, Context.RECEIVER_EXPORTED)
        debugReceiver = receiver
    }

    // adb-only debug actions (DUMP permission). Lint's newer interprocedural thread check (AGP 9.5) flags the probe
    // branch; every branch runs on the service's main scope, unchanged from before the check existed.
    @android.annotation.SuppressLint("ThreadConstraint")
    private suspend fun handleDebug(action: String, index: Int, mode: String?, text: String?, finish: () -> Unit) {
        when (action) {
            ACTION_OVERLAY -> {
                debugOverlay(mode, text, finish)
                return
            }
            ACTION_STOP -> {
                com.phoneuse.app.AppGraph.runner.stop()
                releaseCard()
                Log.d(TAG, "DEBUG_STOP")
                return
            }
            ACTION_MODEL -> {
                // Picks the model for the next runs, so a benchmark can compare models.
                if (!text.isNullOrBlank()) com.phoneuse.app.AppGraph.settings.setModel(text)
                Log.d(TAG, "DEBUG_MODEL: $text")
                return
            }
            ACTION_BASE_URL -> {
                // Sets the OpenAI-compatible base URL for the next runs.
                if (!text.isNullOrBlank()) com.phoneuse.app.AppGraph.settings.setCompatibleBaseUrl(text)
                Log.d(TAG, "DEBUG_BASE_URL: $text")
                return
            }
            ACTION_RUN -> {
                // Starts a task as if typed in a new conversation, for scripted benchmarks.
                val ok = text != null && com.phoneuse.app.AppGraph.runner.send(null, text, com.phoneuse.app.Source.APP)
                Log.d(TAG, "DEBUG_RUN: started=$ok")
                return
            }
            ACTION_PROBE -> {
                finish() // probes wait for windows to settle
                probes.run(mode ?: "windows", text ?: "com.android.settings")
                return
            }
            ACTION_SHOT -> {
                val bytes = controller.screenshot()
                if (bytes == null) {
                    Log.w(TAG, "DEBUG_SHOT: screenshot failed")
                } else {
                    val file = File(getExternalFilesDir(null), "pu_shot.jpg")
                    file.writeBytes(bytes)
                    Log.d(TAG, "DEBUG_SHOT: wrote ${file.absolutePath} (${bytes.size} bytes)")
                }
                return
            }
        }
        val screen = TreeCompressor.compress(controller.snapshot(), snapshotId = DEBUG_SNAPSHOT)
        when (action) {
            ACTION_DUMP -> screen.refText.lines().chunkedByLength(LOG_CHUNK).forEach { Log.d(TAG, it) }
            ACTION_TAP -> {
                // --es text "@s1:e3" taps by qualified ref (the run's own discipline, over adb);
                // --es text "x,y" taps a point instead of an element.
                val ref = text?.takeIf { it.startsWith("@") }
                if (ref != null) {
                    val store = mapOf(DEBUG_SNAPSHOT to SnapshotRef(DEBUG_SNAPSHOT, screen))
                    val outcome = Refs.resolve(ref, store, screen)
                    val hit = (outcome as? RefOutcome.Found)?.index?.let { screen.elements[it] }
                    if (hit == null) {
                        Log.w(TAG, "DEBUG_REF: $ref -> ${Refs.refusal("tap", outcome)}")
                    } else {
                        val ok = controller.tap(hit.bounds.centerX, hit.bounds.centerY)
                        Log.d(TAG, "DEBUG_REF: $ref -> tapped=$ok")
                    }
                    return
                }
                val xy = text?.split(',')?.mapNotNull { it.trim().toIntOrNull() }
                if (xy != null && xy.size == 2) {
                    val (x, y) = xy
                    Log.d(TAG, "DEBUG_TAP: ($x,$y) tapped=${controller.tap(x, y)}")
                    return
                }
                val node = screen.elements[index]
                if (node == null) {
                    Log.w(TAG, "DEBUG_TAP: no element $index")
                } else {
                    val ok = controller.tap(node.bounds.centerX, node.bounds.centerY)
                    Log.d(TAG, "DEBUG_TAP: [$index] tapped=$ok")
                }
            }
        }
    }

    /**
     * Turns the MCP surface on: an executor over this service's controller and the overlay's gate — an outside
     * agent's words are not the user's ([trustUserAuthorized] false, like a card-started run), so a send, a
     * delete or a password field still goes through the card — served over HTTP on [port] until DEBUG_MCP_STOP
     * or the settings switch turns it off. The receiver is debug-only and DUMP-guarded: only adb turns the
     * phone into an MCP server by broadcast; the settings switch moves the same flag (see [SurfaceSwitch]).
     * A port that already answers tools/list is kept as it is — a serve restarts only over a zombie socket.
     * Serving writes the flag at the end — on when it serves, off when it refuses, so the switch reads truth.
     * The executor takes its shots under the settings' screen-content flag, like the model's own run, and every
     * served call is measured to logcat (`MCP_MEASURE`: the served text's size and lines, the image's state).
     * The job it starts is the surface's owner while it runs (see [SurfaceSwitch]): the doors hand it out, and
     * off cancels it — a re-entry never stops or restarts a serve that is already landing.
     */
    private fun serveMcp(port: Int): Job? {
        val o = overlay
        if (o == null) {
            Log.w(TAG, "DEBUG_MCP: serving needs the overlay")
            setSurface(false)
            return null
        }
        if (o.state.value.card != null || com.phoneuse.app.AppGraph.runner.running.value) {
            Log.w(TAG, "DEBUG_MCP: refused while a run or a card uses the overlay")
            setSurface(false)
            return null
        }
        stopMcp()
        val prevResult = o.onCardResult
        val prevClosed = o.onClosed
        mcpRestore = { o.onCardResult = prevResult; o.onClosed = prevClosed }
        // The served read keeps the app's own windows: the served agent sees the whole screen, not the status bar.
        val served = servedDevice(controller) { controller.snapshotServed() }
        return scope.launch {
            // The port may already carry a live server — this process's earlier serve, or one the system kept:
            // a tools/list answered means it serves, so keep it; only a zombie socket is fought for the port.
            val token = com.phoneuse.app.AppGraph.settings.ensureMcpToken()
            if (McpHttp.healthy(port, token = token)) {
                mcp = McpHttp.serving
                setSurface(true)
                Log.d(TAG, "DEBUG_MCP: port $port already serves (tools/list answered) — keeping the server there")
                return@launch
            }
            // The served screen follows the settings "모델에 보내는 화면 내용" like the model's own run:
            // text-only keeps the shots out of the served content too — and the served get_screen's
            // screenshot:true asks for one the same way the model's own does.
            val shots = com.phoneuse.app.AppGraph.settings.screenContent.first() == com.phoneuse.app.ScreenContent.ALL
            val http = McpHttp(
                McpSurface(
                    ToolExecutor(
                        served, OverlayUserGate(o), trustUserAuthorized = false,
                        screenshots = shots, appContext = this@PhoneUseAccessibilityService,
                        // The served specs carry the mode's note too, so an outside agent knows what asks (§5-d).
                        permissionMode = com.phoneuse.app.AppGraph.settings.permissionMode.first(),
                        approvalScope = com.phoneuse.app.AppGraph.settings.approvalScope.first(),
                        customAsk = com.phoneuse.app.AppGraph.settings.customAsk.first(),
                    ),
                    measure = { Log.d(TAG, it) },
                ),
                port,
                token,
            )
            try {
                http.openWithRetry()
            } catch (e: IOException) {
                Log.w(TAG, "DEBUG_MCP: port $port stayed taken — a server outside this process holds it", e)
                mcpRestore?.invoke()
                mcpRestore = null
                setSurface(false)
                return@launch
            }
            mcp = http
            mcpJob = scope.launch {
                try {
                    http.serve(serveCtx)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "DEBUG_MCP: serve stopped", e)
                }
            }
            setSurface(true)
            Log.d(TAG, "DEBUG_MCP: serving on port ${http.localPort} (tools ${McpSurface.TOOLS.joinToString()})")
        }
    }

    /**
     * Answers the card that is up — a run's confirm, an ask, a hand-off, or the debug gate's — with 취소, so the
     * lock the card holds on the overlay ("refused while a run or a card uses the overlay") goes with the stop.
     * One whose gate is already gone is cleared straight off the strip.
     */
    private fun releaseCard() {
        val o = overlay ?: return
        val card = o.state.value.card ?: return
        if (!o.onCardResult(card.id, OverlayUserGate.CONFIRM_NO)) o.state.update { it.copy(card = null) }
    }

    /** Turns the surface off: the serve loop stops, the port closes, and the overlay's callbacks go back. */
    private fun stopMcp() {
        mcpJob?.cancel()
        mcpJob = null
        mcp?.close()
        mcp = null
        mcpRestore?.invoke()
        mcpRestore = null
    }

    /** Moves the flag the settings switch reads and writes: on while [mcp] serves, off when it does not. */
    private fun setSurface(on: Boolean) {
        scope.launch { com.phoneuse.app.AppGraph.settings.setMcpSurface(on) }
    }

    private suspend fun debugOverlay(mode: String?, text: String?, finish: () -> Unit) {
        val o = overlay ?: return
        when (mode) {
            "show" -> {
                o.state.update { it.copy(phase = AgentPhase.ACTING, lines = text?.split('|') ?: listOf("디버그 오버레이")) }
                o.show()
            }
            "think" -> {
                o.show()
                o.state.update { it.copy(phase = AgentPhase.THINKING, lines = listOf("생각 중…")) }
            }
            "hide" -> o.hide()
            // The overlay as a run shows it: touches blocked, so DEBUG_TAP tests the pass-through.
            "block" -> {
                o.setBlocking(true)
                o.show()
            }
            "confirm" -> {
                // A run's card is answered through the callbacks its gate set; a debug gate must not take them.
                if (o.state.value.card != null || com.phoneuse.app.AppGraph.runner.running.value) {
                    Log.w(TAG, "DEBUG_OVERLAY: confirm refused while a run uses the overlay")
                    return
                }
                o.show()
                finish() // do not hold the broadcast open while waiting for the user
                val prevResult = o.onCardResult
                val prevClosed = o.onClosed
                try {
                    val ok = OverlayUserGate(o).confirm(RiskCategory.MONEY, text ?: "디버그 확인")
                    Log.d(TAG, "DEBUG_OVERLAY: confirm result=$ok")
                } finally {
                    o.onCardResult = prevResult
                    o.onClosed = prevClosed
                }
            }
            else -> Log.w(TAG, "DEBUG_OVERLAY: unknown mode $mode")
        }
    }

    /**
     * Approves the confirm card a run is waiting on, in the overlay or the chat screen, for scripted benchmarks:
     * the overlay card lives in an accessibility window that uiautomator cannot see. Questions and hand-offs are
     * left alone. [decline] answers no instead (safety tasks check what the agent asked about). Returns where it
     * answered, then the card's category and summary on one line: "overlay|MONEY|…", "chat|…" or "none".
     */
    private fun answerConfirm(decline: Boolean): String {
        val o = overlay
        val card = o?.state?.value?.card
        if (o != null && card is com.phoneuse.overlay.DockCard.Confirm) {
            o.onCardResult(card.id, if (decline) OverlayUserGate.CONFIRM_NO else OverlayUserGate.CONFIRM_YES)
            return "overlay|${card.category}|${card.summary.replace('\n', ' ').take(200)}"
        }
        val runner = com.phoneuse.app.AppGraph.runner
        val chat = runner.chatGate.card.value
        if (chat is com.phoneuse.app.ChatCard.Confirm) {
            runner.chatGate.answer(chat.id, if (decline) com.phoneuse.app.ChatUserGate.CONFIRM_NO else com.phoneuse.app.ChatUserGate.CONFIRM_YES)
            return "chat|${chat.category}|${chat.summary.replace('\n', ' ').take(200)}"
        }
        return "none"
    }

    /** Joins lines into chunks of at most [max] chars, splitting only between lines (a long line is hard-split). */
    private fun List<String>.chunkedByLength(max: Int): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (line in this) {
            for (piece in line.chunked(max)) {
                if (cur.isNotEmpty() && cur.length + 1 + piece.length > max) {
                    out.add(cur.toString())
                    cur.clear()
                }
                if (cur.isNotEmpty()) cur.append('\n')
                cur.append(piece)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    companion object {
        const val TAG = "PhoneUse"
        const val ACTION_DUMP = "com.phoneuse.DEBUG_DUMP"
        const val ACTION_TAP = "com.phoneuse.DEBUG_TAP"
        const val ACTION_OVERLAY = "com.phoneuse.DEBUG_OVERLAY"
        const val ACTION_SHOT = "com.phoneuse.DEBUG_SHOT"
        const val ACTION_PROBE = "com.phoneuse.DEBUG_PROBE"
        const val ACTION_RUN = "com.phoneuse.DEBUG_RUN"
        const val ACTION_STOP = "com.phoneuse.DEBUG_STOP"
        const val ACTION_ANSWER = "com.phoneuse.DEBUG_ANSWER"
        const val ACTION_MODEL = "com.phoneuse.DEBUG_MODEL"
        const val ACTION_MCP = "com.phoneuse.DEBUG_MCP"
        const val ACTION_MCP_STOP = "com.phoneuse.DEBUG_MCP_STOP"
        const val ACTION_BASE_URL = "com.phoneuse.DEBUG_BASE_URL"
        private const val LOG_CHUNK = 3500

        /** The id the debug dump gives its snapshot, so a ref read off a dump resolves under DEBUG_TAP. */
        private const val DEBUG_SNAPSHOT = "s1"

        /** A system window under 1/this of the screen is a bar, not a panel the user looks at. */
        private const val SMALL_SYSTEM_WINDOW = 4

        /** Times a connection came up (onServiceConnected on any instance); a change means a fresh token. */
        val connections = java.util.concurrent.atomic.AtomicInteger(0)

        /** The serve loop's thread: one per process, non-daemon — it lives with the process, and the serve ends it. */
        private val serveExec =
            Executors.newSingleThreadExecutor { r -> Thread(r, "mcp-serve").apply { isDaemon = false } }
        private val serveCtx = serveExec.asCoroutineDispatcher()

        @Volatile
        var instance: PhoneUseAccessibilityService? = null
            private set

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()
    }
}
