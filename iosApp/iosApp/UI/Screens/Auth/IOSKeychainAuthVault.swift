import Foundation
import Security
import SharedLogic

struct IOSKeychainAuthVault {
    private let service = "dev.usbharu.tolostaff.oidc"
    private let account = "tokens"

    func save(_ tokens: AuthTokens, issuerUrl: String) throws {
        var object: [String: Any] = [
            "tenantAccessToken": tokens.tenantAccessToken,
            "tenantExpiresAt": tokens.tenantExpiresAtEpochSeconds,
            "subject": tokens.subject,
            "issuerUrl": issuerUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/")),
        ]
        if let refreshToken = tokens.refreshToken, !refreshToken.isEmpty {
            object["refreshToken"] = refreshToken
        }
        if let idToken = tokens.idToken, !idToken.isEmpty {
            object["idToken"] = idToken
        }
        let data = try JSONSerialization.data(withJSONObject: object)
        delete()
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            kSecValueData as String: data,
        ]
        guard SecItemAdd(query as CFDictionary, nil) == errSecSuccess else {
            throw VaultError.writeFailed
        }
    }

    func load(expectedIssuerUrl: String) -> AuthTokens? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data,
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let storedIssuer = json["issuerUrl"] as? String,
              storedIssuer == expectedIssuerUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/")),
              let tenantToken = json["tenantAccessToken"] as? String,
              let tenantExpiry = (json["tenantExpiresAt"] as? NSNumber)?.int64Value,
              let subject = json["subject"] as? String else { return nil }
        return AuthTokens(
            tenantAccessToken: tenantToken,
            tenantExpiresAtEpochSeconds: tenantExpiry,
            refreshToken: json["refreshToken"] as? String,
            idToken: json["idToken"] as? String,
            subject: subject
        )
    }

    func delete() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(query as CFDictionary)
    }

    private enum VaultError: Error {
        case writeFailed
    }
}
