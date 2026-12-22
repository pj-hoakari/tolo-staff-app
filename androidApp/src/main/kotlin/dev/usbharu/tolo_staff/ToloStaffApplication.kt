package dev.usbharu.tolo_staff

import android.app.Application
import android.content.Context
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import dev.usbharu.tolo_staff.di.KoinHelper
import dev.usbharu.tolo_staff.di.KoinInitializer
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.runtime.EnvironmentCatalog
import dev.usbharu.tolo_staff.runtime.defaultDeploymentEnvironment
import dev.usbharu.tolo_staff.streaming.OperationsFirebaseBootstrap
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsStreamingConfig
import java.util.UUID

internal data class AndroidFirebaseConfigValues(
    val projectId: String,
    val applicationId: String,
    val apiKey: String,
    val senderId: String,
    val emulatorHost: String,
    val firestorePort: String,
    val authPort: String,
    val useEmulator: String,
)

internal fun parseBooleanFlag(value: String): Boolean? =
    when (value.trim().lowercase()) {
        "true", "yes", "1" -> true
        "false", "no", "0" -> false
        else -> null
    }

internal fun resolveUseEmulator(
    rawValue: String,
    environment: DeploymentEnvironment,
    debugBuild: Boolean,
): Boolean = debugBuild && (parseBooleanFlag(rawValue) ?: environment.isDebugOnly)

internal fun buildOperationsStreamingConfig(
    environment: DeploymentEnvironment,
    debugBuild: Boolean,
    values: AndroidFirebaseConfigValues,
): OperationsStreamingConfig {
    val projectId = values.projectId.trim()
    val applicationId = values.applicationId.trim()
    val apiKey = values.apiKey.trim()
    val senderId = values.senderId.trim()
    if (!debugBuild) {
        val missing = buildList {
            if (projectId.isEmpty()) add("TOLO_FIREBASE_PROJECT_ID")
            if (applicationId.isEmpty()) add("TOLO_FIREBASE_APP_ID")
            if (apiKey.isEmpty()) add("TOLO_FIREBASE_API_KEY")
            if (senderId.isEmpty()) add("TOLO_FIREBASE_SENDER_ID")
        }
        check(missing.isEmpty()) {
            "Release build requires Firebase configuration values: ${missing.joinToString(", ")}"
        }
    }
    return OperationsStreamingConfig(
        enabled = resolveUseEmulator(values.useEmulator, environment, debugBuild),
        host = values.emulatorHost.trim().ifBlank { "10.0.2.2" },
        port = values.firestorePort.trim().toIntOrNull() ?: 8081,
        authPort = values.authPort.trim().toIntOrNull() ?: 9099,
        projectId = projectId.ifBlank { "demo-tolo" },
        applicationId = applicationId.ifBlank { "1:1234567890:tolostaff:streaming" },
        apiKey = apiKey.ifBlank { "fake-api-key" },
        senderId = senderId.ifBlank { "1234567890" },
    )
}

internal fun deploymentEnvironmentFromConfig(
    environmentId: String,
    stackUrl: String,
    gatewayUrl: String,
    issuerUrl: String,
    resourceBaseUrl: String,
    defaultEnvironment: DeploymentEnvironment,
): DeploymentEnvironment = when (environmentId) {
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
        defaultEnvironment
    } else {
        EnvironmentCatalog.local(
            tenantUrl = stackUrl,
            gatewayUrl = gatewayUrl.ifBlank { null },
            issuerUrl = issuerUrl.ifBlank { null },
            resourceBaseUrl = resourceBaseUrl.ifBlank { null },
        )
    }
}

class ToloStaffApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val environment = deploymentEnvironment()
        OperationsFirebaseBootstrap().initialize(
            context = applicationContext,
            config = firebaseConfig(environment),
        )
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(
                PROPOSALS_CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_HIGH,
            )
                .setName(getString(R.string.notification_channel_proposals))
                .build()
        )
        val authRepository = AuthRepository()
        KoinInitializer.start(
            scope = OperationsScope(),
            environment = environment,
            authRepository = authRepository,
            pushTokenProvider = FirebasePushTokenProvider(applicationContext),
            deviceId = installationDeviceId(),
        )
        val foregroundState = KoinHelper().getAppForegroundState()
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    foregroundState.setActive(true)
                }

                override fun onStop(owner: LifecycleOwner) {
                    foregroundState.setActive(false)
                }
            }
        )
    }

    private fun installationDeviceId(): String {
        val preferences = applicationContext.getSharedPreferences(
            DEVICE_PREFERENCES_NAME,
            Context.MODE_PRIVATE,
        )
        val existing = preferences.getString(DEVICE_ID_KEY, null)?.trim()
        if (!existing.isNullOrEmpty()) {
            return existing
        }
        val generated = UUID.randomUUID().toString()
        preferences.edit().putString(DEVICE_ID_KEY, generated).apply()
        return generated
    }

    private fun deploymentEnvironment(): DeploymentEnvironment =
        deploymentEnvironmentFromConfig(
            environmentId = BuildConfig.TOLO_ENVIRONMENT_ID,
            stackUrl = BuildConfig.TOLO_STACK_URL,
            gatewayUrl = BuildConfig.TOLO_STACK_GATEWAY_URL,
            issuerUrl = BuildConfig.TOLO_STACK_ISSUER_URL,
            resourceBaseUrl = BuildConfig.TOLO_STACK_RESOURCE_BASE_URL,
            defaultEnvironment = defaultDeploymentEnvironment(),
        )

    private fun firebaseConfig(environment: DeploymentEnvironment): OperationsStreamingConfig =
        buildOperationsStreamingConfig(
            environment = environment,
            debugBuild = BuildConfig.DEBUG,
            values = AndroidFirebaseConfigValues(
                projectId = BuildConfig.TOLO_FIREBASE_PROJECT_ID,
                applicationId = BuildConfig.TOLO_FIREBASE_APP_ID,
                apiKey = BuildConfig.TOLO_FIREBASE_API_KEY,
                senderId = BuildConfig.TOLO_FIREBASE_SENDER_ID,
                emulatorHost = BuildConfig.TOLO_FIREBASE_EMULATOR_HOST,
                firestorePort = BuildConfig.TOLO_FIREBASE_FIRESTORE_PORT,
                authPort = BuildConfig.TOLO_FIREBASE_AUTH_PORT,
                useEmulator = BuildConfig.TOLO_FIREBASE_USE_EMULATOR,
            ),
        )

    private companion object {
        const val DEVICE_PREFERENCES_NAME = "tolo_staff_device"
        const val DEVICE_ID_KEY = "device_id"
        const val PROPOSALS_CHANNEL_ID = "proposals"
    }
}
