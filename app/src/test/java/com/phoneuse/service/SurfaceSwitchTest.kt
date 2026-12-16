package com.phoneuse.service

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.phoneuse.app.SettingsStore
import com.phoneuse.mcp.McpHttp
import com.phoneuse.security.SecretBox
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The surface flag the settings switch and the DEBUG_MCP broadcasts toggle together: on serves the tools on the
 * default port and the flag reads on, off stops and reads off, a repeat does nothing, and both doors leave the
 * same state — the switch's flag-then-serving and the broadcast's serving-then-flag end where they end each other.
 * A serve in flight owns the state: the re-entry does nothing, and off cancels it.
 */
class SurfaceSwitchTest {
    private class MemoryPrefs : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val lock = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            lock.withLock { transform(state.value).also { state.value = it } }
    }

    private val settings = SettingsStore(
        MemoryPrefs(),
        object : SecretBox {
            override fun seal(plain: String) = plain
            override fun open(sealed: String): String? = sealed
        },
    )

    /** The serving both doors drive: [serve] starts a flight (a job that stays active until cancelled), [stop] ends it. */
    private class Serving {
        var on = false
        val served = mutableListOf<Int>()
        var stops = 0
        fun serve(port: Int): Job? { served += port; on = true; return Job() }
        fun stop() { stops += 1; on = false }
    }

    private val serving = Serving()
    private val toggle = SurfaceSwitch({ serving.on }, serving::serve, serving::stop)

    /** 토글: the switch writes the flag and serving follows it — on serves on the default port, off stops. */
    @Test fun theToggleTurnsServingAndTheFlagOnAndOffTogether() = runBlocking {
        settings.setMcpSurface(true)
        toggle.set(settings.mcpSurface.first()) // the service's collector
        assertTrue(serving.on)
        assertEquals(listOf(McpHttp.DEFAULT_PORT), serving.served)
        assertTrue(settings.mcpSurface.first())
        settings.setMcpSurface(false)
        toggle.set(settings.mcpSurface.first())
        assertFalse(serving.on)
        assertFalse(settings.mcpSurface.first())
    }

    /** 브로드캐스트: serving first, the flag written after — the same pair of states the toggle leaves. */
    @Test fun theBroadcastsLeaveTheSameStateTheToggleLeaves() = runBlocking {
        serving.serve(McpHttp.DEFAULT_PORT)
        settings.setMcpSurface(serving.on) // DEBUG_MCP
        assertTrue(serving.on)
        assertTrue(settings.mcpSurface.first())
        serving.stop()
        settings.setMcpSurface(serving.on) // DEBUG_MCP_STOP
        assertFalse(serving.on)
        assertFalse(settings.mcpSurface.first())
        toggle.set(true)
        toggle.set(true) // a repeat serves nothing twice
        toggle.set(false)
        toggle.set(false) // and stops nothing twice
        assertEquals(2, serving.served.size)
        assertEquals(2, serving.stops)
    }

    /** 기본: the surface is on (token-protected) until the switch or a broadcast turns it off. */
    @Test fun theSurfaceStartsOn() = runBlocking {
        assertTrue(settings.mcpSurface.first())
    }

    /** 재진입: the re-entry while a serve is in flight does nothing — one serve, no stop, and the flag stays on. */
    @Test fun theReentryWhileInFlightDoesNothing() = runBlocking {
        settings.setMcpSurface(true) // the tap on the switch
        toggle.set(settings.mcpSurface.first()) // the collector: on serves
        toggle.set(settings.mcpSurface.first()) // the collector re-enters while the serve is up
        toggle.set(settings.mcpSurface.first()) // and again
        assertEquals(1, serving.served.size) // one serve, not three
        assertEquals(0, serving.stops) // the live server is not closed
        assertTrue(serving.on)
        settings.setMcpSurface(true) // the flight's landing writes the flag
        assertTrue(settings.mcpSurface.first()) // and the flag stays on
    }

    /** 브로드캐스트 문: serveOn serves on the given port; the toggle's door sees serving and does nothing. */
    @Test fun theBroadcastDoorLeavesTheSameStateAsTheToggleDoor() = runBlocking {
        toggle.serveOn(McpHttp.DEFAULT_PORT) // the broadcast door
        settings.setMcpSurface(serving.on) // its flag write after serving
        assertTrue(serving.on)
        assertTrue(settings.mcpSurface.first())
        toggle.set(true) // the collector's door sees serving — does nothing
        toggle.set(true) // and while the flight is up: nothing
        assertEquals(1, serving.served.size)
        assertEquals(0, serving.stops)
        settings.setMcpSurface(false) // the switch off
        toggle.set(settings.mcpSurface.first()) // the collector stops
        assertFalse(serving.on)
        assertFalse(settings.mcpSurface.first())
        assertEquals(1, serving.stops)
        toggle.set(false) // a repeat stops nothing
        assertEquals(1, serving.stops)
    }

    /** 꺼짐 중 재진입: off while a serve is up cancels it — the flight dies with the door, on again serves once. */
    @Test fun offWhileInFlightCancelsTheServe() = runBlocking {
        settings.setMcpSurface(true)
        toggle.set(settings.mcpSurface.first()) // the serve starts
        settings.setMcpSurface(false) // the switch off while it is up
        toggle.set(settings.mcpSurface.first()) // the collector: off stops
        assertFalse(serving.on)
        assertEquals(1, serving.stops)
        settings.setMcpSurface(true) // on again
        toggle.set(settings.mcpSurface.first()) // serves once more
        assertEquals(2, serving.served.size)
        assertTrue(serving.on)
    }
}