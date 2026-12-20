package dev.usbharu.tolo_staff

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.usbharu.tolo_staff.feature.appshell.ReportDetailUiModel
import dev.usbharu.tolo_staff.feature.appshell.ReportFlowStep
import dev.usbharu.tolo_staff.feature.appshell.ReportsTabUiState

private val ReportUrgencyOptions = listOf(
    R.string.urgency_low,
    R.string.urgency_normal,
    R.string.urgency_high,
    R.string.urgency_critical,
)

@Composable
internal fun ReportTypeSelectionScreen(
    state: ReportsTabUiState,
    onTypeSelected: (String) -> Unit,
    onReportSelected: (String) -> Unit,
    isLoading: Boolean = false,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("report_type_queue"),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ScreenHeader(
                title = stringResource(R.string.reports_title),
                description = stringResource(R.string.reports_type_description),
            )
        }
        if (isLoading && state.reportTypes.isEmpty()) {
            item {
                LoadingCard(message = stringResource(R.string.loading_message))
            }
        } else if (state.reportTypes.isEmpty()) {
            item {
                SectionCard {
                    Text(
                        stringResource(R.string.reports_unavailable),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(state.reportTypes, key = { "report_type:${it.id}" }) { reportType ->
                SectionCard(
                    onClick = { onTypeSelected(reportType.id) },
                    testTag = "report_type_${reportType.id}",
                ) {
                    Text(reportType.title, fontWeight = FontWeight.SemiBold)
                    Text(reportType.detailText, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            ScreenHeader(
                title = stringResource(R.string.reports_related_title),
                description = stringResource(R.string.reports_related_description),
            )
        }
        when {
            isLoading || state.isLoadingRelatedReports -> item {
                LoadingCard(message = stringResource(R.string.reports_related_loading))
            }

            state.reportsErrorMessage != null -> item {
                SectionCard {
                    val errorMessage = state.reportsErrorMessage.orEmpty()
                    Text(errorMessage, color = MaterialTheme.colorScheme.error)
                }
            }

            state.relatedReports.isEmpty() -> item {
                SectionCard {
                    Text(stringResource(R.string.reports_related_empty))
                }
            }

            else -> items(state.relatedReports, key = { "related_report:${it.reportId}" }) { report ->
                val ownReportBadge: (@Composable () -> Unit)? = if (report.isAuthoredByCurrentStaff) {
                    {
                        Text(
                            text = stringResource(R.string.reports_own_report),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    null
                }
                SectionCard(
                    onClick = { onReportSelected(report.reportId) },
                    testTag = "related_report_${report.reportId}",
                ) {
                    ReportMetadataBlock(
                        title = report.title,
                        priorityLabel = report.priorityLabel,
                        summary = report.summary,
                        targetLabel = report.targetLabel,
                        authorName = report.authorName,
                        timeLabel = report.timeLabel,
                        titleTrailing = ownReportBadge,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ReportDraftInputScreen(
    state: ReportsTabUiState,
    onCommentChanged: (String) -> Unit,
    onUrgencySelected: (String) -> Unit,
    onReportSubmitted: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("report_draft_list"),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            val defaultDescription = stringResource(R.string.report_draft_default_description)
            ScreenHeader(
                title = stringResource(R.string.report_draft_title),
                description = state.draft.templateText.ifBlank { defaultDescription },
            )
        }
        item {
            LabeledTextField(
                label = stringResource(R.string.report_comment_label),
                value = state.draft.comment,
                onValueChanged = onCommentChanged,
                placeholder = stringResource(R.string.report_comment_placeholder),
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.report_urgency_label), fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReportUrgencyOptions.forEach { labelRes ->
                        val label = stringResource(labelRes)
                        FilterChip(
                            selected = state.draft.urgencyLabel == label,
                            onClick = { onUrgencySelected(label) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
        if (state.isSubmittingReport) {
            item {
                Row(
                    modifier = Modifier.testTag("report_submitting_indicator"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        stringResource(R.string.report_submitting),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        state.reportSubmitErrorMessage?.takeIf { it.isNotBlank() }?.let { errorMessage ->
            item {
                Text(
                    text = errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("report_error_message")
                )
            }
        }
        item {
            Button(
                onClick = onReportSubmitted,
                enabled = !state.isSubmittingReport,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("report_draft_submit_button")
            ) {
                Text(stringResource(R.string.report_submit_button))
            }
        }
    }
}

@Composable
internal fun ReportDetailScreen(
    report: ReportDetailUiModel,
    onOpenThread: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("report_detail_screen"),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ScreenHeader(
                title = stringResource(R.string.report_detail_title),
                description = stringResource(R.string.report_detail_description),
            )
        }
        item {
            SectionCard {
                ReportMetadataBlock(
                    title = report.title,
                    priorityLabel = report.priorityLabel,
                    summary = report.summary,
                    targetLabel = report.targetLabel,
                    authorName = report.authorName,
                    timeLabel = report.timeLabel,
                    titleModifier = Modifier.testTag("report_detail_title"),
                    summaryModifier = Modifier.testTag("report_detail_summary"),
                )
            }
        }
        if (report.detailPlaceholderMessage.isNotBlank()) {
            item {
                SectionCard {
                    Text(
                        report.detailPlaceholderMessage,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("report_detail_placeholder")
                    )
                }
            }
        }
        item {
            Button(
                onClick = onOpenThread,
                modifier = Modifier.testTag("report_detail_open_thread_button")
            ) {
                Text(stringResource(R.string.report_open_thread))
            }
        }
    }
}

@Composable
internal fun reportTitleForStep(step: ReportFlowStep): String =
    when (step) {
        ReportFlowStep.TYPE_SELECTION -> stringResource(R.string.reports_title)
        ReportFlowStep.DRAFT_INPUT -> stringResource(R.string.report_draft_title)
    }
