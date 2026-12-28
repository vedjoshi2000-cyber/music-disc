package com.music.bitchord.ui.tv

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.session.MediaController
import com.music.bitchord.R
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.LocalMediaRepository
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.playback.LinkRequest
import com.music.bitchord.playback.MusicLink
import com.music.bitchord.playback.PlayerDeepLink
import com.music.bitchord.playback.playSongs

/**
 * Answers what other apps ask of this one: "play X" from the remote's
 * microphone, a YouTube Music link, an audio file, a tap on the media card. The
 * TV twin of the phone's handler in MainActivity.
 *
 * A request waits in [MusicLink] until the player has connected and [ready] says
 * nobody is being asked for a PIN, so neither a cold start nor a lock loses it.
 */
@Composable
internal fun TvLinkHandler(
    mediaController: MediaController?,
    ready: Boolean,
    onOpenDetail: TvOpenDetail,
    onOpenNowPlaying: () -> Unit,
    onSearch: (String) -> Unit,
) {
    val context = LocalContext.current
    val openPlayer by PlayerDeepLink.pending.collectAsState()
    LaunchedEffect(openPlayer, ready) {
        if (openPlayer && ready) {
            onOpenNowPlaying()
            PlayerDeepLink.handled()
        }
    }

    val pending by MusicLink.pending.collectAsState()
    LaunchedEffect(pending, mediaController, ready) {
        val request = pending ?: return@LaunchedEffect
        val player = mediaController ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        when (request) {
            is LinkRequest.Track -> {
                val song = YtMusicRepository.trackLinks(request.videoId).getOrNull()
                if (song != null) {
                    player.playSongs(listOf(song), 0)
                    onOpenNowPlaying()
                } else {
                    Toast.makeText(context, R.string.couldnt_open_link, Toast.LENGTH_SHORT).show()
                }
            }
            // The page names itself once it loads.
            is LinkRequest.Page -> onOpenDetail(request.browseId, "", "", null, BrowseType.OTHER)
            is LinkRequest.Search -> {
                val top = if (!request.play) null else {
                    YtMusicRepository.search(request.query, SearchFilter.SONGS).getOrNull()
                        ?.firstNotNullOfOrNull { (it as? SearchResult.Track)?.song }
                }
                if (top != null) {
                    player.playSongs(listOf(top), 0)
                    onOpenNowPlaying()
                } else {
                    onSearch(request.query)
                }
            }
            LinkRequest.Resume -> if (player.mediaItemCount > 0) {
                player.play()
                onOpenNowPlaying()
            }
            is LinkRequest.LocalFile -> {
                context.keepReadAccess(request)
                player.playSongs(listOf(LocalMediaRepository.songFromUri(context, request.uri)), 0)
                onOpenNowPlaying()
            }
        }
        MusicLink.handled()
    }
}

/** Keeps the file playable after a restart, when its sender offered that. */
private fun Context.keepReadAccess(file: LinkRequest.LocalFile) {
    runCatching { contentResolver.takePersistableUriPermission(file.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
}
