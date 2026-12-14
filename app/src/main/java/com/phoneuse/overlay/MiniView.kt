package com.phoneuse.overlay

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.ControlSpeed
import com.phoneuse.files.ImageDownscaler
import com.phoneuse.i18n.tr
import com.phoneuse.screen.Bounds
import com.phoneuse.ui.chat.CardHeader
import com.phoneuse.ui.chat.ConfirmDetails
import com.phoneuse.ui.chat.OptionButtons
import com.phoneuse.ui.chat.confirmCopy
import com.phoneuse.ui.chat.look
import com.phoneuse.ui.settings.SPEED_LABELS
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.MonoStyle
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.PuSwitch
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.delay
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.roundToInt

/** The transparency of the work view, fixed at 65 (owner's answer; no slider, no per-phase value). */
internal const val MINI_ALPHA = 0.65f

/** The narrowest the work view grows to before it wraps; a remembered width can cap it further. */
internal val MINI_MAX_WIDTH = 300.dp

/** The long edge the thumbnail decodes to (the shot itself arrives at the pipeline's own 1280). */
internal const val THUMB_PX = 160

/** Where the run is: [step] of [total] steps and what it is doing. Either count may be unknown. */
data class StepInfo(val step: Int?, val total: Int?, val label: String)

/** What the run touched, for the folded summary card: apps it worked in, what it sent, what can go back. */
data class RunSummary(val apps: List<String> = emptyList(), val sent: List<String> = emptyList(), val undo: List<String> = emptyList())

/** Which of the three buttons a tap is; each maps to the card result its tap sends. */
enum class ApprovalWhich { APPROVE, DECLINE, DIRECT }

fun approvalResult(which: ApprovalWhich): String = when (which) {
    ApprovalWhich.APPROVE -> OverlayUserGate.CONFIRM_YES
    ApprovalWhich.DECLINE -> OverlayUserGate.CONFIRM_NO
    ApprovalWhich.DIRECT -> OverlayUserGate.CONFIRM_TAKEOVER
}

/** The spoken word behind each button's short label (ㅇㅇ·ㅁㅁ are read as 승인·거부). */
fun approvalLabel(which: ApprovalWhich): String = when (which) {
    ApprovalWhich.APPROVE -> tr("Approve", "승인")
    ApprovalWhich.DECLINE -> tr("Deny", "거부")
    ApprovalWhich.DIRECT -> tr("Type it yourself", "직접 입력")
}

/** "3/7 · 카톡 켜기"; without a total "3 · …"; without a step the label, or the run's last line. */
fun miniStepText(step: StepInfo?, lastLine: String?): String {
    val head = when {
        step?.step == null -> null
        step.total != null && step.total > 0 -> "${step.step}/${step.total}"
        else -> "${step.step}"
    }
    val label = step?.label?.takeIf { it.isNotBlank() }
    return when {
        head != null && label != null -> "$head · $label"
        head != null -> head
        label != null -> label
        else -> lastLine.orEmpty()
    }
}

/** The step's share of the whole, 0..1; null while there is no total to divide by. */
fun progressOf(step: StepInfo?): Float? = step
    ?.takeIf { it.step != null && (it.total ?: 0) > 0 }
    ?.let { (it.step!!.toFloat() / it.total!!).coerceIn(0f, 1f) }

/** "58%", or null while the progress is unknown. */
fun percentText(step: StepInfo?): String? = progressOf(step)?.let { "${(it * 100).roundToInt()}%" }

/** The touch rule: the work view takes a touch only inside its own bounds; everywhere else passes like the border layer. */
fun hitMini(area: Bounds?, x: Int, y: Int): Boolean = area?.containsPoint(x, y) == true

/** When the window draws nothing and takes no touches: off in settings, folded by the X, or under a passing gesture. */
fun miniWindowHidden(autoShow: Boolean, hideDepth: Int, listening: Boolean, folded: Boolean): Boolean =
    !autoShow || folded || hideDepth > 0 || listening

/** Keeps a dragged window on the display ([area] in display pixels, [w]×[h] the window's size). */
fun clampMini(x: Int, y: Int, w: Int, h: Int, area: Bounds): Pair<Int, Int> =
    x.coerceIn(area.left, (area.right - w).coerceAtLeast(area.left)) to
        y.coerceIn(area.top, (area.bottom - h).coerceAtLeast(area.top))

/** "com.kakao.talk" reads as "talk" until its real label is loaded. */
fun prettyPackage(pkg: String): String = pkg.substringAfterLast('.')

