package dev.usbharu.tolo_staff.feature.appshell

import dev.usbharu.tolo_staff.feature.contactchat.ChatMessage
import dev.usbharu.tolo_staff.feature.contactchat.ChatRoom
import dev.usbharu.tolo_staff.feature.contactchat.ContactChatService
import dev.usbharu.tolo_staff.streaming.AppShellOperationsProjection
import dev.usbharu.tolo_staff.streaming.ConnectRpcException
import dev.usbharu.tolo_staff.streaming.CurrentStaffMember
import dev.usbharu.tolo_staff.streaming.CurrentStaffSession
import dev.usbharu.tolo_staff.streaming.MockCurrentStaffSession
import dev.usbharu.tolo_staff.streaming.OperationAssignment
import dev.usbharu.tolo_staff.streaming.OperationInstruction
import dev.usbharu.tolo_staff.streaming.OperationMessage
import dev.usbharu.tolo_staff.streaming.OperationMessageType
import dev.usbharu.tolo_staff.streaming.OperationPoint
import dev.usbharu.tolo_staff.streaming.OperationStaff
import dev.usbharu.tolo_staff.streaming.OperationThread
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepository
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepositoryImpl
import dev.usbharu.tolo_staff.streaming.OperationsStreamDataSource
import dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AppShellViewModelTest {
    @Test
    fun `initial state reflects streamed overview`() = runTest {
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        eventName = "Tolo Staff Demo 2026",
                        eventTime = "Firestore Streaming Demo",
                        placementName = "Gate A",
                        placementDetail = "North entrance",
                        currentInstruction = "Shift update: Move barricades",
                        currentInstructionId = "instruction-gate-a",
                    ),
                    currentPlacementName = "Gate A"
                )
            )
        )
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        assertEquals("田中", viewModel.uiState.value.currentStaff.displayName)
        assertEquals("Gate A", viewModel.uiState.value.currentPlacementName)
        assertEquals("Tolo Staff Demo 2026", viewModel.uiState.value.homeOverview.eventName)
        assertEquals("North entrance", viewModel.uiState.value.homeOverview.placementDetail)
        assertEquals("Shift update: Move barricades", viewModel.uiState.value.homeOverview.currentInstruction)
        assertEquals("instruction-gate-a", viewModel.uiState.value.homeOverview.currentInstructionId)
        assertEquals(PlacementPhase.ACTIVE, viewModel.uiState.value.homeOverview.placementStatus.phase)
        assertEquals("現在の配置", viewModel.uiState.value.homeOverview.placementStatus.headline)
        assertEquals(null, viewModel.uiState.value.instructionsTab.selectedInstruction)
        assertEquals("instruction-gate-a", viewModel.uiState.value.instructionsTab.featuredInstruction?.id)
        assertEquals(emptyList(), viewModel.uiState.value.instructionsTab.otherInstructions.map { it.id })
        assertEquals(
            listOf("混雑報告", "安全報告", "設備報告", "その他"),
            viewModel.uiState.value.reportsTab.reportTypes.map { it.title },
        )
        assertTrue(viewModel.uiState.value.reportsTab.reportTypes.all { it.detailText.isNotBlank() })
        assertEquals("通常", viewModel.uiState.value.reportsTab.draft.urgencyLabel)
        assertEquals(0, viewModel.uiState.value.contactsTab.threads.size)
        assertEquals(AppTab.HOME, viewModel.uiState.value.selectedTab)
        assertEquals(false, viewModel.uiState.value.isLoading)
        viewModel.clear()
    }

    @Test
    fun `production overview path builds projection from streamed data and event repository`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            points = listOf(
                OperationPoint(
                    pointId = "gate-a",
                    name = "Gate A",
                    description = "North entrance",
                )
            ),
            staff = listOf(
                OperationStaff(
                    staffId = "tanaka",
                    name = "田中",
                    roles = listOf("Aゲート担当"),
                )
            ),
            assignments = listOf(
                OperationAssignment(
                    assignId = "assign-1",
                    pointId = "gate-a",
                    staffId = "tanaka",
                    status = OperationAssignmentStatus.ACTIVE,
                )
            ),
            instructions = listOf(
                OperationInstruction(
                    instructionId = "inst-1",
                    pointIds = listOf("gate-a"),
                    staffIds = listOf("tanaka"),
                    title = "Shift update",
                    description = "Move barricades",
                    status = dev.usbharu.tolo_staff.streaming.OperationInstructionStatus.ACTIVE,
                )
            ),
        )
        val eventRepository = FakeEventRepository(
            OperationEvent(
                eventId = "event-1",
                name = "Tolo Staff Demo 2026",
                venueName = "Main Hall",
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = OperationsOverviewRepositoryImpl(
                dataSource = dataSource,
                eventRepository = eventRepository,
            ),
            dataSource = dataSource,
            eventRepository = eventRepository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher,
        )

        val state = viewModel.uiState.value
        assertEquals("Tolo Staff Demo 2026", state.homeOverview.eventName)
        assertEquals("Gate A", state.homeOverview.placementName)
        assertEquals("Gate A", state.currentPlacementName)
        assertEquals("assign-1", state.homeOverview.placementStatus.assignId)
        assertEquals(PlacementPhase.ACTIVE, state.homeOverview.placementStatus.phase)
        assertEquals("Shift update: Move barricades", state.homeOverview.currentInstruction)
        assertEquals("inst-1", state.homeOverview.currentInstructionId)
        assertEquals("inst-1", state.instructionsTab.featuredInstruction?.id)
        viewModel.clear()
    }

    @Test
    fun `tab selection updates selected tab`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        listOf(
            AppTab.INSTRUCTIONS,
            AppTab.REPORTS,
            AppTab.CONTACTS,
            AppTab.HOME
        ).forEach { tab ->
            viewModel.onTabSelected(tab)
            assertEquals(tab, viewModel.uiState.value.selectedTab)
        }

        viewModel.clear()
    }

    @Test
    fun `pending assignment maps to pending change placement status`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        placementName = "Gate B",
                        placementDetail = "South entrance",
                    ),
                    currentPlacementName = "Gate B",
                    currentAssignmentId = "assign-pending",
                    currentAssignmentStatus = dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus.PENDING,
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        assertEquals(PlacementPhase.PENDING_CHANGE, viewModel.uiState.value.homeOverview.placementStatus.phase)
        assertEquals("配置が変更されました", viewModel.uiState.value.homeOverview.placementStatus.headline)
        assertEquals("確認しました", viewModel.uiState.value.homeOverview.placementStatus.buttonLabel)
        assertTrue(viewModel.uiState.value.homeOverview.placementStatus.showsActionButton)

        viewModel.clear()
    }

    @Test
    fun `en route assignment maps to moving placement status`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        placementName = "Gate C",
                    ),
                    currentPlacementName = "Gate C",
                    currentAssignmentId = "assign-route",
                    currentAssignmentStatus = dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus.EN_ROUTE,
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        assertEquals(PlacementPhase.EN_ROUTE, viewModel.uiState.value.homeOverview.placementStatus.phase)
        assertEquals("「Gate C」へ移動中", viewModel.uiState.value.homeOverview.placementStatus.headline)
        assertEquals("到着", viewModel.uiState.value.homeOverview.placementStatus.buttonLabel)
        assertTrue(viewModel.uiState.value.homeOverview.placementStatus.showsActionButton)

        viewModel.clear()
    }

    @Test
    fun `active assignment maps to active placement status`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        placementName = "Gate A",
                    ),
                    currentPlacementName = "Gate A",
                    currentAssignmentId = "assign-active",
                    currentAssignmentStatus = dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus.ACTIVE,
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        assertEquals(PlacementPhase.ACTIVE, viewModel.uiState.value.homeOverview.placementStatus.phase)
        assertEquals("現在の配置", viewModel.uiState.value.homeOverview.placementStatus.headline)
        assertEquals("報告", viewModel.uiState.value.homeOverview.placementStatus.buttonLabel)
        assertTrue(viewModel.uiState.value.homeOverview.placementStatus.showsActionButton)
        viewModel.clear()
    }

    @Test
    fun `active placement exposes report action even without assignment`() = runTest {
        val unassigned = placementStatusFor(
            assignId = null,
            placementName = "",
            phase = PlacementPhase.ACTIVE,
        )
        val default = PlacementStatusUiModel()

        assertEquals("報告", unassigned.buttonLabel)
        assertTrue(unassigned.showsActionButton)
        assertEquals("報告", default.buttonLabel)
        assertTrue(default.showsActionButton)
    }

    @Test
    fun `placement report action opens report type selection from draft`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onReportTypeSelected("crowding")
        assertEquals(ReportFlowStep.DRAFT_INPUT, viewModel.uiState.value.reportsTab.step)

        viewModel.onPlacementReportSelected()

        assertEquals(AppTab.REPORTS, viewModel.uiState.value.selectedTab)
        assertEquals(ReportFlowStep.TYPE_SELECTION, viewModel.uiState.value.reportsTab.step)
        assertEquals(null, viewModel.uiState.value.reportsTab.selectedReport)
        viewModel.clear()
    }

    @Test
    fun `placement confirmation advances local state to en route then active`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        placementName = "Gate D",
                    ),
                    currentPlacementName = "Gate D",
                    currentAssignmentId = "assign-local",
                    currentAssignmentStatus = dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus.PENDING,
                )
            )
        )
        val assignmentStatusService = FakeAssignmentStatusService()
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            assignmentStatusService = assignmentStatusService,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onPlacementChangeConfirmed()
        assertEquals(PlacementPhase.EN_ROUTE, viewModel.uiState.value.homeOverview.placementStatus.phase)
        assertEquals("到着", viewModel.uiState.value.homeOverview.placementStatus.buttonLabel)

        viewModel.onPlacementArrivalConfirmed()
        assertEquals(PlacementPhase.ACTIVE, viewModel.uiState.value.homeOverview.placementStatus.phase)
        assertEquals("報告", viewModel.uiState.value.homeOverview.placementStatus.buttonLabel)
        assertTrue(viewModel.uiState.value.homeOverview.placementStatus.showsActionButton)

        assertEquals(
            listOf(
                "assign-local" to OperationAssignmentStatus.EN_ROUTE,
                "assign-local" to OperationAssignmentStatus.ACTIVE,
            ),
            assignmentStatusService.updatedStatuses,
        )

        viewModel.clear()
    }

    @Test
    fun `placement status update failure surfaces error message`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        placementName = "Gate G",
                    ),
                    currentPlacementName = "Gate G",
                    currentAssignmentId = "assign-fail",
                    currentAssignmentStatus = dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus.PENDING,
                )
            )
        )
        val assignmentStatusService = FakeAssignmentStatusService(errorMessage = "network error")
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            assignmentStatusService = assignmentStatusService,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onPlacementChangeConfirmed()

        assertEquals(
            listOf("assign-fail" to OperationAssignmentStatus.EN_ROUTE),
            assignmentStatusService.updatedStatuses,
        )
        assertEquals(NETWORK_ERROR_MESSAGE, viewModel.uiState.value.errorMessage)
        assertEquals(
            PlacementPhase.PENDING_CHANGE,
            viewModel.uiState.value.homeOverview.placementStatus.phase,
        )

        viewModel.clear()
    }

    @Test
    fun `placement status update maps connect rpc failure to localized message`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(placementName = "Gate G"),
                    currentPlacementName = "Gate G",
                    currentAssignmentId = "assign-rpc",
                    currentAssignmentStatus = OperationAssignmentStatus.PENDING,
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            assignmentStatusService = FakeAssignmentStatusService(
                error = ConnectRpcException(
                    code = "unavailable",
                    message = "upstream connect error",
                    httpStatus = 503,
                )
            ),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onPlacementChangeConfirmed()

        val errorMessage = viewModel.uiState.value.errorMessage
        assertEquals(NETWORK_ERROR_MESSAGE, errorMessage)
        assertFalse(errorMessage.orEmpty().contains("upstream"))
        viewModel.clear()
    }

    @Test
    fun `contact send maps permission denied connect failure to localized message`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val chatService = FakeContactChatService(
            error = ConnectRpcException(
                code = "permission_denied",
                message = "denied by policy",
                httpStatus = 403,
            )
        )
        val dataSource = FakeOperationsStreamDataSource(
            threads = listOf(
                OperationThread(
                    entityId = "thread-1",
                    threadId = "thread-1",
                    members = listOf("tanaka", "sato"),
                    displayTitle = "Aゲート連絡",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            contactChatService = chatService,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onContactThreadSelected("thread-1")
        viewModel.onContactDraftChanged("送信テスト")
        viewModel.onContactSendClicked()

        assertEquals("この操作を行う権限がありません", viewModel.uiState.value.errorMessage)
        viewModel.clear()
    }

    @Test
    fun `report submission maps validation errors to localized messages`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val japaneseValidationRepository = FakeReportRepository(
            submitError = IllegalArgumentException("報告のタイトルを入力してください")
        )
        val japaneseValidationViewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            reportRepository = japaneseValidationRepository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )
        japaneseValidationViewModel.onReportTypeSelected("crowding")
        japaneseValidationViewModel.onReportSubmitted()

        assertEquals(
            "報告のタイトルを入力してください",
            japaneseValidationViewModel.uiState.value.reportsTab.reportSubmitErrorMessage,
        )
        japaneseValidationViewModel.clear()

        val englishValidationRepository = FakeReportRepository(
            submitError = IllegalArgumentException("title must not be empty")
        )
        val englishValidationViewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            reportRepository = englishValidationRepository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )
        englishValidationViewModel.onReportTypeSelected("crowding")
        englishValidationViewModel.onReportSubmitted()

        assertEquals(
            VALIDATION_ERROR_MESSAGE,
            englishValidationViewModel.uiState.value.reportsTab.reportSubmitErrorMessage,
        )
        englishValidationViewModel.clear()
    }

    @Test
    fun `technical errors are mapped to localized fallback messages`() {
        assertEquals(
            TIMEOUT_ERROR_MESSAGE,
            IllegalStateException("request timed out").toUserFacingMessage("fallback"),
        )
        assertEquals(
            SERVER_ERROR_MESSAGE,
            ConnectRpcException("internal", "java.lang.IllegalStateException: boom", 500)
                .toUserFacingMessage("fallback"),
        )
        assertEquals(
            "対象のデータが見つかりませんでした",
            ConnectRpcException("not_found", "record missing", 404).toUserFacingMessage("fallback"),
        )
        assertEquals(
            "fallback",
            IllegalStateException("opaque technical failure").toUserFacingMessage("fallback"),
        )
    }

    @Test
    fun `blank placement status name is normalized from projection current placement name`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        placementName = "",
                        placementStatus = PlacementStatusUiModel(placementName = ""),
                    ),
                    currentPlacementName = "Gate Normalized",
                    currentAssignmentId = "assign-normalized",
                    currentAssignmentStatus = OperationAssignmentStatus.ACTIVE,
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        val state = viewModel.uiState.value
        assertEquals("Gate Normalized", state.currentPlacementName)
        assertEquals("Gate Normalized", state.homeOverview.placementName)
        assertEquals("Gate Normalized", state.homeOverview.placementStatus.placementName)
        assertEquals("現在の配置", state.homeOverview.placementStatus.headline)
        viewModel.clear()
    }

    @Test
    fun `new assignment clears local placement override`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        placementName = "Gate E",
                    ),
                    currentPlacementName = "Gate E",
                    currentAssignmentId = "assign-old",
                    currentAssignmentStatus = dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus.PENDING,
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onPlacementChangeConfirmed()
        assertEquals(PlacementPhase.EN_ROUTE, viewModel.uiState.value.homeOverview.placementStatus.phase)

        repository.emit(
            "tanaka",
            AppShellOperationsProjection(
                homeOverview = AppShellHomeOverview(
                    placementName = "Gate F",
                ),
                currentPlacementName = "Gate F",
                currentAssignmentId = "assign-new",
                currentAssignmentStatus = dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus.PENDING,
            )
        )

        assertEquals("assign-new", viewModel.uiState.value.homeOverview.placementStatus.assignId)
        assertEquals(PlacementPhase.PENDING_CHANGE, viewModel.uiState.value.homeOverview.placementStatus.phase)
        assertEquals("配置が変更されました", viewModel.uiState.value.homeOverview.placementStatus.headline)

        viewModel.clear()
    }

    @Test
    fun `home instruction shortcut is ignored when there is no instruction detail loaded`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onHomeInstructionSelected()

        assertEquals(AppTab.HOME, viewModel.uiState.value.selectedTab)
        assertEquals(null, viewModel.uiState.value.instructionsTab.selectedInstruction?.id)
        assertEquals(null, viewModel.uiState.value.instructionsTab.featuredInstruction?.id)
        assertEquals(false, viewModel.uiState.value.instructionsTab.isShowingThread)
        viewModel.clear()
    }

    @Test
    fun `featured instruction falls back to first item when home overview id is missing`() = runTest {
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        currentInstruction = "No matching id",
                        currentInstructionId = "missing-id",
                    ),
                    currentPlacementName = "未配属"
                )
            )
        )
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        assertEquals("missing-id", viewModel.uiState.value.instructionsTab.featuredInstruction?.id)
        assertEquals(emptyList(), viewModel.uiState.value.instructionsTab.otherInstructions.map { it.id })

        viewModel.clear()
    }

    @Test
    fun `opening instruction thread is ignored when there is no selected instruction`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onInstructionThreadOpened()

        assertEquals(AppTab.HOME, viewModel.uiState.value.selectedTab)
        assertEquals(null, viewModel.uiState.value.contactsTab.selectedThread?.id)
        assertEquals(false, viewModel.uiState.value.instructionsTab.isShowingThread)
        viewModel.clear()
    }

    @Test
    fun `opening instruction thread switches to contacts and selects thread`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            points = listOf(
                OperationPoint(
                    updatedAt = "",
                    reason = "test",
                    entityId = "gate-a",
                    pointId = "gate-a",
                    name = "Gate A",
                    description = "North entrance",
                )
            ),
            instructions = listOf(
                OperationInstruction(
                    updatedAt = "",
                    reason = "test",
                    entityId = "instruction-gate-a",
                    instructionId = "instruction-gate-a",
                    threadId = "thread-gate-a",
                    title = "Shift update",
                    description = "Move barricades",
                    pointIds = listOf("gate-a"),
                    staffIds = listOf("tanaka"),
                    status = dev.usbharu.tolo_staff.streaming.OperationInstructionStatus.ACTIVE,
                )
            ),
            threads = listOf(
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "thread-gate-a",
                    threadId = "thread-gate-a",
                    members = listOf("tanaka", "hq"),
                    displayTitle = "本部 / Gate A",
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "test",
                    entityId = "message-gate-a",
                    messageId = "message-gate-a",
                    threadId = "thread-gate-a",
                    instructionId = "instruction-gate-a",
                    staffId = "hq",
                    messageType = OperationMessageType.SIMPLE,
                    text = "南口の状況を共有してください",
                )
            )
        )
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        currentInstruction = "Move barricades",
                        currentInstructionId = "instruction-gate-a",
                    ),
                    currentPlacementName = "Gate A"
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            dataSource = dataSource,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onInstructionSelected("instruction-gate-a")
        viewModel.onInstructionThreadOpened()

        assertEquals(AppTab.CONTACTS, viewModel.uiState.value.selectedTab)
        assertEquals("thread-gate-a", viewModel.uiState.value.contactsTab.selectedThread?.id)
        assertEquals("本部 / Gate A", viewModel.uiState.value.contactsTab.selectedThread?.title)
        viewModel.clear()
    }

    @Test
    fun `closing contact thread keeps selection empty when no instruction thread was opened`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onContactBackToList()

        assertEquals(AppTab.CONTACTS, viewModel.uiState.value.selectedTab)
        assertEquals(null, viewModel.uiState.value.instructionsTab.selectedInstruction?.id)
        assertEquals(null, viewModel.uiState.value.contactsTab.selectedThread)
        viewModel.clear()
    }

    @Test
    fun `related reports load into detail and can open thread in contacts`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            staff = listOf(
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "tanaka",
                    staffId = "tanaka",
                    name = "田中",
                    roles = listOf("Aゲート担当"),
                )
            ),
            threads = listOf(
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "report-thread-1",
                    threadId = "report-thread-1",
                    members = listOf("tanaka", "hq"),
                    displayTitle = "本部 / 南口",
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "test",
                    entityId = "report-message-1",
                    messageId = "report-message-1",
                    threadId = "report-thread-1",
                    staffId = "tanaka",
                    messageType = OperationMessageType.REPORT,
                    reportId = "report-1",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            reportRepository = FakeReportRepository(
                reports = listOf(
                    RelevantReport(
                        reportId = "report-1",
                        threadId = "report-thread-1",
                        authorStaffId = "tanaka",
                        title = "導線報告",
                        summary = "南口の入場列は安定しています",
                        priorityLabel = "通常",
                        createdAtLabel = "2026-06-19T09:00:00Z",
                    )
                )
            ),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        assertEquals(1, viewModel.uiState.value.reportsTab.relatedReports.size)

        viewModel.onReportSelected("report-1")

        assertEquals(AppTab.REPORTS, viewModel.uiState.value.selectedTab)
        assertEquals("導線報告", viewModel.uiState.value.reportsTab.selectedReport?.title)
        assertEquals("南口の入場列は安定しています", viewModel.uiState.value.reportsTab.selectedReport?.summary)
        assertEquals("", viewModel.uiState.value.reportsTab.selectedReport?.detailPlaceholderMessage)

        viewModel.onReportThreadOpened()

        assertEquals(AppTab.CONTACTS, viewModel.uiState.value.selectedTab)
        assertEquals("本部 / 南口", viewModel.uiState.value.contactsTab.selectedThread?.title)
        assertEquals("report-1", viewModel.uiState.value.contactsTab.selectedThread?.messages?.singleOrNull()?.reportId)
        assertEquals("導線報告", viewModel.uiState.value.contactsTab.selectedThread?.messages?.singleOrNull()?.reportTitle)
        viewModel.onContactBackToList()
        assertEquals(AppTab.CONTACTS, viewModel.uiState.value.selectedTab)
        assertEquals(null, viewModel.uiState.value.contactsTab.selectedThread)
        assertEquals("導線報告", viewModel.uiState.value.reportsTab.selectedReport?.title)
        viewModel.onReportDetailClosed()
        assertEquals(null, viewModel.uiState.value.reportsTab.selectedReport)
        viewModel.clear()
    }

    @Test
    fun `contact report message opens report detail and closing detail returns to report list`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            staff = listOf(
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "tanaka",
                    staffId = "tanaka",
                    name = "田中",
                    roles = listOf("Aゲート担当"),
                )
            ),
            threads = listOf(
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "report-thread-1",
                    threadId = "report-thread-1",
                    members = listOf("tanaka", "hq"),
                    displayTitle = "本部 / 南口",
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "test",
                    entityId = "report-message-1",
                    messageId = "report-message-1",
                    threadId = "report-thread-1",
                    staffId = "tanaka",
                    messageType = OperationMessageType.REPORT,
                    reportId = "report-1",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            reportRepository = FakeReportRepository(
                reports = listOf(
                    RelevantReport(
                        reportId = "report-1",
                        threadId = "report-thread-1",
                        authorStaffId = "tanaka",
                        title = "導線報告",
                        summary = "南口の入場列は安定しています",
                        priorityLabel = "通常",
                        createdAtLabel = "2026-06-19T09:00:00Z",
                    )
                )
            ),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onContactThreadSelected("report-thread-1")
        viewModel.onContactReportMessageSelected("report-1")

        assertEquals(AppTab.REPORTS, viewModel.uiState.value.selectedTab)
        assertEquals("導線報告", viewModel.uiState.value.reportsTab.selectedReport?.title)

        viewModel.onReportDetailClosed()

        assertEquals(AppTab.REPORTS, viewModel.uiState.value.selectedTab)
        assertEquals(null, viewModel.uiState.value.reportsTab.selectedReport)
        viewModel.clear()
    }

    @Test
    fun `report messages without related report fall back to plain message rendering data`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            staff = listOf(
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "tanaka",
                    staffId = "tanaka",
                    name = "田中",
                )
            ),
            threads = listOf(
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "report-thread-missing",
                    threadId = "report-thread-missing",
                    members = listOf("tanaka", "hq"),
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "test",
                    entityId = "report-message-missing",
                    messageId = "report-message-missing",
                    threadId = "report-thread-missing",
                    staffId = "tanaka",
                    messageType = OperationMessageType.REPORT,
                    reportId = "missing-report",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            reportRepository = FakeReportRepository(),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onContactThreadSelected("report-thread-missing")

        val message = viewModel.uiState.value.contactsTab.selectedThread?.messages?.singleOrNull()
        assertEquals("missing-report", message?.reportId)
        assertEquals(null, message?.reportTitle)
        assertEquals("報告が共有されました: missing-report", message?.body)
        viewModel.clear()
    }

    @Test
    fun `clearing the view model does not stop the shared stream data source`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource()
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher,
        )

        viewModel.clear()

        assertEquals(0, dataSource.stopCalls)
    }

    @Test
    fun `placement confirmation refreshes the shared data source after success`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource()
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(placementName = "Gate D"),
                    currentPlacementName = "Gate D",
                    currentAssignmentId = "assign-local",
                    currentAssignmentStatus = OperationAssignmentStatus.PENDING,
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            dataSource = dataSource,
            assignmentStatusService = FakeAssignmentStatusService(),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onPlacementChangeConfirmed()

        assertEquals(PlacementPhase.EN_ROUTE, viewModel.uiState.value.homeOverview.placementStatus.phase)
        assertEquals(1, dataSource.refreshCalls)
        viewModel.clear()
    }

    @Test
    fun `dismissing an error clears the error message`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(placementName = "Gate G"),
                    currentPlacementName = "Gate G",
                    currentAssignmentId = "assign-fail",
                    currentAssignmentStatus = OperationAssignmentStatus.PENDING,
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            assignmentStatusService = FakeAssignmentStatusService(errorMessage = "network error"),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onPlacementChangeConfirmed()
        assertEquals(NETWORK_ERROR_MESSAGE, viewModel.uiState.value.errorMessage)

        viewModel.onDismissError()

        assertEquals(null, viewModel.uiState.value.errorMessage)
        viewModel.clear()
    }

    @Test
    fun `retry overview resubscribes overview and reports`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository()
        val reportRepository = FakeReportRepository()
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            reportRepository = reportRepository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onRetryOverview()

        assertEquals(listOf("tanaka", "tanaka"), repository.observedStaffIds)
        assertEquals(listOf("tanaka", "tanaka"), reportRepository.observedStaffIds)
        assertEquals(false, viewModel.uiState.value.isLoading)
        viewModel.clear()
    }

    @Test
    fun `fallback instruction summary can be selected and opened from home`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        currentInstruction = "No matching id",
                        currentInstructionId = "missing-id",
                        currentInstructionTitle = "本部指示",
                    ),
                    currentPlacementName = "未配属"
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onHomeInstructionSelected()

        assertEquals(AppTab.INSTRUCTIONS, viewModel.uiState.value.selectedTab)
        assertEquals("missing-id", viewModel.uiState.value.instructionsTab.selectedInstruction?.id)
        assertEquals("本部指示", viewModel.uiState.value.instructionsTab.selectedInstruction?.title)
        viewModel.clear()
    }

    @Test
    fun `contact send failure restores failed message only when draft is still blank`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            threads = listOf(
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "thread-1",
                    threadId = "thread-1",
                    members = listOf("tanaka", "sato"),
                    displayTitle = "Aゲート連絡",
                )
            )
        )
        val immediateFailureService = FakeContactChatService(errorMessage = "send failed")
        val immediateFailureViewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            contactChatService = immediateFailureService,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )
        immediateFailureViewModel.onContactThreadSelected("thread-1")
        immediateFailureViewModel.onContactDraftChanged("最初の下書き")
        immediateFailureViewModel.onContactSendClicked()

        assertEquals("最初の下書き", immediateFailureViewModel.uiState.value.contactsTab.selectedThread?.draftMessage)
        assertEquals("メッセージ送信に失敗しました", immediateFailureViewModel.uiState.value.errorMessage)
        immediateFailureViewModel.clear()

        val gate = CompletableDeferred<Unit>()
        val delayedFailureService = FakeContactChatService(errorMessage = "send failed", sendGate = gate)
        val delayedFailureViewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            contactChatService = delayedFailureService,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )
        delayedFailureViewModel.onContactThreadSelected("thread-1")
        delayedFailureViewModel.onContactDraftChanged("送信する下書き")
        delayedFailureViewModel.onContactSendClicked()
        delayedFailureViewModel.onContactDraftChanged("新しく入力した下書き")
        gate.complete(Unit)
        runCurrent()

        assertEquals("新しく入力した下書き", delayedFailureViewModel.uiState.value.contactsTab.selectedThread?.draftMessage)
        assertEquals("メッセージ送信に失敗しました", delayedFailureViewModel.uiState.value.errorMessage)
        delayedFailureViewModel.clear()
    }

    @Test
    fun `local created report is pruned after remote snapshot confirms it`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val reportRepository = FakeReportRepository(
            submittedReport = SubmittedReport(
                reportId = "report-created-1",
                threadId = "staff",
                createdAtLabel = "2026-06-22T00:00:00Z",
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = FakeOperationsStreamDataSource(
                threads = listOf(
                    OperationThread(
                        reason = "test",
                        entityId = "staff",
                        threadId = "staff",
                        displayTitle = "スタッフ連絡",
                    )
                )
            ),
            reportRepository = reportRepository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onReportTypeSelected("crowding")
        viewModel.onReportCommentChanged("南口が混雑しています")
        viewModel.onReportSubmitted()
        assertEquals("report-created-1", viewModel.uiState.value.reportsTab.relatedReports.single().reportId)

        reportRepository.emit(
            listOf(
                RelevantReport(
                    reportId = "report-created-1",
                    threadId = "staff",
                    authorStaffId = "tanaka",
                    title = "混雑報告",
                    summary = "南口が混雑しています",
                    priorityLabel = "通常",
                    createdAtLabel = "2026-06-22T00:00:00Z",
                )
            )
        )

        assertEquals("report-created-1", viewModel.uiState.value.reportsTab.relatedReports.single().reportId)
        assertEquals("staff", viewModel.uiState.value.contactsTab.threads.single().id)
        viewModel.clear()
    }

    @Test
    fun `related report loading retries with bounded backoff`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val reportRepository = FakeReportRepository(errorMessage = "load failed")
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            reportRepository = reportRepository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        assertEquals(1, reportRepository.observeCalls)
        advanceTimeBy(10_000)
        runCurrent()

        assertEquals(4, reportRepository.observeCalls)
        assertEquals("関連報告の取得に失敗しました", viewModel.uiState.value.reportsTab.reportsErrorMessage)
        viewModel.clear()
    }

    @Test
    fun `related report loading failure updates error state`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            reportRepository = FakeReportRepository(errorMessage = "load failed"),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        assertEquals("関連報告の取得に失敗しました", viewModel.uiState.value.reportsTab.reportsErrorMessage)
        assertFalse(viewModel.uiState.value.reportsTab.isLoadingRelatedReports)
        viewModel.clear()
    }

    @Test
    fun `new contact thread opens the event-wide staff conversation`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onContactNewThreadStarted()
        viewModel.onContactTargetTypeSelected(ContactTargetType.USER)
        viewModel.onContactTargetSelected("user-sato")

        assertEquals(false, viewModel.uiState.value.contactsTab.isChoosingTargetType)
        assertEquals("staff", viewModel.uiState.value.contactsTab.selectedThread?.id)
        assertEquals("スタッフ連絡", viewModel.uiState.value.contactsTab.selectedThread?.title)
        assertEquals("全スタッフ", viewModel.uiState.value.contactsTab.selectedThread?.target?.displayName)
        assertEquals(0, viewModel.uiState.value.contactsTab.threads.size)
        assertEquals(null, viewModel.uiState.value.contactsTab.selectedThread?.messages?.lastOrNull()?.body)
        viewModel.clear()
    }

    @Test
    fun `contact thread send delegates to chat service and clears draft`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val chatService = FakeContactChatService()
        val dataSource = FakeOperationsStreamDataSource(
            staff = listOf(
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "tanaka",
                    staffId = "tanaka",
                    name = "田中",
                    roles = listOf("Aゲート担当"),
                ),
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "sato",
                    staffId = "sato",
                    name = "佐藤",
                    roles = listOf("巡回担当"),
                ),
            ),
            threads = listOf(
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "thread-1",
                    threadId = "thread-1",
                    members = listOf("tanaka", "sato"),
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "",
                    reason = "test",
                    entityId = "message-1",
                    messageId = "message-1",
                    threadId = "thread-1",
                    staffId = "sato",
                    messageType = OperationMessageType.SIMPLE,
                    text = "了解です",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            contactChatService = chatService,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onContactThreadSelected("thread-1")
        viewModel.onContactDraftChanged("こちら配置済みです")
        viewModel.onContactSendClicked()

        assertEquals("", viewModel.uiState.value.contactsTab.selectedThread?.draftMessage)
        assertEquals(listOf(Triple("thread-1", "tanaka", "こちら配置済みです")), chatService.sentMessages)

        viewModel.clear()
    }

    @Test
    fun `contact thread draft survives overview refresh`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            staff = listOf(
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "tanaka",
                    staffId = "tanaka",
                    name = "田中",
                    roles = listOf("Aゲート担当"),
                ),
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "sato",
                    staffId = "sato",
                    name = "佐藤",
                    roles = listOf("巡回担当"),
                ),
            ),
            threads = listOf(
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "thread-1",
                    threadId = "thread-1",
                    members = listOf("tanaka", "sato"),
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "",
                    reason = "test",
                    entityId = "message-1",
                    messageId = "message-1",
                    threadId = "thread-1",
                    staffId = "sato",
                    messageType = OperationMessageType.SIMPLE,
                    text = "了解です",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onContactThreadSelected("thread-1")
        viewModel.onContactDraftChanged("下書き")
        dataSource.messagesFlow.value = dataSource.messagesFlow.value + OperationMessage(
            updatedAt = "",
            reason = "test",
            entityId = "message-2",
            messageId = "message-2",
            threadId = "thread-1",
            staffId = "tanaka",
            messageType = OperationMessageType.SIMPLE,
            text = "追加メッセージ",
        )

        assertEquals("下書き", viewModel.uiState.value.contactsTab.selectedThread?.draftMessage)
        assertTrue(viewModel.uiState.value.contactsTab.selectedThread?.canReply == true)

        viewModel.clear()
    }

    @Test
    fun `switching current staff refreshes overview and current user labels`() = runTest {
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        placementName = "Gate A",
                        placementDetail = "North entrance",
                        currentInstruction = "Tanaka instruction",
                    ),
                    currentPlacementName = "Gate A"
                ),
                "sato" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        placementName = "Patrol",
                        placementDetail = "West hall",
                        currentInstruction = "Sato instruction",
                    ),
                    currentPlacementName = "Patrol"
                ),
            )
        )
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onCurrentStaffSelected("sato")

        assertEquals(listOf("tanaka", "sato"), repository.observedStaffIds)
        assertEquals("佐藤", viewModel.uiState.value.currentStaff.displayName)
        assertEquals("Patrol", viewModel.uiState.value.currentPlacementName)
        assertEquals("Sato instruction", viewModel.uiState.value.homeOverview.currentInstruction)
        assertEquals("home-overview-instruction", viewModel.uiState.value.instructionsTab.featuredInstruction?.id)
        assertEquals(null, viewModel.uiState.value.instructionsTab.selectedInstruction)

        viewModel.clear()
    }

    @Test
    fun `contact thread messages mark sender and current user correctly`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            staff = listOf(
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "tanaka",
                    staffId = "tanaka",
                    name = "田中",
                    roles = listOf("Aゲート担当"),
                ),
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "sato",
                    staffId = "sato",
                    name = "佐藤",
                    roles = listOf("巡回担当"),
                ),
            ),
            threads = listOf(
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "thread-1",
                    threadId = "thread-1",
                    members = listOf("tanaka", "sato"),
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "2026-06-18T09:00:00Z",
                    reason = "test",
                    entityId = "message-1",
                    messageId = "message-1",
                    threadId = "thread-1",
                    staffId = "sato",
                    messageType = OperationMessageType.SIMPLE,
                    text = "了解です",
                ),
                OperationMessage(
                    updatedAt = "2026-06-18T09:01:00Z",
                    reason = "test",
                    entityId = "message-2",
                    messageId = "message-2",
                    threadId = "thread-1",
                    staffId = "tanaka",
                    messageType = OperationMessageType.SIMPLE,
                    text = "こちら配置済みです",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onContactThreadSelected("thread-1")

        val initialMessages = viewModel.uiState.value.contactsTab.selectedThread?.messages.orEmpty()
        assertEquals(listOf("佐藤", "田中"), initialMessages.map { it.senderName })
        assertEquals(listOf(false, true), initialMessages.map { it.isCurrentUser })

        viewModel.onCurrentStaffSelected("sato")
        viewModel.onContactThreadSelected("thread-1")

        val switchedMessages = viewModel.uiState.value.contactsTab.selectedThread?.messages.orEmpty()
        assertEquals(listOf("佐藤", "田中"), switchedMessages.map { it.senderName })
        assertEquals(listOf(true, false), switchedMessages.map { it.isCurrentUser })
        assertFalse(switchedMessages.any { it.senderName == "null" })

        viewModel.clear()
    }

    @Test
    fun `sender name alone does not restore current user when streamed sender id is null literal`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            staff = listOf(
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "tanaka",
                    staffId = "tanaka",
                    name = "田中",
                    roles = listOf("Aゲート担当"),
                ),
                OperationStaff(
                    updatedAt = "",
                    reason = "test",
                    entityId = "sato",
                    staffId = "sato",
                    name = "佐藤",
                    roles = listOf("巡回担当"),
                ),
            ),
            threads = listOf(
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "thread-gate-a",
                    threadId = "thread-gate-a",
                    members = listOf("tanaka", "sato"),
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "message.created",
                    entityId = "message-1",
                    messageId = "message-1",
                    threadId = "thread-gate-a",
                    staffId = "null",
                    messageType = OperationMessageType.SIMPLE,
                    text = "こちら配置済みです",
                    senderName = "田中",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onContactThreadSelected("thread-gate-a")

        val message = viewModel.uiState.value.contactsTab.selectedThread?.messages?.single()
        assertEquals("田中", message?.senderName)
        assertEquals(false, message?.isCurrentUser)

        viewModel.clear()
    }

    @Test
    fun `unknown current staff does not start overview observation`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = FakeOperationsOverviewRepository()
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            currentStaffSession = MockCurrentStaffSession(coroutineContext = dispatcher),
            coroutineContext = dispatcher
        )

        assertEquals(emptyList(), repository.observedStaffIds)
        assertEquals(false, viewModel.uiState.value.isLoading)
        assertEquals("スタッフ情報を取得できませんでした", viewModel.uiState.value.errorMessage)

        viewModel.clear()
    }

    @Test
    fun `contacts tab sorts threads by latest message and uses display title`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            staff = listOf(
                OperationStaff(updatedAt = "", reason = "test", entityId = "tanaka", staffId = "tanaka", name = "田中"),
                OperationStaff(updatedAt = "", reason = "test", entityId = "sato", staffId = "sato", name = "佐藤"),
            ),
            threads = listOf(
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "thread-old",
                    threadId = "thread-old",
                    members = listOf("tanaka", "sato"),
                ),
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "thread-none",
                    threadId = "thread-none",
                    members = listOf("tanaka", "sato"),
                ),
                OperationThread(
                    updatedAt = "",
                    reason = "test",
                    entityId = "thread-new",
                    threadId = "thread-new",
                    members = listOf("tanaka", "sato"),
                    displayTitle = "Aゲート連絡",
                ),
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "test",
                    entityId = "message-1",
                    messageId = "message-1",
                    threadId = "thread-old",
                    staffId = "sato",
                    messageType = OperationMessageType.SIMPLE,
                    text = "old",
                ),
                OperationMessage(
                    updatedAt = "2026-06-19T10:00:00Z",
                    reason = "test",
                    entityId = "message-2",
                    messageId = "message-2",
                    threadId = "thread-new",
                    staffId = "sato",
                    messageType = OperationMessageType.SIMPLE,
                    text = "new",
                ),
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        val threads = viewModel.uiState.value.contactsTab.threads
        assertEquals(listOf("thread-new", "thread-old", "thread-none"), threads.map { it.id })
        assertEquals(listOf("Aゲート連絡", "佐藤", "佐藤"), threads.map { it.title })

        viewModel.onContactThreadSelected("thread-new")
        assertEquals("Aゲート連絡", viewModel.uiState.value.contactsTab.selectedThread?.title)

        viewModel.clear()
    }

    @Test
    fun `report submission works without selecting a place and opens the staff thread`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val reportRepository = FakeReportRepository(
            submittedReport = SubmittedReport(
                reportId = "report-created-1",
                threadId = "staff",
                createdAtLabel = "2026-06-22T00:00:00Z",
            )
        )
        val dataSource = FakeOperationsStreamDataSource(
            threads = listOf(
                OperationThread(
                    reason = "test",
                    entityId = "staff",
                    threadId = "staff",
                    members = emptyList(),
                    displayTitle = "スタッフ連絡",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            reportRepository = reportRepository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onReportTypeSelected("crowding")
        viewModel.onReportCommentChanged("南口が混雑しています")
        viewModel.onReportUrgencySelected("高")
        viewModel.onReportSubmitted()

        val request = reportRepository.submittedRequests.single()
        assertEquals("tanaka", request.currentStaffId)
        assertEquals("混雑報告", request.title)
        assertTrue(request.summary.contains("南口が混雑しています"))
        assertTrue(request.summary.contains("[高]"))
        assertFalse(request.summary.contains("混雑報告"))
        assertEquals("高", request.priorityLabel)

        val state = viewModel.uiState.value
        assertEquals(AppTab.CONTACTS, state.selectedTab)
        assertEquals(false, state.reportsTab.isLoadingRelatedReports)
        assertEquals(null, state.reportsTab.reportsErrorMessage)
        assertEquals(ReportFlowStep.TYPE_SELECTION, state.reportsTab.step)
        assertEquals("通常", state.reportsTab.draft.urgencyLabel)
        val report = state.reportsTab.relatedReports.single()
        assertEquals("report-created-1", report.reportId)
        assertEquals("staff", report.threadId)
        assertEquals("混雑報告", report.title)
        assertEquals("全スタッフ", report.targetLabel)
        assertEquals("田中", report.authorName)

        val thread = state.contactsTab.selectedThread
        assertEquals("staff", thread?.id)
        assertEquals("スタッフ連絡", thread?.title)
        assertEquals("全スタッフ", thread?.target?.displayName)
        val submittedMessage = thread?.messages?.single()
        assertEquals("report-created-1", submittedMessage?.reportId)
        assertEquals("混雑報告", submittedMessage?.reportTitle)
        assertTrue(submittedMessage?.body?.contains("南口が混雑しています") == true)
        assertEquals(listOf("staff"), state.contactsTab.threads.map { it.id })
        assertEquals("スタッフ連絡", state.contactsTab.threads.single().title)
        assertEquals(1, dataSource.refreshCalls)
        viewModel.clear()
    }

    @Test
    fun `report submission is not blocked while related reports are loading`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val reportRepository = FakeReportRepository(observeDelayMillis = 10_000)
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            reportRepository = reportRepository,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        assertTrue(viewModel.uiState.value.reportsTab.isLoadingRelatedReports)
        assertFalse(viewModel.uiState.value.reportsTab.isSubmittingReport)

        viewModel.onReportTypeSelected("crowding")
        viewModel.onReportCommentChanged("南口が混雑しています")
        viewModel.onReportSubmitted()

        assertEquals(1, reportRepository.submittedRequests.size)
        assertFalse(viewModel.uiState.value.reportsTab.isSubmittingReport)
        assertTrue(viewModel.uiState.value.reportsTab.isLoadingRelatedReports)
        viewModel.clear()
    }

    @Test
    fun `report submission failure surfaces reports error message`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            reportRepository = FakeReportRepository(submitErrorMessage = "submit failed"),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        viewModel.onReportTypeSelected("safety")
        viewModel.onReportCommentChanged("危険箇所があります")
        viewModel.onReportSubmitted()

        val state = viewModel.uiState.value
        assertEquals(false, state.reportsTab.isLoadingRelatedReports)
        assertEquals("報告の送信に失敗しました", state.reportsTab.reportSubmitErrorMessage)
        assertEquals(null, state.reportsTab.reportsErrorMessage)
        assertEquals(ReportFlowStep.DRAFT_INPUT, state.reportsTab.step)
        assertEquals("safety", state.reportsTab.draft.selectedTypeId)
        assertEquals(AppTab.HOME, state.selectedTab)
        viewModel.clear()
    }

    @Test
    fun `instruction sender name is shown as target and opens the staff thread`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            instructions = listOf(
                OperationInstruction(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "grpc.listStaffMessages",
                    entityId = "instruction-1",
                    instructionId = "instruction-1",
                    threadId = "staff",
                    title = "列整理を開始",
                    description = "Aゲート前に誘導してください",
                    staffIds = listOf("tanaka"),
                    status = dev.usbharu.tolo_staff.streaming.OperationInstructionStatus.ACTIVE,
                    senderId = "hq",
                    senderName = "本部",
                )
            ),
            threads = listOf(
                OperationThread(
                    reason = "grpc.listStaffMessages",
                    entityId = "staff",
                    threadId = "staff",
                    members = emptyList(),
                    displayTitle = "スタッフ連絡",
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "grpc.listStaffMessages",
                    entityId = "instruction-1",
                    messageId = "instruction-1",
                    threadId = "staff",
                    staffId = "hq",
                    messageType = OperationMessageType.SIMPLE,
                    text = "列整理を開始\nAゲート前に誘導してください",
                    senderName = "本部",
                )
            ),
        )
        val repository = FakeOperationsOverviewRepository(
            projections = mapOf(
                "tanaka" to AppShellOperationsProjection(
                    homeOverview = AppShellHomeOverview(
                        currentInstruction = "列整理を開始: Aゲート前に誘導してください",
                        currentInstructionId = "instruction-1",
                    ),
                    currentPlacementName = "Aゲート",
                )
            )
        )
        val viewModel = AppShellViewModel(
            overviewRepository = repository,
            dataSource = dataSource,
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        val summary = viewModel.uiState.value.instructionsTab.instructions.single()
        assertEquals("instruction-1", summary.id)
        assertEquals("本部", summary.targetName)
        assertEquals("instruction-1", viewModel.uiState.value.homeOverview.currentInstructionId)

        viewModel.onInstructionSelected("instruction-1")
        val detail = viewModel.uiState.value.instructionsTab.selectedInstruction
        assertEquals("本部", detail?.target?.displayName)
        assertEquals("全スタッフ", detail?.target?.subtitle)
        assertEquals("staff", detail?.threadId)

        viewModel.onInstructionThreadOpened()

        assertEquals(AppTab.CONTACTS, viewModel.uiState.value.selectedTab)
        assertEquals("staff", viewModel.uiState.value.contactsTab.selectedThread?.id)
        assertEquals("スタッフ連絡", viewModel.uiState.value.contactsTab.selectedThread?.title)
        viewModel.clear()
    }

    @Test
    fun `contacts show the event-wide staff thread and resolve report cards with author names`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val dataSource = FakeOperationsStreamDataSource(
            staff = listOf(
                OperationStaff(staffId = "tanaka", name = "田中"),
                OperationStaff(staffId = "sato", name = "佐藤"),
            ),
            threads = listOf(
                OperationThread(
                    reason = "grpc.listStaffMessages",
                    entityId = "staff",
                    threadId = "staff",
                    members = emptyList(),
                    displayTitle = "スタッフ連絡",
                )
            ),
            messages = listOf(
                OperationMessage(
                    updatedAt = "2026-06-19T09:00:00Z",
                    reason = "grpc.listStaffMessages",
                    entityId = "report-1",
                    messageId = "report-1",
                    threadId = "staff",
                    staffId = "sato",
                    messageType = OperationMessageType.REPORT,
                    reportId = "report-1",
                    text = "安全報告\n足元注意",
                    senderName = "佐藤",
                ),
                OperationMessage(
                    updatedAt = "2026-06-19T09:05:00Z",
                    reason = "grpc.listStaffMessages",
                    entityId = "message-1",
                    messageId = "message-1",
                    threadId = "staff",
                    staffId = "tanaka",
                    messageType = OperationMessageType.SIMPLE,
                    text = "確認しました",
                    senderName = "田中",
                ),
            ),
        )
        val viewModel = AppShellViewModel(
            overviewRepository = FakeOperationsOverviewRepository(),
            dataSource = dataSource,
            reportRepository = FakeReportRepository(
                reports = listOf(
                    RelevantReport(
                        reportId = "report-1",
                        threadId = "staff",
                        authorStaffId = "sato",
                        title = "安全報告",
                        summary = "足元注意",
                        priorityLabel = "高",
                        createdAtLabel = "2026-06-19T09:00:00Z",
                    )
                )
            ),
            currentStaffSession = createSession(dispatcher),
            coroutineContext = dispatcher
        )

        val threadSummary = viewModel.uiState.value.contactsTab.threads.single()
        assertEquals("staff", threadSummary.id)
        assertEquals("スタッフ連絡", threadSummary.title)
        assertEquals("確認しました", threadSummary.lastMessagePreview)
        val homeRelatedContact = viewModel.uiState.value.homeOverview.relatedContacts.single()
        assertEquals("staff", homeRelatedContact.id)
        assertEquals("スタッフ連絡", homeRelatedContact.title)
        assertEquals("確認しました", homeRelatedContact.lastMessagePreview)

        viewModel.onContactThreadSelected("staff")

        assertEquals("staff", viewModel.uiState.value.contactsTab.selectedThread?.id)
        assertEquals(listOf("佐藤", "田中"), viewModel.uiState.value.contactsTab.selectedThread?.messages?.map { it.senderName })
        val reportMessage = viewModel.uiState.value.contactsTab.selectedThread?.messages?.first()
        assertEquals("report-1", reportMessage?.reportId)
        assertEquals("佐藤", reportMessage?.reportAuthorName)
        assertEquals("安全報告", reportMessage?.reportTitle)
        assertEquals("高", reportMessage?.reportPriorityLabel)

        viewModel.onContactReportMessageSelected("report-1")
        assertEquals("安全報告", viewModel.uiState.value.reportsTab.selectedReport?.title)
        assertEquals("佐藤", viewModel.uiState.value.reportsTab.selectedReport?.authorName)
        assertEquals("スタッフ連絡", viewModel.uiState.value.reportsTab.selectedReport?.targetLabel)
        viewModel.clear()
    }

    private fun createSession(dispatcher: CoroutineContext): CurrentStaffSession = MockCurrentStaffSession(
        initialStaff = listOf(
            CurrentStaffMember("tanaka", "田中", "Aゲート担当"),
            CurrentStaffMember("sato", "佐藤", "巡回担当"),
        ),
        coroutineContext = dispatcher
    )
}

