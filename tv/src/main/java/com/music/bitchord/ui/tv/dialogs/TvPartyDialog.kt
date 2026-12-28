package com.music.bitchord.ui.tv.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.R
import com.music.bitchord.data.listentogether.ListenTogether
import com.music.bitchord.data.listentogether.ParsedJamInvite
import com.music.bitchord.data.listentogether.PartyMember
import com.music.bitchord.data.listentogether.PartyPreview
import com.music.bitchord.ui.tv.auth.TvQrCodeView
import com.music.bitchord.ui.tv.components.TvDialog
import com.music.bitchord.ui.tv.components.TvDialogButton
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.TvTextField
import com.music.bitchord.ui.tv.components.tvInitialFocus
import com.music.bitchord.ui.tv.components.tvOnOff
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType
import kotlinx.coroutines.launch

/** Where someone outside a party has got to. */
private sealed interface PartyStep {
    data object Start : PartyStep
    data object EnterCode : PartyStep

    /** The invite names a server this TV doesn't use; nothing is sent to it until that is agreed. */
    data class OtherServer(val code: String, val server: String?) : PartyStep
    data class Confirm(val preview: PartyPreview, val server: String?) : PartyStep
}

/** Whether joining through [inviteServer] would leave the server this TV talks to now. */
internal fun changesPartyServer(inviteServer: String?, activeServer: String, customServer: String): Boolean {
    val target = inviteServer?.trim()?.trimEnd('/')
    return if (target.isNullOrBlank()) customServer.isNotBlank()
    else !target.equals(activeServer.trim().trimEnd('/'), ignoreCase = true)
}

/**
 * Listen Together on the TV. In a party, the screen is the invitation: a code to
 * scan from the sofa, the same code to read out, and who is here. Outside one,
 * it starts a party or joins one, by typed code or by an opened [invite].
 */
