package dev.usbharu.tolo_staff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.usbharu.tolo_staff.feature.appshell.ContactTargetType
import dev.usbharu.tolo_staff.feature.appshell.ContactThreadDetailUiModel
import dev.usbharu.tolo_staff.feature.appshell.ContactThreadSummaryUiModel
import dev.usbharu.tolo_staff.feature.appshell.ContactsTabUiState

@Composable
internal fun ContactThreadListScreen(
    state: ContactsTabUiState,
    onThreadSelected: (String) -> Unit,
    onGuestAnnouncementsOpened: () -> Unit,
    isLoading: Boolean = false,
) {
    val activeThreads = remember(state.threads) {
        state.threads.filter { !it.isFormerAssignment }
    }
    val formerThreads = remember(state.threads) {
        state.threads.filter { it.isFormerAssignment }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ScreenHeader(
                title = stringResource(R.string.contacts_title),
                description = stringResource(R.string.contacts_list_description),
            )
        }
        item {
            SectionCard(
                onClick = onGuestAnnouncementsOpened,
                testTag = "guest_announcements_open",
            ) {
                GuestAudiencePill()
                Text(stringResource(R.string.guest_announcements_title), fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.guest_announcements_row_description),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (isLoading && state.threads.isEmpty() && state.formerAssignments.isEmpty()) {
            item {
                LoadingCard(message = stringResource(R.string.loading_message))
            }
        } else if (state.threads.isEmpty() && state.formerAssignments.isEmpty()) {
            item {
                SectionCard {
                    Text(
                        stringResource(R.string.contacts_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (activeThreads.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.contacts_current_section),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(activeThreads, key = { it.id }) { thread ->
                ContactThreadRow(thread, onThreadSelected)
            }
        }
        if (formerThreads.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.contacts_former_section),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(formerThreads, key = { it.id }) { thread ->
                ContactThreadRow(thread, onThreadSelected)
            }
        }
        items(state.formerAssignments, key = { it.id }) { assignment ->
            Text(assignment.summary, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ContactTargetSelectionScreen(
    state: ContactsTabUiState,
    onTargetTypeSelected: (ContactTargetType) -> Unit,
    isLoading: Boolean = false,
) {
    val selectedTargets = remember(state.availableTargets, state.selectedTargetType) {
        state.availableTargets.filter { it.type == state.selectedTargetType }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("contact_target_selection"),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ScreenHeader(
                title = stringResource(R.string.contact_target_title),
                description = stringResource(R.string.contact_target_description),
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ContactTypeChip(
                        title = stringResource(R.string.contact_target_type_place),
                        selected = state.selectedTargetType == ContactTargetType.PLACE,
                    ) {
                        onTargetTypeSelected(ContactTargetType.PLACE)
                    }
                    ContactTypeChip(
                        title = stringResource(R.string.contact_target_type_role),
                        selected = state.selectedTargetType == ContactTargetType.ROLE,
                    ) {
                        onTargetTypeSelected(ContactTargetType.ROLE)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ContactTypeChip(
                        title = stringResource(R.string.contact_target_type_headquarters),
                        selected = state.selectedTargetType == ContactTargetType.HEADQUARTERS,
                    ) {
                        onTargetTypeSelected(ContactTargetType.HEADQUARTERS)
                    }
                    ContactTypeChip(
                        title = stringResource(R.string.contact_target_type_user),
                        selected = state.selectedTargetType == ContactTargetType.USER,
                    ) {
                        onTargetTypeSelected(ContactTargetType.USER)
                    }
                }
            }
        }
        if (isLoading) {
            item {
                LoadingCard(message = stringResource(R.string.loading_message))
            }
        } else if (selectedTargets.isEmpty()) {
            item {
                SectionCard {
                    Text(
                        stringResource(R.string.contact_target_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(selectedTargets, key = { it.id }) { target ->
                SectionCard {
                    Text(target.displayName, fontWeight = FontWeight.SemiBold)
                    target.subtitle?.let {
                        Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ContactThreadDetailScreen(
    thread: ContactThreadDetailUiModel,
    onReportSelected: (String) -> Unit,
    onDraftChanged: (String) -> Unit,
    onSendClicked: () -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(thread.id, thread.messages.size) {
        if (thread.messages.isNotEmpty()) {
            listState.animateScrollToItem(thread.messages.size)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .testTag("contact_thread_detail")
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                SectionCard {
                    Text(thread.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(thread.target.displayName, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (thread.isFormerAssignment) {
                        Text(
                            stringResource(R.string.contacts_former_section),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!thread.canReply) {
                        Text(
                            text = stringResource(R.string.contact_thread_no_reply),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            items(thread.messages, key = { it.id }) { message ->
                ThreadMessageBubble(
                    message = message,
                    onReportSelected = onReportSelected,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = thread.draftMessage,
                onValueChange = onDraftChanged,
                modifier = Modifier
                    .weight(1f)
                    .testTag("contact_chat_message_input"),
                placeholder = { Text(stringResource(R.string.contact_chat_message_placeholder)) },
                enabled = thread.canReply,
                maxLines = 4,
            )
            Button(
                onClick = onSendClicked,
                enabled = thread.canReply && thread.draftMessage.isNotBlank(),
                modifier = Modifier.testTag("contact_chat_send_button")
            ) {
                Text(stringResource(R.string.contact_chat_send))
            }
        }
    }
}

@Composable
private fun ContactThreadRow(
    thread: ContactThreadSummaryUiModel,
    onThreadSelected: (String) -> Unit,
) {
    SectionCard(
        onClick = { onThreadSelected(thread.id) },
        testTag = "contact_thread_${thread.id}",
    ) {
        ContactThreadSummaryContent(thread = thread)
    }
}
