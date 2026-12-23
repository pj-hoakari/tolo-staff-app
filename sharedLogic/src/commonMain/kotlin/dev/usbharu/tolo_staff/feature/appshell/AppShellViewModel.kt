package dev.usbharu.tolo_staff.feature.appshell

import dev.usbharu.tolo_staff.feature.contactchat.ContactChatService
import dev.usbharu.tolo_staff.feature.contactchat.NoOpContactChatService
import dev.usbharu.tolo_staff.feature.guestannouncement.GuestAnnouncementRepository
import dev.usbharu.tolo_staff.feature.guestannouncement.NoOpGuestAnnouncementRepository
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.streaming.AuthenticatedCurrentStaffSession
import dev.usbharu.tolo_staff.streaming.CurrentStaffSession
import dev.usbharu.tolo_staff.streaming.NoOpOperationsStreamDataSource
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepository
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepositoryImpl
import dev.usbharu.tolo_staff.streaming.OperationsStreamDataSource
import dev.usbharu.tolo_staff.streaming.STAFF_CONVERSATION_THREAD_ID
import dev.usbharu.tolo_staff.streaming.STAFF_CONVERSATION_TITLE
import dev.usbharu.tolo_staff.streaming.compareIsoTimestamps
import dev.usbharu.tolo_staff.streaming.isUnknown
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
    private val eventRepository: EventRepository = NoOpEventRepository(),
    private val guestAnnouncementRepository: GuestAnnouncementRepository = NoOpGuestAnnouncementRepository(),
    coroutineContext: CoroutineContext = Dispatchers.Default
) : StateEffectViewModel<AppShellUiState, Unit>(
    initialState = buildInitialAppShellUiState(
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
    private var guestAnnouncementsLoadJob: Job? = null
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

                if (didChange || readinessChanged) {
                    guestAnnouncementsLoadJob?.cancel()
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
                        buildInitialAppShellUiState(
                            currentStaff = currentStaff,
                            availableStaff = availableStaff,
                        ).copy(
                            selectedTab = state.selectedTab,
                            isLoading = false,
                            errorMessage = "スタッフ情報を取得できませんでした",
                        )
                    } else if (didChange || readinessChanged) {
                        buildInitialAppShellUiState(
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
                ),
                guestAnnouncements = state.guestAnnouncements.copy(
                    isOpen = false,
                    sendErrorMessage = null,
                    revokeErrorMessage = null,
                ),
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

    fun onGuestAnnouncementsOpened() {
        updateState { state ->
            state.copy(
                selectedTab = AppTab.CONTACTS,
                guestAnnouncements = state.guestAnnouncements.copy(isOpen = true),
            )
        }
        loadGuestAnnouncements()
    }

    fun onGuestAnnouncementDraftChanged(text: String) {
        updateGuestAnnouncements { if (it.isSending) it else it.copy(draft = text) }
    }

    fun onGuestAnnouncementSendClicked() {
        var draft: String? = null
        updateGuestAnnouncements { announcements ->
            draft = announcements.draft.takeIf { announcements.canSend }
            if (draft == null) {
                announcements
            } else {
                announcements.copy(isSending = true, sendErrorMessage = null)
            }
        }
        val text = draft ?: return

        viewModelScope.launch {
            try {
                val sent = guestAnnouncementRepository.send(text)
                updateGuestAnnouncements { state ->
                    state.copy(
                        announcements = (listOf(sent) + state.announcements).distinctBy { it.id },
                        draft = "",
                        isSending = false,
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.warn(throwable) { "Failed to send guest announcement" }
                updateGuestAnnouncements {
                    it.copy(
                        isSending = false,
                        sendErrorMessage = throwable.toUserFacingMessage("ゲストへのお知らせの送信に失敗しました"),
                    )
                }
            }
            loadGuestAnnouncements()
        }
    }

    fun onGuestAnnouncementRevokeConfirmed(announcementId: String) {
        var shouldRevoke = false
        updateGuestAnnouncements { announcements ->
            shouldRevoke = announcements.revokingId == null
            if (shouldRevoke) {
                announcements.copy(revokingId = announcementId, revokeErrorMessage = null)
            } else {
                announcements
            }
        }
        if (!shouldRevoke) return

        viewModelScope.launch {
            try {
                guestAnnouncementRepository.revoke(announcementId)
                updateGuestAnnouncements { state ->
                    state.copy(
                        announcements = state.announcements.filterNot { it.id == announcementId },
                        revokingId = null,
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.warn(throwable) { "Failed to revoke guest announcement: announcementId=$announcementId" }
                updateGuestAnnouncements {
                    it.copy(
                        revokingId = null,
                        revokeErrorMessage = throwable.toUserFacingMessage("ゲストへのお知らせの取り下げに失敗しました"),
                    )
                }
            }
            loadGuestAnnouncements()
        }
    }

    override fun clear() {
        logger.trace { "Clearing AppShellViewModel subscriptions" }
        overviewJob?.cancel()
        staffSessionJob?.cancel()
        reportLoadJob?.cancel()
        super.clear()
    }

    private fun updateGuestAnnouncements(reducer: (GuestAnnouncementsUiState) -> GuestAnnouncementsUiState) {
        updateState { it.copy(guestAnnouncements = reducer(it.guestAnnouncements)) }
    }

    private fun loadGuestAnnouncements() {
        guestAnnouncementsLoadJob?.cancel()
        updateGuestAnnouncements { it.copy(isLoading = true, loadErrorMessage = null) }
        guestAnnouncementsLoadJob = viewModelScope.launch {
            try {
                val announcements = guestAnnouncementRepository.list()
                updateGuestAnnouncements { it.copy(announcements = announcements, isLoading = false) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.warn(throwable) { "Failed to load guest announcements" }
                updateGuestAnnouncements {
                    it.copy(
                        isLoading = false,
                        loadErrorMessage = throwable.toUserFacingMessage("ゲストへのお知らせの取得に失敗しました"),
                    )
                }
            }
        }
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
                val resolvedPlacementName = resolveCurrentPlacementName(projection)
                val placementStatus = resolvePlacementStatus(
                    projection = projection,
                    placementName = resolvedPlacementName,
                )
                val snapshot = buildAppShellSnapshot(
                    currentStaffId = currentStaffId,
                    projection = projection,
                    placementStatus = placementStatus,
                    currentPlacementName = resolvedPlacementName,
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
            .ifBlank { resolveCurrentPlacementName(projection) }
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

    private companion object {
        const val REPORT_RELOAD_MAX_RETRIES = 3
        const val REPORT_RELOAD_RETRY_BASE_DELAY_MILLIS = 1_000L
    }
}

private val PlacementPhase.priority: Int
    get() = when (this) {
        PlacementPhase.PENDING_CHANGE -> 0
        PlacementPhase.EN_ROUTE -> 1
        PlacementPhase.ACTIVE -> 2
    }
