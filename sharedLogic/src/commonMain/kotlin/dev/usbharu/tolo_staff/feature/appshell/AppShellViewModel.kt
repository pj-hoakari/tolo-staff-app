package dev.usbharu.tolo_staff.feature.appshell

import dev.usbharu.tolo_staff.feature.contactchat.ContactChatService
import dev.usbharu.tolo_staff.feature.contactchat.NoOpContactChatService
import dev.usbharu.tolo_staff.feature.contactchat.deriveTitle
import dev.usbharu.tolo_staff.feature.contactchat.sortedByLatestMessage
import dev.usbharu.tolo_staff.feature.contactchat.toPreviewBody
import dev.usbharu.tolo_staff.feature.contactchat.toUiMessage
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.streaming.AppShellOperationsProjection
import dev.usbharu.tolo_staff.streaming.CurrentStaffMember
import dev.usbharu.tolo_staff.streaming.CurrentStaffSession
import dev.usbharu.tolo_staff.streaming.AuthenticatedCurrentStaffSession
import dev.usbharu.tolo_staff.streaming.NoOpOperationsStreamDataSource
import dev.usbharu.tolo_staff.streaming.OperationAssignment
import dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus
import dev.usbharu.tolo_staff.streaming.OperationInstruction
import dev.usbharu.tolo_staff.streaming.OperationInstructionStatus
import dev.usbharu.tolo_staff.streaming.OperationMessage
import dev.usbharu.tolo_staff.streaming.OperationPoint
import dev.usbharu.tolo_staff.streaming.OperationStaff
import dev.usbharu.tolo_staff.streaming.OperationThread
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepository
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepositoryImpl
import dev.usbharu.tolo_staff.streaming.OperationsStreamDataSource
import dev.usbharu.tolo_staff.streaming.STAFF_CONVERSATION_THREAD_ID
import dev.usbharu.tolo_staff.streaming.STAFF_CONVERSATION_TITLE
import dev.usbharu.tolo_staff.streaming.compareIsoTimestamps
import dev.usbharu.tolo_staff.streaming.formatEventTimeLabel
import dev.usbharu.tolo_staff.streaming.isUnknown
import dev.usbharu.tolo_staff.streaming.relevantTo
import dev.usbharu.tolo_staff.streaming.sortedOperationMessages
import dev.usbharu.tolo_staff.viewmodel.StateEffectViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.internal.SynchronizedObject
import kotlinx.coroutines.internal.synchronized
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform
import kotlin.coroutines.CoroutineContext

