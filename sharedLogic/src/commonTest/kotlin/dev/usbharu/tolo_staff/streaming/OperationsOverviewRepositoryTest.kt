package dev.usbharu.tolo_staff.streaming

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class OperationsOverviewRepositoryTest {
    @Test
    fun `overview derives placement and instruction from assignment and point`() = runTest {
        val dataSource = FakeOperationsStreamDataSource(
            points = listOf(
                OperationPoint(
                    updatedAt = "2026-06-16T12:34:56.789Z",
                    reason = "point.updated",
                    entityId = "gate-a",
                    pointId = "gate-a",
                    name = "Gate A",
                    description = "North entrance"
                )
            ),
            assignments = listOf(
                OperationAssignment(
                    updatedAt = "2026-06-16T12:34:56.789Z",
                    reason = "assignment.updated",
                    entityId = "assign-1",
                    assignId = "assign-1",
                    pointId = "gate-a",
                    staffId = "tanaka",
                    status = OperationAssignmentStatus.ACTIVE
                )
            ),
            instructions = listOf(
                OperationInstruction(
                    updatedAt = "2026-06-16T12:34:56.789Z",
                    reason = "instruction.updated",
                    entityId = "inst-1",
                    instructionId = "inst-1",
                    pointIds = listOf("gate-a"),
                    staffIds = emptyList(),
                    title = "Shift update",
                    description = "Move barricades",
                    status = OperationInstructionStatus.ACTIVE
                )
            )
        )
        val repository = OperationsOverviewRepositoryImpl(dataSource)

        val projection = repository.observeOverview("tanaka").first()

        assertEquals("Gate A", projection.currentPlacementName)
        assertEquals("assign-1", projection.currentAssignmentId)
        assertEquals(OperationAssignmentStatus.ACTIVE, projection.currentAssignmentStatus)
        assertEquals("North entrance", projection.homeOverview.placementDetail)
        assertEquals("Shift update: Move barricades", projection.homeOverview.currentInstruction)
        assertEquals("inst-1", projection.homeOverview.currentInstructionId)
    }

    @Test
    fun `overview selects the active instruction by parsed timestamp`() = runTest {
        val dataSource = FakeOperationsStreamDataSource(
            assignments = listOf(
                OperationAssignment(
                    updatedAt = "",
                    reason = "test",
                    entityId = "assign-1",
                    assignId = "assign-1",
                    pointId = "gate-a",
                    staffId = "tanaka",
                    status = OperationAssignmentStatus.ACTIVE,
                )
            ),
            instructions = listOf(
                OperationInstruction(
                    updatedAt = "2026-06-16T12:34:56Z",
                    reason = "test",
                    entityId = "whole",
                    instructionId = "whole",
                    pointIds = listOf("gate-a"),
                    title = "Whole",
                    description = "",
                    status = OperationInstructionStatus.ACTIVE,
                ),
                OperationInstruction(
                    updatedAt = "2026-06-16T12:34:56.5Z",
                    reason = "test",
                    entityId = "half",
                    instructionId = "half",
                    pointIds = listOf("gate-a"),
                    title = "Half",
                    description = "",
                    status = OperationInstructionStatus.ACTIVE,
                ),
            )
        )
        val repository = OperationsOverviewRepositoryImpl(dataSource)

        val projection = repository.observeOverview("tanaka").first()

        assertEquals("half", projection.homeOverview.currentInstructionId)
        assertEquals("Half", projection.homeOverview.currentInstructionTitle)
    }

    @Test
    fun `overview falls back to the assignment point id when points are unavailable`() = runTest {
        val dataSource = FakeOperationsStreamDataSource(
            points = emptyList(),
            assignments = listOf(
                OperationAssignment(
                    updatedAt = "",
                    reason = "grpc.listReassignments",
                    entityId = "assign-2",
                    assignId = "assign-2",
                    pointId = "gate-b",
                    staffId = "tanaka",
                    status = OperationAssignmentStatus.ACTIVE
                )
            )
        )
        val repository = OperationsOverviewRepositoryImpl(dataSource)

        val projection = repository.observeOverview("tanaka").first()

        assertEquals("gate-b", projection.currentPlacementName)
        assertEquals("gate-b", projection.homeOverview.placementName)
    }

    @Test
    fun `relevant instructions include assigned area and direct mention only`() {
        val assignments = listOf(
            OperationAssignment(
                updatedAt = "",
                reason = "assignment.updated",
                entityId = "assign-1",
                assignId = "assign-1",
                pointId = "gate-a",
                staffId = "tanaka",
                status = OperationAssignmentStatus.ACTIVE
            )
        )
        val instructions = listOf(
            OperationInstruction(
                updatedAt = "",
                reason = "instruction.updated",
                entityId = "inst-area",
                instructionId = "inst-area",
                pointIds = listOf("gate-a"),
                staffIds = emptyList(),
                title = "Area",
                description = "",
                status = OperationInstructionStatus.ACTIVE
            ),
            OperationInstruction(
                updatedAt = "",
                reason = "instruction.updated",
                entityId = "inst-direct",
                instructionId = "inst-direct",
                pointIds = emptyList(),
                staffIds = listOf("tanaka"),
                title = "Direct",
                description = "",
                status = OperationInstructionStatus.ACTIVE
            ),
            OperationInstruction(
                updatedAt = "",
                reason = "instruction.updated",
                entityId = "inst-other",
                instructionId = "inst-other",
                pointIds = listOf("gate-b"),
                staffIds = listOf("sato"),
                title = "Other",
                description = "",
                status = OperationInstructionStatus.ACTIVE
            )
        )

        val relevantIds = instructions
            .relevantTo(currentStaffId = "tanaka", assignments = assignments)
            .map { it.instructionId }

        assertEquals(listOf("inst-area", "inst-direct"), relevantIds)
    }

    @Test
    fun `overview uses instruction sender name when there is no target point`() = runTest {
        val dataSource = FakeOperationsStreamDataSource(
            instructions = listOf(
                OperationInstruction(
                    updatedAt = "2026-06-16T12:34:56.789Z",
                    reason = "grpc.listStaffMessages",
                    entityId = "inst-1",
                    instructionId = "inst-1",
                    pointIds = emptyList(),
                    staffIds = listOf("tanaka"),
                    title = "列整理を開始",
                    description = "Aゲート前に誘導してください",
                    status = OperationInstructionStatus.ACTIVE,
                    threadId = "staff",
                    senderId = "hq",
                    senderName = "本部",
                )
            )
        )
        val repository = OperationsOverviewRepositoryImpl(dataSource)

        val projection = repository.observeOverview("tanaka").first()

        assertEquals("列整理を開始: Aゲート前に誘導してください", projection.homeOverview.currentInstruction)
        assertEquals("本部", projection.homeOverview.currentInstructionTargetName)
        assertEquals("inst-1", projection.homeOverview.currentInstructionId)
        assertEquals("列整理を開始", projection.homeOverview.currentInstructionTitle)
    }

    @Test
    fun `overview does not expose instruction metadata when there is no relevant instruction`() = runTest {
        val dataSource = FakeOperationsStreamDataSource(
            points = listOf(
                OperationPoint(
                    updatedAt = "",
                    reason = "point.updated",
                    entityId = "gate-a",
                    pointId = "gate-a",
                    name = "Gate A",
                    description = "North entrance"
                )
            ),
            assignments = listOf(
                OperationAssignment(
                    updatedAt = "",
                    reason = "assignment.updated",
                    entityId = "assign-1",
                    assignId = "assign-1",
                    pointId = "gate-a",
                    staffId = "tanaka",
                    status = OperationAssignmentStatus.ACTIVE
                )
            ),
            instructions = emptyList()
        )
        val repository = OperationsOverviewRepositoryImpl(dataSource)

        val projection = repository.observeOverview("tanaka").first()

        assertEquals("", projection.homeOverview.currentInstruction)
        assertNull(projection.homeOverview.currentInstructionId)
        assertNull(projection.homeOverview.currentInstructionTitle)
        assertNull(projection.homeOverview.currentInstructionTargetName)
        assertNull(projection.homeOverview.currentInstructionStatusLabel)
        assertNull(projection.homeOverview.currentInstructionLocationLabel)
    }
}

private class FakeOperationsStreamDataSource(
    points: List<OperationPoint> = emptyList(),
    staff: List<OperationStaff> = emptyList(),
    assignments: List<OperationAssignment> = emptyList(),
    instructions: List<OperationInstruction> = emptyList(),
    threads: List<OperationThread> = emptyList(),
    messages: List<OperationMessage> = emptyList(),
) : OperationsStreamDataSource {
    private val pointsFlow = MutableStateFlow(points)
    private val staffFlow = MutableStateFlow(staff)
    private val assignmentsFlow = MutableStateFlow(assignments)
    private val instructionsFlow = MutableStateFlow(instructions)
    private val threadsFlow = MutableStateFlow(threads)
    private val messagesFlow = MutableStateFlow(messages)

    override fun observePoints() = pointsFlow

    override fun observeStaff() = staffFlow

    override fun observeAssignments() = assignmentsFlow

    override fun observeInstructions() = instructionsFlow

    override fun observeThreads() = threadsFlow

    override fun observeMessages() = messagesFlow

    override fun start() = Unit

    override fun stop() = Unit
}
