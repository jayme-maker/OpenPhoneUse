package com.phoneuse.mcp

import com.phoneuse.agent.FakeDeviceController
import com.phoneuse.agent.FakeUserGate
import com.phoneuse.agent.ToolExecutor
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.UiNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket

/**
 * The wire's two doors against the zombie: [McpHttp.healthy] tells a live server from a socket that LISTENs and
 * never answers by asking it, and [McpHttp.openWithRetry] retakes a port from this process's own stale socket —
 * and refuses one another process holds after trying.
 */
class McpHttpTest {
    private val screen = ScreenSnapshot(
        "com.app", 1080, 2400,
        listOf(UiNode(0, listOf(0), "android.widget.Button", "확인", null, null, null, Bounds(100, 100, 300, 160), clickable = true)),
    )

    private fun http(port: Int) = McpHttp(McpSurface(ToolExecutor(FakeDeviceController(listOf(screen)), FakeUserGate())), port)

    @Test fun aServingServerAnswersToolsListAndAClosedOneDoesNot() = runTest {
        val h = http(0)
        h.open()
        val job = launch(Dispatchers.IO) { h.serve() }
        assertTrue(McpHttp.healthy(h.localPort, 1000))
        job.cancel()
        h.close()
        assertFalse(McpHttp.healthy(h.localPort, 500))
    }

    @Test fun aZombieSocketThatNeverAnswersIsNotKeptNorTaken() = runTest {
        val zombie = ServerSocket(0)
        val port = zombie.localPort
        val keeper = launch(Dispatchers.IO) { zombie.accept() } // holds the client open, never answers
        assertFalse(McpHttp.healthy(port, 400))
        val h = http(port)
        try {
            h.openWithRetry()
            fail("a port another process's server holds must not open")
        } catch (e: IOException) {
            // tried, then thrown: the caller says so to logcat.
        }
        zombie.close()
        keeper.cancel()
    }

    @Test fun itsOwnStaleSocketOnThePortIsClosedAndThePortRetaken() = runTest {
        val first = http(0)
        first.open()
        val port = first.localPort
        val second = http(port)
        second.openWithRetry() // first's socket is this process's: closed, and the port binds again
        assertEquals(port, second.localPort)
        assertSame(second, McpHttp.serving)
        second.close()
        assertFalse(McpHttp.healthy(port, 300)) // nothing listens now
    }
}