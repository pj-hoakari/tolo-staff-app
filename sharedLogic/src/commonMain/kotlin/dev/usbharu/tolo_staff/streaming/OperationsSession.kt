package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holds the tenant and event the app currently works in.
 *
 * The app starts with an empty scope and binds it after the tenant is resolved
 * and the staff member selects an event. Keeping this separate from Koin's
 * construction time lets the same data sources follow the selection without
 * rebuilding the dependency graph.
 */
class OperationsSession(
    initialScope: OperationsScope,
) {
    private val logger = AppLogger.withTag("OperationsSession")
    private val _scope = MutableStateFlow(initialScope)

    val scope: StateFlow<OperationsScope> = _scope.asStateFlow()

    val current: OperationsScope
        get() = _scope.value

    fun bindTenant(tenantId: String) {
        require(tenantId.isNotBlank()) { "tenantId must not be blank" }
        val previous = _scope.value
        _scope.value = if (previous.tenantId != tenantId) {
            OperationsScope(tenantId = tenantId)
        } else {
            previous.copy(tenantId = tenantId)
        }
        logger.info { "Bound tenant session: tenantId=$tenantId, previousTenantId=${previous.tenantId}" }
    }

    fun updateTenantAccessToken(token: String) {
        _scope.value = _scope.value.copy(tenantAccessToken = token)
        logger.debug { "Updated tenant access token: tokenBlank=${token.isBlank()}" }
    }

    fun updateEventAccessToken(token: String) {
        _scope.value = _scope.value.copy(accessToken = token)
        logger.debug { "Updated event access token: tokenBlank=${token.isBlank()}" }
    }

    fun bind(
        tenantId: String,
        eventId: String,
        eventName: String = "",
        venueName: String = "",
        eventStartsAtIso: String = "",
        eventEndsAtIso: String = "",
        accessToken: String = _scope.value.accessToken,
    ) {
        require(tenantId.isNotBlank()) { "tenantId must not be blank" }
        require(eventId.isNotBlank()) { "eventId must not be blank" }
        val previous = _scope.value
        _scope.value = previous.copy(
            tenantId = tenantId,
            eventId = eventId,
            eventName = eventName,
            venueName = venueName,
            eventStartsAtIso = eventStartsAtIso,
            eventEndsAtIso = eventEndsAtIso,
            accessToken = accessToken,
        )
        logger.info {
            "Bound operations session: tenantId=$tenantId, eventId=$eventId, eventName=$eventName, venueName=$venueName, previousTenantId=${previous.tenantId}, previousEventId=${previous.eventId}"
        }
    }

    fun clearEvent() {
        val previous = _scope.value
        _scope.value = previous.copy(
            eventId = "",
            eventName = "",
            venueName = "",
            eventStartsAtIso = "",
            eventEndsAtIso = "",
            accessToken = "",
        )
        logger.info { "Cleared operations event: tenantId=${previous.tenantId}" }
    }

    fun clearAuth() {
        val previous = _scope.value
        _scope.value = previous.copy(
            eventId = "",
            eventName = "",
            venueName = "",
            eventStartsAtIso = "",
            eventEndsAtIso = "",
            accessToken = "",
            tenantAccessToken = "",
        )
        logger.info { "Cleared operations auth scope: tenantId=${previous.tenantId}, eventId=${previous.eventId}" }
    }

    fun clear() {
        _scope.value = OperationsScope()
        logger.info { "Cleared operations session scope" }
    }
}
