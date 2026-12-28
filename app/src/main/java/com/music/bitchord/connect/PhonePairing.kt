package com.music.bitchord.connect

import com.music.bitchord.connect.SignInHandoff.agreeWith
import com.music.bitchord.connect.SignInHandoff.base64
import com.music.bitchord.connect.SignInHandoff.bytes
import com.music.bitchord.connect.SignInHandoff.decode
import com.music.bitchord.connect.SignInHandoff.encoded
import com.music.bitchord.connect.SignInHandoff.frame
import com.music.bitchord.connect.SignInHandoff.hear
import com.music.bitchord.connect.SignInHandoff.say
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readBytes

/** The dialler's half of the pairing in [ConnectProtocol], which a TV does with a phone; [LanConnect] has the listener's. */
internal object PhonePairing {

    fun hello(ownId: String, name: String, nonce: ByteArray) =
        Hello(id = ownId, name = name, platform = "android", form = "tv", nonce = nonce.base64())

    /** The phone and the key it shares with this TV, once its owner accepted; null when they didn't. */
    suspend fun ask(ws: WebSocketSession, ownId: String, name: String, onCode: (String) -> Unit): PairedDevice? {
        val own = ConnectCrypto.generateKeyPair()
        val ownPub = own.encoded()
        val nonce = ConnectCrypto.nonce()
        ws.say(hello(ownId, name, nonce))
        val phone = ws.hear() as? Hello ?: return null
        ws.say(PairOffer(ownPub.base64()))
        val phonePub = (ws.hear() as? PairOffer)?.pub?.bytes() ?: return null
        val phoneNonce = phone.nonce.bytes()
        val shared = own.agreeWith(phonePub)
        val transcript = ConnectCrypto.transcript(ownId, phone.id, nonce, phoneNonce, ownPub, phonePub)
        onCode(ConnectCrypto.pairingCode(shared, transcript))
        val key = ConnectCrypto.pairingKey(shared, transcript)
        val (c2s, s2c) = ConnectCrypto.sessionKeys(key, nonce, phoneNonce)
        // The phone's sealed Ready is its owner's yes, and proof that it holds the same key.
        val sealed = (ws.frame(SignInHandoff.APPROVAL_MS) as? Frame.Binary)?.readBytes() ?: return null
        ConnectCrypto.Channel(sendKey = c2s, receiveKey = s2c).open(sealed)?.let { decode(it.decodeToString()) as? Ready } ?: return null
        return PairedDevice(phone.id, phone.name, phone.platform, phone.form, key.base64(), System.currentTimeMillis())
    }
}
