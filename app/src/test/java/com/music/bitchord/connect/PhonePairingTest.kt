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
import io.ktor.websocket.readText
import java.security.interfaces.ECPublicKey
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The TV's half of a pairing, against a phone that does what LanConnect's listener does. */
class PhonePairingTest {
    private var phoneCode: String? = null
    private var phoneKey: String? = null
    private var tvCode: String? = null

    private fun pair(accept: Boolean): PairedDevice? = runBlocking {
        val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
            install(WebSockets)
            routing {
                webSocket(ConnectProtocol.PATH) {
                    val nonce = ConnectCrypto.nonce()
                    val hello = decode((incoming.receive() as Frame.Text).readText()) as Hello
                    send(encode(Hello(id = "phone", name = "Phone", platform = "android", form = "phone", nonce = b64(nonce))))
                    val tvPub = bytes((decode((incoming.receive() as Frame.Text).readText()) as PairOffer).pub)
                    val own = ConnectCrypto.generateKeyPair()
                    val pub = ConnectCrypto.encodePublic(own.public as ECPublicKey)
                    send(encode(PairOffer(b64(pub))))
                    val shared = ConnectCrypto.agree(own, ConnectCrypto.decodePublic(tvPub, own.public as ECPublicKey))
                    val transcript = ConnectCrypto.transcript(hello.id, "phone", bytes(hello.nonce), nonce, tvPub, pub)
                    phoneCode = ConnectCrypto.pairingCode(shared, transcript)
                    if (!accept) {
                        send(encode(ConnectError("declined")))
                        return@webSocket
                    }
                    val key = ConnectCrypto.pairingKey(shared, transcript).also { phoneKey = b64(it) }
                    val (c2s, s2c) = ConnectCrypto.sessionKeys(key, bytes(hello.nonce), nonce)
                    val ready = ConnectProtocol.json.encodeToString(ConnectMessage.serializer(), Ready("Phone"))
                    send(Frame.Binary(true, ConnectCrypto.Channel(sendKey = s2c, receiveKey = c2s).seal(ready.toByteArray())))
                }
            }
        }.start(wait = false)
        val client = HttpClient(OkHttp) { install(ClientWebSockets) }
        try {
            val port = server.engine.resolvedConnectors().first().port
            PhonePairing.ask(client.webSocketSession("ws://127.0.0.1:$port${ConnectProtocol.PATH}"), "tv", "TV") { tvCode = it }
        } finally {
            client.close()
            server.stop(0, 0)
        }
    }

    @Test
    fun `an accepted pairing leaves both with one key, after both showed one code`() {
        val phone = pair(accept = true)
        assertEquals("phone", phone?.id)
        assertEquals(phoneKey, phone?.key)
        assertEquals(6, tvCode?.length)
        assertEquals(phoneCode, tvCode)
    }

    @Test
    fun `a declined pairing leaves nothing`() = assertNull(pair(accept = false))

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun bytes(text: String) = Base64.getDecoder().decode(text)
    private fun encode(message: ConnectMessage): Frame =
        Frame.Text(ConnectProtocol.json.encodeToString(ConnectMessage.serializer(), message))
    private fun decode(text: String) = ConnectProtocol.json.decodeFromString(ConnectMessage.serializer(), text)
}
