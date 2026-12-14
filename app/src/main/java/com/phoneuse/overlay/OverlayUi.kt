package com.phoneuse.overlay

import com.phoneuse.i18n.tr
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.screen.Bounds
import com.phoneuse.ui.chat.CardHeader
import com.phoneuse.ui.chat.ConfirmDetails
import com.phoneuse.ui.chat.OptionButtons
import com.phoneuse.ui.chat.confirmCopy
import com.phoneuse.ui.chat.look
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.ButtonPair
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.PlexSans
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.SendCircle
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.delay

/** The border glow and the status dot's halo follow the accent; the fading rings draw the accent lightened. */

private const val GLOW_STEPS = 24
private const val CORNER_DP = 36f
private const val EDGE_DP = 3f
private const val GLOW_DP = 26f

@Composable
fun BorderGlow(phase: AgentPhase) {
    val pulsing = phase == AgentPhase.THINKING
    // The animation exists only while THINKING; its value is read in the graphics layer (no recomposition).
    val animated: State<Float>? = if (pulsing) {
        rememberInfiniteTransition(label = "border").animateFloat(
            initialValue = 0.5f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
            label = "borderAlpha",
        )
    } else {
        null
    }
    val c = pu
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = animated?.value ?: 0.75f }
            .drawBehind { drawInnerGlow(c.accent, lerp(c.accent, Color.White, 0.35f)) },
    )
}

private fun DrawScope.drawInnerGlow(edgeColor: Color, softColor: Color) {
    val edge = EDGE_DP.dp.toPx()
    val glow = GLOW_DP.dp.toPx()
    val corner = CORNER_DP.dp.toPx()
    // Fading rings first (outermost = strongest), then the crisp edge on top.
    val stepPx = glow / GLOW_STEPS
    for (i in 0 until GLOW_STEPS) {
        val inset = edge + i * stepPx + stepPx / 2
        val falloff = 1f - i / GLOW_STEPS.toFloat()
        drawRoundRect(
            color = softColor.copy(alpha = 0.32f * falloff * falloff),
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2 * inset, size.height - 2 * inset),
            cornerRadius = CornerRadius((corner - inset).coerceAtLeast(0f)),
            style = Stroke(stepPx + 0.5f),
        )
    }
    drawRoundRect(
        color = edgeColor,
        topLeft = Offset(edge / 2, edge / 2),
        size = Size(size.width - edge, size.height - edge),
        cornerRadius = CornerRadius(corner),
        style = Stroke(edge),
    )
}

/** How wide the strip, its card and its toast grow before the text cuts off. */
internal val STRIP_MAX_WIDTH = 340.dp

/** How long a toast stays under the strip before it fades out. */
internal const val TOAST_MS = 2400L

private const val TOAST_FADE_MS = 200

private val STRIP_SHAPE = RoundedCornerShape(20.dp)
private val CARD_SHAPE = RoundedCornerShape(16.dp)
private val TOAST_SHAPE = RoundedCornerShape(14.dp)

/** The mark a toast wears: the run working, a result landed, or something to look at. */
fun toastMark(kind: ToastKind): String = when (kind) {
    ToastKind.WORK -> "⚙"
    ToastKind.GOOD -> "✓"
    ToastKind.WARN -> "⚠"
}

/** The strip's touch rule, the work view's: it takes a touch only inside its own bounds. */
fun hitStrip(area: Bounds?, x: Int, y: Int): Boolean = area?.containsPoint(x, y) == true

