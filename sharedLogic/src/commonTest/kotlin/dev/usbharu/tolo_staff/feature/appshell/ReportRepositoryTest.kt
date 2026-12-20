@file:OptIn(ExperimentalRpcApi::class, InternalRpcApi::class)

package dev.usbharu.tolo_staff.feature.appshell

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.NoOpOperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.OperationEntityType
import dev.usbharu.tolo_staff.streaming.OperationsChangeHead
import dev.usbharu.tolo_staff.streaming.OperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsSession
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlinx.io.write
import kotlinx.rpc.internal.utils.ExperimentalRpcApi
import kotlinx.rpc.internal.utils.InternalRpcApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import tolo.operation.v1.Audience
import tolo.operation.v1.ListStaffMessagesRequestInternal
import tolo.operation.v1.ListStaffMessagesResponse
import tolo.operation.v1.ListStaffMessagesResponseInternal
import tolo.operation.v1.ReportPriority
import tolo.operation.v1.StaffMessage
import tolo.operation.v1.StaffMessageKind
import tolo.operation.v1.invoke

class ReportRepositoryTest {
    @Test
    fun `grpc report repository returns fetched reports`() = runTest {
        val repository = GrpcReportRepository(
            { currentStaffId ->
                listOf(
                    RelevantReport(
                        reportId = "report-1",
                        threadId = "thread-1",
                        authorStaffId = currentStaffId,
                        title = "導線報告",
                        summary = "列整理を継続中",
                        priorityLabel = "高",
                        createdAtLabel = "2026-06-19T09:00:00Z",
                    )
                )
            },
            { _, _, _, _ -> SubmittedReport(reportId = "report-1", threadId = "thread-1") }
        )

        val reports = repository.listRelevantReports("tanaka")

        assertEquals(1, reports.size)
        assertEquals("report-1", reports.first().reportId)
        assertEquals("tanaka", reports.first().authorStaffId)
    }

    @Test
    fun `grpc report repository orders variable-precision timestamps chronologically`() = runTest {
        val repository = GrpcReportRepository(
            { currentStaffId ->
                listOf(
                    RelevantReport(
                        reportId = "whole",
                        threadId = "staff",
                        authorStaffId = currentStaffId,
                        title = "whole",
                        summary = "",
                        priorityLabel = "通常",
                        createdAtLabel = "2026-06-19T09:00:00Z",
                    ),
                    RelevantReport(
                        reportId = "half",
                        threadId = "staff",
                        authorStaffId = currentStaffId,
                        title = "half",
                        summary = "",
                        priorityLabel = "通常",
                        createdAtLabel = "2026-06-19T09:00:00.500Z",
                    ),
                    RelevantReport(
                        reportId = "short",
                        threadId = "staff",
                        authorStaffId = currentStaffId,
                        title = "short",
                        summary = "",
                        priorityLabel = "通常",
                        createdAtLabel = "2026-06-19T09:00:00.123Z",
                    ),
                )
            },
            { _, _, _, _ -> SubmittedReport(reportId = "report-1", threadId = "staff") }
        )

        val reports = repository.listRelevantReports("tanaka")

        assertEquals(listOf("half", "short", "whole"), reports.map { it.reportId })
    }

    @Test
    fun `grpc report repository surfaces fetch failures`() = runTest {
        val repository = GrpcReportRepository(
            { _ ->
                error("network down")
            },
            { _, _, _, _ -> SubmittedReport(reportId = "report-1", threadId = "thread-1") }
        )

        val error = assertFailsWith<IllegalStateException> {
            repository.listRelevantReports("tanaka")
        }

        assertEquals("network down", error.message)
    }

    @Test
    fun `grpc report repository returns submitted report ids`() = runTest {
        val repository = GrpcReportRepository(
            { emptyList() },
            { currentStaffId, title, summary, priorityLabel ->
                assertEquals("tanaka", currentStaffId)
                assertEquals("導線報告", title)
                assertEquals("列整理を継続中", summary)
                assertEquals("高", priorityLabel)
                SubmittedReport(
                    reportId = "report-created-1",
                    threadId = "thread-created-1",
                    createdAtLabel = "2026-06-22T00:00:00Z",
                )
            }
        )

        val report = repository.submitReport("tanaka", "導線報告", "列整理を継続中", "高")

        assertEquals("report-created-1", report.reportId)
        assertEquals("thread-created-1", report.threadId)
        assertEquals("2026-06-22T00:00:00Z", report.createdAtLabel)
    }


