package dev.usbharu.tolo_staff

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import dev.usbharu.tolo_staff.di.KoinInitializer
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.runtime.EnvironmentCatalog
import dev.usbharu.tolo_staff.runtime.defaultDeploymentEnvironment
import dev.usbharu.tolo_staff.streaming.OperationsFirebaseBootstrap
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsStreamingConfig

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val environment = deploymentEnvironment()
        OperationsFirebaseBootstrap().initialize(
            context = applicationContext,
            config = firebaseConfig(environment),
        )
        val urls = environment.resolveUrls()
        val authRepository = AuthRepository()
        val oidcCoordinator = AndroidOidcCoordinator(
            context = applicationContext,
            issuerUrl = urls.issuerUrl,
            resourceBaseUrl = urls.resourceBaseUrl,
            repository = authRepository,
        )
        KoinInitializer.start(
            scope = OperationsScope(),
            environment = environment,
            authRepository = authRepository,
        )

        setContent {
            ToloStaffAndroidRoot(oidcCoordinator = oidcCoordinator)
        }
    }

    private fun deploymentEnvironment(): DeploymentEnvironment =
        when (BuildConfig.TOLO_ENVIRONMENT_ID) {
            "staging" -> EnvironmentCatalog.staging(
                tenantUrl = BuildConfig.TOLO_STAGING_TENANT_URL.ifBlank {
                    error("tolo.staging.tenantUrl is required when tolo.environmentId=staging")
                },
                gatewayUrlOverride = BuildConfig.TOLO_STAGING_GATEWAY_URL.ifBlank { null },
                issuerUrlOverride = BuildConfig.TOLO_STAGING_ISSUER_URL.ifBlank { null },
                resourceBaseUrlOverride = BuildConfig.TOLO_STAGING_RESOURCE_BASE_URL.ifBlank { null },
            )
            else -> defaultDeploymentEnvironment()
        }

    private fun firebaseConfig(environment: DeploymentEnvironment): OperationsStreamingConfig {
        val useEmulator = environment.isDebugOnly ||
            BuildConfig.TOLO_FIREBASE_USE_EMULATOR.equals("true", ignoreCase = true)
        return OperationsStreamingConfig(
            enabled = useEmulator,
            host = BuildConfig.TOLO_FIREBASE_EMULATOR_HOST.ifBlank { "10.0.2.2" },
            port = BuildConfig.TOLO_FIREBASE_FIRESTORE_PORT.ifBlank { "8081" }.toIntOrNull() ?: 8081,
            authPort = BuildConfig.TOLO_FIREBASE_AUTH_PORT.ifBlank { "9099" }.toIntOrNull() ?: 9099,
            projectId = BuildConfig.TOLO_FIREBASE_PROJECT_ID.ifBlank { "demo-tolo" },
            applicationId = BuildConfig.TOLO_FIREBASE_APP_ID.ifBlank { "1:1234567890:tolostaff:streaming" },
            apiKey = BuildConfig.TOLO_FIREBASE_API_KEY.ifBlank { "fake-api-key" },
            senderId = BuildConfig.TOLO_FIREBASE_SENDER_ID.ifBlank { "1234567890" },
        )
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    ToloStaffAndroidApp()
}
