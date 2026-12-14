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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OperationsFirebaseBootstrap().initialize(applicationContext)
        val environment = deploymentEnvironment()
        val urls = environment.resolveUrls()
        val authRepository = AuthRepository()
        val oidcCoordinator = AndroidOidcCoordinator(
            context = applicationContext,
            issuerUrl = urls.issuerUrl,
            resourceBaseUrl = urls.resourceBaseUrl,
            repository = authRepository,
        )
        KoinInitializer.start(
            scope = OperationsScope(
                eventId = BuildConfig.TOLO_EVENT_ID,
                tenantId = BuildConfig.TOLO_TENANT_ID,
                tenantAccessToken = BuildConfig.TOLO_TENANT_ACCESS_TOKEN,
                accessToken = BuildConfig.TOLO_ACCESS_TOKEN,
            ),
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
}

@Preview
@Composable
fun AppAndroidPreview() {
    ToloStaffAndroidApp()
}
