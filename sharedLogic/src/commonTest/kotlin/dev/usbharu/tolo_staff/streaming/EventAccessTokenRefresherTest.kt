package dev.usbharu.tolo_staff.streaming

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalEncodingApi::class)
class EventAccessTokenRefresherTest {
    @Test
    fun `refreshes the bound event token before it expires`() = runTest {
        val now = 1_800_000_000L
        val initialToken = jwtWithExpiry(now + 300)
        val refreshedToken = jwtWithExpiry(now + 900)
        val session = OperationsSession(
            OperationsScope(
                tenantId = "tenant-1",
                eventId = "event-1",
                tenantAccessToken = "tenant-token",
                accessToken = initialToken,
            )
        )
        var refreshCount = 0
        val refresher = EventAccessTokenRefresher(
            session = session,
            refreshAccessToken = { tenantId, eventId ->
                assertEquals("tenant-1", tenantId)
                assertEquals("event-1", eventId)
                refreshCount += 1
                refreshedToken
            },
            nowEpochSeconds = { now },
        )
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { refresher.run() }

        advanceTimeBy(239_000)
        runCurrent()
        assertEquals(0, refreshCount)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, refreshCount)
        assertEquals(refreshedToken, session.current.accessToken)

        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(1, refreshCount)
    }

    @Test
    fun `retries after a refresh failure`() = runTest {
        val now = 1_800_000_000L
        val token = jwtWithExpiry(now + 300)
        val refreshedToken = jwtWithExpiry(now + 900)
        val session = OperationsSession(
            OperationsScope(
                tenantId = "tenant-1",
                eventId = "event-1",
                accessToken = token,
            )
        )
        var refreshCount = 0
        val refresher = EventAccessTokenRefresher(
            session = session,
            refreshAccessToken = { _, _ ->
                refreshCount += 1
                if (refreshCount == 1) error("temporary failure")
                refreshedToken
            },
            nowEpochSeconds = { now },
        )
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { refresher.run() }

        advanceTimeBy(240_000)
        runCurrent()
        assertEquals(1, refreshCount)
        assertEquals(token, session.current.accessToken)

        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(2, refreshCount)
        assertEquals(refreshedToken, session.current.accessToken)
    }

    @Test
    fun `does not refresh when the operations scope is not bound`() = runTest {
        val session = OperationsSession(OperationsScope())
        var refreshCount = 0
        val refresher = EventAccessTokenRefresher(
            session = session,
            refreshAccessToken = { _, _ ->
                refreshCount += 1
                "unused"
            },
            nowEpochSeconds = { 1_800_000_000L },
        )
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { refresher.run() }

        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(0, refreshCount)
    }

    @Test
    fun `refreshes with a short delay when the initial access token is blank`() = runTest {
        val now = 1_800_000_000L
        val refreshedToken = jwtWithExpiry(now + 900)
        val session = OperationsSession(
            OperationsScope(
                tenantId = "tenant-1",
                eventId = "event-1",
                accessToken = "",
            )
        )
        var refreshCount = 0
        val refresher = EventAccessTokenRefresher(
            session = session,
            refreshAccessToken = { _, _ ->
                refreshCount += 1
                refreshedToken
            },
            nowEpochSeconds = { now },
        )
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { refresher.run() }

        advanceTimeBy(4_999)
        runCurrent()
        assertEquals(0, refreshCount)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, refreshCount)
        assertEquals(refreshedToken, session.current.accessToken)
    }

    @Test
    fun `token updates do not restart the refresh timer`() = runTest {
        val now = 1_800_000_000L
        val initialToken = jwtWithExpiry(now + 300)
        val updatedToken = jwtWithExpiry(now + 900)
        val refreshedToken = jwtWithExpiry(now + 1_800)
        val session = OperationsSession(
            OperationsScope(
                tenantId = "tenant-1",
                eventId = "event-1",
                accessToken = initialToken,
            )
        )
        var refreshCount = 0
        val refresher = EventAccessTokenRefresher(
            session = session,
            refreshAccessToken = { _, _ ->
                refreshCount += 1
                refreshedToken
            },
            nowEpochSeconds = { now },
        )
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { refresher.run() }

        advanceTimeBy(100_000)
        runCurrent()
        session.updateEventAccessToken(updatedToken)
        advanceTimeBy(139_000)
        runCurrent()
        assertEquals(0, refreshCount)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, refreshCount)
        assertEquals(refreshedToken, session.current.accessToken)
    }

    @Test
    fun `retry delay grows exponentially and is bounded`() = runTest {
        val now = 1_800_000_000L
        val token = jwtWithExpiry(now + 300)
        val session = OperationsSession(
            OperationsScope(
                tenantId = "tenant-1",
                eventId = "event-1",
                accessToken = token,
            )
        )
        var attempts = 0
        val refresher = EventAccessTokenRefresher(
            session = session,
            refreshAccessToken = { _, _ ->
                attempts += 1
                error("temporary failure")
            },
            nowEpochSeconds = { now },
            retryDelaySeconds = 5,
            maxRetryDelaySeconds = 12,
        )
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { refresher.run() }

        advanceTimeBy(240_000)
        runCurrent()
        assertEquals(1, attempts)

        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(2, attempts)

        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(3, attempts)

        advanceTimeBy(11_999)
        runCurrent()
        assertEquals(3, attempts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(4, attempts)

        advanceTimeBy(11_999)
        runCurrent()
        assertEquals(4, attempts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(5, attempts)
    }

    @Test
    fun `parses jwt expiry from base64url payload`() {
        assertEquals(1_800_000_000L, jwtExpiresAtEpochSeconds(jwtWithExpiry(1_800_000_000L)))
        assertEquals(null, jwtExpiresAtEpochSeconds("not-a-jwt"))
    }

    private fun jwtWithExpiry(expiry: Long): String {
        val header = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
            .encode("{\"alg\":\"none\"}".encodeToByteArray())
        val payload = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
            .encode("{\"sub\":\"user-1\",\"exp\":$expiry}".encodeToByteArray())
        return "$header.$payload.signature"
    }
}