/**
 * The work view the owner sees while the agent works: one small translucent window over everything else.
 * The header drags (and folds with the X), the body shows the card's three-button bar when one is up,
 * a thumbnail of the last screen, the step line and the progress; tapping the body opens the detail. The ✎
 * beside the chevron opens the steer input, so the run can be redirected from here too. When the run ends
 * it folds into the summary of what it touched.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MiniView(
    state: AgentUiState,
    shot: ByteArray?,
    expanded: Boolean,
    maxWidth: Dp,
    onExpand: (Boolean) -> Unit,
    onStop: () -> Unit,
    onFold: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onCardResult: (Long, String) -> Unit,
    autoShow: Boolean,
    onAutoShow: (Boolean) -> Unit,
    speed: ControlSpeed,
    onSpeed: (ControlSpeed) -> Unit,
    onRetry: (String) -> Unit,
    draft: TextFieldValue,
    onDraftChange: (TextFieldValue) -> Unit,
    onSubmit: (DockCard?) -> Boolean,
    onInputFocus: (Boolean) -> Unit,
    onVoice: () -> Unit,
    focusClears: Int,
) {
    val c = pu
    val shape = RoundedCornerShape(16.dp)
    val card = state.card
    val border = if (card is DockCard.Confirm) card.category.look(c).border else c.line
    val folded = state.phase == AgentPhase.IDLE
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var steerOpened by remember { mutableStateOf(false) }
    var wantKeyboard by remember { mutableStateOf(false) }
    val steerFocus = remember { FocusRequester() }

    LaunchedEffect(wantKeyboard) {
        if (wantKeyboard) {
            delay(120) // the window must become focusable before the IME attaches
            keyboard?.show()
            wantKeyboard = false
        }
    }
    LaunchedEffect(steerOpened) {
        if (steerOpened) {
            onInputFocus(true)
            steerFocus.requestFocus()
            wantKeyboard = true
        }
    }
    // Back or IME dismissal leaves the text field focused; drop focus so the window gives the phone its keys back.
    val imeVisible = WindowInsets.isImeVisible
    var imeWasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeWasVisible && !imeVisible) focusManager.clearFocus()
        imeWasVisible = imeVisible
    }
    LaunchedEffect(focusClears) { if (focusClears > 0) focusManager.clearFocus() }

    Column(
        Modifier
            .then(if (expanded) Modifier.fillMaxWidth() else Modifier.widthIn(max = maxWidth))
            .shadow(14.dp, shape, ambientColor = Color(0x2E14161A), spotColor = Color(0x2E14161A))
            .clip(shape)
            .background(c.surface.copy(alpha = MINI_ALPHA))
            .border(1.dp, border, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // The header carries the drag; the X stops the run and folds the view away for the rest of it.
        Row(
            Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDrag = { change, drag ->
                            change.consume()
                            onDrag(drag.x, drag.y)
                        },
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragEnd,
                    )
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(state.phase == AgentPhase.THINKING || state.phase == AgentPhase.ACTING)
            Spacer(Modifier.size(8.dp))
            Text(
                miniStepText(state.step, state.lines.lastOrNull()).ifBlank { phaseLabel(state.phase) },
                Modifier.weight(1f),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.watching) {
                Text(
                    tr("Watching", "감독 중"),
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(c.accentSoft)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.accentText,
                )
                Spacer(Modifier.width(4.dp))
            }
            IconBtn(PuIcons.Close, tr("Stop and fold the work view", "중단하고 작업 뷰 접기"), onFold, Modifier.size(32.dp), tint = c.textSub, iconSize = 15.dp)
        }

        if (folded) {
            SummaryBody(state, speed, onSpeed, onRetry)
        } else {
            card?.let { MiniCard(it, onCardResult) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClickLabel = tr("Show the work detail", "작업 상세 보기")) { onExpand(!expanded) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MiniThumbnail(shot, state.touch)
                Column(Modifier.weight(1f)) {
                    Text(tr("This step", "현재 단계"), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = c.accentText)
                    Text(
                        state.step?.label?.takeIf { it.isNotBlank() } ?: miniStepText(state.step, state.lines.lastOrNull()),
                        fontSize = 12.5.sp, color = c.text2, maxLines = if (expanded) 3 else 1, overflow = TextOverflow.Ellipsis,
                    )
                    state.lines.lastOrNull()?.let {
                        Text(tr("Latest", "최근"), Modifier.padding(top = 3.dp), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = c.accentText)
                        Text(it, fontSize = 12.5.sp, color = c.text2, maxLines = if (expanded) 2 else 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            MiniProgress(state.step)
            if (expanded) {
                LogLines(state, 8)
                AutoShowToggle(autoShow, onAutoShow, Modifier.fillMaxWidth())
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StopChip(onStop)
                Spacer(Modifier.weight(1f))
                SteerGlyph(steerOpened, tr("Steer the run", "끼어들기")) {
                    focusManager.clearFocus()
                    steerOpened = !steerOpened
                }
                IconBtn(
                    if (expanded) PuIcons.ChevronDown else PuIcons.ChevronUp,
                    if (expanded) tr("Fold the work view", "작업 뷰 접기") else tr("Open the work detail", "작업 상세 펼치기"),
                    { onExpand(!expanded) },
                    Modifier.size(32.dp), tint = c.textSub, iconSize = 15.dp,
                )
            }
            if (steerOpened) InputPill(
                draft = draft,
                onText = onDraftChange,
                placeholder = tr("Tell the run what to do now", "지금 할 일을 써 주세요"),
                stopInPill = false,
                onSend = { if (onSubmit(state.card)) { steerOpened = false; focusManager.clearFocus() } },
                onStop = onStop,
                onVoice = onVoice,
                focusRequester = steerFocus,
                onFocus = { focused ->
                    onInputFocus(focused)
                    if (focused) wantKeyboard = true
                },
            )
        }
    }
}

/** The three-button switch bar (owner's idea): ㅇㅇ approves, ㅁㅁ declines this step, 직접입력 takes over. */
@Composable
fun ApprovalButtons(card: DockCard.Confirm, onResult: (Long, String) -> Unit, modifier: Modifier = Modifier) {
    val look = card.category.look(pu)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (which in ApprovalWhich.entries) {
            PuButton(
                if (which == ApprovalWhich.APPROVE) tr("Approve", "ㅇㅇ") else if (which == ApprovalWhich.DECLINE) tr("Deny", "ㅁㅁ") else tr("Type it", "직접입력"),
                onClick = { onResult(card.id, approvalResult(which)) },
                modifier = Modifier
                    .weight(1f)
                    .semantics { onClick(label = approvalLabel(which), action = null) },
                kind = when {
                    which == ApprovalWhich.APPROVE && look.danger -> ButtonKind.DANGER
                    which == ApprovalWhich.APPROVE -> ButtonKind.PRIMARY
                    else -> ButtonKind.OUTLINE
                },
                height = 40.dp, fontSize = 13,
            )
        }
    }
}

