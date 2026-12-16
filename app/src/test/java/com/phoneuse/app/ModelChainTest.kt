package com.phoneuse.app

import com.phoneuse.model.InputItem
import com.phoneuse.model.ModelClient
import com.phoneuse.model.ModelException
import com.phoneuse.model.ModelTurn
import com.phoneuse.model.ToolSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelChainTest {
    private val p0 = ModelProfile("main", "Main", "https://a/v1/", "m-main")
    private val p1 = ModelProfile("fb1", "Fallback 1", "https://b/v1/", "m-fb1")
    private val p2 = ModelProfile("light", "Light", "https://c/v1/", "m-light")
    private val profiles = listOf(p0, p1, p2)

    @Test fun chainWithoutSlotIsStoredOrder() {
        assertEquals(profiles, resolveChain(profiles, null))
        assertEquals(profiles, resolveChain(profiles, "missing"))
    }

    @Test fun chainWithSlotPutsSlotFirstThenMainChainDeduped() {
        assertEquals(listOf(p2, p0, p1), resolveChain(profiles, "light"))
        assertEquals(listOf(p1, p0, p2), resolveChain(profiles, "fb1"))
        assertEquals(profiles, resolveChain(profiles, "main"))
    }

    @Test fun chainOfEmptyIsEmpty() {
        assertEquals(emptyList<ModelProfile>(), resolveChain(emptyList(), "light"))
    }

    @Test fun profilesRoundTripThroughCodec() {
        assertEquals(profiles, decodeProfiles(encodeProfiles(profiles)))
        assertEquals(null, decodeProfiles(null))
        assertEquals(null, decodeProfiles(""))
    }

    @Test fun fallbackEligibilityByStatus() {
        fun e(status: Int?) = ModelException(status, "x")
        assertTrue(isFallbackEligible(e(null)))
        assertTrue(isFallbackEligible(e(401)))
        assertTrue(isFallbackEligible(e(404)))
        assertTrue(isFallbackEligible(e(408)))
        assertTrue(isFallbackEligible(e(429)))
        assertTrue(isFallbackEligible(e(503)))
        assertFalse(isFallbackEligible(e(400)))
        assertFalse(isFallbackEligible(e(422)))
        assertFalse(isFallbackEligible(ModelException(429, "x", code = ModelException.PLAN_USAGE_LIMIT)))
    }

    private class Fake(
        private val failWith: Throwable? = null,
        private val emitThenFail: String? = null,
    ) : ModelClient {
        var calls = 0
        override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
            calls++
            emitThenFail?.let(onTextDelta)
            failWith?.let { throw it }
            return ModelTurn(text = "ok-$calls", calls = emptyList(), usage = null)
        }
    }

    private fun run(client: ModelClient) = runBlocking { client.next("i", emptyList(), emptyList()) }

    @Test fun eligibleFailureMovesToNextProfile() {
        val switches = mutableListOf<Int>()
        val client = FallbackModelClient(listOf(Fake(ModelException(429, "slow")), Fake())) { n, _ -> switches.add(n) }
        assertEquals("ok-1", run(client).text)
        assertEquals(listOf(1), switches)
    }

    @Test fun requestErrorDoesNotFallBack() {
        val bad = ModelException(400, "bad request")
        val second = Fake()
        val client = FallbackModelClient(listOf(Fake(bad), second))
        val thrown = runCatching { run(client) }.exceptionOrNull()
        assertSame(bad, thrown)
        assertEquals(0, second.calls)
    }

    @Test fun modelNotFoundFallsBackButAfterOutputDoesNot() {
        val client = FallbackModelClient(listOf(Fake(ModelException(404, "no model")), Fake()))
        assertEquals("ok-1", run(client).text)
        val after = ModelException(503, "boom", afterOutput = true)
        val second = Fake()
        val thrown = runCatching { run(FallbackModelClient(listOf(Fake(after), second))) }.exceptionOrNull()
        assertSame(after, thrown)
        assertEquals(0, second.calls)
    }

    @Test fun noFallbackOnceTextStreamed() {
        val second = Fake()
        val client = FallbackModelClient(listOf(Fake(ModelException(503, "boom"), emitThenFail = "partial"), second))
        val thrown = runCatching { run(client) }.exceptionOrNull()
        assertTrue(thrown is ModelException)
        assertEquals(0, second.calls)
    }

    @Test fun allFailThrowsLastAndCancellationPropagates() {
        val last = ModelException(429, "last")
        val client = FallbackModelClient(listOf(Fake(ModelException(503, "first")), Fake(last)))
        assertSame(last, runCatching { run(client) }.exceptionOrNull())
        val second = Fake()
        val cancelling = FallbackModelClient(listOf(Fake(CancellationException("stop")), second))
        assertTrue(runCatching { run(cancelling) }.exceptionOrNull() is CancellationException)
        assertEquals(0, second.calls)
    }

    @Test fun mainSyncReplacesOnlyProfile0FieldsGiven() {
        val synced = mainSynced(profiles, baseUrl = "https://new/v1/", model = null)
        assertEquals(p0.copy(baseUrl = "https://new/v1/"), synced.first())
        assertEquals(listOf(p1, p2), synced.drop(1))
        assertEquals(p0.copy(model = "m-new"), mainSynced(profiles, null, "m-new").first())
    }

    @Test fun mainSyncSeedsMainWhenChainEmpty() {
        assertEquals(
            listOf(ModelProfile("main", "Main", "https://a/v1/", "m-main")),
            mainSynced(emptyList(), "https://a/v1/", "m-main"),
        )
    }
}
