import XCTest
import Security
import SharedLogic
@testable import ToloStaff

final class SampleViewTests: XCTestCase {
    // MARK: - FirebaseEnvironment

    func testFirebaseEnvironmentLoadsLocalDebugDefaults() throws {
        let bundle = try makeBundle(info: [
            "ToloEnvironmentId": "local",
        ])

        let environment = try FirebaseEnvironment.load(bundle: bundle)

        XCTAssertEqual(environment.projectId, "demo-tolo")
        XCTAssertEqual(environment.appId, "1:1234567890:ios:0123456789abcdef")
        XCTAssertEqual(environment.apiKey, "A-fake-api-key-for-local-emulators-only")
        XCTAssertEqual(environment.senderId, "1234567890")
        XCTAssertTrue(environment.useEmulator)
        XCTAssertEqual(environment.emulatorHost, "127.0.0.1")
        XCTAssertEqual(environment.firestorePort, 8081)
        XCTAssertEqual(environment.authPort, 9099)
    }

    func testFirebaseEnvironmentLoadsConfiguredValues() throws {
        let bundle = try makeBundle(info: [
            "ToloEnvironmentId": "local",
            "ToloFirebaseProjectId": "tolo-configured",
            "ToloFirebaseAppId": "1:42:ios:configured",
            "ToloFirebaseApiKey": "configured-api-key",
            "ToloFirebaseSenderId": "424242",
            "ToloFirebaseUseEmulator": "NO",
            "ToloFirebaseEmulatorHost": "10.0.0.15",
            "ToloFirebaseFirestorePort": "8082",
            "ToloFirebaseAuthPort": "9100",
        ])

        let environment = try FirebaseEnvironment.load(bundle: bundle)

        XCTAssertEqual(environment.projectId, "tolo-configured")
        XCTAssertEqual(environment.appId, "1:42:ios:configured")
        XCTAssertEqual(environment.apiKey, "configured-api-key")
        XCTAssertEqual(environment.senderId, "424242")
        XCTAssertFalse(environment.useEmulator)
        XCTAssertEqual(environment.emulatorHost, "10.0.0.15")
        XCTAssertEqual(environment.firestorePort, 8082)
        XCTAssertEqual(environment.authPort, 9100)
    }

    func testFirebaseEnvironmentRejectsMissingFieldsForNonLocalEnvironment() throws {
        let bundle = try makeBundle(info: [
            "ToloEnvironmentId": "staging",
        ])

        XCTAssertThrowsError(try FirebaseEnvironment.load(bundle: bundle)) { error in
            guard let loadError = error as? FirebaseEnvironment.LoadError,
                  case let .missingRequiredFields(environmentId, fields) = loadError else {
                return XCTFail("Unexpected error: \(error)")
            }
            XCTAssertEqual(environmentId, "staging")
            XCTAssertEqual(fields, [
                "TOLO_FIREBASE_PROJECT_ID",
                "TOLO_FIREBASE_APP_ID",
                "TOLO_FIREBASE_API_KEY",
                "TOLO_FIREBASE_SENDER_ID",
            ])
            XCTAssertTrue(loadError.description.contains("staging"))
            XCTAssertTrue(loadError.description.contains("TOLO_FIREBASE_API_KEY"))
            XCTAssertEqual(loadError.errorDescription, loadError.description)
        }
    }

    // MARK: - IOSKeychainAuthVault

    func testKeychainVaultSaveLoadAndDeleteRoundTrip() throws {
        let vault = IOSKeychainAuthVault()
        vault.delete()
        defer { vault.delete() }
        let issuer = "https://issuer-\(UUID().uuidString).example"
        let tokens = AuthTokens(
            tenantAccessToken: "tenant-access-token",
            tenantExpiresAtEpochSeconds: 1_900_000_000,
            refreshToken: "refresh-token",
            idToken: "id-token",
            subject: "staff-subject"
        )

        try vault.save(tokens, issuerUrl: "\(issuer)/", tenantId: "tenant-a")

        guard case let .found(loaded) = vault.load(expectedIssuerUrl: issuer, expectedTenantId: "tenant-a") else {
            XCTFail("Expected saved tokens to be found")
            return
        }
        XCTAssertEqual(loaded.tenantAccessToken, tokens.tenantAccessToken)
        XCTAssertEqual(loaded.tenantExpiresAtEpochSeconds, tokens.tenantExpiresAtEpochSeconds)
        XCTAssertEqual(loaded.refreshToken, tokens.refreshToken)
        XCTAssertEqual(loaded.idToken, tokens.idToken)
        XCTAssertEqual(loaded.subject, tokens.subject)

        guard case .mismatch = vault.load(expectedIssuerUrl: "https://other.example", expectedTenantId: "tenant-a") else {
            XCTFail("Expected issuer mismatch")
            return
        }
        guard case .mismatch = vault.load(expectedIssuerUrl: issuer, expectedTenantId: "tenant-b") else {
            XCTFail("Expected tenant mismatch")
            return
        }

        vault.delete()
        guard case .notFound = vault.load(expectedIssuerUrl: issuer, expectedTenantId: "tenant-a") else {
            XCTFail("Expected deleted tokens to be missing")
            return
        }
    }

