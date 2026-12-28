package com.music.bitchord.connect

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerQuestionTest {
    private fun request(name: String) = PairingRequest(name, platform = "android", form = "tv", code = "123456")

    @Test
    fun `a second device is turned away until the first is done`() {
        val question = OwnerQuestion()
        assertTrue(question.take())
        assertFalse(question.take())
        question.release()
        assertTrue(question.take())
    }

    @Test
    fun `an answer counts only for the request it was given to`() = runBlocking {
        val question = OwnerQuestion()
        val gone = request("Gone")
        gone.decline()
        assertFalse(question.ask(gone))
        assertNull(question.shown.value)

        val here = request("Here")
        val answer = async(start = CoroutineStart.UNDISPATCHED) { question.ask(here) }
        assertSame(here, question.shown.value)
        gone.accept()
        here.decline()
        assertFalse(answer.await())
        assertNull(question.shown.value)
    }
}
