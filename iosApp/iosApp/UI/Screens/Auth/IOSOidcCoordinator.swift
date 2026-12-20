import AppAuth
import AuthenticationServices
import Foundation
import SharedLogic
import UIKit

@MainActor
final class IOSOidcCoordinator: NSObject, ASWebAuthenticationPresentationContextProviding {
    private let repository: AuthRepository
    private let currentUrls: () -> DeploymentUrls?
    private let dpopKeyStore: DpopKeyStore
    private let clientId = "tolo-staff-mobile"
    private let redirectUri = "dev.usbharu.tolostaff:/oauth2redirect"
    private let scopes = ["openid", "profile", "tenant.read", "events.read", "events.operate"]
    private let audience = "backend-api"
    private let vault = IOSKeychainAuthVault()
    private var authorizationFlow: OIDExternalUserAgentSession?
    private var discoveredConfiguration: OIDServiceConfiguration?
    private var discoveredConfigurationIssuer: String?
    private var authorizationIssuerUrl: String?
    private var restoreTask: Task<Void, Never>?

    init(
        repository: AuthRepository = KoinHelper().getAuthRepository(),
        currentUrls: @escaping () -> DeploymentUrls? = { KoinHelper().getCurrentStackUrls() },
        dpopKeyStore: DpopKeyStore = KoinHelper().getDpopKeyStore()
    ) {
        self.repository = repository
        self.currentUrls = currentUrls
        self.dpopKeyStore = dpopKeyStore
        super.init()
    }

    func restore() {
        restoreTask?.cancel()
        restoreTask = nil
        let now = Int64(Date().timeIntervalSince1970)
        guard let urls = currentUrls() else {
            repository.restore(restoredTokens: nil, nowEpochSeconds: now)
            return
        }
        let restored = vault.load(expectedIssuerUrl: urls.issuerUrl)
        if restored == nil {
            vault.delete()
        }
        repository.restore(
            restoredTokens: restored,
            nowEpochSeconds: now
        )
        if let restored,
           restored.tenantExpiresAtEpochSeconds <= now,
           let refreshToken = restored.refreshToken,
           !refreshToken.isEmpty {
            restoreTask = Task { [weak self] in
                await self?.refreshRestoredSession()
            }
        }
    }

    private func refreshRestoredSession() async {
        do {
            _ = try await ensureTenantToken()
        } catch is CancellationError {
            return
        } catch {
            if Task.isCancelled { return }
            repository.fail(failure: .sessionExpired)
        }
    }

    func login(tenantId: String) {
        restoreTask?.cancel()
        restoreTask = nil
        repository.startAuthorization()
        guard let redirect = URL(string: redirectUri) else {
            repository.fail(failure: .configuration)
            return
        }
        guard let urls = currentUrls(), let issuer = URL(string: urls.issuerUrl) else {
            repository.fail(failure: .configuration)
            return
        }
        authorizationIssuerUrl = urls.issuerUrl
        OIDAuthorizationService.discoverConfiguration(forIssuer: issuer) { [weak self] configuration, error in
            Task { @MainActor [weak self] in
                guard let self else { return }
                guard let configuration, error == nil else {
                    repository.fail(failure: .configuration)
                    return
                }
                discoveredConfiguration = configuration
                discoveredConfigurationIssuer = urls.issuerUrl
                let request = OIDAuthorizationRequest(
                    configuration: configuration,
                    clientId: clientId,
                    clientSecret: nil,
                    scopes: scopes,
                    redirectURL: redirect,
                    responseType: OIDResponseTypeCode,
                    additionalParameters: [
                        "audience": audience,
                        "resource": tenantResource(tenantId: tenantId, resourceBaseUrl: urls.resourceBaseUrl),
                    ]
                )
                guard let presenter = Self.presentingViewController() else {
                    repository.fail(failure: .configuration)
                    return
                }
                authorizationFlow = OIDAuthorizationService.present(request, presenting: presenter) { [weak self] response, error in
                    let fallbackCodeVerifier = request.codeVerifier
                    Task { @MainActor [weak self] in
                        self?.completeAuthorization(
                            response: response,
                            fallbackCodeVerifier: fallbackCodeVerifier,
                            error: error
                        )
                    }
                }
            }
        }
    }

