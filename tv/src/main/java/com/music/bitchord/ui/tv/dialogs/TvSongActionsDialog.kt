package com.music.bitchord.ui.tv.dialogs

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import com.music.bitchord.R
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.PlaylistPrivacy
import com.music.bitchord.data.model.QueueTier
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.QueueCoordinator
import com.music.bitchord.playback.SleepTimer
import com.music.bitchord.playback.beginRadioQueue
import com.music.bitchord.playback.commitRadioQueue
import com.music.bitchord.playback.playSongs
import com.music.bitchord.playback.toMediaItem
import com.music.bitchord.playback.toSong
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.remove_from_queue
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.tv.TvOpenDetail
import com.music.bitchord.ui.tv.components.TvActivityIndicator
import com.music.bitchord.ui.tv.components.TvArtwork
import com.music.bitchord.ui.tv.components.tvCover
import com.music.bitchord.ui.tv.components.TvDialog
import com.music.bitchord.ui.tv.components.TvDialogButton
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.TvSongRow
import com.music.bitchord.ui.tv.components.TvTextField
import com.music.bitchord.ui.tv.components.tvInitialFocus
import com.music.bitchord.ui.tv.components.tvOnOff
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource as sharedString

/**
 * The tvOS action sheet for a track: the song itself at the top, then a short
 * list of plain actions — one line each, a glyph on the right, the white
 * platter on whichever has focus.
 */