@Composable
fun TvPartyDialog(
    signedIn: Boolean,
    onSignIn: () -> Unit,
    onDismiss: () -> Unit,
    invite: ParsedJamInvite? = null,
) {
    val state by ListenTogether.state.collectAsState()
    val customServer by ListenTogether.customServerUrl.collectAsState()
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<PartyStep>(PartyStep.Start) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        ListenTogether.ensureConnected()
        ListenTogether.setScreenActive(true)
        onDispose { ListenTogether.setScreenActive(false) }
    }

    fun attempt(work: suspend () -> String?) {
        if (busy) return
        busy = true
        failure = null
        scope.launch {
            failure = work()
            busy = false
        }
    }

    fun preview(partyCode: String, server: String?) = attempt {
        ListenTogether.previewParty(partyCode, server)
            .onSuccess { step = PartyStep.Confirm(it, server) }
            .exceptionOrNull()?.message
    }

    LaunchedEffect(invite) {
        if (invite == null || !signedIn || state.code.equals(invite.code, ignoreCase = true)) return@LaunchedEffect
        val active = ListenTogether.activePartyServerBase() ?: ListenTogether.effectiveIdleServerBase()
        if (changesPartyServer(invite.serverUrl, active, customServer)) {
            step = PartyStep.OtherServer(invite.code, invite.serverUrl)
        } else {
            preview(invite.code, invite.serverUrl)
        }
    }

    if (!signedIn) {
        TvDialog(
            title = stringResource(R.string.listen_together),
            message = stringResource(R.string.listen_together_sign_in_footer),
            onDismissRequest = onDismiss,
        ) {
            TvDialogButton(text = stringResource(R.string.sign_in), onClick = onSignIn, initialFocus = true)
            Spacer(modifier = Modifier.height(6.dp))
            TvDialogButton(text = stringResource(R.string.cancel), onClick = onDismiss)
        }
        return
    }

    when (val at = step) {
        PartyStep.Start -> {
            val partyCode = state.code
            if (partyCode != null) {
                TvPartyRoom(partyCode, state, failure, onDismiss)
            } else {
                TvDialog(
                    title = stringResource(R.string.listen_together),
                    message = failure ?: stringResource(R.string.listen_together_landing_subtitle),
                    onDismissRequest = onDismiss,
                ) {
                    TvDialogButton(
                        text = stringResource(
                            if (busy) R.string.listen_together_creating else R.string.listen_together_create_action,
                        ),
                        initialFocus = true,
                        onClick = { attempt { ListenTogether.createParty().exceptionOrNull()?.message } },
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    TvDialogButton(
                        text = stringResource(R.string.listen_together_join_existing),
                        onClick = {
                            failure = null
                            step = PartyStep.EnterCode
                        },
                    )
                }
            }
        }

        PartyStep.EnterCode -> TvDialog(
            title = stringResource(R.string.listen_together_join),
            message = failure ?: stringResource(R.string.listen_together_code_footer),
            onDismissRequest = {
                failure = null
                step = PartyStep.Start
            },
        ) {
            TvTextField(
                value = code,
                onValueChange = { typed ->
                    code = typed.filter(Char::isLetterOrDigit).uppercase().take(ListenTogether.CODE_LENGTH)
                    failure = null
                },
                placeholder = stringResource(R.string.listen_together_code_hint),
                capitalization = KeyboardCapitalization.Characters,
                imeAction = ImeAction.Done,
                onImeAction = { if (code.length == ListenTogether.CODE_LENGTH) preview(code, null) },
                modifier = Modifier.tvInitialFocus(),
            )
            Spacer(modifier = Modifier.height(16.dp))
            TvDialogButton(
                text = stringResource(R.string.listen_together_join_action),
                enabled = code.length == ListenTogether.CODE_LENGTH,
                onClick = { preview(code, null) },
            )
        }

        is PartyStep.OtherServer -> TvDialog(
            title = stringResource(
                if (at.server == null) R.string.listen_together_official_server_dialog_title
                else R.string.listen_together_custom_server_dialog_title,
            ),
            message = failure ?: if (at.server == null) {
                stringResource(R.string.listen_together_official_server_dialog_message, at.code)
            } else {
                stringResource(R.string.listen_together_custom_server_dialog_message, at.server, at.code)
            },
            onDismissRequest = onDismiss,
        ) {
            TvDialogButton(
                text = stringResource(R.string.listen_together_custom_server_switch_and_join),
                onClick = { preview(at.code, at.server) },
            )
            Spacer(modifier = Modifier.height(6.dp))
            TvDialogButton(text = stringResource(R.string.cancel), onClick = onDismiss, initialFocus = true)
        }

        is PartyStep.Confirm -> {
            val party = at.preview
            TvDialog(
                title = if (party.hostName.isBlank()) stringResource(R.string.listen_together_join_question_unnamed)
                else stringResource(R.string.listen_together_join_question, party.hostName),
                message = failure
                    ?: stringResource(if (party.isFull) R.string.listen_together_full else R.string.listen_together_preview_footer),
                onDismissRequest = onDismiss,
            ) {
                if (!party.isFull) {
                    TvDialogButton(
                        text = stringResource(
                            if (busy) R.string.listen_together_joining else R.string.listen_together_join_action,
                        ),
                        initialFocus = true,
                        onClick = {
                            attempt {
                                join(party.code, at.server, state.inParty, customServer)
                                    .also { if (it == null) step = PartyStep.Start }
                            }
                        },
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
                TvDialogButton(
                    text = stringResource(R.string.listen_together_not_now),
                    onClick = onDismiss,
                    initialFocus = party.isFull,
                )
            }
        }
    }
}

/** Joins, and answers with what went wrong, or null. Someone already in a party keeps it if the new one refuses. */
private suspend fun join(code: String, server: String?, inParty: Boolean, customServer: String): String? {
    if (server == null && !inParty) return ListenTogether.joinParty(code).exceptionOrNull()?.message
    val target = ListenTogether.resolveSwitchTarget(server, customServer)
    return when (val result = ListenTogether.switchPartyWithRecovery(target, code)) {
        is ListenTogether.SwitchPartyResult.Success -> null
        is ListenTogether.SwitchPartyResult.TargetFailedRecovered -> result.targetError
        is ListenTogether.SwitchPartyResult.TargetFailedNoParty -> result.targetError
    }
}

@Composable
private fun TvPartyRoom(code: String, state: ListenTogether.State, failure: String?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    TvDialog(
        title = stringResource(R.string.listen_together_invite_title),
        message = failure ?: stringResource(R.string.listen_together_scan_qr_subtitle),
        width = 560.dp,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TvQrCodeView(content = ListenTogether.inviteLink(code), size = 160.dp)
                Text(
                    text = code.chunked(3).joinToString(" "),
                    style = TvType.LargeTitle.copy(fontSize = 26.sp, lineHeight = 32.sp),
                    color = TvGlass.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = if (state.connection == ListenTogether.Connection.LIVE) {
                        stringResource(R.string.listen_together_listening, state.members.size, state.maxMembers)
                    } else {
                        stringResource(R.string.listen_together_reconnecting)
                    },
                    style = TvType.Caption,
                    color = TvGlass.TextSecondary,
                )
                state.members.forEach { TvPartyMemberLine(it, isYou = it.memberId == state.you?.memberId) }
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
        if (state.you?.isHost == true) {
            TvListRow(
                title = stringResource(R.string.listen_together_host_only),
                value = tvOnOff(state.hostOnlyControl),
                onClick = { ListenTogether.setHostOnlyControl(!state.hostOnlyControl) },
            )
            Spacer(modifier = Modifier.height(6.dp))
        }
        TvDialogButton(text = stringResource(R.string.done), onClick = onDismiss, initialFocus = true)
        Spacer(modifier = Modifier.height(6.dp))
        TvDialogButton(
            text = stringResource(R.string.listen_together_leave),
            destructive = true,
            onClick = { scope.launch { ListenTogether.leaveParty() } },
        )
    }
}

@Composable
private fun TvPartyMemberLine(member: PartyMember, isYou: Boolean) {
    val role = listOfNotNull(
        if (isYou) stringResource(R.string.listen_together_you) else null,
        if (member.isHost) stringResource(R.string.listen_together_host) else null,
    ).joinToString(" · ")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = member.displayName,
            style = TvType.Body,
            color = if (member.connected || isYou) TvGlass.TextPrimary else TvGlass.TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (role.isNotEmpty()) Text(text = role, style = TvType.Body, color = TvGlass.TextSecondary, maxLines = 1)
    }
}
