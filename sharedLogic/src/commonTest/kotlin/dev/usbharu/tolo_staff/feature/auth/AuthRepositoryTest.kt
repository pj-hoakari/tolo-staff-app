package dev.usbharu.tolo_staff.feature.auth

import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun `does not restore an expired session`() {
        val repository = AuthRepository()

        repository.restore(tokens(expiresAt = 1_000), nowEpochSeconds = 2_000)

        assertEquals(AuthPhase.SIGNED_OUT, repository.state.value.phase)
        assertNull(repository.currentTokens())
    }

    @Test
    fun `logout clears the session`() {
        val repository = AuthRepository()
        repository.authenticate(tokens(expiresAt = 2_000))

        repository.logout()

        assertEquals(AuthPhase.SIGNED_OUT, repository.state.value.phase)
        assertNull(repository.currentTokens())
    }

    private fun tokens(expiresAt: Long): AuthTokens = AuthTokens(
        tenantAccessToken = "tenant-token",
        tenantExpiresAtEpochSeconds = expiresAt,
        refreshToken = "refresh-token",
        idToken = "id-token",
        subject = "user-1",
    )
}