/**
 * The strip along the top of the screen while the agent works — it took the bottom dock's place (#B13): the
 * run's step and Stop, the card's buttons and an input when the run needs something, a ✎ that opens the steer
 * input any time the run is on, and the toast under it. The work screen below stays visible; only events
 * announce themselves.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StripContent(
    state: AgentUiState,
    draft: TextFieldValue,
    onDraftChange: (TextFieldValue) -> Unit,
    focusClears: Int,
    onStop: () -> Unit,
    onSubmit: (DockCard?) -> Boolean,
    onCardResult: (id: Long, result: String) -> Unit,
    onInputFocus: (Boolean) -> Unit,
    onVoice: () -> Unit = {},
    onMoveHandoff: () -> Unit = {},
    handoffSize: IntSize? = null,
    autoShow: Boolean = true,
    onAutoShow: (Boolean) -> Unit = {},
    /** The height of the strip's own part (step line and card), without the toast under it. */
    onBodyHeight: (Int) -> Unit = {},
) {
    val card = state.card
    val c = pu
    var wantKeyboard by remember { mutableStateOf(false) }
    var sendRefused by remember(draft.text) { mutableStateOf(false) }
    var steerOpened by remember { mutableStateOf(false) }
    val steerFocus = remember { FocusRequester() }
    val cardFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(wantKeyboard) {
        if (wantKeyboard) {
            delay(120) // the window must become focusable before the IME can attach
            keyboard?.show()
            wantKeyboard = false
        }
    }

    // The overlay asks for this before gestures and system keys so they reach the app, not the dock.
    LaunchedEffect(focusClears) {
        if (focusClears > 0) focusManager.clearFocus()
    }

    // Back or IME dismissal leaves the text field focused; drop focus so the dock gives the window focus back.
    val imeVisible = WindowInsets.isImeVisible
    var imeWasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeWasVisible && !imeVisible) focusManager.clearFocus()
        imeWasVisible = imeVisible
    }

    // The steer input opens focused: its own field takes the cursor and the keyboard with it.
    LaunchedEffect(steerOpened) {
        if (steerOpened) {
            onInputFocus(true)
            steerFocus.requestFocus()
            wantKeyboard = true
        }
    }

    // Text typed while a question card is open answers that card (with its id); otherwise it steers.
    fun send() {
        if (draft.text.isBlank()) return
        if (!onSubmit(state.card)) {
            sendRefused = true
            return
        }
        sendRefused = false
        steerOpened = false
        focusManager.clearFocus()
    }

    // The ✎: with a card up, its tap feeds the card's own field; otherwise it toggles the steer input.
    fun toggleSteer() {
        focusManager.clearFocus()
        steerOpened = steerInputAfterTap(steerOpened, card)
        if (card != null) {
            onInputFocus(true)
            cardFocus.requestFocus()
        }
    }

    Column(Modifier.widthIn(max = STRIP_MAX_WIDTH), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.onSizeChanged { onBodyHeight(it.height) }) {
            var opened by remember { mutableStateOf(false) }
            if (stripLive(state)) StripBar(state, opened, { opened = !opened }, steerOpened && card == null, { toggleSteer() }, onStop)
            if (opened) AutoShowToggle(autoShow, onAutoShow, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
            if (steerOpened && card == null && stripLive(state)) InputPill(
                draft = draft,
                onText = onDraftChange,
                placeholder = tr("Tell the run what to do now", "지금 할 일을 써 주세요"),
                stopInPill = false,
                onSend = { send() },
                onStop = onStop,
                onVoice = onVoice,
                focusRequester = steerFocus,
                onFocus = { focused ->
                    onInputFocus(focused)
                    if (focused) wantKeyboard = true
                },
            )
            if (card is DockCard.HandOff) {
                HandoffBar(
                    card = card,
                    availableSize = handoffSize,
                    onMove = onMoveHandoff,
                    onDone = { onCardResult(card.id, OverlayUserGate.HAND_OFF_DONE) },
                    onStop = onStop,
                )
            } else if (card != null) {
                val border = if (card is DockCard.Confirm) card.category.look(c).border else c.line
                Column(
                    Modifier
                        .fillMaxWidth()
                        .shadow(16.dp, CARD_SHAPE, ambientColor = Color(0x2E14161A), spotColor = Color(0x2E14161A))
                        .clip(CARD_SHAPE)
                        .background(c.surface)
                        .border(1.dp, border, CARD_SHAPE)
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CardBody(card) { result -> onCardResult(card.id, result) }
                    InputPill(
                        draft = draft,
                        onText = onDraftChange,
                        placeholder = if (card is DockCard.Ask) tr("You can type another answer", "다른 답을 써도 돼요")
                        else tr("Tell me if you want it different", "다르게 하려면 말해 주세요"),
                        stopInPill = true,
                        onSend = { send() },
                        onStop = onStop,
                        onVoice = onVoice,
                        focusRequester = cardFocus,
                        onFocus = { focused ->
                            onInputFocus(focused)
                            if (focused) wantKeyboard = true
                        },
                    )
                    if (sendRefused) {
                        Text(
                            tr("Still here. Send again when the task finishes", "입력창에 남아 있어요. 작업이 끝나면 다시 보내 주세요"),
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            fontSize = 13.sp, color = c.textSub,
                        )
                    }
                }
            }
        }
        ToastPill(state.toast)
    }
}

