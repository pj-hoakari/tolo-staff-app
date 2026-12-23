package dev.usbharu.tolo_staff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.usbharu.tolo_staff.feature.appshell.GuestAnnouncementsUiState
import dev.usbharu.tolo_staff.feature.guestannouncement.GuestAnnouncement

@Composable
internal fun GuestAnnouncementsScreen(
    state: GuestAnnouncementsUiState,
    onDraftChanged: (String) -> Unit,
    onSendClicked: () -> Unit,
    onRevokeConfirmed: (String) -> Unit,
    onRetry: () -> Unit,
) {
    var confirmingRevokeId by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .testTag("guest_announcements_screen"),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SectionCard {
                GuestAudiencePill()
                Text(
                    stringResource(R.string.guest_announcements_description),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = onDraftChanged,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("guest_announcement_input"),
                    label = { Text(stringResource(R.string.guest_announcement_input_label)) },
                    supportingText = {
                        Text(
                            stringResource(
                                R.string.guest_announcement_length_format,
                                state.draftLength,
                                state.maxDraftLength,
                            )
                        )
                    },
                    isError = state.draftLength > state.maxDraftLength,
                    enabled = !state.isSending,
                    minLines = 3,
                    maxLines = 8,
                )
                state.sendErrorMessage?.let { ErrorText(it, "guest_announcement_send_error") }
                Button(
                    onClick = onSendClicked,
                    enabled = state.canSend,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("guest_announcement_send_button"),
                ) {
                    Text(
                        stringResource(
                            if (state.isSending) R.string.guest_announcement_sending else R.string.guest_announcement_send
                        )
                    )
                }
            }
        }
        item {
            Text(
                stringResource(R.string.guest_announcements_sent_section),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.revokeErrorMessage?.let { message ->
            item { ErrorText(message, "guest_announcement_revoke_error") }
        }
        state.loadErrorMessage?.let { message ->
            item {
                SectionCard {
                    ErrorText(message, "guest_announcements_load_error")
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("guest_announcements_retry_button"),
                    ) {
                        Text(stringResource(R.string.guest_announcements_retry))
                    }
                }
            }
        }
        if (state.announcements.isEmpty() && state.loadErrorMessage == null) {
            item {
                if (state.isLoading) {
                    LoadingCard(message = stringResource(R.string.loading_message))
                } else {
                    SectionCard {
                        Text(
                            stringResource(R.string.guest_announcements_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        items(state.announcements, key = { it.id }) { announcement ->
            GuestAnnouncementCard(
                announcement = announcement,
                isRevoking = state.revokingId == announcement.id,
                canRevoke = state.revokingId == null,
                onRevokeClicked = { confirmingRevokeId = announcement.id },
            )
        }
    }

    confirmingRevokeId?.let { announcementId ->
        AlertDialog(
            onDismissRequest = { confirmingRevokeId = null },
            title = { Text(stringResource(R.string.guest_announcement_revoke_dialog_title)) },
            text = { Text(stringResource(R.string.guest_announcement_revoke_dialog_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingRevokeId = null
                        onRevokeConfirmed(announcementId)
                    },
                    modifier = Modifier.testTag("guest_announcement_revoke_confirm_button"),
                ) {
                    Text(stringResource(R.string.guest_announcement_revoke), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRevokeId = null }) {
                    Text(stringResource(R.string.logout_dialog_cancel))
                }
            },
        )
    }
}

@Composable
internal fun GuestAudiencePill() {
    InfoPill(
        text = stringResource(R.string.guest_announcements_audience),
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    )
}

@Composable
private fun GuestAnnouncementCard(
    announcement: GuestAnnouncement,
    isRevoking: Boolean,
    canRevoke: Boolean,
    onRevokeClicked: () -> Unit,
) {
    SectionCard(testTag = "guest_announcement_${announcement.id}") {
        Text(announcement.body)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = AndroidTimestampFormatter.format(announcement.sentAtLabel).orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = onRevokeClicked,
                enabled = canRevoke,
                modifier = Modifier.testTag("guest_announcement_revoke_${announcement.id}"),
            ) {
                Text(
                    stringResource(
                        if (isRevoking) R.string.guest_announcement_revoking else R.string.guest_announcement_revoke
                    )
                )
            }
        }
    }
}

@Composable
private fun ErrorText(message: String, testTag: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.testTag(testTag),
    )
}
