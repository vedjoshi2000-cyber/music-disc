package com.music.bitchord.connect

import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import java.security.KeyPair
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.util.Base64
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Dialler only: asks for the account signed in on the listener. [commit] is SHA-256 of the dialler's public key. */
@Serializable
@SerialName("signin")
data class SignInRequest(val commit: String) : ConnectMessage

/** The listener's active account, only ever sent sealed and only after its owner approved. */
@Serializable
@SerialName("account")
data class SignInAccount(
    val cookie: String,
    val pageId: String? = null,
    val dataSyncId: String? = null,
    val authUser: String? = null,
) : ConnectMessage {
    // The cookie is the account: keep it out of any log this is ever put in.
    override fun toString() = "SignInAccount"
}

/**
 * Signing a TV in from a phone that already is: both halves of the exchange that
 * follows the hellos of [ConnectProtocol].
 *
 * It is a pairing used once and kept by neither side, with one step more: the
 * TV commits to its key before it sees the phone's. Six digits alone can be
 * matched by a device in the middle that tries keys until both screens agree;
 * having to commit first leaves it a single guess in a million, which is what
 * handing over an account calls for.
 */
internal object SignInHandoff {
    private const val STEP_MS = 10_000L
    /** Longer than the phone leaves its question up. */
    internal const val APPROVAL_MS = 100_000L

    /** The phone's half. [approve] shows the code and answers with the account, or null when declined. */
    suspend fun answer(
        ws: WebSocketSession,
        hello: Hello,
        ownId: String,
        serverNonce: ByteArray,
        request: SignInRequest,
        approve: suspend (code: String) -> SignInAccount?,
    ) {
        val own = ConnectCrypto.generateKeyPair()
        val ownPub = own.encoded()
        ws.say(PairOffer(ownPub.base64()))
        val clientPub = (ws.hear() as? PairOffer)?.pub?.bytes() ?: return
        if (!MessageDigest.isEqual(sha256(clientPub), request.commit.bytes())) return ws.say(ConnectError("declined"))
        val clientNonce = hello.nonce.bytes()
        val shared = own.agreeWith(clientPub)
        val transcript = ConnectCrypto.transcript(hello.id, ownId, clientNonce, serverNonce, clientPub, ownPub)
        val account = approve(ConnectCrypto.pairingCode(shared, transcript)) ?: return ws.say(ConnectError("declined"))
        val (c2s, s2c) = ConnectCrypto.sessionKeys(ConnectCrypto.pairingKey(shared, transcript), clientNonce, serverNonce)
        ws.send(Frame.Binary(true, ConnectCrypto.Channel(sendKey = s2c, receiveKey = c2s).seal(encode(account).toByteArray())))
    }

    /** The TV's half, from the first hello on: the account, or the [ConnectError] that ended it. */
    suspend fun ask(ws: WebSocketSession, name: String, onCode: (String) -> Unit): ConnectMessage {
        val own = ConnectCrypto.generateKeyPair()
        val ownPub = own.encoded()
        val nonce = ConnectCrypto.nonce()
        // A new id each time: nothing here is remembered, so there is nothing to recognise.
        val id = ConnectCrypto.randomId()
        ws.say(Hello(id = id, name = name, platform = "android", form = "tv", nonce = nonce.base64()))
        val hello = ws.expect<Hello> { return it }
        ws.say(SignInRequest(sha256(ownPub).base64()))
        val serverPub = ws.expect<PairOffer> { return it }.pub.bytes()
        ws.say(PairOffer(ownPub.base64()))
        val serverNonce = hello.nonce.bytes()
        val shared = own.agreeWith(serverPub)
        val transcript = ConnectCrypto.transcript(id, hello.id, nonce, serverNonce, ownPub, serverPub)
        onCode(ConnectCrypto.pairingCode(shared, transcript))
        val (c2s, s2c) = ConnectCrypto.sessionKeys(ConnectCrypto.pairingKey(shared, transcript), nonce, serverNonce)
        val channel = ConnectCrypto.Channel(sendKey = c2s, receiveKey = s2c)
        return when (val frame = ws.frame(APPROVAL_MS)) {
            is Frame.Binary -> channel.open(frame.readBytes())?.let { decode(it.decodeToString()) } as? SignInAccount
            is Frame.Text -> decode(frame.readText()) as? ConnectError
            else -> null
        } ?: ConnectError("failed")
    }

    private suspend inline fun <reified T : ConnectMessage> WebSocketSession.expect(end: (ConnectError) -> Nothing): T {
        val message = hear()
        return message as? T ?: end(message as? ConnectError ?: ConnectError("failed"))
    }

    internal suspend fun WebSocketSession.frame(timeoutMs: Long): Frame? =
        withTimeoutOrNull(timeoutMs) {
            try {
                incoming.receive()
            } catch (_: ClosedReceiveChannelException) {
                null
            }
        }

    internal suspend fun WebSocketSession.hear(): ConnectMessage? = (frame(STEP_MS) as? Frame.Text)?.let { decode(it.readText()) }

    internal suspend fun WebSocketSession.say(message: ConnectMessage) = send(Frame.Text(encode(message)))

    private fun encode(message: ConnectMessage) =
        ConnectProtocol.json.encodeToString(ConnectMessage.serializer(), message)

    internal fun decode(text: String): ConnectMessage? =
        runCatching { ConnectProtocol.json.decodeFromString(ConnectMessage.serializer(), text) }.getOrNull()

    internal fun KeyPair.encoded() = ConnectCrypto.encodePublic(public as ECPublicKey)

    internal fun KeyPair.agreeWith(raw: ByteArray) =
        ConnectCrypto.agree(this, ConnectCrypto.decodePublic(raw, public as ECPublicKey))

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)

    internal fun ByteArray.base64() = Base64.getEncoder().encodeToString(this)

    internal fun String.bytes() = Base64.getDecoder().decode(this)
}
