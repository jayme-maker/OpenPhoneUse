package com.phoneuse.agent

import com.phoneuse.risk.PermissionMode
import com.phoneuse.risk.RiskCategory
import com.phoneuse.risk.RiskGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The category×mode policy table (§3): 보수 is today's rule, 자동 keeps the cards of SEND·MONEY·DELETE·SECURITY
 * (a CHANGE only while tainted), full cards nothing — the limits catch it.
 */
class PolicyTableTest {
    private val categories = RiskCategory.entries

    @Test fun carefulIsTheRuleOfToday() {
        for (cat in categories) {
            for (sw in listOf(true, false)) {
                for (tainted in listOf(true, false)) {
                    val mustAsk = sw || tainted
                    assertEquals(
                        "$cat switch=$sw tainted=$tainted",
                        mustAsk || cat !in ConfirmPolicy.SWITCHABLE,
                        RiskGuard.carded(cat, PermissionMode.CONSERVATIVE, mustAsk, tainted),
                    )
                }
            }
        }
    }

    @Test fun autoCardsSendsMoneyDeletesAndSecurityWhateverTheSwitch() {
        for (sw in listOf(true, false)) {
            for (tainted in listOf(true, false)) {
                for (cat in listOf(RiskCategory.SEND, RiskCategory.MONEY, RiskCategory.DELETE, RiskCategory.SECURITY)) {
                    assertTrue("$cat switch=$sw", RiskGuard.carded(cat, PermissionMode.AUTO, sw || tainted, tainted))
                }
            }
        }
    }

    @Test fun autoLetsSettingChangesGoUnlessTheRunIsTainted() {
        assertFalse(RiskGuard.carded(RiskCategory.CHANGE, PermissionMode.AUTO, true, false))
        assertFalse(RiskGuard.carded(RiskCategory.CHANGE, PermissionMode.AUTO, false, false))
        assertTrue(RiskGuard.carded(RiskCategory.CHANGE, PermissionMode.AUTO, false, true))
    }

    @Test fun fullCardsNothing() {
        for (cat in categories) {
            for (mustAsk in listOf(true, false)) {
                assertFalse("$cat", RiskGuard.carded(cat, PermissionMode.FULL, mustAsk, true))
            }
        }
    }

    @Test fun customAsksOnlyForTheCheckedCategories() {
        val checked = setOf(RiskCategory.MONEY, RiskCategory.DELETE)
        for (cat in categories) {
            assertEquals("$cat", cat in checked, RiskGuard.carded(cat, PermissionMode.CUSTOM, true, false, checked))
            assertTrue("$cat tainted", RiskGuard.carded(cat, PermissionMode.CUSTOM, false, true, checked))
        }
    }

    @Test fun theSwitchAndTheTaintAreTheTwoHalves() {
        // 보수: the switch alone skips a SEND or a CHANGE; the taint alone never does.
        assertFalse(RiskGuard.carded(RiskCategory.SEND, PermissionMode.CONSERVATIVE, false, false))
        assertTrue(RiskGuard.carded(RiskCategory.SEND, PermissionMode.CONSERVATIVE, true, false))
        assertTrue(RiskGuard.carded(RiskCategory.SEND, PermissionMode.CONSERVATIVE, false, true))
        // MONEY, SECURITY and DELETE ask in 보수 whatever both say.
        for (cat in listOf(RiskCategory.MONEY, RiskCategory.SECURITY, RiskCategory.DELETE)) {
            assertTrue("$cat", RiskGuard.carded(cat, PermissionMode.CONSERVATIVE, false, false))
        }
    }
}

/** The full-mode ledger: caps per run and per day, the money in a card's text, and the day's reset. */
class FullLimitsTest {
    private val limits = FullLimits()

    @org.junit.Before fun clean() {
        FullLimits.resetDay()
        ApprovalsStore.reset()
    }

    @org.junit.After fun cleanUp() = clean()

    @Test fun amountsComeFromTheCardText() {
        assertEquals(10_000L, RiskGuard.amountOf("tap: 보내기 — \"홍길동에게 10,000원 송금\""))
        assertEquals(4_900L, RiskGuard.amountOf("결제하기 — \"₩4,900\""))
        assertEquals(0L, RiskGuard.amountOf("tap: 보내기"))
    }

    @Test fun withinTheRunCapTheStepGoesAndIsCounted() {
        assertTrue(limits.within(RiskCategory.SEND, "문자 보내기 → 010"))
        repeat(FullLimits.SENDS_PER_RUN) { limits.record(RiskCategory.SEND, "문자 보내기 → 010") }
        assertFalse(limits.within(RiskCategory.SEND, "문자 보내기 → 010"))
        // A step with no money still counts, and a security step is not counted at all.
        limits.record(RiskCategory.SECURITY, "허용")
        assertTrue(limits.within(RiskCategory.SECURITY, "허용"))
    }

