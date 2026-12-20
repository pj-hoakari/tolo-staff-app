package dev.usbharu.tolo_staff.feature.auth

enum class AuthPhase {
    RESTORING,
    SIGNED_OUT,
    AUTHORIZING,
    AUTHENTICATED,
    ERROR,
}

enum class AuthFailure {
    CANCELLED,
    CONFIGURATION,
    NETWORK,
    AUTHORIZATION,
    TOKEN_EXCHANGE,
    SESSION_EXPIRED,
}

data class AuthTokens(
    val tenantAccessToken: String,
    val tenantExpiresAtEpochSeconds: Long,
    val refreshToken: String? = null,
    val idToken: String? = null,
    val subject: String,
) {
    override fun toString(): String =
        "AuthTokens(tenantAccessToken=redacted, tenantExpiresAtEpochSeconds=$tenantExpiresAtEpochSeconds, " +
            "refreshToken=${refreshToken?.let { "redacted" }}, idToken=${idToken?.let { "redacted" }}, subject=$subject)"
}

data class AuthUiState(
    val phase: AuthPhase = AuthPhase.RESTORING,
    val subject: String? = null,
    val failure: AuthFailure? = null,
) {
    val isAuthenticated: Boolean
        get() = phase == AuthPhase.AUTHENTICATED

    override fun toString(): String = "AuthUiState(phase=$phase, subject=$subject, failure=$failure)"
}

data class EventAccessToken(
    val eventId: String,
    val accessToken: String,
    val expiresAtEpochSeconds: Long,
)