private class FakeEventRepository(
    private val event: OperationEvent = OperationEvent(),
) : EventRepository {
    override fun observeCurrentEvent(): Flow<OperationEvent> = flowOf(event)
}

private class FakeOperationsOverviewRepository(
    private val projections: Map<String, AppShellOperationsProjection> = mapOf(
        "tanaka" to AppShellOperationsProjection(
            homeOverview = AppShellHomeOverview(),
            currentPlacementName = "未配属"
        )
    )
) : OperationsOverviewRepository {
    val observedStaffIds = mutableListOf<String>()
    private val projectionFlows = projections.mapValues { MutableStateFlow(it.value) }.toMutableMap()

    override fun observeOverview(currentStaffId: String): Flow<AppShellOperationsProjection> {
        observedStaffIds += currentStaffId
        return projectionFlows.getOrPut(currentStaffId) {
            MutableStateFlow(projections[currentStaffId] ?: projections.getValue("tanaka"))
        }
    }

    fun emit(currentStaffId: String, projection: AppShellOperationsProjection) {
        projectionFlows.getOrPut(currentStaffId) {
            MutableStateFlow(projection)
        }.value = projection
    }
}

private class FakeContactChatService(
    private val errorMessage: String? = null,
    private val error: Throwable? = null,
    private val sendGate: CompletableDeferred<Unit>? = null,
) : ContactChatService {
    val sentMessages = mutableListOf<Triple<String, String, String>>()

    override fun observeRooms(currentStaffId: String): Flow<List<ChatRoom>> = flowOf(emptyList())

    override fun observeMessages(roomId: String, currentStaffId: String): Flow<List<ChatMessage>> = flowOf(emptyList())

    override suspend fun sendSimpleMessage(roomId: String, currentStaffId: String, text: String) {
        sentMessages += Triple(roomId, currentStaffId, text)
        sendGate?.await()
        (error ?: errorMessage?.let(::IllegalStateException))?.let { throw it }
    }
}

