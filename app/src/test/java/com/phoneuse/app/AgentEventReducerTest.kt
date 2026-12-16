package com.phoneuse.app

import com.phoneuse.agent.AgentEvent
import com.phoneuse.chat.ForgottenMemory
import com.phoneuse.chat.MemoryRef
import com.phoneuse.chat.PlanItem
import com.phoneuse.chat.PlanRevision
import com.phoneuse.chat.PlanStatus
import com.phoneuse.overlay.AgentPhase
import com.phoneuse.overlay.AgentUiState
import com.phoneuse.overlay.StepInfo
import com.phoneuse.overlay.ToastKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgentEventReducerTest {
    private val start = AgentUiState(AgentPhase.IDLE, listOf("시작"), null)

    @Test fun thinkingSetsPhase() {
        assertEquals(AgentPhase.THINKING, reduce(start, AgentEvent.Thinking).phase)
    }

    @Test fun actingAddsLine() {
        val s = reduce(start, AgentEvent.Acting("탭: 설정"))
        assertEquals(AgentPhase.ACTING, s.phase)
        assertEquals(listOf("시작", "탭: 설정"), s.lines)
    }

    @Test fun logAddsLineKeepingPhase() {
        val s = reduce(start.copy(phase = AgentPhase.ACTING), AgentEvent.Log("hi"))
        assertEquals(AgentPhase.ACTING, s.phase)
        assertEquals(listOf("시작", "hi"), s.lines)
    }

    @Test fun usageLeavesStateUnchanged() {
        assertEquals(start, reduce(start, AgentEvent.Usage(1, 2, 3, 4)))
    }

    @Test fun chatDetailsDoNotAddOverlayLines() {
        val acting = reduce(start, AgentEvent.Acting("탭", 1))
        assertEquals(acting, reduce(acting, AgentEvent.StepDetail(1, "결과", null)))
        assertEquals(acting, reduce(acting, AgentEvent.StepObserved(1, "화면이 바뀌었어요.")))
    }

    @Test fun finishedAndFailedGoIdleWithLine() {
        val f = reduce(start, AgentEvent.Finished("끝"))
        assertEquals(AgentPhase.IDLE, f.phase)
        assertEquals("완료: 끝", f.lines.last())
        val x = reduce(start, AgentEvent.Failed("앗"))
        assertEquals(AgentPhase.IDLE, x.phase)
        assertEquals("실패: 앗", x.lines.last())
    }

    @Test fun keepsOnlyLastThreeLines() {
        val s = withLine(withLine(withLine(start, "a"), "b"), "c")
        assertEquals(listOf("a", "b", "c"), s.lines)
    }

    @Test fun terminalEventClearsCard() {
        val s = reduce(start.copy(card = com.phoneuse.overlay.DockCard.HandOff("x", 1)), AgentEvent.Finished("k"))
        assertEquals(null, s.card)
    }

    @Test fun cancelledGoesIdleWithStoppedLine() {
        val s = reduce(start.copy(phase = AgentPhase.ACTING), AgentEvent.Cancelled)
        assertEquals(AgentPhase.IDLE, s.phase)
        assertEquals("중단됨", s.lines.last())
    }

    @Test fun failureLeavesTheStepForTheRetryChip() {
        val withStep = start.copy(step = StepInfo(3, 7, "카톡 켜기"))
        assertEquals("카톡 켜기", reduce(withStep, AgentEvent.Failed("앗")).failed)
        assertEquals("앗", reduce(start, AgentEvent.Failed("앗")).failed)
        assertNull(reduce(withStep.copy(failed = "카톡 켜기"), AgentEvent.Thinking).failed)
        assertNull(reduce(withStep.copy(failed = "카톡 켜기"), AgentEvent.Acting("탭")).failed)
    }

    @Test fun actingNamesTheStep() {
        val s = reduce(start, AgentEvent.Acting("탭: 설정", 2))
        assertEquals(StepInfo(2, null, "탭: 설정"), s.step)
        assertEquals(AgentPhase.ACTING, s.phase)
    }

    @Test fun planUpdatesCountTheStepsAndNameTheCurrent() {
        val plan = PlanRevision(
            listOf(
                PlanItem("앱 열기", PlanStatus.DONE),
                PlanItem("카톡 켜기", PlanStatus.IN_PROGRESS),
                PlanItem("문자 보내기", PlanStatus.PENDING),
            ),
        )
        val s = reduce(start, AgentEvent.PlanUpdated(plan))
        assertEquals(StepInfo(2, 3, "카톡 켜기"), s.step)
        assertEquals("계획 · 카톡 켜기", s.lines.last())
        // The plan's count survives an action that is not in the plan.
        assertEquals(StepInfo(4, 3, "보내기 탭"), reduce(s, AgentEvent.Acting("보내기 탭", 4)).step)
    }

    @Test fun deviceDoneFillsTheSummary() {
        val s = reduce(start, AgentEvent.DeviceTaskDone("com.kakao.talk", listOf("탭: 보내기"), "보냈어요"))
        assertEquals(listOf("com.kakao.talk"), s.summary?.apps)
        assertEquals(listOf("탭: 보내기"), s.summary?.sent)
        assertEquals(emptyList<String>(), s.summary?.undo)
    }

    @Test fun rememberAndForgetJoinTheUndoList() {
        val kept = reduce(start, AgentEvent.Remembered(MemoryRef(1, "엄마 번호")))
        assertEquals(listOf("기억: 엄마 번호"), kept.summary?.undo)
        val dropped = reduce(kept, AgentEvent.Forgot(ForgottenMemory(2, "엄마 번호", "tip", "high")))
        assertEquals(listOf("기억: 엄마 번호", "기억 지움: 엄마 번호"), dropped.summary?.undo)
    }

    @Test fun theRunEndsFoldedIntoTheSummary() {
        val done = reduce(start, AgentEvent.DeviceTaskDone("com.kakao.talk", listOf("탭"), "끝"))
        val fin = reduce(done, AgentEvent.Finished("끝"))
        assertEquals(AgentPhase.IDLE, fin.phase)
        assertEquals(listOf("com.kakao.talk"), fin.summary?.apps) // the summary outlives the run's last event
    }

    @Test fun aStepToastsWhileTheRunWorks() {
        val acting = reduce(start, AgentEvent.Acting("탭: 설정"))
        assertEquals("탭: 설정", acting.toast?.text)
        assertEquals(ToastKind.WORK, acting.toast?.kind)
        // The card's answer and the model's text do not announce themselves.
        assertEquals(acting, reduce(acting, AgentEvent.StepDetail(1, "결과", null)))
    }

    @Test fun resultsWarnAndWarnBack() {
        val tapped = reduce(start, AgentEvent.DeviceTaskDone("com.kakao.talk", listOf("탭", "보내기"), "끝"))
        assertEquals("탭 · 보내기", tapped.toast?.text)
        assertEquals(ToastKind.GOOD, tapped.toast?.kind)
        val fail = reduce(start, AgentEvent.Failed("앗"))
        assertEquals(ToastKind.WARN, fail.toast?.kind)
        assertEquals("중단됨", reduce(start, AgentEvent.Cancelled).toast?.text)
        assertEquals(ToastKind.GOOD, reduce(tapped, AgentEvent.Finished("끝")).toast?.kind)
    }

    @Test fun fallbackSwitchToastsTheModelItSwitchedTo() {
        val switched = reduce(start, AgentEvent.ModelFallback(1, "m-fb"))
        assertEquals(ToastKind.WARN, switched.toast?.kind)
        assertEquals("폴백1으로 전환됨: m-fb", switched.toast?.text)
        assertEquals("폴백1으로 전환됨: m-fb", switched.lines.last())
    }

    @Test fun thePlanToastsTheStepItIsOn() {
        val plan = PlanRevision(
            listOf(
                PlanItem("앱 열기", PlanStatus.DONE),
                PlanItem("카톡 켜기", PlanStatus.IN_PROGRESS),
                PlanItem("문자 보내기", PlanStatus.PENDING),
            ),
        )
        assertEquals("카톡 켜기", reduce(start, AgentEvent.PlanUpdated(plan)).toast?.text)
    }

    @Test fun nothingToastsForTheRunAlone() {
        assertNull(toastOf(AgentEvent.Thinking))
        assertNull(toastOf(AgentEvent.Log("hi")))
        assertNull(toastOf(AgentEvent.Usage(1, 2, 3, 4)))
        assertNull(reduce(start, AgentEvent.Thinking).toast)
    }
}
