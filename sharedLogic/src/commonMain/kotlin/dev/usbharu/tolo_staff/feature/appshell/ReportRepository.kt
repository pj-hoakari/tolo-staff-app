package dev.usbharu.tolo_staff.feature.appshell

import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.MAX_STAFF_MESSAGE_CODE_POINTS
import dev.usbharu.tolo_staff.streaming.NoOpOperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.OperationEntityType
import dev.usbharu.tolo_staff.streaming.OperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.OperationsSession
import dev.usbharu.tolo_staff.streaming.STAFF_CONVERSATION_THREAD_ID
import dev.usbharu.tolo_staff.streaming.compareIsoTimestamps
import dev.usbharu.tolo_staff.streaming.toIsoString
import dev.usbharu.tolo_staff.streaming.unicodeCodePointCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import tolo.operation.v1.Audience
import tolo.operation.v1.ListStaffMessagesRequest
import tolo.operation.v1.ReportPriority
import tolo.operation.v1.SendStaffReportRequest
import tolo.operation.v1.StaffMessage
import tolo.operation.v1.StaffMessageKind
import tolo.operation.v1.invoke

interface ReportRepository {
    fun observeRelevantReports(currentStaffId: String): Flow<List<RelevantReport>>

    suspend fun listRelevantReports(currentStaffId: String): List<RelevantReport>

    suspend fun submitReport(
        currentStaffId: String,
        title: String,
        summary: String,
        priorityLabel: String,
    ): SubmittedReport
}

data class RelevantReport(
    val reportId: String,
    val threadId: String,
    val authorStaffId: String,
    val title: String,
    val summary: String,
    val priorityLabel: String,
    val createdAtLabel: String? = null,
)

data class SubmittedReport(
    val reportId: String,
    val threadId: String,
    val createdAtLabel: String? = null,
)

class NoOpReportRepository : ReportRepository {
    override fun observeRelevantReports(currentStaffId: String): Flow<List<RelevantReport>> = flow { emit(emptyList()) }

    override suspend fun listRelevantReports(currentStaffId: String): List<RelevantReport> = emptyList()

    override suspend fun submitReport(
        currentStaffId: String,
        title: String,
        summary: String,
        priorityLabel: String,
    ): SubmittedReport = error("Report submission is not available")
}

class GrpcReportRepository(
    private val fetchRelevantReports: suspend (String) -> List<RelevantReport>,
    private val submitReportRequest: suspend (String, String, String, String) -> SubmittedReport,
    private val changeNotifier: OperationsChangeNotifier = NoOpOperationsChangeNotifier(),
) : ReportRepository {
    private val logger = AppLogger.withTag("GrpcReportRepository")

    override fun observeRelevantReports(currentStaffId: String): Flow<List<RelevantReport>> = flow {
        emit(listRelevantReports(currentStaffId))
        changeNotifier.observeStaff(currentStaffId).collect { change ->
            if (
                change.entityType == OperationEntityType.REPORT ||
                change.entityType == OperationEntityType.UNKNOWN
            ) {
                try {
                    emit(listRelevantReports(currentStaffId))
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    logger.warn(throwable) {
                        "Failed to refresh relevant reports; keeping previous data: currentStaffId=$currentStaffId"
                    }
                }
            }
        }
    }

    override suspend fun listRelevantReports(currentStaffId: String): List<RelevantReport> =
        fetchRelevantReports(currentStaffId)
            .distinctBy { it.reportId }
            .sortedWith { a, b ->
                val timestampOrder = compareIsoTimestamps(b.createdAtLabel, a.createdAtLabel)
                if (timestampOrder != 0) timestampOrder else b.reportId.compareTo(a.reportId)
            }
            .also {
                logger.debug {
                    "Fetched relevant reports via gRPC: currentStaffId=$currentStaffId, count=${it.size}"
                }
            }

    override suspend fun submitReport(
        currentStaffId: String,
        title: String,
        summary: String,
        priorityLabel: String,
    ): SubmittedReport {
        val normalizedTitle = title.trim()
        require(normalizedTitle.isNotEmpty()) { "報告のタイトルを入力してください" }
        val normalizedSummary = summary.trim()
        val body = buildReportBody(normalizedTitle, normalizedSummary)
        require(body.unicodeCodePointCount() <= MAX_STAFF_MESSAGE_CODE_POINTS) {
            "報告は${MAX_STAFF_MESSAGE_CODE_POINTS}文字以内で入力してください"
        }
        return submitReportRequest(currentStaffId, normalizedTitle, normalizedSummary, priorityLabel)
            .also {
                logger.debug {
                    "Submitted report via gRPC: currentStaffId=$currentStaffId, reportId=${it.reportId}, threadId=${it.threadId}"
                }
            }
    }
}

