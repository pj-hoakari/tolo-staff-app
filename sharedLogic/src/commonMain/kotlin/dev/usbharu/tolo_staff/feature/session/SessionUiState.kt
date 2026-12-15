package dev.usbharu.tolo_staff.feature.session

import dev.usbharu.tolo_staff.feature.tenant.TenantEventStatus

data class SessionUiState(
    val phase: SessionPhase = SessionPhase.LOADING,
    val environmentName: String = "",
    val tenantSubdomain: String = "",
    val tenantId: String = "",
    val tenantUrlInput: String = "",
    val events: List<SessionEventOption> = emptyList(),
    val selectedEventId: String? = null,
    val pendingEventId: String? = null,
    val errorMessage: String? = null,
)

enum class SessionPhase {
    RESTORING,
    TENANT_INPUT,
    AUTH_REQUIRED,
    AUTHORIZING,
    LOADING,
    EVENT_SELECTION,
    EXCHANGING_EVENT,
    READY,
    ERROR,
}

data class SessionEventOption(
    val eventId: String,
    val name: String,
    val status: TenantEventStatus,
    val venueName: String = "",
    val startTimeIso: String = "",
    val endTimeIso: String = "",
)