    @Test fun beyondTheAmountCapTheCardReturns() {
        val big = "결제하기 — \"20,000원 결제\""
        repeat(4) { limits.record(RiskCategory.MONEY, big) } // 80,000
        assertTrue(limits.within(RiskCategory.MONEY, big)) // the next one lands exactly on 100,000
        limits.record(RiskCategory.MONEY, big) // 100,000
        assertFalse(limits.within(RiskCategory.MONEY, big)) // one more would pass the run cap
    }

    @Test fun beyondTheDayCapTheCardReturnsUntilTheDayTurns() {
        repeat(FullLimits.SENDS_PER_DAY) { FullLimits().record(RiskCategory.SEND, "문자 보내기 → 010") }
        assertFalse(FullLimits().within(RiskCategory.SEND, "문자 보내기 → 010"))
        FullLimits.resetDay()
        assertTrue(FullLimits().within(RiskCategory.SEND, "문자 보내기 → 010"))
    }

    @Test fun securityIsNotCountedSoFullGoesOnWithIt() {
        repeat(FullLimits.SENDS_PER_RUN + 5) { limits.record(RiskCategory.SECURITY, "설치") }
        assertTrue(limits.within(RiskCategory.SECURITY, "설치"))
    }
}

/** The approval memory: the key, the three scopes, the taint and watch overrides, and the sensitive answers. */
class ApprovalsTest {
    private val task = Approvals { ApprovalScope.TASK }
    private val app = Approvals { ApprovalScope.APP }
    private val forever = Approvals { ApprovalScope.FOREVER }

    @org.junit.Before fun clean() {
        ApprovalsStore.reset()
        FullLimits.resetDay()
    }

    @org.junit.After fun cleanUp() = clean()

    private val summary = "tap: 보내기 — \"컨텍스트\" — \"타이핑한 글\""

    @Test fun theKeyNamesTheContactAppAndActionWithoutTheTypedBody() {
        val k = task.keyOf(RiskCategory.SEND, summary, "com.kakao.talk")
        assertTrue(k.startsWith("com.kakao.talk|SEND|tap: 보내기 — \"컨텍스트\""))
        assertFalse(k.contains("타이핑한 글"))
        // The body varies between two sends to the same contact; the key does not.
        assertEquals(k, task.keyOf(RiskCategory.SEND, "tap: 보내기 — \"컨텍스트\" — \"다른 글\"", "com.kakao.talk"))
    }

    @Test fun taskScopeDiesWithTheRun() {
        val other = Approvals { ApprovalScope.TASK }
        task.remember(RiskCategory.SEND, summary, "com.kakao.talk")
        assertTrue(task.hit(RiskCategory.SEND, summary, "com.kakao.talk"))
        assertFalse(other.hit(RiskCategory.SEND, summary, "com.kakao.talk"))
    }

    @Test fun appScopeHoldsWhileTheAppIsTheOneInFront() {
        app.remember(RiskCategory.SEND, summary, "com.kakao.talk")
        assertTrue(app.hit(RiskCategory.SEND, summary, "com.kakao.talk"))
        assertFalse(app.hit(RiskCategory.SEND, summary, "com.samsung.android.mms"))
        // Another run of the process, same app in front: the memory is there.
        val later = Approvals { ApprovalScope.APP }
        assertTrue(later.hit(RiskCategory.SEND, summary, "com.kakao.talk"))
    }

    @Test fun foreverScopeHoldsAnywhereAndOutlivesTheRun() {
        forever.remember(RiskCategory.SEND, summary, "com.kakao.talk")
        val later = Approvals { ApprovalScope.FOREVER }
        assertTrue(later.hit(RiskCategory.SEND, summary, null))
        assertTrue(later.hit(RiskCategory.SEND, summary, "com.other"))
    }

    @Test fun theEstimateAndTheAnswers() {
        assertTrue(RiskGuard.isSensitivePackage("com.kakaopay.app"))
        assertTrue(RiskGuard.isSensitivePackage("com.kakao.talk"))
        assertTrue(RiskGuard.isSensitivePackage("viva.republica.toss"))
        assertTrue(RiskGuard.isSensitivePackage("com.example.bankbook"))
        assertFalse(RiskGuard.isSensitivePackage("com.example.browser"))
        assertTrue(task.shouldSuggest("com.example.browser"))
        assertFalse(task.shouldSuggest("com.kakao.talk"))
        task.setSensitive("com.example.browser", true)
        assertTrue(task.isSensitive("com.example.browser"))
        assertTrue(task.shouldSuggest("com.example.shop") )
        assertFalse(Approvals { ApprovalScope.APP }.shouldSuggest("com.example.browser"))
        Approvals { ApprovalScope.APP }.setSensitive("com.example.shop", false)
        assertFalse(Approvals { ApprovalScope.APP }.isSensitive("com.example.shop"))
    }
}