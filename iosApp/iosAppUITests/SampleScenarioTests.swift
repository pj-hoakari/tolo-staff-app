import XCTest

final class SampleScenarioTests: XCTestCase {
    private let app = XCUIApplication()
    private var screenshotCounter = 0

    override func setUpWithError() throws {
        continueAfterFailure = false
        // Keep UI test assertions independent of the simulator's system language.
        app.launchArguments = [
            "--uitesting",
            "-AppleLanguages", "(ja)",
            "-AppleLocale", "ja_JP",
        ]
        app.launch()
    }

    override func tearDownWithError() throws {
        app.terminate()
        try super.tearDownWithError()
    }

    func testFullOperationFlow() throws {
        waitFor(element("recording_ready_indicator"), timeout: 45)
        waitFor(element("app_shell_placement_name"), timeout: 5)

        // Home
        XCTAssertTrue(element("app_shell_home_event_card").exists)
        XCTAssertTrue(element("app_shell_home_placement_map_card").exists)
        XCTAssertTrue(element("app_shell_home_instruction_card").exists)
        waitFor(element("app_shell_home_related_contacts"), timeout: 3)

        let tabBarButtons = app.tabBars.buttons
        XCTAssertGreaterThanOrEqual(tabBarButtons.count, 4)

        app.swipeUp()
        settle(0.5)
        waitFor(element("app_shell_home_related_contacts"), timeout: 3)
        waitFor(app.staticTexts["本部連絡"], timeout: 3)
        waitFor(app.staticTexts["状況を共有してください"], timeout: 3)

        // Instructions: list -> detail -> back, then detail -> thread -> back to contacts.
        tabBarButtons.element(boundBy: 1).tap()
        settle()
        waitFor(element("featured_instruction_card"))
        XCTAssertTrue(element("instruction_other_list").exists)
        attachScreenshot(name: "instructions-tab")

        let instruction = element("instruction_row_instruction-2")
        waitFor(instruction)
        instruction.tap()
        settle()
        waitFor(element("instruction_detail"))
        tapBack()
        waitFor(element("instruction_other_list"))

        instruction.tap()
        settle()
        let openInstructionThread = element("instruction_detail_open_thread_button")
        waitFor(openInstructionThread)
        XCTAssertTrue(openInstructionThread.isHittable)
        openInstructionThread.tap()
        settle()
        waitFor(element("contact_thread_detail"))
        tapBack()
        waitFor(element("contact_thread_list"))

        // Reports: related report detail -> thread -> report message -> detail -> back to reports.
        tabBarButtons.element(boundBy: 2).tap()
        settle()
        waitFor(element("report_type_queue"))

        let relatedReport = element("related_report_report-1")
        waitFor(relatedReport)
        relatedReport.tap()
        settle()
        waitFor(element("report_detail_screen"))
        XCTAssertTrue(element("report_detail_title").exists)
        XCTAssertTrue(element("report_detail_summary").exists)
        XCTAssertFalse(element("report_detail_placeholder").exists)

        let openReportThread = element("report_detail_open_thread_button")
        waitFor(openReportThread)
        openReportThread.tap()
        settle()
        waitFor(element("contact_thread_detail"))

        let reportMessage = element("contact_report_message_report-1")
        waitFor(reportMessage)
        reportMessage.tap()
        settle()
        waitFor(element("report_detail_screen"))
        tapBack()
        waitFor(element("report_type_queue"))

        // Reports: type -> draft -> submit -> contact thread -> back to contacts.
        let reportType = element("report_type_report-1")
        waitFor(reportType)
        reportType.tap()
        settle()
        waitFor(element("report_draft_input"))
        let highUrgency = app.segmentedControls.buttons["高"]
        waitFor(highUrgency)
        highUrgency.tap()
        settle()

        let submitReport = element("report_draft_submit_button")
        waitFor(submitReport)
        XCTAssertTrue(submitReport.isHittable)
        submitReport.tap()
        settle()
        waitFor(element("contact_thread_detail"))
        tapBack()
        waitFor(element("contact_thread_list"))

        // Contacts: list -> new thread target selection -> back, then thread detail -> back.
        tabBarButtons.element(boundBy: 3).tap()
        settle()
        waitFor(element("contact_thread_list"))
        let newThread = element("contact_new_thread_button")
        waitFor(newThread)
        newThread.tap()
        settle()
        waitFor(element("contact_target_selection"))
        tapBack()
        waitFor(element("contact_thread_list"))

        let contactThread = element("contact_thread_thread-1")
        waitFor(contactThread)
        contactThread.tap()
        settle()
        waitFor(element("contact_thread_detail"))
        tapBack()
        waitFor(element("contact_thread_list"))

        element("guest_announcements_open").tap()
        settle()
        waitFor(element("guest_announcement_revoke_guest-announcement-1"))
        attachScreenshot(name: "guest-announcements")
        XCTAssertFalse(element("guest_announcement_send_button").isEnabled)
        let announcementInput = element("guest_announcement_input")
        announcementInput.tap()
        announcementInput.typeText("Gate A is open")
        element("guest_announcement_send_button").tap()
        waitFor(app.staticTexts["Gate A is open"])
        element("guest_announcement_revoke_guest-announcement-1").tap()
        let revokeAlert = app.alerts.firstMatch
        waitFor(revokeAlert)
        attachScreenshot(name: "guest-announcement-revoke-confirmation")
        revokeAlert.buttons["取り下げる"].tap()
        settle()
        XCTAssertFalse(element("guest_announcement_revoke_guest-announcement-1").exists)
        tapBack()
        waitFor(element("contact_thread_list"))

        // Back to home tab.
        tabBarButtons.element(boundBy: 0).tap()
        settle()
        waitFor(element("app_shell_home_event_card"))
        XCTAssertTrue(element("app_shell_placement_name").exists)
    }

    private func element(_ identifier: String) -> XCUIElement {
        app.descendants(matching: .any)[identifier]
    }

    private func waitFor(_ element: XCUIElement, timeout: TimeInterval = 10, file: StaticString = #filePath, line: UInt = #line) {
        let deadline = Date().addingTimeInterval(timeout)
        while !element.exists && Date() < deadline {
            Thread.sleep(forTimeInterval: 0.1)
        }
        XCTAssertTrue(element.exists, "Expected element \(element) to exist within \(timeout)s", file: file, line: line)
    }

    private func tapBack() {
        let backButton = app.navigationBars.buttons.firstMatch
        waitFor(backButton, timeout: 5)
        XCTAssertTrue(backButton.isHittable)
        backButton.tap()
        settle()
    }

    private func settle(_ seconds: TimeInterval = 0.35) {
        Thread.sleep(forTimeInterval: seconds)
    }

    private func attachScreenshot(name: String) {
        screenshotCounter += 1
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = "\(screenshotCounter)-\(name)"
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
