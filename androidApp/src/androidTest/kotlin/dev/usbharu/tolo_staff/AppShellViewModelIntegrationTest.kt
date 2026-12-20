package dev.usbharu.tolo_staff

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.usbharu.tolo_staff.feature.appshell.AppShellHomeOverview
import dev.usbharu.tolo_staff.feature.appshell.AppShellMapState
import dev.usbharu.tolo_staff.feature.appshell.AppShellViewModel
import dev.usbharu.tolo_staff.feature.appshell.RelevantReport
import dev.usbharu.tolo_staff.feature.appshell.ReportRepository
import dev.usbharu.tolo_staff.feature.appshell.SubmittedReport
import dev.usbharu.tolo_staff.streaming.AppShellOperationsProjection
import dev.usbharu.tolo_staff.streaming.CurrentStaffMember
import dev.usbharu.tolo_staff.streaming.CurrentStaffSession
import dev.usbharu.tolo_staff.streaming.OperationAssignment
import dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus
import dev.usbharu.tolo_staff.streaming.OperationInstruction
import dev.usbharu.tolo_staff.streaming.OperationInstructionStatus
import dev.usbharu.tolo_staff.streaming.OperationMessage
import dev.usbharu.tolo_staff.streaming.OperationMessageType
import dev.usbharu.tolo_staff.streaming.OperationPoint
import dev.usbharu.tolo_staff.streaming.OperationStaff
import dev.usbharu.tolo_staff.streaming.OperationThread
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepository
import dev.usbharu.tolo_staff.streaming.OperationsStreamDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class AppShellViewModelIntegrationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun realViewModelDrivesHomeInstructionThreadAndReportFlows() {
        val dispatcher = Dispatchers.Unconfined
        val dataSource = FakeOperationsStreamDataSource(
            points = listOf(
                OperationPoint(
                    pointId = "point-1",
                    name = "南口",
                    description = "導線整理担当",
                )
            ),
            staff = listOf(
                OperationStaff(staffId = "tanaka", name = "田中", roles = listOf("導線担当")),
                OperationStaff(staffId = "sato", name = "佐藤", roles = listOf("巡回担当")),
            ),
            assignments = listOf(
                OperationAssignment(
                    assignId = "assign-1",
                    pointId = "point-1",
                    staffId = "tanaka",
                    status = OperationAssignmentStatus.ACTIVE,
                )
            ),
            instructions = listOf(
                OperationInstruction(
                    instructionId = "instruction-1",
                    pointIds = listOf("point-1"),
                    staffIds = listOf("tanaka"),
                    title = "列整理",
                    description = "開場前に列整理を開始してください",
                    status = OperationInstructionStatus.ACTIVE,
                    threadId = "staff",
                    senderName = "本部",
                )
            ),
            threads = listOf(
                OperationThread(
                    updatedAt = "2026-06-19T09:00:00Z",
                    threadId = "staff",
                    members = emptyList(),
                    displayTitle = "スタッフ連絡",
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "2026-06-19T09:05:00Z",
                    messageId = "message-1",
                    threadId = "staff",
                    staffId = "sato",
                    messageType = OperationMessageType.SIMPLE,
                    text = "状況を共有してください",
                    senderName = "佐藤",
                )
            ),
        )
        val overviewRepository = FakeOperationsOverviewRepository(
            AppShellOperationsProjection(
                homeOverview = AppShellHomeOverview(
                    eventName = "夏祭り",
                    eventTime = "10:00 - 18:00",
                    placementName = "南口",
                    placementDetail = "導線整理担当",
                    currentInstruction = "列整理: 開場前に列整理を開始してください",
                    currentInstructionId = "instruction-1",
                    currentInstructionTitle = "列整理",
                    currentInstructionTargetName = "南口",
                    currentInstructionStatusLabel = "対応中",
                    mapState = AppShellMapState(
                        venueName = "会場 南口",
                        latitude = 35.0,
                        longitude = 139.0,
                    ),
                ),
                currentPlacementName = "南口",
                currentAssignmentId = "assign-1",
                currentAssignmentStatus = OperationAssignmentStatus.ACTIVE,
            )
        )
        val reportRepository = FakeReportRepository(
            reports = listOf(
                RelevantReport(
                    reportId = "report-1",
                    threadId = "staff",
                    authorStaffId = "sato",
                    title = "巡回報告",
                    summary = "南口の列は安定しています",
                    priorityLabel = "通常",
                    createdAtLabel = "2026-06-19T09:00:00Z",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = overviewRepository,
            dataSource = dataSource,
            currentStaffSession = MockCurrentStaffSession(
                initialStaff = listOf(
                    CurrentStaffMember("tanaka", "田中", "導線担当"),
                    CurrentStaffMember("sato", "佐藤", "巡回担当"),
                ),
                coroutineContext = dispatcher,
            ),
            reportRepository = reportRepository,
            coroutineContext = dispatcher,
        )

        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            ToloStaffAndroidContent(
                state = state,
                onTabSelected = viewModel::onTabSelected,
                onHomeInstructionSelected = viewModel::onHomeInstructionSelected,
                onInstructionSelected = viewModel::onInstructionSelected,
                onInstructionThreadOpened = viewModel::onInstructionThreadOpened,
                onInstructionDetailClosed = viewModel::onInstructionDetailClosed,
                onReportTypeSelected = viewModel::onReportTypeSelected,
                onReportSelected = viewModel::onReportSelected,
                onReportDetailClosed = viewModel::onReportDetailClosed,
                onReportThreadOpened = viewModel::onReportThreadOpened,
                onReportCommentChanged = viewModel::onReportCommentChanged,
                onReportUrgencySelected = viewModel::onReportUrgencySelected,
                onReportImageToggleChanged = viewModel::onReportImageToggleChanged,
                onReportLocationToggleChanged = viewModel::onReportLocationToggleChanged,
                onReportSubmitted = viewModel::onReportSubmitted,
                onReportBack = viewModel::onReportBack,
                onPlacementChangeConfirmed = viewModel::onPlacementChangeConfirmed,
                onPlacementArrivalConfirmed = viewModel::onPlacementArrivalConfirmed,
                onPlacementReportSelected = viewModel::onPlacementReportSelected,
                onContactThreadSelected = viewModel::onContactThreadSelected,
                onContactReportMessageSelected = viewModel::onContactReportMessageSelected,
                onContactBackToList = viewModel::onContactBackToList,
                onContactNewThreadStarted = viewModel::onContactNewThreadStarted,
                onContactTargetTypeSelected = viewModel::onContactTargetTypeSelected,
                onContactTargetSelected = viewModel::onContactTargetSelected,
                onContactDraftChanged = viewModel::onContactDraftChanged,
                onContactSendClicked = viewModel::onContactSendClicked,
                onCurrentStaffSelected = viewModel::onCurrentStaffSelected,
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("夏祭り").assertExists()
        composeRule.onNodeWithText("会場 南口").assertExists()

        composeRule.onNodeWithTag("app_shell_home_instruction_card").performClick()
        composeRule.onNodeWithText("概要を確認して、必要なら関連スレッドに移動できます。").assertExists()
        composeRule.onNodeWithTag("instruction_detail_open_thread_button").performClick()
        composeRule.onNodeWithTag("contact_thread_detail").assertExists()
        composeRule.onNodeWithText("状況を共有してください").assertExists()

        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        composeRule.onNodeWithText("混雑報告").assertExists()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("巡回報告").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("related_report_report-1").performClick()
        composeRule.onNodeWithTag("report_detail_screen").assertExists()
        composeRule.onNodeWithText("南口の列は安定しています").assertExists()

        composeRule.runOnIdle { viewModel.clear() }
    }
}

private class FakeOperationsOverviewRepository(
    private val projection: AppShellOperationsProjection,
) : OperationsOverviewRepository {
    override fun observeOverview(currentStaffId: String): Flow<AppShellOperationsProjection> =
        MutableStateFlow(projection)
}

private class FakeReportRepository(
    private val reports: List<RelevantReport>,
) : ReportRepository {
    override fun observeRelevantReports(currentStaffId: String): Flow<List<RelevantReport>> =
        flowOf(reports)

    override suspend fun listRelevantReports(currentStaffId: String): List<RelevantReport> = reports

    override suspend fun submitReport(
        currentStaffId: String,
        title: String,
        summary: String,
        priorityLabel: String,
    ): SubmittedReport = SubmittedReport(reportId = "submitted-report", threadId = "staff")
}

private class FakeOperationsStreamDataSource(
    points: List<OperationPoint>,
    staff: List<OperationStaff>,
    assignments: List<OperationAssignment>,
    instructions: List<OperationInstruction>,
    threads: List<OperationThread>,
    messages: List<OperationMessage>,
) : OperationsStreamDataSource {
    private val pointsFlow = MutableStateFlow(points)
    private val staffFlow = MutableStateFlow(staff)
    private val assignmentsFlow = MutableStateFlow(assignments)
    private val instructionsFlow = MutableStateFlow(instructions)
    private val threadsFlow = MutableStateFlow(threads)
    private val messagesFlow = MutableStateFlow(messages)

    override fun observePoints(): Flow<List<OperationPoint>> = pointsFlow

    override fun observeStaff(): Flow<List<OperationStaff>> = staffFlow

    override fun observeAssignments(): Flow<List<OperationAssignment>> = assignmentsFlow

    override fun observeInstructions(): Flow<List<OperationInstruction>> = instructionsFlow

    override fun observeThreads(): Flow<List<OperationThread>> = threadsFlow

    override fun observeMessages(): Flow<List<OperationMessage>> = messagesFlow

    override fun start() = Unit

    override fun stop() = Unit
}

private class MockCurrentStaffSession(
    initialStaff: List<CurrentStaffMember> = emptyList(),
    @Suppress("UNUSED_PARAMETER") coroutineContext: CoroutineContext = Dispatchers.Default,
) : CurrentStaffSession {
    private val _availableStaff = MutableStateFlow(initialStaff)
    private val _currentStaff = MutableStateFlow(
        initialStaff.firstOrNull { it.staffId == "tanaka" }
            ?: initialStaff.firstOrNull()
            ?: CurrentStaffMember("unknown", "未取得")
    )
    private val _isReady = MutableStateFlow(true)

    override val currentStaff: StateFlow<CurrentStaffMember> = _currentStaff.asStateFlow()
    override val availableStaff: StateFlow<List<CurrentStaffMember>> = _availableStaff.asStateFlow()
    override val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    override fun selectStaff(staffId: String) {
        _availableStaff.value.firstOrNull { it.staffId == staffId }?.let { _currentStaff.value = it }
    }
}
