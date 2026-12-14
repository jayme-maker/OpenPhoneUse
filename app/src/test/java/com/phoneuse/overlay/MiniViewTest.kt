package com.phoneuse.overlay

import com.phoneuse.app.ControlSpeed
import com.phoneuse.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The work view's own rules, as plain functions (the composable only draws them). */
class MiniViewTest {

    @Test
    fun stepTextReadsAsTheWireframe() {
        assertEquals("3/7 · 카톡 켜기", miniStepText(StepInfo(3, 7, "카톡 켜기"), null))
        assertEquals("3 · 카톡 켜기", miniStepText(StepInfo(3, null, "카톡 켜기"), null))
        assertEquals("카톡 켜기", miniStepText(StepInfo(null, 7, "카톡 켜기"), "다른 줄"))
    }

    @Test
    fun stepTextFallsBackToTheLastLine() {
        assertEquals("시작: 문자 보내", miniStepText(null, "시작: 문자 보내"))
        assertEquals("", miniStepText(null, null))
        // No total to divide by yet: the count stands alone, the blank label drops out.
        assertEquals("2", miniStepText(StepInfo(2, 0, "  "), "최근 줄"))
    }

    @Test
    fun progressIsTheStepShareOfTheTotal() {
        assertEquals(3f / 7f, progressOf(StepInfo(3, 7, "x"))!!, 1e-6f)
        assertNull(progressOf(StepInfo(3, null, "x")))
        assertNull(progressOf(StepInfo(3, 0, "x")))
        assertNull(progressOf(StepInfo(null, 7, "x")))
        assertEquals(1f, progressOf(StepInfo(9, 7, "x"))!!, 1e-6f) // a step past the plan still fills the bar
    }

    @Test
    fun percentTextRoundsTheBar() {
        assertEquals("58%", percentText(StepInfo(41, 71, "x")))
        assertEquals("43%", percentText(StepInfo(3, 7, "x")))
        assertNull(percentText(StepInfo(3, null, "x")))
    }

    @Test
    fun theThreeButtonsSendWhatTheGateExpects() {
        assertEquals(OverlayUserGate.CONFIRM_YES, approvalResult(ApprovalWhich.APPROVE))
        assertEquals(OverlayUserGate.CONFIRM_NO, approvalResult(ApprovalWhich.DECLINE))
        assertEquals(OverlayUserGate.CONFIRM_TAKEOVER, approvalResult(ApprovalWhich.DIRECT))
        assertEquals("직접입력", approvalResult(ApprovalWhich.DIRECT))
    }

    @Test
    fun theSpokenWordsAreTheWholeOnes() {
        assertEquals("승인", approvalLabel(ApprovalWhich.APPROVE))
        assertEquals("거부", approvalLabel(ApprovalWhich.DECLINE))
        assertEquals("직접 입력", approvalLabel(ApprovalWhich.DIRECT))
    }

    @Test
    fun theWorkViewTakesOnlyItsOwnTouches() {
        val area = Bounds(0, 100, 300, 400)
        assertTrue(hitMini(area, 150, 200))
        assertFalse(hitMini(area, 150, 50)) // above it: the touch passes like the border layer
        assertFalse(hitMini(area, 400, 200)) // right of it
        assertFalse(hitMini(area, 150, 400)) // its bottom edge belongs to what is under
        assertFalse(hitMini(Bounds(0, 0, 0, 0), 0, 0))
        assertFalse(hitMini(null, 0, 0))
    }

    @Test
    fun hiddenMeansNoDrawingAndNoTouches() {
        assertTrue(miniWindowHidden(autoShow = false, hideDepth = 0, listening = false, folded = false))
        assertTrue(miniWindowHidden(autoShow = true, hideDepth = 1, listening = false, folded = false))
        assertTrue(miniWindowHidden(autoShow = true, hideDepth = 0, listening = true, folded = false))
        assertTrue(miniWindowHidden(autoShow = true, hideDepth = 0, listening = false, folded = true))
        assertFalse(miniWindowHidden(autoShow = true, hideDepth = 0, listening = false, folded = false))
    }

    @Test
    fun draggingKeepsTheViewOnTheDisplay() {
        val area = Bounds(0, 0, 1080, 2400)
        assertEquals(0 to 10, clampMini(-40, 10, 200, 300, area))
        assertEquals(880 to 2100, clampMini(5000, 5000, 200, 300, area))
        assertEquals(120 to 300, clampMini(120, 300, 200, 300, area))
    }

    @Test
    fun packagesReadAsTheirLastPartUntilTheLabelLoads() {
        assertEquals("talk", prettyPackage("com.kakao.talk"))
        assertEquals("chrome", prettyPackage("chrome"))
    }

    @Test
    fun speedChipWalksTheSpeedsInOrder() {
        assertEquals(ControlSpeed.NORMAL, nextSpeed(ControlSpeed.FAST))
        assertEquals(ControlSpeed.SLOW, nextSpeed(ControlSpeed.NORMAL))
        assertEquals(ControlSpeed.FAST, nextSpeed(ControlSpeed.SLOW))
    }

    @Test
    fun touchInThumbCropsTheScreenIntoTheBox() {
        // 1080x2400 screen into the 72x92 box: crop scale 72/1080, the extra height centred away.
        val p = touchInThumb(540f, 1200f, 1080f, 2400f, 72f, 92f)!!
        assertEquals(36f, p.first, 0.01f)
        assertEquals(46f, p.second, 0.01f)
        // The top of a tall screen lands above the box, clipped away by it.
        val top = touchInThumb(540f, 0f, 1080f, 2400f, 72f, 92f)!!
        assertEquals(36f, top.first, 0.01f)
        assertEquals(-34f, top.second, 0.01f)
        assertNull(touchInThumb(1f, 1f, 0f, 2400f, 72f, 92f))
    }
}