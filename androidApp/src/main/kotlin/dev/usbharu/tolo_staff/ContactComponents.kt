package dev.usbharu.tolo_staff

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.usbharu.tolo_staff.feature.appshell.ContactThreadSummaryUiModel
import dev.usbharu.tolo_staff.feature.appshell.ThreadMessageUiModel

@Composable
internal fun ContactThreadSummaryContent(
    thread: ContactThreadSummaryUiModel,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(thread.title, fontWeight = FontWeight.SemiBold)
            if (thread.lastMessagePreview.isNotBlank()) {
                Text(
                    text = thread.lastMessagePreview,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (thread.unreadCount > 0) {
            Text(
                text = thread.unreadCount.toString(),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
internal fun ReportMetadataBlock(
    title: String,
    priorityLabel: String?,
    summary: String,
    targetLabel: String,
    authorName: String,
    timeLabel: String?,
    titleModifier: Modifier = Modifier,
    summaryModifier: Modifier = Modifier,
    summaryMaxLines: Int = Int.MAX_VALUE,
    titleTrailing: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = titleModifier.weight(1f),
            )
            titleTrailing?.invoke()
        }
        priorityLabel?.takeIf { it.isNotBlank() }?.let { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = summary,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = summaryMaxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = summaryModifier,
        )
        Text(
            text = stringResource(R.string.report_metadata_format, targetLabel, authorName),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AndroidTimestampFormatter.format(timeLabel)?.let { formattedTime ->
            Text(
                text = formattedTime,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ThreadMessageBubble(
    message: ThreadMessageUiModel,
    onReportSelected: (String) -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isCurrentUser) {
            Arrangement.End
        } else {
            Arrangement.Start
        }
    ) {
        if (message.reportId != null && message.reportTitle != null && message.reportSummary != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .testTag("contact_chat_message_${message.id}"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = message.senderRoleLabel?.let {
                        stringResource(R.string.sender_with_role_format, message.senderName, it)
                    } ?: message.senderName,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium
                )
                ContactReportMessageCard(
                    message = message,
                    onReportSelected = onReportSelected,
                )
            }
        } else {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = when {
                        message.isSystemEvent -> MaterialTheme.colorScheme.surfaceVariant
                        message.isCurrentUser -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .testTag("contact_chat_message_${message.id}")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = message.senderRoleLabel?.let {
                            stringResource(R.string.sender_with_role_format, message.senderName, it)
                        } ?: message.senderName,
                        color = if (message.isCurrentUser) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        text = message.body,
                        color = if (message.isCurrentUser) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                    )
                    AndroidTimestampFormatter.format(message.timeLabel)?.let {
                        Text(
                            text = it,
                            color = if (message.isCurrentUser) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactReportMessageCard(
    message: ThreadMessageUiModel,
    onReportSelected: (String) -> Unit,
) {
    val reportId = message.reportId ?: return
    val reportTitle = message.reportTitle ?: return
    val reportSummary = message.reportSummary ?: return
    val reportAuthorName = message.reportAuthorName ?: return
    val reportTargetLabel = message.reportTargetLabel ?: return

    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.06f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onReportSelected(reportId) }
            .testTag("contact_report_message_$reportId"),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.report_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ReportMetadataBlock(
                title = reportTitle,
                priorityLabel = message.reportPriorityLabel,
                summary = reportSummary,
                targetLabel = reportTargetLabel,
                authorName = reportAuthorName,
                timeLabel = message.reportTimeLabel,
                summaryMaxLines = 3,
            )
        }
    }
}
