package com.phoneuse.service

import com.phoneuse.mcp.McpHttp
import kotlinx.coroutines.Job

/**
 * The surface on/off the settings switch and the DEBUG_MCP broadcasts toggle together: one flag, two doors. On
 * serves on the default port ([McpHttp.DEFAULT_PORT]), off stops; a repeat of the state serving already has does
 * nothing, so the switch and the broadcasts leave the same state however they arrive. A serve in flight owns the
 * state until it lands: the collector's re-entry does not stop or restart it, and off cancels it — the flag the
 * flight writes at the end stays, and the server it opened lives.
 */
class SurfaceSwitch(
    private val serving: () -> Boolean,
    private val serve: (Int) -> Job?,
    private val stop: () -> Unit,
) {
    /** The serveMcp job while it runs: the doors wait for it, and off cancels it. */
    private var inFlight: Job? = null

    /** 켜짐/꺼짐: the switch's door — on serves on the default port, off stops; a repeat does nothing. */
    fun set(on: Boolean) {
        if (on) {
            if (inFlight?.isActive == true) return // the flight owns the state until it lands
            if (serving()) return
            inFlight = serve(McpHttp.DEFAULT_PORT)
        } else if (inFlight?.isActive == true || serving()) {
            stopServing()
        }
    }

    /** 브로드캐스트 문: serve on [port] unless a serve is in flight; then the state stays where it is. */
    fun serveOn(port: Int) {
        if (inFlight?.isActive == true) return
        inFlight = serve(port)
    }

    /** 정지 문: the serve in flight dies with it, and the server closes. */
    fun stopServing() {
        inFlight?.cancel()
        inFlight = null
        stop()
    }
}