    @Test
    fun `grpc report repository surfaces submission failures`() = runTest {
        val repository = GrpcReportRepository(
            { emptyList() },
            { _, _, _, _ -> error("submit failed") }
        )

        val error = assertFailsWith<IllegalStateException> {
            repository.submitReport("tanaka", "導線報告", "列整理を継続中", "高")
        }

        assertEquals("submit failed", error.message)
    }

    @Test
    fun `rejects blank report titles`() = runTest {
        var called = false
        val repository = GrpcReportRepository(
            { emptyList() },
            { _, _, _, _ ->
                called = true
                SubmittedReport(reportId = "report-1", threadId = "staff")
            }
        )

        assertFailsWith<IllegalArgumentException> {
            repository.submitReport("tanaka", "   ", "summary", "通常")
        }
        assertEquals(false, called)
    }

    @Test
    fun `rejects report bodies longer than 2000 code points`() = runTest {
        var called = false
        val repository = GrpcReportRepository(
            { emptyList() },
            { _, _, _, _ ->
                called = true
                SubmittedReport(reportId = "report-1", threadId = "staff")
            }
        )

        assertFailsWith<IllegalArgumentException> {
            repository.submitReport("tanaka", "報告", "😀".repeat(2000), "通常")
        }
        assertEquals(false, called)
    }

    @Test
    fun `maps report staff messages newest first and ignores normal messages`() {
        val older = StaffMessage {
            messageId = "report-1"
            senderUserId = "tanaka"
            body = "混雑報告\n南口が混雑しています"
            kind = StaffMessageKind.REPORT
            priority = ReportPriority.HIGH
            sentAt = Timestamp { seconds = 1_000L }
        }
        val newer = StaffMessage {
            messageId = "report-2"
            senderUserId = "sato"
            body = "設備報告"
            kind = StaffMessageKind.REPORT
            priority = ReportPriority.CRITICAL
            sentAt = Timestamp { seconds = 2_000L }
        }
        val normal = StaffMessage {
            messageId = "message-1"
            senderUserId = "tanaka"
            body = "通常会話"
            kind = StaffMessageKind.NORMAL
            sentAt = Timestamp { seconds = 3_000L }
        }

        val reports = listOf(older, newer, older, normal).toRelevantReportsNewestFirst()

        assertEquals(listOf("report-2", "report-1"), reports.map { it.reportId })
        val mappedOlder = reports[1]
        assertEquals("staff", mappedOlder.threadId)
        assertEquals("tanaka", mappedOlder.authorStaffId)
        assertEquals("混雑報告", mappedOlder.title)
        assertEquals("南口が混雑しています", mappedOlder.summary)
        assertEquals("高", mappedOlder.priorityLabel)
        assertEquals("1970-01-01T00:16:40Z", mappedOlder.createdAtLabel)
        assertEquals("設備報告", reports[0].title)
        assertEquals("", reports[0].summary)
        assertEquals("緊急", reports[0].priorityLabel)
    }

