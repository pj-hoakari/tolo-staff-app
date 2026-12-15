package dev.usbharu.tolo_staff.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DeploymentEnvironmentTest {
    @Test
    fun prodUsesTheRemoteSubdomainStackLayout() {
        val environment = EnvironmentCatalog.prod("https://test.example.com")

        val urls = environment.resolveUrls()

        assertEquals(EnvironmentCatalog.PROD_ID, environment.id)
        assertEquals("https://api.example.com", urls.gatewayUrl)
        assertEquals("https://auth.example.com", urls.issuerUrl)
        assertEquals("https://api.example.com", urls.resourceBaseUrl)
        assertEquals(false, environment.singleOriginStack)
        assertEquals(false, environment.isDebugOnly)
    }

    @Test
    fun derivesServiceUrlsFromTenantUrl() {
        val environment = DeploymentEnvironment(
            id = "staging",
            displayName = "Staging",
            tenantUrl = "https://test.example.com",
        )

        val urls = environment.resolveUrls()

        assertEquals("test", urls.tenantSubdomain)
        assertEquals("https://api.example.com", urls.gatewayUrl)
        assertEquals("https://auth.example.com", urls.issuerUrl)
        assertEquals("https://api.example.com", urls.resourceBaseUrl)
    }

    @Test
    fun keepsExplicitOverrides() {
        val environment = DeploymentEnvironment(
            id = "staging",
            displayName = "Staging",
            tenantUrl = "https://test.example.com",
            gatewayUrlOverride = "https://gateway.example.net:8443",
            issuerUrlOverride = "https://login.example.net",
            resourceBaseUrlOverride = "https://resource.example.net",
        )

        val urls = environment.resolveUrls()

        assertEquals("https://gateway.example.net:8443", urls.gatewayUrl)
        assertEquals("https://login.example.net", urls.issuerUrl)
        assertEquals("https://resource.example.net", urls.resourceBaseUrl)
    }

    @Test
    fun supportsLocalhostWithPort() {
        val environment = DeploymentEnvironment(
            id = "local",
            displayName = "Local",
            tenantUrl = "http://test.localhost:3000",
            gatewayUrlOverride = "http://10.0.2.2:8080",
            issuerUrlOverride = "http://auth.tolo.localhost:18080",
            resourceBaseUrlOverride = "https://api.example.com",
        )

        val urls = environment.resolveUrls()

        assertEquals("test", urls.tenantSubdomain)
        assertEquals("http://10.0.2.2:8080", urls.gatewayUrl)
        assertEquals("http://auth.tolo.localhost:18080", urls.issuerUrl)
        assertEquals("https://api.example.com", urls.resourceBaseUrl)
    }

    @Test
    fun rejectsTenantUrlWithoutRootDomain() {
        val environment = DeploymentEnvironment(
            id = "bad",
            displayName = "Bad",
            tenantUrl = "https://localhost",
        )

        assertFailsWith<IllegalArgumentException> { environment.resolveUrls() }
    }

    @Test
    fun rejectsNonHttpUrls() {
        val environment = DeploymentEnvironment(
            id = "bad",
            displayName = "Bad",
            tenantUrl = "https://test.example.com",
            gatewayUrlOverride = "grpc://api.example.com",
        )

        assertFailsWith<IllegalArgumentException> { environment.resolveUrls() }
    }
}
