package com.music.bitchord.ui.tv.player

import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.music.bitchord.R
import com.music.bitchord.connect.LanConnect
import com.music.bitchord.connect.isPortable
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.lyrics.EmbeddedLyrics
import com.music.bitchord.data.model.LikeStatus
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.TvSettings
import com.music.bitchord.playback.MusicOnlyPlayback
import com.music.bitchord.playback.PlayerState
import com.music.bitchord.playback.swapToVersion
import com.music.bitchord.playback.toggleAutoplay
import com.music.bitchord.playback.toggleShuffle
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.player.AndroidMusicVideo
import com.music.bitchord.ui.player.MusicVideoEngine
import com.music.bitchord.ui.tv.TvOpenDetail
import com.music.bitchord.ui.tv.dialogs.TvOutputDialog
import com.music.bitchord.ui.tv.dialogs.TvSongMenu
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the transport stays up after the last key press. */
private const val ControlsTimeoutMs = 5_000L

/** One D-pad press on the scrubber. */
private const val ScrubStepMs = 10_000L

/** How long the scrubber waits for more presses before it actually seeks. */
private const val ScrubCommitDelayMs = 650L

/** The song a menu is open for, and its place in the queue when it was opened from there. */
private class PlayerMenu(val song: Song, val queueIndex: Int? = null)

private const val RestShiftEveryMs = 60_000L
private const val RestDimAfterMs = 10 * 60_000L

/** Where the stage sits, in dp off its place, at each [step]: a slow loop that never stays put. */
internal fun tvRestShift(step: Int): Pair<Float, Float> =
    RestShifts[step.mod(RestShifts.size)]

private val RestShifts = listOf(
    0f to 0f, 8f to -4f, 14f to 2f, 10f to 8f, 0f to 10f, -10f to 8f, -14f to 2f, -8f to -4f,
)

/** Buttons that act once however long they are held; fast-forward and rewind repeat. */
private val PressOnceKeys = setOf(
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
    KeyEvent.KEYCODE_HEADSETHOOK,
    KeyEvent.KEYCODE_MEDIA_PLAY,
    KeyEvent.KEYCODE_MEDIA_PAUSE,
    KeyEvent.KEYCODE_MEDIA_NEXT,
    KeyEvent.KEYCODE_MEDIA_PREVIOUS,
    KeyEvent.KEYCODE_CHANNEL_UP,
    KeyEvent.KEYCODE_CHANNEL_DOWN,
)

/**
 * Now Playing, as Apple Music has it on Apple TV.
 *
 * The screen is the song: the artwork-coloured backdrop, the cover and — when
 * there are lyrics — the lyrics beside it. The transport (title, buttons and
 * scrubber) rises on any press and steps away after a few idle seconds. Down
 * from the scrubber opens Up Next. Back closes Up Next, then the transport,
 * then the player.
 *
 * The playhead is read only inside [TvScrubber]'s draw pass and its once-a-second
 * time labels, so playback ticks recompose nothing else on this screen.
 */
