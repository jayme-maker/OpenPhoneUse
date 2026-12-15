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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets as ComposeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.phoneuse.app.AppGraph
import com.phoneuse.app.ControlSpeed
import com.phoneuse.app.MiniPlacement
import com.phoneuse.app.MiniViewStore
import com.phoneuse.app.ThemeMode
import com.phoneuse.assist.AssistVoiceActivity
import com.phoneuse.assist.VoiceBridge
import com.phoneuse.i18n.tr
import com.phoneuse.screen.Bounds
import com.phoneuse.service.OverlayHooks
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.ui.chat.PanelDraft
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.PhoneUseTheme
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.isDark
import com.phoneuse.ui.theme.pu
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
 * Two accessibility-overlay windows (DESIGN §9, v0.20): the touch blocker and the bubble — a chat-style
 * window that is a one-line chip collapsed and the full detail (card, thumbnail, logs, result blocks, steer
 * input) expanded. The old strip/border/steer windows are gone; all mutations happen on the main thread.
 */
class OverlayManager(private val service: PhoneUseAccessibilityService) : OverlayHooks, CardSink {

    override val state = MutableStateFlow(AgentUiState())

    /** Bumped to ask the steer window to drop its text-field focus; BACK and friends reach the app with it. */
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
    private var blockerParams: WindowManager.LayoutParams? = null

    /** The work view (mini): a small translucent window over the others, see [addMiniView]. */
    private var mini: ComposeView? = null
    private var miniParams: WindowManager.LayoutParams? = null

    /**
     * The typing surface folded into the bubble window: while [steerOpen] the bubble drops FLAG_NOT_FOCUSABLE
     * so the IME rides it, and the agent's gestures starting on it are cancelled — the field survives the run.
     */
    private var steerOpen by mutableStateOf(false)

    /** Where the work view was left, without the strip's height; [applyMiniOffset] adds that back. */
    private var miniBaseY = 0
    private var miniPassDepth = 0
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
    private var handoffId: Long? = null
    private var handoffAtBottom = false
    private var movedFrom: Bounds? = null
    private var handoffWindows = HandoffWindows()

    /** The strip's last (phase, card): the flags below are applied when either changes. */
    private var passDepth = 0
    private var captureDepth = 0

