package dev.usbharu.tolo_staff.feature.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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
