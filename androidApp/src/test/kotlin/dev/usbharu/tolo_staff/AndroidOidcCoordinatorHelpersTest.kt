package dev.usbharu.tolo_staff

import dev.usbharu.tolo_staff.feature.auth.AuthFailure
import java.util.Base64
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationException.GeneralErrors
import net.openid.appauth.AuthorizationException.TokenRequestErrors

class AndroidOidcCoordinatorHelpersTest {
    @Test
    fun isTokenEndpointPrefersDiscoveredEndpoint() {
        val discovered = "https://auth.example.com/oauth2/v1/token"
        assertTrue(
            isTokenEndpoint(
                uri = "https://auth.example.com/oauth2/v1/token?foo=bar#fragment",
                discoveredTokenEndpoint = discovered,
                issuerUrl = "https://auth.example.com",
            )
        )
        assertFalse(
            isTokenEndpoint(
                uri = "https://auth.example.com/oauth2/token",
                discoveredTokenEndpoint = discovered,
                issuerUrl = "https://auth.example.com",
            )
        )
    }

    @Test
    fun isTokenEndpointFallsBackToIssuerOnlyBeforeDiscovery() {
        assertTrue(
            isTokenEndpoint(
                uri = "https://auth.example.com/oauth2/token/",
                discoveredTokenEndpoint = null,
                issuerUrl = "https://auth.example.com/",
            )
        )
        assertFalse(
            isTokenEndpoint(
                uri = "https://auth.example.com/oauth2/token",
                discoveredTokenEndpoint = null,
                issuerUrl = null,
            )
        )
    }

    @Test
    fun subjectFromJwtDecodesUrlSafePayload() {
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"staff-42","name":"測試"}""".toByteArray())
        val jwt = "eyJhbGciOiJub25lIn0.$payload.signature"

        assertEquals("staff-42", subjectFromJwt(jwt))
        assertNull(subjectFromJwt("not-a-jwt"))
        assertNull(subjectFromJwt("header.${Base64.getUrlEncoder().encodeToString("{}".toByteArray())}.sig"))
    }

    @Test
    fun resourcesTrimBaseUrlAndNestEvents() {
        assertEquals(
            "https://api.example.com/tenants/tenant-1",
            tenantResource("tenant-1", "https://api.example.com/"),
        )
        assertEquals(
            "https://api.example.com/tenants/tenant-1/events/event-2",
            eventResource("tenant-1", "event-2", "https://api.example.com/"),
        )
    }

    @Test
    fun refreshFailureClassificationDistinguishesGrantAndTransientErrors() {
        val invalidGrant = AuthorizationException.fromOAuthTemplate(
            TokenRequestErrors.INVALID_GRANT,
            "invalid_grant",
            null,
            null,
        )
        assertEquals(AuthFailure.SESSION_EXPIRED, classifyTokenRefreshFailure(invalidGrant))
        assertEquals(
            AuthFailure.NETWORK,
            classifyTokenRefreshFailure(AuthorizationException.fromTemplate(GeneralErrors.NETWORK_ERROR, null)),
        )
        assertEquals(
            AuthFailure.NETWORK,
            classifyTokenRefreshFailure(
                AuthorizationException.fromOAuthTemplate(TokenRequestErrors.OTHER, "server_error", null, null)
            ),
        )
        assertEquals(AuthFailure.NETWORK, classifyTokenRefreshFailure(null))
    }
}
