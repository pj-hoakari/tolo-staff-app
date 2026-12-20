package dev.usbharu.tolo_staff.streaming

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import tolo.operation.v1.Audience
import tolo.operation.v1.StaffMessage
import tolo.operation.v1.StaffMessageKind
import tolo.operation.v1.invoke

@OptIn(ExperimentalCoroutinesApi::class)
class GrpcBackedOperationsStreamDataSourceTest {
    @Test
    fun `change heads refresh global and staff scoped data`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val remote = FakeRemoteDataSource()
        val notifier = FakeChangeNotifier()
        val dataSource = GrpcBackedOperationsStreamDataSource(
            remoteDataSource = remote,
            changeNotifier = notifier,
            coroutineContext = dispatcher,
        )

        dataSource.observeRelevantInstructions("tanaka")
        advanceUntilIdle()

        assertEquals(1, remote.pointsCalls)
        assertEquals(1, remote.staffCalls)
        assertEquals(1, remote.assignmentsCalls)
        assertEquals(1, remote.snapshotCalls)
        assertEquals(0, remote.instructionsCalls)
        assertEquals(0, remote.threadsCalls)
        assertEquals(0, remote.threadMessagesCalls)
        val initialThreads = dataSource.observeThreads().first()
        assertEquals(listOf("tanaka"), initialThreads.single().members)
        assertEquals(1, dataSource.observeInstructions().first().size)

        remote.reset()
        notifier.staffChanges.tryEmit(OperationsChangeHead(entityType = OperationEntityType.INSTRUCTION))
        advanceUntilIdle()
        assertEquals(0, remote.assignmentsCalls)
        assertEquals(0, remote.staffCalls)
        assertEquals(1, remote.snapshotCalls)
        assertEquals(0, remote.instructionsCalls)
        assertEquals(0, remote.threadsCalls)
        assertEquals(0, remote.threadMessagesCalls)

        remote.reset()
        notifier.staffChanges.tryEmit(OperationsChangeHead(entityType = OperationEntityType.MESSAGE, threadId = "staff"))
        advanceUntilIdle()
        assertEquals(1, remote.snapshotCalls)
        assertEquals(0, remote.instructionsCalls)
        assertEquals(0, remote.threadsCalls)
        assertEquals(0, remote.threadMessagesCalls)

        remote.reset()
        notifier.staffChanges.tryEmit(OperationsChangeHead(entityType = OperationEntityType.REPORT))
        advanceUntilIdle()
        assertEquals(1, remote.snapshotCalls)
        assertEquals(0, remote.instructionsCalls)
        assertEquals(0, remote.threadsCalls)
        assertEquals(0, remote.threadMessagesCalls)

        remote.reset()
        notifier.globalChanges.tryEmit(OperationsChangeHead(entityType = OperationEntityType.ASSIGNMENT))
        advanceUntilIdle()
        assertEquals(1, remote.assignmentsCalls)
        assertEquals(0, remote.snapshotCalls)
        assertEquals(0, remote.instructionsCalls)

        remote.reset()
        notifier.globalChanges.tryEmit(OperationsChangeHead(entityType = OperationEntityType.UNKNOWN))
        advanceUntilIdle()
        assertEquals(1, remote.pointsCalls)
        assertEquals(1, remote.staffCalls)
        assertEquals(1, remote.assignmentsCalls)
        assertEquals(0, remote.snapshotCalls)
        assertEquals(0, remote.instructionsCalls)
        assertEquals(0, remote.threadsCalls)
        assertEquals(0, remote.threadMessagesCalls)

        remote.reset()
        notifier.staffChanges.tryEmit(OperationsChangeHead(entityType = OperationEntityType.UNKNOWN))
        advanceUntilIdle()
        assertEquals(0, remote.pointsCalls)
        assertEquals(0, remote.staffCalls)
        assertEquals(0, remote.assignmentsCalls)
        assertEquals(1, remote.snapshotCalls)
        assertEquals(0, remote.instructionsCalls)
        assertEquals(0, remote.threadsCalls)
        assertEquals(0, remote.threadMessagesCalls)

