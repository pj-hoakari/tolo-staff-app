import Foundation
import Security
import SharedLogic

struct IOSKeychainAuthVault {
    enum LoadResult {
        case found(AuthTokens)
        case notFound
        case mismatch
        case error(OSStatus)
    }

    private let service = "dev.usbharu.tolostaff.oidc"
    private let account = "tokens"

    func save(_ tokens: AuthTokens, issuerUrl: String, tenantId: String? = nil) throws {
        var object: [String: Any] = [
            "tenantAccessToken": tokens.tenantAccessToken,
            "tenantExpiresAt": tokens.tenantExpiresAtEpochSeconds,
            "subject": tokens.subject,
            "issuerUrl": normalizeIssuer(issuerUrl),
        ]
        if let tenantId = normalizedTenantId(tenantId) {
            object["tenantId"] = tenantId
        }
        if let refreshToken = tokens.refreshToken, !refreshToken.isEmpty {
            object["refreshToken"] = refreshToken
        }
        if let idToken = tokens.idToken, !idToken.isEmpty {
            object["idToken"] = idToken
        }
        let data = try JSONSerialization.data(withJSONObject: object)
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        let attributes: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
        ]
        let updateStatus = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if updateStatus == errSecItemNotFound {
            var addQuery = query
            addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            addQuery[kSecValueData as String] = data
            let addStatus = SecItemAdd(addQuery as CFDictionary, nil)
            guard addStatus == errSecSuccess else {
                throw VaultError.writeFailed(status: addStatus)
            }
        } else if updateStatus != errSecSuccess {
            throw VaultError.writeFailed(status: updateStatus)
        }
    }

    func load(expectedIssuerUrl: String, expectedTenantId: String? = nil) -> LoadResult {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound {
            return .notFound
        }
        guard status == errSecSuccess else {
            return .error(status)
        }
        guard let data = result as? Data,
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let storedIssuer = json["issuerUrl"] as? String else {
            return .error(errSecDecode)
        }
        guard storedIssuer == normalizeIssuer(expectedIssuerUrl) else {
            return .mismatch
        }
        if let expectedTenantId = normalizedTenantId(expectedTenantId) {
            let storedTenantId = normalizedTenantId(json["tenantId"] as? String)
            guard storedTenantId == expectedTenantId else {
                return .mismatch
            }
        }
        guard let tenantToken = json["tenantAccessToken"] as? String,
              !tenantToken.isEmpty,
              let tenantExpiry = (json["tenantExpiresAt"] as? NSNumber)?.int64Value,
              let subject = json["subject"] as? String,
              !subject.isEmpty else {
            return .error(errSecDecode)
        }
        return .found(AuthTokens(
            tenantAccessToken: tenantToken,
            tenantExpiresAtEpochSeconds: tenantExpiry,
            refreshToken: json["refreshToken"] as? String,
            idToken: json["idToken"] as? String,
            subject: subject
        ))
    }

    func delete() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(query as CFDictionary)
    }

    private func normalizeIssuer(_ issuerUrl: String) -> String {
        issuerUrl
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
    }

    private func normalizedTenantId(_ tenantId: String?) -> String? {
        guard let trimmed = tenantId?.trimmingCharacters(in: .whitespacesAndNewlines),
              !trimmed.isEmpty else {
            return nil
        }
        return trimmed
    }

    private enum VaultError: Error {
        case writeFailed(status: OSStatus)
    }
}
