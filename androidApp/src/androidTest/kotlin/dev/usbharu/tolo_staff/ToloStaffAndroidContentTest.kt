package dev.usbharu.tolo_staff

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.usbharu.tolo_staff.feature.appshell.AppShellHomeOverview
import dev.usbharu.tolo_staff.feature.appshell.AppShellMapState
import dev.usbharu.tolo_staff.feature.appshell.AppShellUiState
import dev.usbharu.tolo_staff.feature.appshell.AppTab
import dev.usbharu.tolo_staff.feature.appshell.ContactTargetType
import dev.usbharu.tolo_staff.feature.appshell.ContactTargetUiModel
import dev.usbharu.tolo_staff.feature.appshell.ContactThreadDetailUiModel
import dev.usbharu.tolo_staff.feature.appshell.ContactThreadSummaryUiModel
import dev.usbharu.tolo_staff.feature.appshell.ContactsTabUiState
import dev.usbharu.tolo_staff.feature.appshell.CurrentStaffUiModel
import dev.usbharu.tolo_staff.feature.appshell.InstructionDetailUiModel
import dev.usbharu.tolo_staff.feature.appshell.InstructionSummaryUiModel
import dev.usbharu.tolo_staff.feature.appshell.InstructionsTabUiState
import dev.usbharu.tolo_staff.feature.appshell.PlacementPhase
import dev.usbharu.tolo_staff.feature.appshell.ReportDraftUiModel
import dev.usbharu.tolo_staff.feature.appshell.ReportDetailUiModel
import dev.usbharu.tolo_staff.feature.appshell.ReportFlowStep
import dev.usbharu.tolo_staff.feature.appshell.RelatedReportUiModel
import dev.usbharu.tolo_staff.feature.appshell.ReportTypeUiModel
import dev.usbharu.tolo_staff.feature.appshell.ReportsTabUiState
import dev.usbharu.tolo_staff.feature.appshell.ThreadMessageUiModel
import dev.usbharu.tolo_staff.feature.appshell.placementStatusFor
import org.junit.Rule
import org.junit.Test

class ToloStaffAndroidContentTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun bottomNavigationSwitchesTabs() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_instructions").performClick()
        composeRule.onNodeWithText("その他の指示").assertExists()

        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        composeRule.onNodeWithText("本部へ送る報告種別を選択します。").assertExists()

        composeRule.onNodeWithTag("app_shell_tab_contacts").performClick()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    @Test
    fun instructionsDetailReturnsToListOnSystemBack() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_instructions").performClick()
        composeRule.onNodeWithContentDescription("instruction_row_instruction-2").performClick()
        composeRule.onNodeWithText("概要を確認して、必要なら関連スレッドに移動できます。").assertExists()

        pressBack()

        composeRule.onNodeWithText("その他の指示").assertExists()
    }

    @Test
    fun reportsSubmissionOpensContactThreadFromDraftAndBackReturnsToContactList() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        composeRule.onNodeWithContentDescription("report_type_report-1").performClick()
        composeRule.onNodeWithText("緊急度").assertExists()
        listOf("低", "通常", "高", "緊急").forEach { label ->
            composeRule.onNodeWithText(label).assertExists()
        }
        composeRule.onNodeWithText("高").performClick()
        composeRule.onAllNodesWithText("対象場所を選ぶ").assertCountEquals(0)
        composeRule.onNodeWithTag("report_draft_list")
            .performScrollToNode(hasContentDescription("report_draft_submit_button"))
        composeRule.onNodeWithContentDescription("report_draft_submit_button").performClick()

        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    @Test
    fun relatedReportOpensDetailThenContactThreadAndBackReturnsToContactList() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        composeRule.onNodeWithContentDescription("related_report_report-1").performClick()
        composeRule.onNodeWithContentDescription("report_detail_screen").assertExists()
        composeRule.onNodeWithContentDescription("report_detail_title").assertExists()
        composeRule.onNodeWithContentDescription("report_detail_summary").assertExists()
        composeRule.onAllNodesWithContentDescription("report_detail_placeholder").assertCountEquals(0)
        composeRule.onNodeWithContentDescription("report_detail_open_thread_button").performClick()
        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    @Test
    fun homeEventCardShowsVenueNameFromMapState() {
        setTestContent()

        composeRule.onNodeWithContentDescription("app_shell_home_event_card").assertExists()
        composeRule.onNodeWithText("会場 南口").assertExists()
    }

    @Test
    fun homeRelatedContactsShowsThreadPreviewAndOpensThread() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_home_list")
            .performScrollToNode(hasContentDescription("app_shell_home_related_contacts"))
        composeRule.onNodeWithContentDescription("app_shell_home_related_contacts").assertExists()
        composeRule.onNodeWithText("あなたに関連する連絡").assertExists()
        composeRule.onNodeWithText("本部連絡").assertExists()
        composeRule.onNodeWithText("状況を共有してください").assertExists()

        composeRule.onNodeWithTag("app_shell_home_list")
            .performScrollToNode(hasContentDescription("app_shell_home_contact_thread-1"))
        composeRule.onNodeWithContentDescription("app_shell_home_contact_thread-1").performClick()

        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()
    }

    @Test
    fun placementFooterActionAdvancesReassignmentStatus() {
        setTestContent(initialPlacementPhase = PlacementPhase.PENDING_CHANGE)

        composeRule.onNodeWithText("配置が変更されました").assertExists()
        composeRule.onNodeWithText("確認しました").assertExists()
        composeRule.onNodeWithTag("app_shell_placement_name").assertExists()
        composeRule.onNodeWithTag("app_shell_placement_action_button").performClick()

        composeRule.onNodeWithText("「南口」へ移動中").assertExists()
        composeRule.onNodeWithText("到着").assertExists()
        composeRule.onNodeWithTag("app_shell_placement_action_button").performClick()

        composeRule.onNodeWithText("現在の配置").assertExists()
        composeRule.onNodeWithTag("app_shell_placement_action_button").assertExists()
        composeRule.onNodeWithTag("app_shell_placement_action_button").performClick()
        composeRule.onNodeWithText("本部へ送る報告種別を選択します。").assertExists()

        composeRule.onNodeWithTag("app_shell_tab_contacts").performClick()
        composeRule.onAllNodesWithTag("app_shell_placement_name").assertCountEquals(0)
    }

    @Test
    fun instructionDetailOpensThreadAndBackReturnsToContactList() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_instructions").performClick()
        composeRule.onNodeWithContentDescription("instruction_row_instruction-2").performClick()
        composeRule.onNodeWithText("概要を確認して、必要なら関連スレッドに移動できます。").assertExists()
        composeRule.onNodeWithText("スレッドを見る").performClick()
        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    @Test
    fun reportMessageInContactThreadOpensReportDetailAndBackReturnsToReportList() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        composeRule.onNodeWithContentDescription("related_report_report-1").performClick()
        composeRule.onNodeWithContentDescription("report_detail_open_thread_button").performClick()
        composeRule.onNodeWithContentDescription("contact_report_message_report-1").performClick()
        composeRule.onNodeWithContentDescription("report_detail_screen").assertExists()

        pressBack()
        composeRule.onNodeWithText("本部へ送る報告種別を選択します。").assertExists()
    }

    @Test
    fun contactsDetailAndTargetSelectionReturnOnSystemBack() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_contacts").performClick()
        composeRule.onNodeWithContentDescription("contact_thread_thread-1").performClick()
        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()

        composeRule.onNodeWithContentDescription("contact_new_thread_button").performClick()
        composeRule.onNodeWithContentDescription("contact_target_selection").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    @Test
    fun contactNewThreadFabOpensStaffConversationWhenNoTargetsAreAvailable() {
        setTestContent(availableContactTargets = emptyList())

        composeRule.onNodeWithTag("app_shell_tab_contacts").performClick()
        composeRule.onNodeWithContentDescription("contact_new_thread_button").performClick()
        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()
        composeRule.onAllNodesWithContentDescription("contact_new_thread_button").assertCountEquals(0)
    }

    @Test
    fun contactNewThreadFabIsHiddenOutsideListScreen() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_contacts").performClick()
        composeRule.onNodeWithContentDescription("contact_new_thread_button").performClick()
        composeRule.onAllNodesWithContentDescription("contact_new_thread_button").assertCountEquals(0)

        pressBack()
        composeRule.onNodeWithContentDescription("contact_thread_thread-1").performClick()
        composeRule.onAllNodesWithContentDescription("contact_new_thread_button").assertCountEquals(0)
    }

    private fun pressBack() {
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
    }

    private fun setTestContent(
        initialPlacementPhase: PlacementPhase = PlacementPhase.ACTIVE,
        availableContactTargets: List<ContactTargetUiModel>? = null,
    ) {
        val featuredInstruction = InstructionSummaryUiModel(
            id = "instruction-1",
            title = "南口の導線を整理",
            targetName = "南口",
            priorityLabel = "高",
            statusLabel = "対応中",
            preview = "開場前に列整理を開始してください",
        )
        val otherInstruction = InstructionSummaryUiModel(
            id = "instruction-2",
            title = "備品確認",
            targetName = "本部",
            priorityLabel = "",
            statusLabel = "対応中",
            preview = "予備バッテリーの残数を共有",
        )
        val instructionDetail = InstructionDetailUiModel(
            id = otherInstruction.id,
            title = otherInstruction.title,
            body = "予備バッテリーの残数を確認して本部へ共有してください",
            target = ContactTargetUiModel(
                id = "hq",
                type = ContactTargetType.HEADQUARTERS,
                displayName = "本部",
            ),
            priorityLabel = "",
            statusLabel = "対応中",
        )
        val reportTypes = listOf(
            ReportTypeUiModel("report-1", "巡回報告", "一定時間ごとの現場報告")
        )
        val reportPlaces = listOf(
            ContactTargetUiModel("place-1", ContactTargetType.PLACE, "南口", "入場導線")
        )
        val relatedReport = RelatedReportUiModel(
            reportId = "report-1",
            threadId = "report-thread-1",
            title = "巡回報告",
            summary = "南口の入場列は安定しています",
            priorityLabel = "通常",
            authorStaffId = "tanaka",
            authorName = "田中",
            targetLabel = "南口",
            timeLabel = "2026-06-19T09:00:00Z",
            isAuthoredByCurrentStaff = true,
        )
        val contactThread = ContactThreadDetailUiModel(
            id = "thread-1",
            title = "本部連絡",
            target = ContactTargetUiModel("target-1", ContactTargetType.HEADQUARTERS, "本部"),
            messages = listOf(
                ThreadMessageUiModel(
                    id = "message-1",
                    senderName = "本部",
                    body = "状況を共有してください",
                    timeLabel = "10:30",
                )
            ),
        )
        val summaryThread = ContactThreadSummaryUiModel(
            id = contactThread.id,
            title = contactThread.title,
            target = contactThread.target,
            lastMessagePreview = "状況を共有してください",
            unreadCount = 1,
        )

        composeRule.setContent {
            var state by remember {
                mutableStateOf(
                    AppShellUiState(
                    homeOverview = AppShellHomeOverview(
                        eventName = "夏祭り",
                        eventTime = "10:00 - 18:00",
                        placementName = "南口",
                        placementDetail = "導線整理担当",
                        currentInstruction = featuredInstruction.preview,
                        currentInstructionId = featuredInstruction.id,
                        currentInstructionTitle = featuredInstruction.title,
                        currentInstructionTargetName = featuredInstruction.targetName,
                        currentInstructionPriorityLabel = featuredInstruction.priorityLabel,
                        currentInstructionStatusLabel = featuredInstruction.statusLabel,
                        relatedContacts = listOf(summaryThread),
                        mapState = AppShellMapState(
                            venueName = "会場 南口",
                            latitude = 35.0,
                            longitude = 139.0,
                        ),
                        placementStatus = placementStatusFor(
                            assignId = "assign-1",
                            placementName = "南口",
                            phase = initialPlacementPhase,
                        ),
                    ),
                    currentPlacementName = "南口",
                    currentStaff = CurrentStaffUiModel(
                        staffId = "tanaka",
                        displayName = "田中",
                        roleLabel = "導線担当",
                    ),
                    selectedTab = AppTab.HOME,
                    instructionsTab = InstructionsTabUiState(
                        instructions = listOf(featuredInstruction, otherInstruction),
                        featuredInstruction = featuredInstruction,
                        otherInstructions = listOf(otherInstruction),
                    ),
                    reportsTab = ReportsTabUiState(
                        reportTypes = reportTypes,
                        draft = ReportDraftUiModel(urgencyLabel = "通常"),
                        step = ReportFlowStep.TYPE_SELECTION,
                        relatedReports = listOf(relatedReport),
                    ),
                    contactsTab = ContactsTabUiState(
                        threads = listOf(summaryThread),
                        availableTargets = availableContactTargets ?: (
                            reportPlaces + listOf(
                                ContactTargetUiModel("user-1", ContactTargetType.USER, "佐藤", "本部")
                            )
                        ),
                    ),
                    isLoading = false,
                )
                )
            }

            ToloStaffAndroidContent(
                state = state,
                onTabSelected = { tab -> state = state.copy(selectedTab = tab) },
                onHomeInstructionSelected = {
                    state = state.copy(
                        selectedTab = AppTab.INSTRUCTIONS,
                        instructionsTab = state.instructionsTab.copy(selectedInstruction = instructionDetail),
                    )
                },
                onInstructionSelected = {
                    state = state.copy(
                        selectedTab = AppTab.INSTRUCTIONS,
                        instructionsTab = state.instructionsTab.copy(selectedInstruction = instructionDetail),
                    )
                },
                onInstructionThreadOpened = {
                    state = state.copy(
                        selectedTab = AppTab.CONTACTS,
                        contactsTab = state.contactsTab.copy(
                            selectedThread = contactThread,
                        ),
                    )
                },
                onInstructionDetailClosed = {
                    state = state.copy(
                        instructionsTab = state.instructionsTab.copy(selectedInstruction = null),
                    )
                },
                onReportTypeSelected = {
                    state = state.copy(
                        selectedTab = AppTab.REPORTS,
                        reportsTab = state.reportsTab.copy(
                            step = ReportFlowStep.DRAFT_INPUT,
                            draft = state.reportsTab.draft.copy(selectedTypeId = it, templateText = reportTypes.first().detailText),
                        ),
                    )
                },
                onReportCommentChanged = {
                    state = state.copy(reportsTab = state.reportsTab.copy(draft = state.reportsTab.draft.copy(comment = it)))
                },
                onReportSelected = {
                    state = state.copy(
                        selectedTab = AppTab.REPORTS,
                        reportsTab = state.reportsTab.copy(
                            selectedReport = ReportDetailUiModel(
                                reportId = relatedReport.reportId,
                                threadId = relatedReport.threadId,
                                title = relatedReport.title,
                                summary = relatedReport.summary,
                                priorityLabel = relatedReport.priorityLabel,
                                authorName = relatedReport.authorName,
                                targetLabel = relatedReport.targetLabel,
                                timeLabel = relatedReport.timeLabel,
                                isAuthoredByCurrentStaff = true,
                                detailPlaceholderMessage = "",
                            ),
                        )
                    )
                },
                onReportDetailClosed = {
                    state = state.copy(
                        reportsTab = state.reportsTab.copy(selectedReport = null),
                    )
                },
                onReportThreadOpened = {
                    state = state.copy(
                        selectedTab = AppTab.CONTACTS,
                        contactsTab = state.contactsTab.copy(
                            selectedThread = contactThread.copy(
                                id = relatedReport.threadId,
                                title = relatedReport.title,
                                target = ContactTargetUiModel(
                                    relatedReport.threadId,
                                    ContactTargetType.HEADQUARTERS,
                                    relatedReport.targetLabel,
                                ),
                                messages = listOf(
                                    ThreadMessageUiModel(
                                        id = "report-message-1",
                                        senderName = relatedReport.authorName,
                                        body = relatedReport.summary,
                                        timeLabel = relatedReport.timeLabel,
                                        isCurrentUser = true,
                                        reportId = relatedReport.reportId,
                                        reportTitle = relatedReport.title,
                                        reportSummary = relatedReport.summary,
                                        reportPriorityLabel = relatedReport.priorityLabel,
                                        reportAuthorName = relatedReport.authorName,
                                        reportTargetLabel = relatedReport.targetLabel,
                                        reportTimeLabel = relatedReport.timeLabel,
                                        reportIsAuthoredByCurrentStaff = true,
                                    )
                                ),
                            ),
                        )
                    )
                },
                onReportUrgencySelected = {
                    state = state.copy(reportsTab = state.reportsTab.copy(draft = state.reportsTab.draft.copy(urgencyLabel = it)))
                },
                onReportImageToggleChanged = {
                    state = state.copy(reportsTab = state.reportsTab.copy(draft = state.reportsTab.draft.copy(includesImage = it)))
                },
                onReportLocationToggleChanged = {
                    state = state.copy(reportsTab = state.reportsTab.copy(draft = state.reportsTab.draft.copy(includesLocation = it)))
                },
                onReportSubmitted = {
                    state = state.copy(
                        selectedTab = AppTab.CONTACTS,
                        reportsTab = state.reportsTab.copy(
                            draft = ReportDraftUiModel(urgencyLabel = "通常"),
                            step = ReportFlowStep.TYPE_SELECTION,
                        ),
                        contactsTab = state.contactsTab.copy(
                            threads = state.contactsTab.threads + ContactThreadSummaryUiModel(
                                id = "report-report-1-place-1",
                                title = "巡回報告 / 南口",
                                target = ContactTargetUiModel("place-1", ContactTargetType.PLACE, "南口", "本部"),
                                lastMessagePreview = "巡回報告 [通常]",
                            ),
                            selectedThread = ContactThreadDetailUiModel(
                                id = "report-report-1-place-1",
                                title = "巡回報告 / 南口",
                                target = ContactTargetUiModel("place-1", ContactTargetType.PLACE, "南口", "本部"),
                                messages = listOf(
                                    ThreadMessageUiModel(
                                        id = "report-message-submitted",
                                        senderName = "田中",
                                        body = "巡回報告 [通常]",
                                        isCurrentUser = true,
                                        reportId = "report-report-1-place-1",
                                        reportTitle = "巡回報告",
                                        reportSummary = "巡回報告 [通常]",
                                        reportPriorityLabel = "通常",
                                        reportAuthorName = "田中",
                                        reportTargetLabel = "南口",
                                        reportIsAuthoredByCurrentStaff = true,
                                    )
                                ),
                            ),
                        )
                    )
                },
                onReportBack = {
                    state = state.copy(
                        reportsTab = state.reportsTab.copy(
                            step = when (state.reportsTab.step) {
                                ReportFlowStep.TYPE_SELECTION -> ReportFlowStep.TYPE_SELECTION
                                ReportFlowStep.DRAFT_INPUT -> ReportFlowStep.TYPE_SELECTION
                            }
                        )
                    )
                },
                onPlacementChangeConfirmed = {
                    state = state.copy(
                        homeOverview = state.homeOverview.copy(
                            placementStatus = placementStatusFor(
                                assignId = state.homeOverview.placementStatus.assignId,
                                placementName = state.homeOverview.placementStatus.placementName,
                                phase = PlacementPhase.EN_ROUTE,
                            )
                        )
                    )
                },
                onPlacementArrivalConfirmed = {
                    state = state.copy(
                        homeOverview = state.homeOverview.copy(
                            placementStatus = placementStatusFor(
                                assignId = state.homeOverview.placementStatus.assignId,
                                placementName = state.homeOverview.placementStatus.placementName,
                                phase = PlacementPhase.ACTIVE,
                            )
                        )
                    )
                },
                onPlacementReportSelected = {
                    state = state.copy(
                        selectedTab = AppTab.REPORTS,
                        reportsTab = state.reportsTab.copy(
                            step = ReportFlowStep.TYPE_SELECTION,
                            selectedReport = null,
                        ),
                    )
                },
                onContactThreadSelected = {
                    state = state.copy(
                        selectedTab = AppTab.CONTACTS,
                        contactsTab = state.contactsTab.copy(
                            selectedThread = contactThread,
                        ),
                    )
                },
                onContactReportMessageSelected = {
                    state = state.copy(
                        selectedTab = AppTab.REPORTS,
                        reportsTab = state.reportsTab.copy(
                            selectedReport = ReportDetailUiModel(
                                reportId = relatedReport.reportId,
                                threadId = relatedReport.threadId,
                                title = relatedReport.title,
                                summary = relatedReport.summary,
                                priorityLabel = relatedReport.priorityLabel,
                                authorName = relatedReport.authorName,
                                targetLabel = relatedReport.targetLabel,
                                timeLabel = relatedReport.timeLabel,
                                isAuthoredByCurrentStaff = true,
                                detailPlaceholderMessage = "",
                            ),
                        ),
                    )
                },
                onContactBackToList = {
                    state = state.copy(
                        selectedTab = AppTab.CONTACTS,
                        contactsTab = state.contactsTab.copy(
                            selectedThread = null,
                            isChoosingTargetType = false,
                            selectedTargetType = null,
                        )
                    )
                },
                onContactNewThreadStarted = {
                    state = if (state.contactsTab.availableTargets.isNotEmpty()) {
                        state.copy(
                            selectedTab = AppTab.CONTACTS,
                            contactsTab = state.contactsTab.copy(
                                isChoosingTargetType = true,
                            ),
                        )
                    } else {
                        state.copy(
                            selectedTab = AppTab.CONTACTS,
                            contactsTab = state.contactsTab.copy(
                                selectedThread = contactThread,
                                isChoosingTargetType = false,
                            ),
                        )
                    }
                },
                onContactTargetTypeSelected = {
                    state = state.copy(contactsTab = state.contactsTab.copy(selectedTargetType = it))
                },
                onContactTargetSelected = {},
                onContactDraftChanged = {
                    state = state.copy(
                        contactsTab = state.contactsTab.copy(
                            selectedThread = state.contactsTab.selectedThread?.copy(draftMessage = it)
                        )
                    )
                },
                onContactSendClicked = {},
                onCurrentStaffSelected = {},
            )
        }
    }
}