internal fun createGrpcReportRepository(
    eventClient: ConnectCommunicationClient,
    session: OperationsSession,
    changeNotifier: OperationsChangeNotifier,
): GrpcReportRepository = GrpcReportRepository(
    fetchRelevantReports = { _ ->
        val scope = session.current
        if (scope.eventId.isBlank() || scope.tenantId.isBlank()) {
            emptyList()
        } else {
            val messages = eventClient.staffCommunicationService.ListStaffMessages(
                ListStaffMessagesRequest {
                    eventId = scope.eventId
                    tenantId = scope.tenantId
                    audience = Audience.AUDIENCE_STAFF
                }
            ).messages
            messages.toRelevantReportsNewestFirst()
        }
    },
    submitReportRequest = { _, title, summary, priorityLabel ->
        val scope = session.current
        require(scope.eventId.isNotBlank() && scope.tenantId.isNotBlank()) {
            "イベントセッションが初期化されていません"
        }
        val response = eventClient.staffCommunicationService.SendStaffReport(
            SendStaffReportRequest {
                eventId = scope.eventId
                tenantId = scope.tenantId
                body = buildReportBody(title, summary)
                priority = reportPriorityFromLabel(priorityLabel)
            }
        )
        response.toSubmittedReport()
    },
    changeNotifier = changeNotifier,
)

internal fun List<StaffMessage>.toRelevantReportsNewestFirst(): List<RelevantReport> =
    filter { it.kind == StaffMessageKind.STAFF_MESSAGE_KIND_REPORT }
        .distinctBy { it.messageId }
        .sortedWith(
            compareByDescending<StaffMessage> { it.sentAt.seconds }
                .thenByDescending { it.sentAt.nanos }
                .thenBy { it.messageId }
        )
        .mapNotNull { it.toRelevantReport() }

internal fun StaffMessage.toRelevantReport(): RelevantReport? {
    if (kind != StaffMessageKind.STAFF_MESSAGE_KIND_REPORT) {
        return null
    }
    val content = body.trim()
    val lines = content.lines()
    val firstLine = lines.firstOrNull()?.trim().orEmpty()
    val title = firstLine.ifBlank { DEFAULT_REPORT_TITLE }
    val summary = if (lines.size > 1) {
        lines.drop(1).joinToString("\n").trim()
    } else {
        ""
    }
    return RelevantReport(
        reportId = messageId,
        threadId = STAFF_CONVERSATION_THREAD_ID,
        authorStaffId = senderUserId,
        title = title,
        summary = summary,
        priorityLabel = priority.toReportPriorityLabel(),
        createdAtLabel = sentAt.toIsoString().takeIf { it.isNotBlank() },
    )
}

internal fun StaffMessage.toSubmittedReport(): SubmittedReport = SubmittedReport(
    reportId = messageId,
    threadId = STAFF_CONVERSATION_THREAD_ID,
    createdAtLabel = sentAt.toIsoString().takeIf { it.isNotBlank() },
)

internal fun ReportPriority.toReportPriorityLabel(): String = when (this) {
    ReportPriority.REPORT_PRIORITY_LOW -> "低"
    ReportPriority.REPORT_PRIORITY_MEDIUM -> "通常"
    ReportPriority.REPORT_PRIORITY_HIGH -> "高"
    ReportPriority.REPORT_PRIORITY_CRITICAL -> "緊急"
    ReportPriority.REPORT_PRIORITY_UNSPECIFIED,
    is ReportPriority.UNRECOGNIZED,
    -> ""
}

internal fun reportPriorityFromLabel(label: String): ReportPriority {
    val normalized = label.trim().uppercase()
    return when (normalized) {
        "",
        "通常",
        "MEDIUM",
        "REPORT_PRIORITY_MEDIUM",
        -> ReportPriority.REPORT_PRIORITY_MEDIUM

        "低",
        "LOW",
        "REPORT_PRIORITY_LOW",
        -> ReportPriority.REPORT_PRIORITY_LOW

        "高",
        "HIGH",
        "REPORT_PRIORITY_HIGH",
        -> ReportPriority.REPORT_PRIORITY_HIGH

        "緊急",
        "CRITICAL",
        "REPORT_PRIORITY_CRITICAL",
        -> ReportPriority.REPORT_PRIORITY_CRITICAL

        else -> ReportPriority.REPORT_PRIORITY_MEDIUM
    }
}

internal fun buildReportBody(title: String, summary: String): String {
    val normalizedTitle = title.trim()
    val normalizedSummary = summary.trim()
    return if (normalizedSummary.isBlank()) {
        normalizedTitle
    } else {
        "$normalizedTitle\n$normalizedSummary"
    }
}

private const val DEFAULT_REPORT_TITLE = "報告"
