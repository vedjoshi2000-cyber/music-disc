package com.music.bitchord.ui.tv.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.ui.tv.screens.toSong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** The covers of the songs music videos are of, which stand in for the videos' stills. */
object TvCovers {
    // A screen of videos is a search apiece; a few at a time leaves room for playback.
    private val gate = Semaphore(3)

    fun known(videoId: String): String? =
        YtMusicRepository.cachedAudioVersion(videoId)?.takeIf { it.videoId != videoId }?.thumbnailUrl

    /** The cover for [song], or null for a video that no song matches. */
    suspend fun find(song: Song): String? = known(song.videoId) ?: gate.withPermit {
        try {
            YtMusicRepository.resolveAudio(song).takeIf { it.videoId != song.videoId }?.thumbnailUrl
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

/** A card's picture: its own, or for a music video its song's cover. */
@Composable
internal fun tvCover(item: ShelfItem): String? =
    if (item.isVideo) tvCover(item.toSong()) ?: item.thumbnailUrl else item.thumbnailUrl

/** [song]'s cover: for a music video its song's, with the video's own still until that is found or if there is none. */
@Composable
internal fun tvCover(song: Song?): String? {
    if (song?.isVideo != true) return song?.thumbnailUrl
    var cover by remember(song.videoId) { mutableStateOf(TvCovers.known(song.videoId)) }
    LaunchedEffect(song.videoId) {
        if (cover != null) return@LaunchedEffect
        delay(250) // Not for cards that are only passing by.
        cover = TvCovers.find(song)
    }
    return cover ?: song.thumbnailUrl
}
