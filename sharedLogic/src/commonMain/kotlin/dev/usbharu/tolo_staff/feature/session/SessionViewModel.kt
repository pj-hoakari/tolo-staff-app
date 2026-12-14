package dev.usbharu.tolo_staff.feature.session

import dev.usbharu.tolo_staff.feature.tenant.MembershipDirectory
import dev.usbharu.tolo_staff.feature.tenant.TenantDirectory
import dev.usbharu.tolo_staff.feature.tenant.TenantEvent
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.streaming.OperationsSession
import dev.usbharu.tolo_staff.viewmodel.StateEffectViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers

class SessionViewModel(
    private val environment: DeploymentEnvironment,
    private val tenantDirectory: TenantDirectory,
    private val membershipDirectory: MembershipDirectory,
    private val operationsSession: OperationsSession,
    coroutineContext: CoroutineContext = Dispatchers.Default,
) : StateEffectViewModel<SessionUiState, Unit>(
    initialState = SessionUiState(
        environmentName = environment.displayName,
    ),
    coroutineContext = coroutineContext,
) {
    private val logger = AppLogger.withTag("SessionViewModel")
    private var resolveJob: Job? = null
    private var resolvedTenantSubdomain: String = ""

    init {
        resolve()
    }

    fun retry() {
        resolve()
    }

    fun selectEvent(eventId: String) {
        val event = currentState.events.firstOrNull { it.eventId == eventId } ?: run {
            logger.warn { "Selected event is not in the current list: eventId=$eventId" }
            return
        }
        val subdomain = resolvedTenantSubdomain
        if (subdomain.isBlank()) {
            logger.warn { "Cannot select an event before the tenant is resolved: eventId=$eventId" }
            return
        }
        operationsSession.bind(
            tenantId = currentTenantId,
            eventId = event.eventId,
            eventName = event.name,
        )
        updateState {
            it.copy(
                phase = SessionPhase.READY,
                selectedEventId = event.eventId,
                errorMessage = null,
            )
        }
        logger.info { "Selected event: subdomain=$subdomain, eventId=${event.eventId}, name=${event.name}" }
    }

    private var currentTenantId: String = ""

    private fun resolve() {
        if (currentState.phase == SessionPhase.LOADING && resolveJob?.isActive == true) {
            return
        }
        resolveJob?.cancel()
        updateState { it.copy(phase = SessionPhase.LOADING, errorMessage = null) }
        resolveJob = viewModelScope.launch {
            try {
                val urls = environment.resolveUrls()
                val tenant = tenantDirectory.resolveTenant(urls.tenantSubdomain)
                currentTenantId = tenant.tenantId
                resolvedTenantSubdomain = tenant.subdomain
                val membership = membershipDirectory.getMyMembership()
                require(membership.tenantId == tenant.tenantId) {
                    "Membership tenant does not match the resolved tenant: membershipTenantId=${membership.tenantId}, resolvedTenantId=${tenant.tenantId}"
                }
                val events = tenantDirectory.listEvents(tenant.tenantId)
                    .filter { it.eventId in membership.assignedEventIds }
                val options = events.map(TenantEvent::toOption)
                logger.info {
                    "Resolved session: environment=${environment.id}, subdomain=${tenant.subdomain}, tenantId=${tenant.tenantId}, events=${options.size}"
                }
                when {
                    options.isEmpty() -> {
                        updateState {
                            it.copy(
                                phase = SessionPhase.ERROR,
                                tenantSubdomain = tenant.subdomain,
                                events = emptyList(),
                                errorMessage = "担当イベントがありません",
                            )
                        }
                    }

                    options.size == 1 -> {
                        operationsSession.bind(
                            tenantId = tenant.tenantId,
                            eventId = options.single().eventId,
                            eventName = options.single().name,
                        )
                        updateState {
                            it.copy(
                                phase = SessionPhase.READY,
                                tenantSubdomain = tenant.subdomain,
                                events = options,
                                selectedEventId = options.single().eventId,
                                errorMessage = null,
                            )
                        }
                        logger.info { "Auto-selected the only event: eventId=${options.single().eventId}" }
                    }

                    else -> {
                        updateState {
                            it.copy(
                                phase = SessionPhase.EVENT_SELECTION,
                                tenantSubdomain = tenant.subdomain,
                                events = options,
                                selectedEventId = null,
                                errorMessage = null,
                            )
                        }
                    }
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.warn(throwable) { "Failed to resolve the app session: environment=${environment.id}" }
                updateState {
                    it.copy(
                        phase = SessionPhase.ERROR,
                        errorMessage = throwable.message ?: "接続先の解決に失敗しました",
                    )
                }
            }
        }
    }
}

private fun TenantEvent.toOption(): SessionEventOption = SessionEventOption(
    eventId = eventId,
    name = name,
    status = status,
)
