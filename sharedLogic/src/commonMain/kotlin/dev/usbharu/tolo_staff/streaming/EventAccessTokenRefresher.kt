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
    private val maxRetryDelaySeconds: Long = 300,
) {
    private val logger = AppLogger.withTag("EventAccessTokenRefresher")

    suspend fun run() {
        session.scope
            .map { scope -> scope.tenantId to scope.eventId }
            .distinctUntilChanged()
            .collectLatest { (tenantId, eventId) ->
                if (tenantId.isBlank() || eventId.isBlank()) {
                    return@collectLatest
                }
                var currentToken = session.current.accessToken
                var nextDelayMillis = refreshDelayMillis(currentToken)
                var consecutiveFailures = 0
                while (currentCoroutineContext().isActive) {
                    delay(nextDelayMillis)
                    try {
                        val refreshed = refreshAccessToken(tenantId, eventId)
                        if (refreshed.isBlank()) {
                            logger.warn {
                                "Event access token refresh returned a blank token: tenantId=$tenantId, eventId=$eventId"
                            }
                            consecutiveFailures += 1
                            nextDelayMillis = retryDelayMillis(consecutiveFailures)
                            continue
                        }
                        currentToken = refreshed
                        consecutiveFailures = 0
                        nextDelayMillis = refreshDelayMillis(currentToken)
                        session.updateEventAccessToken(refreshed)
                        logger.info {
                            "Refreshed event access token: tenantId=$tenantId, eventId=$eventId"
                        }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (throwable: Throwable) {
                        consecutiveFailures += 1
                        nextDelayMillis = retryDelayMillis(consecutiveFailures)
                        logger.warn(throwable) {
                            "Failed to refresh event access token; retrying in ${nextDelayMillis / 1_000L}s: tenantId=$tenantId, eventId=$eventId"
                        }
                    }
                }
            }
    }

    private fun refreshDelayMillis(token: String): Long {
        if (token.isBlank()) {
            return minimumRefreshDelaySeconds.coerceAtLeast(1) * 1_000L
        }
        val expiresAt = jwtExpiresAtEpochSeconds(token)
        val delaySeconds = if (expiresAt == null) {
            defaultTokenLifetimeSeconds - refreshLeewaySeconds
        } else {
            expiresAt - nowEpochSeconds() - refreshLeewaySeconds
        }
        return delaySeconds.coerceAtLeast(minimumRefreshDelaySeconds).coerceAtLeast(1) * 1_000L
    }

    private fun retryDelayMillis(consecutiveFailures: Int): Long {
        val baseSeconds = retryDelaySeconds.coerceAtLeast(1)
        val maxSeconds = maxRetryDelaySeconds.coerceAtLeast(baseSeconds)
        val exponent = (consecutiveFailures - 1).coerceIn(0, 16)
        val multiplier = 1L shl exponent
        val delaySeconds = if (baseSeconds > maxSeconds / multiplier) {
            maxSeconds
        } else {
            (baseSeconds * multiplier).coerceAtMost(maxSeconds)
        }
        return delaySeconds * 1_000L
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