/** The card shrunk into the work view: the confirm switch bar, the ask's options, or the handoff reason. */
@Composable
fun MiniCard(card: DockCard, onResult: (Long, String) -> Unit) {
    val c = pu
    when (card) {
        is DockCard.Confirm -> {
            val look = card.category.look(c)
            val copy = confirmCopy(card.category, card.summary)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CardHeader(look.icon, look.fg, look.soft, copy.kicker, copy.question)
                ConfirmDetails(copy)
                copy.note?.let { Text(it, fontSize = 12.sp, lineHeight = 17.sp, color = c.textSub) }
                ApprovalButtons(card, onResult)
            }
        }
        is DockCard.Ask -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CardHeader(PuIcons.Question, c.accentText, c.accentSoft, null, card.question)
            OptionButtons(card.options) { onResult(card.id, it) }
        }
        is DockCard.HandOff -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(PuIcons.Lock, null, Modifier.size(18.dp), tint = c.secure)
            Text(card.reason, Modifier.weight(1f), fontSize = 13.sp, lineHeight = 18.sp, color = c.text2, maxLines = 3, overflow = TextOverflow.Ellipsis)
            PuButton(tr("Done, continue", "완료, 이어서 해줘"), { onResult(card.id, OverlayUserGate.HAND_OFF_DONE) }, height = 36.dp, fontSize = 12)
        }
    }
}

/** The step's share as a thin bar with its percent, like the wireframe's ▮▮▮▮▮▯▯▯▯▯ 58%. */
@Composable
fun MiniProgress(step: StepInfo?) {
    val c = pu
    val fraction = progressOf(step)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .weight(1f)
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(c.sunken),
        ) {
            if (fraction != null) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(4.dp))
                        .background(c.accentText),
                )
            }
        }
        Text(percentText(step) ?: "", style = MonoStyle, fontSize = 11.sp, color = c.textSub)
    }
}

/** The last screen the agent saw, downscaled from the run's own screenshot pipeline; a plain frame without it. */
@Composable
fun MiniThumbnail(shot: ByteArray?, touch: Pair<Int, Int>? = null, modifier: Modifier = Modifier) {
    val c = pu
    val image: ImageBitmap? = remember(shot) { shot?.let { thumbBitmap(it, THUMB_PX) }?.asImageBitmap() }
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    Box(
        modifier
            .size(width = 72.dp, height = 92.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.sunken)
            .semantics { contentDescription = tr("The screen the agent saw", "에이전트가 본 화면") },
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().fillMaxHeight())
        } else {
            Icon(PuIcons.Photo, null, tint = c.textSub, modifier = Modifier.size(20.dp))
        }
        // Where the last touch landed, mapped through the crop: a blue dot with a white rim.
        touch?.let { (tx, ty) ->
            touchInThumb(tx / density.density, ty / density.density, config.screenWidthDp.toFloat(), config.screenHeightDp.toFloat(), 72f, 92f)
                ?.let { (ox, oy) ->
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .offset(ox.dp, oy.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(c.accent)
                            .border(1.2.dp, Color.White, CircleShape),
                    )
                }
        }
    }
}

