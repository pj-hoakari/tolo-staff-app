package dev.usbharu.tolo_staff

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import dev.usbharu.tolo_staff.di.KoinHelper
import dev.usbharu.tolo_staff.di.KoinInitializer
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.runtime.EnvironmentCatalog
import dev.usbharu.tolo_staff.runtime.defaultDeploymentEnvironment
import dev.usbharu.tolo_staff.streaming.OperationsFirebaseBootstrap
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsStreamingConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val connectionStateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        val environment = deploymentEnvironment()
        OperationsFirebaseBootstrap().initialize(
            context = applicationContext,
            config = firebaseConfig(environment),
        )
        val authRepository = AuthRepository()
        KoinInitializer.start(
            scope = OperationsScope(),
            environment = environment,
            authRepository = authRepository,
        )
        val oidcCoordinator = AndroidOidcCoordinator(
            context = applicationContext,
            endpointProvider = KoinHelper().getStackEndpointProvider(),
            repository = authRepository,
        )

        setContent {
            ToloStaffAndroidRoot(oidcCoordinator = oidcCoordinator)
        }
    }

    override fun onStart() {
        super.onStart()
        reportConnectionState(connected = true)
    }

    override fun onStop() {
        reportConnectionState(connected = false)
        super.onStop()
    }

    override fun onDestroy() {
        connectionStateScope.cancel()
        super.onDestroy()
    }

    private fun reportConnectionState(connected: Boolean) {
        connectionStateScope.launch {
            runCatching {
                val reporter = KoinHelper().getConnectionStateReporter()
                if (connected) {
                    reporter.reportConnected()
                } else {
                    reporter.reportDisconnected()
                }
            }
        }
    }

    private fun deploymentEnvironment(): DeploymentEnvironment {
        val stackUrl = BuildConfig.TOLO_STACK_URL
        val gatewayUrl = BuildConfig.TOLO_STACK_GATEWAY_URL
        val issuerUrl = BuildConfig.TOLO_STACK_ISSUER_URL
        val resourceBaseUrl = BuildConfig.TOLO_STACK_RESOURCE_BASE_URL
        return when (BuildConfig.TOLO_ENVIRONMENT_ID) {
            "staging" -> EnvironmentCatalog.staging(
                tenantUrl = stackUrl,
                gatewayUrlOverride = gatewayUrl.ifBlank { null },
                issuerUrlOverride = issuerUrl.ifBlank { null },
                resourceBaseUrlOverride = resourceBaseUrl.ifBlank { null },
            )
            "prod" -> EnvironmentCatalog.prod(
                tenantUrl = stackUrl,
                gatewayUrlOverride = gatewayUrl.ifBlank { null },
                issuerUrlOverride = issuerUrl.ifBlank { null },
                resourceBaseUrlOverride = resourceBaseUrl.ifBlank { null },
            )
            else -> if (stackUrl.isBlank()) {
                defaultDeploymentEnvironment()
            } else {
                EnvironmentCatalog.local(
                    tenantUrl = stackUrl,
                    gatewayUrl = gatewayUrl.ifBlank { null },
                    issuerUrl = issuerUrl.ifBlank { null },
                    resourceBaseUrl = resourceBaseUrl.ifBlank { null },
                )
            }
        }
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
