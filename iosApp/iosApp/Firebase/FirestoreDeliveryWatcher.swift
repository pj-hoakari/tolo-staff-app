import FirebaseAuth
import FirebaseFirestore
import Foundation
import SharedLogic
import os

/// Keeps a Firestore snapshot listener on
/// `deliveryNotifications/{eventId}.latestDeliveryId` alive while an event is
/// selected.
///
/// The Firebase custom token and the event access token are both short-lived,
/// so the watcher reissues them, signs in again and recreates the listener
/// before either expires. Tokens are never written to the log.
@MainActor
final class FirestoreDeliveryWatcher {
    typealias EventAccessRefresher = @MainActor (_ tenantId: String, _ eventId: String) async throws -> String

    private static let collectionName = "deliveryNotifications"
    private static let latestDeliveryIdField = "latestDeliveryId"
    private static let refreshLeeway: TimeInterval = 60
    private static let minimumRefreshDelay: TimeInterval = 5
    private static let defaultEventAccessLifetime: TimeInterval = 15 * 60
    private static let initialRetryDelay: TimeInterval = 1
    private static let maximumRetryDelay: TimeInterval = 30

    private let tokenIssuer: FirestoreTokenIssuer
    private let notifier: FirestoreOperationsChangeNotifier
    private let operationsSession: OperationsSession
    private let connectionReporter: ConnectionStateReporter
    private let logger = Logger(
        subsystem: Bundle.main.bundleIdentifier ?? "ToloStaff",
        category: "FirestoreDeliveryWatcher"
    )

    private var runTask: Task<Void, Never>?
    private var listener: ListenerRegistration?
    private var eventAccessExpiresAt: Date?
    private var activeEventId: String?
    private var isAppActive = false
    private var isListenerConnected = false
    private var reportedDesiredConnectionState: Bool?
    private var connectionReportSequence = 0
    private var connectionReportTask: Task<Void, Never>?

    init(
        tokenIssuer: FirestoreTokenIssuer = KoinHelper().getFirestoreTokenIssuer(),
        notifier: FirestoreOperationsChangeNotifier = KoinHelper().getFirestoreOperationsChangeNotifier(),
        operationsSession: OperationsSession = KoinHelper().getOperationsSession(),
        connectionReporter: ConnectionStateReporter = KoinHelper().getConnectionStateReporter()
    ) {
        self.tokenIssuer = tokenIssuer
        self.notifier = notifier
        self.operationsSession = operationsSession
        self.connectionReporter = connectionReporter
    }

    func setAppActive(_ isActive: Bool) {
        guard isAppActive != isActive else { return }
        isAppActive = isActive
        updateReportedConnectionState()
    }

    func start(
        eventId: String,
        tenantId: String,
        refreshEventAccess: @escaping EventAccessRefresher
    ) {
        let eventId = eventId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !eventId.isEmpty else {
            stop()
            return
        }
        if activeEventId == eventId, runTask != nil {
            return
        }

        stop()
        activeEventId = eventId
        runTask = Task { [weak self] in
            guard let self else { return }
            await self.runLoop(
                eventId: eventId,
                tenantId: tenantId,
                refreshEventAccess: refreshEventAccess
            )
        }
        logger.info("Started Firestore delivery watcher: eventId=\(eventId, privacy: .public)")
    }

    func stop() {
        if let activeEventId {
            logger.info("Stopping Firestore delivery watcher: eventId=\(activeEventId, privacy: .public)")
        }
        runTask?.cancel()
        runTask = nil
        listener?.remove()
        listener = nil
        eventAccessExpiresAt = nil
        if activeEventId != nil {
            notifier.onDisconnected()
        }
        activeEventId = nil
        isListenerConnected = false
        updateReportedConnectionState()
    }

    deinit {
        runTask?.cancel()
        listener?.remove()
    }

    private func runLoop(
        eventId: String,
        tenantId: String,
        refreshEventAccess: @escaping EventAccessRefresher
    ) async {
        var retryDelay = Self.initialRetryDelay

        while !Task.isCancelled {
            do {
                try await connectOnce(
                    eventId: eventId,
                    tenantId: tenantId,
                    refreshEventAccess: refreshEventAccess
                )
                retryDelay = Self.initialRetryDelay
            } catch is CancellationError {
                break
            } catch {
                guard !Task.isCancelled else { break }
                notifier.onDisconnected()
                setListenerConnected(false)
                logger.warning(
                    "Firestore delivery watcher failed: eventId=\(eventId, privacy: .public), retryIn=\(retryDelay)s, error=\(error.localizedDescription, privacy: .public)"
                )
                try? await Task.sleep(for: .seconds(retryDelay))
                retryDelay = min(retryDelay * 2, Self.maximumRetryDelay)
            }
        }

        listener?.remove()
        listener = nil
    }

