package com.phoneuse.overlay

import com.phoneuse.i18n.tr
import com.phoneuse.risk.RiskCategory

enum class AgentPhase { IDLE, THINKING, ACTING, WAITING_USER }

/** How a toast reads: the run is working, it landed something, or it needs a look. */
enum class ToastKind { WORK, GOOD, WARN }

/** One toast; [id] so the same text twice still toasts again. */
data class RunToast(val text: String, val kind: ToastKind = ToastKind.WORK, val id: Long = 0)

/** [id] identifies one request; taps carry it so a stale card cannot answer a newer request. */
sealed interface DockCard {
    val id: Long

    data class Confirm(val category: RiskCategory, val summary: String, override val id: Long = 0) : DockCard
    data class Ask(val question: String, val options: List<String>, override val id: Long = 0) : DockCard
    data class HandOff(val reason: String, override val id: Long = 0) : DockCard
}

/** The short line a card puts on the toast: what the run is waiting for. */
fun DockCard.prompt(): String = when (this) {
    is DockCard.Confirm -> tr("Needs your approval", "승인 필요")
    is DockCard.Ask -> question
    is DockCard.HandOff -> reason
}

/** [lines] holds the most recent progress lines (the work view's detail shows the last of them). */
data class AgentUiState(
    val phase: AgentPhase = AgentPhase.IDLE,
    val lines: List<String> = emptyList(),
    val card: DockCard? = null,
    /** Where the run is (the work view's step line and progress); null until the first step names itself. */
    val step: StepInfo? = null,
    /** What the run touched so far (the work view's folded summary); grows during the run. */
    val summary: RunSummary? = null,
    /** §5-a watch mode: a sensitive app is in front and the run is watched step by step (set by the gate). */
    val watching: Boolean = false,
    /** The step — or the message without one — of the run that last failed; the retry chip offers it again. */
    val failed: String? = null,
    /** Where the last touch landed, in screen pixels; the thumbnail's dot keeps it after the mark fades. */
    val touch: Pair<Int, Int>? = null,
    /** The last thing worth announcing; the strip's toast shows it and fades it out (see [withToast]). */
    val toast: RunToast? = null,
)

/** Puts [text] on the toast with a fresh id, so an identical text still toasts again. */
fun AgentUiState.withToast(kind: ToastKind, text: String): AgentUiState =
    copy(toast = RunToast(text, kind, (toast?.id ?: 0L) + 1L))

/** The strip's progress line is up while the run is on and the user is not driving the phone themselves. */
fun stripLive(state: AgentUiState): Boolean =
    state.phase != AgentPhase.IDLE && state.card !is DockCard.HandOff

/** Sends to the displayed question or running task. A refused submission stays in the composer. */
fun submitDockText(
    card: DockCard?,
    text: String,
    answer: (id: Long, text: String) -> Boolean,
    steer: (String) -> Boolean,
): Boolean {
    val t = text.trim()
    if (t.isEmpty()) return false
    return if (card is DockCard.Ask) answer(card.id, t) else steer(t)
}

/** The ✎ beside Stop after a tap: it toggles the steer window, whatever card is up — its one field answers the card. */
fun steerInputAfterTap(steerOpened: Boolean, card: DockCard?): Boolean = !steerOpened

/** The steer window's one prompt: what the typed text will do — answer the card up, or steer the run. */
fun steerPlaceholder(card: DockCard?): String = when (card) {
    is DockCard.Ask -> tr("You can type another answer", "다른 답을 써도 돼요")
    null -> tr("Tell the run what to do now", "지금 할 일을 써 주세요")
    else -> tr("Tell me if you want it different", "다르게 하려면 말해 주세요")
}

fun RiskCategory.koreanName(): String = when (this) {

    RiskCategory.MONEY -> tr("Payment", "결제")
    RiskCategory.SECURITY -> tr("Security", "보안")
    RiskCategory.DELETE -> tr("Delete", "삭제")
    RiskCategory.SEND -> tr("Send", "전송")
    RiskCategory.CHANGE -> tr("Change", "변경")
}
