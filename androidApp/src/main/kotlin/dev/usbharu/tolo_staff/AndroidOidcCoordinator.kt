package dev.usbharu.tolo_staff

import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.auth
import dev.usbharu.tolo_staff.auth.DpopKeyStore
import dev.usbharu.tolo_staff.feature.auth.AuthFailure
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.feature.auth.AuthTokens
import dev.usbharu.tolo_staff.runtime.DeploymentUrls
import dev.usbharu.tolo_staff.runtime.StackEndpointProvider
import dev.usbharu.tolo_staff.streaming.DeviceTokenRegistrar
import java.io.Closeable
import java.net.HttpURLConnection
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.openid.appauth.AppAuthConfiguration
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenRequest
import net.openid.appauth.TokenResponse
import net.openid.appauth.connectivity.ConnectionBuilder
import net.openid.appauth.connectivity.DefaultConnectionBuilder

internal fun normalizeOidcEndpoint(url: String): String =
    url.trim().substringBefore('?').substringBefore('#').trimEnd('/')

internal fun isTokenEndpoint(
    uri: String,
    discoveredTokenEndpoint: String?,
    issuerUrl: String?,
): Boolean {
    val normalized = normalizeOidcEndpoint(uri)
    val discovered = discoveredTokenEndpoint
        ?.takeIf { it.isNotBlank() }
        ?.let(::normalizeOidcEndpoint)
    if (discovered != null) {
        return normalized == discovered
    }
    val issuer = issuerUrl?.takeIf { it.isNotBlank() } ?: return false
    return normalized == normalizeOidcEndpoint("${issuer.trimEnd('/')}/oauth2/token")
}

@OptIn(ExperimentalEncodingApi::class)
internal fun subjectFromJwt(jwt: String): String? {
    val payload = jwt.split('.').getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
    return runCatching {
        val decoded = Base64.UrlSafe
            .withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
            .decode(payload)
            .decodeToString()
        Json.parseToJsonElement(decoded)
            .jsonObject["sub"]
            ?.jsonPrimitive
            ?.contentOrNull
            ?.takeIf { it.isNotBlank() }
    }.getOrNull()
}

internal fun tenantResource(tenantId: String, resourceBaseUrl: String): String =
    "${resourceBaseUrl.trimEnd('/')}/tenants/$tenantId"

internal fun eventResource(tenantId: String, eventId: String, resourceBaseUrl: String): String =
    "${tenantResource(tenantId, resourceBaseUrl)}/events/$eventId"

internal fun classifyTokenRefreshFailure(error: AuthorizationException?): AuthFailure {
    if (error?.type == AuthorizationException.TYPE_OAUTH_TOKEN_ERROR) {
        val oauthError = error.error?.lowercase()
        if (oauthError != "server_error" && oauthError != "temporarily_unavailable") {
            return AuthFailure.SESSION_EXPIRED
        }
    }
    return AuthFailure.NETWORK
}

