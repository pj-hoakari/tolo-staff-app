import SwiftUI
import SharedLogic

@main
struct iOSApp: App {
    init() {
        FirebaseBootstrap.configure()
        let authRepository = AuthRepository()
        authRepository.restoreWithoutSession()
        KoinInitializer.shared.start(
            scope: OperationsScope(
                eventId: "",
                eventName: "",
                tenantId: "",
                tenantAccessToken: "",
                accessToken: ""
            ),
            environment: Self.deploymentEnvironment,
            authRepository: authRepository
        )
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }

    private static var deploymentEnvironment: DeploymentEnvironment {
        let info = Bundle.main.infoDictionary ?? [:]
        let environmentId = (info["ToloEnvironmentId"] as? String)?.nilIfBlank ?? "local"
        let stackUrl = (info["ToloStackUrl"] as? String)?.nilIfBlank
            ?? (info["ToloStagingTenantUrl"] as? String)?.nilIfBlank
        let gatewayUrl = (info["ToloStackGatewayUrl"] as? String)?.nilIfBlank
            ?? (info["ToloStagingGatewayUrl"] as? String)?.nilIfBlank
        let issuerUrl = (info["ToloStackIssuerUrl"] as? String)?.nilIfBlank
            ?? (info["ToloStagingIssuerUrl"] as? String)?.nilIfBlank
        let resourceBaseUrl = (info["ToloStackResourceBaseUrl"] as? String)?.nilIfBlank
            ?? (info["ToloStagingResourceBaseUrl"] as? String)?.nilIfBlank
        if environmentId == "staging" {
            return EnvironmentCatalog.shared.staging(
                tenantUrl: stackUrl ?? "",
                gatewayUrlOverride: gatewayUrl,
                issuerUrlOverride: issuerUrl,
                resourceBaseUrlOverride: resourceBaseUrl
            )
        }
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

private extension String {
    var nilIfBlank: String? {
        trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : self
    }
}
