package com.music.bitchord.ui.tv

import com.music.bitchord.ui.tv.auth.phoneClient
import io.ktor.client.plugins.websocket.webSocketSession
import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPhoneClientTest {
    @Test
    fun `a phone that takes the call and never answers is hung up on`() = runBlocking {
        ServerSocket(0).use { silent ->
            phoneClient(silenceMs = 500).use { client ->
                val call = runCatching {
                    withTimeout(10_000) { client.webSocketSession(host = "127.0.0.1", port = silent.localPort) }
                }
                assertTrue(call.isFailure)
            }
            silent.accept().use { socket ->
                socket.soTimeout = 5_000
                // Throws if the TV left the socket open.
                while (socket.getInputStream().read() >= 0) Unit
            }
        }
    }
}
