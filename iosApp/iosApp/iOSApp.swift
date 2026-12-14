import SwiftUI
import SharedLogic

@main
struct iOSApp: App {
    init() {
        FirebaseBootstrap.configure()
        let authRepository = AuthRepository()
        authRepository.restore(
            restoredTokens: IOSKeychainAuthVault().load(),
            nowEpochSeconds: Int64(Date().timeIntervalSince1970)
        )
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
        if environmentId == "staging" {
            let tenantUrl = (info["ToloStagingTenantUrl"] as? String)?.nilIfBlank
            precondition(tenantUrl != nil, "ToloStagingTenantUrl is required when ToloEnvironmentId=staging")
            return EnvironmentCatalog.shared.staging(
                tenantUrl: tenantUrl!,
                gatewayUrlOverride: (info["ToloStagingGatewayUrl"] as? String)?.nilIfBlank,
                issuerUrlOverride: (info["ToloStagingIssuerUrl"] as? String)?.nilIfBlank,
                resourceBaseUrlOverride: (info["ToloStagingResourceBaseUrl"] as? String)?.nilIfBlank
            )
        }
        return EnvironmentCatalog.shared.local(
            tenantUrl: "http://test.localhost",
            gatewayUrl: "http://127.0.0.1:8080",
            issuerUrl: "http://auth.tolo.localhost:18080",
            resourceBaseUrl: "https://api.example.com"
        )
    }
}

private extension String {
    var nilIfBlank: String? {
        trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : self
    }
}