private data class SubmittedReportRequest(
    val currentStaffId: String,
    val title: String,
    val summary: String,
    val priorityLabel: String,
)

private class FakeReportRepository(
    private val reports: List<RelevantReport> = emptyList(),
    private val errorMessage: String? = null,
    private val submittedReport: SubmittedReport = SubmittedReport(
        reportId = "report-1",
        threadId = "thread-1",
    ),
    private val submitErrorMessage: String? = null,
    private val submitError: Throwable? = null,
    private val observeDelayMillis: Long = 0,
) : ReportRepository {
    val submittedRequests = mutableListOf<SubmittedReportRequest>()
    val observedStaffIds = mutableListOf<String>()
    var observeCalls: Int = 0
        private set
    private var reportsFlow = MutableStateFlow(reports)

    fun emit(nextReports: List<RelevantReport>) {
        reportsFlow.value = nextReports
    }

    override fun observeRelevantReports(currentStaffId: String): Flow<List<RelevantReport>> {
        observedStaffIds += currentStaffId
        return flow {
            observeCalls += 1
            if (observeDelayMillis > 0) {
                delay(observeDelayMillis)
            }
            errorMessage?.let { error(it) }
            emitAll(reportsFlow)
        }
    }

    override suspend fun listRelevantReports(currentStaffId: String): List<RelevantReport> {
        errorMessage?.let { error(it) }
        return reports
    }

    override suspend fun submitReport(
        currentStaffId: String,
        title: String,
        summary: String,
        priorityLabel: String,
    ): SubmittedReport {
        submittedRequests += SubmittedReportRequest(currentStaffId, title, summary, priorityLabel)
        (submitError ?: submitErrorMessage?.let(::IllegalStateException))?.let { throw it }
        return submittedReport
    }
}

