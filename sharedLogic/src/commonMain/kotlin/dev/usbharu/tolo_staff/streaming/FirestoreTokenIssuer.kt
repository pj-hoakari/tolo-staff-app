package dev.usbharu.tolo_staff.streaming

import tolo.realtime.v1.IssueFirestoreTokenRequest
import tolo.realtime.v1.RealtimeFetchService
import tolo.realtime.v1.invoke

/**
 * Requests a Firebase custom token that lets the client listen to Firestore
 * delivery notifications for an event.
 *
 * Only [RealtimeFetchService] is required here so callers do not depend on the
 * Connect or gRPC transport details.
 */
class FirestoreTokenIssuer(
    private val realtime: RealtimeFetchService,
) {
    suspend fun issue(eventId: String): FirestoreAuthToken {
        require(eventId.isNotBlank()) { "eventId must not be blank" }
        val response = realtime.issueFirestoreToken(
            IssueFirestoreTokenRequest { this.eventId = eventId },
        )
        require(response.firebaseCustomToken.isNotBlank()) {
            "RealtimeFetchService returned a blank Firebase custom token"
        }
        require(response.expiresAt.seconds > 0) {
            "RealtimeFetchService returned an invalid Firestore token expiry: seconds=${response.expiresAt.seconds}"
        }
        return FirestoreAuthToken(
            customToken = response.firebaseCustomToken,
            expiresAtEpochSeconds = response.expiresAt.seconds,
        )
    }
}

data class FirestoreAuthToken(
    val customToken: String,
    val expiresAtEpochSeconds: Long,
)
