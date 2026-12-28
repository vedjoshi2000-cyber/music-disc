package com.music.bitchord.ui.tv.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import coil3.SingletonImageLoader
import com.music.bitchord.BuildConfig
import com.music.bitchord.R
import com.music.bitchord.connect.LanConnect
import com.music.bitchord.data.AppUpdateChecker
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.TvSettings
import com.music.bitchord.playback.AudioCache
import com.music.bitchord.playback.toggleAutoplay
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.autoplay
import com.music.bitchord.ui.MainViewModel
import com.music.bitchord.ui.tv.TvAppMark
import com.music.bitchord.ui.tv.components.TvChromePinned
import com.music.bitchord.ui.tv.components.TvDialog
import com.music.bitchord.ui.tv.components.TvDialogButton
import com.music.bitchord.ui.tv.components.TvListHeader
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.tvOnOff
import com.music.bitchord.ui.tv.dialogs.TvAboutDialog
import com.music.bitchord.ui.tv.dialogs.TvConnectDialog
import com.music.bitchord.ui.tv.dialogs.TvEqualizerDialog
import com.music.bitchord.ui.tv.dialogs.TvLyricsSourcesDialog
import com.music.bitchord.ui.tv.dialogs.TvPartyDialog
import com.music.bitchord.ui.tv.dialogs.TvRefreshRateDialog
import com.music.bitchord.ui.tv.dialogs.TvScrobbleDialog
import com.music.bitchord.data.settings.TvPlayerStyle
import com.music.bitchord.ui.tv.dialogs.TvThemeDialog
import com.music.bitchord.ui.tv.dialogs.TvUpdateDialog
import com.music.bitchord.ui.tv.display.TvRefreshRateController
import com.music.bitchord.ui.tv.personalization.AppThemeOption
import com.music.bitchord.ui.tv.theme.TvDimensions
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource as sharedString

// Discord Rich Presence is hidden on TV for now; TvDiscordDialog is kept for when it returns.
private enum class SettingsSheet { Theme, RefreshRate, Equalizer, ClearSongs, Party, Connect, Scrobbling, LyricsSources, Update, About }

private val DefaultBlurb = R.string.tv_settings_blurb

/**
 * Settings, as tvOS lays it out: the app on the left with a plain description of
 * whatever row has focus, the grouped rows on the right. Values are written out
 * ("On", "6 s") and change in place on select; rows that need a choice open one.
 */
