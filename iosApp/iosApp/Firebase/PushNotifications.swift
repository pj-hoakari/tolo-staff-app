import FirebaseCore
import FirebaseMessaging
import SharedLogic
import UIKit
import UserNotifications
import os

private let logger = Logger(
    subsystem: Bundle.main.bundleIdentifier ?? "ToloStaff",
    category: "PushNotifications"
)

final class PushNotificationAppDelegate: NSObject, UIApplicationDelegate, MessagingDelegate {
    private var apnsToken: Data?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        if FirebaseApp.app() != nil {
            Messaging.messaging().delegate = self
        }
        return true
    }

    func application(
        _ application: UIApplication,
        didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data
    ) {
        guard FirebaseApp.app() != nil else { return }
        Messaging.messaging().apnsToken = deviceToken
        guard apnsToken != deviceToken else { return }
        apnsToken = deviceToken
        KoinHelper().getDeviceTokenRegistrar().onTokenRefreshed()
    }

    func application(
        _ application: UIApplication,
        didFailToRegisterForRemoteNotificationsWithError error: Error
    ) {
        logger.warning("Failed to register for remote notifications: \(error.localizedDescription, privacy: .public)")
    }

    nonisolated func messaging(_ messaging: Messaging, didReceiveRegistrationToken fcmToken: String?) {
        guard fcmToken != nil else { return }
        KoinHelper().getDeviceTokenRegistrar().onTokenRefreshed()
    }

    static func requestAuthorization() async {
        do {
            let granted = try await UNUserNotificationCenter.current()
                .requestAuthorization(options: [.alert, .sound])
            logger.info("Notification authorization: granted=\(granted)")
        } catch {
            logger.warning("Failed to request notification authorization: \(error.localizedDescription, privacy: .public)")
        }
    }
}

final class FirebasePushTokenProvider: PushTokenProvider {
    private struct FirebaseNotConfigured: Error {}

    private static let pendingDeletionKey = "tolo.staff.fcmTokenPendingDeletion"

    func __token() async throws -> String {
        let messaging = try configuredMessaging()
        await UIApplication.shared.registerForRemoteNotifications()
        try await deletePendingToken(messaging)
        return try await messaging.token()
    }

    func __deleteToken() async throws {
        await UIApplication.shared.unregisterForRemoteNotifications()
        let messaging = try configuredMessaging()
        if messaging.fcmToken != nil {
            UserDefaults.standard.set(true, forKey: Self.pendingDeletionKey)
        }
        try await deletePendingToken(messaging)
    }

    private func deletePendingToken(_ messaging: Messaging) async throws {
        guard UserDefaults.standard.bool(forKey: Self.pendingDeletionKey) else { return }
        try await messaging.deleteToken()
        UserDefaults.standard.removeObject(forKey: Self.pendingDeletionKey)
    }

    private func configuredMessaging() throws -> Messaging {
        guard FirebaseApp.app() != nil else { throw FirebaseNotConfigured() }
        return Messaging.messaging()
    }
}
