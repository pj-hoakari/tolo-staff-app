package dev.usbharu.tolo_staff

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import dev.usbharu.tolo_staff.auth.DpopKeyStore
import dev.usbharu.tolo_staff.feature.auth.AuthFailure
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.feature.auth.AuthTokens
import dev.usbharu.tolo_staff.runtime.DeploymentUrls
import dev.usbharu.tolo_staff.runtime.StackEndpointProvider
import java.io.Closeable
import java.net.HttpURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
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
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
) : Closeable {
    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var restoreRefreshJob: Job? = null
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
    private var serviceConfiguration: AuthorizationServiceConfiguration? = null
    private var serviceConfigurationIssuer: String? = null
    private var authorizationIssuerUrl: String? = null

    init {
        restore()
    }

    fun restore() {
        restoreRefreshJob?.cancel()
        val urls = endpointProvider.current
        if (urls == null) {
            repository.restore(null)
            return
        }
        val restored = vault.load(urls.issuerUrl)
        if (restored == null) {
            vault.clear()
        }
        val now = System.currentTimeMillis() / 1000
        repository.restore(restored, now)
        if (
            restored != null &&
            restored.tenantExpiresAtEpochSeconds <= now &&
            !restored.refreshToken.isNullOrBlank()
        ) {
            restoreRefreshJob = coroutineScope.launch {
                try {
                    refresh(restored)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    if (isActive) {
                        repository.fail(AuthFailure.SESSION_EXPIRED)
                    }
                }
            }
        }
    }

    fun beginAuthorization(tenantId: String, launch: (Intent) -> Unit) {
        restoreRefreshJob?.cancel()
        require(tenantId.isNotBlank()) { "tenantId must not be blank" }
        repository.startAuthorization()
        val urls = endpointProvider.current
        if (urls == null) {
            repository.fail(AuthFailure.CONFIGURATION)
            return
        }
        val issuer = Uri.parse(urls.issuerUrl)
        authorizationIssuerUrl = urls.issuerUrl
        AuthorizationServiceConfiguration.fetchFromIssuer(issuer, { configuration, error ->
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
            launch(service.getAuthorizationRequestIntent(request))
        }, connectionBuilder)
    }

    fun handleAuthorizationResult(data: Intent?) {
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
        service.performTokenRequest(response.createTokenExchangeRequest()) { tokenResponse, error ->
            if (tokenResponse?.accessToken == null || error != null) {
                repository.fail(AuthFailure.AUTHORIZATION)
                return@performTokenRequest
            }
            val subject = subjectFromJwt(tokenResponse.idToken ?: tokenResponse.accessToken.orEmpty())
            if (subject.isNullOrBlank()) {
                repository.fail(AuthFailure.AUTHORIZATION)
                return@performTokenRequest
            }
            val tokens = tokenResponse.toAuthTokens(subject)
            val issuerUrl = authorizationIssuerUrl ?: endpointProvider.current?.issuerUrl
            if (issuerUrl == null) {
                repository.fail(AuthFailure.CONFIGURATION)
                return@performTokenRequest
            }
            vault.save(tokens, issuerUrl)
            repository.authenticate(tokens)
        }
    }

    suspend fun exchangeEventAccess(tenantId: String, eventId: String): String {
        val urls = currentUrls()
        val tenantToken = ensureTenantToken()
        val configuration = configuration()
        return suspendCancellableCoroutine { continuation ->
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
            service.performTokenRequest(request) { response, error ->
                val token = response?.accessToken
                if (token.isNullOrBlank() || error != null) {
                    continuation.resumeWithException(
                        IllegalStateException(error?.message ?: "event token exchange failed")
                    )
                } else {
                    continuation.resume(token)
                }
            }
        }
    }

    suspend fun ensureTenantToken(): String {
        repository.validTenantAccessToken()?.let { return it }
        val tokens = repository.currentTokens() ?: run {
            repository.fail(AuthFailure.SESSION_EXPIRED)
            throw IllegalStateException("OIDC session is missing")
        }
        return refresh(tokens)
    }

    fun logout() {
        restoreRefreshJob?.cancel()
        vault.clear()
        repository.logout()
    }

    override fun close() {
        restoreRefreshJob?.cancel()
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

    private fun isTokenEndpoint(uri: Uri): Boolean {
        val issuer = endpointProvider.current?.issuerUrl ?: return false
        val tokenEndpoint = "${issuer.trimEnd('/')}/oauth2/token"
        val normalized = uri.toString().substringBefore('?').substringBefore('#').trimEnd('/')
        return normalized == tokenEndpoint
    }

    private fun currentUrls(): DeploymentUrls =
        endpointProvider.current ?: error("The stack URL has not been resolved yet")

    private suspend fun configuration(): AuthorizationServiceConfiguration {
        val issuer = currentUrls().issuerUrl
        serviceConfiguration?.takeIf { serviceConfigurationIssuer == issuer }?.let { return it }
        return discovery()
    }

    private suspend fun refresh(previous: AuthTokens): String {
        val refreshToken = previous.refreshToken ?: run {
            repository.fail(AuthFailure.SESSION_EXPIRED)
            throw IllegalStateException("OIDC refresh token is missing")
        }
        val configuration = configuration()
        return suspendCancellableCoroutine { continuation ->
            val request = TokenRequest.Builder(configuration, clientId)
                .setGrantType("refresh_token")
                .setRefreshToken(refreshToken)
                .build()
            service.performTokenRequest(request) { response, error ->
                if (!continuation.isActive) {
                    return@performTokenRequest
                }
                if (response?.accessToken == null || error != null) {
                    repository.fail(AuthFailure.SESSION_EXPIRED)
                    continuation.resumeWithException(
                        IllegalStateException(error?.message ?: "tenant token refresh failed")
                    )
                    return@performTokenRequest
                }
                val tokens = response.toAuthTokens(previous.subject, previous)
                repository.updateTokens(tokens)
                vault.save(tokens, currentUrls().issuerUrl)
                continuation.resume(tokens.tenantAccessToken)
            }
        }
    }

    private suspend fun discovery(): AuthorizationServiceConfiguration =
        suspendCancellableCoroutine { continuation ->
            val issuerUrl = currentUrls().issuerUrl
            AuthorizationServiceConfiguration.fetchFromIssuer(Uri.parse(issuerUrl), { configuration, error ->
                if (configuration == null || error != null) {
                    continuation.resumeWithException(
                        IllegalStateException(error?.message ?: "OIDC discovery failed")
                    )
                } else {
                    serviceConfiguration = configuration
                    serviceConfigurationIssuer = issuerUrl
                    continuation.resume(configuration)
                }
            }, connectionBuilder)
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

    private fun tenantResource(tenantId: String, resourceBaseUrl: String): String =
        "${resourceBaseUrl.trimEnd('/')}/tenants/$tenantId"

    private fun eventResource(tenantId: String, eventId: String, resourceBaseUrl: String): String =
        "${tenantResource(tenantId, resourceBaseUrl)}/events/$eventId"

    private fun subjectFromJwt(jwt: String): String? = runCatching {
        val payload = jwt.split('.')[1]
        JSONObject(
            String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
        ).getString("sub")
    }.getOrNull()

    private companion object {
        const val TOKEN_EXCHANGE_GRANT = "urn:ietf:params:oauth:grant-type:token-exchange"
        const val DPOP_HEADER = "DPoP"
    }
}
