package dev.usbharu.tolo_staff

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.usbharu.tolo_staff.feature.appshell.InstructionDetailUiModel
import dev.usbharu.tolo_staff.feature.appshell.InstructionSummaryUiModel
import dev.usbharu.tolo_staff.feature.appshell.InstructionsTabUiState

@Composable
internal fun InstructionsListScreen(
    state: InstructionsTabUiState,
    onInstructionSelected: (String) -> Unit,
    isLoading: Boolean = false,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (isLoading && state.featuredInstruction == null && state.otherInstructions.isEmpty()) {
            item {
                LoadingCard(message = stringResource(R.string.loading_message))
            }
        } else {
            state.featuredInstruction?.let { instruction ->
                item {
                    FeaturedInstructionCard(
                        instruction = instruction,
                        identifier = "featured_instruction_card",
                        onClick = { onInstructionSelected(instruction.id) },
                    )
                }
            }
            if (state.featuredInstruction == null && state.otherInstructions.isEmpty()) {
                item {
                    EmptyInstructionCard(identifier = "instruction_empty_state")
                }
            }
            if (state.otherInstructions.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.instructions_other_title),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(state.otherInstructions, key = { it.id }) { instruction ->
                    InstructionListRow(instruction = instruction, onInstructionSelected = onInstructionSelected)
                }
            }
        }
    }
}

@Composable
internal fun InstructionDetailScreen(
    instruction: InstructionDetailUiModel,
    onThreadOpened: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            ScreenHeader(
                title = stringResource(R.string.instruction_detail_title),
                description = stringResource(R.string.instruction_detail_description),
            )
        }
        item {
            InstructionDetailHero(instruction = instruction)
        }
        if (instruction.threadId != null) {
            item {
                Button(
                    onClick = onThreadOpened,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("instruction_detail_open_thread_button")
                ) {
                    Text(stringResource(R.string.instruction_open_thread))
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun InstructionListRow(
    instruction: InstructionSummaryUiModel,
    onInstructionSelected: (String) -> Unit,
) {
    SectionCard(
        onClick = { onInstructionSelected(instruction.id) },
        testTag = "instruction_row_${instruction.id}",
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                    Text(instruction.title, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    instruction.preview,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            InfoPill(instruction.targetName)
            InfoPill(instruction.statusLabel)
            if (instruction.priorityLabel.isNotBlank()) {
                InfoPill(instruction.priorityLabel)
            }
            if (instruction.unreadCount > 0) {
                InfoPill(
                    text = stringResource(R.string.instruction_unread_badge, instruction.unreadCount),
                    emphasized = true,
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun InstructionDetailHero(instruction: InstructionDetailUiModel) {
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    instruction.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            InfoPill(
                text = instruction.statusLabel,
                emphasized = instruction.statusLabel == "対応中" || instruction.statusLabel == "完了",
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InfoPill(instruction.target.displayName)
            if (instruction.priorityLabel.isNotBlank()) {
                InfoPill(instruction.priorityLabel)
            }
            instruction.locationLabel?.let { locationLabel ->
                InfoPill(locationLabel)
            }
        }

        Text(
            instruction.body,
            style = MaterialTheme.typography.bodyLarge
        )

        instruction.locationLabel?.let {
            DetailInfoRow(
                icon = Icons.Default.Place,
                label = stringResource(R.string.instruction_location_label),
                value = it,
            )
        }
        instruction.attachmentSummary?.let {
            DetailInfoRow(
                icon = Icons.Default.TaskAlt,
                label = stringResource(R.string.instruction_attachment_label),
                value = it,
            )
        }
    }
}

@Composable
private fun DetailInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            Text(value)
        }
    }
}