    private func connectOnce(
        eventId: String,
        tenantId: String,
        refreshEventAccess: @escaping EventAccessRefresher
    ) async throws {
        try Task.checkCancellation()

        if eventAccessExpiresAt == nil {
            eventAccessExpiresAt = Self.expiration(
                ofJWT: operationsSession.current.accessToken
            )
        }
        if needsEventAccessRefresh {
            let token = try await refreshEventAccess(tenantId, eventId)
            try Task.checkCancellation()
            operationsSession.updateEventAccessToken(token: token)
            eventAccessExpiresAt = Self.expiration(ofJWT: token)
                ?? Date().addingTimeInterval(Self.defaultEventAccessLifetime)
            logger.info(
                "Refreshed event access for Firestore: eventId=\(eventId, privacy: .public), expiresAt=\(self.eventAccessExpiresAt?.description ?? "unknown", privacy: .public)"
            )
        }

        let token = try await tokenIssuer.issue(eventId: eventId)
        try Task.checkCancellation()
        try await signIn(withCustomToken: token.customToken)

        let firestoreExpiry = Date(
            timeIntervalSince1970: TimeInterval(token.expiresAtEpochSeconds)
        )
        let refreshAt = min(firestoreExpiry, eventAccessExpiresAt ?? firestoreExpiry)
            .addingTimeInterval(-Self.refreshLeeway)
        let refreshDelay = max(
            refreshAt.timeIntervalSinceNow,
            Self.minimumRefreshDelay
        )

        logger.info(
            "Listening for delivery notifications: eventId=\(eventId, privacy: .public), refreshIn=\(Int(refreshDelay))s"
        )

        let (signals, continuation) = AsyncStream<Void>.makeStream()
        var connected = false
        listener?.remove()
        listener = Firestore.firestore()
            .collection(Self.collectionName)
            .document(eventId)
            .addSnapshotListener { [weak self] snapshot, error in
                Task { @MainActor in
                    guard let self, self.activeEventId == eventId else { return }
                    if let error {
                        self.setListenerConnected(false)
                        self.logger.warning(
                            "Firestore listener failed: eventId=\(eventId, privacy: .public), error=\(error.localizedDescription, privacy: .public)"
                        )
                        continuation.yield()
                        return
                    }
                    if !connected {
                        connected = true
                        self.notifier.onConnected()
                        self.setListenerConnected(true)
                    }
                    guard let snapshot, snapshot.exists else { return }
                    guard let latestDeliveryId = snapshot.data()?[Self.latestDeliveryIdField] as? String,
                          !latestDeliveryId.isEmpty else {
                        return
                    }
                    self.notifier.onLatestDeliveryId(latestDeliveryId: latestDeliveryId)
                }
            }

        defer {
            listener?.remove()
            listener = nil
            continuation.finish()
        }

        let refreshTask = Task {
            try? await Task.sleep(for: .seconds(refreshDelay))
            continuation.yield()
        }
        defer { refreshTask.cancel() }

        await withTaskCancellationHandler {
            for await _ in signals {
                break
            }
        } onCancel: {
            continuation.finish()
        }
        try Task.checkCancellation()
    }

    private var needsEventAccessRefresh: Bool {
        guard let eventAccessExpiresAt else { return true }
        return eventAccessExpiresAt.timeIntervalSinceNow <= Self.refreshLeeway
    }

    private func setListenerConnected(_ isConnected: Bool) {
        guard isListenerConnected != isConnected else { return }
        isListenerConnected = isConnected
        updateReportedConnectionState()
    }

    private func updateReportedConnectionState() {
        let desired = isAppActive && isListenerConnected
        guard reportedDesiredConnectionState != desired else { return }
        reportedDesiredConnectionState = desired
        connectionReportSequence += 1
        let sequence = connectionReportSequence
        let previousTask = connectionReportTask
        let reporter = connectionReporter
        let logger = self.logger
        connectionReportTask = Task { [weak self] in
            await previousTask?.value
            guard !Task.isCancelled else { return }
            if let self, self.connectionReportSequence != sequence {
                return
            }
            await Self.reportConnectionState(
                connected: desired,
                reporter: reporter,
                logger: logger
            )
        }
    }

    private static func reportConnectionState(
        connected: Bool,
        reporter: ConnectionStateReporter,
        logger: Logger
    ) async {
        for attempt in 1...2 {
            do {
                if connected {
                    try await reporter.reportConnected()
                } else {
                    try await reporter.reportDisconnected()
                }
                return
            } catch {
                logger.warning(
                    "Failed to report connection state: connected=\(connected, privacy: .public), attempt=\(attempt), error=\(error.localizedDescription, privacy: .public)"
                )
                if attempt < 2 {
                    try? await Task.sleep(for: .seconds(2))
                }
            }
        }
    }

    private func signIn(withCustomToken token: String) async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            Auth.auth().signIn(withCustomToken: token) { _, error in
                if let error {
                    continuation.resume(throwing: error)
                } else {
                    continuation.resume()
                }
            }
        }
    }

    private static func expiration(ofJWT token: String) -> Date? {
        let segments = token.split(separator: ".")
        guard segments.count > 1 else { return nil }
        var payload = String(segments[1])
            .replacingOccurrences(of: "-", with: "+")
            .replacingOccurrences(of: "_", with: "/")
        let remainder = payload.count % 4
        if remainder > 0 {
            payload += String(repeating: "=", count: 4 - remainder)
        }
        guard let data = Data(base64Encoded: payload),
              let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let expiresAt = object["exp"] as? NSNumber else {
            return nil
        }
        return Date(timeIntervalSince1970: expiresAt.doubleValue)
    }
}
