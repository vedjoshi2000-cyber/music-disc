package com.music.bitchord.connect

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LettingGoTest {
    @Test
    fun `the device just handed the music cannot pause it by letting go`() {
        assertTrue(isLettingGo(Control("pause"), from = "phone", playingOn = "phone"))
        assertTrue(isLettingGo(Release(), from = "phone", playingOn = "phone"))
    }

    @Test
    fun `every other command is obeyed`() {
        assertFalse(isLettingGo(Control("play"), from = "phone", playingOn = "phone"))
        assertFalse(isLettingGo(Control("pause"), from = "desktop", playingOn = "phone"))
        assertFalse(isLettingGo(Control("pause"), from = "phone", playingOn = null))
        assertFalse(isLettingGo(Release(), from = "phone", playingOn = null))
    }
}