/**
 * The strip's one line: where the run is, the ✎ that opens the steer input, and Stop. Everything the run does
 * since toasts below it. Tapping the line opens the work view's switch, the one control the bottom dock used
 * to carry.
 */
@Composable
private fun StripBar(state: AgentUiState, opened: Boolean, onToggle: () -> Unit, steerOpen: Boolean, onSteerToggle: () -> Unit, onStop: () -> Unit) {
    val c = pu
    Row(
        Modifier
            .widthIn(max = STRIP_MAX_WIDTH)
            .shadow(12.dp, STRIP_SHAPE, ambientColor = Color(0x2E14161A), spotColor = Color(0x2E14161A))
            .clip(STRIP_SHAPE)
            .background(c.surface.copy(alpha = 0.96f))
            .border(1.dp, c.line, STRIP_SHAPE)
            .clickable(role = Role.Button, onClickLabel = tr("Show the work view switch", "작업 뷰 스위치"), onClick = onToggle)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusDot(state.phase == AgentPhase.THINKING || state.phase == AgentPhase.ACTING)
        Text(
            miniStepText(state.step, state.lines.lastOrNull()).ifBlank { phaseLabel(state.phase) },
            Modifier.weight(1f, fill = false),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (state.watching) WatchingChip()
        Icon(
            if (opened) PuIcons.ChevronUp else PuIcons.ChevronDown,
            null,
            tint = c.textSub,
            modifier = Modifier.size(16.dp),
        )
        SteerGlyph(
            steerOpen,
            if (state.card != null && state.card !is DockCard.HandOff) tr("Answer the card", "카드 답 입력")
            else tr("Steer the run", "끼어들기"),
            onSteerToggle,
        )
        StopChip(onStop)
    }
}

/** The ✎ that opens the steer input; [label] says where a tap goes — the card's answer, or the run. */
@Composable
internal fun SteerGlyph(opened: Boolean, label: String, onToggle: () -> Unit) {
    val c = pu
    Box(
        Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onToggle)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text("✎", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (opened) c.accentText else c.textSub)
    }
}

@Composable
private fun WatchingChip() {
    val c = pu
    Text(
        tr("Watching", "감독 중"),
        Modifier.clip(RoundedCornerShape(8.dp)).background(c.accentSoft).padding(horizontal = 6.dp, vertical = 2.dp),
        fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = c.accentText,
    )
}

/** The event toast under the strip: it fades in, stays [TOAST_MS], then fades out. */
@Composable
internal fun ToastPill(toast: RunToast?) {
    var shown by remember(toast) { mutableStateOf(toast != null) }
    LaunchedEffect(toast) { if (toast != null) { delay(TOAST_MS); shown = false } }
    AnimatedVisibility(shown, enter = fadeIn(tween(TOAST_FADE_MS)), exit = fadeOut(tween(TOAST_FADE_MS))) {
        toast?.let { ToastRow(it) }
    }
}

