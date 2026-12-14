package dev.usbharu.tolo_staff.feature.session

import dev.usbharu.tolo_staff.feature.tenant.TenantEventStatus

data class SessionUiState(
    val phase: SessionPhase = SessionPhase.LOADING,
    val environmentName: String = "",
    val tenantSubdomain: String = "",
    val events: List<SessionEventOption> = emptyList(),
    val selectedEventId: String? = null,
    val errorMessage: String? = null,
)

enum class SessionPhase {
    LOADING,
    EVENT_SELECTION,
    READY,
    ERROR,
}

data class SessionEventOption(
    val eventId: String,
    val name: String,
    val status: TenantEventStatus,
)