@OptIn(InternalCoroutinesApi::class)
class AppShellViewModel(
    private val overviewRepository: OperationsOverviewRepository = OperationsOverviewRepositoryImpl(
        dataSource = NoOpOperationsStreamDataSource()
    ),
    private val dataSource: OperationsStreamDataSource = NoOpOperationsStreamDataSource(),
    private val contactChatService: ContactChatService = NoOpContactChatService(),
    private val currentStaffSession: CurrentStaffSession = AuthenticatedCurrentStaffSession(),
    private val reportRepository: ReportRepository = NoOpReportRepository(),
    private val assignmentStatusService: AssignmentStatusService = NoOpAssignmentStatusService(),
    private val eventRepository: EventRepository = resolveEventRepository(),
    coroutineContext: CoroutineContext = Dispatchers.Default
) : StateEffectViewModel<AppShellUiState, Unit>(
    initialState = initialState(
        currentStaff = currentStaffSession.currentStaffSnapshot,
        availableStaff = currentStaffSession.availableStaff.value,
    ),
    coroutineContext = coroutineContext
) {
    private val logger = AppLogger.withTag("AppShellViewModel")
    private val internalStateLock = SynchronizedObject()
    private var isCurrentStaffReady: Boolean = currentStaffSession.isReady.value
    private var overviewJob: Job? = null
    private var staffSessionJob: Job? = null
    private var reportLoadJob: Job? = null
    private var observedStaffId: String? = null
    private var instructionDetailsById: Map<String, InstructionDetailUiModel> = emptyMap()
    private var contactDetailsById: Map<String, ContactThreadDetailUiModel> = emptyMap()
    private var localCreatedReports: List<RelatedReportUiModel> = emptyList()
    private var localCreatedContactThreads: Map<String, ContactThreadDetailUiModel> = emptyMap()
    private var placementPhaseOverridesByAssignId: Map<String, PlacementPhase> = emptyMap()
    private var lastObservedPlacementAssignId: String? = null

    private inline fun <T> withInternalState(block: () -> T): T = synchronized(internalStateLock, block)

    init {
        staffSessionJob = combine(
            currentStaffSession.currentStaff,
            currentStaffSession.availableStaff,
            currentStaffSession.isReady,
        ) { currentStaff, availableStaff, isReady ->
            Triple(currentStaff, availableStaff, isReady)
        }
            .onEach { (currentStaff, availableStaff, isReady) ->
                logger.debug {
                    "Current staff session updated: staffId=${currentStaff.staffId}, availableStaff=${availableStaff.size}, isReady=$isReady"
                }
                val (readinessChanged, didChange) = withInternalState {
                    val readinessChanged = isCurrentStaffReady != isReady
                    isCurrentStaffReady = isReady
                    val didChange = observedStaffId != currentStaff.staffId
                    observedStaffId = currentStaff.staffId
                    if (didChange || readinessChanged) {
                        localCreatedReports = emptyList()
                        localCreatedContactThreads = emptyMap()
                        placementPhaseOverridesByAssignId = emptyMap()
                        lastObservedPlacementAssignId = null
                    }
                    readinessChanged to didChange
                }

                updateState { state ->
                    if (!isReady) {
                        state.copy(
                            currentStaff = currentStaff.toUiModel(),
                            availableStaff = availableStaff.map { it.toUiModel() },
                            isLoading = true,
                            errorMessage = null,
                        )
                    } else if (currentStaff.isUnknown()) {
                        initialState(
                            currentStaff = currentStaff,
                            availableStaff = availableStaff,
                        ).copy(
                            selectedTab = state.selectedTab,
                            isLoading = false,
                            errorMessage = "スタッフ情報を取得できませんでした",
                        )
                    } else if (didChange || readinessChanged) {
                        initialState(
                            currentStaff = currentStaff,
                            availableStaff = availableStaff,
                        ).copy(
                            selectedTab = state.selectedTab,
                            isLoading = true,
                            errorMessage = null,
                        )
                    } else {
                        state.copy(
                            currentStaff = currentStaff.toUiModel(),
                            availableStaff = availableStaff.map { it.toUiModel() },
                            errorMessage = null,
                        )
                    }
                }

                if (!isReady || currentStaff.isUnknown()) {
                    logger.info {
                        "Stopping overview observation: isReady=$isReady, staffId=${currentStaff.staffId}, isUnknown=${currentStaff.isUnknown()}"
                    }
                    overviewJob?.cancel()
                    reportLoadJob?.cancel()
                    return@onEach
                }

                if (didChange || readinessChanged) {
                    logger.info {
                        "Refreshing overview observation: staffId=${currentStaff.staffId}, readinessChanged=$readinessChanged"
                    }
                    observeOverview(currentStaff.staffId)
                    loadRelatedReports(currentStaff.staffId)
                }
            }
            .launchIn(viewModelScope)
    }

    fun onCurrentStaffSelected(staffId: String) {
        logger.info { "Current staff selected from UI: staffId=$staffId" }
        currentStaffSession.selectStaff(staffId)
    }

    fun onTabSelected(tab: AppTab) {
        logger.debug { "Tab selected: tab=$tab" }
        updateState { it.copy(selectedTab = tab) }
    }

    fun onRetryOverview() {
        val currentStaff = currentState.currentStaff
        val isReady = withInternalState { isCurrentStaffReady }
        if (!isReady || currentStaff.staffId.isBlank() || currentStaff.staffId == "unknown") {
            logger.info { "Ignoring overview retry because current staff is not ready: staffId=${currentStaff.staffId}" }
            return
        }
        logger.info { "Retrying overview observation: staffId=${currentStaff.staffId}" }
        updateState { state ->
            state.copy(
                isLoading = true,
                errorMessage = null,
                reportsTab = state.reportsTab.copy(
                    reportsErrorMessage = null,
                ),
            )
        }
        observeOverview(currentStaff.staffId)
        loadRelatedReports(currentStaff.staffId)
    }

    fun onDismissError() {
        updateState { it.copy(errorMessage = null) }
    }

    fun onHomeInstructionSelected() {
        val selectedInstructionId = currentState.instructionsTab.selectedInstruction?.id
            ?: currentState.instructionsTab.featuredInstruction?.id
            ?: currentState.instructionsTab.instructions.firstOrNull()?.id
            ?: return
        onInstructionSelected(selectedInstructionId)
        updateState { it.copy(selectedTab = AppTab.INSTRUCTIONS) }
    }

    fun onPlacementChangeConfirmed() {
        advancePlacementPhase(PlacementPhase.EN_ROUTE)
    }

    fun onPlacementArrivalConfirmed() {
        advancePlacementPhase(PlacementPhase.ACTIVE)
    }

    fun onPlacementReportSelected() {
        updateState { state ->
            state.copy(
                selectedTab = AppTab.REPORTS,
                reportsTab = state.reportsTab.copy(
                    step = ReportFlowStep.TYPE_SELECTION,
                    selectedReport = null,
                ),
            )
        }
    }

    fun onInstructionSelected(instructionId: String) {
        val detail = withInternalState { instructionDetailsById[instructionId] } ?: return
        updateState {
            it.copy(
                instructionsTab = it.instructionsTab.withSelection(
                    selectedInstruction = detail,
                    isShowingThread = false,
                )
            )
        }
    }

    fun onInstructionThreadOpened() {
        val threadId = currentState.instructionsTab.selectedInstruction?.threadId ?: return
        val detail = withInternalState { contactDetailsById[threadId] } ?: return
        updateState { state ->
            state.copy(
                selectedTab = AppTab.CONTACTS,
                instructionsTab = state.instructionsTab.copy(isShowingThread = false),
                contactsTab = state.contactsTab.copy(
                    selectedThread = detail,
                    isChoosingTargetType = false,
                    selectedTargetType = null,
                )
            )
        }
    }

    fun onInstructionDetailClosed() {
        updateState {
            it.copy(
                instructionsTab = it.instructionsTab.withSelection(
                    selectedInstruction = null,
                    isShowingThread = false,
                )
            )
        }
    }

    fun onInstructionThreadClosed() {
        updateState {
            it.copy(
                instructionsTab = it.instructionsTab.copy(isShowingThread = false)
            )
        }
    }

    fun onReportTypeSelected(typeId: String) {
        val reportType = currentState.reportsTab.reportTypes.firstOrNull { it.id == typeId } ?: return
        updateState {
            it.copy(
                reportsTab = it.reportsTab.copy(
                    step = ReportFlowStep.DRAFT_INPUT,
                    draft = it.reportsTab.draft.copy(
                        selectedTypeId = reportType.id,
                        templateText = reportType.detailText,
                    )
                )
            )
        }
    }

    fun onReportCommentChanged(comment: String) {
        updateState {
            it.copy(
                reportsTab = it.reportsTab.copy(
                    draft = it.reportsTab.draft.copy(comment = comment)
                )
            )
        }
    }

    fun onReportUrgencySelected(label: String) {
        updateState {
            it.copy(
                reportsTab = it.reportsTab.copy(
                    draft = it.reportsTab.draft.copy(urgencyLabel = label)
                )
            )
        }
    }

    fun onReportImageToggleChanged(isEnabled: Boolean) {
        updateState {
            it.copy(
                reportsTab = it.reportsTab.copy(
                    draft = it.reportsTab.draft.copy(includesImage = isEnabled)
                )
            )
        }
    }

    fun onReportLocationToggleChanged(isEnabled: Boolean) {
        updateState {
            it.copy(
                reportsTab = it.reportsTab.copy(
                    draft = it.reportsTab.draft.copy(includesLocation = isEnabled)
                )
            )
        }
    }

    fun onReportSubmitted() {
        val reportsTab = currentState.reportsTab
        if (reportsTab.isSubmittingReport) {
            return
        }
        val selectedType = reportsTab.reportTypes.firstOrNull { it.id == reportsTab.draft.selectedTypeId } ?: return
        val submittedSummary = buildString {
            append(reportsTab.draft.comment.trim().ifBlank { selectedType.detailText })
            if (reportsTab.draft.urgencyLabel.isNotBlank()) {
                if (isNotEmpty()) {
                    append(" ")
                }
                append("[")
                append(reportsTab.draft.urgencyLabel.trim())
                append("]")
            }
        }
        val currentStaff = currentState.currentStaff
        updateState { state ->
            state.copy(
                reportsTab = state.reportsTab.copy(
                    isSubmittingReport = true,
                    reportSubmitErrorMessage = null,
                ),
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            try {
                val submittedReport = reportRepository.submitReport(
                    currentStaffId = currentStaff.staffId,
                    title = selectedType.title,
                    summary = submittedSummary,
                    priorityLabel = reportsTab.draft.urgencyLabel,
                )
                val threadId = submittedReport.threadId.ifBlank { STAFF_CONVERSATION_THREAD_ID }
                val reportUiModel = RelatedReportUiModel(
                    reportId = submittedReport.reportId,
                    threadId = threadId,
                    title = selectedType.title,
                    summary = submittedSummary,
                    priorityLabel = reportsTab.draft.urgencyLabel,
                    authorStaffId = currentStaff.staffId,
                    authorName = currentStaff.displayName,
                    targetLabel = "全スタッフ",
                    timeLabel = submittedReport.createdAtLabel,
                    isAuthoredByCurrentStaff = true,
                )
                val submittedThread = buildRelatedReportContactThread(reportUiModel).copy(
                    id = threadId,
                    title = STAFF_CONVERSATION_TITLE,
                    target = ContactTargetUiModel(
                        id = threadId,
                        type = ContactTargetType.HEADQUARTERS,
                        displayName = "全スタッフ",
                        subtitle = "本部"
                    ),
                    canReply = true,
                )
                val (createdReports, createdThreads) = withInternalState {
                    localCreatedReports = mergeRelatedReports(localCreatedReports, listOf(reportUiModel))
                    localCreatedContactThreads = localCreatedContactThreads + (threadId to submittedThread)
                    localCreatedReports to localCreatedContactThreads
                }

                updateState { state ->
                    state.copy(
                        reportsTab = state.reportsTab.copy(
                            relatedReports = mergeRelatedReports(state.reportsTab.relatedReports, createdReports),
                            step = ReportFlowStep.TYPE_SELECTION,
                            draft = ReportDraftUiModel(),
                            selectedReport = null,
                            isSubmittingReport = false,
                            reportSubmitErrorMessage = null,
                        ),
                        selectedTab = AppTab.CONTACTS,
                        contactsTab = state.contactsTab.copy(
                            threads = mergeLocalContactThreads(
                                baseThreads = state.contactsTab.threads,
                                localThreads = createdThreads,
                            ),
                            selectedThread = submittedThread,
                            isChoosingTargetType = false,
                            selectedTargetType = null,
                        ),
                        errorMessage = null,
                    )
                }
                try {
                    dataSource.refreshNow(currentStaff.staffId)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    logger.warn(throwable) {
                        "Submitted report but failed to refresh immediately: currentStaffId=${currentStaff.staffId}"
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.warn(throwable) {
                    "Failed to submit report: currentStaffId=${currentStaff.staffId}, reportType=${selectedType.id}"
                }
                updateState { state ->
                    state.copy(
                        reportsTab = state.reportsTab.copy(
                            isSubmittingReport = false,
                            reportSubmitErrorMessage = throwable.toUserFacingMessage("報告の送信に失敗しました"),
                        )
                    )
                }
            }
        }
    }

    fun onReportSelected(reportId: String) {
        val report = currentState.reportsTab.relatedReports.firstOrNull { it.reportId == reportId } ?: return
        updateState { state ->
            state.copy(
                selectedTab = AppTab.REPORTS,
                reportsTab = state.reportsTab.copy(
                    selectedReport = report.toDetailUiModel(),
                )
            )
        }
    }

    fun onContactReportMessageSelected(reportId: String) {
        val report = currentState.reportsTab.relatedReports.firstOrNull { it.reportId == reportId } ?: return
        updateState { state ->
            state.copy(
                selectedTab = AppTab.REPORTS,
                reportsTab = state.reportsTab.copy(
                    selectedReport = report.toDetailUiModel(),
                )
            )
        }
    }

    fun onReportThreadOpened() {
        val selectedReport = currentState.reportsTab.selectedReport ?: return
        val detail = withInternalState {
            contactDetailsById[selectedReport.threadId]
                ?: localCreatedContactThreads[selectedReport.threadId]
        } ?: buildRelatedReportContactThread(selectedReport)
        updateState { state ->
            val localThreads = withInternalState { localCreatedContactThreads }
            state.copy(
                selectedTab = AppTab.CONTACTS,
                contactsTab = state.contactsTab.copy(
                    threads = mergeLocalContactThreads(
                        baseThreads = state.contactsTab.threads,
                        localThreads = localThreads,
                    ),
                    selectedThread = detail,
                    isChoosingTargetType = false,
                    selectedTargetType = null,
                )
            )
        }
    }

    fun onReportDetailClosed() {
        updateState { state ->
            state.copy(
                reportsTab = state.reportsTab.copy(
                    selectedReport = null,
                )
            )
        }
    }

    fun onReportBack() {
        updateState { state ->
            val reportsTab = state.reportsTab
            val nextStep = when (reportsTab.step) {
                ReportFlowStep.DRAFT_INPUT -> ReportFlowStep.TYPE_SELECTION
                ReportFlowStep.TYPE_SELECTION -> ReportFlowStep.TYPE_SELECTION
            }
            state.copy(
                reportsTab = reportsTab.copy(
                    step = nextStep,
                )
            )
        }
    }

    fun onContactThreadSelected(threadId: String) {
        val detail = withInternalState {
            contactDetailsById[threadId] ?: localCreatedContactThreads[threadId]
        } ?: return
        updateState {
            it.copy(
                selectedTab = AppTab.CONTACTS,
                contactsTab = it.contactsTab.copy(
                    selectedThread = detail,
                    isChoosingTargetType = false,
                    selectedTargetType = null,
                )
            )
        }
    }

    fun onContactBackToList() {
        updateState { state ->
            state.copy(
                selectedTab = AppTab.CONTACTS,
                contactsTab = state.contactsTab.copy(
                    selectedThread = null,
                    isChoosingTargetType = false,
                    selectedTargetType = null,
                )
            )
        }
    }

    fun onContactNewThreadStarted() {
        if (currentState.contactsTab.availableTargets.isNotEmpty()) {
            updateState {
                it.copy(
                    contactsTab = it.contactsTab.copy(
                        selectedThread = null,
                        isChoosingTargetType = true,
                        selectedTargetType = null,
                    )
                )
            }
            return
        }
        val staffThread = withInternalState {
            contactDetailsById[STAFF_CONVERSATION_THREAD_ID]
                ?: localCreatedContactThreads[STAFF_CONVERSATION_THREAD_ID]
                ?: contactDetailsById.values.firstOrNull()
                ?: localCreatedContactThreads.values.firstOrNull()
        } ?: ContactThreadDetailUiModel(
            id = STAFF_CONVERSATION_THREAD_ID,
            title = STAFF_CONVERSATION_TITLE,
            target = ContactTargetUiModel(
                id = STAFF_CONVERSATION_THREAD_ID,
                type = ContactTargetType.HEADQUARTERS,
                displayName = "全スタッフ",
            ),
            canReply = true,
        )
        updateState {
            it.copy(
                selectedTab = AppTab.CONTACTS,
                contactsTab = it.contactsTab.copy(
                    selectedThread = staffThread,
                    isChoosingTargetType = false,
                    selectedTargetType = null,
                )
            )
        }
    }

    fun onContactTargetTypeSelected(type: ContactTargetType) {
        updateState {
            it.copy(
                contactsTab = it.contactsTab.copy(selectedTargetType = type)
            )
        }
    }

    fun onContactTargetSelected(targetId: String) = Unit

    fun onContactDraftChanged(text: String) {
        updateState { state ->
            val selectedThread = state.contactsTab.selectedThread
            if (selectedThread == null || !selectedThread.canReply) {
                return@updateState state
            }
            state.copy(
                contactsTab = state.contactsTab.copy(
                    selectedThread = selectedThread.copy(draftMessage = text)
                )
            )
        }
    }

    fun onContactSendClicked() {
        var threadId: String? = null
        var message: String = ""
        var currentStaffId: String = ""
        updateState { state ->
            val selectedThread = state.contactsTab.selectedThread
            if (selectedThread == null || !selectedThread.canReply) {
                return@updateState state
            }
            val trimmedMessage = selectedThread.draftMessage.trim()
            if (trimmedMessage.isEmpty()) {
                return@updateState state
            }
            threadId = selectedThread.id
            message = trimmedMessage
            currentStaffId = state.currentStaff.staffId
            state.copy(
                contactsTab = state.contactsTab.copy(
                    selectedThread = selectedThread.copy(draftMessage = "")
                ),
                errorMessage = null,
            )
        }
        val targetThreadId = threadId ?: return
        val failedMessage = message
        val senderStaffId = currentStaffId

        viewModelScope.launch {
            try {
                contactChatService.sendSimpleMessage(
                    roomId = targetThreadId,
                    currentStaffId = senderStaffId,
                    text = failedMessage,
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.warn(throwable) {
                    "Failed to send contact message: threadId=$targetThreadId, currentStaffId=$senderStaffId"
                }
                updateState { state ->
                    val currentThread = state.contactsTab.selectedThread
                    val restoredThread = currentThread
                        ?.takeIf { it.id == targetThreadId && it.draftMessage.isBlank() }
                        ?.copy(draftMessage = failedMessage)
                        ?: currentThread
                    state.copy(
                        contactsTab = state.contactsTab.copy(
                            selectedThread = restoredThread
                        ),
                        errorMessage = throwable.toUserFacingMessage("メッセージ送信に失敗しました"),
                    )
                }
            }
        }
    }

    override fun clear() {
        logger.trace { "Clearing AppShellViewModel subscriptions" }
        overviewJob?.cancel()
        staffSessionJob?.cancel()
        reportLoadJob?.cancel()
        super.clear()
    }

    private fun loadRelatedReports(currentStaffId: String) {
        reportLoadJob?.cancel()
        updateState { state ->
            state.copy(
                reportsTab = state.reportsTab.copy(
                    isLoadingRelatedReports = true,
                    reportsErrorMessage = null,
                )
            )
        }
        reportLoadJob = reportRepository.observeRelevantReports(currentStaffId)
            .onEach { reports ->
                updateState { state ->
                    val (remainingLocalReports, remainingLocalContactThreads) = withInternalState {
                        val confirmedReportIds = reports.mapTo(mutableSetOf()) { it.reportId }
                        localCreatedReports = localCreatedReports.filterNot { it.reportId in confirmedReportIds }
                        val confirmedThreadIds = contactDetailsById.keys
                        localCreatedContactThreads = localCreatedContactThreads.filterKeys { it !in confirmedThreadIds }
                        localCreatedReports to localCreatedContactThreads
                    }
                    val remoteReports = reports
                        .sortedWith { a, b ->
                            val timestampOrder = compareIsoTimestamps(b.createdAtLabel, a.createdAtLabel)
                            if (timestampOrder != 0) timestampOrder else b.reportId.compareTo(a.reportId)
                        }
                        .map { report ->
                            report.toUiModel(
                                currentStaffId = currentStaffId,
                                currentThreadTitle = withInternalState { contactDetailsById[report.threadId]?.title },
                                availableStaff = state.availableStaff,
                            )
                        }
                    val mergedReports = mergeRelatedReports(remoteReports, remainingLocalReports)
                    val resolvedContactDetails = mergeResolvedContactDetails(
                        remoteDetails = withInternalState { contactDetailsById },
                        localDetails = remainingLocalContactThreads,
                    )
                        .withResolvedReportMessages(mergedReports)
                    withInternalState { contactDetailsById = resolvedContactDetails }
                    val selectedReport = state.reportsTab.selectedReport
                        ?.let { selected ->
                            mergedReports
                                .firstOrNull { it.reportId == selected.reportId }
                                ?.toDetailUiModel()
                                ?: selected
                        }
                    val previousSelectedThread = state.contactsTab.selectedThread
                    val selectedThread = previousSelectedThread
                        ?.id
                        ?.let(resolvedContactDetails::get)
                        ?.copy(draftMessage = previousSelectedThread.draftMessage)
                        ?: previousSelectedThread
                    state.copy(
                        reportsTab = state.reportsTab.copy(
                            relatedReports = mergedReports,
                            selectedReport = selectedReport,
                            isLoadingRelatedReports = false,
                            reportsErrorMessage = null,
                        ),
                        contactsTab = state.contactsTab.copy(
                            selectedThread = selectedThread,
                        )
                    )
                }
            }
            .retryWhen { throwable, attempt ->
                if (throwable is CancellationException) {
                    throw throwable
                }
                val retryIndex = attempt.toInt()
                val canRetry = retryIndex < REPORT_RELOAD_MAX_RETRIES
                logger.warn(throwable) {
                    "Failed to load related reports: currentStaffId=$currentStaffId, attempt=${retryIndex + 1}, willRetry=$canRetry"
                }
                updateState { state ->
                    state.copy(
                        reportsTab = state.reportsTab.copy(
                            isLoadingRelatedReports = false,
                            reportsErrorMessage = throwable.toUserFacingMessage("関連報告の取得に失敗しました"),
                        )
                    )
                }
                if (canRetry) {
                    delay(REPORT_RELOAD_RETRY_BASE_DELAY_MILLIS * (1L shl retryIndex))
                    true
                } else {
                    false
                }
            }
            .catch { throwable ->
                logger.warn(throwable) {
                    "Stopped loading related reports after retries: currentStaffId=$currentStaffId"
                }
            }
            .launchIn(viewModelScope)
    }

    private fun observeOverview(currentStaffId: String) {
        overviewJob?.cancel()
        dataSource.start()
        logger.info { "observeOverview subscribed: currentStaffId=$currentStaffId" }
        val sourceFlow = combineStreamSource(
            points = dataSource.observePoints(),
            staff = dataSource.observeStaff(),
            assignments = dataSource.observeAssignments(),
            instructions = dataSource.observeRelevantInstructions(currentStaffId),
            threads = dataSource.observeThreads(),
            messages = dataSource.observeMessages(currentStaffId),
        )
        val frameFlow: Flow<OverviewFrame> = if (overviewRepository is OperationsOverviewRepositoryImpl) {
            combine(sourceFlow, eventRepository.observeCurrentEvent()) { source, currentEvent ->
                OverviewFrame(
                    projection = buildOverviewProjection(
                        currentStaffId = currentStaffId,
                        source = source,
                        currentEvent = currentEvent,
                    ),
                    source = source,
                )
            }
        } else {
            combine(sourceFlow, overviewRepository.observeOverview(currentStaffId)) { source, projection ->
                OverviewFrame(
                    projection = projection,
                    source = source,
                )
            }
        }
        overviewJob = frameFlow
            .onEach { (projection, source) ->
                val points = source.points
                val staff = source.staff
                val assignments = source.assignments
                val instructions = source.instructions
                val threads = source.threads
                val messages = source.messages
                logger.debug {
                    "Received overview snapshot: currentStaffId=$currentStaffId, points=${points.size}, staff=${staff.size}, assignments=${assignments.size}, instructions=${instructions.size}, threads=${threads.size}, messages=${messages.size}"
                }
                val snapshot = buildSnapshot(
                    currentStaffId = currentStaffId,
                    currentStaff = currentState.currentStaff,
                    projection = projection,
                    points = points,
                    staff = staff,
                    assignments = assignments,
                    instructions = instructions,
                    threads = threads,
                    messages = messages,
                )
                withInternalState {
                    instructionDetailsById = snapshot.instructionDetailsById
                    localCreatedContactThreads = localCreatedContactThreads.filterKeys { threadId ->
                        threadId !in snapshot.contactDetailsById
                    }
                }

                updateState { state ->
                    val remainingLocalContactThreads = withInternalState { localCreatedContactThreads }
                    val selectedInstruction = state.instructionsTab.selectedInstruction
                        ?.id
                        ?.let(snapshot.instructionDetailsById::get)
                    val resolvedReports = state.reportsTab.relatedReports.map { report ->
                        report.withResolvedMetadata(
                            currentStaffId = currentStaffId,
                            currentThreadTitle = snapshot.contactDetailsById[report.threadId]?.title,
                            availableStaff = staff,
                        )
                    }
                    val resolvedContactDetailsById = mergeResolvedContactDetails(
                        remoteDetails = snapshot.contactDetailsById,
                        localDetails = remainingLocalContactThreads,
                    )
                        .withResolvedReportMessages(resolvedReports)
                    withInternalState { contactDetailsById = resolvedContactDetailsById }
                    val previousSelectedThread = state.contactsTab.selectedThread
                    val selectedThread = previousSelectedThread
                        ?.id
                        ?.let(resolvedContactDetailsById::get)
                        ?.copy(draftMessage = previousSelectedThread.draftMessage)
                    val selectedTargetType = state.contactsTab.selectedTargetType?.takeIf { type ->
                        snapshot.contactsTab.availableTargets.any { it.type == type }
                    }
                    val selectedReport = state.reportsTab.selectedReport
                        ?.let { selected ->
                            resolvedReports
                                .firstOrNull { it.reportId == selected.reportId }
                                ?.toDetailUiModel()
                                ?: selected
                        }
                    state.copy(
                        homeOverview = snapshot.homeOverview,
                        currentPlacementName = snapshot.currentPlacementName,
                        instructionsTab = snapshot.instructionsTab.withSelection(
                            selectedInstruction = selectedInstruction,
                            isShowingThread = state.instructionsTab.isShowingThread && selectedInstruction != null,
                        ),
                        reportsTab = state.reportsTab.copy(
                            reportTypes = snapshot.reportTypes,
                            relatedReports = resolvedReports,
                            selectedReport = selectedReport,
                        ),
                        contactsTab = snapshot.contactsTab.copy(
                            threads = mergeLocalContactThreads(
                                baseThreads = snapshot.contactsTab.threads,
                                localThreads = remainingLocalContactThreads,
                            ),
                            selectedThread = selectedThread,
                            selectedTargetType = selectedTargetType,
                            isChoosingTargetType = state.contactsTab.isChoosingTargetType && snapshot.contactsTab.availableTargets.isNotEmpty(),
                        ),
                        isLoading = false,
                        errorMessage = null,
                    )
                }
            }
            .catch { throwable ->
                logger.warn(throwable) { "Failed to observe overview: currentStaffId=$currentStaffId" }
                updateState {
                    it.copy(
                        isLoading = false,
                        errorMessage = throwable.toUserFacingMessage("ホーム情報の購読に失敗しました"),
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    private fun buildSnapshot(
        currentStaffId: String,
        currentStaff: CurrentStaffUiModel,
        projection: dev.usbharu.tolo_staff.streaming.AppShellOperationsProjection,
        points: List<OperationPoint>,
        staff: List<OperationStaff>,
        assignments: List<OperationAssignment>,
        instructions: List<OperationInstruction>,
        threads: List<OperationThread>,
        messages: List<OperationMessage>,
    ): AppShellSnapshot {
        val relevantInstructions = instructions.relevantTo(
            currentStaffId = currentStaffId,
            assignments = assignments,
        )
        val staffById = staff.associateBy { it.staffId }
        val messagesByThreadUi = messages
            .groupBy { it.threadId }
            .mapValues { (_, threadMessages) ->
                threadMessages
                    .sortedOperationMessages()
                    .map { message -> message.toThreadMessageUiModel(currentStaffId, staffById) }
            }
        val instructionModels = buildInstructionModels(
            points = points,
            staffById = staffById,
            instructions = relevantInstructions,
            messagesByThreadUi = messagesByThreadUi,
        )
        val contactModels = buildContactModels(
            currentStaffId = currentStaffId,
            staffById = staffById,
            threads = threads,
            messages = messages,
            messagesByThreadUi = messagesByThreadUi,
        )
        val resolvedPlacementName = projection.currentPlacementName
            .ifBlank { projection.homeOverview.placementStatus.placementName }
            .ifBlank { projection.homeOverview.placementName }
        val homeOverview = projection.homeOverview.copy(
            placementName = projection.homeOverview.placementName.ifBlank { resolvedPlacementName },
            placementStatus = resolvePlacementStatus(
                projection = projection,
                placementName = resolvedPlacementName,
            ),
            currentInstructionUnreadCount = 0,
            relatedContacts = contactModels.contactsTab.threads,
        )
        val fallbackSummary = instructionModels.instructionsTab.instructions
            .takeIf { it.isEmpty() }
            ?.let { homeOverview.toFallbackInstructionSummary() }
        val fallbackDetail = fallbackSummary?.let { homeOverview.toFallbackInstructionDetail(it) }
        val instructionSummaries = instructionModels.instructionsTab.instructions.ifEmpty {
            fallbackSummary?.let(::listOf).orEmpty()
        }
        val instructionDetailsById = if (fallbackDetail == null) {
            instructionModels.detailsById
        } else {
            instructionModels.detailsById + (fallbackDetail.id to fallbackDetail)
        }
        return AppShellSnapshot(
            homeOverview = homeOverview,
            currentPlacementName = resolvedPlacementName,
            instructionsTab = instructionModels.instructionsTab.withInstructions(
                instructions = instructionSummaries,
                featuredInstructionId = homeOverview.currentInstructionId,
            ),
            contactsTab = contactModels.contactsTab,
            reportTypes = defaultReportTypes(),
            instructionDetailsById = instructionDetailsById,
            contactDetailsById = contactModels.detailsById,
        )
    }

    private fun advancePlacementPhase(targetPhase: PlacementPhase) {
        val placementStatus = currentState.homeOverview.placementStatus
        val assignId = placementStatus.assignId ?: return
        if (placementStatus.phase.priority >= targetPhase.priority) {
            return
        }
        val previousPhase = placementStatus.phase
        val currentStaffId = currentState.currentStaff.staffId
        withInternalState {
            placementPhaseOverridesByAssignId = placementPhaseOverridesByAssignId + (assignId to targetPhase)
        }
        updateState { state ->
            state.copy(
                homeOverview = state.homeOverview.copy(
                    placementStatus = placementStatusFor(
                        assignId = assignId,
                        placementName = placementStatus.placementName,
                        phase = targetPhase,
                    )
                ),
                errorMessage = null,
            )
        }

        val targetStatus = targetPhase.toOperationAssignmentStatus()
        viewModelScope.launch {
            try {
                assignmentStatusService.updateStatus(assignId, targetStatus)
                try {
                    dataSource.refreshNow(currentStaffId)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    logger.warn(throwable) {
                        "Updated assignment status but failed to refresh immediately: assignId=$assignId, currentStaffId=$currentStaffId"
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.warn(throwable) {
                    "Failed to update assignment status: assignId=$assignId, targetStatus=$targetStatus"
                }
                withInternalState {
                    placementPhaseOverridesByAssignId = placementPhaseOverridesByAssignId - assignId
                }
                updateState { state ->
                    state.copy(
                        homeOverview = state.homeOverview.copy(
                            placementStatus = placementStatusFor(
                                assignId = assignId,
                                placementName = placementStatus.placementName,
                                phase = previousPhase,
                            )
                        ),
                        errorMessage = throwable.toUserFacingMessage("配置ステータスの更新に失敗しました"),
                    )
                }
            }
        }
    }

    private fun resolvePlacementStatus(
        projection: dev.usbharu.tolo_staff.streaming.AppShellOperationsProjection,
        placementName: String,
    ): PlacementStatusUiModel = withInternalState {
        val assignId = projection.currentAssignmentId
        val normalizedPlacementName = placementName
            .ifBlank { projection.homeOverview.placementStatus.placementName }
            .ifBlank { projection.currentPlacementName }
        if (assignId != lastObservedPlacementAssignId) {
            placementPhaseOverridesByAssignId = placementPhaseOverridesByAssignId
                .filterKeys { it == assignId }
            lastObservedPlacementAssignId = assignId
        }
        val serverPhase = projection.currentAssignmentStatus?.toPlacementPhase() ?: PlacementPhase.ACTIVE
        if (assignId == null) {
            placementPhaseOverridesByAssignId = emptyMap()
            return@withInternalState placementStatusFor(
                assignId = null,
                placementName = normalizedPlacementName,
                phase = serverPhase,
            )
        }
        val overridePhase = placementPhaseOverridesByAssignId[assignId]
        val effectivePhase = when {
            overridePhase == null -> serverPhase
            overridePhase.priority <= serverPhase.priority -> {
                placementPhaseOverridesByAssignId = placementPhaseOverridesByAssignId - assignId
                serverPhase
            }

            else -> overridePhase
        }
        placementStatusFor(
            assignId = assignId,
            placementName = normalizedPlacementName,
            phase = effectivePhase,
        )
    }

    private fun buildInstructionModels(
        points: List<OperationPoint>,
        staffById: Map<String, OperationStaff>,
        instructions: List<OperationInstruction>,
        messagesByThreadUi: Map<String, List<ThreadMessageUiModel>>,
    ): BuiltInstructionModels {
        val pointsById = points.associateBy { it.pointId }

        val details = instructions
            .sortedBy { it.instructionId }
            .map { instruction ->
                val target = instruction.toTarget(pointsById, staffById)
                val instructionThreadId = instruction.threadId
                val threadMessages = instructionThreadId
                    ?.let(messagesByThreadUi::get)
                    .orEmpty()
                InstructionDetailUiModel(
                    id = instruction.instructionId,
                    threadId = instructionThreadId,
                    title = instruction.title,
                    body = instruction.description,
                    target = target,
                    priorityLabel = "",
                    statusLabel = instruction.status.toStatusLabel(),
                    locationLabel = instruction.pointIds
                        .mapNotNull { pointId -> pointsById[pointId]?.description?.ifBlank { null } }
                        .distinct()
                        .joinToString(" / ")
                        .ifBlank { null },
                    attachmentSummary = null,
                    thread = threadMessages,
                )
            }

        val detailsById = details.associateBy { it.id }
        val summaries = details.map { detail ->
            InstructionSummaryUiModel(
                id = detail.id,
                title = detail.title,
                targetName = detail.target.displayName,
                priorityLabel = detail.priorityLabel,
                statusLabel = detail.statusLabel,
                preview = detail.body.ifBlank { detail.title },
                locationLabel = detail.locationLabel,
                attachmentSummary = detail.attachmentSummary,
                unreadCount = 0,
            )
        }
        return BuiltInstructionModels(
            instructionsTab = InstructionsTabUiState(
                instructions = summaries,
                featuredInstruction = null,
                otherInstructions = emptyList(),
                selectedInstruction = null,
                isShowingThread = false,
            ),
            detailsById = detailsById,
        )
    }

    private fun buildContactModels(
        currentStaffId: String,
        staffById: Map<String, OperationStaff>,
        threads: List<OperationThread>,
        messages: List<OperationMessage>,
        messagesByThreadUi: Map<String, List<ThreadMessageUiModel>>,
    ): BuiltContactModels {
        val staffThreadFallback = if (
            threads.none { it.threadId == STAFF_CONVERSATION_THREAD_ID } &&
            messages.any { it.threadId == STAFF_CONVERSATION_THREAD_ID }
        ) {
            listOf(
                OperationThread(
                    updatedAt = messages
                        .filter { it.threadId == STAFF_CONVERSATION_THREAD_ID }
                        .maxWithOrNull { a, b -> compareIsoTimestamps(a.updatedAt, b.updatedAt) }
                        ?.updatedAt
                        .orEmpty(),
                    reason = "operations.stream",
                    entityId = STAFF_CONVERSATION_THREAD_ID,
                    threadId = STAFF_CONVERSATION_THREAD_ID,
                    members = listOf(currentStaffId),
                    displayTitle = STAFF_CONVERSATION_TITLE,
                )
            )
        } else {
            emptyList()
        }
        val visibleThreads = (threads + staffThreadFallback)
            .filter { it.threadId == STAFF_CONVERSATION_THREAD_ID || currentStaffId in it.members }
            .distinctBy { it.threadId }
            .sortedByLatestMessage(messages)

        val details = visibleThreads.map { thread ->
            val title = thread.deriveTitle(currentStaffId, staffById)
            val target = ContactTargetUiModel(
                id = thread.threadId,
                type = if (thread.members.count { it != currentStaffId } <= 1) ContactTargetType.USER else ContactTargetType.ROLE,
                displayName = title,
                subtitle = null,
            )
            ContactThreadDetailUiModel(
                id = thread.threadId,
                title = title,
                target = target,
                messages = messagesByThreadUi[thread.threadId].orEmpty(),
                canReply = true,
                isFormerAssignment = false,
            )
        }
        val detailsById = details.associateBy { it.id }
        val summaries = details.map { detail ->
            ContactThreadSummaryUiModel(
                id = detail.id,
                title = detail.title,
                target = detail.target,
                lastMessagePreview = detail.messages.lastOrNull()?.body.orEmpty(),
                unreadCount = 0,
                isFormerAssignment = false,
            )
        }
        return BuiltContactModels(
            contactsTab = ContactsTabUiState(
                threads = summaries,
                selectedThread = null,
                availableTargets = emptyList(),
                selectedTargetType = null,
                isChoosingTargetType = false,
                formerAssignments = emptyList(),
            ),
            detailsById = detailsById,
        )
    }

    private companion object {
        fun initialState(
            currentStaff: CurrentStaffMember,
            availableStaff: List<CurrentStaffMember>,
        ): AppShellUiState =
            AppShellUiState(
                currentStaff = currentStaff.toUiModel(),
                availableStaff = availableStaff.map { it.toUiModel() },
                reportsTab = ReportsTabUiState(),
                contactsTab = ContactsTabUiState(),
                instructionsTab = InstructionsTabUiState(),
                isLoading = true,
            )

        fun CurrentStaffMember.toUiModel(): CurrentStaffUiModel =
            CurrentStaffUiModel(
                staffId = staffId,
                displayName = displayName,
                roleLabel = roleLabel,
            )

        fun OperationInstructionStatus.toStatusLabel(): String =
            when (this) {
                OperationInstructionStatus.ACTIVE -> "対応中"
            }

        fun defaultReportTypes(): List<ReportTypeUiModel> = listOf(
            ReportTypeUiModel(
                id = "crowding",
                title = "混雑報告",
                detailText = "ゲートや通路の混雑・列の状況を報告してください",
            ),
            ReportTypeUiModel(
                id = "safety",
                title = "安全報告",
                detailText = "転倒・接触・危険箇所などの安全上の問題を報告してください",
            ),
            ReportTypeUiModel(
                id = "facility",
                title = "設備報告",
                detailText = "設備の不具合・破損・使用できない場所を報告してください",
            ),
            ReportTypeUiModel(
                id = "other",
                title = "その他",
                detailText = "その他の気づいた点を報告してください",
            ),
        )

        fun OperationInstruction.toTarget(
            pointsById: Map<String, OperationPoint>,
            staffById: Map<String, OperationStaff>,
        ): ContactTargetUiModel {
            val resolvedSenderName = senderName
                .takeUnless { it.equals("null", ignoreCase = true) }
                ?.trim()
                .orEmpty()
            if (resolvedSenderName.isNotBlank()) {
                return ContactTargetUiModel(
                    id = senderId.ifBlank { STAFF_CONVERSATION_THREAD_ID },
                    type = ContactTargetType.USER,
                    displayName = resolvedSenderName,
                    subtitle = "全スタッフ",
                )
            }

            val pointNames = pointIds.mapNotNull { pointId -> pointsById[pointId]?.name }.distinct()
            if (pointNames.isNotEmpty()) {
                return ContactTargetUiModel(
                    id = pointIds.first(),
                    type = ContactTargetType.PLACE,
                    displayName = pointNames.joinToString(" / "),
                    subtitle = pointIds
                        .mapNotNull { pointId -> pointsById[pointId]?.description?.ifBlank { null } }
                        .distinct()
                        .joinToString(" / ")
                        .ifBlank { null },
                )
            }

            val staffNames = staffIds.map { staffId -> staffById[staffId]?.name ?: staffId }.distinct()
            return ContactTargetUiModel(
                id = senderId.ifBlank { staffIds.firstOrNull() ?: STAFF_CONVERSATION_THREAD_ID },
                type = ContactTargetType.USER,
                displayName = staffNames.joinToString(", ").ifBlank { "全スタッフ" },
                subtitle = "全スタッフ",
            )
        }
    }
}

private data class AppShellStreamSource(
    val points: List<OperationPoint>,
    val staff: List<OperationStaff>,
    val assignments: List<OperationAssignment>,
    val instructions: List<OperationInstruction>,
    val threads: List<OperationThread>,
    val messages: List<OperationMessage>,
)

private data class PartialStreamSource(
    val points: List<OperationPoint>,
    val staff: List<OperationStaff>,
    val assignments: List<OperationAssignment>,
    val instructions: List<OperationInstruction>,
    val threads: List<OperationThread>,
)

private data class OverviewFrame(
    val projection: AppShellOperationsProjection,
    val source: AppShellStreamSource,
)

private fun combineStreamSource(
    points: Flow<List<OperationPoint>>,
    staff: Flow<List<OperationStaff>>,
    assignments: Flow<List<OperationAssignment>>,
    instructions: Flow<List<OperationInstruction>>,
    threads: Flow<List<OperationThread>>,
    messages: Flow<List<OperationMessage>>,
): Flow<AppShellStreamSource> {
    val partialFlow = combine(
        points,
        staff,
        assignments,
        instructions,
        threads,
    ) { currentPoints, currentStaff, currentAssignments, currentInstructions, currentThreads ->
        PartialStreamSource(
            points = currentPoints,
            staff = currentStaff,
            assignments = currentAssignments,
            instructions = currentInstructions,
            threads = currentThreads,
        )
    }
    return combine(partialFlow, messages) { partial, currentMessages ->
        AppShellStreamSource(
            points = partial.points,
            staff = partial.staff,
            assignments = partial.assignments,
            instructions = partial.instructions,
            threads = partial.threads,
            messages = currentMessages,
        )
    }
}

private fun resolveEventRepository(): EventRepository =
    KoinPlatform.getKoinOrNull()?.getOrNull<EventRepository>() ?: NoOpEventRepository()

private fun buildOverviewProjection(
    currentStaffId: String,
    source: AppShellStreamSource,
    currentEvent: OperationEvent,
): AppShellOperationsProjection {
    val pointsById = source.points.associateBy { it.pointId }
    val relevantInstructions = source.instructions.relevantTo(
        currentStaffId = currentStaffId,
        assignments = source.assignments,
    )
    val currentAssignment = source.assignments
        .filter { it.staffId == currentStaffId }
        .sortedBy { it.status.assignmentStatusPriority }
        .firstOrNull()
    val currentPoint = currentAssignment?.pointId?.let(pointsById::get)
    val activeInstruction = relevantInstructions
        .filter { it.status == OperationInstructionStatus.ACTIVE }
        .maxWithOrNull { a, b ->
            val timestampOrder = compareIsoTimestamps(a.updatedAt, b.updatedAt)
            if (timestampOrder != 0) timestampOrder else a.instructionId.compareTo(b.instructionId)
        }

    val placementName = currentPoint?.name?.takeIf { it.isNotBlank() }
        ?: currentAssignment?.pointId.orEmpty()
    val placementDetail = currentPoint?.description.orEmpty()
    val instructionText = activeInstruction?.let { instruction ->
        if (instruction.description.isBlank()) {
            instruction.title
        } else {
            "${instruction.title}: ${instruction.description}"
        }
    }.orEmpty()
    val instructionTargetName = activeInstruction
        ?.pointIds
        ?.mapNotNull { pointId -> pointsById[pointId]?.name }
        ?.distinct()
        ?.joinToString(" / ")
        ?.ifBlank { null }
        ?: activeInstruction
            ?.senderName
            ?.takeUnless { it.equals("null", ignoreCase = true) }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    val instructionLocationLabel = activeInstruction
        ?.pointIds
        ?.mapNotNull { pointId -> pointsById[pointId]?.description?.ifBlank { null } }
        ?.distinct()
        ?.joinToString(" / ")
        ?.ifBlank { null }

    return AppShellOperationsProjection(
        homeOverview = AppShellHomeOverview(
            eventName = currentEvent.name,
            eventTime = formatEventTimeLabel(currentEvent.startTimeIso, currentEvent.endTimeIso),
            placementName = placementName,
            placementDetail = placementDetail,
            currentInstruction = instructionText,
            currentInstructionTitle = activeInstruction?.title,
            currentInstructionTargetName = instructionTargetName,
            currentInstructionStatusLabel = activeInstruction?.status?.let { "対応中" },
            currentInstructionLocationLabel = instructionLocationLabel,
            mapState = AppShellMapState(
                venueName = currentEvent.venueName,
                latitude = currentEvent.latitude,
                longitude = currentEvent.longitude,
                latitudeDelta = currentEvent.latitudeDelta,
                longitudeDelta = currentEvent.longitudeDelta,
            ),
            currentInstructionId = activeInstruction?.instructionId,
        ),
        currentPlacementName = placementName,
        currentAssignmentId = currentAssignment?.assignId,
        currentAssignmentStatus = currentAssignment?.status,
    )
}

private val OperationAssignmentStatus.assignmentStatusPriority: Int
    get() = when (this) {
        OperationAssignmentStatus.ACTIVE -> 0
        OperationAssignmentStatus.EN_ROUTE -> 1
        OperationAssignmentStatus.PENDING -> 2
    }

private val PlacementPhase.priority: Int
    get() = when (this) {
        PlacementPhase.PENDING_CHANGE -> 0
        PlacementPhase.EN_ROUTE -> 1
        PlacementPhase.ACTIVE -> 2
    }

private fun mergeLocalContactThreads(
    baseThreads: List<ContactThreadSummaryUiModel>,
    localThreads: Map<String, ContactThreadDetailUiModel>,
): List<ContactThreadSummaryUiModel> {
    val baseOrder = baseThreads.mapIndexed { index, summary -> summary.id to index }.toMap()
    val merged = baseThreads.associateBy { it.id }.toMutableMap()
    localThreads.values.forEach { detail ->
        if (detail.id !in merged) {
            merged[detail.id] = ContactThreadSummaryUiModel(
                id = detail.id,
                title = detail.title,
                target = detail.target,
                lastMessagePreview = detail.messages.lastOrNull()?.body.orEmpty(),
                unreadCount = 0,
                isFormerAssignment = detail.isFormerAssignment,
            )
        }
    }
    return merged.values.sortedWith(
        compareBy<ContactThreadSummaryUiModel> { summary ->
            baseOrder[summary.id] ?: Int.MAX_VALUE
        }.thenBy { it.id }
    )
}

private fun mergeResolvedContactDetails(
    remoteDetails: Map<String, ContactThreadDetailUiModel>,
    localDetails: Map<String, ContactThreadDetailUiModel>,
): Map<String, ContactThreadDetailUiModel> = buildMap {
    putAll(localDetails)
    putAll(remoteDetails)
}

private const val REPORT_RELOAD_MAX_RETRIES = 3
private const val REPORT_RELOAD_RETRY_BASE_DELAY_MILLIS = 1_000L

private fun buildRelatedReportContactThread(report: RelatedReportUiModel): ContactThreadDetailUiModel {
    val target = ContactTargetUiModel(
        id = report.threadId,
        type = ContactTargetType.HEADQUARTERS,
        displayName = report.targetLabel,
    )
    return ContactThreadDetailUiModel(
        id = report.threadId,
        title = report.title,
        target = target,
        messages = listOf(
            ThreadMessageUiModel(
                id = "${report.reportId}-summary",
                senderName = report.authorName,
                body = report.summary,
                timeLabel = report.timeLabel,
                isCurrentUser = report.isAuthoredByCurrentStaff,
                reportId = report.reportId,
                reportTitle = report.title,
                reportSummary = report.summary,
                reportPriorityLabel = report.priorityLabel,
                reportAuthorName = report.authorName,
                reportTargetLabel = report.targetLabel,
                reportTimeLabel = report.timeLabel,
                reportIsAuthoredByCurrentStaff = report.isAuthoredByCurrentStaff,
            )
        ),
    )
}

private fun buildRelatedReportContactThread(report: ReportDetailUiModel): ContactThreadDetailUiModel {
    val target = ContactTargetUiModel(
        id = report.threadId,
        type = ContactTargetType.HEADQUARTERS,
        displayName = report.targetLabel,
    )
    return ContactThreadDetailUiModel(
        id = report.threadId,
        title = report.title,
        target = target,
        messages = listOf(
            ThreadMessageUiModel(
                id = "${report.reportId}-summary",
                senderName = report.authorName,
                body = report.summary,
                timeLabel = report.timeLabel,
                isCurrentUser = report.isAuthoredByCurrentStaff,
                reportId = report.reportId,
                reportTitle = report.title,
                reportSummary = report.summary,
                reportPriorityLabel = report.priorityLabel,
                reportAuthorName = report.authorName,
                reportTargetLabel = report.targetLabel,
                reportTimeLabel = report.timeLabel,
                reportIsAuthoredByCurrentStaff = report.isAuthoredByCurrentStaff,
            )
        ),
    )
}

private fun AppShellHomeOverview.toFallbackInstructionSummary(): InstructionSummaryUiModel? {
    if (currentInstruction.isBlank()) {
        return null
    }
    return InstructionSummaryUiModel(
        id = currentInstructionId ?: "home-overview-instruction",
        title = currentInstructionTitle ?: "あなたへの指示",
        targetName = currentInstructionTargetName ?: "",
        priorityLabel = currentInstructionPriorityLabel ?: "",
        statusLabel = currentInstructionStatusLabel ?: "",
        preview = currentInstruction,
        locationLabel = currentInstructionLocationLabel,
        attachmentSummary = currentInstructionAttachmentSummary,
        unreadCount = currentInstructionUnreadCount,
    )
}

private fun AppShellHomeOverview.toFallbackInstructionDetail(
    summary: InstructionSummaryUiModel,
): InstructionDetailUiModel = InstructionDetailUiModel(
    id = summary.id,
    threadId = null,
    title = summary.title,
    body = summary.preview,
    target = ContactTargetUiModel(
        id = summary.id,
        type = ContactTargetType.HEADQUARTERS,
        displayName = summary.targetName.ifBlank { "全スタッフ" },
    ),
    priorityLabel = summary.priorityLabel,
    statusLabel = summary.statusLabel,
    locationLabel = summary.locationLabel,
    attachmentSummary = summary.attachmentSummary,
    thread = emptyList(),
)

private data class AppShellSnapshot(
    val homeOverview: AppShellHomeOverview,
    val currentPlacementName: String,
    val instructionsTab: InstructionsTabUiState,
    val contactsTab: ContactsTabUiState,
    val reportTypes: List<ReportTypeUiModel>,
    val instructionDetailsById: Map<String, InstructionDetailUiModel>,
    val contactDetailsById: Map<String, ContactThreadDetailUiModel>,
)

private data class BuiltInstructionModels(
    val instructionsTab: InstructionsTabUiState,
    val detailsById: Map<String, InstructionDetailUiModel>,
)

private data class BuiltContactModels(
    val contactsTab: ContactsTabUiState,
    val detailsById: Map<String, ContactThreadDetailUiModel>,
)

private fun RelevantReport.toUiModel(
    currentStaffId: String,
    currentThreadTitle: String?,
    availableStaff: List<CurrentStaffUiModel>,
): RelatedReportUiModel = RelatedReportUiModel(
    reportId = reportId,
    threadId = threadId,
    title = title,
    summary = summary,
    priorityLabel = priorityLabel,
    authorStaffId = authorStaffId,
    authorName = availableStaff.firstOrNull { it.staffId == authorStaffId }?.displayName ?: authorStaffId,
    targetLabel = currentThreadTitle ?: "全スタッフ",
    timeLabel = createdAtLabel,
    isAuthoredByCurrentStaff = authorStaffId == currentStaffId,
)

private fun RelatedReportUiModel.withResolvedMetadata(
    currentStaffId: String,
    currentThreadTitle: String?,
    availableStaff: List<OperationStaff>,
): RelatedReportUiModel = copy(
    authorName = availableStaff.firstOrNull { it.staffId == authorStaffId }?.name ?: authorName,
    targetLabel = currentThreadTitle ?: targetLabel,
    isAuthoredByCurrentStaff = authorStaffId == currentStaffId,
)

private fun mergeRelatedReports(
    remote: List<RelatedReportUiModel>,
    local: List<RelatedReportUiModel>,
): List<RelatedReportUiModel> = (local + remote).distinctBy { it.reportId }

private fun RelatedReportUiModel.toDetailUiModel(): ReportDetailUiModel = ReportDetailUiModel(
    reportId = reportId,
    threadId = threadId,
    title = title,
    summary = summary,
    priorityLabel = priorityLabel,
    authorName = authorName,
    targetLabel = targetLabel,
    timeLabel = timeLabel,
    isAuthoredByCurrentStaff = isAuthoredByCurrentStaff,
    detailPlaceholderMessage = "",
)

private fun OperationMessage.toThreadMessageUiModel(
    currentStaffId: String,
    staffById: Map<String, OperationStaff>,
): ThreadMessageUiModel {
    val chatMessage = toUiMessage(currentStaffId, staffById)
    return ThreadMessageUiModel(
        id = chatMessage.id,
        senderName = chatMessage.senderName,
        body = chatMessage.body,
        timeLabel = chatMessage.timeLabel,
        isCurrentUser = chatMessage.isFromCurrentUser,
        isSystemEvent = chatMessage.isSystemEvent,
        reportId = reportId.takeIf { messageType == dev.usbharu.tolo_staff.streaming.OperationMessageType.REPORT },
    )
}

private fun Map<String, ContactThreadDetailUiModel>.withResolvedReportMessages(
    reports: List<RelatedReportUiModel>,
): Map<String, ContactThreadDetailUiModel> {
    val reportsById = reports.associateBy { it.reportId }
    return mapValues { (_, detail) ->
        detail.copy(
            messages = detail.messages.map { message ->
                message.withResolvedReportReference(reportsById[message.reportId])
            }
        )
    }
}

private fun ThreadMessageUiModel.withResolvedReportReference(
    report: RelatedReportUiModel?,
): ThreadMessageUiModel {
    if (report == null) {
        return copy(
            reportTitle = null,
            reportSummary = null,
            reportPriorityLabel = null,
            reportAuthorName = null,
            reportTargetLabel = null,
            reportTimeLabel = null,
            reportIsAuthoredByCurrentStaff = false,
        )
    }
    return copy(
        reportId = report.reportId,
        reportTitle = report.title,
        reportSummary = report.summary,
        reportPriorityLabel = report.priorityLabel,
        reportAuthorName = report.authorName,
        reportTargetLabel = report.targetLabel,
        reportTimeLabel = report.timeLabel,
        reportIsAuthoredByCurrentStaff = report.isAuthoredByCurrentStaff,
    )
}

private fun InstructionsTabUiState.withInstructions(
    instructions: List<InstructionSummaryUiModel>,
    featuredInstructionId: String?,
): InstructionsTabUiState {
    val featured = instructions.firstOrNull { it.id == featuredInstructionId } ?: instructions.firstOrNull()
    val featuredId = featured?.id
    return copy(
        instructions = instructions,
        featuredInstruction = featured,
        otherInstructions = instructions.filterNot { it.id == featuredId },
    )
}

private fun InstructionsTabUiState.withSelection(
    selectedInstruction: InstructionDetailUiModel?,
    isShowingThread: Boolean,
): InstructionsTabUiState = copy(
    selectedInstruction = selectedInstruction,
    isShowingThread = isShowingThread,
)
