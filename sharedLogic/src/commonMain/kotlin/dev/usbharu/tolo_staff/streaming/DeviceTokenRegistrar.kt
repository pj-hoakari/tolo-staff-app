package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.logging.AppLogger
import kotlin.concurrent.Volatile
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import tolo.notification.v1.DeviceTokenService
import tolo.notification.v1.RegisterDeviceTokenRequest
import tolo.notification.v1.UnregisterDeviceTokenRequest
import tolo.notification.v1.invoke

interface PushTokenProvider {
    suspend fun token(): String

    suspend fun deleteToken()
}

class DeviceTokenRegistrar(
    private val session: OperationsSession,
    authRepository: AuthRepository,
    private val deviceTokenService: DeviceTokenService,
    private val pushTokenProvider: PushTokenProvider,
    private val deviceId: String,
    coroutineContext: CoroutineContext = Dispatchers.Default,
) {
    private data class Trigger(
        val tenantId: String?,
        val subject: String?,
        val tokenRefreshCount: Int,
    )

    private val logger = AppLogger.withTag("DeviceTokenRegistrar")
    private val coroutineScope = CoroutineScope(SupervisorJob() + coroutineContext)
    private val tokenRefreshCount = MutableStateFlow(0)

    @Volatile
    private var cleanup: Job? = null

    init {
        coroutineScope.launch {
            var previousSubject: String? = null
            combine(session.scope, authRepository.tokensFlow, tokenRefreshCount) { scope, tokens, count ->
                Trigger(
                    tenantId = scope.tenantId.takeIf { it.isNotBlank() && scope.tenantAccessToken.isNotBlank() },
                    subject = tokens?.subject,
                    tokenRefreshCount = count,
                )
            }.distinctUntilChanged().collectLatest { trigger ->
                if (previousSubject != null && previousSubject != trigger.subject) {
                    cleanUp(unregister = false)
                }
                previousSubject = trigger.subject
                if (trigger.tenantId != null && trigger.subject != null) {
                    cleanup?.join()
                    register()
                }
            }
        }
    }

    fun onTokenRefreshed() {
        tokenRefreshCount.update { it + 1 }
    }

    fun unregister() {
        if (session.current.tenantAccessToken.isNotBlank()) {
            cleanUp(unregister = true)
        }
    }

    private fun cleanUp(unregister: Boolean) {
        val previous = cleanup
        cleanup = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (unregister) {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    attempt("Device token unregistration") {
                        deviceTokenService.unregisterDeviceToken(
                            UnregisterDeviceTokenRequest { deviceId = this@DeviceTokenRegistrar.deviceId }
                        )
                    }
                }
            }
            previous?.join()
            attempt("FCM token deletion") { pushTokenProvider.deleteToken() }
        }
    }

    private suspend fun register() = attempt("Device token registration") {
        val token = pushTokenProvider.token()
        deviceTokenService.registerDeviceToken(
            RegisterDeviceTokenRequest {
                deviceId = this@DeviceTokenRegistrar.deviceId
                fcmToken = token
            }
        )
    }

    private suspend fun attempt(action: String, block: suspend () -> Unit) {
        try {
            withTimeout(ATTEMPT_TIMEOUT) { block() }
            logger.info { "$action completed: deviceId=$deviceId" }
        } catch (timeout: TimeoutCancellationException) {
            logger.warn { "$action timed out: deviceId=$deviceId" }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            logger.warn(throwable) { "$action failed: deviceId=$deviceId" }
        }
    }

    private companion object {
        val ATTEMPT_TIMEOUT = 10.seconds
    }
}
