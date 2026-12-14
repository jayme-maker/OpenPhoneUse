package com.phoneuse.overlay

import com.phoneuse.risk.RiskCategory
import com.phoneuse.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The top strip's own rules, as plain functions (the composable only draws them). */
class StripTest {

    @Test
    fun theStepLineIsUpWhileTheRunWorksAndTheUserIsNotDriving() {
        assertTrue(stripLive(AgentUiState(phase = AgentPhase.THINKING)))
        assertTrue(stripLive(AgentUiState(phase = AgentPhase.ACTING)))
        assertTrue(stripLive(AgentUiState(phase = AgentPhase.WAITING_USER, card = DockCard.Confirm(RiskCategory.SEND, "x", 1))))
        // The run is over, and the user holds the phone: the step line is not what they need.
        assertFalse(stripLive(AgentUiState(phase = AgentPhase.IDLE)))
        assertFalse(stripLive(AgentUiState(phase = AgentPhase.WAITING_USER, card = DockCard.HandOff("로그인", 2))))
    }

    @Test
    fun eachKindWearsItsOwnMark() {
        assertEquals("⚙", toastMark(ToastKind.WORK))
        assertEquals("✓", toastMark(ToastKind.GOOD))
        assertEquals("⚠", toastMark(ToastKind.WARN))
    }

    @Test
    fun theStripTakesOnlyItsOwnTouches() {
        val area = Bounds(0, 60, 340, 110)
        assertTrue(hitStrip(area, 100, 80))
        assertFalse(hitStrip(area, 100, 20)) // above it, under the status bar
        assertFalse(hitStrip(area, 500, 80)) // right of it
        assertFalse(hitStrip(null, 0, 0))
    }

    @Test
    fun aTouchOnTheSteerKeyboardIsCancelledWhileTheWindowIsUp() {
        // The keyboard's band across the screen's bottom: a tap there would press keys into the owner's draft.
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
}