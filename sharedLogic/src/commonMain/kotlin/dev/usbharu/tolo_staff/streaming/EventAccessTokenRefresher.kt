package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Keeps the bound event access token refreshed while an event session is active.
 *
 * Mirrors the iOS Firestore watcher token refresh cycle so that Android gRPC
 * requests do not start failing with an expired event token.
 */
class EventAccessTokenRefresher(
    private val session: OperationsSession,
    private val refreshAccessToken: suspend (tenantId: String, eventId: String) -> String,
    private val nowEpochSeconds: () -> Long = { Clock.System.now().epochSeconds },
    private val refreshLeewaySeconds: Long = 60,
    private val minimumRefreshDelaySeconds: Long = 5,
    private val retryDelaySeconds: Long = 5,
    private val defaultTokenLifetimeSeconds: Long = 15 * 60,
) {
    private val logger = AppLogger.withTag("EventAccessTokenRefresher")

    suspend fun run() {
        session.scope
            .map { scope ->
                ScopeSnapshot(
                    tenantId = scope.tenantId,
                    eventId = scope.eventId,
                    accessToken = scope.accessToken,
                )
            }
            .distinctUntilChanged()
            .collectLatest { snapshot ->
                if (!snapshot.isBound) {
                    return@collectLatest
                }
                var currentToken = snapshot.accessToken
                var nextDelayMillis = refreshDelayMillis(currentToken)
                while (currentCoroutineContext().isActive) {
                    delay(nextDelayMillis)
                    try {
                        val refreshed = refreshAccessToken(snapshot.tenantId, snapshot.eventId)
                        if (refreshed.isBlank()) {
                            logger.warn {
                                "Event access token refresh returned a blank token: tenantId=${snapshot.tenantId}, eventId=${snapshot.eventId}"
                            }
                            nextDelayMillis = retryDelayMillis()
                            continue
                        }
                        currentToken = refreshed
                        nextDelayMillis = refreshDelayMillis(currentToken)
                        session.updateEventAccessToken(refreshed)
                        logger.info {
                            "Refreshed event access token: tenantId=${snapshot.tenantId}, eventId=${snapshot.eventId}"
                        }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (throwable: Throwable) {
                        logger.warn(throwable) {
                            "Failed to refresh event access token; retrying in ${retryDelaySeconds}s: tenantId=${snapshot.tenantId}, eventId=${snapshot.eventId}"
                        }
                        nextDelayMillis = retryDelayMillis()
                    }
                }
            }
    }

    private fun refreshDelayMillis(token: String): Long {
        val expiresAt = jwtExpiresAtEpochSeconds(token)
        val delaySeconds = if (expiresAt == null) {
            defaultTokenLifetimeSeconds - refreshLeewaySeconds
        } else {
            expiresAt - nowEpochSeconds() - refreshLeewaySeconds
        }
        return delaySeconds.coerceAtLeast(minimumRefreshDelaySeconds) * 1_000L
    }

    private fun retryDelayMillis(): Long = retryDelaySeconds.coerceAtLeast(1) * 1_000L

    private data class ScopeSnapshot(
        val tenantId: String,
        val eventId: String,
        val accessToken: String,
    ) {
        val isBound: Boolean
            get() = tenantId.isNotBlank() && eventId.isNotBlank()
    }
}

@OptIn(ExperimentalEncodingApi::class)
internal fun jwtExpiresAtEpochSeconds(jwt: String): Long? {
    val payload = jwt.split('.').getOrNull(1) ?: return null
    return runCatching {
        val decoded = Base64.UrlSafe
            .withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
            .decode(payload)
            .decodeToString()
        Json.parseToJsonElement(decoded)
            .jsonObject["exp"]
            ?.jsonPrimitive
            ?.content
            ?.toLongOrNull()
    }.getOrNull()
}
