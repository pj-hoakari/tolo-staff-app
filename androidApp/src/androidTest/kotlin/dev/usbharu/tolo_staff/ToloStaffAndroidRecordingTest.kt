package dev.usbharu.tolo_staff

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import dev.usbharu.tolo_staff.feature.appshell.PlacementPhase
import java.io.File
import org.junit.Rule
import org.junit.Test

class ToloStaffAndroidRecordingTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun fullAppOperationFlow() {
        val testState = ToloStaffTestState(
            initialPlacementPhase = PlacementPhase.PENDING_CHANGE,
        )
        composeRule.setContent {
            testState.Content()
        }
        settle()
        startRecordingGate()
        settle(250)

        assertHomeAndPlacementFlow()
        assertReportsDraftFlow()
        assertContactsFlow()
        assertInstructionsFlow()
        assertRelatedReportFlow()
        assertHomeRelatedContactFlow()
        assertNoTargetContactFlow(testState)
        settle(300)
        finishRecordingGate()
    }

    private fun assertHomeAndPlacementFlow() {
        composeRule.onNodeWithContentDescription("app_shell_home_event_card").assertExists()
        composeRule.onNodeWithText("会場 南口").assertExists()
        composeRule.onNodeWithTag("app_shell_home_list")
            .performScrollToNode(hasContentDescription("app_shell_home_related_contacts"))
        settle()
        composeRule.onNodeWithContentDescription("app_shell_home_related_contacts").assertExists()
        composeRule.onNodeWithText("あなたに関連する連絡").assertExists()
        composeRule.onNodeWithText("本部連絡").assertExists()
        composeRule.onNodeWithText("状況を共有してください").assertExists()

        composeRule.onNodeWithText("配置が変更されました").assertExists()
        composeRule.onNodeWithText("確認しました").assertExists()
        composeRule.onNodeWithTag("app_shell_placement_name").assertExists()
        composeRule.onNodeWithTag("app_shell_placement_action_button").performClick()
        settle()

        composeRule.onNodeWithText("「南口」へ移動中").assertExists()
        composeRule.onNodeWithText("到着").assertExists()
        composeRule.onNodeWithTag("app_shell_placement_action_button").performClick()
        settle()

        composeRule.onNodeWithText("現在の配置").assertExists()
        composeRule.onNodeWithTag("app_shell_placement_action_button").performClick()
        settle()
        composeRule.onNodeWithText("本部へ送る報告種別を選択します。").assertExists()
    }

    private fun assertReportsDraftFlow() {
        composeRule.onNodeWithContentDescription("report_type_report-1").performClick()
        settle()
        composeRule.onNodeWithText("緊急度").assertExists()
        listOf("低", "通常", "高", "緊急").forEach { label ->
            composeRule.onNodeWithText(label).assertExists()
        }
        composeRule.onNodeWithText("高").performClick()
        settle(200)

        composeRule.onAllNodesWithText("対象場所を選ぶ").assertCountEquals(0)
        composeRule.onNodeWithTag("report_draft_list")
            .performScrollToNode(hasContentDescription("report_draft_submit_button"))
        settle()
        composeRule.onNodeWithContentDescription("report_draft_submit_button").performClick()
        settle()

        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()
        pressBack()
        settle()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    private fun assertContactsFlow() {
        composeRule.onNodeWithContentDescription("contact_new_thread_button").performClick()
        settle()
        composeRule.onNodeWithContentDescription("contact_target_selection").assertExists()
        composeRule.onAllNodesWithContentDescription("contact_new_thread_button").assertCountEquals(0)
        pressBack()
        settle()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()

        composeRule.onNodeWithContentDescription("contact_thread_thread-1").performClick()
        settle()
        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()
        composeRule.onAllNodesWithContentDescription("contact_new_thread_button").assertCountEquals(0)
        pressBack()
        settle()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    private fun assertInstructionsFlow() {
        composeRule.onNodeWithTag("app_shell_tab_instructions").performClick()
        settle()
        composeRule.onNodeWithText("その他の指示").assertExists()

        composeRule.onNodeWithContentDescription("instruction_row_instruction-2").performClick()
        settle()
        composeRule.onNodeWithText("概要を確認して、必要なら関連スレッドに移動できます。").assertExists()
        pressBack()
        settle()
        composeRule.onNodeWithText("その他の指示").assertExists()

        composeRule.onNodeWithContentDescription("instruction_row_instruction-2").performClick()
        settle()
        composeRule.onNodeWithText("スレッドを見る").performScrollTo().performClick()
        settle()
        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()
        pressBack()
        settle()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    private fun assertRelatedReportFlow() {
        composeRule.onNodeWithTag("app_shell_tab_reports").performClick()
        settle()
        waitForDescription("report_type_queue")
        composeRule.onNodeWithContentDescription("report_type_queue").performScrollToIndex(3)
        settle()
        composeRule.onNodeWithContentDescription("related_report_report-1").performClick()
        settle()
        composeRule.onNodeWithContentDescription("report_detail_screen").assertExists()
        composeRule.onNodeWithContentDescription("report_detail_title").assertExists()
        composeRule.onNodeWithContentDescription("report_detail_summary").assertExists()
        composeRule.onAllNodesWithContentDescription("report_detail_placeholder").assertCountEquals(0)
        composeRule.onNodeWithContentDescription("report_detail_open_thread_button")
            .performScrollTo()
            .performClick()
        settle()
        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()

        composeRule.onNodeWithContentDescription("contact_report_message_report-1")
            .performScrollTo()
            .performClick()
        settle()
        composeRule.onNodeWithContentDescription("report_detail_screen").assertExists()
        pressBack()
        settle()
        composeRule.onNodeWithText("本部へ送る報告種別を選択します。").assertExists()
    }

    private fun assertHomeRelatedContactFlow() {
        composeRule.onNodeWithTag("app_shell_tab_home").performClick()
        settle()
        composeRule.onNodeWithTag("app_shell_home_list")
            .performScrollToNode(hasContentDescription("app_shell_home_contact_thread-1"))
        settle()
        composeRule.onNodeWithContentDescription("app_shell_home_contact_thread-1").performClick()
        settle()
        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()
        pressBack()
        settle()
        composeRule.onNodeWithText("現在のスレッドと新規連絡の開始").assertExists()
    }

    private fun assertNoTargetContactFlow(testState: ToloStaffTestState) {
        composeRule.runOnUiThread {
            testState.reset(availableContactTargets = emptyList())
        }
        settle()
        composeRule.onNodeWithTag("app_shell_tab_contacts").performClick()
        settle()
        composeRule.onNodeWithContentDescription("contact_new_thread_button").performClick()
        settle()
        composeRule.onNodeWithContentDescription("contact_thread_detail").assertExists()
        composeRule.onAllNodesWithContentDescription("contact_new_thread_button").assertCountEquals(0)
    }

    private fun pressBack() {
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
    }

    private fun waitForDescription(description: String, timeoutMillis: Long = 5000) {
        waitFor(timeoutMillis) {
            composeRule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitFor(timeoutMillis: Long, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            composeRule.waitForIdle()
            if (condition()) {
                return
            }
            Thread.sleep(50)
        }
        composeRule.waitForIdle()
        if (!condition()) {
            throw AssertionError("Timed out waiting for UI condition")
        }
    }

    private fun settle(pauseMillis: Long = 300) {
        composeRule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        Thread.sleep(pauseMillis)
        composeRule.waitForIdle()
    }

    private fun startRecordingGate() {
        val arguments = InstrumentationRegistry.getArguments()
        if (arguments.getString("toloRecordingMode") != "true") {
            return
        }
        val filesDir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        val launched = File(filesDir, "recording-launched")
        val started = File(filesDir, "recording-started")
        File(filesDir, "recording-finished").delete()
        started.delete()
        launched.writeText("ready")

        val deadline = System.currentTimeMillis() + 120_000
        while (!started.exists() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
        }
        if (!started.exists()) {
            throw AssertionError("Timed out waiting for test video recording to start")
        }
    }

    private fun finishRecordingGate() {
        val arguments = InstrumentationRegistry.getArguments()
        if (arguments.getString("toloRecordingMode") != "true") {
            return
        }
        val filesDir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        File(filesDir, "recording-finished").writeText("done")
    }
}
