package com.phoneuse.app

import com.phoneuse.i18n.tr
import com.phoneuse.agent.AgentEvent
import com.phoneuse.chat.PlanStatus
import com.phoneuse.overlay.AgentPhase
import com.phoneuse.overlay.AgentUiState
import com.phoneuse.overlay.RunSummary
import com.phoneuse.overlay.StepInfo
import com.phoneuse.overlay.ToastKind
import com.phoneuse.overlay.withToast

private const val MAX_LINES = 3

/** Appends [line], keeping only the most recent lines the dock can show. */
fun withLine(state: AgentUiState, line: String): AgentUiState =
    state.copy(lines = (state.lines + line).takeLast(MAX_LINES))

/** Adds one entry to what the run can still undo (the work view's folded summary). */
private fun withUndo(state: AgentUiState, entry: String): AgentUiState =
    state.copy(summary = (state.summary ?: RunSummary()).copy(undo = state.summary?.undo?.plus(entry) ?: listOf(entry)))

/** Maps one loop event onto the overlay state. Cancellation is not an event; the runner handles it. */
fun reduce(state: AgentUiState, event: AgentEvent): AgentUiState {
    val next = when (event) {
        AgentEvent.Thinking -> state.copy(phase = AgentPhase.THINKING, failed = null)
        is AgentEvent.Acting -> withLine(state.copy(phase = AgentPhase.ACTING, failed = null), event.description).copy(
            step = StepInfo(event.stepId ?: state.step?.step, state.step?.total, event.description),
        )
        is AgentEvent.PlanUpdated -> {
            val items = event.plan.items
            val current = items.indexOfFirst { it.status == PlanStatus.IN_PROGRESS }
            withLine(state.copy(phase = AgentPhase.ACTING, failed = null), event.plan.heading).copy(
                step = StepInfo(
                    if (current >= 0) current + 1 else state.step?.step,
                    items.size,
                    items.getOrNull(current)?.label ?: state.step?.label ?: "",
                ),
            )
        }
        is AgentEvent.StepDetail, is AgentEvent.StepObserved -> state
        is AgentEvent.Log -> withLine(state, event.text)
        is AgentEvent.ModelFallback -> withLine(state, tr("Switched to fallback ${event.index}: ${event.model}", "폴백${event.index}으로 전환됨: ${event.model}"))
        is AgentEvent.Usage -> state
        is AgentEvent.Card -> state
        is AgentEvent.Searching -> withLine(state, tr("Web search", "웹 검색") + (event.queries.firstOrNull()?.let { ": $it" } ?: ""))
        is AgentEvent.Sources -> state
        is AgentEvent.Remembered -> withUndo(state, tr("Remembered: ${event.memory.text}", "기억: ${event.memory.text}"))
        is AgentEvent.Forgot -> withUndo(state, tr("Forgot: ${event.memory.text}", "기억 지움: ${event.memory.text}"))
        is AgentEvent.DeviceTaskDone -> state.copy(
            summary = (state.summary ?: RunSummary()).copy(
                apps = state.summary?.apps?.plus(event.packageName) ?: listOf(event.packageName),
                sent = state.summary?.sent?.plus(event.actions) ?: event.actions.toList(),
                undo = state.summary?.undo ?: emptyList(),
            ),
        )
        is AgentEvent.TextDelta -> state
        AgentEvent.TextReset -> state
        AgentEvent.DeviceUse -> state
        is AgentEvent.Finished -> withLine(state.copy(phase = AgentPhase.IDLE, card = null), tr("Done: ${event.summary}", "완료: ${event.summary}"))
        is AgentEvent.Failed -> withLine(state.copy(phase = AgentPhase.IDLE, card = null, failed = state.step?.label?.takeIf { it.isNotBlank() } ?: event.message), tr("Failed: ${event.message}", "실패: ${event.message}"))
        AgentEvent.Cancelled -> withLine(state.copy(phase = AgentPhase.IDLE, card = null), tr("Stopped", "중단됨"))
    }
    return toastOf(event)?.let { (kind, text) -> next.withToast(kind, text) } ?: next
}

/**
 * What an event announces on the strip's toast: a step being worked, a result, or a warning. Null for the
 * events that only move the state along (a phase, a card, the model's streamed text).
 */
fun toastOf(event: AgentEvent): Pair<ToastKind, String>? = when (event) {
    is AgentEvent.Acting -> ToastKind.WORK to event.description
    is AgentEvent.PlanUpdated -> ToastKind.WORK to (
        event.plan.items.firstOrNull { it.status == PlanStatus.IN_PROGRESS }?.label ?: event.plan.heading
        )
    is AgentEvent.Searching -> ToastKind.WORK to tr("Web search", "웹 검색")
    is AgentEvent.ModelFallback -> ToastKind.WARN to tr("Switched to fallback ${event.index}: ${event.model}", "폴백${event.index}으로 전환됨: ${event.model}")
    is AgentEvent.Remembered -> ToastKind.WORK to tr("Remembered: ${event.memory.text}", "기억: ${event.memory.text}")
    is AgentEvent.Forgot -> ToastKind.WORK to tr("Forgot: ${event.memory.text}", "기억 지움: ${event.memory.text}")
    is AgentEvent.DeviceTaskDone -> ToastKind.GOOD to event.actions.joinToString(" · ")
    is AgentEvent.Finished -> ToastKind.GOOD to tr("Done: ${event.summary}", "완료: ${event.summary}")
    is AgentEvent.Failed -> ToastKind.WARN to tr("Failed: ${event.message}", "실패: ${event.message}")
    AgentEvent.Cancelled -> ToastKind.WARN to tr("Stopped", "중단됨")
    else -> null
}