    @Test
    fun `maps all report priorities and parses japanese and enum labels`() {
        assertEquals("", ReportPriority.UNSPECIFIED.toReportPriorityLabel())
        assertEquals("低", ReportPriority.LOW.toReportPriorityLabel())
        assertEquals("通常", ReportPriority.MEDIUM.toReportPriorityLabel())
        assertEquals("高", ReportPriority.HIGH.toReportPriorityLabel())
        assertEquals("緊急", ReportPriority.CRITICAL.toReportPriorityLabel())

        assertEquals(ReportPriority.LOW, reportPriorityFromLabel("低"))
        assertEquals(ReportPriority.MEDIUM, reportPriorityFromLabel("通常"))
        assertEquals(ReportPriority.HIGH, reportPriorityFromLabel("高"))
        assertEquals(ReportPriority.CRITICAL, reportPriorityFromLabel("緊急"))
        assertEquals(ReportPriority.LOW, reportPriorityFromLabel("LOW"))
        assertEquals(ReportPriority.HIGH, reportPriorityFromLabel("REPORT_PRIORITY_HIGH"))
        assertEquals(ReportPriority.MEDIUM, reportPriorityFromLabel(""))
        assertEquals(ReportPriority.MEDIUM, reportPriorityFromLabel("unknown"))
        assertEquals("混雑報告\n南口が混雑", buildReportBody(" 混雑報告 ", " 南口が混雑 "))
        assertEquals("混雑報告", buildReportBody("混雑報告", "  "))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `observe relevant reports refreshes on report and unknown changes only`() = runTest {
        var fetchCount = 0
        val notifier = FakeChangeNotifier()
        val repository = GrpcReportRepository(
            fetchRelevantReports = { currentStaffId ->
                fetchCount += 1
                listOf(
                    RelevantReport(
                        reportId = "report-$fetchCount",
                        threadId = "staff",
                        authorStaffId = currentStaffId,
                        title = "報告",
                        summary = "summary",
                        priorityLabel = "通常",
                    )
                )
            },
            submitReportRequest = { _, _, _, _ -> SubmittedReport("report-1", "staff") },
            changeNotifier = notifier,
        )
        val emissions = mutableListOf<List<RelevantReport>>()
        val job = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            repository.observeRelevantReports("tanaka").collect { emissions += it }
        }
        runCurrent()
        assertEquals(listOf("report-1"), emissions.single().map { it.reportId })

        notifier.changes.emit(OperationsChangeHead(entityType = OperationEntityType.REPORT))
        runCurrent()
        notifier.changes.emit(OperationsChangeHead(entityType = OperationEntityType.UNKNOWN))
        runCurrent()
        notifier.changes.emit(OperationsChangeHead(entityType = OperationEntityType.MESSAGE))
        runCurrent()

        assertEquals(listOf("report-1", "report-2", "report-3"), emissions.map { it.single().reportId })
        assertEquals(3, fetchCount)
        job.cancel()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `observe relevant reports keeps collecting after a refresh failure`() = runTest {
        var fetchCount = 0
        val notifier = FakeChangeNotifier()
        val repository = GrpcReportRepository(
            fetchRelevantReports = { currentStaffId ->
                fetchCount += 1
                if (fetchCount == 2) {
                    error("temporary failure")
                }
                listOf(
                    RelevantReport(
                        reportId = "report-$fetchCount",
                        threadId = "staff",
                        authorStaffId = currentStaffId,
                        title = "報告",
                        summary = "summary",
                        priorityLabel = "通常",
                    )
                )
            },
            submitReportRequest = { _, _, _, _ -> SubmittedReport("report-1", "staff") },
            changeNotifier = notifier,
        )
        val emissions = mutableListOf<List<RelevantReport>>()
        val job = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            repository.observeRelevantReports("tanaka").collect { emissions += it }
        }
        runCurrent()
        assertEquals(listOf("report-1"), emissions.single().map { it.reportId })

        notifier.changes.emit(OperationsChangeHead(entityType = OperationEntityType.REPORT))
        runCurrent()
        notifier.changes.emit(OperationsChangeHead(entityType = OperationEntityType.UNKNOWN))
        runCurrent()

        assertEquals(listOf("report-1", "report-3"), emissions.map { it.single().reportId })
        assertEquals(3, fetchCount)
        job.cancel()
    }

    @Test
    fun `grpc report repository requests staff and both audiences`() = runTest {
        val requestedAudiences = mutableListOf<Audience>()
        val httpClient = HttpClient(
            MockEngine { request ->
                val decoded = ListStaffMessagesRequestInternal.MARSHALLER.decode(
                    Buffer().apply { write(request.body.toByteArray()) },
                    null,
                )
                requestedAudiences += decoded.audience
                val reports = listOf(
                    StaffMessage {
                        messageId = "report-1"
                        senderUserId = "tanaka"
                        body = "混雑報告\n南口が混雑"
                        kind = StaffMessageKind.REPORT
                        priority = ReportPriority.HIGH
                        sentAt = Timestamp { seconds = 1_000L }
                    }
                )
                respond(
                    content = ByteReadChannel(
                        ListStaffMessagesResponseInternal.MARSHALLER
                            .encode(ListStaffMessagesResponse { messages = reports }, null)
                            .readByteArray()
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            },
        )
        val client = ConnectCommunicationClient(
            gatewayUrl = "https://gateway.example",
            httpClient = httpClient,
        )
        val session = OperationsSession(
            OperationsScope(
                tenantId = "tenant-1",
                eventId = "event-1",
                accessToken = "token",
            )
        )
        val repository = createGrpcReportRepository(
            eventClient = client,
            session = session,
            changeNotifier = NoOpOperationsChangeNotifier(),
        )

        val reports = repository.listRelevantReports("tanaka")

        assertEquals(listOf(Audience.STAFF, Audience.BOTH), requestedAudiences)
        assertEquals(listOf("report-1"), reports.map { it.reportId })
    }
}

private class FakeChangeNotifier : OperationsChangeNotifier {
    val changes = MutableSharedFlow<OperationsChangeHead>(extraBufferCapacity = 8)

    override fun observeGlobal(): Flow<OperationsChangeHead> = changes

    override fun observeStaff(staffId: String): Flow<OperationsChangeHead> = changes
}
