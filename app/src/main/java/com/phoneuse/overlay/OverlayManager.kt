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
import com.phoneuse.app.Source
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
 * Five accessibility-overlay windows: touch blocker, border glow, the top strip (progress, card, toast), the
 * work view and the steer window. All window mutations happen on the main thread.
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
    private var border: ComposeView? = null
    private var strip: ComposeView? = null
    private var blockerParams: WindowManager.LayoutParams? = null
    private var borderParams: WindowManager.LayoutParams? = null
    private var stripParams: WindowManager.LayoutParams? = null

    /** The work view (mini): a small translucent window over the others, see [addMiniView]. */
    private var mini: ComposeView? = null
    private var miniParams: WindowManager.LayoutParams? = null

    /**
     * The steer window: the owner's one typing surface, under the strip and the only window that keeps focus.
     * The agent's gestures never touch it — a tap starting on it or on its keyboard is cancelled — so the
     * field and the IME survive the whole run. See [addSteerWindow].
     */
    private var steer: ComposeView? = null
    private var steerParams: WindowManager.LayoutParams? = null
    private var steerOpen by mutableStateOf(false)

    /** Where the work view was left, without the strip's height; [applyMiniOffset] adds that back. */
    private var miniBaseY = 0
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
    private var handoffId: Long? = null
    private var handoffAtBottom = false
    private var movedFrom: Bounds? = null
    private var handoffWindows = HandoffWindows()
    private var handoffSize by mutableStateOf<IntSize?>(null)

    /** The strip's last (phase, card): the flags below are applied when either changes. */
    private var stripKey: Pair<AgentPhase, DockCard?>? = null
    private var passDepth = 0
    private var stripHideDepth = 0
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

        val sp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            STRIP_BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Placed under the status bar by hand ([positionStrip]); fitting insets would fight that.
            fitInsetsTypes = 0
            title = "PhoneUse strip"
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            @Suppress("DEPRECATION") // the replacement (setFitInsetsTypes) does not cover IME resizing on API 30
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        val draft = PanelDraft(conversationId)
        panelDraft = draft
        val stripView = composeView {
            val s by state.collectAsState()
            val auto by miniStore.autoShow.collectAsState()
            val handoff = s.card as? DockCard.HandOff
            SideEffect { setHandoff(handoff?.id) }
            // The strip's flags follow the run: its step line is up while the run is on and not in the user's hands.
            SideEffect { val k = s.phase to s.card; if (k != stripKey) { stripKey = k; applyState() } }
            StripContent(
                state = s,
                steerOpen = steerOpen,
                onSteerToggle = { setSteer(it) },
                onStop = { onStop() },
                onCardResult = { id, result -> onCardResult(id, result) },
                onMoveHandoff = {
                    if (handoff != null && state.value.card == handoff) moveHandoff()
                },
                handoffSize = handoffSize,
                autoShow = auto,
                onAutoShow = { miniStore.setAutoShow(it) },
                onBodyHeight = { h -> if (h != stripBodyHeight) { stripBodyHeight = h; applyMiniOffset() } },
            )
        }
        wm.addView(stripView, sp)
        strip = stripView
        stripParams = sp
        positionStrip()
        stripView.addOnLayoutChangeListener { v, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) {
                positionStrip()
                positionHandoff()
                applyMiniOffset()
            }
        }
        addMiniView()
        addSteerWindow(draft)

        displayManager.registerDisplayListener(displayListener, main)
        applyState()
    }

    /** Main thread. Puts the strip under the status bar; while the user drives, [positionHandoff] owns the spot. */
    private fun positionStrip() = onMain {
        val v = strip ?: return@onMain
        val p = stripParams ?: return@onMain
        if (handoffId != null) return@onMain
        val density = service.resources.displayMetrics.density
        val y = topInset() + (STRIP_MARGIN_DP * density).roundToInt()
        if (p.y != y) {
            p.y = y
            update(v, p)
        }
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
     * How tall the strip's own part is (step line and card), reported by [StripContent]; the toast hangs below.
     * shortcut: it lands a frame after the strip draws, so the work view follows one frame late; read the height
     * off the window instead if a visible jump ever shows.
     */
    private var stripBodyHeight = 0

    /** Keeps the work view and the steer window below the strip, however tall the strip has become. */
    private fun applyMiniOffset() = onMain {
        mini?.let { v ->
            val p = miniParams ?: return@let
            val y = miniBaseY + stripBodyHeight
            if (p.y != y) {
                p.y = y
                update(v, p)
            }
        }
        positionSteer()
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
            STRIP_BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = place?.x ?: 0
            y = (place?.y ?: 0) + stripBodyHeight
            title = "PhoneUse mini view"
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
                onRetry = { label -> steerWithToast(tr("Try it again", "다시 시도해 줘") + ": $label") },
                steerOpen = steerOpen,
                onSteerToggle = { setSteer(it) },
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

    /**
     * The steer window: the owner's typing surface under the strip, opened by the ✎ and folded by its ✕ or a
     * send. The one window without FLAG_NOT_FOCUSABLE — the IME rides it, and the agent's gestures pass it by
     * or are cancelled on it ([passThrough]), so what is typed survives the whole run.
     */
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    private fun addSteerWindow(draft: PanelDraft) {
        val sp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            STRIP_BASE_FLAGS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Placed under the strip by hand ([positionSteer]); fitting insets would fight that.
            fitInsetsTypes = 0
            title = "PhoneUse steer"
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            @Suppress("DEPRECATION") // the replacement (setFitInsetsTypes) does not cover IME resizing on API 30
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        val view = composeView {
            val s by state.collectAsState()
            val open = steerOpen
            val clears by focusClears.collectAsState()
            val c = pu
            val shape = RoundedCornerShape(16.dp)
            val focusManager = LocalFocusManager.current
            val keyboard = LocalSoftwareKeyboardController.current
            val steerFocus = remember { FocusRequester() }
            var wantKeyboard by remember { mutableStateOf(false) }
            var refused by remember(draft.value.text) { mutableStateOf(false) }
            LaunchedEffect(wantKeyboard) {
                if (wantKeyboard) {
                    delay(120) // the field must hold focus before the IME attaches
                    keyboard?.show()
                    wantKeyboard = false
                }
            }
            // The window opens with the cursor and the keyboard; folding gives the phone its keys back.
            LaunchedEffect(open) {
                if (open) {
                    steerFocus.requestFocus()
                    wantKeyboard = true
                } else {
                    focusManager.clearFocus()
                    keyboard?.hide()
                }
            }
            // BACK and the run's global actions blur the field (see releaseInputFocus); a tap on the field resumes.
            LaunchedEffect(clears) { if (clears > 0 && open) focusManager.clearFocus() }
            // Back or IME dismissal leaves the field focused; drop focus so the phone gets its keys back.
            val imeVisible = ComposeWindowInsets.isImeVisible
            var imeWasVisible by remember { mutableStateOf(false) }
            LaunchedEffect(imeVisible) {
                if (imeWasVisible && !imeVisible) focusManager.clearFocus()
                imeWasVisible = imeVisible
            }
            Column(
                Modifier
                    .widthIn(max = STRIP_MAX_WIDTH)
                    .shadow(14.dp, shape, ambientColor = Color(0x2E14161A), spotColor = Color(0x2E14161A))
                    .clip(shape)
                    .background(c.surface)
                    .border(1.dp, c.line, shape)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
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
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (refused) {
                        Text(
                            tr("Still here. Send again when the task finishes", "입력창에 남아 있어요. 작업이 끝나면 다시 보내 주세요"),
                            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                            fontSize = 12.5.sp, color = c.textSub,
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    IconBtn(PuIcons.Close, tr("Close the input", "입력 접기"), { setSteer(false) }, Modifier.size(32.dp), tint = c.textSub, iconSize = 15.dp)
                }
            }
        }
        wm.addView(view, sp)
        steer = view
        steerParams = sp
        positionSteer()
    }

    /** Main thread. Puts the steer window under the strip's body, wherever the strip sits. */
    private fun positionSteer() = onMain {
        val v = steer ?: return@onMain
        val p = steerParams ?: return@onMain
        val sp = stripParams ?: return@onMain
        val y = sp.y + stripBodyHeight
        if (p.y != y) {
            p.y = y
            update(v, p)
        }
    }

    /** The first spot with nothing remembered: the top-right corner, below the strip. */
    private fun placeMiniAtTopRight(v: View) {
        val p = miniParams ?: return
        val m = wm.currentWindowMetrics
        val insets = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val margin = (12 * service.resources.displayMetrics.density).roundToInt()
        p.x = (m.bounds.width() - insets.right - v.width - margin).coerceAtLeast(0)
        miniBaseY = topInset() + margin
        p.y = miniBaseY + stripBodyHeight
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
            miniBaseY = ny - stripBodyHeight
            update(v, p)
        }
    }

    /** Remembers where and how wide the work view was left, when that differs from what is stored. */
    private fun saveMiniPlacement() = onMain {
        val v = mini ?: return@onMain
        val p = miniParams ?: return@onMain
        val base = MiniPlacement(p.x, p.y - stripBodyHeight, v.width)
        if (miniStore.placement.value == base) return@onMain
        miniStore.savePlacement(base.x, base.y, base.width)
    }

    /** Applies a remembered spot; skipped while the view is expanded across the screen. */
    private fun applyMiniPlacement(place: MiniPlacement) = onMain {
        val v = mini ?: return@onMain
        val p = miniParams ?: return@onMain
        if (miniExpanded || (p.x == place.x && p.y == place.y + stripBodyHeight)) return@onMain
        p.x = place.x
        p.y = place.y + stripBodyHeight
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
        if (miniWindowHidden(miniAutoShow, miniHideDepth, listening, miniFolded)) return false
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return hitMini(Bounds(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height), x, y)
    }

    /** Whether an agent gesture starts under the steer window (then it is cancelled — the owner is typing there). */
    private fun isInSteer(x: Int, y: Int): Boolean {
        val v = steer ?: return false
        if (!steerOpen || v.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return hitStrip(Bounds(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height), x, y)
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
        displayManager.unregisterDisplayListener(displayListener)
        for (v in listOfNotNull(strip, border, blocker, mini, steer)) runCatching { wm.removeView(v) }
        strip = null
        border = null
        blocker = null
        mini = null
        steer = null
        blockerParams = null
        borderParams = null
        stripParams = null
        miniParams = null
        steerParams = null
        miniBaseY = 0
        miniHideDepth = 0
        stripHideDepth = 0
        stripBodyHeight = 0
        stripKey = null
        shots.value = null
        steerOpen = false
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
        var hidesStrip = false
        var hidesMini = false
        var cancels = false
        var entered = false
        try {
            // Not cancellable: the increment and the finally below must stay balanced.
            withContext(NonCancellableMain) {
                cancels = starts.any { (x, y) -> isInSteer(x, y) || inIme(y) }
                if (!cancels) {
                    hidesStrip = starts.any { (x, y) -> isInStrip(x, y) }
                    hidesMini = starts.any { (x, y) -> isInMini(x, y) }
                    passDepth++
                    if (hidesStrip) stripHideDepth++
                    if (hidesMini) miniHideDepth++
                    entered = true
                    applyState()
                }
            }
            // A touch starting on the steer window or on its keyboard is the owner's: the gesture dies here
            // instead of pressing the window's keys or typing into the draft. Callers unwrap dispatch's own
            // Boolean, so the stand-in says the gesture never landed.
            if (cancels) return skipped()
            awaitBlockerApplied(alsoStrip = hidesStrip, alsoMini = hidesMini)
            return block()
        } finally {
            if (entered) {
                withContext(NonCancellableMain) {
                    passDepth = (passDepth - 1).coerceAtLeast(0)
                    if (hidesStrip) stripHideDepth = (stripHideDepth - 1).coerceAtLeast(0)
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
            // The strip and glow must be gone from the screen, not just marked hidden: wait for their next frame.
            awaitFramesCommitted(listOfNotNull(strip, border, mini, steer.takeIf { steerOpen }))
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
    private suspend fun awaitBlockerApplied(alsoStrip: Boolean = false, alsoMini: Boolean = false) {
        // A tap under the strip (a top bar's back arrow) also waits for it to stop taking touches; waiting for
        // the blocker alone let the gesture land on the strip and vanish while reporting OK.
        awaitFramesCommitted(listOfNotNull(blocker, strip.takeIf { alsoStrip }, mini.takeIf { alsoMini }))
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
        withContext(NonCancellableMain) { dropInputFocus() }
        delay(APPLY_DELAY_MS) // the blur and the IME's close reach the screen before the action goes out
    }

    /** Main thread. Asks the steer window to drop its field's focus, so BACK and friends reach the app, not it. */
    private fun dropInputFocus() {
        focusClears.value++
    }

    /** ✎ or the window's ✕: the window shows with the cursor and the IME; folding gives the phone its keys back. */
    private fun setSteer(open: Boolean) = onMain {
        steerOpen = open
        if (open) positionSteer()
        applyState()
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

    /** Whether an agent gesture starts under the strip (then it stops taking touches for its duration). */
    private fun isInStrip(x: Int, y: Int): Boolean {
        val s = strip ?: return false
        if (s.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        s.getLocationOnScreen(loc)
        return hitStrip(Bounds(loc[0], loc[1], loc[0] + s.width, loc[1] + s.height), x, y)
    }

    private fun setHandoff(id: Long?) {
        if (!shown || handoffId == id) return
        handoffId = id
        handoffAtBottom = false
        movedFrom = null
        handoffWindows = HandoffWindows()
        handoffSize = null
        if (id != null) {
            dropInputFocus() // the owner drives the phone now: the window's field gives the keys back
            service.refreshIgnoredWindows()
            positionHandoff()
        } else {
            positionStrip()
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
        val v = strip ?: return
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        // Even a control absent from the tree can be reached by vacating the current touch region.
        positionHandoff(moveFrom = Bounds(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height))
    }

    private fun positionHandoff(moveFrom: Bounds? = null) {
        if (handoffId == null) return
        val v = strip ?: return
        val p = stripParams ?: return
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
            usable, v.width, stripBodyHeight, avoid, handoffAtBottom, containers, clearance = (8 * density).roundToInt(),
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
        strip?.let { v ->
            val p = stripParams ?: return@let
            // The step line is up while the run is on; the card's buttons are always worth a touch.
            val live = stripLive(state.value)
            val hidden = stripHideDepth > 0 || (!live && state.value.card == null)
            p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, hidden)
            // Hidden by alpha, not visibility, like the border: it keeps drawing, so its frame commit comes promptly.
            v.alpha = if (captureDepth > 0 || stripHideDepth > 0 || listening) 0f else 1f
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
        steer?.let { v ->
            val p = steerParams ?: return@let
            // The one window that stays focusable: the IME rides it through the whole run. Gone or untouchable
            // while folded; alpha-hid like the strip, so a capture never sees what the owner typed.
            p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, !steerOpen)
            v.visibility = if (steerOpen) View.VISIBLE else View.GONE
            v.alpha = if (captureDepth > 0) 0f else 1f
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
        positionStrip()
        positionHandoff()
        blocker?.let { v -> blockerParams?.let { update(v, it) } }
        border?.let { v -> borderParams?.let { update(v, it) } }
        strip?.let { v -> stripParams?.let { update(v, it) } }
        mini?.let { v ->
            miniParams?.let { p ->
                val (nx, ny) = clampMini(p.x, miniBaseY, v.width, v.height, displayArea())
                miniBaseY = ny
                p.x = nx
                p.y = ny + stripBodyHeight
                update(v, p)
            }
        }
        positionSteer()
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

    /** The stand-in for a cancelled gesture: every caller of [passThrough] unwraps [Boolean], dispatch's own type. */
    @Suppress("UNCHECKED_CAST")
    private fun <T> skipped(): T = false as T

    private companion object {
        /** A run never holds the screen on longer than this, even if the overlay is never hidden. */
        const val TAG = "PhoneUse"
        const val APPLY_DELAY_MS = 32L
        /** The longest a gesture waits for the blocker to stop taking touches (a frame that never comes). */
        const val APPLIED_TIMEOUT_MS = 400L
        /** How long a touch mark stays on screen. */
        const val TOUCH_MARK_MS = 700L
        /** The gap between the status bar and the strip. */
        const val STRIP_MARGIN_DP = 8
        const val STRIP_BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        val NonCancellableMain = Dispatchers.Main + kotlinx.coroutines.NonCancellable
    }
}
