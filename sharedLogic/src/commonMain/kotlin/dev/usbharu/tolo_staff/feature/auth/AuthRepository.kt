package dev.usbharu.tolo_staff.feature.auth

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlin.time.Clock
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class AuthRepository {
    private data class AuthSnapshot(
        val state: AuthUiState = AuthUiState(),
        val tokens: AuthTokens? = null,
    )

    private val logger = AppLogger.withTag("AuthRepository")
    private val _snapshot = MutableStateFlow(AuthSnapshot())

    val state: StateFlow<AuthUiState> = SnapshotStateFlow(_snapshot) { it.state }
    val tokensFlow: StateFlow<AuthTokens?> = SnapshotStateFlow(_snapshot) { it.tokens }

    fun restore(
        restoredTokens: AuthTokens?,
        nowEpochSeconds: Long = Clock.System.now().epochSeconds,
    ) {
        logger.info { "OIDC session restoration started: tokenPresent=${restoredTokens != null}" }
        if (restoredTokens == null) {
            _snapshot.value = AuthSnapshot(
                state = AuthUiState(phase = AuthPhase.SIGNED_OUT),
                tokens = null,
            )
            logger.info { "OIDC session restoration completed: authenticated=false" }
            return
        }
        if (restoredTokens.tenantExpiresAtEpochSeconds <= nowEpochSeconds + TOKEN_EXPIRY_LEEWAY_SECONDS) {
            if (restoredTokens.refreshToken.isNullOrBlank()) {
                _snapshot.value = AuthSnapshot(
                    state = AuthUiState(phase = AuthPhase.SIGNED_OUT),
                    tokens = null,
                )
                logger.info { "OIDC session restoration completed: authenticated=false, reason=expired" }
                return
            }
            _snapshot.value = AuthSnapshot(
                state = AuthUiState(
                    phase = AuthPhase.RESTORING,
                    subject = restoredTokens.subject,
                ),
                tokens = restoredTokens,
            )
            logger.info {
                "OIDC session restoration requires refresh: subject=${restoredTokens.subject}"
            }
            return
        }
        _snapshot.value = AuthSnapshot(
            state = AuthUiState(
                phase = AuthPhase.AUTHENTICATED,
                subject = restoredTokens.subject,
            ),
            tokens = restoredTokens,
        )
        logger.info { "OIDC session restoration completed: authenticated=true, subject=${restoredTokens.subject}" }
    }

    fun restoreWithoutSession() {
        _snapshot.value = AuthSnapshot(
            state = AuthUiState(phase = AuthPhase.SIGNED_OUT),
            tokens = null,
        )
    }

    fun startAuthorization() {
        logger.info { "OIDC authorization started" }
        _snapshot.update { current ->
            current.copy(state = AuthUiState(phase = AuthPhase.AUTHORIZING))
        }
    }

    fun authenticate(newTokens: AuthTokens) {
        require(newTokens.subject.isNotBlank()) { "OIDC subject must not be blank" }
        _snapshot.value = AuthSnapshot(
            state = AuthUiState(
                phase = AuthPhase.AUTHENTICATED,
                subject = newTokens.subject,
            ),
            tokens = newTokens,
        )
        logger.info { "OIDC authentication completed: subject=${newTokens.subject}" }
    }

    fun updateTokens(newTokens: AuthTokens) {
        _snapshot.value = AuthSnapshot(
            state = AuthUiState(
                phase = AuthPhase.AUTHENTICATED,
                subject = newTokens.subject,
            ),
            tokens = newTokens,
        )
        logger.info { "OIDC tokens refreshed: subject=${newTokens.subject}" }
    }

    fun fail(failure: AuthFailure) {
        _snapshot.update { current ->
            AuthSnapshot(
                state = AuthUiState(
                    phase = if (failure == AuthFailure.CANCELLED || failure == AuthFailure.SESSION_EXPIRED) {
                        AuthPhase.SIGNED_OUT
                    } else {
                        AuthPhase.ERROR
                    },
                    failure = failure,
                ),
                tokens = if (failure == AuthFailure.SESSION_EXPIRED) null else current.tokens,
            )
        }
        logger.warn { "OIDC authentication failed: reason=$failure" }
    }

    fun logout() {
        logger.info { "OIDC logout started" }
        _snapshot.value = AuthSnapshot(
            state = AuthUiState(phase = AuthPhase.SIGNED_OUT),
            tokens = null,
        )
        logger.info { "OIDC logout completed" }
    }

    fun currentTokens(): AuthTokens? = _snapshot.value.tokens

    fun validTenantAccessToken(
        nowEpochSeconds: Long = Clock.System.now().epochSeconds,
        leewaySeconds: Long = TOKEN_EXPIRY_LEEWAY_SECONDS,
    ): String? = _snapshot.value.tokens
        ?.takeIf { it.tenantExpiresAtEpochSeconds > nowEpochSeconds + leewaySeconds }
        ?.tenantAccessToken

    fun needsTenantRefresh(
        nowEpochSeconds: Long = Clock.System.now().epochSeconds,
        leewaySeconds: Long = 60,
    ): Boolean = _snapshot.value.tokens
        ?.tenantExpiresAtEpochSeconds
        ?.let { it <= nowEpochSeconds + leewaySeconds }
        ?: false

    private companion object {
        const val TOKEN_EXPIRY_LEEWAY_SECONDS = 30L
    }
}

@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
private class SnapshotStateFlow<T, R>(
    private val source: StateFlow<T>,
    private val transform: (T) -> R,
) : StateFlow<R> {
    override val replayCache: List<R>
        get() = listOf(value)

    override val value: R
        get() = transform(source.value)

    override suspend fun collect(collector: FlowCollector<R>): Nothing {
        source.map(transform).distinctUntilChanged().collect(collector)
        throw IllegalStateException("StateFlow collection never completes normally")
    }
}
