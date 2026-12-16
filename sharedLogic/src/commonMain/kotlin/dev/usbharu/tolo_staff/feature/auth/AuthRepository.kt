package dev.usbharu.tolo_staff.feature.auth

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlin.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AuthRepository {
    private val logger = AppLogger.withTag("AuthRepository")
    private val _state = MutableStateFlow(AuthUiState())
    private var tokens: AuthTokens? = null

    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    fun restore(
        restoredTokens: AuthTokens?,
        nowEpochSeconds: Long = Clock.System.now().epochSeconds,
    ) {
        logger.info { "OIDC session restoration started: tokenPresent=${restoredTokens != null}" }
        if (restoredTokens == null) {
            tokens = null
            _state.value = AuthUiState(phase = AuthPhase.SIGNED_OUT)
            logger.info { "OIDC session restoration completed: authenticated=false" }
            return
        }
        if (restoredTokens.tenantExpiresAtEpochSeconds <= nowEpochSeconds) {
            if (restoredTokens.refreshToken.isNullOrBlank()) {
                tokens = null
                _state.value = AuthUiState(phase = AuthPhase.SIGNED_OUT)
                logger.info { "OIDC session restoration completed: authenticated=false, reason=expired" }
                return
            }
            tokens = restoredTokens
            _state.value = AuthUiState(
                phase = AuthPhase.RESTORING,
                subject = restoredTokens.subject,
            )
            logger.info {
                "OIDC session restoration requires refresh: subject=${restoredTokens.subject}"
            }
            return
        }
        tokens = restoredTokens
        _state.value = AuthUiState(
            phase = AuthPhase.AUTHENTICATED,
            subject = restoredTokens.subject,
        )
        logger.info { "OIDC session restoration completed: authenticated=true, subject=${restoredTokens.subject}" }
    }

    fun restoreWithoutSession() {
        tokens = null
        _state.value = AuthUiState(phase = AuthPhase.SIGNED_OUT)
    }

    fun startAuthorization() {
        logger.info { "OIDC authorization started" }
        _state.value = AuthUiState(phase = AuthPhase.AUTHORIZING)
    }

    fun authenticate(newTokens: AuthTokens) {
        require(newTokens.subject.isNotBlank()) { "OIDC subject must not be blank" }
        tokens = newTokens
        _state.value = AuthUiState(
            phase = AuthPhase.AUTHENTICATED,
            subject = newTokens.subject,
        )
        logger.info { "OIDC authentication completed: subject=${newTokens.subject}" }
    }

    fun updateTokens(newTokens: AuthTokens) {
        tokens = newTokens
        _state.value = AuthUiState(
            phase = AuthPhase.AUTHENTICATED,
            subject = newTokens.subject,
        )
        logger.info { "OIDC tokens refreshed: subject=${newTokens.subject}" }
    }

    fun fail(failure: AuthFailure) {
        if (failure == AuthFailure.SESSION_EXPIRED) {
            tokens = null
        }
        _state.value = AuthUiState(
            phase = if (failure == AuthFailure.CANCELLED || failure == AuthFailure.SESSION_EXPIRED) {
                AuthPhase.SIGNED_OUT
            } else {
                AuthPhase.ERROR
            },
            failure = failure,
        )
        logger.warn { "OIDC authentication failed: reason=$failure" }
    }

    fun logout() {
        logger.info { "OIDC logout started" }
        tokens = null
        _state.value = AuthUiState(phase = AuthPhase.SIGNED_OUT)
        logger.info { "OIDC logout completed" }
    }

    fun currentTokens(): AuthTokens? = tokens

    fun validTenantAccessToken(
        nowEpochSeconds: Long = Clock.System.now().epochSeconds,
        leewaySeconds: Long = 30,
    ): String? = tokens
        ?.takeIf { it.tenantExpiresAtEpochSeconds > nowEpochSeconds + leewaySeconds }
        ?.tenantAccessToken

    fun needsTenantRefresh(
        nowEpochSeconds: Long = Clock.System.now().epochSeconds,
        leewaySeconds: Long = 60,
    ): Boolean = tokens
        ?.tenantExpiresAtEpochSeconds
        ?.let { it <= nowEpochSeconds + leewaySeconds }
        ?: false
}