@Composable
fun TvSettingsScreen(
    viewModel: MainViewModel,
    mediaController: MediaController?,
    onOpenAccount: () -> Unit,
    onRunSetupAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TvChromePinned()
    val signedIn by viewModel.signedIn.collectAsState()
    val account by viewModel.account.collectAsState()

    val automix by AppSettings.smartFadeEnabled.collectAsState()
    val automixModels by com.music.bitchord.playback.smart.AutomixModels.state.collectAsState()
    val crossfade by AppSettings.crossfadeSeconds.collectAsState()
    val autoplay by AppSettings.autoplay.collectAsState()
    val musicOnly by AppSettings.preferMusicOnly.collectAsState()
    val hideHomeVideos by AppSettings.hideHomeVideos.collectAsState()
    val skipSilence by AppSettings.skipSilence.collectAsState()
    val eqEnabled by AppSettings.equalizerEnabled.collectAsState()
    val spatial by AppSettings.spatialAudio.collectAsState()
    val loudness by AppSettings.loudnessNormalization.collectAsState()
    val usbDac by AppSettings.preferUsbDac.collectAsState()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsState()
    val lyricsSources by AppSettings.lyricsSources.collectAsState()
    val canvas by AppSettings.animatedCanvas.collectAsState()
    val cacheLimit by AppSettings.audioCacheLimitBytes.collectAsState()
    val connectEnabled by LanConnect.enabled.collectAsState()
    val party by ListenTogether.state.collectAsState()
    val context = LocalContext.current
    val nerdStats by AppSettings.showNerdStats.collectAsState()
    val themeId by TvSettings.tvTheme.collectAsState()
    val playerStyle by TvSettings.tvPlayerStyle.collectAsState()
    val uiScale by TvSettings.tvUiScale.collectAsState()
    val burnInProtection by TvSettings.tvBurnInProtection.collectAsState()
    val refreshRate by TvRefreshRateController.preference.collectAsState()
    val reduceMotion by AppSettings.reduceAnimation.collectAsState()
    val reduceTransparency by AppSettings.reduceDynamicBlur.collectAsState()

    var blurb by remember { mutableIntStateOf(DefaultBlurb) }
    var sheet by remember { mutableStateOf<SettingsSheet?>(null) }
    val update by AppUpdateChecker.available.collectAsState()

    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(top = TvDimensions.ContentTop),
    ) {
        Column(
            modifier = Modifier
                .weight(0.42f)
                .fillMaxHeight()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            TvAppMark(size = 120.dp)
            Spacer(modifier = Modifier.height(22.dp))
            AnimatedContent(
                targetState = blurb,
                transitionSpec = { fadeIn().togetherWith(fadeOut()) },
                label = "settingsBlurb",
            ) { text ->
                Text(
                    text = stringResource(text),
                    style = TvType.Callout,
                    color = TvGlass.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 272.dp),
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(0.58f)
                .fillMaxHeight(),
            contentPadding = PaddingValues(end = TvDimensions.SafeMarginHorizontal, bottom = 38.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            item { TvListHeader(stringResource(R.string.tv_account)) }
            item {
                TvListRow(
                    title = "YouTube Music",
                    value = if (signedIn) account?.name ?: stringResource(R.string.signed_in) else stringResource(R.string.sign_in),
                    onFocused = { blurb = R.string.tv_account_blurb },
                    onClick = onOpenAccount,
                )
            }

            item { TvListHeader(stringResource(R.string.playback)) }
            item {
                TvListRow(
                    title = stringResource(R.string.automix),
                    // Its models are fetched on first use; until then songs crossfade normally.
                    value = when (val models = automixModels) {
                        is com.music.bitchord.playback.smart.AutomixModels.State.Downloading ->
                            if (automix) stringResource(R.string.downloading_progress, (models.fraction * 100).toInt()) else tvOnOff(false)
                        com.music.bitchord.playback.smart.AutomixModels.State.Failed ->
                            if (automix) stringResource(R.string.tv_download_failed) else tvOnOff(false)
                        else -> tvOnOff(automix)
                    },
                    onFocused = { blurb = R.string.tv_automix_blurb },
                    onClick = { AppSettings.setSmartFadeEnabled(!automix) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.crossfade),
                    value = if (crossfade > 0) stringResource(R.string.seconds_short, crossfade) else stringResource(R.string.off),
                    onFocused = { blurb = R.string.tv_crossfade_blurb },
                    onClick = {
                        AppSettings.setCrossfadeSeconds(
                            when (crossfade) {
                                0 -> 3
                                3 -> 6
                                6 -> 10
                                else -> 0
                            },
                        )
                    },
                )
            }
            item {
                TvListRow(
                    title = sharedString(Res.string.autoplay),
                    value = tvOnOff(autoplay),
                    onFocused = { blurb = R.string.tv_autoplay_blurb },
                    // The player's own switch, which also adds or drops the suggested songs.
                    onClick = { mediaController?.toggleAutoplay() ?: AppSettings.setAutoplay(!autoplay) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.prefer_music_only),
                    value = tvOnOff(musicOnly),
                    onFocused = { blurb = R.string.prefer_music_only_subtitle },
                    onClick = { AppSettings.setPreferMusicOnly(!musicOnly) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.hide_home_videos),
                    value = tvOnOff(hideHomeVideos),
                    onFocused = { blurb = R.string.hide_home_videos_subtitle },
                    onClick = { AppSettings.setHideHomeVideos(!hideHomeVideos) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.skip_silence),
                    value = tvOnOff(skipSilence),
                    onFocused = { blurb = R.string.skip_silence_subtitle },
                    onClick = { AppSettings.setSkipSilence(!skipSilence) },
                )
            }

            item { TvListHeader(stringResource(R.string.tv_sound)) }
            item {
                TvListRow(
                    title = stringResource(R.string.equalizer),
                    value = tvOnOff(eqEnabled),
                    onFocused = { blurb = R.string.tv_equalizer_blurb },
                    onClick = { sheet = SettingsSheet.Equalizer },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.spatial_audio),
                    value = tvOnOff(spatial),
                    onFocused = { blurb = R.string.spatial_audio_subtitle },
                    onClick = { AppSettings.setSpatialAudio(!spatial) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.loudness_normalization),
                    value = tvOnOff(loudness),
                    onFocused = { blurb = R.string.loudness_normalization_subtitle },
                    onClick = { AppSettings.setLoudnessNormalization(!loudness) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.prefer_usb_dac),
                    value = tvOnOff(usbDac),
                    onFocused = { blurb = R.string.tv_usb_dac_blurb },
                    onClick = { AppSettings.setPreferUsbDac(!usbDac) },
                )
            }

            item { TvListHeader(stringResource(R.string.now_playing)) }
            item {
                TvListRow(
                    title = stringResource(R.string.synced_lyrics),
                    value = tvOnOff(syncedLyrics),
                    onFocused = { blurb = R.string.synced_lyrics_subtitle },
                    onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.lyrics_sources),
                    value = stringResource(R.string.tv_sources_on, lyricsSources.size),
                    onFocused = { blurb = R.string.tv_lyrics_sources_blurb },
                    onClick = { sheet = SettingsSheet.LyricsSources },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.animated_cover_art),
                    value = tvOnOff(canvas),
                    onFocused = { blurb = R.string.animated_cover_art_subtitle },
                    onClick = { AppSettings.setAnimatedCanvas(!canvas) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.show_nerd_stats),
                    value = tvOnOff(nerdStats),
                    onFocused = { blurb = R.string.show_nerd_stats_subtitle },
                    onClick = { AppSettings.setShowNerdStats(!nerdStats) },
                )
            }

            item { TvListHeader(stringResource(R.string.tv_display)) }
            item {
                TvListRow(
                    title = stringResource(R.string.appearance),
                    value = stringResource(AppThemeOption.fromId(themeId).title),
                    onFocused = { blurb = R.string.tv_theme_blurb },
                    onClick = { sheet = SettingsSheet.Theme },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.tv_player_background),
                    value = stringResource(playerStyle.label),
                    onFocused = { blurb = R.string.tv_player_background_blurb },
                    onClick = {
                        val styles = TvPlayerStyle.entries
                        TvSettings.setTvPlayerStyle(styles[(playerStyle.ordinal + 1) % styles.size])
                    },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.tv_burn_in_protection),
                    value = tvOnOff(burnInProtection),
                    onFocused = { blurb = R.string.tv_burn_in_protection_blurb },
                    onClick = { TvSettings.setTvBurnInProtection(!burnInProtection) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.tv_interface_size),
                    value = "${(uiScale * 100).roundToInt()}%" + if (uiScale == 1f) " · " + stringResource(R.string.tv_recommended) else "",
                    onFocused = { blurb = R.string.tv_interface_size_blurb },
                    onClick = {
                        val steps = listOf(0.8f, 0.9f, 1f, 1.1f, 1.2f, 1.3f)
                        val next = steps.firstOrNull { it > uiScale + 0.01f } ?: steps.first()
                        TvSettings.setTvUiScale(next)
                    },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.refresh_rate),
                    value = stringResource(refreshRate.label),
                    onFocused = { blurb = R.string.tv_refresh_rate_blurb },
                    onClick = { sheet = SettingsSheet.RefreshRate },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.reduce_animation),
                    value = tvOnOff(reduceMotion),
                    onFocused = { blurb = R.string.tv_reduce_motion_blurb },
                    onClick = { AppSettings.setReduceAnimation(!reduceMotion) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.reduce_dynamic_blur),
                    value = tvOnOff(reduceTransparency),
                    onFocused = { blurb = R.string.reduce_dynamic_blur_subtitle },
                    onClick = { AppSettings.setReduceDynamicBlur(!reduceTransparency) },
                )
            }

            item { TvListHeader(stringResource(R.string.storage)) }
            item {
                TvListRow(
                    title = stringResource(R.string.song_cache_limit),
                    value = if (cacheLimit == AppSettings.UNLIMITED_CACHE_LIMIT_BYTES) stringResource(R.string.song_cache_unlimited)
                    else cacheLabel(cacheLimit),
                    onFocused = { blurb = R.string.song_cache_limit_subtitle },
                    onClick = { AppSettings.setAudioCacheLimitBytes(nextCacheLimit(cacheLimit)) },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.clear_song_cache),
                    onFocused = { blurb = R.string.clear_song_cache_subtitle },
                    onClick = { sheet = SettingsSheet.ClearSongs },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.clear_image_cache),
                    onFocused = { blurb = R.string.clear_image_cache_subtitle },
                    onClick = {
                        val loader = SingletonImageLoader.get(context)
                        loader.memoryCache?.clear()
                        loader.diskCache?.clear()
                        Toast.makeText(context, R.string.image_cache_cleared, Toast.LENGTH_SHORT).show()
                    },
                )
            }

            item { TvListHeader(stringResource(R.string.tv_connections)) }
            item {
                TvListRow(
                    title = stringResource(R.string.listen_together),
                    value = party.code ?: stringResource(R.string.off),
                    onFocused = { blurb = R.string.listen_together_subtitle },
                    onClick = { sheet = SettingsSheet.Party },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.tv_devices),
                    value = tvOnOff(connectEnabled),
                    onFocused = { blurb = R.string.tv_connect_blurb },
                    onClick = { sheet = SettingsSheet.Connect },
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.scrobbling),
                    onFocused = { blurb = R.string.tv_scrobble_blurb },
                    onClick = { sheet = SettingsSheet.Scrobbling },
                )
            }

            item { TvListHeader(stringResource(R.string.tv_general)) }
            if (update != null) {
                item {
                    TvListRow(
                        title = stringResource(R.string.software_update),
                        value = stringResource(R.string.tv_update_value, update?.version.orEmpty()),
                        onFocused = { blurb = R.string.tv_update_blurb },
                        onClick = { sheet = SettingsSheet.Update },
                    )
                }
            }
            item {
                TvListRow(
                    title = stringResource(R.string.tv_setup_again),
                    onFocused = { blurb = R.string.tv_setup_again_blurb },
                    onClick = onRunSetupAgain,
                )
            }
            item {
                TvListRow(
                    title = stringResource(R.string.tv_about),
                    value = BuildConfig.VERSION_NAME,
                    onFocused = { blurb = DefaultBlurb },
                    onClick = { sheet = SettingsSheet.About },
                )
            }
        }
    }

    when (sheet) {
        SettingsSheet.Theme -> TvThemeDialog(onDismiss = { sheet = null })
        SettingsSheet.RefreshRate -> TvRefreshRateDialog(onDismiss = { sheet = null })
        SettingsSheet.Equalizer -> TvEqualizerDialog(onDismiss = { sheet = null })
        SettingsSheet.ClearSongs -> TvDialog(
            title = stringResource(R.string.clear_song_cache_title),
            message = stringResource(R.string.clear_song_cache_warning),
            onDismissRequest = { sheet = null },
        ) {
            TvDialogButton(
                text = stringResource(R.string.clear_song_cache),
                destructive = true,
                onClick = {
                    sheet = null
                    AudioCache.clear { Toast.makeText(context, R.string.song_cache_cleared, Toast.LENGTH_SHORT).show() }
                },
            )
            Spacer(modifier = Modifier.height(6.dp))
            TvDialogButton(text = stringResource(R.string.cancel), onClick = { sheet = null }, initialFocus = true)
        }
        SettingsSheet.Party -> TvPartyDialog(
            signedIn = signedIn,
            onSignIn = {
                sheet = null
                onOpenAccount()
            },
            onDismiss = { sheet = null },
        )
        SettingsSheet.Connect -> TvConnectDialog(onDismiss = { sheet = null })
        SettingsSheet.Scrobbling -> TvScrobbleDialog(onDismiss = { sheet = null })
        SettingsSheet.LyricsSources -> TvLyricsSourcesDialog(onDismiss = { sheet = null })
        SettingsSheet.Update -> update?.let { TvUpdateDialog(update = it, onDismiss = { sheet = null }) }
        SettingsSheet.About -> TvAboutDialog(onDismiss = { sheet = null })
        null -> Unit
    }
}

private const val Gigabyte = 1024L * 1024 * 1024

private fun cacheLabel(bytes: Long) = if (bytes < Gigabyte) "${bytes / (1024 * 1024)} MB" else "${bytes / Gigabyte} GB"

/** 512 MB, 1, 2, 5 and 10 GB, unlimited, then round again. */
internal fun nextCacheLimit(current: Long): Long {
    if (current == AppSettings.UNLIMITED_CACHE_LIMIT_BYTES) return AppSettings.DEFAULT_CACHE_LIMIT_BYTES
    return listOf(1L, 2L, 5L, 10L).map { it * Gigabyte }.firstOrNull { it > current }
        ?: AppSettings.UNLIMITED_CACHE_LIMIT_BYTES
}