    func testKeychainVaultRejectsMalformedStoredPayload() throws {
        let vault = IOSKeychainAuthVault()
        vault.delete()
        defer { vault.delete() }
        let issuer = "https://issuer-\(UUID().uuidString).example"

        try vault.save(
            AuthTokens(
                tenantAccessToken: "",
                tenantExpiresAtEpochSeconds: 1_900_000_000,
                refreshToken: nil,
                idToken: nil,
                subject: "staff-subject"
            ),
            issuerUrl: issuer
        )

        guard case let .error(status) = vault.load(expectedIssuerUrl: issuer) else {
            XCTFail("Expected malformed stored payload to be rejected")
            return
        }
        XCTAssertEqual(status, errSecDecode)
    }

    // MARK: - Timestamp formatting

    func testTimestampFormatterConvertsUTCISO8601ToLocalDisplayString() {
        let utc = TimeZone(secondsFromGMT: 0)!
        let tokyo = TimeZone(identifier: "Asia/Tokyo")!
        let locale = Locale(identifier: "en_US_POSIX")
        let raw = "2026-06-19T09:00:00Z"

        let utcResult = AppTimestampFormatter.format(raw, timeZone: utc, locale: locale)
        let tokyoResult = AppTimestampFormatter.format(raw, timeZone: tokyo, locale: locale)

        XCTAssertNotEqual(utcResult, raw)
        XCTAssertTrue(utcResult.contains("9:00"), "Unexpected UTC display: \(utcResult)")
        XCTAssertTrue(tokyoResult.contains("6:00"), "Unexpected Tokyo display: \(tokyoResult)")
        XCTAssertNotEqual(utcResult, tokyoResult)
        XCTAssertFalse(tokyoResult.contains("T"))
        XCTAssertFalse(tokyoResult.hasSuffix("Z"))
    }

    func testTimestampFormatterLeavesPreformattedAndInvalidValuesUnchanged() {
        XCTAssertEqual(AppTimestampFormatter.format("10:30"), "10:30")
        XCTAssertEqual(AppTimestampFormatter.format("not-a-timestamp"), "not-a-timestamp")
        XCTAssertEqual(AppTimestampFormatter.format("   "), "   ")
        XCTAssertNil(AppTimestampFormatter.formatOptional(nil))
        XCTAssertEqual(AppTimestampFormatter.formatOptional("10:30"), "10:30")
    }

    // MARK: - PlacementBar

    func testPlacementStatusFactoryProducesExpectedLabelsForEachPhase() {
        let pending = AppShellHomeOverviewKt.placementStatusFor(
            assignId: "assign-1",
            placementName: "Gate A",
            phase: .pendingChange
        )
        let enRoute = AppShellHomeOverviewKt.placementStatusFor(
            assignId: "assign-2",
            placementName: "Gate B",
            phase: .enRoute
        )
        let active = AppShellHomeOverviewKt.placementStatusFor(
            assignId: "assign-3",
            placementName: "Gate C",
            phase: .active
        )

        XCTAssertEqual(pending.phase, .pendingChange)
        XCTAssertEqual(pending.buttonLabel, "確認しました")
        XCTAssertTrue(pending.showsActionButton)
        XCTAssertEqual(enRoute.phase, .enRoute)
        XCTAssertEqual(enRoute.headline, "「Gate B」へ移動中")
        XCTAssertEqual(enRoute.buttonLabel, "到着")
        XCTAssertEqual(active.phase, .active)
        XCTAssertEqual(active.headline, "現在の配置")
        XCTAssertEqual(active.buttonLabel, "報告")
        XCTAssertTrue(active.showsActionButton)
    }

