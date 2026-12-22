import AppAuth
import FirebaseAuth
import Foundation
import SharedLogic
import UIKit

@MainActor
final class IOSOidcCoordinator: NSObject {
    private let repository: AuthRepository
    private let currentUrls: () -> DeploymentUrls?
    private let dpopKeyStore: DpopKeyStore
    private let deviceTokenRegistrar: DeviceTokenRegistrar
    private let clientId = "tolo-staff-mobile"
    private let redirectUri = "dev.usbharu.tolostaff:/oauth2redirect"
    private let scopes = ["openid", "profile", "tenant.read", "events.read", "events.operate"]
    private let audience = "backend-api"
    private let clockSkewSeconds: Int64 = 300
    private let vault = IOSKeychainAuthVault()
    private var authorizationFlow: OIDExternalUserAgentSession?
    private var authorizationGeneration = 0
    private var discoveredConfiguration: OIDServiceConfiguration?
    private var discoveredConfigurationIssuer: String?
    private var authorizationIssuerUrl: String?
    private var activeTenantId: String?
    private var restoreTask: Task<Void, Never>?
    private var inFlightRefreshTask: Task<String, Error>?
    private lazy var tokenURLSession: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.httpShouldSetCookies = false
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        return URLSession(
            configuration: configuration,
            delegate: NoRedirectSessionDelegate(),
            delegateQueue: nil
        )
    }()

    init(
        repository: AuthRepository = KoinHelper().getAuthRepository(),
        currentUrls: @escaping () -> DeploymentUrls? = { KoinHelper().getCurrentStackUrls() },
        dpopKeyStore: DpopKeyStore = KoinHelper().getDpopKeyStore(),
        deviceTokenRegistrar: DeviceTokenRegistrar = KoinHelper().getDeviceTokenRegistrar()
    ) {
        self.repository = repository
        self.currentUrls = currentUrls
        self.dpopKeyStore = dpopKeyStore
        self.deviceTokenRegistrar = deviceTokenRegistrar
        super.init()
    }

    func restore(tenantId: String? = nil) {
        if let normalizedTenantId = Self.nonBlankString(tenantId) {
            activeTenantId = normalizedTenantId
        }
        restoreTask?.cancel()
        restoreTask = nil
        let now = Int64(Date().timeIntervalSince1970)
        guard let urls = currentUrls() else {
            repository.restore(restoredTokens: nil, nowEpochSeconds: now)
            return
        }
        let restored: AuthTokens?
        switch vault.load(expectedIssuerUrl: urls.issuerUrl, expectedTenantId: activeTenantId) {
        case .found(let tokens):
            restored = tokens
        case .notFound:
            restored = nil
        case .mismatch:
            vault.delete()
            restored = nil
        case .error:
            restored = nil
        }
        repository.restore(
            restoredTokens: restored,
            nowEpochSeconds: now
        )
        if let restored,
           restored.tenantExpiresAtEpochSeconds <= now,
           Self.nonBlankString(restored.refreshToken) != nil,
           activeTenantId != nil {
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
            // ensureTenantToken reports the appropriate failure without
            // destroying valid tokens on transient network errors.
        }
    }

    func login(tenantId: String) {
        guard let tenantId = Self.nonBlankString(tenantId) else {
            repository.fail(failure: .configuration)
            return
        }
        activeTenantId = tenantId
        restoreTask?.cancel()
        restoreTask = nil
        inFlightRefreshTask?.cancel()
        inFlightRefreshTask = nil
        authorizationGeneration += 1
        let generation = authorizationGeneration
        let previousFlow = authorizationFlow
        authorizationFlow = nil
        previousFlow?.cancel()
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
                guard let self, self.authorizationGeneration == generation else { return }
                guard let configuration, error == nil else {
                    self.repository.fail(failure: .configuration)
                    return
                }
                self.discoveredConfiguration = configuration
                self.discoveredConfigurationIssuer = urls.issuerUrl
                let request = OIDAuthorizationRequest(
                    configuration: configuration,
                    clientId: self.clientId,
                    clientSecret: nil,
                    scopes: self.scopes,
                    redirectURL: redirect,
                    responseType: OIDResponseTypeCode,
                    additionalParameters: [
                        "audience": self.audience,
                        "resource": self.tenantResource(tenantId: tenantId, resourceBaseUrl: urls.resourceBaseUrl),
                    ]
                )
                guard let presenter = Self.presentingViewController() else {
                    self.repository.fail(failure: .configuration)
                    return
                }
                let flow = OIDAuthorizationService.present(request, presenting: presenter) { [weak self] response, error in
                    let fallbackCodeVerifier = request.codeVerifier
                    Task { @MainActor [weak self] in
                        guard let self,
                              self.authorizationGeneration == generation,
                              self.authorizationFlow != nil else { return }
                        self.completeAuthorization(
                            response: response,
                            fallbackCodeVerifier: fallbackCodeVerifier,
                            error: error
                        )
                    }
                }
                self.authorizationFlow = flow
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
        guard let token = Self.nonBlankString(response["access_token"] as? String) else {
            throw OIDCError.invalidResponse
        }
        return token
    }

    func logout() {
        authorizationGeneration += 1
        let flow = authorizationFlow
        authorizationFlow = nil
        flow?.cancel()
        restoreTask?.cancel()
        restoreTask = nil
        inFlightRefreshTask?.cancel()
        inFlightRefreshTask = nil
        activeTenantId = nil
        deviceTokenRegistrar.unregister()
        vault.delete()
        dpopKeyStore.reset()
        try? Auth.auth().signOut()
        repository.logout()
    }

    private func completeAuthorization(
        response: OIDAuthorizationResponse?,
        fallbackCodeVerifier: String?,
        error: Error?
    ) {
        authorizationFlow = nil
        guard error == nil,
              let response,
              let code = Self.nonBlankString(response.authorizationCode) else {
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
        guard let codeVerifier = Self.nonBlankString(response.request.codeVerifier ?? fallbackCodeVerifier) else {
            repository.fail(failure: .authorization)
            return
        }
        let tokenEndpoint = response.request.configuration.tokenEndpoint
        Task { @MainActor [weak self] in
            guard let self else { return }
            do {
                let tokenResponse = try await self.postToken(tokenEndpoint, parameters: [
                    "grant_type": "authorization_code",
                    "code": code,
                    "redirect_uri": self.redirectUri,
                    "client_id": self.clientId,
                    "code_verifier": codeVerifier,
                ])
                guard let tenantToken = Self.nonBlankString(tokenResponse["access_token"] as? String) else {
                    self.repository.fail(failure: .authorization)
                    return
                }
                let now = Int64(Date().timeIntervalSince1970)
                let requiresIdToken = self.scopes.contains("openid")
                let idToken = Self.nonBlankString(tokenResponse["id_token"] as? String)
                let idClaims: [String: Any]?
                if requiresIdToken {
                    guard let idToken,
                          let claims = Self.jwtClaims(from: idToken),
                          Self.validateIDTokenClaims(
                              claims,
                              expectedIssuer: issuerUrl,
                              expectedClientId: self.clientId,
                              expectedNonce: Self.nonBlankString(response.request.nonce),
                              now: now,
                              clockSkewSeconds: self.clockSkewSeconds
                          ) else {
                        self.repository.fail(failure: .authorization)
                        return
                    }
                    idClaims = claims
                } else {
                    idClaims = idToken.flatMap(Self.jwtClaims(from:))
                }
                guard let subject = Self.nonBlankString(idClaims?["sub"] as? String)
                        ?? (requiresIdToken ? nil : Self.subject(from: tenantToken)) else {
                    self.repository.fail(failure: .authorization)
                    return
                }
                let tokens = AuthTokens(
                    tenantAccessToken: tenantToken,
                    tenantExpiresAtEpochSeconds: now + Self.expiresIn(from: tokenResponse),
                    refreshToken: Self.nonBlankString(tokenResponse["refresh_token"] as? String),
                    idToken: idToken,
                    subject: subject
                )
                do {
                    try self.vault.save(tokens, issuerUrl: issuerUrl, tenantId: self.activeTenantId)
                } catch {
                    self.repository.fail(failure: .sessionExpired)
                    return
                }
                self.repository.authenticate(newTokens: tokens)
            } catch {
                if Task.isCancelled { return }
                if Self.isTransientNetworkError(error) {
                    self.repository.fail(failure: .network)
                } else {
                    self.repository.fail(failure: .authorization)
                }
            }
        }
    }

    private func ensureTenantToken() async throws -> String {
        if let token = repository.validTenantAccessToken(nowEpochSeconds: Int64(Date().timeIntervalSince1970), leewaySeconds: 30) {
            return token
        }
        if let inFlightRefreshTask {
            return try await inFlightRefreshTask.value
        }
        let task = Task { @MainActor [weak self] () throws -> String in
            guard let self else { throw OIDCError.sessionExpired }
            defer { self.inFlightRefreshTask = nil }
            return try await self.refreshTenantToken()
        }
        inFlightRefreshTask = task
        return try await task.value
    }

    private func refreshTenantToken() async throws -> String {
        guard let tokens = repository.currentTokens(),
              let refreshToken = Self.nonBlankString(tokens.refreshToken) else {
            repository.fail(failure: .sessionExpired)
            throw OIDCError.sessionExpired
        }
        let configuration: OIDServiceConfiguration
        do {
            configuration = try await discoverIfNeeded()
        } catch {
            if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                throw CancellationError()
            }
            if Self.isTransientNetworkError(error) {
                repository.fail(failure: .network)
            } else {
                repository.fail(failure: .configuration)
            }
            throw error
        }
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
            if Self.isTransientNetworkError(error) {
                repository.fail(failure: .network)
            } else {
                repository.fail(failure: .sessionExpired)
            }
            throw error
        }
        if Task.isCancelled {
            throw CancellationError()
        }
        guard let tenantToken = Self.nonBlankString(response["access_token"] as? String) else {
            repository.fail(failure: .sessionExpired)
            throw OIDCError.invalidResponse
        }
        let refreshedIdToken = Self.nonBlankString(response["id_token"] as? String)
        if let refreshedIdToken {
            guard let refreshedSubject = Self.subject(from: refreshedIdToken),
                  refreshedSubject == tokens.subject else {
                repository.fail(failure: .sessionExpired)
                throw OIDCError.invalidResponse
            }
        }
        let now = Int64(Date().timeIntervalSince1970)
        let refreshed = AuthTokens(
            tenantAccessToken: tenantToken,
            tenantExpiresAtEpochSeconds: now + Self.expiresIn(from: response),
            refreshToken: Self.nonBlankString(response["refresh_token"] as? String) ?? refreshToken,
            idToken: refreshedIdToken ?? tokens.idToken,
            subject: tokens.subject
        )
        guard let issuerUrl = currentUrls()?.issuerUrl else {
            repository.fail(failure: .sessionExpired)
            throw OIDCError.invalidConfiguration
        }
        do {
            try vault.save(refreshed, issuerUrl: issuerUrl, tenantId: activeTenantId)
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
        let (data, response) = try await tokenURLSession.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw OIDCError.invalidResponse
        }
        guard 200..<300 ~= http.statusCode else {
            throw OIDCError.tokenEndpoint(statusCode: http.statusCode)
        }
        guard let object = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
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

    private static func isTransientNetworkError(_ error: Error) -> Bool {
        if let urlError = error as? URLError {
            switch urlError.code {
            case .cancelled, .badURL, .unsupportedURL:
                return false
            default:
                return true
            }
        }
        if case OIDCError.tokenEndpoint(let statusCode) = error {
            return statusCode == 429 || (500..<600).contains(statusCode)
        }
        return false
    }

    private static func validateIDTokenClaims(
        _ claims: [String: Any],
        expectedIssuer: String,
        expectedClientId: String,
        expectedNonce: String?,
        now: Int64,
        clockSkewSeconds: Int64
    ) -> Bool {
        guard let issuer = nonBlankString(claims["iss"] as? String),
              normalizeIssuer(issuer) == normalizeIssuer(expectedIssuer) else {
            return false
        }
        let audiences: [String]
        if let audience = claims["aud"] as? String {
            audiences = [audience]
        } else if let audience = claims["aud"] as? [String] {
            audiences = audience
        } else if let audience = claims["aud"] as? [Any] {
            audiences = audience.compactMap { $0 as? String }
        } else {
            return false
        }
        guard audiences.contains(expectedClientId) else {
            return false
        }
        if let expectedNonce {
            guard let nonce = nonBlankString(claims["nonce"] as? String),
                  nonce == expectedNonce else {
                return false
            }
        }
        guard let expiresAt = (claims["exp"] as? NSNumber)?.int64Value,
              expiresAt > now else {
            return false
        }
        guard let issuedAt = (claims["iat"] as? NSNumber)?.int64Value,
              issuedAt <= now + clockSkewSeconds,
              issuedAt >= now - clockSkewSeconds else {
            return false
        }
        guard nonBlankString(claims["sub"] as? String) != nil else {
            return false
        }
        return true
    }

    private static func expiresIn(from response: [String: Any]) -> Int64 {
        (response["expires_in"] as? NSNumber)?.int64Value ?? 900
    }

    private static func nonBlankString(_ value: String?) -> String? {
        guard let trimmed = value?.trimmingCharacters(in: .whitespacesAndNewlines),
              !trimmed.isEmpty else {
            return nil
        }
        return trimmed
    }

    private static func normalizeIssuer(_ value: String) -> String {
        value
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
    }

    private static func jwtClaims(from jwt: String) -> [String: Any]? {
        let segments = jwt.split(separator: ".")
        guard segments.count > 1 else { return nil }
        var payload = String(segments[1]).replacing("-", with: "+").replacing("_", with: "/")
        payload += String(repeating: "=", count: (4 - payload.count % 4) % 4)
        guard let data = Data(base64Encoded: payload),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        return json
    }

    private static func subject(from jwt: String) -> String? {
        nonBlankString(jwtClaims(from: jwt)?["sub"] as? String)
    }

    private static func presentingViewController() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first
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
        case tokenEndpoint(statusCode: Int)
    }
}

private final class NoRedirectSessionDelegate: NSObject, URLSessionTaskDelegate {
    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest,
        completionHandler: @escaping (URLRequest?) -> Void
    ) {
        completionHandler(nil)
    }
}

private extension String {
    var urlFormEncoded: String {
        var allowed = CharacterSet()
        allowed.insert(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
        return addingPercentEncoding(withAllowedCharacters: allowed) ?? self
    }
}
