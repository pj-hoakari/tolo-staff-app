import Foundation

/// Firebase settings injected through `Info.plist` values that are filled from
/// `Config.xcconfig` (or `Config.local.xcconfig` / CI).
///
/// Debug local builds fall back to the Firebase Emulator defaults so developers
/// do not need a real Firebase project. Release and non-local builds must
/// provide the `TOLO_FIREBASE_*` values.
struct FirebaseEnvironment {
    let projectId: String
    let appId: String
    let apiKey: String
    let senderId: String
    let useEmulator: Bool
    let emulatorHost: String
    let firestorePort: Int
    let authPort: Int

    enum LoadError: LocalizedError, CustomStringConvertible {
        case missingRequiredFields(environmentId: String, fields: [String])

        var errorDescription: String? { description }

        var description: String {
            switch self {
            case let .missingRequiredFields(environmentId, fields):
                return "Missing required Firebase configuration for environment '\(environmentId)': \(fields.joined(separator: ", "))"
            }
        }
    }

    static func load(bundle: Bundle = .main) throws -> FirebaseEnvironment {
        let info = bundle.infoDictionary ?? [:]
        let deploymentEnvironmentId = info.toloString("ToloEnvironmentId") ?? "local"
        let isLocal = deploymentEnvironmentId == "local"

        #if DEBUG
        let allowsLocalDefaults = isLocal
        #else
        let allowsLocalDefaults = false
        #endif

        let projectId = info.toloString("ToloFirebaseProjectId")
        let appId = info.toloString("ToloFirebaseAppId")
        let apiKey = info.toloString("ToloFirebaseApiKey")
        let senderId = info.toloString("ToloFirebaseSenderId")

        var missingFields: [String] = []
        if projectId == nil { missingFields.append("TOLO_FIREBASE_PROJECT_ID") }
        if appId == nil { missingFields.append("TOLO_FIREBASE_APP_ID") }
        if apiKey == nil { missingFields.append("TOLO_FIREBASE_API_KEY") }
        if senderId == nil { missingFields.append("TOLO_FIREBASE_SENDER_ID") }

        if !allowsLocalDefaults && !missingFields.isEmpty {
            throw LoadError.missingRequiredFields(
                environmentId: deploymentEnvironmentId,
                fields: missingFields
            )
        }

        let configuredUseEmulator = info.toloBool("ToloFirebaseUseEmulator") ?? isLocal
        return FirebaseEnvironment(
            projectId: projectId ?? LocalDefaults.projectId,
            appId: appId ?? LocalDefaults.appId,
            apiKey: apiKey ?? LocalDefaults.apiKey,
            senderId: senderId ?? LocalDefaults.senderId,
            useEmulator: allowsLocalDefaults ? configuredUseEmulator : false,
            emulatorHost: info.toloString("ToloFirebaseEmulatorHost") ?? LocalDefaults.emulatorHost,
            firestorePort: info.toloInt("ToloFirebaseFirestorePort") ?? LocalDefaults.firestorePort,
            authPort: info.toloInt("ToloFirebaseAuthPort") ?? LocalDefaults.authPort
        )
    }

    private enum LocalDefaults {
        static let projectId = "demo-tolo"
        static let appId = "1:1234567890:ios:0123456789abcdef"
        static let apiKey = "A-fake-api-key-for-local-emulators-only"
        static let senderId = "1234567890"
        static let emulatorHost = "127.0.0.1"
        static let firestorePort = 8081
        static let authPort = 9099
    }
}

private extension Dictionary where Key == String, Value == Any {
    func toloString(_ key: String) -> String? {
        guard let value = self[key] as? String else { return nil }
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    func toloBool(_ key: String) -> Bool? {
        guard let raw = toloString(key)?.lowercased() else { return nil }
        switch raw {
        case "yes", "true", "1": return true
        case "no", "false", "0": return false
        default: return nil
        }
    }

    func toloInt(_ key: String) -> Int? {
        toloString(key).flatMap(Int.init)
    }
}
