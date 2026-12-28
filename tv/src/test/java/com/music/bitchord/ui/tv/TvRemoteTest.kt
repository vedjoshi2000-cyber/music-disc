package com.music.bitchord.ui.tv

import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.tv.components.TvCovers
import com.music.bitchord.ui.tv.components.TvFreshPress
import com.music.bitchord.ui.tv.components.tvHasBlackBars
import com.music.bitchord.ui.tv.dialogs.changesPartyServer
import com.music.bitchord.ui.tv.player.tvPlayerScrim
import com.music.bitchord.ui.tv.player.tvRestShift
import com.music.bitchord.ui.tv.screens.mostlySongs
import com.music.bitchord.ui.tv.screens.nextCacheLimit
import com.music.bitchord.ui.tv.screens.toSong
import com.music.bitchord.ui.tv.theme.tvRecommendedDensity
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvRemoteTest {

    /** Holding select opens a menu; the hold's repeats and release must not choose its first row. */
    @Test
    fun `a dialog ignores the press that opened it`() {
        val press = TvFreshPress()
        assertTrue(press.swallows(isDown = true, repeatCount = 12))
        assertTrue(press.swallows(isDown = true, repeatCount = 13))
        assertTrue(press.swallows(isDown = false, repeatCount = 0))

        assertFalse(press.swallows(isDown = true, repeatCount = 0))
        assertFalse(press.swallows(isDown = false, repeatCount = 0))
    }

    @Test
    fun `the cache limit steps through every size and back to the start`() {
        val gb = 1024L * 1024 * 1024
        val steps = generateSequence(AppSettings.DEFAULT_CACHE_LIMIT_BYTES, ::nextCacheLimit).take(7).toList()
        assertEquals(
            listOf(gb / 2, gb, 2 * gb, 5 * gb, 10 * gb, AppSettings.UNLIMITED_CACHE_LIMIT_BYTES, gb / 2),
            steps,
        )
    }

    @Test
    fun `a single album found is shown, not an empty song list`() {
        assertFalse(mostlySongs(songs = 0, results = 1))
        assertFalse(mostlySongs(songs = 0, results = 20))
        assertTrue(mostlySongs(songs = 1, results = 1))
        assertTrue(mostlySongs(songs = 20, results = 20))
    }

    /** An invite may name any server at all; only one this TV already uses goes unasked. */
    @Test
    fun `an invite to another server asks first`() {
        val official = "https://party.example"
        assertFalse(changesPartyServer(null, official, customServer = ""))
        assertFalse(changesPartyServer("https://PARTY.example/", official, customServer = ""))
        assertTrue(changesPartyServer("https://other.example", official, customServer = ""))
        assertTrue(changesPartyServer(null, "https://mine.example", customServer = "https://mine.example"))
    }

    /** A still picture marks an OLED: each minute's place differs from the last, and none is off the screen. */
    @Test
    fun `the player never rests in one place`() {
        (0..16).forEach { step ->
            assertFalse(tvRestShift(step) == tvRestShift(step + 1))
            assertTrue(tvRestShift(step).toList().all { it in -16f..16f })
        }
    }

    /** White text has to read over any cover, and a dark cover must not be darkened for nothing. */
    @Test
    fun `a pale cover is darkened until white text reads, a dark one is left alone`() {
        assertEquals(0.22f, tvPlayerScrim(0f), 0f)
        assertEquals(0.22f, tvPlayerScrim(0.1f), 0f)
        for (step in 0..20) {
            val shown = step / 20f * (1 - tvPlayerScrim(step / 20f)).toDouble().pow(2.2)
            assertTrue(1.05 / (shown + 0.05) >= 4.5)
        }
    }

    /** Only the 4:3 stills carry bars; enlarging any other cover would cut into it. */
    @Test
    fun `only stills with black bars are enlarged`() {
        // The large still an old video doesn't have comes back as its 480x360 one.
        val still = "https://i.ytimg.com/vi/abc/maxresdefault.jpg"
        assertTrue(tvHasBlackBars(still, 480, 360))
        assertFalse(tvHasBlackBars(still, 1280, 720))
        assertFalse(tvHasBlackBars(still, 544, 544))
        assertFalse(tvHasBlackBars("https://lh3.googleusercontent.com/default.jpg", 480, 360))
    }

    /** A card that forgets it is a video plays as a song with a still for its cover. */
    @Test
    fun `a video card plays as a video`() {
        assertTrue(ShelfItem("t", "s", null, "id", null, isVideo = true).toSong()!!.isVideo)
    }

    /** The cover comes from the song a swap would go to; a video that is its own answer has none. */
    @Test
    fun `a video takes the cover of its song`() {
        val song = Song(videoId = "song", title = "t", artist = "a", thumbnailUrl = "cover")
        YtMusicRepository.rememberAudioVersion("video", song)
        YtMusicRepository.rememberAudioVersion("alone", song.copy(videoId = "alone", thumbnailUrl = "still"))
        assertEquals("cover", TvCovers.known("video"))
        assertEquals(null, TvCovers.known("alone"))
    }

    /** 100% is the same page on every screen, whatever density the box claims. */
    @Test
    fun `the recommended size fits the page to the screen`() {
        assertEquals(2f, tvRecommendedDensity(1920, 1080), 0f)
        assertEquals(4f, tvRecommendedDensity(3840, 2160), 0f)
        assertEquals(1280 / 960f, tvRecommendedDensity(1280, 720), 0f)
        // An ultrawide projector is held to its height, or the page would not fit.
        assertEquals(2f, tvRecommendedDensity(2560, 1080), 0f)
    }

    /** What the home screen's cards open has to be a link the app reads. */
    @Test
    fun `a home screen card opens its song or its page`() {
        fun item(videoId: String?, browseId: String?, art: String? = "https://example.com/a.jpg") =
            ShelfItem("Title", "Subtitle", art, videoId, browseId)
        assertEquals("https://music.youtube.com/watch?v=abc", item("abc", "MPREb_1").homeRowLink())
        assertEquals("https://music.youtube.com/browse/MPREb_1", item(null, "MPREb_1").homeRowLink())
        assertEquals(null, item(null, null).homeRowLink())
        assertEquals(null, item("abc", null, art = null).homeRowLink())
    }
}