    func exchangeEventAccess(tenantId: String, eventId: String) async throws -> String {
        guard let urls = currentUrls() else {
            throw OIDCError.invalidConfiguration
        }
        let tenantToken = try await ensureTenantToken()
        let configuration = try await discoverIfNeeded()
        let response = try await postToken(configuration.tokenEndpoint, parameters: [
            "grant_type": "urn:ietf:params:oauth:grant-type:token-exchange",
            "subject_token": tenantToken,
            "subject_token_type": "urn:ietf:params:oauth:token-type:access_token",
            "client_id": clientId,
            "audience": audience,
            "resource": eventResource(
                tenantId: tenantId,
                eventId: eventId,
                resourceBaseUrl: urls.resourceBaseUrl
            ),
            "scope": "events.read events.operate",
        ])
        guard let token = response["access_token"] as? String else {
            throw OIDCError.invalidResponse
        }
        return token
    }

    func logout() {
        restoreTask?.cancel()
        restoreTask = nil
        vault.delete()
        repository.logout()
    }

    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        Self.presentingViewController()?.view.window ?? ASPresentationAnchor()
    }

    private func completeAuthorization(
        response: OIDAuthorizationResponse?,
        fallbackCodeVerifier: String?,
        error: Error?
    ) {
        guard error == nil,
              let response,
              let code = response.authorizationCode,
              !code.isEmpty else {
            if let error, Self.isUserCanceled(error) {
                repository.fail(failure: .cancelled)
            } else {
                repository.fail(failure: .authorization)
            }
            return
        }
        guard let issuerUrl = authorizationIssuerUrl ?? currentUrls()?.issuerUrl else {
            repository.fail(failure: .configuration)
            return
        }
        let codeVerifier = response.request.codeVerifier ?? fallbackCodeVerifier
        Task { @MainActor [weak self] in
            guard let self else { return }
            do {
                let configuration = try await discoverIfNeeded()
                var parameters = [
                    "grant_type": "authorization_code",
                    "code": code,
                    "redirect_uri": redirectUri,
                    "client_id": clientId,
                ]
                if let codeVerifier, !codeVerifier.isEmpty {
                    parameters["code_verifier"] = codeVerifier
                }
                let tokenResponse = try await postToken(
                    configuration.tokenEndpoint,
                    parameters: parameters
                )
                guard let tenantToken = tokenResponse["access_token"] as? String,
                      !tenantToken.isEmpty else {
                    repository.fail(failure: .authorization)
                    return
                }
                guard let subject = Self.subject(from: tokenResponse["id_token"] as? String ?? tenantToken) else {
                    repository.fail(failure: .authorization)
                    return
                }
                let now = Int64(Date().timeIntervalSince1970)
                let expiresIn = (tokenResponse["expires_in"] as? NSNumber)?.int64Value ?? 900
                let tokens = AuthTokens(
                    tenantAccessToken: tenantToken,
                    tenantExpiresAtEpochSeconds: now + expiresIn,
                    refreshToken: tokenResponse["refresh_token"] as? String,
                    idToken: tokenResponse["id_token"] as? String,
                    subject: subject
                )
                do {
                    try vault.save(tokens, issuerUrl: issuerUrl)
                } catch {
                    repository.fail(failure: .sessionExpired)
                    return
                }
                repository.authenticate(newTokens: tokens)
            } catch {
                if Task.isCancelled { return }
                repository.fail(failure: .authorization)
            }
        }
    }

    private func ensureTenantToken() async throws -> String {
        if let token = repository.validTenantAccessToken(nowEpochSeconds: Int64(Date().timeIntervalSince1970), leewaySeconds: 30) {
            return token
        }
        guard let tokens = repository.currentTokens(), let refreshToken = tokens.refreshToken else {
            repository.fail(failure: .sessionExpired)
            throw OIDCError.sessionExpired
        }
        let configuration = try await discoverIfNeeded()
        let response: [String: Any]
        do {
            response = try await postToken(configuration.tokenEndpoint, parameters: [
                "grant_type": "refresh_token",
                "refresh_token": refreshToken,
                "client_id": clientId,
            ])
        } catch {
            if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                throw CancellationError()
            }
            repository.fail(failure: .sessionExpired)
            throw error
        }
        guard let tenantToken = response["access_token"] as? String else {
            repository.fail(failure: .sessionExpired)
            throw OIDCError.invalidResponse
        }
        let now = Int64(Date().timeIntervalSince1970)
        let refreshed = AuthTokens(
            tenantAccessToken: tenantToken,
            tenantExpiresAtEpochSeconds: now + Int64(response["expires_in"] as? Int ?? 900),
            refreshToken: response["refresh_token"] as? String ?? refreshToken,
            idToken: response["id_token"] as? String ?? tokens.idToken,
            subject: tokens.subject
        )
        guard let issuerUrl = currentUrls()?.issuerUrl else {
            repository.fail(failure: .sessionExpired)
            throw OIDCError.invalidConfiguration
        }
        do {
            try vault.save(refreshed, issuerUrl: issuerUrl)
        } catch {
            repository.fail(failure: .sessionExpired)
            throw error
        }
        repository.updateTokens(newTokens: refreshed)
        return refreshed.tenantAccessToken
    }

    private func discoverIfNeeded() async throws -> OIDServiceConfiguration {
        guard let urls = currentUrls(), let issuer = URL(string: urls.issuerUrl) else {
            throw OIDCError.invalidConfiguration
        }
        if let discoveredConfiguration, discoveredConfigurationIssuer == urls.issuerUrl {
            return discoveredConfiguration
        }
        return try await withCheckedThrowingContinuation { continuation in
            OIDAuthorizationService.discoverConfiguration(forIssuer: issuer) { [weak self] configuration, error in
                if let configuration {
                    Task { @MainActor [weak self] in
                        self?.discoveredConfiguration = configuration
                        self?.discoveredConfigurationIssuer = urls.issuerUrl
                    }
                    continuation.resume(returning: configuration)
                } else {
                    continuation.resume(throwing: error ?? OIDCError.invalidConfiguration)
                }
            }
        }
    }

    private func postToken(_ endpoint: URL, parameters: [String: String]) async throws -> [String: Any] {
        var request = URLRequest(url: endpoint)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.setValue(
            dpopKeyStore.proof(method: "POST", url: endpoint.absoluteString, accessToken: nil, nonce: nil),
            forHTTPHeaderField: "DPoP"
        )
        request.httpBody = parameters.map { key, value in
            "\(key.urlFormEncoded)=\(value.urlFormEncoded)"
        }.sorted().joined(separator: "&").data(using: .utf8)
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, 200..<300 ~= http.statusCode,
              let object = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw OIDCError.invalidResponse
        }
        return object
    }

    private func tenantResource(tenantId: String, resourceBaseUrl: String) -> String {
        "\(resourceBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/")))/tenants/\(tenantId)"
    }

    private func eventResource(tenantId: String, eventId: String, resourceBaseUrl: String) -> String {
        "\(tenantResource(tenantId: tenantId, resourceBaseUrl: resourceBaseUrl))/events/\(eventId)"
    }

    private static func isUserCanceled(_ error: Error) -> Bool {
        let nsError = error as NSError
        return nsError.domain == OIDGeneralErrorDomain &&
            nsError.code == OIDErrorCode.userCanceledAuthorizationFlow.rawValue
    }

    private static func subject(from jwt: String) -> String? {
        let segments = jwt.split(separator: ".")
        guard segments.count > 1 else { return nil }
        var payload = String(segments[1]).replacing("-", with: "+").replacing("_", with: "/")
        payload += String(repeating: "=", count: (4 - payload.count % 4) % 4)
        guard let data = Data(base64Encoded: payload),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        return json["sub"] as? String
    }

    private static func presentingViewController() -> UIViewController? {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        var controller = scene?.keyWindow?.rootViewController
        while let presented = controller?.presentedViewController {
            controller = presented
        }
        return controller
    }

    private enum OIDCError: Error {
        case invalidConfiguration
        case invalidResponse
        case sessionExpired
    }
}

private extension String {
    var urlFormEncoded: String {
        addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed.subtracting(CharacterSet(charactersIn: "+&="))) ?? self
    }
}
