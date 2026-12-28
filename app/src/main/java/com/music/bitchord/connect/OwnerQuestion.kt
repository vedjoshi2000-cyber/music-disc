package com.music.bitchord.connect

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/** Another device asking to pair, or to be signed in; both screens show [code]. */
class PairingRequest(
    val name: String,
    val platform: String,
    val form: String,
    val code: String,
    /** A TV asking for this phone's account, rather than a computer asking to pair. */
    val signIn: Boolean = false,
) {
    // Its own, so that a press can only ever answer the request that was on the screen.
    private val answer = CompletableDeferred<Boolean>()

    fun accept() { answer.complete(true) }

    fun decline() { answer.complete(false) }

    internal suspend fun accepted(): Boolean = answer.await()
}

/** What this device's owner is being asked. One device asks at a time; the rest are told it is busy. */
internal class OwnerQuestion {
    private val turn = Mutex()
    private val _shown = MutableStateFlow<PairingRequest?>(null)
    val shown: StateFlow<PairingRequest?> = _shown.asStateFlow()

    /** False when another device is asking; after true, [release] ends the turn. */
    fun take(): Boolean = turn.tryLock()

    fun release() = turn.unlock()

    /** Shows [request] until it is answered: false too when nobody does. */
    suspend fun ask(request: PairingRequest): Boolean {
        _shown.value = request
        return try {
            withTimeoutOrNull(90_000) { request.accepted() } == true
        } finally {
            _shown.value = null
        }
    }
}