@Composable
private fun ToastRow(toast: RunToast) {
    val c = pu
    Row(
        Modifier
            .widthIn(max = STRIP_MAX_WIDTH)
            .shadow(10.dp, TOAST_SHAPE, ambientColor = Color(0x2E14161A), spotColor = Color(0x2E14161A))
            .clip(TOAST_SHAPE)
            .background(c.surface.copy(alpha = 0.96f))
            .border(1.dp, c.line, TOAST_SHAPE)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            toastMark(toast.kind),
            fontSize = 13.sp,
            color = when (toast.kind) {
                ToastKind.WORK -> c.text2
                ToastKind.GOOD -> c.success
                ToastKind.WARN -> c.danger
            },
        )
        Text(
            toast.text,
            Modifier.weight(1f, fill = false),
            fontSize = 13.sp,
            color = c.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun phaseLabel(phase: AgentPhase): String = when (phase) {
    AgentPhase.THINKING -> tr("Thinking", "생각 중")
    AgentPhase.ACTING -> tr("Operating the phone", "폰 조작 중")
    AgentPhase.WAITING_USER -> tr("Waiting for your answer", "답을 기다리는 중")
    AgentPhase.IDLE -> tr("Wrapping up", "정리 중")
}

@Composable
internal fun StopChip(onStop: () -> Unit) {
    val c = pu
    Row(
        Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(c.dangerSoft)
            .clickable(role = Role.Button, onClick = onStop)
            .padding(start = 12.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(c.danger))
        Spacer(Modifier.width(6.dp))
        Text(tr("Stop", "중단"), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = c.danger)
    }
}

/** A 9dp dot in the text colour with a soft blue halo that breathes while the agent works. */
@Composable
internal fun StatusDot(live: Boolean) {
    val halo: Float = if (live) {
        val t = rememberInfiniteTransition(label = "dot")
        val a by t.animateFloat(0.10f, 0.26f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "halo")
        a
    } else {
        0.16f
    }
    Box(Modifier.size(19.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(19.dp).clip(CircleShape).background(pu.accent.copy(alpha = halo)))
        Box(Modifier.size(9.dp).clip(CircleShape).background(pu.text))
    }
}

@Composable
internal fun LogLines(state: AgentUiState, max: Int = 3) {
    val c = pu
    val lines = state.lines.takeLast(max)
    if (lines.isEmpty()) return
    Column(Modifier.padding(horizontal = 4.dp)) {
        lines.forEachIndexed { i, line ->
            Text(
                line,
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
                color = if (i == lines.lastIndex) c.text else c.textSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun InputPill(
    draft: TextFieldValue,
    onText: (TextFieldValue) -> Unit,
    placeholder: String,
    stopInPill: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onFocus: (Boolean) -> Unit,
    onVoice: () -> Unit,
    focusRequester: FocusRequester,
) {
    val c = pu
    val text = draft.text
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(c.sunken)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp, top = 9.dp, bottom = 9.dp)) {
            if (text.isEmpty()) Text(placeholder, fontSize = 15.sp, color = c.textSub, maxLines = 1)
            BasicTextField(
                value = draft,
                onValueChange = onText,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocus(it.isFocused) }
                    .semantics { contentDescription = placeholder },
                singleLine = true,
                textStyle = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, color = c.text),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
            )
        }
        IconBtn(PuIcons.Mic, tr("Voice input", "음성 입력"), onClick = onVoice, tint = c.textSub, modifier = Modifier.size(48.dp))
        if (stopInPill && text.isBlank()) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(c.dangerSoft)
                    .clickable(role = Role.Button, onClick = onStop)
                    .semantics { contentDescription = tr("Stop", "중단") },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(11.dp).clip(RoundedCornerShape(2.dp)).background(c.danger))
            }
        } else {
            SendCircle(onSend, enabled = text.isNotBlank(), size = 40.dp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.CardBody(card: DockCard, onResult: (String) -> Unit) {
    val c = pu
    when (card) {
        is DockCard.Confirm -> {
            val look = card.category.look(c)
            val copy = confirmCopy(card.category, card.summary)
            CardHeader(look.icon, look.fg, look.soft, copy.kicker, copy.question)
            ConfirmDetails(copy)
            copy.note?.let { Text(it, fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub) }
            ButtonPair {
                PuButton(tr("Deny", "거부"), { onResult(OverlayUserGate.CONFIRM_NO) }, Modifier.weight(1f), ButtonKind.OUTLINE)
                PuButton(
                    copy.allowLabel,
                    { onResult(OverlayUserGate.CONFIRM_YES) },
                    Modifier.weight(1f),
                    if (look.danger) ButtonKind.DANGER else ButtonKind.PRIMARY,
                )
                // The switch's third way (§2): the agent steps aside and the user types it in; the card returns.
                PuButton(tr("Type it in", "직접입력"), { onResult(OverlayUserGate.CONFIRM_TAKEOVER) }, Modifier.weight(1f), ButtonKind.OUTLINE)
            }
        }
        is DockCard.Ask -> {
            CardHeader(PuIcons.Question, c.accentText, c.accentSoft, null, card.question)
            OptionButtons(card.options, onResult)
        }
        is DockCard.HandOff -> Unit // Uses the compact handoff bar in place of the dock.
    }
}
