package dev.usbharu.tolo_staff

import dev.usbharu.tolo_staff.feature.auth.AuthTokens
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class AndroidAuthVaultTest {
    private val tokens = AuthTokens(
        tenantAccessToken = "tenant-access-token",
        tenantExpiresAtEpochSeconds = 1_800_000_000L,
        refreshToken = "refresh-token",
        idToken = "header.payload.signature",
        subject = "staff-1",
    )

    @Test
    fun encodeDecodeRoundTripsTokensForIssuerAndTenant() {
        val payload = encodeAuthVaultPayload(tokens, "https://auth.example/", "tenant-1")

        val result = decodeAuthVaultPayload(payload, "https://auth.example", "tenant-1")

        assertIs<LoadResult.Found>(result)
        assertEquals(tokens, result.tokens)
    }

    @Test
    fun decodeReportsMismatchForDifferentIssuer() {
        val payload = encodeAuthVaultPayload(tokens, "https://auth.example", "tenant-1")

        assertIs<LoadResult.Mismatch>(
            decodeAuthVaultPayload(payload, "https://other.example", "tenant-1")
        )
    }

    @Test
    fun decodeReportsMismatchForDifferentTenant() {
        val payload = encodeAuthVaultPayload(tokens, "https://auth.example", "tenant-1")

        assertIs<LoadResult.Mismatch>(
            decodeAuthVaultPayload(payload, "https://auth.example", "tenant-2")
        )
        val payloadWithoutTenant = encodeAuthVaultPayload(tokens, "https://auth.example", null)
        assertIs<LoadResult.Mismatch>(
            decodeAuthVaultPayload(payloadWithoutTenant, "https://auth.example", "tenant-1")
        )
    }

    @Test
    fun decodeWithoutExpectedTenantAcceptsStoredTenant() {
        val payload = encodeAuthVaultPayload(tokens, "https://auth.example", "tenant-1")

        val result = decodeAuthVaultPayload(payload, "https://auth.example")

        assertIs<LoadResult.Found>(result)
        assertEquals(tokens, result.tokens)
    }

    @Test
    fun malformedOrIncompletePayloadsReturnError() {
        assertIs<LoadResult.Error>(decodeAuthVaultPayload("not-json", "https://auth.example"))
        assertIs<LoadResult.Error>(
            decodeAuthVaultPayload("""{"issuerUrl":"https://auth.example"}""", "https://auth.example")
        )
    }
}
