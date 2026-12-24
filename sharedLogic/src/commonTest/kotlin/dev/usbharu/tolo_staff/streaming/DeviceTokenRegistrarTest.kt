package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.feature.auth.AuthFailure
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.feature.auth.AuthTokens
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import tolo.notification.v1.DeviceTokenService
import tolo.notification.v1.RegisterDeviceTokenRequest
import tolo.notification.v1.RegisterDeviceTokenResponse
import tolo.notification.v1.UnregisterDeviceTokenRequest
import tolo.notification.v1.UnregisterDeviceTokenResponse
import tolo.notification.v1.invoke

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceTokenRegistrarTest {
    private val session = OperationsSession(OperationsScope())
    private val authRepository = AuthRepository()
    private val tokens = FakePushTokenProvider()
    private val service = RecordingDeviceTokenService(session)

    @Test
    fun `registers the current token once authenticated with a resolved tenant`() = runTest {
        createRegistrar()
        advanceUntilIdle()
        assertEquals(emptyList(), service.calls)

        login()
        advanceUntilIdle()

        assertEquals(listOf("register device-1 fcm-1 as access-user-1"), service.calls)
    }

    @Test
    fun `a token that arrives before login is registered at login`() = runTest {
        val registrar = createRegistrar()
        registrar.onTokenRefreshed()
        advanceUntilIdle()
        assertEquals(emptyList(), service.calls)

        login()
        advanceUntilIdle()

        assertEquals(listOf("register device-1 fcm-1 as access-user-1"), service.calls)
    }

    @Test
    fun `registers again on rotation but not on access token refresh`() = runTest {
        val registrar = createRegistrar()
        login()
        advanceUntilIdle()

        session.updateTenantAccessToken("access-refreshed")
        advanceUntilIdle()
        assertEquals(1, service.calls.size)

        tokens.rotate()
        registrar.onTokenRefreshed()
        advanceUntilIdle()

        assertEquals("register device-1 fcm-2 as access-refreshed", service.calls.last())
        assertEquals(2, service.calls.size)
    }

    @Test
    fun `failures to get or register a token are retried on the next rotation`() = runTest {
        val registrar = createRegistrar()
        tokens.failure = IllegalStateException("no Play services")
        login()
        advanceUntilIdle()
        assertEquals(emptyList(), service.calls)

        tokens.failure = null
        service.failure = IllegalStateException("unavailable")
        registrar.onTokenRefreshed()
        advanceUntilIdle()

        service.failure = null
        registrar.onTokenRefreshed()
        advanceUntilIdle()

        assertEquals(2, service.calls.size)
    }

    @Test
    fun `logout unregisters before the access token is cleared and the next login gets a fresh token`() = runTest {
        val registrar = createRegistrar()
        login()
        advanceUntilIdle()

        logout(registrar)
        advanceUntilIdle()

        assertEquals("unregister device-1 as access-user-1", service.calls.last())
        assertEquals(null, tokens.current)

        login("user-2")
        advanceUntilIdle()

        assertEquals("register device-1 fcm-2 as access-user-2", service.calls.last())
        assertEquals(3, service.calls.size)
    }

    @Test
    fun `an unanswered unregistration still deletes the local token and only delays the next registration`() = runTest {
        val registrar = createRegistrar()
        login()
        advanceUntilIdle()

        service.hangOnUnregister = true
        logout(registrar)
        testScheduler.advanceTimeBy(1)
        assertEquals(null, tokens.current)

        login()
        testScheduler.advanceTimeBy(1)
        assertEquals("unregister device-1 as access-user-1", service.calls.last())
        advanceUntilIdle()

        assertEquals("register device-1 fcm-2 as access-user-1", service.calls.last())
    }

    @Test
    fun `an expired session deletes the local token without calling the server`() = runTest {
        createRegistrar()
        login()
        advanceUntilIdle()

        authRepository.fail(AuthFailure.SESSION_EXPIRED)
        session.clearAuth()
        advanceUntilIdle()

        assertEquals(null, tokens.current)
        assertEquals(1, service.calls.size)
    }

    @Test
    fun `a transient authentication failure keeps the local token`() = runTest {
        createRegistrar()
        login()
        advanceUntilIdle()

        authRepository.fail(AuthFailure.NETWORK)
        session.clearAuth()
        advanceUntilIdle()

        assertEquals("fcm-1", tokens.current)
    }

    @Test
    fun `a different user never inherits the previous token`() = runTest {
        createRegistrar()
        login("user-1")
        advanceUntilIdle()
        session.clearAuth()

        login("user-2")
        advanceUntilIdle()

        assertEquals("register device-1 fcm-2 as access-user-2", service.calls.last())
    }

    @Test
    fun `unregister fixes the gateway URL and credentials before it returns`() = runTest {
        var gatewayUrl = "https://old.example"
        var dpopKey = "old-key"
        val accessToken = dpopBoundJwt()
        val captured = CompletableDeferred<HttpRequestData>()
        val client = ConnectCommunicationClient(
            gatewayUrlProvider = { gatewayUrl },
            metadataProvider = { mapOf("authorization" to "Bearer ${session.current.tenantAccessToken}") },
            dpopProofProvider = { _, _, _ -> dpopKey },
            httpClient = HttpClient(
                MockEngine { request ->
                    if (request.url.encodedPath.endsWith("/UnregisterDeviceToken")) captured.complete(request)
                    respond("", headers = headersOf(HttpHeaders.ContentType, "application/proto"))
                }
            ),
        )
        session.bindTenant("tenant-1")
        session.updateTenantAccessToken(accessToken)
        val registrar = DeviceTokenRegistrar(
            session = session,
            authRepository = authRepository,
            deviceTokenService = client.deviceTokenService,
            pushTokenProvider = tokens,
            deviceId = "device-1",
            coroutineContext = Dispatchers.Default,
        )

        registrar.unregister()
        session.clear()
        gatewayUrl = "https://new.example"
        dpopKey = "new-key"

        val request = captured.await()
        assertEquals(
            "https://old.example/tolo.notification.v1.DeviceTokenService/UnregisterDeviceToken",
            request.url.toString(),
        )
        assertEquals("Bearer $accessToken", request.headers[HttpHeaders.Authorization])
        assertEquals("old-key", request.headers["DPoP"])
    }

    private fun TestScope.createRegistrar() = DeviceTokenRegistrar(
        session = session,
        authRepository = authRepository,
        deviceTokenService = service,
        pushTokenProvider = tokens,
        deviceId = "device-1",
        coroutineContext = StandardTestDispatcher(testScheduler),
    )

    private fun login(subject: String = "user-1") {
        authRepository.authenticate(
            AuthTokens(
                tenantAccessToken = "access-$subject",
                tenantExpiresAtEpochSeconds = Long.MAX_VALUE,
                subject = subject,
            )
        )
        session.bindTenant("tenant-1")
        session.updateTenantAccessToken("access-$subject")
    }

    private fun logout(registrar: DeviceTokenRegistrar) {
        registrar.unregister()
        authRepository.logout()
        session.clearAuth()
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun dpopBoundJwt(): String {
        val payload = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
            .encode("""{"sub":"user-1","cnf":{"jkt":"thumbprint"}}""".encodeToByteArray())
        return "header.$payload.signature"
    }
}

internal class FakePushTokenProvider : PushTokenProvider {
    private var generation = 0
    var current: String? = null
        private set
    var failure: Throwable? = null

    override suspend fun token(): String {
        failure?.let { throw it }
        return current ?: "fcm-${++generation}".also { current = it }
    }

    override suspend fun deleteToken() {
        current = null
    }

    fun rotate() {
        current = "fcm-${++generation}"
    }
}

internal class RecordingDeviceTokenService(
    private val session: OperationsSession,
) : DeviceTokenService {
    val calls = mutableListOf<String>()
    var failure: Throwable? = null
    var hangOnUnregister = false
    var onUnregister: () -> Unit = {}

    override suspend fun registerDeviceToken(message: RegisterDeviceTokenRequest): RegisterDeviceTokenResponse {
        calls += "register ${message.deviceId} ${message.fcmToken} as ${session.current.tenantAccessToken}"
        failure?.let { throw it }
        return RegisterDeviceTokenResponse {}
    }

    override suspend fun unregisterDeviceToken(message: UnregisterDeviceTokenRequest): UnregisterDeviceTokenResponse {
        calls += "unregister ${message.deviceId} as ${session.current.tenantAccessToken}"
        onUnregister()
        if (hangOnUnregister) awaitCancellation()
        return UnregisterDeviceTokenResponse {}
    }
}