    /** While the voice sheet is up for the card's 🎤: the strip hides and touches pass to it. */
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
     * MIUI can let the target app's SurfaceView (map, camera, video) rise above this accessibility overlay
     * (the bubble's mObscured goes true in dumpsys and the bubble visibly blinks out). Re-asserting the
     * windows' place on top periodically is the cheap countermeasure; updateViewLayout restamps our own
     * windows-changed, which only suppresses app window events for 150ms after each pass.
     */
    private val zOrderKeeper = object : Runnable {
        override fun run() {
            if (!shown) return
            blocker?.let { v -> blockerParams?.let { p -> v.bringToFront(); update(v, p) } }
            mini?.let { v -> miniParams?.let { p -> v.bringToFront(); update(v, p) } }
            main.postDelayed(this, ZORDER_RECHECK_MS)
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

        panelDraft = PanelDraft(conversationId)
        addMiniView()

        displayManager.registerDisplayListener(displayListener, main)
        main.removeCallbacks(zOrderKeeper)
        main.postDelayed(zOrderKeeper, ZORDER_RECHECK_MS)
        applyState()
    }

    /** The display's top edge below the status bar and cutout, in display pixels. */
    private fun topInset(): Int {
        val m = wm.currentWindowMetrics
        val insets = m.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        return m.bounds.top + insets.top
    }

    /**
     * The work view: one small translucent window over the others, showing the step, the card's switch bar,
     * a thumbnail of the last screen and the progress. Touch rule of the border layer: it takes touches only
     * inside its own bounds. Its header drags it anywhere on the display, and where it was left is remembered.
     */
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    private fun addMiniView() {
        val place = miniStore.placement.value
        val mp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            STRIP_BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = place?.x ?: 0
            y = (place?.y ?: 0)
            title = "PhoneUse bubble"
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        miniExpanded = false
        miniFolded = false
        miniPlacedOnce = false
        miniBaseY = place?.y ?: 0
        val view = composeView {
            val s by state.collectAsState()
            val auto by miniStore.autoShow.collectAsState()
            val remembered by miniStore.placement.collectAsState()
            val shot by shots.collectAsState()
            val speed by settings.controlSpeed.collectAsState(ControlSpeed.NORMAL)
            val handoff = s.card as? DockCard.HandOff
            SideEffect { setHandoff(handoff?.id) }
            val density = LocalDensity.current
            val sizeLimit = remembered?.width?.takeIf { it > 0 }?.let { (it / density.density).dp } ?: MINI_MAX_WIDTH
            SideEffect { if (miniAutoShow != auto) { miniAutoShow = auto; applyState() } }
            SideEffect { remembered?.let { applyMiniPlacement(it) } }
            // The thumbnail follows the run's own cycle: one shot per step, through the overlay's own hiding.
            LaunchedEffect(s.phase, s.step?.label, s.lines.lastOrNull(), miniExpanded) {
                val visible = !miniWindowHidden(miniAutoShow, listening, miniFolded)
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
                onRetry = { label -> steerWithToast(tr("Try it again", "다시 시도해 줘") + ": $label") },
                steerOpen = steerOpen,
                onSteerToggle = { setSteer(it) },
                onMoveHandoff = {
                    if (handoff != null && state.value.card == handoff) moveHandoff()
                },
                steerContent = {
                    // The typing surface, inside the expanded bubble (folded here with the bubble itself).
                    val draft = panelDraft
                    if (draft != null) {
                        val steerFocus = remember { FocusRequester() }
                        var wantKeyboard by remember { mutableStateOf(false) }
                        var refused by remember(draft.value.text) { mutableStateOf(false) }
                        val focusManager = LocalFocusManager.current
                        val keyboard = LocalSoftwareKeyboardController.current
                        LaunchedEffect(wantKeyboard) {
                            if (wantKeyboard) {
                                delay(120) // the field must hold focus before the IME attaches
                                keyboard?.show()
                                wantKeyboard = false
                            }
                        }
                        LaunchedEffect(steerOpen) {
                            if (steerOpen) {
                                steerFocus.requestFocus()
                                wantKeyboard = true
                            } else {
                                focusManager.clearFocus()
                                keyboard?.hide()
                            }
                        }
                        val clears by focusClears.collectAsState()
                        LaunchedEffect(clears) { if (clears > 0 && steerOpen) focusManager.clearFocus() }
                        val imeVisible = ComposeWindowInsets.isImeVisible
                        var imeWasVisible by remember { mutableStateOf(false) }
                        LaunchedEffect(imeVisible) {
                            if (imeWasVisible && !imeVisible) focusManager.clearFocus()
                            imeWasVisible = imeVisible
                        }
                        InputPill(
                            draft = draft.value,
                            onText = { draft.value = it },
                            placeholder = steerPlaceholder(s.card),
                            stopInPill = false,
                            onSend = {
                                val text = draft.value.text
                                when {
                                    text.isBlank() -> Unit
                                    sendDock(s.card) -> {
                                        setSteer(false)
                                        state.update { it.withToast(ToastKind.GOOD, tr("Passed on", "전달됨") + ": " + text.take(20)) }
                                    }
                                    else -> refused = true
                                }
                            },
                            onStop = { onStop() },
                            onVoice = { startVoice(draft::appendSpeech) },
                            focusRequester = steerFocus,
                            onFocus = { focused -> if (focused) wantKeyboard = true },
                        )
                        if (refused) {
                            Text(
                                tr("Still here. Send again when the task finishes", "입력창에 남아 있어요. 작업이 끝나면 다시 보내 주세요"),
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                fontSize = 12.5.sp, color = pu.textSub,
                            )
                        }
                    }
                },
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

    /** The first spot with nothing remembered: the top-right corner, below the strip. */
    private fun placeMiniAtTopRight(v: View) {
        val p = miniParams ?: return
        val m = wm.currentWindowMetrics
        val insets = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val margin = (12 * service.resources.displayMetrics.density).roundToInt()
        p.x = (m.bounds.width() - insets.right - v.width - margin).coerceAtLeast(0)
        miniBaseY = topInset() + margin
        p.y = miniBaseY
        update(v, p)
    }

    /** Main thread. Moves the work view by a drag's pixels, kept on the display. */
    private fun moveMini(dx: Float, dy: Float) = onMain {
        val v = mini ?: return@onMain
        val p = miniParams ?: return@onMain
        val (nx, ny) = clampMini(p.x + dx.roundToInt(), p.y + dy.roundToInt(), v.width, v.height, displayArea())
        if (p.x != nx || p.y != ny) {
            p.x = nx
            p.y = ny
            miniBaseY = ny
            update(v, p)
        }
    }

    /** Remembers where and how wide the work view was left, when that differs from what is stored. */
    private fun saveMiniPlacement() = onMain {
        val v = mini ?: return@onMain
        val p = miniParams ?: return@onMain
        val base = MiniPlacement(p.x, p.y, v.width)
        if (miniStore.placement.value == base) return@onMain
        miniStore.savePlacement(base.x, base.y, base.width)
    }

    /** Applies a remembered spot; skipped while the view is expanded across the screen. */
    private fun applyMiniPlacement(place: MiniPlacement) = onMain {
        val v = mini ?: return@onMain
        val p = miniParams ?: return@onMain
        if (miniExpanded || (p.x == place.x && p.y == place.y)) return@onMain
        p.x = place.x
        p.y = place.y
        miniBaseY = place.y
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
        if (miniWindowHidden(miniAutoShow, listening, miniFolded)) return false
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return hitMini(Bounds(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height), x, y)
    }

    /** Whether an agent gesture starts on the bubble while the owner types in it (then it is cancelled). */
    private fun isInSteer(x: Int, y: Int): Boolean {
        if (!steerOpen) return false
        return isInMini(x, y)
    }

    /** Whether a touch starts on the keyboard the steer window opened (then a tap would type into its draft). */
    private fun inIme(y: Int): Boolean {
        val m = wm.currentWindowMetrics
        // The IME's maximum-insets query throws on some devices while the keyboard is closed; closed means no band.
        val ime = runCatching { m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.ime()).bottom }.getOrDefault(0)
        return inImeBand(steerOpen, y, m.bounds.bottom, ime)
    }

    fun hide() = onMain {
        if (!shown) return@onMain
        shown = false
        main.removeCallbacks(zOrderKeeper)
        displayManager.unregisterDisplayListener(displayListener)
        for (v in listOfNotNull(blocker, mini)) runCatching { wm.removeView(v) }
        blocker = null
        mini = null
        blockerParams = null
        miniParams = null
        miniBaseY = 0
        miniPassDepth = 0
        shots.value = null
        steerOpen = false
        voiceRequest?.let(VoiceBridge::interrupt)
        voiceRequest = null
        panelDraft?.close()
        panelDraft = null
        handoffId = null
        handoffWindows = HandoffWindows()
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
        var hidesMini = false
        var cancels = false
        var entered = false
        try {
            // Not cancellable: the increment and the finally below must stay balanced.
            withContext(NonCancellableMain) {
                cancels = starts.any { (x, y) -> isInSteer(x, y) || inIme(y) }
                if (!cancels) {
                    hidesMini = starts.any { (x, y) -> isInMini(x, y) }
                    passDepth++
                    if (hidesMini) miniPassDepth++
                    entered = true
                    applyState() // no-ops unless this depth flip actually changed a window's flags
                }
            }
            // A touch starting on the steer window or on its keyboard is the owner's: the gesture dies here
            // instead of pressing the window's keys or typing into the draft. Callers unwrap dispatch's own
            // Boolean, so the stand-in says the gesture never landed.
            if (cancels) return skipped()
            awaitBlockerApplied(alsoMini = hidesMini)
            return block()
        } finally {
            if (entered) {
                withContext(NonCancellableMain) {
                    passDepth = (passDepth - 1).coerceAtLeast(0)
                    if (hidesMini) miniPassDepth = (miniPassDepth - 1).coerceAtLeast(0)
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
            // The bubble must be gone from the screen, not just marked hidden: wait for its next frame.
            awaitFramesCommitted(listOfNotNull(mini))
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
    private suspend fun awaitBlockerApplied(alsoMini: Boolean = false) {
        // A tap under the bubble (a top bar's back arrow) also waits for it to stop taking touches; waiting for
        // the blocker alone let the gesture land on the bubble and vanish while reporting OK.
        awaitFramesCommitted(listOfNotNull(blocker, mini.takeIf { alsoMini }))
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

    override fun showTouch(x: Int, y: Int, x2: Int?, y2: Int?, long: Boolean) {
        onMain {
            if (!shown) return@onMain
            // No fullscreen touch marks any more (the border layer is gone); the thumbnail's dot keeps the spot.
            state.update { it.copy(touch = x to y) }
        }
    }

    override suspend fun miniScreenBounds(): Rect? {
        if (!shown) return null
        return withContext(NonCancellableMain) {
            val v = mini ?: return@withContext null
            if (!v.isAttachedToWindow || v.visibility != View.VISIBLE || v.width <= 0 || v.height <= 0) return@withContext null
            if (miniWindowHidden(miniAutoShow, listening, miniFolded)) return@withContext null
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
        }
    }

    override suspend fun releaseInputFocus() {
        if (!shown) return
        withContext(NonCancellableMain) { dropInputFocus() }
        delay(APPLY_DELAY_MS) // the blur and the IME's close reach the screen before the action goes out
    }

    /** Main thread. Asks the steer window to drop its field's focus, so BACK and friends reach the app, not it. */
    private fun dropInputFocus() {
        focusClears.value++
    }

    /** ✎ toggles the input inside the expanded bubble; opening it expands the bubble and drops its
     *  NOT_FOCUSABLE flag so the IME rides this window. Size, position and flags land in ONE
     *  updateViewLayout (no intermediate state reaches the screen), under a 150ms alpha fade. */
    private fun setSteer(open: Boolean) = onMain {
        steerOpen = open
        if (open) miniExpanded = true
        val v = mini
        val p = miniParams
        if (v == null || p == null) {
            applyState()
            return@onMain
        }
        val hidden = miniWindowHidden(miniAutoShow, listening, miniFolded)
        val layout = steerLayout(p.width, p.x, p.flags, open, hidden)
        if (layout.width == p.width && layout.x == p.x && layout.flags == p.flags) return@onMain
        p.width = layout.width
        p.x = layout.x
        p.flags = layout.flags
        val target = if (captureDepth > 0 || hidden) 0f else 1f
        v.animate().cancel()
        v.alpha = 0f
        update(v, p)
        v.animate().alpha(target).setDuration(STEER_FADE_MS).start()
    }

    /** The steer path with its confirmation toast; the window's send and the retry chip both go through it. */
    private fun steerWithToast(text: String): Boolean {
        val ok = onSteer(text)
        if (ok) state.update { it.withToast(ToastKind.GOOD, tr("Passed on", "전달됨") + ": " + text.take(20)) }
        return ok
    }

    /** One send for the window: the shared draft answers the displayed card or steers the run. */
    private fun sendDock(card: DockCard?): Boolean {
        val d = panelDraft ?: return false
        return shown && !closing && card == state.value.card && d.submit { text -> submitDockText(card, text, onCardResult) { t -> steerWithToast(t) } }
    }

    private fun setHandoff(id: Long?) {
        if (!shown || handoffId == id) return
        handoffId = id
        handoffAtBottom = false
        movedFrom = null
        handoffWindows = HandoffWindows()
        if (id != null) {
            dropInputFocus() // the owner drives the phone now: the bubble's field gives the keys back
            service.refreshIgnoredWindows()
            miniExpanded = true
            applyMiniSize(true)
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
        val v = mini ?: return
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        // Even a control absent from the tree can be reached by vacating the current touch region.
        positionHandoff(moveFrom = Bounds(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height))
    }

    private fun positionHandoff(moveFrom: Bounds? = null) {
        if (handoffId == null) return
        val v = mini ?: return
        val p = miniParams ?: return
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

    /** Recomputes flags and visibility of all windows from the current counters. Main thread only.
     *  A window whose flags did not change is not re-laid out: updateViewLayout re-registers the window
     *  and visibly flickers, so re-applying identical state (e.g. passDepth 1→2) is a no-op. Every other
     *  mutator (size, position) updates its own window, so nothing pending is lost by skipping. */
    private fun applyState() {
        if (!shown) return
        blocker?.let { v ->
            val p = blockerParams ?: return@let
            val flags = blockerFlags(p.flags, blockerTouchable(blocking, passDepth, listening))
            if (flags != p.flags) {
                p.flags = flags
                update(v, p)
            }
        }
        mini?.let { v ->
            val p = miniParams ?: return@let
            val hidden = miniWindowHidden(miniAutoShow, listening, miniFolded)
            // While the owner types, the bubble is the one focusable window: the IME rides it (see [setSteer]).
            val flags = miniFlags(p.flags, hidden || miniPassDepth > 0, steerOpen)
            val changed = flags != p.flags
            p.flags = flags
            // The same alpha rule: a hidden work view still commits frames, and a capture never sees it.
            v.animate().cancel()
            v.alpha = if (captureDepth > 0 || hidden) 0f else 1f
            if (changed) update(v, p)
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
        mini?.let { v ->
            miniParams?.let { p ->
                val (nx, ny) = clampMini(p.x, miniBaseY, v.width, v.height, displayArea())
                miniBaseY = ny
                p.x = nx
                p.y = ny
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
            title = "PhoneUse blocker"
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

    /** The stand-in for a cancelled gesture: every caller of [passThrough] unwraps [Boolean], dispatch's own type. */
    @Suppress("UNCHECKED_CAST")
    private fun <T> skipped(): T = false as T

    private companion object {
        /** A run never holds the screen on longer than this, even if the overlay is never hidden. */
        const val TAG = "PhoneUse"
        const val APPLY_DELAY_MS = 32L
        /** How often the overlay windows re-assert their place on top (see [zOrderKeeper]). */
        const val ZORDER_RECHECK_MS = 700L
        /** The longest a gesture waits for the blocker to stop taking touches (a frame that never comes). */
        const val APPLIED_TIMEOUT_MS = 400L
        /** How long a touch mark stays on screen. */
        const val TOUCH_MARK_MS = 700L
        /** The ✎ toggle's alpha fade: the combined resize lands while the bubble is briefly transparent. */
        const val STEER_FADE_MS = 150L
        /** The gap between the status bar and the strip. */
        const val STRIP_MARGIN_DP = 8
        const val STRIP_BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        val NonCancellableMain = Dispatchers.Main + kotlinx.coroutines.NonCancellable
    }
}

internal fun withFlag(flags: Int, flag: Int, on: Boolean): Int = if (on) flags or flag else flags and flag.inv()

/** Whether the blocker takes touches: only while blocking, not inside a passing gesture, not listening. */
internal fun blockerTouchable(blocking: Boolean, passDepth: Int, listening: Boolean): Boolean =
    blocking && passDepth == 0 && !listening

internal fun blockerFlags(cur: Int, touchable: Boolean): Int =
    withFlag(cur, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, !touchable)

/** The bubble's flags in one step: untouchable while hidden, focusable only while the owner types in it. */
internal fun miniFlags(cur: Int, hidden: Boolean, steerOpen: Boolean): Int =
    withFlag(
        withFlag(cur, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, hidden),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, !steerOpen,
    )

/** The bubble's size/position/flags after a ✎ toggle, as one unit (see OverlayManager.setSteer). Opening
 *  spans the screen from its left edge; closing keeps the size and only restores the focusable flag. */
internal data class SteerLayout(val width: Int, val x: Int, val flags: Int)

internal fun steerLayout(curWidth: Int, curX: Int, curFlags: Int, open: Boolean, hidden: Boolean): SteerLayout =
    SteerLayout(
        width = if (open) WindowManager.LayoutParams.MATCH_PARENT else curWidth,
        x = if (open) 0 else curX,
        flags = miniFlags(curFlags, hidden, open),
    )
