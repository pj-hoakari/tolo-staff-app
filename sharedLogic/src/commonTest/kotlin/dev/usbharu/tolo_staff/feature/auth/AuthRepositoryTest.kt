package dev.usbharu.tolo_staff.feature.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthRepositoryTest {
    @Test
    fun `restores a valid session`() {
        val repository = AuthRepository()

        repository.restore(tokens(expiresAt = 2_000), nowEpochSeconds = 1_000)

        assertEquals(AuthPhase.AUTHENTICATED, repository.state.value.phase)
        assertEquals("user-1", repository.state.value.subject)
        assertEquals("tenant-token", repository.validTenantAccessToken(nowEpochSeconds = 1_000))
    }

    @Test
    fun `keeps an expired session with a refresh token in restoring phase`() {
        val repository = AuthRepository()
        val expired = tokens(expiresAt = 1_000)

        repository.restore(expired, nowEpochSeconds = 2_000)

        assertEquals(AuthPhase.RESTORING, repository.state.value.phase)
        assertEquals("user-1", repository.state.value.subject)
        assertEquals(expired, repository.currentTokens())
        assertNull(repository.validTenantAccessToken(nowEpochSeconds = 2_000))
    }

    @Test
    fun `does not restore an expired session without a refresh token`() {
        val repository = AuthRepository()

        repository.restore(
            tokens(expiresAt = 1_000, refreshToken = null),
            nowEpochSeconds = 2_000,
        )

        assertEquals(AuthPhase.SIGNED_OUT, repository.state.value.phase)
        assertNull(repository.currentTokens())
    }

    @Test
    fun `does not restore an expired session with a blank refresh token`() {
        val repository = AuthRepository()

        repository.restore(
            tokens(expiresAt = 1_000, refreshToken = "  "),
            nowEpochSeconds = 2_000,
        )

        assertEquals(AuthPhase.SIGNED_OUT, repository.state.value.phase)
        assertNull(repository.currentTokens())
    }

    @Test
    fun `does not restore a missing session`() {
        val repository = AuthRepository()

        repository.restore(null, nowEpochSeconds = 2_000)

        assertEquals(AuthPhase.SIGNED_OUT, repository.state.value.phase)
        assertNull(repository.currentTokens())
    }

    @Test
    fun `restoring refresh failure clears the session`() {
        val repository = AuthRepository()
        repository.restore(tokens(expiresAt = 1_000), nowEpochSeconds = 2_000)
        assertEquals(AuthPhase.RESTORING, repository.state.value.phase)

        repository.fail(AuthFailure.SESSION_EXPIRED)

        assertEquals(AuthPhase.SIGNED_OUT, repository.state.value.phase)
        assertEquals(AuthFailure.SESSION_EXPIRED, repository.state.value.failure)
        assertNull(repository.currentTokens())
    }

    @Test
    fun `restoring refresh success authenticates and keeps rotated tokens`() {
        val repository = AuthRepository()
        repository.restore(tokens(expiresAt = 1_000), nowEpochSeconds = 2_000)
        val refreshed = tokens(expiresAt = 5_000, refreshToken = "refresh-token-2")

        repository.updateTokens(refreshed)

        assertEquals(AuthPhase.AUTHENTICATED, repository.state.value.phase)
        assertEquals("user-1", repository.state.value.subject)
        assertEquals(refreshed, repository.currentTokens())
        assertEquals(
            "refresh-token-2",
            assertNotNull(repository.currentTokens()).refreshToken,
        )
    }

    @Test
    fun `logout clears the session`() {
        val repository = AuthRepository()
        repository.authenticate(tokens(expiresAt = 2_000))

        repository.logout()

        assertEquals(AuthPhase.SIGNED_OUT, repository.state.value.phase)
        assertNull(repository.currentTokens())
        assertNull(repository.tokensFlow.value)
    }

    @Test
    fun `tokensFlow updates when tokens refresh while state stays authenticated`() {
        val repository = AuthRepository()
        repository.authenticate(tokens(expiresAt = 2_000))
        val initialTokens = repository.tokensFlow.value
        val refreshed = tokens(expiresAt = 5_000).copy(tenantAccessToken = "tenant-token-2")

        repository.updateTokens(refreshed)

        assertEquals(AuthPhase.AUTHENTICATED, repository.state.value.phase)
        assertEquals("user-1", repository.state.value.subject)
        assertEquals(refreshed, repository.tokensFlow.value)
        assertNotEquals(initialTokens, repository.tokensFlow.value)
    }

    @Test
    fun `restore treats tokens within the refresh leeway as requiring refresh`() {
        val repository = AuthRepository()

        repository.restore(tokens(expiresAt = 1_020), nowEpochSeconds = 1_000)

        assertEquals(AuthPhase.RESTORING, repository.state.value.phase)
        assertEquals("user-1", repository.state.value.subject)
        assertNotNull(repository.tokensFlow.value)
    }

    @Test
    fun `restore treats tokens beyond the refresh leeway as authenticated`() {
        val repository = AuthRepository()

        repository.restore(tokens(expiresAt = 1_031), nowEpochSeconds = 1_000)

        assertEquals(AuthPhase.AUTHENTICATED, repository.state.value.phase)
    }

    @Test
    fun `restore treats leeway-expiring tokens without refresh token as signed out`() {
        val repository = AuthRepository()

        repository.restore(
            tokens(expiresAt = 1_020, refreshToken = null),
            nowEpochSeconds = 1_000,
        )

        assertEquals(AuthPhase.SIGNED_OUT, repository.state.value.phase)
        assertNull(repository.currentTokens())
    }

    @Test
    fun `auth tokens toString redacts all token values`() {
        val value = tokens(expiresAt = 2_000).copy(
            tenantAccessToken = "secret-tenant-token",
            refreshToken = "secret-refresh-token",
            idToken = "secret-id-token",
        )

        val text = value.toString()

        assertFalse(text.contains("secret-tenant-token"))
        assertFalse(text.contains("secret-refresh-token"))
        assertFalse(text.contains("secret-id-token"))
        assertTrue(text.contains("redacted"))
        assertTrue(text.contains("user-1"))
    }

    private fun tokens(
        expiresAt: Long,
        refreshToken: String? = "refresh-token",
    ): AuthTokens = AuthTokens(
        tenantAccessToken = "tenant-token",
        tenantExpiresAtEpochSeconds = expiresAt,
        refreshToken = refreshToken,
        idToken = "id-token",
        subject = "user-1",
    )
}