    func testPlacementBarDispatchesActionByPhase() {
        var changeConfirmedCount = 0
        var arrivalConfirmedCount = 0
        var reportRequestedCount = 0

        let pending = PlacementBar(
            placementStatus: makePlacementStatus(placementName: "Gate A", phase: .pendingChange),
            onPlacementChangeConfirmed: { changeConfirmedCount += 1 },
            onPlacementArrivalConfirmed: { arrivalConfirmedCount += 1 },
            onPlacementReportRequested: { reportRequestedCount += 1 }
        )
        let enRoute = PlacementBar(
            placementStatus: makePlacementStatus(placementName: "Gate B", phase: .enRoute),
            onPlacementChangeConfirmed: { changeConfirmedCount += 1 },
            onPlacementArrivalConfirmed: { arrivalConfirmedCount += 1 },
            onPlacementReportRequested: { reportRequestedCount += 1 }
        )
        let active = PlacementBar(
            placementStatus: makePlacementStatus(placementName: "Gate C", phase: .active),
            onPlacementChangeConfirmed: { changeConfirmedCount += 1 },
            onPlacementArrivalConfirmed: { arrivalConfirmedCount += 1 },
            onPlacementReportRequested: { reportRequestedCount += 1 }
        )

        pending.handleButtonTap()
        XCTAssertEqual(changeConfirmedCount, 1)
        XCTAssertEqual(arrivalConfirmedCount, 0)
        XCTAssertEqual(reportRequestedCount, 0)

        enRoute.handleButtonTap()
        XCTAssertEqual(changeConfirmedCount, 1)
        XCTAssertEqual(arrivalConfirmedCount, 1)
        XCTAssertEqual(reportRequestedCount, 0)

        active.handleButtonTap()
        XCTAssertEqual(changeConfirmedCount, 1)
        XCTAssertEqual(arrivalConfirmedCount, 1)
        XCTAssertEqual(reportRequestedCount, 1)
    }

    // MARK: - Report navigation routes

    func testReportNavigationRoutesNeverContainDraftAndDetailTogether() {
        XCTAssertEqual(
            ReportNavigation.routes(step: .typeSelection, hasSelectedReport: false),
            []
        )
        XCTAssertEqual(
            ReportNavigation.routes(step: .draftInput, hasSelectedReport: false),
            [.draft]
        )
        XCTAssertEqual(
            ReportNavigation.routes(step: .typeSelection, hasSelectedReport: true),
            [.detail]
        )
        XCTAssertEqual(
            ReportNavigation.routes(step: .draftInput, hasSelectedReport: true),
            [.detail]
        )

        for step in [ReportFlowStep.typeSelection, ReportFlowStep.draftInput] {
            for hasSelectedReport in [false, true] {
                let routes = ReportNavigation.routes(step: step, hasSelectedReport: hasSelectedReport)
                XCTAssertFalse(routes.contains(.draft) && routes.contains(.detail))
            }
        }
    }

    // MARK: - Helpers

    private func makeBundle(info: [String: Any]) throws -> Bundle {
        let root = FileManager.default.temporaryDirectory
            .appendingPathComponent("FirebaseEnvironmentTests-\(UUID().uuidString)", isDirectory: true)
        let bundleURL = root.appendingPathComponent("Stub.bundle", isDirectory: true)
        try FileManager.default.createDirectory(at: bundleURL, withIntermediateDirectories: true)
        addTeardownBlock {
            try? FileManager.default.removeItem(at: root)
        }
        let data = try PropertyListSerialization.data(
            fromPropertyList: info,
            format: .xml,
            options: 0
        )
        try data.write(to: bundleURL.appendingPathComponent("Info.plist"))
        guard let bundle = Bundle(url: bundleURL) else {
            throw NSError(
                domain: "SampleViewTests",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "Failed to create test bundle"]
            )
        }
        return bundle
    }

    private func makePlacementStatus(
        placementName: String,
        phase: PlacementPhase
    ) -> PlacementStatusUiModel {
        AppShellHomeOverviewKt.placementStatusFor(
            assignId: "assign-\(placementName)",
            placementName: placementName,
            phase: phase
        )
    }
}
