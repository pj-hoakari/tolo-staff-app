package dev.usbharu.tolo_staff

import dev.usbharu.tolo_staff.runtime.EnvironmentCatalog
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AndroidAppConfigTest {
    @Test
    fun parseBooleanFlagMatchesIosSemantics() {
        listOf("true", "TRUE", "yes", "1", " true ").forEach { raw ->
            assertEquals(true, parseBooleanFlag(raw))
        }
        listOf("false", "FALSE", "no", "0").forEach { raw ->
            assertEquals(false, parseBooleanFlag(raw))
        }
        assertNull(parseBooleanFlag(""))
        assertNull(parseBooleanFlag("unexpected"))
    }

    @Test
    fun resolveUseEmulatorHonorsOverridesAndDebugBuild() {
        val local = EnvironmentCatalog.local()
        val staging = EnvironmentCatalog.staging("https://tenant.tolo.example")

        assertTrue(resolveUseEmulator("", local, debugBuild = true))
        assertTrue(resolveUseEmulator("true", staging, debugBuild = true))
        assertFalse(resolveUseEmulator("false", local, debugBuild = true))
        assertFalse(resolveUseEmulator("", local, debugBuild = false))
        assertFalse(resolveUseEmulator("true", local, debugBuild = false))
        assertFalse(resolveUseEmulator("", staging, debugBuild = true))
    }

    @Test
    fun buildOperationsStreamingConfigFallsBackOnlyInDebug() {
        val values = AndroidFirebaseConfigValues(
            projectId = "",
            applicationId = "",
            apiKey = "",
            senderId = "",
            emulatorHost = "",
            firestorePort = "",
            authPort = "",
            useEmulator = "",
        )
        val debugConfig = buildOperationsStreamingConfig(
            environment = EnvironmentCatalog.local(),
            debugBuild = true,
            values = values,
        )
        assertTrue(debugConfig.enabled)
        assertEquals("10.0.2.2", debugConfig.host)
        assertEquals(8081, debugConfig.port)
        assertEquals(9099, debugConfig.authPort)
        assertEquals("demo-tolo", debugConfig.projectId)
        assertEquals("1:1234567890:tolostaff:streaming", debugConfig.applicationId)
        assertEquals("fake-api-key", debugConfig.apiKey)
        assertEquals("1234567890", debugConfig.senderId)

        val error = assertFailsWith<IllegalStateException> {
            buildOperationsStreamingConfig(
                environment = EnvironmentCatalog.prod("https://tenant.tolo.example"),
                debugBuild = false,
                values = values,
            )
        }
        assertTrue(error.message.orEmpty().contains("TOLO_FIREBASE_PROJECT_ID"))
        assertTrue(error.message.orEmpty().contains("TOLO_FIREBASE_API_KEY"))
    }

    @Test
    fun buildOperationsStreamingConfigUsesReleaseValuesWithoutEmulators() {
        val config = buildOperationsStreamingConfig(
            environment = EnvironmentCatalog.local(),
            debugBuild = false,
            values = AndroidFirebaseConfigValues(
                projectId = "prod-project",
                applicationId = "1:123:android:abc",
                apiKey = "real-key",
                senderId = "456",
                emulatorHost = "10.0.2.2",
                firestorePort = "8081",
                authPort = "9099",
                useEmulator = "true",
            ),
        )
        assertFalse(config.enabled)
        assertEquals("prod-project", config.projectId)
        assertEquals("1:123:android:abc", config.applicationId)
        assertEquals("real-key", config.apiKey)
        assertEquals("456", config.senderId)
    }

    @Test
    fun deploymentEnvironmentFromConfigBuildsLocalStagingAndProd() {
        val fallback = EnvironmentCatalog.local(tenantUrl = "http://fallback.tolo.localhost")

        val blank = deploymentEnvironmentFromConfig(
            environmentId = "local",
            stackUrl = "",
            gatewayUrl = "",
            issuerUrl = "",
            resourceBaseUrl = "",
            defaultEnvironment = fallback,
        )
        assertEquals("http://fallback.tolo.localhost", blank.tenantUrl)

        val local = deploymentEnvironmentFromConfig(
            environmentId = "local",
            stackUrl = "http://tenant.tolo.localhost",
            gatewayUrl = "http://10.0.2.2:18090",
            issuerUrl = "http://auth.tolo.localhost",
            resourceBaseUrl = "http://api.tolo.localhost",
            defaultEnvironment = fallback,
        )
        assertEquals("local", local.id)
        assertTrue(local.isDebugOnly)
        assertEquals("http://10.0.2.2:18090", local.gatewayUrlOverride)

        val staging = deploymentEnvironmentFromConfig(
            environmentId = "staging",
            stackUrl = "https://tenant.tolo.example",
            gatewayUrl = "",
            issuerUrl = "",
            resourceBaseUrl = "",
            defaultEnvironment = fallback,
        )
        assertEquals("staging", staging.id)
        assertEquals("Staging", staging.displayName)
        assertFalse(staging.isDebugOnly)
        assertNull(staging.gatewayUrlOverride)

        val prod = deploymentEnvironmentFromConfig(
            environmentId = "prod",
            stackUrl = "https://tenant.tolo.example",
            gatewayUrl = "https://gw.tolo.example",
            issuerUrl = "",
            resourceBaseUrl = "",
            defaultEnvironment = fallback,
        )
        assertEquals("prod", prod.id)
        assertEquals("Production", prod.displayName)
        assertEquals("https://gw.tolo.example", prod.gatewayUrlOverride)
    }
}
