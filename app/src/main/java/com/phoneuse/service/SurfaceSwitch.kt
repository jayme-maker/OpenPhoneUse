package com.phoneuse.service

import com.phoneuse.mcp.McpHttp

/**
 * The surface on/off the settings switch and the DEBUG_MCP broadcasts toggle together: one flag, two doors. On
 * serves on the default port ([McpHttp.DEFAULT_PORT]), off stops; a repeat of the state serving already has does
 * nothing, so the switch and the broadcasts leave the same state however they arrive.
 */
class SurfaceSwitch(
    private val serving: () -> Boolean,
    private val serve: (Int) -> Unit,
    private val stop: () -> Unit,
) {
    fun set(on: Boolean) {
        if (on == serving()) return
        if (on) serve(McpHttp.DEFAULT_PORT) else stop()
    }
}