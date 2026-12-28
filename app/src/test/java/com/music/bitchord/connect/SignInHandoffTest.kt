package com.music.bitchord.connect

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readText
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Both halves of the phone sign-in against each other, over a real socket. */
class SignInHandoffTest {
    private val account = SignInAccount(cookie = "SAPISID=test", pageId = "page", dataSyncId = "sync", authUser = "1")

    /** Runs [dial] against a phone whose owner answers with [answer]; returns the code the phone showed. */
    private fun withPhone(answer: SignInAccount?, dial: suspend (WebSocketSession) -> Unit): String? = runBlocking {
        var shown: String? = null
        val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
            install(WebSockets)
            routing {
                webSocket(ConnectProtocol.PATH) {
                    val nonce = ConnectCrypto.nonce()
                    val hello = decode((incoming.receive() as Frame.Text).readText()) as Hello
                    send(encode(Hello(id = "phone", name = "Phone", platform = "android", form = "phone", nonce = b64(nonce))))
                    val request = decode((incoming.receive() as Frame.Text).readText()) as SignInRequest
                    SignInHandoff.answer(this, hello, "phone", nonce, request) { shown = it; answer }
                }
            }
        }.start(wait = false)
        val client = HttpClient(OkHttp) { install(ClientWebSockets) }
        try {
            val port = server.engine.resolvedConnectors().first().port
            dial(client.webSocketSession("ws://127.0.0.1:$port${ConnectProtocol.PATH}"))
        } finally {
            client.close()
            server.stop(0, 0)
        }
        shown
    }

    @Test
    fun `an approved phone hands over its account and both screens show one code`() {
        var tvCode: String? = null
        val phoneCode = withPhone(account) { ws -> assertEquals(account, SignInHandoff.ask(ws, "TV") { tvCode = it }) }
        assertEquals(6, phoneCode?.length)
        assertEquals(phoneCode, tvCode)
    }

    @Test
    fun `a declined request gets no account`() {
        withPhone(null) { ws -> assertEquals(ConnectError("declined"), SignInHandoff.ask(ws, "TV") {}) }
    }

    /** The commitment is what stops a device in the middle from picking a key that makes the codes match. */
    @Test
    fun `a key other than the one committed to is refused before the phone asks anyone`() {
        val shown = withPhone(account) { ws ->
            fun key() = ConnectCrypto.encodePublic(ConnectCrypto.generateKeyPair().public as java.security.interfaces.ECPublicKey)
            ws.send(encode(Hello(id = "tv", name = "TV", platform = "android", form = "tv", nonce = b64(ConnectCrypto.nonce()))))
            ws.incoming.receive()
            ws.send(encode(SignInRequest(b64(java.security.MessageDigest.getInstance("SHA-256").digest(key())))))
            ws.incoming.receive()
            ws.send(encode(PairOffer(b64(key()))))
            assertEquals(ConnectError("declined"), decode((ws.incoming.receive() as Frame.Text).readText()))
        }
        assertNull(shown)
    }

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun encode(message: ConnectMessage): Frame =
        Frame.Text(ConnectProtocol.json.encodeToString(ConnectMessage.serializer(), message))
    private fun decode(text: String) = ConnectProtocol.json.decodeFromString(ConnectMessage.serializer(), text)
}
