import FirebaseAuth
import FirebaseCore
import FirebaseFirestore
import Foundation
import os

/// Initializes Firebase exactly once before Koin starts.
///
/// The Firestore emulator requires an explicit host and `isSSLEnabled = false`
/// on some SDK/Xcode combinations; setting both avoids the SSL handshake
/// failure when the app connects to the local emulator.
@MainActor
enum FirebaseBootstrap {
    private static let logger = Logger(
        subsystem: Bundle.main.bundleIdentifier ?? "ToloStaff",
        category: "FirebaseBootstrap"
    )
    private static var isConfigured = false

    static func configure() {
        guard !isConfigured else {
            logger.debug("Firebase is already configured")
            return
        }

        let environment: FirebaseEnvironment
        do {
            environment = try FirebaseEnvironment.load()
        } catch {
            logger.error("Invalid Firebase configuration: \(error.localizedDescription, privacy: .public)")
            #if DEBUG
            return
            #else
            preconditionFailure("Invalid Firebase configuration: \(error.localizedDescription)")
            #endif
        }

        let options = FirebaseOptions(
            googleAppID: environment.appId,
            gcmSenderID: environment.senderId
        )
        options.projectID = environment.projectId
        options.apiKey = environment.apiKey
        FirebaseApp.configure(options: options)
        isConfigured = true

        #if DEBUG
        if environment.useEmulator {
            Auth.auth().useEmulator(withHost: environment.emulatorHost, port: environment.authPort)

            let settings = Firestore.firestore().settings
            settings.host = "\(environment.emulatorHost):\(environment.firestorePort)"
            settings.isSSLEnabled = false
            Firestore.firestore().settings = settings

            logger.info(
                "Configured Firebase emulators: projectId=\(environment.projectId, privacy: .public), host=\(environment.emulatorHost, privacy: .public), firestorePort=\(environment.firestorePort), authPort=\(environment.authPort)"
            )
            return
        }
        #endif

        logger.info("Configured Firebase: projectId=\(environment.projectId, privacy: .public)")
    }
}