@Composable
fun TvSongMenu(
    song: Song,
    viewModel: MainViewModel,
    mediaController: MediaController?,
    onNavigateToDetail: TvOpenDetail,
    onDismiss: () -> Unit,
    /** Takes the song out of the queue; set for a song already in it. */
    onRemove: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val signedIn by viewModel.signedIn.collectAsState()
    val confirmQueued: (Boolean) -> Unit = { next ->
        mediaController?.let { player ->
            val message = when {
                ListenTogether.state.value.controlsLocked -> R.string.listen_together_host_only_notice
                next -> R.string.song_will_play_next
                else -> R.string.song_added_to_queue
            }
            if (player.mediaItemCount > 0) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    // Not the dialog's own scope: choosing a row closes the dialog, which would
    // cancel the work the row had just started.
    val scope = viewModel.viewModelScope
    val overrides by LikeState.overrides.collectAsState()
    val isLiked = overrides[song.videoId] == LikeStatus.LIKE
    // Songs from shelves often arrive without their album or artist page; ask, as the phone does.
    var links by remember(song.videoId) { mutableStateOf<Song?>(null) }
    LaunchedEffect(song.videoId) {
        if (song.localUri == null && (song.albumId == null || song.artistId == null)) {
            links = YtMusicRepository.trackLinks(song.videoId).getOrNull()
        }
    }
    val albumId = song.albumId ?: links?.albumId
    val artistId = song.artistId ?: links?.artistId
    var sheet by remember { mutableStateOf(SongSheet.Actions) }
    val sleepDeadline by SleepTimer.deadline.collectAsState()
    val sleepAfterTrack by SleepTimer.afterTrack.collectAsState()
    val nerdStats by AppSettings.showNerdStats.collectAsState()

    when (sheet) {
        SongSheet.Playlist -> {
            TvAddToPlaylistDialog(song = song, viewModel = viewModel, onDismiss = onDismiss)
            return
        }
        SongSheet.Sleep -> {
            TvSleepTimerDialog(onDismiss = onDismiss)
            return
        }
        SongSheet.Equalizer -> {
            TvEqualizerDialog(onDismiss = onDismiss)
            return
        }
        SongSheet.Actions -> Unit
    }

    TvDialog(title = song.title, message = song.artist.ifBlank { null }, onDismissRequest = onDismiss) {
        TvArtwork(
            url = tvCover(song),
            px = 320,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .padding(bottom = 18.dp)
                .size(77.dp),
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 288.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            item {
                TvListRow(
                    title = stringResource(R.string.play_next),
                    trailingIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                    modifier = Modifier.tvInitialFocus(),
                    onClick = {
                        confirmQueued(true)
                        onRemove?.invoke()
                        scope.launch { mediaController?.queueSong(song, next = true) }
                        onDismiss()
                    },
                )
            }
            item {
                TvListRow(
                    title = if (onRemove != null) sharedString(Res.string.remove_from_queue) else stringResource(R.string.add_to_queue),
                    trailingIcon = if (onRemove != null) Icons.Rounded.Close else Icons.Rounded.PlaylistPlay,
                    onClick = {
                        if (onRemove != null) {
                            onRemove()
                        } else {
                            confirmQueued(false)
                            scope.launch { mediaController?.queueSong(song, next = false) }
                        }
                        onDismiss()
                    },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.start_radio),
                    trailingIcon = Icons.Rounded.Radio,
                    onClick = {
                        scope.launch { mediaController?.startStation(song) }
                        onDismiss()
                    },
                )
            }
            // Both need an account; YouTube has nowhere to keep them for a guest.
            if (signedIn) item {
                TvListRow(
                    title = if (isLiked) stringResource(R.string.remove_from_liked) else stringResource(R.string.like),
                    trailingIcon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    onClick = {
                        viewModel.toggleLike(song.videoId)
                        onDismiss()
                    },
                )
            }
            if (signedIn) item {
                TvListRow(
                    title = stringResource(R.string.add_to_playlist),
                    trailingIcon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    onClick = { sheet = SongSheet.Playlist },
                )
            }
            // Keyed from here down: these two can arrive late, and focus has to stay on its row.
            if (albumId != null) {
                item(key = "album") {
                    TvListRow(
                        title = stringResource(R.string.open_album),
                        trailingIcon = Icons.Rounded.Album,
                        onClick = {
                            onDismiss()
                            onNavigateToDetail(
                                albumId, song.albumName ?: links?.albumName.orEmpty(), song.artist, song.thumbnailUrl, BrowseType.ALBUM,
                            )
                        },
                    )
                }
            }
            if (artistId != null) {
                item(key = "artist") {
                    TvListRow(
                        title = stringResource(R.string.open_artist),
                        trailingIcon = Icons.Rounded.Person,
                        onClick = {
                            onDismiss()
                            onNavigateToDetail(artistId, song.artist, "", null, BrowseType.ARTIST)
                        },
                    )
                }
            }
            item(key = "equalizer") {
                TvListRow(
                    title = stringResource(R.string.equalizer),
                    trailingIcon = Icons.Rounded.Equalizer,
                    onClick = { sheet = SongSheet.Equalizer },
                )
            }
            item(key = "sleep") {
                TvListRow(
                    title = stringResource(R.string.sleep_timer),
                    value = tvOnOff(sleepDeadline != null || sleepAfterTrack),
                    trailingIcon = Icons.Rounded.Timer,
                    onClick = { sheet = SongSheet.Sleep },
                )
            }
            item(key = "stats") {
                TvListRow(
                    title = stringResource(R.string.show_nerd_stats),
                    value = tvOnOff(nerdStats),
                    trailingIcon = Icons.Rounded.Info,
                    onClick = { AppSettings.setShowNerdStats(!nerdStats) },
                )
            }
        }
    }
}

private enum class SongSheet { Actions, Playlist, Sleep, Equalizer }

/** Queues [song] where the phone would: next, or after everything queued by hand. Starts it if nothing is queued. */
private suspend fun MediaController.queueSong(song: Song, next: Boolean) {
    if (mediaItemCount == 0) {
        playSongs(listOf(song), 0)
        return
    }
    val at = QueueCoordinator.findUserQueueInsertionIndex(
        timeline = (0 until mediaItemCount).map { getMediaItemAt(it).toSong() },
        currentIndex = currentMediaItemIndex,
        isNext = next,
    )
    val queued = with(QueueCoordinator) { song.asQueueEntry(QueueTier.USER_QUEUE) }
    addMediaItem(at, queued.toMediaItem())
}

/**
 * A station seeded from [song], as the phone builds one: YouTube's radio for
 * it, with the song itself first. If it's already the one playing, it keeps
 * playing and only the rest of the queue is replaced.
 */
private suspend fun MediaController.startStation(song: Song) {
    val related = YtMusicRepository.radio(song.videoId).getOrNull()
        ?.filterNot { it.videoId == song.videoId }
        ?: return
    beginRadioQueue()
    val index = currentMediaItemIndex
    if (index >= 0 && currentMediaItem?.mediaId == song.videoId) {
        if (index + 1 < mediaItemCount) removeMediaItems(index + 1, mediaItemCount)
        if (index > 0) removeMediaItems(0, index)
        addMediaItems(1, related.map { it.toMediaItem() })
    } else {
        playSongs(listOf(song) + related, 0)
    }
    commitRadioQueue()
}

/** Picks one of the account's playlists for the song, or names a new one for it. */
@Composable
fun TvAddToPlaylistDialog(
    song: Song,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
) {
    val playlists by viewModel.playlists.collectAsState()
    val loading by viewModel.playlistsLoading.collectAsState()
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { if (playlists.isEmpty()) viewModel.loadPlaylists() }

    val done = result
    when {
        done != null -> TvDialog(title = done, onDismissRequest = onDismiss) {
            TvDialogButton(text = stringResource(android.R.string.ok), onClick = onDismiss, initialFocus = true)
        }
        creating -> TvDialog(
            title = stringResource(R.string.new_playlist),
            message = stringResource(R.string.tv_new_playlist_note),
            onDismissRequest = { creating = false },
        ) {
            val create = {
                if (name.isNotBlank() && !sending) {
                    sending = true
                    viewModel.createPlaylist(name.trim(), PlaylistPrivacy.PRIVATE, listOf(song)) { added, _, _ ->
                        result = context.getString(if (added > 0) R.string.tv_added_to else R.string.tv_add_failed, name.trim())
                    }
                }
            }
            TvTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = stringResource(R.string.playlist_name),
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Done,
                onImeAction = create,
                modifier = Modifier.tvInitialFocus(),
            )
            Spacer(modifier = Modifier.size(16.dp))
            TvDialogButton(text = stringResource(if (sending) R.string.listen_together_creating else R.string.create_playlist), enabled = name.isNotBlank(), onClick = create)
            Spacer(modifier = Modifier.size(6.dp))
            TvDialogButton(text = stringResource(R.string.cancel), onClick = { creating = false })
        }
        else -> TvDialog(title = stringResource(R.string.add_to_playlist), message = song.title, onDismissRequest = onDismiss) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 272.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                item {
                    TvListRow(
                        title = stringResource(R.string.new_playlist),
                        trailingIcon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        modifier = Modifier.tvInitialFocus(),
                        onClick = { creating = true },
                    )
                }
                if (loading && playlists.isEmpty()) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                            TvActivityIndicator(size = 21.dp)
                        }
                    }
                }
                items(playlists, key = { it.playlistId }) { playlist ->
                    TvListRow(
                        title = playlist.title,
                        value = playlist.subtitle.takeIf { it.isNotBlank() },
                        onClick = {
                            viewModel.addToPlaylists(listOf(playlist), song) { added, already, _ ->
                                result = context.getString(
                                    when {
                                        added > 0 -> R.string.tv_added_to
                                        already > 0 -> R.string.tv_already_in
                                        else -> R.string.tv_add_failed
                                    },
                                    playlist.title,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

/** Stop playback after a while, or at the end of this song. */
@Composable
fun TvSleepTimerDialog(onDismiss: () -> Unit) {
    val deadline by SleepTimer.deadline.collectAsState()
    val afterTrack by SleepTimer.afterTrack.collectAsState()
    val active = deadline != null || afterTrack

    TvDialog(title = stringResource(R.string.sleep_timer), message = stringResource(R.string.pause_after_a_while), onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(15, 30, 45, 60).forEachIndexed { index, minutes ->
                TvListRow(
                    title = pluralStringResource(R.plurals.minute_count, minutes, minutes),
                    modifier = if (index == 0) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        SleepTimer.start(minutes)
                        onDismiss()
                    },
                )
            }
            TvListRow(
                title = stringResource(R.string.after_this_song),
                trailingIcon = if (afterTrack) Icons.Rounded.Check else null,
                onClick = {
                    SleepTimer.startAfterTrack()
                    onDismiss()
                },
            )
            if (active) {
                TvListRow(
                    title = stringResource(R.string.turn_off_timer),
                    destructive = true,
                    onClick = {
                        SleepTimer.cancel()
                        onDismiss()
                    },
                )
            }
        }
    }
}
