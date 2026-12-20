package dev.usbharu.tolo_staff

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.usbharu.tolo_staff.feature.appshell.InstructionSummaryUiModel

@Composable
internal fun InstructionHeroCard(
    titleLabel: String,
    title: String?,
    body: String,
    targetName: String?,
    priorityLabel: String?,
    statusLabel: String?,
    locationLabel: String?,
    attachmentSummary: String?,
    unreadCount: Int,
    identifier: String,
    onClick: () -> Unit,
) {
    SectionCard(
        onClick = onClick,
        testTag = identifier,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                titleLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                priorityLabel?.takeIf { it.isNotBlank() }?.let {
                    InfoPill(it, instructionPriorityContainerColor(it), instructionPriorityContentColor(it))
                }
                statusLabel?.takeIf { it.isNotBlank() }?.let {
                    InfoPill(it, instructionStatusContainerColor(it), instructionStatusContentColor(it))
                }
            }
        }

        title?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium,
            )
        }

        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
        )

        InstructionMetaSummary(
            targetName = targetName,
            locationLabel = locationLabel,
            attachmentSummary = attachmentSummary,
            unreadCount = unreadCount,
        )
    }
}

@Composable
internal fun FeaturedInstructionCard(
    instruction: InstructionSummaryUiModel,
    identifier: String,
    onClick: () -> Unit,
) {
    InstructionHeroCard(
        titleLabel = stringResource(R.string.home_instruction_card_title),
        title = instruction.title,
        body = instruction.preview,
        targetName = instruction.targetName,
        priorityLabel = instruction.priorityLabel,
        statusLabel = instruction.statusLabel,
        locationLabel = instruction.locationLabel,
        attachmentSummary = instruction.attachmentSummary,
        unreadCount = instruction.unreadCount,
        identifier = identifier,
        onClick = onClick,
    )
}

@Composable
internal fun EmptyInstructionCard(
    identifier: String,
) {
    SectionCard(
        testTag = identifier,
    ) {
        Text(
            stringResource(R.string.home_instruction_card_title),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
        )
        Text(
            stringResource(R.string.instruction_empty_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            stringResource(R.string.instruction_empty_description),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InstructionMetaSummary(
    targetName: String?,
    locationLabel: String?,
    attachmentSummary: String?,
    unreadCount: Int,
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        targetName?.takeIf { it.isNotBlank() }?.let {
            InstructionSecondaryPill(
                text = it,
                icon = Icons.Default.AccountCircle,
            )
        }
        locationLabel?.takeIf { it.isNotBlank() }?.let {
            InstructionSecondaryPill(
                text = it,
                icon = Icons.Default.LocationOn,
            )
        }
        attachmentSummary?.takeIf { it.isNotBlank() }?.let {
            InstructionSecondaryPill(
                text = it,
                icon = Icons.Default.AttachFile,
            )
        }
        if (unreadCount > 0) {
            InstructionSecondaryPill(
                text = stringResource(R.string.unread_count_format, unreadCount),
                icon = Icons.Default.MarkEmailUnread,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun InstructionSecondaryPill(
    text: String,
    icon: ImageVector,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.10f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun instructionPriorityContainerColor(priorityLabel: String): Color =
    when (priorityLabel) {
        "高" -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surface
    }

@Composable
private fun instructionPriorityContentColor(priorityLabel: String): Color =
    when (priorityLabel) {
        "高" -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

@Composable
private fun instructionStatusContainerColor(statusLabel: String): Color =
    when (statusLabel) {
        "対応中" -> MaterialTheme.colorScheme.primaryContainer
        "完了" -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surface
    }

@Composable
private fun instructionStatusContentColor(statusLabel: String): Color =
    when (statusLabel) {
        "対応中" -> MaterialTheme.colorScheme.onPrimaryContainer
        "完了" -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
