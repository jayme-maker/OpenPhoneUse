package com.phoneuse.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.phoneuse.app.AppGraph
import com.phoneuse.app.ControlSpeed
import com.phoneuse.app.MiniPlacement
import com.phoneuse.app.MiniViewStore
import com.phoneuse.app.Source
import com.phoneuse.app.ThemeMode
import com.phoneuse.assist.AssistVoiceActivity
import com.phoneuse.assist.VoiceBridge
import com.phoneuse.i18n.tr
import com.phoneuse.screen.Bounds
import com.phoneuse.service.OverlayHooks
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.ui.chat.PanelDraft
import com.phoneuse.ui.theme.PhoneUseTheme
import com.phoneuse.ui.theme.isDark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Three accessibility-overlay windows, bottom to top: touch blocker, border glow, steering dock.
 * All window mutations happen on the main thread.
 */
class OverlayManager(private val service: PhoneUseAccessibilityService) : OverlayHooks, CardSink {

    override val state = MutableStateFlow(AgentUiState())

    /** Bumped to ask the dock to drop text-field focus; the dock clears focus on every change. */
    private val focusClears = MutableStateFlow(0)

    var onStop: () -> Unit = {}
    var onSteer: (String) -> Boolean = { false }
    override var onCardResult: (id: Long, result: String) -> Boolean = { _, _ -> false }
    override var onClosed: () -> Unit = {}

    @Volatile
    override var isClosed = false
        private set

    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val displayManager = service.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val main = Handler(Looper.getMainLooper())
    private val owner = OverlayLifecycleOwner()

    private var blocker: View? = null
    private var border: ComposeView? = null
    private var dock: ComposeView? = null
    private var blockerParams: WindowManager.LayoutParams? = null
    private var borderParams: WindowManager.LayoutParams? = null
    private var dockParams: WindowManager.LayoutParams? = null
    private var dockFitInsets = 0

    /** The work view (mini): a small translucent window over the others, see [addMiniView]. */
    private var mini: ComposeView? = null
    private var miniParams: WindowManager.LayoutParams? = null
    private var miniHideDepth = 0
    private var miniPlacedOnce = false
    private var miniAutoShow by mutableStateOf(true)
    private var miniFolded by mutableStateOf(false)
    private var miniExpanded by mutableStateOf(false)
    private val miniStore = MiniViewStore.get(service)

    /** The runs' shared settings; the work view's speed chip writes through [writeScope]. */
    private val settings = AppGraph.settings
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The latest shot for the work view's thumbnail, taken through the run's own screenshot pipeline. */
    val shots = MutableStateFlow<ByteArray?>(null)

    @Volatile
    private var shown = false
    private var blocking = true
    private var inputFocusable = false
    private var handoffId: Long? = null
    private var handoffAtBottom = false
    private var movedFrom: Bounds? = null
    private var handoffWindows = HandoffWindows()
    private var handoffSize by mutableStateOf<IntSize?>(null)

    /** The dock folded to one line (#18); kept across runs until the app process ends. */
    private var dockCollapsed by mutableStateOf(false)
    private var passDepth = 0
    private var dockHideDepth = 0
    private var captureDepth = 0

