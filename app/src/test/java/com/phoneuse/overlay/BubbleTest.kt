package com.phoneuse.overlay

import android.view.WindowManager.LayoutParams
import com.phoneuse.risk.RiskCategory
import com.phoneuse.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bubble UI's own rules (DESIGN §9): one line, result blocks, touch bands — as plain functions. */
class BubbleTest {

    @Test
    fun theBubbleLinePrefersCardThenToastThenStep() {
        assertEquals("승인 필요", bubbleLine(AgentUiState(phase = AgentPhase.WAITING_USER, card = DockCard.Confirm(RiskCategory.SEND, "x", 1))))
        assertEquals("탭: 설정", bubbleLine(AgentUiState(phase = AgentPhase.ACTING, toast = RunToast("탭: 설정"), step = StepInfo(2, 5, "설정 열기"))))
        assertEquals("2/5 · 설정 열기", bubbleLine(AgentUiState(phase = AgentPhase.ACTING, step = StepInfo(2, 5, "설정 열기"))))
        assertEquals("최근 줄", bubbleLine(AgentUiState(phase = AgentPhase.THINKING, lines = listOf("최근 줄"))))
    }

    @Test
    fun resultsRenderAsBlocks() {
        val state = AgentUiState(
            phase = AgentPhase.IDLE,
            lines = listOf("다 됐어요"),
            summary = RunSummary(apps = listOf("com.kakao.talk"), sent = listOf("안녕"), undo = listOf("전송 취소")),
            step = StepInfo(3, 6, "마무리"), failed = "마무리",
        )
        val blocks = resultBlocks(state)
        assertEquals(ResultBlock.Text("다 됐어요"), blocks[0])
        assertEquals(ResultBlock.ListBlock("만진 앱", listOf("talk")), blocks[1])
        assertEquals(ResultBlock.ListBlock("보낸 것", listOf("안녕")), blocks[2])
        assertEquals(ResultBlock.ListBlock("되돌리기", listOf("전송 취소")), blocks[3])
        assertEquals(ResultBlock.Stat("진행", "50%"), blocks[4])
        assertEquals(ResultBlock.Action("다시 시도", "retry"), blocks[5])
        // Nothing touched yet: only the conclusion line, no empty blocks.
        assertEquals(listOf(ResultBlock.Text("시작")), resultBlocks(AgentUiState(lines = listOf("시작"))))
        assertTrue(resultBlocks(AgentUiState()).isEmpty())
    }

    @Test
    fun eachKindWearsItsOwnMark() {
        assertEquals("⚙", toastMark(ToastKind.WORK))
        assertEquals("✓", toastMark(ToastKind.GOOD))
        assertEquals("⚠", toastMark(ToastKind.WARN))
    }

    @Test
    fun aTouchOnTheSteerKeyboardIsCancelledWhileTheInputIsUp() {
        assertTrue(inImeBand(steerOpen = true, y = 1600, bottom = 2400, imeHeight = 800))
        assertTrue(inImeBand(steerOpen = true, y = 2400, bottom = 2400, imeHeight = 800))
        assertFalse(inImeBand(steerOpen = true, y = 1599, bottom = 2400, imeHeight = 800))
        assertFalse(inImeBand(steerOpen = false, y = 2000, bottom = 2400, imeHeight = 800))
        assertFalse(inImeBand(steerOpen = true, y = 2000, bottom = 2400, imeHeight = 0)) // keyboard closed
    }

    @Test
    fun aFreshIdSoTheSameTextToastsAgain() {
        val first = AgentUiState().withToast(ToastKind.WORK, "탭: 설정")
        val same = first.withToast(ToastKind.WORK, "탭: 설정")
        assertEquals("탭: 설정", first.toast?.text)
        assertEquals(1L, first.toast?.id)
        assertEquals(2L, same.toast?.id)
        assertEquals(first.toast?.text, same.toast?.text)
    }

    @Test
    fun aCardAsksForWhatItWaitsOn() {
        assertEquals("승인 필요", DockCard.Confirm(RiskCategory.MONEY, "결제", 1).prompt())
        assertEquals("어느 쪽?", DockCard.Ask("어느 쪽?", emptyList(), 2).prompt())
        assertEquals("로그인", DockCard.HandOff("로그인", 3).prompt())
    }

    @Test
    fun theBubbleTakesOnlyItsOwnTouches() {
        val area = Bounds(0, 60, 340, 110)
        assertTrue(hitStrip(area, 100, 80))
        assertFalse(hitStrip(area, 100, 20))
        assertFalse(hitStrip(area, 500, 80))
        assertFalse(hitStrip(null, 0, 0))
    }

    @Test
    fun steerToggleChangesSizeAndFlagsTogether() {
        // One steerLayout result carries width, x and both flags — setSteer applies it in a single
        // updateViewLayout, so no intermediate (wide-but-still-unfocusable) state reaches the screen.
        val cur = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL
        val open = steerLayout(LayoutParams.WRAP_CONTENT, 120, cur, open = true, hidden = false)
        assertEquals(LayoutParams.MATCH_PARENT, open.width)
        assertEquals(0, open.x)
        assertEquals(0, open.flags and LayoutParams.FLAG_NOT_FOCUSABLE) // IME can ride the bubble now
        assertEquals(0, open.flags and LayoutParams.FLAG_NOT_TOUCHABLE)
        assertEquals(cur and LayoutParams.FLAG_NOT_TOUCH_MODAL, open.flags and LayoutParams.FLAG_NOT_TOUCH_MODAL)
        // Closing keeps the expanded size (as before) and only restores NOT_FOCUSABLE.
        val closed = steerLayout(open.width, open.x, open.flags, open = false, hidden = true)
        assertEquals(open.width, closed.width)
        assertEquals(open.x, closed.x)
        assertTrue(closed.flags and LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(closed.flags and LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        // Re-applying the same state yields identical params — applyState's skip condition.
        assertEquals(open.flags, miniFlags(open.flags, hidden = false, steerOpen = true))
    }

    @Test
    fun aDeeperPassDepthReappliesNothing() {
        // passThrough calls applyState per gesture; it must be a no-op while the effective
        // touchability is unchanged (depth 1→2), and only flip at the 0↔1 boundary.
        assertTrue(blockerTouchable(blocking = true, passDepth = 0, listening = false))
        assertFalse(blockerTouchable(blocking = true, passDepth = 1, listening = false))
        assertFalse(blockerTouchable(blocking = false, passDepth = 0, listening = false))
        assertFalse(blockerTouchable(blocking = true, passDepth = 0, listening = true))
        val at1 = blockerFlags(0, blockerTouchable(true, 1, false))
        val at2 = blockerFlags(0, blockerTouchable(true, 2, false))
        assertEquals(at1, at2)
        assertTrue(at1 and LayoutParams.FLAG_NOT_TOUCHABLE != 0)
    }
}
