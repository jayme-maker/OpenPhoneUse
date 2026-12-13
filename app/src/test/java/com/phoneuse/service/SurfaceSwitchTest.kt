package com.phoneuse.service

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.phoneuse.app.SettingsStore
import com.phoneuse.mcp.McpHttp
import com.phoneuse.security.SecretBox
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

    /** The serving both doors drive: [serve] on a port, [stop], and the state and counts they leave. */
    private class Serving {
        var on = false
        val served = mutableListOf<Int>()
        var stops = 0
        fun serve(port: Int) { served += port; on = true }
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

    /** 기본: the surface starts off until a switch or a broadcast turns it on. */
    @Test fun theSurfaceStartsOff() = runBlocking {
        assertFalse(settings.mcpSurface.first())
    }
}