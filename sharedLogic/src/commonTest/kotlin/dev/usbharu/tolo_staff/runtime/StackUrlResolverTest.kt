package dev.usbharu.tolo_staff.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StackUrlResolverTest {
    private val resolver = StackUrlResolver()

    private val localEnvironment = DeploymentEnvironment(
        id = EnvironmentCatalog.LOCAL_ID,
        displayName = "Local",
        tenantUrl = "http://test.tolo.localhost",
        gatewayUrlOverride = "http://127.0.0.1:18090",
        issuerUrlOverride = "http://auth.tolo.localhost",
        resourceBaseUrlOverride = "https://api.example.com",
        isDebugOnly = true,
        singleOriginStack = true,
    )

    private val stagingEnvironment = DeploymentEnvironment(
        id = EnvironmentCatalog.STAGING_ID,
        displayName = "Staging",
        tenantUrl = "",
    )

    @Test
    fun `resolves a local quick tunnel URL as a single-origin stack`() {
        val urls = resolver.resolve(
            "https://ancient-widely-observations-worth.trycloudflare.com",
            localEnvironment,
        )

        assertEquals("ancient-widely-observations-worth", urls.tenantSubdomain)
        assertEquals("https://ancient-widely-observations-worth.trycloudflare.com", urls.gatewayUrl)
        assertEquals("https://ancient-widely-observations-worth.trycloudflare.com", urls.issuerUrl)
        assertEquals("https://api.example.com", urls.resourceBaseUrl)
    }

    @Test
    fun `resolves any single-origin local URL without restricting it to quick tunnel`() {
        val urls = resolver.resolve("https://tolo-local.usbharu.dev", localEnvironment)

        assertEquals("tolo-local", urls.tenantSubdomain)
        assertEquals("https://tolo-local.usbharu.dev", urls.gatewayUrl)
        assertEquals("https://tolo-local.usbharu.dev", urls.issuerUrl)
    }

    @Test
    fun `uses the default resource base for an unconfigured local environment`() {
        val environment = DeploymentEnvironment(
            id = EnvironmentCatalog.LOCAL_ID,
            displayName = "Local",
            tenantUrl = "",
            isDebugOnly = true,
            singleOriginStack = true,
        )

        val urls = resolver.resolve("https://example.trycloudflare.com", environment)

        assertEquals("https://api.example.com", urls.resourceBaseUrl)
    }

    @Test
    fun `resolves a staging URL from its tenant subdomain`() {
        val urls = resolver.resolve("https://test.tolo.mercuryksm.net", stagingEnvironment)

        assertEquals("test", urls.tenantSubdomain)
        assertEquals("https://api.tolo.mercuryksm.net", urls.gatewayUrl)
        assertEquals("https://auth.tolo.mercuryksm.net", urls.issuerUrl)
        assertEquals("https://api.tolo.mercuryksm.net", urls.resourceBaseUrl)
    }

    @Test
    fun `resolves a prod URL from its tenant subdomain`() {
        val environment = EnvironmentCatalog.prod(tenantUrl = "")

        val urls = resolver.resolve("https://acme.example.com", environment)

        assertEquals("acme", urls.tenantSubdomain)
        assertEquals("https://api.example.com", urls.gatewayUrl)
        assertEquals("https://auth.example.com", urls.issuerUrl)
        assertEquals("https://api.example.com", urls.resourceBaseUrl)
    }

    @Test
    fun `does not leak the configured resource override onto an unrelated staging URL`() {
        val environment = stagingEnvironment.copy(
            resourceBaseUrlOverride = "https://resource.example.net",
        )

        val urls = resolver.resolve("https://acme.example.com", environment)

        assertEquals("acme", urls.tenantSubdomain)
        assertEquals("https://api.example.com", urls.gatewayUrl)
        assertEquals("https://auth.example.com", urls.issuerUrl)
        assertEquals("https://api.example.com", urls.resourceBaseUrl)
    }

    @Test
    fun `uses the configured resource override when the configured target matches`() {
        val environment = stagingEnvironment.copy(
            tenantUrl = "https://test.example.com",
            resourceBaseUrlOverride = "https://resource.example.net",
        )

        val urls = resolver.resolve("https://test.example.com", environment)

        assertEquals("test", urls.tenantSubdomain)
        assertEquals("https://api.example.com", urls.gatewayUrl)
        assertEquals("https://auth.example.com", urls.issuerUrl)
        assertEquals("https://resource.example.net", urls.resourceBaseUrl)
    }

    @Test
    fun `uses the derived gateway as the default staging resource base`() {
        val urls = resolver.resolve("https://acme.example.com", stagingEnvironment)

        assertEquals("acme", urls.tenantSubdomain)
        assertEquals("https://api.example.com", urls.resourceBaseUrl)
    }

    @Test
    fun `keeps explicit overrides when the configured target matches`() {
        val urls = resolver.resolve("http://test.tolo.localhost", localEnvironment)

        assertEquals("test", urls.tenantSubdomain)
        assertEquals("http://127.0.0.1:18090", urls.gatewayUrl)
        assertEquals("http://auth.tolo.localhost", urls.issuerUrl)
        assertEquals("https://api.example.com", urls.resourceBaseUrl)
    }

    @Test
    fun `ignores configured overrides when another URL is entered`() {
        val environment = localEnvironment.copy(
            tenantUrl = "https://configured.example.com",
            gatewayUrlOverride = "https://gateway.example.net",
            issuerUrlOverride = "https://login.example.net",
        )

        val urls = resolver.resolve("https://other.trycloudflare.com", environment)

        assertEquals("https://other.trycloudflare.com", urls.gatewayUrl)
        assertEquals("https://other.trycloudflare.com", urls.issuerUrl)
    }

    @Test
    fun `rejects URLs with a path or query`() {
        assertFailsWith<IllegalArgumentException> {
            resolver.resolve("https://example.trycloudflare.com/app", localEnvironment)
        }
        assertFailsWith<IllegalArgumentException> {
            resolver.resolve("https://example.trycloudflare.com?x=1", localEnvironment)
        }
    }

    @Test
    fun `staging requires a tenant subdomain`() {
        assertFailsWith<IllegalArgumentException> {
            resolver.resolve("https://example.com", stagingEnvironment)
        }
    }

    @Test
    fun `rejects userinfo and invalid ports`() {
        assertFailsWith<IllegalArgumentException> {
            resolver.resolve("https://user@acme.example.com", stagingEnvironment)
        }
        assertFailsWith<IllegalArgumentException> {
            resolver.resolve("https://acme.example.com:0", stagingEnvironment)
        }
        assertFailsWith<IllegalArgumentException> {
            resolver.resolve("https://acme.example.com:70000", stagingEnvironment)
        }
    }

    @Test
    fun `rejects cleartext URLs in non-debug environments`() {
        assertFailsWith<IllegalArgumentException> {
            resolver.resolve("http://acme.example.com", stagingEnvironment)
        }
    }

    @Test
    fun `preserves the port in derived subdomain URLs`() {
        val urls = resolver.resolve("https://acme.example.com:8443", stagingEnvironment)

        assertEquals("acme", urls.tenantSubdomain)
        assertEquals("https://api.example.com:8443", urls.gatewayUrl)
        assertEquals("https://auth.example.com:8443", urls.issuerUrl)
        assertEquals("https://api.example.com:8443", urls.resourceBaseUrl)
    }

    @Test
    fun `single-origin stacks allow two-label hosts with a port`() {
        val urls = resolver.resolve("https://demo.localhost:3000", localEnvironment)

        assertEquals("demo", urls.tenantSubdomain)
        assertEquals("https://demo.localhost:3000", urls.gatewayUrl)
        assertEquals("https://demo.localhost:3000", urls.issuerUrl)
    }
}