@Composable
fun TvNowPlayingScreen(
    viewModel: MainViewModel,
    mediaController: MediaController?,
    playerState: PlayerState,
    cover: String?,
    onNavigateToDetail: TvOpenDetail,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val song = playerState.song
    if (song == null) {
        BackHandler(onBack = onBack)
        TvNothingPlaying(onBrowse = onBack, modifier = modifier)
        return
    }

    val scope = rememberCoroutineScope()
    val isPlaying = playerState.isPlaying

    // Keep the TV awake (no screensaver) while a song plays on this screen.
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(isPlaying) {
        view.keepScreenOn = isPlaying
        onDispose { view.keepScreenOn = false }
    }
    val position = playerState.position
    val durationMs = playerState.durationMs

    val lyrics by viewModel.lyrics.collectAsState()
    val lyricsChecked by viewModel.lyricsChecked.collectAsState()
    val likeOverrides by LikeState.overrides.collectAsState()
    val signedIn by viewModel.signedIn.collectAsState()
    val isLiked = likeOverrides[song.videoId] == LikeStatus.LIKE
    val shuffle by com.music.bitchord.playback.QueueShuffle.enabled.collectAsState()
    val autoplay by AppSettings.autoplay.collectAsState()
    val playerStyle by TvSettings.tvPlayerStyle.collectAsState()

    LaunchedEffect(song.videoId, durationMs) {
        viewModel.loadLyrics(
            videoId = song.videoId,
            title = song.title,
            artist = song.artist,
            durationMs = durationMs.coerceAtLeast(0L),
            album = song.albumName,
        )
    }

    // A music video's picture takes the whole screen once its first frame is
    // there; until then, and for a video without one, the cover stays up.
    val hasPicture = song.isVideo && MusicOnlyPlayback.showsPicture(song.videoId)
    var videoShown by remember { mutableStateOf(false) }
    val videoCover = animateFloatAsState(if (videoShown) 1f else 0f, tween(420), label = "videoCover")
    val stageCovered by remember { derivedStateOf { videoCover.value == 1f } }
    var switching by remember { mutableStateOf(false) }
    var videoAsked by remember { mutableStateOf(false) }
    val missingVideo by MusicVideoEngine.missingVideoId.collectAsState()
    val videoLoading = hasPicture && !videoShown && missingVideo != song.videoId
    val aligningVideo by AppSettings.versionAlignmentInProgress.collectAsState()
    val videoPending = switching || aligningVideo || videoLoading
    val context = LocalContext.current
    // Swaps the song for its music video, or a video for its song, as the phone does.
    val toggleVideo: () -> Unit = {
        when {
            // A party plays one cut for everyone in it.
            ListenTogether.state.value.inParty ->
                Toast.makeText(context, R.string.version_switch_in_party, Toast.LENGTH_SHORT).show()
            !switching -> scope.launch {
                switching = true
                val other = try {
                    if (song.isVideo) YtMusicRepository.resolveAudio(song).takeIf { it.videoId != song.videoId }
                    else YtMusicRepository.resolveVideo(song)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } finally {
                    switching = false
                }
                when {
                    mediaController?.currentMediaItem?.mediaId != song.videoId -> Unit
                    other == null -> Toast.makeText(
                        context,
                        if (song.isVideo) R.string.no_audio_version else R.string.no_video_version,
                        Toast.LENGTH_SHORT,
                    ).show()
                    else -> {
                        videoAsked = !song.isVideo
                        MusicVideoEngine.retry()
                        // Swapping back returns to this very track, not to whatever a search finds.
                        if (song.isVideo) YtMusicRepository.rememberVideoVersion(other.videoId, song)
                        else YtMusicRepository.rememberAudioVersion(other.videoId, song)
                        mediaController.swapToVersion(
                            other.copy(
                                isVideoOrigin = true,
                                queueTier = song.queueTier,
                                queueEntryId = song.queueEntryId,
                                radioName = song.radioName,
                                playbackSource = song.playbackSource,
                                playbackSourceType = song.playbackSourceType,
                                playbackSourceId = song.playbackSourceId,
                            ),
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(videoAsked, videoShown, missingVideo, song.videoId) {
        if (videoShown) videoAsked = false
        if (videoAsked && missingVideo == song.videoId) {
            videoAsked = false
            Toast.makeText(context, R.string.no_video_version, Toast.LENGTH_SHORT).show()
        }
    }

    var lyricsHidden by rememberSaveable { mutableStateOf(false) }
    val hasLyrics = !lyrics.isNullOrEmpty()
    val showLyrics = hasLyrics && !lyricsHidden
    val videoLyrics by TvSettings.tvVideoLyrics.collectAsState()
    val hasVideoLyrics = lyrics?.let(EmbeddedLyrics::isSynced) == true

    var controlsVisible by remember { mutableStateOf(true) }
    var upNextOpen by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<PlayerMenu?>(null) }
    var choosingOutput by remember { mutableStateOf(false) }
    val outputs by LanConnect.peers.collectAsState()
    val speaker by LanConnect.speakerPeer.collectAsState()
    val connectOn by LanConnect.enabled.collectAsState()
    var lastInput by remember { mutableLongStateOf(0L) }
    var flash by remember { mutableStateOf<TvFlash?>(null) }
    var flashTick by remember { mutableIntStateOf(0) }
    // A scrub in progress: where the playhead will go once the presses stop.
    var scrubTarget by remember { mutableStateOf<Long?>(null) }
    var scrubJob by remember { mutableStateOf<Job?>(null) }

    val stageFocus = remember { FocusRequester() }
    val scrubberFocus = remember { FocusRequester() }
    val upNextFocus = remember { FocusRequester() }

    val togglePlay: () -> Unit = {
        mediaController?.let { if (it.isPlaying) it.pause() else it.play() }
    }
    val showFlash: (TvFlash) -> Unit = {
        flash = it
        flashTick++
    }
    val skipNext: () -> Unit = {
        mediaController?.seekToNextMediaItem()
        if (!controlsVisible) showFlash(TvFlash.Next)
    }
    val skipPrevious: () -> Unit = {
        mediaController?.seekToPrevious()
        if (!controlsVisible) showFlash(TvFlash.Previous)
    }
    val commitScrub: () -> Unit = {
        scrubJob?.cancel()
        scrubTarget?.let { mediaController?.seekTo(it) }
        scrubTarget = null
    }
    val scrubBy: (Long) -> Unit = { delta ->
        // Until the length is known there is nowhere to clamp to but zero, which
        // would send the song back to its start.
        if (durationMs > 0L) {
            val from = scrubTarget ?: position.positionMs
            scrubTarget = (from + delta).coerceIn(0L, durationMs)
            scrubJob?.cancel()
            scrubJob = scope.launch {
                delay(ScrubCommitDelayMs)
                commitScrub()
            }
        }
    }
    // A scrub belongs to the song it began in.
    LaunchedEffect(song.videoId, playerState.queueIndex) {
        scrubJob?.cancel()
        scrubTarget = null
    }
    val revealControls: () -> Unit = { controlsVisible = true }

    // The screen stays on for as long as the music plays, and hours of one still
    // picture mark an OLED. So the stage never rests in one place, and dims once
    // the remote has been left alone for a while.
    val burnInSetting by TvSettings.tvBurnInProtection.collectAsState()
    // A moving picture looks after itself.
    val burnInProtection = burnInSetting && !videoShown
    var restStep by remember { mutableIntStateOf(0) }
    var resting by remember { mutableStateOf(false) }
    LaunchedEffect(isPlaying, burnInProtection) {
        if (!burnInProtection) restStep = 0
        while (isPlaying && burnInProtection) {
            delay(RestShiftEveryMs)
            restStep++
        }
    }
    LaunchedEffect(lastInput, isPlaying, burnInProtection) {
        resting = false
        if (isPlaying && burnInProtection) {
            delay(RestDimAfterMs)
            resting = true
        }
    }
    val restDim by animateFloatAsState(if (resting) 0.5f else 0f, tween(if (resting) 4_000 else 300), label = "restDim")
    val restX by animateFloatAsState(tvRestShift(restStep).first, tween(3_000), label = "restX")
    val restY by animateFloatAsState(tvRestShift(restStep).second, tween(3_000), label = "restY")
    val hideControls: () -> Unit = {
        upNextOpen = false
        controlsVisible = false
    }

    // The transport steps away after a few idle seconds — never while Up Next
    // or a sheet is open, a scrub is pending, or the music is paused.
    // The controls stay for as long as they have a spinner to show.
    LaunchedEffect(controlsVisible, lastInput, upNextOpen, sheet, choosingOutput, isPlaying, scrubTarget, videoPending) {
        if (controlsVisible && !videoPending && !upNextOpen && sheet == null && !choosingOutput && isPlaying && scrubTarget == null) {
            delay(ControlsTimeoutMs)
            hideControls()
        }
    }
    // Focus follows what's on screen: the scrubber when the transport rises,
    // the stage (which takes the remote's presses) when it goes.
    LaunchedEffect(controlsVisible) {
        delay(60)
        runCatching { if (controlsVisible) scrubberFocus.requestFocus() else stageFocus.requestFocus() }
    }
    LaunchedEffect(upNextOpen) {
        if (upNextOpen) {
            delay(60)
            runCatching { upNextFocus.requestFocus() }
        } else if (controlsVisible) {
            runCatching { scrubberFocus.requestFocus() }
        }
    }

    BackHandler(enabled = sheet == null && !choosingOutput) {
        when {
            upNextOpen -> upNextOpen = false
            controlsVisible -> hideControls()
            else -> onBack()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                lastInput = System.nanoTime()
                val keyCode = event.nativeKeyEvent.keyCode
                // A held button repeats: one press is one pause or one skip.
                if (event.nativeKeyEvent.repeatCount > 0 && keyCode in PressOnceKeys) return@onPreviewKeyEvent true
                when (keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                        togglePlay()
                        if (!controlsVisible) showFlash(if (isPlaying) TvFlash.Pause else TvFlash.Play)
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> { mediaController?.play(); true }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> { mediaController?.pause(); true }
                    KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> { skipNext(); true }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> { skipPrevious(); true }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { revealControls(); scrubBy(ScrubStepMs); true }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> { revealControls(); scrubBy(-ScrubStepMs); true }
                    else -> false
                }
            },
    ) {
        // Neither the backdrop nor the stage is drawn where nobody can see them.
        if (!stageCovered) TvPlayerBackground(artworkUrl = cover, style = playerStyle)

        // The stage: takes the remote while the transport is down. Select or a
        // vertical press brings the transport up; left and right change track.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(stageFocus)
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || controlsVisible) return@onKeyEvent false
                    if (event.nativeKeyEvent.repeatCount > 0) return@onKeyEvent true
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { revealControls(); true }
                        KeyEvent.KEYCODE_DPAD_LEFT -> { skipPrevious(); true }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> { skipNext(); true }
                        else -> false
                    }
                }
                .focusable(),
        )

        val dim by animateFloatAsState(if (upNextOpen) 0.12f else 1f, tween(280), label = "stageDim")
        if (!stageCovered) TvNowPlayingStage(
            song = song,
            cover = cover,
            isPlaying = isPlaying,
            position = position,
            lyrics = lyrics.orEmpty(),
            showLyrics = showLyrics,
            lyricsLoading = !lyricsChecked && lyrics == null && !lyricsHidden,
            controlsVisible = controlsVisible,
            onSeek = { mediaController?.seekTo(it) },
            modifier = Modifier.graphicsLayer {
                alpha = dim
                translationX = restX.dp.toPx()
                translationY = restY.dp.toPx()
            },
        )

        Box(modifier = Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = videoCover.value) })
        if (hasPicture) {
            AndroidMusicVideo(
                videoId = song.videoId,
                fit = true,
                onRenderedChanged = { videoShown = it },
                modifier = Modifier.fillMaxSize().drawWithContent {
                    drawContent()
                    drawRect(Color.Black, alpha = 1f - dim)
                },
            )
        }

        AnimatedVisibility(
            visible = videoShown && videoLyrics && hasVideoLyrics && !upNextOpen,
            enter = fadeIn(tween(320)),
            exit = fadeOut(tween(240)),
        ) {
            Box(modifier = Modifier.fillMaxSize().drawBehind { drawRect(VideoLyricsScrim) }) {
                // Steps up out of the transport's way, and back down with it.
                val clear by animateDpAsState(if (controlsVisible) 118.dp else 14.dp, tween(320), label = "videoLyricsLift")
                TvVideoLyrics(
                    trackKey = song.videoId,
                    lyrics = lyrics.orEmpty(),
                    position = position,
                    isPlaying = isPlaying,
                    onSeek = { mediaController?.seekTo(it) },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = PlayerMargin)
                        .offset { IntOffset(0, -clear.roundToPx()) },
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(240)) + slideInVertically(tween(320)) { it / 6 },
            exit = fadeOut(tween(320)) + slideOutVertically(tween(320)) { it / 6 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            TvTransport(
                song = song,
                cover = cover.takeIf { videoShown },
                isPlaying = isPlaying,
                isLoading = playerState.isLoading || videoPending,
                position = position,
                durationMs = durationMs,
                scrubTarget = scrubTarget,
                isLiked = isLiked,
                lyricsAvailable = if (videoShown) hasVideoLyrics else hasLyrics,
                lyricsOn = if (videoShown) videoLyrics && hasVideoLyrics else showLyrics,
                videoOn = song.isVideo,
                playingOn = outputs.firstOrNull { it.id == speaker },
                upNextOpen = upNextOpen,
                scrubberFocus = scrubberFocus,
                hasNext = playerState.hasNext,
                onPrevious = skipPrevious,
                onTogglePlay = togglePlay,
                onNext = skipNext,
                onScrub = scrubBy,
                onSelectOnScrubber = {
                    if (scrubTarget != null) commitScrub() else togglePlay()
                },
                onOpenUpNext = { upNextOpen = true },
                onToggleLike = if (signedIn) ({ viewModel.toggleLike(song.videoId) }) else null,
                onToggleLyrics = {
                    if (videoShown) TvSettings.setTvVideoLyrics(!videoLyrics) else lyricsHidden = !lyricsHidden
                },
                // The player keeps its version while another device has the sound.
                onToggleVideo = toggleVideo.takeIf { speaker == null && song.localUri == null && isPortable(song.videoId) },
                onChooseOutput = { choosingOutput = true }.takeIf { connectOn },
                onToggleUpNext = { upNextOpen = !upNextOpen },
                onMore = { sheet = PlayerMenu(song) },
                upNext = {
                    TvUpNext(
                        queue = playerState.queue,
                        currentIndex = playerState.queueIndex,
                        shuffle = shuffle,
                        repeatMode = playerState.repeatMode,
                        autoplay = autoplay,
                        firstCardFocus = upNextFocus,
                        onJump = { index ->
                            mediaController?.seekToDefaultPosition(index)
                            mediaController?.play()
                        },
                        onMenu = { index -> sheet = PlayerMenu(playerState.queue[index], index) },
                        onToggleShuffle = { mediaController?.toggleShuffle() },
                        onCycleRepeat = {
                            mediaController?.let {
                                val next = when (it.repeatMode) {
                                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                    else -> Player.REPEAT_MODE_OFF
                                }
                                AppSettings.setRepeatMode(next)
                                it.repeatMode = next
                            }
                        },
                        onToggleAutoplay = { mediaController?.toggleAutoplay() },
                    )
                },
            )
        }

        // Over everything, so the controls of a paused-then-resumed player rest too.
        Box(modifier = Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = restDim) })

        TvFlashGlyph(
            flash = flash,
            tick = flashTick,
            modifier = Modifier.align(Alignment.Center),
        )
    }

    if (choosingOutput) TvOutputDialog(onDismiss = { choosingOutput = false })

    sheet?.let { menu ->
        TvSongMenu(
            song = menu.song,
            viewModel = viewModel,
            mediaController = mediaController,
            onNavigateToDetail = onNavigateToDetail,
            onDismiss = { sheet = null },
            onRemove = menu.queueIndex?.let { index ->
                {
                    // The queue can have moved on while the menu was open.
                    mediaController?.takeIf { index < it.mediaItemCount && it.getMediaItemAt(index).mediaId == menu.song.videoId }
                        ?.removeMediaItem(index)
                    // The focused card has gone with its song.
                    scope.launch {
                        delay(100)
                        runCatching { upNextFocus.requestFocus() }
                    }
                }
            },
        )
    }
}