        dataSource.stop()
    }

    @Test
    fun `a shared notifier change refreshes each domain once`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val remote = FakeRemoteDataSource()
        val notifier = SharedChangeNotifier()
        val dataSource = GrpcBackedOperationsStreamDataSource(
            remoteDataSource = remote,
            changeNotifier = notifier,
            coroutineContext = dispatcher,
        )

        dataSource.observeRelevantInstructions("tanaka")
        advanceUntilIdle()
        remote.reset()

        notifier.changes.tryEmit(OperationsChangeHead(entityType = OperationEntityType.UNKNOWN))
        advanceUntilIdle()

        assertEquals(1, remote.pointsCalls)
        assertEquals(1, remote.staffCalls)
        assertEquals(1, remote.assignmentsCalls)
        assertEquals(1, remote.snapshotCalls)
        assertEquals(0, remote.instructionsCalls)
        assertEquals(0, remote.threadsCalls)
        assertEquals(0, remote.threadMessagesCalls)

        remote.reset()
        notifier.changes.tryEmit(OperationsChangeHead(entityType = OperationEntityType.REPORT))
        advanceUntilIdle()

        assertEquals(0, remote.pointsCalls)
        assertEquals(0, remote.staffCalls)
        assertEquals(0, remote.assignmentsCalls)
        assertEquals(1, remote.snapshotCalls)
        assertEquals(0, remote.instructionsCalls)
        assertEquals(0, remote.threadsCalls)
        assertEquals(0, remote.threadMessagesCalls)

        dataSource.stop()
    }

    @Test
    fun `in-flight refresh coalesces duplicate requests and runs one trailing refresh`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val remote = FakeRemoteDataSource(pointsDelayMillis = 10)
        val notifier = FakeChangeNotifier()
        val dataSource = GrpcBackedOperationsStreamDataSource(
            remoteDataSource = remote,
            changeNotifier = notifier,
            coroutineContext = dispatcher,
        )

        dataSource.start()
        advanceUntilIdle()
        remote.reset()

        notifier.globalChanges.tryEmit(OperationsChangeHead(entityType = OperationEntityType.POINT))
        notifier.globalChanges.tryEmit(OperationsChangeHead(entityType = OperationEntityType.POINT))
        advanceUntilIdle()

        assertEquals(2, remote.pointsCalls)
        assertEquals(1, remote.maxConcurrentPoints)
        dataSource.stop()
    }

    @Test
    fun `transient refresh failure preserves previously loaded data`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val remote = FakeRemoteDataSource(
            points = listOf(
                OperationPoint(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "test",
                    entityId = "gate-a",
                    pointId = "gate-a",
                    name = "Aゲート",
                    description = "地点",
                )
            )
        )
        val notifier = FakeChangeNotifier()
        val dataSource = GrpcBackedOperationsStreamDataSource(
            remoteDataSource = remote,
            changeNotifier = notifier,
            coroutineContext = dispatcher,
        )

        dataSource.observePoints()
        advanceUntilIdle()
        assertEquals(listOf("Aゲート"), dataSource.observePoints().first().map { it.name })

        remote.failPoints = true
        notifier.globalChanges.tryEmit(OperationsChangeHead(entityType = OperationEntityType.POINT))
        advanceUntilIdle()

        assertEquals(listOf("Aゲート"), dataSource.observePoints().first().map { it.name })
        dataSource.stop()
    }

    @Test
    fun `refreshNow loads staff scoped data for the current staff`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val remote = FakeRemoteDataSource()
        val dataSource = GrpcBackedOperationsStreamDataSource(
            remoteDataSource = remote,
            changeNotifier = NoOpOperationsChangeNotifier(),
            coroutineContext = dispatcher,
        )

        dataSource.start()
        advanceUntilIdle()
        remote.reset()

        dataSource.refreshNow("sato")
        advanceUntilIdle()

        assertEquals(1, remote.snapshotCalls)
        assertEquals(1, remote.assignmentsCalls)
        assertEquals(0, remote.instructionsCalls)
        assertEquals(0, remote.threadsCalls)
        assertEquals(0, remote.threadMessagesCalls)
        val threadMessages = dataSource.observeThreadMessages("staff", "sato").first()
        assertEquals(1, threadMessages.size)
        advanceUntilIdle()
        assertEquals(1, remote.threadMessagesCalls)
        dataSource.stop()
    }

    @Test
    fun `scope change clears cached flows and reloads empty state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val remote = FakeRemoteDataSource(
            points = listOf(
                OperationPoint(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "test",
                    entityId = "gate-a",
                    pointId = "gate-a",
                    name = "Aゲート",
                    description = "地点",
                )
            )
        )
        val session = OperationsSession(
            OperationsScope(
                tenantId = "tenant-1",
                eventId = "event-1",
                accessToken = "token-1",
            )
        )
        val dataSource = GrpcBackedOperationsStreamDataSource(
            remoteDataSource = remote,
            changeNotifier = NoOpOperationsChangeNotifier(),
            coroutineContext = dispatcher,
            session = session,
        )

        val relevantInstructionsFlow = dataSource.observeRelevantInstructions("tanaka")
        val visibleMessagesFlow = dataSource.observeMessages("tanaka")
        advanceUntilIdle()

        assertEquals(1, dataSource.observePoints().first().size)
        assertEquals(1, dataSource.observeThreads().first().size)
        assertEquals(1, visibleMessagesFlow.first().size)
        assertEquals(1, dataSource.observeInstructions().first().size)
        assertEquals(1, relevantInstructionsFlow.first().size)

        session.bind(tenantId = "tenant-1", eventId = "event-2", accessToken = "token-2")
        advanceUntilIdle()

        assertEquals(emptyList(), dataSource.observePoints().first())
        assertEquals(emptyList(), dataSource.observeStaff().first())
        assertEquals(emptyList(), dataSource.observeAssignments().first())
        assertEquals(emptyList(), dataSource.observeThreads().first())
        assertEquals(emptyList(), visibleMessagesFlow.first())
        assertEquals(emptyList(), dataSource.observeMessages().first())
        assertEquals(emptyList(), dataSource.observeInstructions().first())
        assertEquals(emptyList(), relevantInstructionsFlow.first())
        dataSource.stop()
    }
}

private class SharedChangeNotifier : OperationsChangeNotifier {
    val changes = MutableSharedFlow<OperationsChangeHead>(extraBufferCapacity = 8)

    override fun observeGlobal(): Flow<OperationsChangeHead> = changes

    override fun observeStaff(staffId: String): Flow<OperationsChangeHead> = changes
}

private class FakeChangeNotifier : OperationsChangeNotifier {
    val globalChanges = MutableSharedFlow<OperationsChangeHead>(extraBufferCapacity = 8)
    val staffChanges = MutableSharedFlow<OperationsChangeHead>(extraBufferCapacity = 8)

    override fun observeGlobal(): Flow<OperationsChangeHead> = globalChanges

    override fun observeStaff(staffId: String): Flow<OperationsChangeHead> = staffChanges
}

private class FakeRemoteDataSource(
    private val pointsDelayMillis: Long = 0,
    private val points: List<OperationPoint> = emptyList(),
) : GrpcOperationsPollingRemoteDataSource(
    grpcClient = ConnectCommunicationClient("http://localhost"),
    session = OperationsSession(OperationsScope()),
) {
    var pointsCalls = 0
    private var activePoints = 0
    var maxConcurrentPoints = 0
        private set
    var failPoints: Boolean = false
    var staffCalls = 0
    var assignmentsCalls = 0
    var snapshotCalls = 0
    var instructionsCalls = 0
    var threadsCalls = 0
    var threadMessagesCalls = 0

    fun reset() {
        pointsCalls = 0
        staffCalls = 0
        assignmentsCalls = 0
        snapshotCalls = 0
        instructionsCalls = 0
        threadsCalls = 0
        threadMessagesCalls = 0
    }

    override suspend fun fetchStaffSnapshot(): StaffOperationsSnapshot {
        snapshotCalls += 1
        return StaffOperationsSnapshot(
            staff = emptyList(),
            messages = listOf(
                StaffMessage {
                    messageId = "message-1"
                    eventId = "event-1"
                    senderUserId = "tanaka"
                    audience = Audience.STAFF
                    body = "hello"
                    kind = StaffMessageKind.NORMAL
                    sentAt = Timestamp { seconds = 1_750_324_800L }
                }
            ),
        )
    }

    override suspend fun listPoints(): List<OperationPoint> {
        pointsCalls += 1
        activePoints += 1
        if (activePoints > maxConcurrentPoints) {
            maxConcurrentPoints = activePoints
        }
        try {
            if (pointsDelayMillis > 0) {
                delay(pointsDelayMillis)
            }
            if (failPoints) {
                error("points unavailable")
            }
            return points
        } finally {
            activePoints -= 1
        }
    }

    override suspend fun listStaff(): List<OperationStaff> {
        staffCalls += 1
        return emptyList()
    }

    override suspend fun listAssignmentsPage(pageSize: Int, pageToken: String): PagedResult<OperationAssignment> {
        assignmentsCalls += 1
        return PagedResult(emptyList())
    }

    override suspend fun listRelevantInstructionsPage(
        staffId: String,
        pageSize: Int,
        pageToken: String,
    ): PagedResult<OperationInstruction> {
        instructionsCalls += 1
        return PagedResult(emptyList())
    }

    override suspend fun listThreadsPage(pageSize: Int, pageToken: String): PagedResult<OperationThread> {
        threadsCalls += 1
        return PagedResult(
            listOf(
                OperationThread(
                    reason = "test",
                    entityId = "staff",
                    threadId = "staff",
                    members = emptyList(),
                    displayTitle = "スタッフ連絡",
                )
            )
        )
    }

    override suspend fun listThreadMessagesPage(
        threadId: String,
        pageSize: Int,
        pageToken: String,
    ): PagedResult<OperationMessage> {
        threadMessagesCalls += 1
        return PagedResult(
            listOf(
                OperationMessage(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "test",
                    entityId = "message-1",
                    messageId = "message-1",
                    threadId = threadId,
                    staffId = "tanaka",
                    messageType = OperationMessageType.SIMPLE,
                    text = "hello",
                )
            )
        )
    }
}
