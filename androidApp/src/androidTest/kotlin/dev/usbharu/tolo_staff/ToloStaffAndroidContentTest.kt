package dev.usbharu.tolo_staff

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import dev.usbharu.tolo_staff.feature.appshell.ContactTargetUiModel
import dev.usbharu.tolo_staff.feature.appshell.PlacementPhase
import org.junit.Assert.assertEquals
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
        composeRule.onNodeWithTag("instruction_row_instruction-2").performClick()
        composeRule.onNodeWithText("概要を確認して、必要なら関連スレッドに移動できます。").assertExists()

        pressBack()

        composeRule.onNodeWithText("その他の指示").assertExists()
    }

    @Test
    fun reportsSubmissionOpensContactThreadFromDraftAndBackReturnsToContactList() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        composeRule.onNodeWithTag("report_type_report-1").performClick()
        composeRule.onNodeWithText("緊急度").assertExists()
        listOf("低", "通常", "高", "緊急").forEach { label ->
            composeRule.onNodeWithText(label).assertExists()
        }
        composeRule.onNodeWithText("高").performClick()
        composeRule.onAllNodesWithText("対象場所を選ぶ").assertCountEquals(0)
        composeRule.onNodeWithTag("report_draft_list")
            .performScrollToNode(hasTestTag("report_draft_submit_button"))
        composeRule.onNodeWithTag("report_draft_submit_button").performClick()

        composeRule.onNodeWithTag("contact_thread_detail").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    @Test
    fun relatedReportOpensDetailThenContactThreadAndBackReturnsToContactList() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        composeRule.onNodeWithTag("related_report_report-1").performClick()
        composeRule.onNodeWithTag("report_detail_screen").assertExists()
        composeRule.onNodeWithTag("report_detail_title").assertExists()
        composeRule.onNodeWithTag("report_detail_summary").assertExists()
        composeRule.onAllNodesWithTag("report_detail_placeholder").assertCountEquals(0)
        composeRule.onNodeWithTag("report_detail_open_thread_button").performClick()
        composeRule.onNodeWithTag("contact_thread_detail").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    @Test
    fun homeEventCardShowsVenueNameFromMapState() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_home_event_card").assertExists()
        composeRule.onNodeWithText("会場 南口").assertExists()
    }

    @Test
    fun homeRelatedContactsShowsThreadPreviewAndOpensThread() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_home_list")
            .performScrollToNode(hasTestTag("app_shell_home_related_contacts"))
        composeRule.onNodeWithTag("app_shell_home_related_contacts").assertExists()
        composeRule.onNodeWithText("あなたに関連する連絡").assertExists()
        composeRule.onNodeWithText("本部連絡").assertExists()
        composeRule.onNodeWithText("状況を共有してください").assertExists()

        composeRule.onNodeWithTag("app_shell_home_list")
            .performScrollToNode(hasTestTag("app_shell_home_contact_thread-1"))
        composeRule.onNodeWithTag("app_shell_home_contact_thread-1").performClick()

        composeRule.onNodeWithTag("contact_thread_detail").assertExists()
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
        composeRule.onNodeWithTag("instruction_row_instruction-2").performClick()
        composeRule.onNodeWithText("概要を確認して、必要なら関連スレッドに移動できます。").assertExists()
        composeRule.onNodeWithText("スレッドを見る").performClick()
        composeRule.onNodeWithTag("contact_thread_detail").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    @Test
    fun reportMessageInContactThreadOpensReportDetailAndBackReturnsToReportList() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        composeRule.onNodeWithTag("related_report_report-1").performClick()
        composeRule.onNodeWithTag("report_detail_open_thread_button").performClick()
        composeRule.onNodeWithTag("contact_report_message_report-1").performClick()
        composeRule.onNodeWithTag("report_detail_screen").assertExists()

        pressBack()
        composeRule.onNodeWithText("本部へ送る報告種別を選択します。").assertExists()
    }

    @Test
    fun contactsDetailAndTargetSelectionReturnOnSystemBack() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_contacts").performClick()
        composeRule.onNodeWithTag("contact_thread_thread-1").performClick()
        composeRule.onNodeWithTag("contact_thread_detail").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()

        composeRule.onNodeWithTag("contact_new_thread_button").performClick()
        composeRule.onNodeWithTag("contact_target_selection").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    @Test
    fun guestAnnouncementIsSentAndRevokedAfterConfirmation() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_contacts").performClick()
        composeRule.onNodeWithTag("guest_announcements_open").performClick()
        composeRule.onNodeWithTag("guest_announcement_send_button").assertIsNotEnabled()

        composeRule.onNodeWithTag("guest_announcement_input").performTextInput("開場しました")
        composeRule.onNodeWithTag("guest_announcement_send_button").performClick()
        composeRule.onNodeWithTag("guest_announcements_screen")
            .performScrollToNode(hasTestTag("guest_announcement_guest-announcement-sent"))

        composeRule.onNodeWithTag("guest_announcements_screen")
            .performScrollToNode(hasTestTag("guest_announcement_guest-announcement-1"))
        composeRule.onNodeWithTag("guest_announcement_revoke_guest-announcement-1").performClick()
        composeRule.onNodeWithTag("guest_announcement_guest-announcement-1").assertExists()
        composeRule.onNodeWithTag("guest_announcement_revoke_confirm_button").performClick()
        composeRule.onNodeWithTag("guest_announcement_guest-announcement-1").assertDoesNotExist()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    @Test
    fun contactNewThreadFabOpensStaffConversationWhenNoTargetsAreAvailable() {
        setTestContent(availableContactTargets = emptyList())

        composeRule.onNodeWithTag("app_shell_tab_contacts").performClick()
        composeRule.onNodeWithTag("contact_new_thread_button").performClick()
        composeRule.onNodeWithTag("contact_thread_detail").assertExists()
        composeRule.onAllNodesWithTag("contact_new_thread_button").assertCountEquals(0)
    }

    @Test
    fun contactNewThreadFabIsHiddenOutsideListScreen() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_contacts").performClick()
        composeRule.onNodeWithTag("contact_new_thread_button").performClick()
        composeRule.onAllNodesWithTag("contact_new_thread_button").assertCountEquals(0)

        pressBack()
        composeRule.onNodeWithTag("contact_thread_thread-1").performClick()
        composeRule.onAllNodesWithTag("contact_new_thread_button").assertCountEquals(0)
    }

    @Test
    fun systemBackFromNonHomeRootTabsReturnsToHome() {
        setTestContent()

        listOf(
            "app_shell_tab_instructions" to "その他の指示",
            "app_shell_tab_reports" to "本部へ送る報告種別を選択します。",
            "app_shell_tab_contacts" to "現在のスレッドと新規連絡の開始",
        ).forEach { (tabTag, rootText) ->
            composeRule.onNodeWithTag(tabTag).performClick()
            composeRule.onNodeWithText(rootText).assertExists()

            pressBack()

            composeRule.onNodeWithTag("app_shell_home_list").assertExists()
        }
    }

    @Test
    fun multipleBackPressesReturnToRootAndHomeWithoutBlankScreens() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        composeRule.onNodeWithTag("related_report_report-1").performClick()
        composeRule.onNodeWithTag("report_detail_screen").assertExists()
        composeRule.onNodeWithTag("report_detail_open_thread_button").performClick()
        composeRule.onNodeWithTag("contact_thread_detail").assertExists()

        pressBack()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
        composeRule.onNodeWithTag("contact_thread_detail").assertDoesNotExist()

        pressBack()
        composeRule.onNodeWithTag("app_shell_home_list").assertExists()
        composeRule.onNodeWithText("表示できる内容がありません").assertDoesNotExist()
    }

    @Test
    fun topAppBarBackReturnsFromDetailToRootScreen() {
        setTestContent()

        composeRule.onNodeWithTag("app_shell_tab_instructions").performClick()
        composeRule.onNodeWithTag("instruction_row_instruction-2").performClick()
        composeRule.onNodeWithText("概要を確認して、必要なら関連スレッドに移動できます。").assertExists()

        composeRule.onNodeWithTag("app_shell_back_button").performClick()
        composeRule.onNodeWithText("その他の指示").assertExists()

        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        composeRule.onNodeWithTag("related_report_report-1").performClick()
        composeRule.onNodeWithTag("report_detail_screen").assertExists()

        composeRule.onNodeWithTag("app_shell_back_button").performClick()
        composeRule.onNodeWithText("本部へ送る報告種別を選択します。").assertExists()
    }

    @Test
    fun logoutRequiresConfirmation() {
        var logoutCount = 0
        setTestContent(onLogout = { logoutCount += 1 })

        composeRule.onNodeWithTag("app_shell_logout_button").performClick()
        composeRule.onNodeWithText("ログアウトしますか？").assertExists()
        composeRule.onNodeWithTag("logout_cancel_button").performClick()
        composeRule.onNodeWithText("ログアウトしますか？").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(0, logoutCount) }

        composeRule.onNodeWithTag("app_shell_logout_button").performClick()
        composeRule.onNodeWithTag("logout_confirm_button").performClick()
        composeRule.onNodeWithText("ログアウトしますか？").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(1, logoutCount) }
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
        onLogout: () -> Unit = {},
    ) {
        val testState = ToloStaffTestState(
            initialPlacementPhase = initialPlacementPhase,
            availableContactTargets = availableContactTargets,
        )
        composeRule.setContent {
            testState.Content(onLogout = onLogout)
        }
    }
}