/** Decodes a shot down to [px] long edge (the AttachmentStore thumbnail's pattern); null when unreadable. */
internal fun thumbBitmap(bytes: ByteArray, px: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0) {
        null
    } else {
        BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = ImageDownscaler.sampleSize(bounds.outWidth, bounds.outHeight, px) },
        )
    }
} catch (e: Exception) {
    null
}

/** The auto-show switch: the work view appears by itself at every run until it is turned off here. */
@Composable
fun AutoShowToggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = pu
    val label = tr("Show the work view while I work", "작동 중 작업 뷰 보여주기")
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 12.5.sp, color = c.textSub, maxLines = 2)
        PuSwitch(checked, onChange, label, width = 38.dp, height = 22.dp)
    }
}

/** The chip's tap walks the speeds in order: fast, normal, slow, and around again. */
fun nextSpeed(speed: ControlSpeed): ControlSpeed = ControlSpeed.entries[(speed.ordinal + 1) % ControlSpeed.entries.size]

/** Where a screen touch lands inside the thumbnail's box under ContentScale.Crop; null with nothing to map. */
fun touchInThumb(x: Float, y: Float, screenW: Float, screenH: Float, boxW: Float, boxH: Float): Pair<Float, Float>? {
    if (screenW <= 0f || screenH <= 0f || boxW <= 0f || boxH <= 0f) return null
    val scale = maxOf(boxW / screenW, boxH / screenH)
    return (x * scale - (screenW * scale - boxW) / 2f) to (y * scale - (screenH * scale - boxH) / 2f)
}

/** The run's control speed in the folded summary: the chip shows where it sits and a tap walks it on. */
@Composable
fun SpeedChip(speed: ControlSpeed, onSpeed: (ControlSpeed) -> Unit, modifier: Modifier = Modifier) {
    val c = pu
    val label = SPEED_LABELS.first { it.first == speed }.second
    Row(
        modifier
            .height(28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.accentSoft)
            .clickable(role = Role.Button, onClickLabel = tr("Change the control speed", "조작 속도 바꾸기")) { onSpeed(nextSpeed(speed)) }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("Speed", "속도") + " · " + label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.accentText)
    }
}

/** The failed run's step, offered again: a tap sends "다시 시도해 줘: <step>" back down the steer path. */
@Composable
fun RetryChip(failed: String, onRetry: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = pu
    Row(
        modifier
            .height(28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.dangerSoft)
            .clickable(role = Role.Button, onClickLabel = tr("Run the failed step again", "실패한 단계 다시 시도")) { onRetry(failed) }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("Retry", "다시 시도"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.danger)
    }
}

/** What the run touched, once it has ended: the result line, the apps, what it sent and what can go back. */
@Composable
private fun SummaryBody(state: AgentUiState, speed: ControlSpeed, onSpeed: (ControlSpeed) -> Unit, onRetry: (String) -> Unit) {
    val c = pu
    val summary = state.summary
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        state.lines.lastOrNull()?.let {
            Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        summary?.apps?.takeIf { it.isNotEmpty() }?.let { apps ->
            val names = ArrayList<String>(apps.size)
            for (pkg in apps) names.add(appLabel(pkg))
            SummaryLine(tr("Apps", "만진 앱"), names.joinToString(" · "))
        }
        summary?.sent?.takeIf { it.isNotEmpty() }?.let {
            SummaryLine(tr("Sent", "보낸 것"), it.joinToString(" · "))
        }
        summary?.undo?.takeIf { it.isNotEmpty() }?.let {
            SummaryLine(tr("Undoable", "되돌리기"), it.joinToString(" · "))
        }
        Text(
            tr("The dots and rings on the screen are where the agent touched", "화면의 점과 링은 에이전트가 만 자리예요"),
            fontSize = 11.sp, lineHeight = 15.sp, color = c.textSub,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpeedChip(speed, onSpeed)
            state.failed?.let { RetryChip(it, onRetry) }
        }
    }
}

@Composable
private fun SummaryLine(kicker: String, value: String) {
    val c = pu
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(kicker, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = c.accentText, modifier = Modifier.widthIn(min = 48.dp))
        Text(value, Modifier.weight(1f), fontSize = 12.5.sp, lineHeight = 17.sp, color = c.text2, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** The app's own name for [pkg], read once; the package's last part until it loads or fails. */
@Composable
private fun appLabel(pkg: String): String {
    val context = LocalContext.current
    return remember(pkg, context) {
        runCatching { context.packageManager.getApplicationInfo(pkg, 0).loadLabel(context.packageManager).toString() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: prettyPackage(pkg)
    }
}