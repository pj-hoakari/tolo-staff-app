import Foundation

/// Firebase settings injected through `Info.plist` values that are filled from
/// `Config.xcconfig` (or `Config.local.xcconfig` / CI).
///
/// Local builds fall back to the Firebase Emulator defaults so developers do
/// not need a real Firebase project. Staging and production builds must
/// override the `TOLO_FIREBASE_*` values.
struct FirebaseEnvironment {
    let projectId: String
    let appId: String
    let apiKey: String
    let senderId: String
    let useEmulator: Bool
    let emulatorHost: String
    let firestorePort: Int
    let authPort: Int

    static func load(bundle: Bundle = .main) -> FirebaseEnvironment {
        let info = bundle.infoDictionary ?? [:]
        let deploymentEnvironmentId = info.toloString("ToloEnvironmentId") ?? "local"
        let isLocal = deploymentEnvironmentId == "local"
        return FirebaseEnvironment(
            projectId: info.toloString("ToloFirebaseProjectId") ?? LocalDefaults.projectId,
            appId: info.toloString("ToloFirebaseAppId") ?? LocalDefaults.appId,
            apiKey: info.toloString("ToloFirebaseApiKey") ?? LocalDefaults.apiKey,
            senderId: info.toloString("ToloFirebaseSenderId") ?? LocalDefaults.senderId,
            useEmulator: info.toloBool("ToloFirebaseUseEmulator") ?? isLocal,
            emulatorHost: info.toloString("ToloFirebaseEmulatorHost") ?? LocalDefaults.emulatorHost,
            firestorePort: info.toloInt("ToloFirebaseFirestorePort") ?? LocalDefaults.firestorePort,
            authPort: info.toloInt("ToloFirebaseAuthPort") ?? LocalDefaults.authPort
        )
    }

    private enum LocalDefaults {
        static let projectId = "demo-tolo"
        static let appId = "1:1234567890:ios:0123456789abcdef"
        static let apiKey = "fake-api-key"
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