internal class AndroidOidcCoordinator(
    context: Context,
    private val endpointProvider: StackEndpointProvider,
    private val clientId: String = "tolo-staff-mobile",
    private val redirectUri: String = "dev.usbharu.tolostaff:/oauth2redirect",
    private val scopes: List<String> = listOf(
        "openid",
        "profile",
        "tenant.read",
        "events.read",
        "events.operate",
    ),
    private val audience: String = "backend-api",
    private val repository: AuthRepository,
    private val dpopKeyStore: DpopKeyStore,
    private val deviceTokenRegistrar: DeviceTokenRegistrar,
) : Closeable {
    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()
    @Volatile
    private var restoreRefreshJob: Job? = null
    @Volatile
    private var serviceConfiguration: AuthorizationServiceConfiguration? = null
    @Volatile
    private var serviceConfigurationIssuer: String? = null
    @Volatile
    private var authorizationIssuerUrl: String? = null
    @Volatile
    private var authorizationTenantId: String? = null
    @Volatile
    private var activeTenantId: String? = null
    @Volatile
    private var closed = false
    private val connectionBuilder = ConnectionBuilder { uri ->
        val connection = openConnection(uri)
        if (isTokenEndpoint(uri)) {
            connection.setRequestProperty(
                DPOP_HEADER,
                dpopKeyStore.proof(method = "POST", url = uri.toString()),
            )
        }
        connection
    }
    private val appAuthConfiguration = AppAuthConfiguration.Builder()
        .setConnectionBuilder(connectionBuilder)
        .setSkipIssuerHttpsCheck(BuildConfig.DEBUG)
        .build()
    private val service = AuthorizationService(context, appAuthConfiguration)
    private val vault = AndroidAuthVault(context)

    init {
        restore()
    }

    fun restore(tenantId: String? = null) {
        restoreRefreshJob?.cancel()
        restoreRefreshJob = null
        activeTenantId = tenantId
        val urls = endpointProvider.current
        if (urls == null) {
            repository.restore(null)
            return
        }
        val now = System.currentTimeMillis() / 1000
        when (val result = vault.load(urls.issuerUrl, tenantId)) {
            is LoadResult.Found -> {
                val restored = result.tokens
                repository.restore(restored, now)
                if (
                    restored.tenantExpiresAtEpochSeconds <= now &&
                    !restored.refreshToken.isNullOrBlank()
                ) {
                    restoreRefreshJob = coroutineScope.launch {
                        try {
                            refresh(restored)
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (_: Throwable) {
                            // refresh() records the failure without wiping tokens on transient errors.
                        }
                    }
                }
            }
            LoadResult.NotFound,
            LoadResult.Mismatch,
            -> {
                vault.clear()
                repository.restore(null)
            }
            is LoadResult.Error -> {
                // Transient KeyStore failures must not erase the stored session.
                repository.restore(null)
            }
        }
    }

    fun beginAuthorization(tenantId: String, launch: (Intent) -> Unit) {
        restoreRefreshJob?.cancel()
        restoreRefreshJob = null
        require(tenantId.isNotBlank()) { "tenantId must not be blank" }
        if (closed) {
            repository.fail(AuthFailure.CONFIGURATION)
            return
        }
        repository.startAuthorization()
        val urls = endpointProvider.current
        if (urls == null) {
            repository.fail(AuthFailure.CONFIGURATION)
            return
        }
        val issuer = Uri.parse(urls.issuerUrl)
        authorizationIssuerUrl = urls.issuerUrl
        authorizationTenantId = tenantId
        activeTenantId = tenantId
        AuthorizationServiceConfiguration.fetchFromIssuer(issuer, { configuration, error ->
            if (closed) {
                return@fetchFromIssuer
            }
            if (configuration == null || error != null) {
                repository.fail(AuthFailure.CONFIGURATION)
                return@fetchFromIssuer
            }
            serviceConfiguration = configuration
            serviceConfigurationIssuer = urls.issuerUrl
            val request = AuthorizationRequest.Builder(
                configuration,
                clientId,
                ResponseTypeValues.CODE,
                Uri.parse(redirectUri),
            )
                .setScopes(scopes)
                .setAdditionalParameters(
                    mapOf(
                        "audience" to audience,
                        "resource" to tenantResource(tenantId, urls.resourceBaseUrl),
                    )
                )
                .build()
            try {
                val intent = service.getAuthorizationRequestIntent(request)
                launch(intent)
            } catch (_: Throwable) {
                if (!closed) {
                    repository.fail(AuthFailure.CONFIGURATION)
                }
            }
        }, connectionBuilder)
    }

    fun handleAuthorizationResult(data: Intent?) {
        if (closed) {
            return
        }
        if (data == null) {
            repository.fail(AuthFailure.CANCELLED)
            return
        }
        val response = AuthorizationResponse.fromIntent(data)
        if (response == null) {
            val exception = AuthorizationException.fromIntent(data)
            repository.fail(
                if (exception?.code == AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW.code) {
                    AuthFailure.CANCELLED
                } else {
                    AuthFailure.AUTHORIZATION
                }
            )
            return
        }
        try {
            service.performTokenRequest(response.createTokenExchangeRequest()) { tokenResponse, error ->
                if (closed) {
                    return@performTokenRequest
                }
                val idToken = tokenResponse?.idToken?.takeIf { it.isNotBlank() }
                if (error != null || tokenResponse?.accessToken.isNullOrBlank() || idToken == null) {
                    repository.fail(AuthFailure.AUTHORIZATION)
                    return@performTokenRequest
                }
                val subject = subjectFromJwt(idToken)
                if (subject.isNullOrBlank()) {
                    repository.fail(AuthFailure.AUTHORIZATION)
                    return@performTokenRequest
                }
                val issuerUrl = authorizationIssuerUrl ?: endpointProvider.current?.issuerUrl
                if (issuerUrl == null) {
                    repository.fail(AuthFailure.CONFIGURATION)
                    return@performTokenRequest
                }
                val tokens = tokenResponse.toAuthTokens(subject)
                val saveResult = runCatching {
                    vault.save(tokens, issuerUrl, authorizationTenantId ?: activeTenantId)
                }
                if (saveResult.isFailure) {
                    repository.fail(AuthFailure.CONFIGURATION)
                    return@performTokenRequest
                }
                repository.authenticate(tokens)
            }
        } catch (_: Throwable) {
            if (!closed) {
                repository.fail(AuthFailure.AUTHORIZATION)
            }
        }
    }

    suspend fun exchangeEventAccess(tenantId: String, eventId: String): String {
        activeTenantId = tenantId
        val urls = currentUrls()
        val tenantToken = ensureTenantToken()
        val configuration = configuration()
        return suspendCancellableCoroutine { continuation ->
            if (!continuation.isActive) {
                return@suspendCancellableCoroutine
            }
            val request = TokenRequest.Builder(configuration, clientId)
                .setGrantType(TOKEN_EXCHANGE_GRANT)
                .setScope(scopes.filter { it.startsWith("events.") }.joinToString(" "))
                .setAdditionalParameters(
                    mapOf(
                        "subject_token" to tenantToken,
                        "subject_token_type" to "urn:ietf:params:oauth:token-type:access_token",
                        "audience" to audience,
                        "resource" to eventResource(tenantId, eventId, urls.resourceBaseUrl),
                    )
                )
                .build()
            try {
                service.performTokenRequest(request) { response, error ->
                    if (!continuation.isActive) {
                        return@performTokenRequest
                    }
                    val token = response?.accessToken
                    if (token.isNullOrBlank() || error != null) {
                        continuation.resumeWithException(
                            IllegalStateException(error?.message ?: "event token exchange failed")
                        )
                    } else {
                        continuation.resume(token)
                    }
                }
            } catch (throwable: Throwable) {
                if (continuation.isActive) {
                    continuation.resumeWithException(throwable)
                }
            }
        }
    }

    suspend fun ensureTenantToken(): String {
        repository.validTenantAccessToken()?.let { return it }
        return refreshMutex.withLock {
            repository.validTenantAccessToken()?.let { return@withLock it }
            val tokens = repository.currentTokens() ?: run {
                repository.fail(AuthFailure.SESSION_EXPIRED)
                throw IllegalStateException("OIDC session is missing")
            }
            refreshLocked(tokens)
        }
    }

    fun logout() {
        restoreRefreshJob?.cancel()
        restoreRefreshJob = null
        deviceTokenRegistrar.unregister()
        runCatching { vault.clear() }
        runCatching {
            coroutineScope.launch {
                runCatching { Firebase.auth.signOut() }
            }
        }
        runCatching { dpopKeyStore.reset() }
        activeTenantId = null
        authorizationTenantId = null
        repository.logout()
    }

    override fun close() {
        if (closed) {
            return
        }
        closed = true
        restoreRefreshJob?.cancel()
        restoreRefreshJob = null
        coroutineScope.cancel()
        service.dispose()
    }

    private fun openConnection(uri: Uri): HttpURLConnection {
        val issuer = Uri.parse(currentUrls().issuerUrl)
        return if (BuildConfig.DEBUG && issuer.scheme == "http") {
            LocalDevelopmentConnectionBuilder(issuer).openConnection(uri)
        } else {
            DefaultConnectionBuilder.INSTANCE.openConnection(uri)
        }
    }

    private fun isTokenEndpoint(uri: Uri): Boolean =
        isTokenEndpoint(
            uri.toString(),
            serviceConfiguration?.tokenEndpoint?.toString(),
            endpointProvider.current?.issuerUrl,
        )

    private fun currentUrls(): DeploymentUrls =
        endpointProvider.current ?: error("The stack URL has not been resolved yet")

    private suspend fun configuration(): AuthorizationServiceConfiguration {
        val issuer = currentUrls().issuerUrl
        serviceConfiguration?.takeIf { serviceConfigurationIssuer == issuer }?.let { return it }
        return discovery()
    }

    private suspend fun refresh(previous: AuthTokens): String =
        refreshMutex.withLock {
            repository.validTenantAccessToken()?.let { return@withLock it }
            refreshLocked(previous)
        }

    private suspend fun refreshLocked(previous: AuthTokens): String {
        val refreshToken = previous.refreshToken ?: run {
            repository.fail(AuthFailure.SESSION_EXPIRED)
            throw IllegalStateException("OIDC refresh token is missing")
        }
        val configuration = try {
            configuration()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            repository.fail(AuthFailure.NETWORK)
            throw throwable
        }
        return suspendCancellableCoroutine { continuation ->
            if (!continuation.isActive) {
                return@suspendCancellableCoroutine
            }
            val request = TokenRequest.Builder(configuration, clientId)
                .setGrantType("refresh_token")
                .setRefreshToken(refreshToken)
                .build()
            try {
                service.performTokenRequest(request) { response, error ->
                    if (!continuation.isActive) {
                        return@performTokenRequest
                    }
                    if (closed) {
                        continuation.cancel()
                        return@performTokenRequest
                    }
                    val accessToken = response?.accessToken
                    if (response == null || accessToken.isNullOrBlank() || error != null) {
                        repository.fail(classifyTokenRefreshFailure(error))
                        continuation.resumeWithException(
                            IllegalStateException(error?.message ?: "tenant token refresh failed")
                        )
                        return@performTokenRequest
                    }
                    val refreshedIdToken = response.idToken?.takeIf { it.isNotBlank() }
                    if (refreshedIdToken != null) {
                        val refreshedSubject = subjectFromJwt(refreshedIdToken)
                        if (refreshedSubject.isNullOrBlank() || refreshedSubject != previous.subject) {
                            repository.fail(AuthFailure.SESSION_EXPIRED)
                            continuation.resumeWithException(
                                IllegalStateException("refreshed ID token subject does not match the session")
                            )
                            return@performTokenRequest
                        }
                    }
                    val tokens = response.toAuthTokens(previous.subject, previous)
                    val saveResult = runCatching {
                        vault.save(tokens, currentUrls().issuerUrl, activeTenantId)
                    }
                    if (saveResult.isFailure) {
                        repository.fail(AuthFailure.CONFIGURATION)
                        continuation.resumeWithException(
                            IllegalStateException(
                                "failed to persist refreshed OIDC tokens",
                                saveResult.exceptionOrNull(),
                            )
                        )
                        return@performTokenRequest
                    }
                    repository.updateTokens(tokens)
                    continuation.resume(tokens.tenantAccessToken)
                }
            } catch (throwable: Throwable) {
                if (continuation.isActive) {
                    repository.fail(AuthFailure.NETWORK)
                    continuation.resumeWithException(throwable)
                }
            }
        }
    }

    private suspend fun discovery(): AuthorizationServiceConfiguration =
        suspendCancellableCoroutine { continuation ->
            if (!continuation.isActive) {
                return@suspendCancellableCoroutine
            }
            val issuerUrl = currentUrls().issuerUrl
            try {
                AuthorizationServiceConfiguration.fetchFromIssuer(
                    Uri.parse(issuerUrl),
                    { configuration, error ->
                        if (!continuation.isActive || closed) {
                            return@fetchFromIssuer
                        }
                        if (configuration == null || error != null) {
                            continuation.resumeWithException(
                                IllegalStateException(error?.message ?: "OIDC discovery failed")
                            )
                        } else {
                            serviceConfiguration = configuration
                            serviceConfigurationIssuer = issuerUrl
                            continuation.resume(configuration)
                        }
                    },
                    connectionBuilder,
                )
            } catch (throwable: Throwable) {
                if (continuation.isActive) {
                    continuation.resumeWithException(throwable)
                }
            }
        }

    private fun TokenResponse.toAuthTokens(
        subject: String,
        previous: AuthTokens? = null,
    ): AuthTokens {
        val now = System.currentTimeMillis() / 1000
        return AuthTokens(
            tenantAccessToken = accessToken.orEmpty(),
            tenantExpiresAtEpochSeconds = accessTokenExpirationTime?.div(1000) ?: now + 900,
            refreshToken = refreshToken?.takeIf { it.isNotBlank() } ?: previous?.refreshToken,
            idToken = idToken?.takeIf { it.isNotBlank() } ?: previous?.idToken,
            subject = subject,
        )
    }

    private companion object {
        const val TOKEN_EXCHANGE_GRANT = "urn:ietf:params:oauth:grant-type:token-exchange"
        const val DPOP_HEADER = "DPoP"
    }
}
