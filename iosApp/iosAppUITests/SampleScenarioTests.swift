import XCTest

final class SampleScenarioTests: XCTestCase {
    private let app = XCUIApplication()
    private var screenshotCounter = 0

    override func setUpWithError() throws {
        continueAfterFailure = false
        app.launchArguments = ["--uitesting"]
        app.launch()
    }

    func testFullOperationFlow() throws {
        let placement = element("app_shell_placement_name")
        XCTAssertTrue(placement.waitForExistence(timeout: 10))

        XCTAssertTrue(element("app_shell_home_event_card").waitForExistence(timeout: 10))
        XCTAssertTrue(element("app_shell_home_placement_map_card").waitForExistence(timeout: 10))
        XCTAssertTrue(element("app_shell_home_instruction_card").waitForExistence(timeout: 10))
        XCTAssertTrue(element("app_shell_home_related_contacts").waitForExistence(timeout: 10))

        let tabBarButtons = app.tabBars.buttons
        XCTAssertGreaterThanOrEqual(tabBarButtons.count, 4)

        // Home: scroll to the related contacts card.
        app.swipeUp()
        settle()
        XCTAssertTrue(element("app_shell_home_related_contacts").waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["本部連絡"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["状況を共有してください"].waitForExistence(timeout: 10))

        // Instructions: list -> detail -> back, then detail -> thread -> back to contacts.
        tabBarButtons.element(boundBy: 1).tap()
        XCTAssertTrue(element("featured_instruction_card").waitForExistence(timeout: 10))
        XCTAssertTrue(element("instruction_other_list").waitForExistence(timeout: 10))
        attachScreenshot(name: "instructions-tab")

        let instruction = element("instruction_row_instruction-2")
        XCTAssertTrue(instruction.waitForExistence(timeout: 10))
        instruction.tap()
        settle()
        XCTAssertTrue(element("instruction_detail").waitForExistence(timeout: 10))
        tapBack()
        XCTAssertTrue(element("instruction_other_list").waitForExistence(timeout: 10))

        instruction.tap()
        settle()
        let openInstructionThread = app.buttons["スレッドを見る"]
        XCTAssertTrue(openInstructionThread.waitForExistence(timeout: 10))
        openInstructionThread.tap()
        settle()
        XCTAssertTrue(element("contact_thread_detail").waitForExistence(timeout: 10))
        tapBack()
        XCTAssertTrue(element("contact_thread_list").waitForExistence(timeout: 10))

        // Reports: related report detail -> thread -> report message -> detail -> back to reports.
        tabBarButtons.element(boundBy: 2).tap()
        XCTAssertTrue(element("report_type_queue").waitForExistence(timeout: 10))

        let relatedReport = element("related_report_report-1")
        XCTAssertTrue(relatedReport.waitForExistence(timeout: 10))
        relatedReport.tap()
        settle()
        XCTAssertTrue(element("report_detail_screen").waitForExistence(timeout: 10))
        XCTAssertTrue(element("report_detail_title").waitForExistence(timeout: 10))
        XCTAssertTrue(element("report_detail_summary").waitForExistence(timeout: 10))
        XCTAssertFalse(element("report_detail_placeholder").exists)

        let openReportThread = element("report_detail_open_thread_button")
        XCTAssertTrue(openReportThread.waitForExistence(timeout: 10))
        openReportThread.tap()
        settle()
        XCTAssertTrue(element("contact_thread_detail").waitForExistence(timeout: 10))

        let reportMessage = element("contact_report_message_report-1")
        XCTAssertTrue(reportMessage.waitForExistence(timeout: 10))
        reportMessage.tap()
        settle()
        XCTAssertTrue(element("report_detail_screen").waitForExistence(timeout: 10))
        tapBack()
        XCTAssertTrue(element("report_type_queue").waitForExistence(timeout: 10))

        // Reports: type -> draft -> submit -> contact thread -> back to contacts.
        let reportType = element("report_type_report-1")
        XCTAssertTrue(reportType.waitForExistence(timeout: 10))
        reportType.tap()
        settle()
        XCTAssertTrue(element("report_draft_input").waitForExistence(timeout: 10))
        let highUrgency = app.segmentedControls.buttons["高"]
        XCTAssertTrue(highUrgency.waitForExistence(timeout: 10))
        highUrgency.tap()
        settle()
        let imageToggle = app.switches["画像を添付"]
        XCTAssertTrue(imageToggle.waitForExistence(timeout: 10))
        imageToggle.tap()
        settle()

        let submitReport = element("report_draft_submit_button")
        XCTAssertTrue(submitReport.waitForExistence(timeout: 10))
        submitReport.tap()
        settle()
        XCTAssertTrue(element("contact_thread_detail").waitForExistence(timeout: 10))
        tapBack()
        XCTAssertTrue(element("contact_thread_list").waitForExistence(timeout: 10))

        // Contacts: list -> new thread target selection -> back, then thread detail -> back.
        tabBarButtons.element(boundBy: 3).tap()
        XCTAssertTrue(element("contact_thread_list").waitForExistence(timeout: 10))
        let newThread = element("contact_new_thread_button")
        XCTAssertTrue(newThread.waitForExistence(timeout: 10))
        newThread.tap()
        settle()
        XCTAssertTrue(element("contact_target_selection").waitForExistence(timeout: 10))
        tapBack()
        XCTAssertTrue(element("contact_thread_list").waitForExistence(timeout: 10))

        let contactThread = element("contact_thread_thread-1")
        XCTAssertTrue(contactThread.waitForExistence(timeout: 10))
        contactThread.tap()
        settle()
        XCTAssertTrue(element("contact_thread_detail").waitForExistence(timeout: 10))
        tapBack()
        XCTAssertTrue(element("contact_thread_list").waitForExistence(timeout: 10))

        // Back to home tab.
        tabBarButtons.element(boundBy: 0).tap()
        XCTAssertTrue(element("app_shell_home_event_card").waitForExistence(timeout: 10))
    }

    private func element(_ identifier: String) -> XCUIElement {
        app.descendants(matching: .any)[identifier]
    }

    private func tapBack() {
        let backButton = app.navigationBars.buttons.firstMatch
        XCTAssertTrue(backButton.waitForExistence(timeout: 10))
        backButton.tap()
        settle()
    }

    private func settle() {
        Thread.sleep(forTimeInterval: 0.5)
    }

    private func attachScreenshot(name: String) {
        screenshotCounter += 1
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = "\(screenshotCounter)-\(name)"
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
