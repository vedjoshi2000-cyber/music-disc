package com.music.bitchord.ui.tv.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.music.bitchord.R
import com.music.bitchord.data.scrobbling.LastFM
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.tv.auth.TvQrCodeView
import com.music.bitchord.ui.tv.components.TvActivityIndicator
import com.music.bitchord.ui.tv.components.TvDialog
import com.music.bitchord.ui.tv.components.TvDialogButton
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.TvTextField
import com.music.bitchord.ui.tv.components.tvInitialFocus

private enum class ScrobbleSheet { Services, LastFm, ListenBrainz }

/** Last.fm and ListenBrainz, connected here: each device keeps its own sign-in. */
@Composable
fun TvScrobbleDialog(onDismiss: () -> Unit) {
    val lastfmEnabled by AppSettings.lastfmEnabled.collectAsState()
    val lastfmUser by AppSettings.lastfmUsername.collectAsState()
    val lastfmSession by AppSettings.lastfmSessionKey.collectAsState()
    val listenBrainzEnabled by AppSettings.listenBrainzEnabled.collectAsState()
    val listenBrainzToken by AppSettings.listenBrainzToken.collectAsState()
    val lastfmConnected = lastfmEnabled && lastfmSession.isNotBlank()
    val listenBrainzConnected = listenBrainzEnabled && listenBrainzToken.isNotBlank()
    var sheet by remember { mutableStateOf(ScrobbleSheet.Services) }

    when (sheet) {
        ScrobbleSheet.LastFm -> TvLastFmSignIn(onDone = { sheet = ScrobbleSheet.Services })
        ScrobbleSheet.ListenBrainz -> TvListenBrainzSignIn(onDone = { sheet = ScrobbleSheet.Services })
        ScrobbleSheet.Services -> TvDialog(
            title = stringResource(R.string.scrobbling),
            message = stringResource(R.string.tv_scrobble_blurb),
            onDismissRequest = onDismiss,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                TvListRow(
                    title = "Last.fm",
                    value = if (lastfmConnected) "$lastfmUser · ${stringResource(R.string.disconnect)}" else stringResource(R.string.tv_connect),
                    modifier = Modifier.tvInitialFocus(),
                    onClick = {
                        if (lastfmConnected) {
                            AppSettings.setLastfmEnabled(false)
                            AppSettings.setLastfmSessionKey("")
                            AppSettings.setLastfmUsername("")
                        } else {
                            sheet = ScrobbleSheet.LastFm
                        }
                    },
                )
                TvListRow(
                    title = "ListenBrainz",
                    value = if (listenBrainzConnected) stringResource(R.string.disconnect) else stringResource(R.string.tv_connect),
                    onClick = {
                        if (listenBrainzConnected) {
                            AppSettings.setListenBrainzEnabled(false)
                            AppSettings.setListenBrainzToken("")
                        } else {
                            sheet = ScrobbleSheet.ListenBrainz
                        }
                    },
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            TvDialogButton(text = stringResource(R.string.done), onClick = onDismiss)
        }
    }
}

/** Last.fm's web sign-in, with the page on a phone: scan, allow, and this finishes by itself. */
@Composable
private fun TvLastFmSignIn(onDone: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var page by remember(attempt) { mutableStateOf<String?>(null) }
    var failure by remember(attempt) { mutableStateOf<String?>(null) }

    // Leaving the dialog cancels this, and with it the waiting.
    LaunchedEffect(attempt) {
        runCatching {
            LastFM.initialize(apiKey = AppSettings.lastfmApiKey.value, secret = AppSettings.lastfmSecret.value)
        }.onFailure {
            failure = it.message
            return@LaunchedEffect
        }
        val token = LastFM.getToken().getOrElse {
            failure = it.message.orEmpty()
            return@LaunchedEffect
        }.token
        page = LastFM.getAuthUrl(token)
        LastFM.awaitSession(token)
            .onSuccess { auth ->
                AppSettings.setLastfmSessionKey(auth.session.key)
                AppSettings.setLastfmUsername(auth.session.name)
                AppSettings.setLastfmScrobbleEnabled(true)
                AppSettings.setLastfmNowPlaying(true)
                AppSettings.setLastfmEnabled(true)
                onDone()
            }
            .onFailure { failure = it.message.orEmpty() }
    }

    TvDialog(
        title = stringResource(R.string.tv_connect_service, "Last.fm"),
        message = failure?.ifBlank { stringResource(R.string.login_failed) }
            ?: stringResource(R.string.tv_lastfm_scan),
        onDismissRequest = onDone,
    ) {
        val url = page
        when {
            failure != null -> {
                TvDialogButton(text = stringResource(R.string.try_again), onClick = { attempt++ }, initialFocus = true)
                Spacer(modifier = Modifier.height(6.dp))
            }
            url == null -> TvActivityIndicator()
            else -> TvQrCodeView(content = url, size = 190.dp)
        }
        if (failure == null) Spacer(modifier = Modifier.height(18.dp))
        TvDialogButton(text = stringResource(R.string.cancel), onClick = onDone, initialFocus = failure == null)
    }
}

@Composable
private fun TvListenBrainzSignIn(onDone: () -> Unit) {
    var token by remember { mutableStateOf("") }
    val save = {
        if (token.isNotBlank()) {
            AppSettings.setListenBrainzToken(token.trim())
            AppSettings.setListenBrainzEnabled(true)
            onDone()
        }
    }
    TvDialog(
        title = stringResource(R.string.tv_connect_service, "ListenBrainz"),
        message = stringResource(R.string.tv_listenbrainz_token),
        onDismissRequest = onDone,
    ) {
        TvTextField(
            value = token,
            onValueChange = { token = it },
            placeholder = stringResource(R.string.listenbrainz_token),
            capitalization = KeyboardCapitalization.None,
            onImeAction = save,
            modifier = Modifier.tvInitialFocus(),
        )
        Spacer(modifier = Modifier.height(16.dp))
        TvDialogButton(text = stringResource(R.string.tv_connect), enabled = token.isNotBlank(), onClick = save)
        Spacer(modifier = Modifier.height(6.dp))
        TvDialogButton(text = stringResource(R.string.cancel), onClick = onDone)
    }
}
