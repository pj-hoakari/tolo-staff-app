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
            isDebugOnly = true,
            singleOriginStack = true,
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

    @Test
    fun rejectsCleartextUrlsInNonDebugEnvironments() {
        val environment = DeploymentEnvironment(
            id = "prod",
            displayName = "Prod",
            tenantUrl = "http://test.example.com",
        )

        assertFailsWith<IllegalArgumentException> { environment.resolveUrls() }
    }

    @Test
    fun rejectsCleartextOverridesInNonDebugEnvironments() {
        val environment = DeploymentEnvironment(
            id = "prod",
            displayName = "Prod",
            tenantUrl = "https://test.example.com",
            issuerUrlOverride = "http://auth.example.com",
        )

        assertFailsWith<IllegalArgumentException> { environment.resolveUrls() }
    }

    @Test
    fun rejectsUserinfoInvalidHostsAndInvalidPorts() {
        listOf(
            "https://user@test.example.com",
            "https://test.example.com:0",
            "https://test.example.com:65536",
            "https://test.example.com:abc",
            "https://test.example.com\n",
            "https://te st.example.com",
            "https://te_st.example.com",
            "https://-test.example.com",
        ).forEach { tenantUrl ->
            val environment = DeploymentEnvironment(
                id = "bad",
                displayName = "Bad",
                tenantUrl = tenantUrl,
            )
            assertFailsWith<IllegalArgumentException>(tenantUrl) { environment.resolveUrls() }
        }
    }

    @Test
    fun rejectsInvalidIssuerAndResourceUrls() {
        val base = DeploymentEnvironment(
            id = "prod",
            displayName = "Prod",
            tenantUrl = "https://test.example.com",
        )

        assertFailsWith<IllegalArgumentException> {
            base.copy(issuerUrlOverride = "https://user@auth.example.com").resolveUrls()
        }
        assertFailsWith<IllegalArgumentException> {
            base.copy(issuerUrlOverride = "https://auth.example.com:99999").resolveUrls()
        }
        assertFailsWith<IllegalArgumentException> {
            base.copy(issuerUrlOverride = "https://auth.example.com/path").resolveUrls()
        }
        assertFailsWith<IllegalArgumentException> {
            base.copy(resourceBaseUrlOverride = "https://user@api.example.com").resolveUrls()
        }
        assertFailsWith<IllegalArgumentException> {
            base.copy(resourceBaseUrlOverride = "https://api.example.com?x=1").resolveUrls()
        }
    }

    @Test
    fun preservesPortsWhenDerivingUrls() {
        val environment = DeploymentEnvironment(
            id = "local",
            displayName = "Local",
            tenantUrl = "http://test.example.com:8080",
            isDebugOnly = true,
        )

        val urls = environment.resolveUrls()

        assertEquals("test", urls.tenantSubdomain)
        assertEquals("http://api.example.com:8080", urls.gatewayUrl)
        assertEquals("http://auth.example.com:8080", urls.issuerUrl)
        assertEquals("http://api.example.com:8080", urls.resourceBaseUrl)
    }

    @Test
    fun rejectsTwoLabelHostsForNonSingleOriginStacks() {
        val environment = DeploymentEnvironment(
            id = "prod",
            displayName = "Prod",
            tenantUrl = "https://example.com",
        )

        assertFailsWith<IllegalArgumentException> { environment.resolveUrls() }
    }
}
