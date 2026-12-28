package com.music.bitchord.ui.tv.dialogs

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.R
import com.music.bitchord.connect.LanConnect
import com.music.bitchord.connect.PairingRequest
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.audio_output
import com.music.bitchord.sharedui.resources.audio_output_playing
import com.music.bitchord.ui.player.connectIcon
import com.music.bitchord.ui.tv.auth.TvPhone
import com.music.bitchord.ui.tv.auth.TvPhones
import com.music.bitchord.ui.tv.components.TvActivityIndicator
import com.music.bitchord.ui.tv.components.TvDialog
import com.music.bitchord.ui.tv.components.TvDialogButton
import com.music.bitchord.ui.tv.components.TvListHeader
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.tvInitialFocus
import com.music.bitchord.ui.tv.components.tvOnOff
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource as sharedString

/** A computer on this network asking to pair: both screens show the same code. */
@Composable
fun TvPairingDialog(request: PairingRequest) {
    TvDialog(
        title = stringResource(R.string.connect_pair_title, request.name),
        message = stringResource(R.string.connect_pair_body, request.name),
        onDismissRequest = request::decline,
    ) {
        TvPairingCode(request.code)
        Spacer(modifier = Modifier.height(21.dp))
        TvDialogButton(text = stringResource(R.string.connect_pair_accept), onClick = request::accept)
        Spacer(modifier = Modifier.height(6.dp))
        // Focus starts here: this appears unasked, and a stray press must not pair.
        TvDialogButton(
            text = stringResource(R.string.connect_pair_decline),
            onClick = request::decline,
            initialFocus = true,
        )
    }
}

/** Where the music plays: this TV, or a paired phone or computer that is on now. */
@Composable
fun TvOutputDialog(onDismiss: () -> Unit) {
    val peers by LanConnect.peers.collectAsState()
    val speaker by LanConnect.speakerPeer.collectAsState()
    val volume by LanConnect.speakerVolume.collectAsState()
    var managing by remember { mutableStateOf(false) }
    if (managing) {
        TvConnectDialog(onDismiss = { managing = false })
        return
    }
    TvDialog(title = sharedString(Res.string.audio_output), onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            TvListRow(
                title = stringResource(R.string.tv_this_tv),
                subtitle = if (speaker == null) sharedString(Res.string.audio_output_playing) else null,
                leadingIcon = Icons.Rounded.Tv,
                trailingIcon = if (speaker == null) Icons.Rounded.Check else null,
                modifier = Modifier.tvInitialFocus(speaker == null),
                onClick = {
                    LanConnect.leavePeer()
                    onDismiss()
                },
            )
            peers.forEach { peer ->
                val active = peer.id == speaker
                TvListRow(
                    title = peer.name,
                    subtitle = when {
                        active -> sharedString(Res.string.audio_output_playing)
                        peer.state?.active == true && peer.state?.playing == true ->
                            stringResource(R.string.connect_peer_playing, peer.state?.track?.title.orEmpty())
                        else -> stringResource(R.string.connect_peer_connected)
                    },
                    leadingIcon = connectIcon(peer.form),
                    trailingIcon = if (active) Icons.Rounded.Check else null,
                    modifier = Modifier.tvInitialFocus(active),
                    onClick = {
                        LanConnect.selectPeer(peer.id)
                        onDismiss()
                    },
                )
            }
            // The remote's own volume buttons only reach this TV.
            volume?.let { level ->
                TvListRow(
                    title = stringResource(R.string.tv_volume),
                    value = "‹  ${(level * 100).roundToInt()}%  ›",
                    modifier = Modifier.onKeyEvent { event ->
                        val step = when (event.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> -0.05f
                            KeyEvent.KEYCODE_DPAD_RIGHT -> 0.05f
                            else -> return@onKeyEvent false
                        }
                        if (event.type == KeyEventType.KeyDown) LanConnect.setPeerVolume((level + step).coerceIn(0f, 1f))
                        true
                    },
                    onClick = {},
                )
            }
            TvListRow(
                title = stringResource(R.string.tv_devices),
                leadingIcon = Icons.Rounded.Devices,
                onClick = { managing = true },
            )
        }
    }
}

/** The phones and computers paired with this TV, and how to add one. */
@Composable
fun TvConnectDialog(onDismiss: () -> Unit) {
    val enabled by LanConnect.enabled.collectAsState()
    val name by LanConnect.name.collectAsState()
    val peers by LanConnect.peers.collectAsState()
    val paired by LanConnect.paired.collectAsState()
    val strangers by LanConnect.strangers.collectAsState()
    val nearby by TvPhones.nearby.collectAsState()
    var asking by remember { mutableStateOf<TvPhone?>(null) }
    var code by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(asking) {
        val phone = asking ?: return@LaunchedEffect
        code = null
        failed = !TvPhones.pair(phone) { code = it }
        asking = null
    }

    asking?.let { phone ->
        TvDialog(
            title = stringResource(R.string.connect_pair_title, phone.name),
            message = stringResource(R.string.tv_phone_approve, phone.name),
            onDismissRequest = { asking = null },
        ) {
            code?.let { TvPairingCode(it) } ?: TvActivityIndicator()
            Spacer(modifier = Modifier.height(21.dp))
            TvDialogButton(text = stringResource(R.string.cancel), onClick = { asking = null }, initialFocus = true)
        }
        return
    }

    val unpaired = if (enabled) nearby.filter { phone -> phone.id in strangers || paired.none { it.id == phone.id } } else emptyList()
    TvDialog(
        title = stringResource(R.string.tv_devices),
        message = stringResource(if (failed) R.string.tv_phone_failed else R.string.tv_connect_blurb),
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            TvListRow(
                title = stringResource(R.string.tv_connect_visible),
                value = tvOnOff(enabled),
                modifier = Modifier.tvInitialFocus(),
                onClick = { LanConnect.setEnabled(!enabled) },
            )
            unpaired.forEach { phone ->
                TvListRow(
                    title = phone.name,
                    value = stringResource(R.string.connect_pair_accept),
                    leadingIcon = Icons.Rounded.PhoneAndroid,
                    onClick = { asking = phone },
                )
            }
            if (paired.isNotEmpty()) TvListHeader(stringResource(R.string.drive_devices_header))
            paired.forEach { device ->
                TvListRow(
                    title = device.name,
                    subtitle = stringResource(
                        if (peers.any { it.id == device.id }) R.string.connect_peer_connected else R.string.connect_peer_away,
                    ),
                    leadingIcon = connectIcon(device.form),
                    value = stringResource(R.string.connect_forget),
                    onClick = { LanConnect.forget(device.id) },
                )
            }
        }
        if (enabled) {
            listOfNotNull(
                if (unpaired.isEmpty()) stringResource(R.string.tv_connect_phone_how) else null,
                stringResource(R.string.tv_connect_how, name),
            ).forEach { how ->
                Text(
                    text = how,
                    style = TvType.Caption,
                    color = TvGlass.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 13.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        TvDialogButton(text = stringResource(R.string.done), onClick = onDismiss)
    }
}

@Composable
internal fun TvPairingCode(code: String) = Text(
    text = code.chunked(3).joinToString(" "),
    style = TvType.LargeTitle.copy(fontSize = 40.sp, lineHeight = 46.sp),
    color = TvGlass.TextPrimary,
)
