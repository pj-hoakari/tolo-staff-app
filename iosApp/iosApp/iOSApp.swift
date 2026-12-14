import SwiftUI
import SharedLogic

@main
struct iOSApp: App {
    init() {
        let processEnvironment = ProcessInfo.processInfo.environment
        KoinInitializer.shared.start(
            scope: OperationsScope(
                eventId: processEnvironment["TOLO_EVENT_ID"] ?? "",
                eventName: "",
                tenantId: processEnvironment["TOLO_TENANT_ID"] ?? "",
                tenantAccessToken: processEnvironment["TOLO_TENANT_ACCESS_TOKEN"] ?? "",
                accessToken: processEnvironment["TOLO_ACCESS_TOKEN"] ?? ""
            ),
            environment: Self.deploymentEnvironment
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