    /** While the voice sheet is up for the dock's 🎤: the dock hides and touches pass to it. */
    private var voiceRequest: Int? = null
    private val listening: Boolean get() = voiceRequest != null
    private var closing = false
    private var panelDraft: PanelDraft? = null

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (shown) relayout()
        }
    }

    /**
     * Adds the overlay's windows. Throws when the system refuses them (BadTokenException while the service is
     * between connections); then nothing stays added and a later show() tries again.
     */
    fun show(conversationId: Long? = null) = onMain {
        if (shown || isClosed) return@onMain
        shown = true
        closing = false
        owner.resume()
        try {
            addWindows(conversationId)
        } catch (e: RuntimeException) {
            hide()
            throw e
        }
    }

    private fun addWindows(conversationId: Long?) {
        val bp = fullScreenParams(touchable = true)
        val blockerView = View(service).apply { setOnTouchListener { _, _ -> true } }
        wm.addView(blockerView, bp)
        blocker = blockerView
        blockerParams = bp

        val gp = fullScreenParams(touchable = false)
        val borderView = composeView {
            val s by state.collectAsState()
            val marks by touches.collectAsState()
            BorderGlow(s.phase)
            TouchMarks(marks)
        }
        wm.addView(borderView, gp)
        border = borderView
        borderParams = gp

        val dp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            DOCK_BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            @Suppress("DEPRECATION") // the replacement (setFitInsetsTypes) does not cover IME resizing on API 30
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            title = "PhoneUse dock"
        }
        val draft = PanelDraft(conversationId)
        panelDraft = draft
        val dockView = composeView {
            val s by state.collectAsState()
            val clears by focusClears.collectAsState()
            val auto by miniStore.autoShow.collectAsState()
            val handoff = s.card as? DockCard.HandOff
            SideEffect { setHandoff(handoff?.id) }
            DockContent(
                state = s,
                draft = draft.value,
                onDraftChange = { draft.value = it },
                focusClears = clears,
                onStop = { onStop() },
                onSubmit = { card ->
                    shown && !closing && card == state.value.card && draft.submit { text ->
                        submitDockText(card, text, onCardResult, onSteer)
                    }
                },
                onCardResult = { id, result -> onCardResult(id, result) },
                onInputFocus = { setInputFocusable(it) },
                onVoice = { startVoice(draft::appendSpeech) },
                onMoveHandoff = {
                    if (handoff != null && state.value.card == handoff) moveHandoff()
                },
                handoffSize = handoffSize,
                collapsed = dockCollapsed,
                onCollapse = { dockCollapsed = it },
                autoShow = auto,
                onAutoShow = { miniStore.setAutoShow(it) },
            )
        }
        wm.addView(dockView, dp)
        dock = dockView
        dockParams = dp
        dockFitInsets = dp.fitInsetsTypes
        dockView.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) positionHandoff()
        }
        addMiniView()

        displayManager.registerDisplayListener(displayListener, main)
        applyState()
    }

    /**
     * The work view: one small translucent window over the others, showing the step, the card's switch bar,
     * a thumbnail of the last screen and the progress. Touch rule of the border layer: it takes touches only
     * inside its own bounds. Its header drags it anywhere on the display, and where it was left is remembered.
     */
    private fun addMiniView() {
        val place = miniStore.placement.value
        val mp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            DOCK_BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = place?.x ?: 0
            y = place?.y ?: 0
            title = "PhoneUse mini view"
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        miniExpanded = false
        miniFolded = false
        miniPlacedOnce = false
        val view = composeView {
            val s by state.collectAsState()
            val auto by miniStore.autoShow.collectAsState()
            val remembered by miniStore.placement.collectAsState()
            val shot by shots.collectAsState()
            val speed by settings.controlSpeed.collectAsState(ControlSpeed.NORMAL)
            val density = LocalDensity.current
            val sizeLimit = remembered?.width?.takeIf { it > 0 }?.let { (it / density.density).dp } ?: MINI_MAX_WIDTH
            SideEffect { if (miniAutoShow != auto) { miniAutoShow = auto; applyState() } }
            SideEffect { remembered?.let { applyMiniPlacement(it) } }
            // The thumbnail follows the run's own cycle: one shot per step, through the overlay's own hiding.
            LaunchedEffect(s.phase, s.step?.label, s.lines.lastOrNull(), miniExpanded) {
                val visible = !miniWindowHidden(miniAutoShow, miniHideDepth, listening, miniFolded)
                if (visible && s.phase != AgentPhase.IDLE) shots.value = service.controller.screenshot()
            }
            MiniView(
                state = s,
                shot = shot,
                expanded = miniExpanded,
                maxWidth = sizeLimit,
                onExpand = { miniExpanded = it; applyMiniSize(it) },
                onStop = { onStop() },
                onFold = { miniFolded = true; applyState(); onStop() },
                onDrag = { dx, dy -> moveMini(dx, dy) },
                onDragEnd = { saveMiniPlacement() },
                onCardResult = { id, result -> onCardResult(id, result) },
                autoShow = auto,
                onAutoShow = { miniStore.setAutoShow(it) },
                speed = speed,
                onSpeed = { v -> writeScope.launch { settings.setControlSpeed(v) } },
                onRetry = { label -> onSteer(tr("Try it again", "다시 시도해 줘") + ": $label") },
            )
        }
        view.addOnLayoutChangeListener { v, l, t, r, b, ol, ot, orr, ob ->
            if (r - l == orr - ol && b - t == ob - ot) return@addOnLayoutChangeListener
            if (!miniPlacedOnce) {
                miniPlacedOnce = true
                if (miniStore.placement.value == null) placeMiniAtTopRight(v)
            }
            saveMiniPlacement()
        }
        wm.addView(view, mp)
        mini = view
        miniParams = mp
    }

    /** The first spot with nothing remembered: the top-right corner, below the status bar. */
    private fun placeMiniAtTopRight(v: View) {
        val p = miniParams ?: return
        val m = wm.currentWindowMetrics
        val insets = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val margin = (12 * service.resources.displayMetrics.density).roundToInt()
        p.x = (m.bounds.width() - insets.right - v.width - margin).coerceAtLeast(0)
        p.y = insets.top + margin
        update(v, p)
    }

    /** Main thread. Moves the work view by a drag's pixels, kept on the display. */
    private fun moveMini(dx: Float, dy: Float) = onMain {
        val v = mini ?: return@onMain
        val p = miniParams ?: return@onMain
        val m = wm.currentWindowMetrics
        val (nx, ny) = clampMini(p.x + dx.roundToInt(), p.y + dy.roundToInt(), v.width, v.height, displayArea())
        if (p.x != nx || p.y != ny) {
            p.x = nx
            p.y = ny
            update(v, p)
        }
    }

    /** Remembers where and how wide the work view was left, when that differs from what is stored. */
    private fun saveMiniPlacement() = onMain {
        val v = mini ?: return@onMain
        val p = miniParams ?: return@onMain
        if (miniStore.placement.value == MiniPlacement(p.x, p.y, v.width)) return@onMain
        miniStore.savePlacement(p.x, p.y, v.width)
    }

    /** Applies a remembered spot; skipped while the view is expanded across the screen. */
    private fun applyMiniPlacement(place: MiniPlacement) = onMain {
        val v = mini ?: return@onMain
        val p = miniParams ?: return@onMain
        if (miniExpanded || (p.x == place.x && p.y == place.y)) return@onMain
        p.x = place.x
        p.y = place.y
        update(v, p)
    }

    /** Expanded spans the screen from its left edge; folded wraps its content back at the remembered spot. */
    private fun applyMiniSize(expanded: Boolean) = onMain {
        val v = mini ?: return@onMain
        val p = miniParams ?: return@onMain
        val width = if (expanded) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT
        val x = if (expanded) 0 else miniStore.placement.value?.x ?: p.x
        if (p.width != width || p.x != x) {
            p.width = width
            p.x = x
            update(v, p)
        }
    }

    private fun displayArea(): Bounds {
        val b = wm.currentWindowMetrics.bounds
        return Bounds(b.left, b.top, b.right, b.bottom)
    }

    /** Whether an agent gesture starts under the work view (then it stops taking touches for its duration). */
    private fun isInMini(x: Int, y: Int): Boolean {
        val v = mini ?: return false
        if (v.visibility != View.VISIBLE) return false
        if (miniWindowHidden(miniAutoShow, miniHideDepth, listening, miniFolded)) return false
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return hitMini(Bounds(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height), x, y)
    }

    fun hide() = onMain {
        if (!shown) return@onMain
        shown = false
        displayManager.unregisterDisplayListener(displayListener)
        for (v in listOfNotNull(dock, border, blocker, mini)) runCatching { wm.removeView(v) }
        dock = null
        border = null
        blocker = null
        mini = null
        blockerParams = null
        borderParams = null
        dockParams = null
        miniParams = null
        miniHideDepth = 0
        shots.value = null
        inputFocusable = false
        voiceRequest?.let(VoiceBridge::interrupt)
        voiceRequest = null
        panelDraft?.close()
        panelDraft = null
        handoffId = null
        handoffWindows = HandoffWindows()
        handoffSize = null
        owner.pause()
    }

    /** On a normal return to chat let the current phrase finish before taking its microphone away. */
    suspend fun finishInput(runJob: Job) {
        closing = true
        voiceRequest?.let { VoiceBridge.finishForRun(it, runJob) }
    }

    private fun startVoice(append: (String) -> Unit) = onMain {
        if (!shown || closing || listening) return@onMain
        dropInputFocus()
        val id = VoiceBridge.request { text ->
            onMain {
                if (voiceRequest != VoiceBridge.activeSession.value) {
                    voiceRequest = null
                    applyState()
                }
                if (!text.isNullOrBlank()) append(text)
            }
        }
        voiceRequest = id
        applyState()
        try {
            service.startActivity(
                Intent(service, AssistVoiceActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    .putExtra(AssistVoiceActivity.EXTRA_BRIDGE_SESSION, id),
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "voice input could not start", e)
            VoiceBridge.deliver(id, null)
        }
    }

    /** Final teardown: fails any open card request, hides the windows and ends the lifecycle for good. */
    fun destroy() {
        if (!isClosed) {
            isClosed = true
            onClosed()
        }
        onMain {
            hide()
            owner.destroy()
        }
    }


    /** False while the user drives the phone themselves (hand-off). */
    override fun setBlocking(enabled: Boolean) = onMain {
        blocking = enabled
        applyState()
    }

    override suspend fun <T> passThrough(starts: List<Pair<Int, Int>>, block: suspend () -> T): T {
        if (!shown) return block()
        var hidesDock = false
        var hidesMini = false
        var entered = false
        try {
            // Not cancellable: the increment and the finally below must stay balanced.
            withContext(NonCancellableMain) {
                dropInputFocus()
                hidesDock = starts.any { (x, y) -> isInDock(x, y) }
                hidesMini = starts.any { (x, y) -> isInMini(x, y) }
                passDepth++
                if (hidesDock) dockHideDepth++
                if (hidesMini) miniHideDepth++
                entered = true
                applyState()
            }
            awaitBlockerApplied(alsoDock = hidesDock, alsoMini = hidesMini)
            return block()
        } finally {
            if (entered) {
                withContext(NonCancellableMain) {
                    passDepth = (passDepth - 1).coerceAtLeast(0)
                    if (hidesDock) dockHideDepth = (dockHideDepth - 1).coerceAtLeast(0)
                    if (hidesMini) miniHideDepth = (miniHideDepth - 1).coerceAtLeast(0)
                    applyState()
                }
            }
        }
    }

    override suspend fun <T> hiddenForCapture(block: suspend () -> T): T {
        if (!shown) return block()
        var entered = false
        try {
            withContext(NonCancellableMain) {
                captureDepth++
                entered = true
                applyState()
            }
            // The dock and glow must be gone from the screen, not just marked hidden: wait for their next frame.
            awaitFramesCommitted(listOfNotNull(dock, border, mini))
            delay(APPLY_DELAY_MS)
            return block()
        } finally {
            if (entered) {
                withContext(NonCancellableMain) {
                    captureDepth = (captureDepth - 1).coerceAtLeast(0)
                    applyState()
                }
            }
        }
    }

    /**
     * Waits until the blocker's new flags reached the screen: its next frame is committed (the window was relaid
     * out with them), then one more frame for input to follow. A fixed delay was not enough on a busy phone:
     * the gesture landed on the blocker and was lost while it reported success.
     */
    private suspend fun awaitBlockerApplied(alsoDock: Boolean = false, alsoMini: Boolean = false) {
        // A tap under the dock (a bottom bar's Delete, a camera shutter) also waits for the dock to stop taking
        // touches; waiting for the blocker alone let the gesture land on the dock and vanish while reporting OK.
        awaitFramesCommitted(listOfNotNull(blocker, dock.takeIf { alsoDock }, mini.takeIf { alsoMini }))
        delay(APPLY_DELAY_MS)
    }

    /** Waits (at most [APPLIED_TIMEOUT_MS]) until each of [views] committed its next frame. */
    private suspend fun awaitFramesCommitted(views: List<View>) {
        if (views.isEmpty()) return
        withTimeoutOrNull(APPLIED_TIMEOUT_MS) {
            for (v in views) {
                suspendCancellableCoroutine<Unit> { cont ->
                    onMain {
                        v.viewTreeObserver.registerFrameCommitCallback { if (cont.isActive) cont.resume(Unit) }
                        v.invalidate()
                    }
                }
            }
        }
    }

    /** Touch marks the border layer draws (see [TouchMarks]); each removes itself after [TOUCH_MARK_MS]. */
    val touches = MutableStateFlow<List<TouchMark>>(emptyList())
    private var touchIds = 0L

    override fun showTouch(x: Int, y: Int, x2: Int?, y2: Int?, long: Boolean) {
        onMain {
            if (!shown) return@onMain
            state.update { it.copy(touch = x to y) } // the thumbnail's dot keeps the last touch after the mark fades
            val mark = TouchMark(++touchIds, x, y, x2, y2, long)
            touches.value = touches.value + mark
            main.postDelayed({ touches.value = touches.value - mark }, TOUCH_MARK_MS + if (long) 300 else 0)
        }
    }

    override suspend fun releaseInputFocus() {
        if (!shown) return
        val changed = withContext(NonCancellableMain) { dropInputFocus() }
        if (changed) delay(APPLY_DELAY_MS)
    }

    /** Main thread. Makes the dock non-focusable again and clears its text-field focus. True if it was focusable. */
    private fun dropInputFocus(): Boolean {
        focusClears.value++
        if (!inputFocusable) return false
        inputFocusable = false
        applyState()
        return true
    }

    private fun isInDock(x: Int, y: Int): Boolean {

        val d = dock ?: return false
        if (d.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        d.getLocationOnScreen(loc)
        return Rect(loc[0], loc[1], loc[0] + d.width, loc[1] + d.height).contains(x, y)
    }

    private fun setInputFocusable(focusable: Boolean) {
        if (focusable && state.value.card is DockCard.HandOff) return
        if (inputFocusable == focusable) return
        inputFocusable = focusable
        applyState()
    }

    private fun setHandoff(id: Long?) {
        if (!shown || handoffId == id) return
        val params = dockParams ?: return
        handoffId = id
        handoffAtBottom = false
        movedFrom = null
        handoffWindows = HandoffWindows()
        handoffSize = null
        params.y = 0
        params.x = 0
        params.width = if (id == null) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT
        params.gravity = if (id == null) Gravity.BOTTOM else Gravity.TOP or Gravity.CENTER_HORIZONTAL
        // Handoff positions use display coordinates. Apply the safe insets once, in positionHandoff.
        params.flags = withFlag(params.flags, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, id != null)
        params.fitInsetsTypes = if (id == null) dockFitInsets else 0
        params.layoutInDisplayCutoutMode = if (id == null) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        } else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        if (id != null) {
            inputFocusable = false
            service.refreshIgnoredWindows()
            positionHandoff()
        }
        applyState()
    }

    /** Window metadata, without reading nodes from a dialog or keyboard that opens during handoff. */
    internal fun onHandoffWindowsChanged(windows: List<AccessibilityWindowInfo>) {
        if (handoffId == null) return
        val next = HandoffWindows.from(windows.map { HandoffWindow(it.id, it.type, it.layer, it.frame()) })
        if (next == handoffWindows) return
        // A dialog or keyboard can replace the controls the user had moved the bar away from.
        if (next.appIds != handoffWindows.appIds || (next.keyboard == null) != (handoffWindows.keyboard == null)) {
            movedFrom = null
            handoffAtBottom = false
        }
        handoffWindows = next
        positionHandoff()
    }

    private fun AccessibilityWindowInfo.frame(): Bounds {
        val r = Rect()
        getBoundsInScreen(r)
        return Bounds(r.left, r.top, r.right, r.bottom)
    }

    private fun moveHandoff() {
        val v = dock ?: return
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        // Even a control absent from the tree can be reached by vacating the current touch region.
        positionHandoff(moveFrom = Bounds(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height))
    }

    private fun positionHandoff(moveFrom: Bounds? = null) {
        if (handoffId == null) return
        val v = dock ?: return
        val p = dockParams ?: return
        val metrics = wm.currentWindowMetrics
        val display = metrics.bounds
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val area = Bounds(
            display.left + insets.left, display.top + insets.top,
            display.right - insets.right, display.bottom - insets.bottom,
        )
        val ime = handoffWindows.keyboard
        val density = service.resources.displayMetrics.density
        val minHeight = (HANDOFF_BAR_COLLAPSED_DP * density).roundToInt()
        if (moveFrom != null) movedFrom = moveFrom
        val usable = handoffArea(area, ime, minHeight, movedFrom)
        // Bound the expanded instructions as well. Move needs room to uncover the previous footprint.
        handoffSize = IntSize(
            (usable.right - usable.left).coerceAtLeast(0),
            handoffBarMaxHeight(usable.bottom - usable.top, minHeight),
        )
        if (moveFrom != null) {
            handoffAtBottom = moveFrom.centerY <= usable.centerY
        }
        val controls = service.controller.lastShownControls(handoffWindows, display.width(), display.height())
        val dialog = handoffWindows.dialog?.takeUnless { it.contains(usable) }
        val avoid = controls.targets + listOfNotNull(dialog, movedFrom)
        val containers = controls.containers + listOfNotNull(ime?.takeUnless { it.contains(usable) })
        val y = handoffBarTop(
            usable, v.width, v.height, avoid, handoffAtBottom, containers, clearance = (8 * density).roundToInt(),
        ) - display.top
        val x = usable.centerX - display.centerX()
        if (p.x != x || p.y != y) {
            p.x = x
            p.y = y
            update(v, p)
        }
    }

    /** Recomputes flags and visibility of all windows from the current counters. Main thread only. */
    private fun applyState() {
        if (!shown) return
        blocker?.let { v ->
            val p = blockerParams ?: return@let
            val touchable = blocking && passDepth == 0 && !listening
            p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, !touchable)
            update(v, p)
        }
        // Hidden for a capture by alpha, not visibility: the view keeps drawing (an empty frame), so the frame
        // commit that awaitFramesCommitted waits for comes promptly.
        border?.alpha = if (captureDepth > 0) 0f else 1f
        dock?.let { v ->
            val p = dockParams ?: return@let
            p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, !inputFocusable)
            val dockHidden = dockHideDepth > 0 || listening
            p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, dockHidden)
            // Hidden by alpha, not visibility, like the border: it keeps drawing, so its frame commit comes promptly.
            v.alpha = if (captureDepth > 0 || dockHidden) 0f else 1f
            update(v, p)
        }
        mini?.let { v ->
            val p = miniParams ?: return@let
            val hidden = miniWindowHidden(miniAutoShow, miniHideDepth, listening, miniFolded)
            p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, hidden)
            // The same alpha rule: a hidden work view still commits frames, and a capture never sees it.
            v.alpha = if (captureDepth > 0 || hidden) 0f else 1f
            update(v, p)
        }
    }

    private fun update(v: View, p: WindowManager.LayoutParams) {
        // The "windows changed" event this causes is ours, not the app's (see IdleWaiter.ownWindowsChanged).
        service.idleWaiter.ownWindowsChanged()
        try {
            wm.updateViewLayout(v, p)
        } catch (e: RuntimeException) {
            Log.w(TAG, "updateViewLayout failed", e)
        }
    }

    /** Re-applies layout params after a display change (fold/unfold, rotation). */
    private fun relayout() {
        positionHandoff()
        blocker?.let { v -> blockerParams?.let { update(v, it) } }
        border?.let { v -> borderParams?.let { update(v, it) } }
        dock?.let { v -> dockParams?.let { update(v, it) } }
        mini?.let { v ->
            miniParams?.let { p ->
                val (nx, ny) = clampMini(p.x, p.y, v.width, v.height, displayArea())
                if (nx != p.x || ny != p.y) {
                    p.x = nx
                    p.y = ny
                }
                update(v, p)
            }
        }
    }

    private fun fullScreenParams(touchable: Boolean): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = if (touchable) "PhoneUse blocker" else "PhoneUse border"
        }

    private fun composeView(content: @androidx.compose.runtime.Composable () -> Unit): ComposeView =
        ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                // Loaded at process start, long before an overlay can come up; SYSTEM only covers a cold read.
                val mode by AppGraph.themeMode.collectAsState()
                PhoneUseTheme(isDark(mode ?: ThemeMode.SYSTEM)) { content() }
            }
        }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private fun withFlag(flags: Int, flag: Int, on: Boolean): Int = if (on) flags or flag else flags and flag.inv()

    private companion object {
        /** A run never holds the screen on longer than this, even if the overlay is never hidden. */
        const val TAG = "PhoneUse"
        const val APPLY_DELAY_MS = 32L
        /** The longest a gesture waits for the blocker to stop taking touches (a frame that never comes). */
        const val APPLIED_TIMEOUT_MS = 400L
        /** How long a touch mark stays on screen. */
        const val TOUCH_MARK_MS = 700L
        const val DOCK_BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        val NonCancellableMain = Dispatchers.Main + kotlinx.coroutines.NonCancellable
    }
}