private class FakeAssignmentStatusService(
    private val errorMessage: String? = null,
    private val error: Throwable? = null,
) : AssignmentStatusService {
    val updatedStatuses = mutableListOf<Pair<String, OperationAssignmentStatus>>()

    override suspend fun updateStatus(assignId: String, status: OperationAssignmentStatus) {
        updatedStatuses += assignId to status
        (error ?: errorMessage?.let(::IllegalStateException))?.let { throw it }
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
    val threadsFlow = MutableStateFlow(threads)
    val messagesFlow = MutableStateFlow(messages)
    var stopCalls: Int = 0
        private set
    var refreshCalls: Int = 0
        private set

    override fun observePoints(): Flow<List<OperationPoint>> = pointsFlow

    override fun observeStaff(): Flow<List<OperationStaff>> = staffFlow

    override fun observeAssignments(): Flow<List<OperationAssignment>> = assignmentsFlow

    override fun observeInstructions(): Flow<List<OperationInstruction>> = instructionsFlow

    override fun observeThreads(): Flow<List<OperationThread>> = threadsFlow

    override fun observeMessages(): Flow<List<OperationMessage>> = messagesFlow

    override fun start() = Unit

    override fun stop() {
        stopCalls += 1
    }

    override suspend fun refreshNow(currentStaffId: String) {
        refreshCalls += 1
    }
}
