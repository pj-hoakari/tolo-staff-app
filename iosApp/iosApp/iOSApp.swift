import SwiftUI
import SharedLogic

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(PushNotificationAppDelegate.self) private var appDelegate

    init() {
        #if DEBUG
        guard !ProcessInfo.processInfo.arguments.contains("--uitesting") else {
            return
        }
        #endif
        FirebaseBootstrap.configure()
        let authRepository = AuthRepository()
        KoinInitializer.shared.start(
            scope: OperationsScope(
                eventId: "",
                eventName: "",
                tenantId: "",
                tenantAccessToken: "",
                accessToken: "",
                venueName: "",
                eventStartsAtIso: "",
                eventEndsAtIso: ""
            ),
            environment: Self.deploymentEnvironment,
            authRepository: authRepository,
            pushTokenProvider: FirebasePushTokenProvider(),
            deviceId: Self.installationDeviceId
        )
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }

    private static var installationDeviceId: String {
        let key = "tolo.staff.deviceId"
        let defaults = UserDefaults.standard
        if let existing = defaults.string(forKey: key), !existing.isEmpty {
            return existing
        }
        let generated = UUID().uuidString.lowercased()
        defaults.set(generated, forKey: key)
        return generated
    }

    private static var deploymentEnvironment: DeploymentEnvironment {
        let info = Bundle.main.infoDictionary ?? [:]
        let environmentId = (info["ToloEnvironmentId"] as? String)?.nilIfBlank ?? "local"
        let stackUrl = (info["ToloStackUrl"] as? String)?.nilIfBlank
        let gatewayUrl = (info["ToloStackGatewayUrl"] as? String)?.nilIfBlank
        let issuerUrl = (info["ToloStackIssuerUrl"] as? String)?.nilIfBlank
        let resourceBaseUrl = (info["ToloStackResourceBaseUrl"] as? String)?.nilIfBlank
        switch environmentId {
        case "staging":
            return EnvironmentCatalog.shared.staging(
                tenantUrl: stackUrl ?? "",
                gatewayUrlOverride: gatewayUrl,
                issuerUrlOverride: issuerUrl,
                resourceBaseUrlOverride: resourceBaseUrl
            )
        case "prod":
            return EnvironmentCatalog.shared.prod(
                tenantUrl: stackUrl ?? "",
                gatewayUrlOverride: gatewayUrl,
                issuerUrlOverride: issuerUrl,
                resourceBaseUrlOverride: resourceBaseUrl
            )
        default:
            if let stackUrl {
                return EnvironmentCatalog.shared.local(
                    tenantUrl: stackUrl,
                    gatewayUrl: gatewayUrl,
                    issuerUrl: issuerUrl,
                    resourceBaseUrl: resourceBaseUrl
                )
            }
            return defaultDeploymentEnvironment()
        }
    }
}

private extension String {
    var nilIfBlank: String? {
        trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : self
    }
}
