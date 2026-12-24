package dev.usbharu.tolo_staff.feature.session

import dev.usbharu.tolo_staff.feature.auth.AuthPhase
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.feature.tenant.MembershipDirectory
import dev.usbharu.tolo_staff.feature.tenant.TenantDirectory
import dev.usbharu.tolo_staff.feature.tenant.TenantEvent
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.runtime.StackEndpointProvider
import dev.usbharu.tolo_staff.runtime.StackUrlResolver
import dev.usbharu.tolo_staff.streaming.DeviceTokenRegistrar
import dev.usbharu.tolo_staff.streaming.OperationsSession
import dev.usbharu.tolo_staff.viewmodel.StateEffectViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

class SessionViewModel(
    private val environment: DeploymentEnvironment,
    private val tenantDirectory: TenantDirectory,
    private val membershipDirectory: MembershipDirectory,
    private val authRepository: AuthRepository,
    private val currentStaffSession: dev.usbharu.tolo_staff.streaming.CurrentStaffSession,
    private val operationsSession: OperationsSession,
    private val endpointProvider: StackEndpointProvider = StackEndpointProvider(
        runCatching { environment.resolveUrls() }.getOrNull(),
    ),
    private val stackUrlResolver: StackUrlResolver = StackUrlResolver(),
    private val deviceTokenRegistrar: DeviceTokenRegistrar? = null,
    coroutineContext: CoroutineContext = Dispatchers.Default,
) : StateEffectViewModel<SessionUiState, Unit>(
    initialState = SessionUiState(
        environmentName = environment.displayName,
        tenantUrlInput = environment.tenantUrl,
    ),
    coroutineContext = coroutineContext,
) {
    private val logger = AppLogger.withTag("SessionViewModel")
    private var resolveJob: Job? = null
    private var loadJob: Job? = null
    private var tenantResolved = false
    private var loadedSubject: String? = null
    private var stackResolved = false

    val tenantIdForLogin: String
        get() = currentState.tenantId

    init {
        observeAuthState()
        observeTenantTokens()
        if (environment.tenantUrl.isBlank()) {
            updateState { it.copy(phase = SessionPhase.TENANT_INPUT) }
        } else {
            resolveTenant(
                tenantUrl = environment.tenantUrl,
                returnToInputOnError = false,
            )
        }
    }

    fun retry() {
        loadedSubject = null
        if (tenantResolved) {
            onTenantResolved()
        } else {
            val tenantUrl = currentState.tenantUrlInput.ifBlank { environment.tenantUrl }
            val returnToInputOnError = currentState.phase == SessionPhase.TENANT_INPUT ||
                tenantUrl != environment.tenantUrl
            resolveTenant(
                tenantUrl = tenantUrl,
                returnToInputOnError = returnToInputOnError,
            )
        }
    }

    fun showTenantInput() {
        resolveJob?.cancel()
        loadJob?.cancel()
        tenantResolved = false
        loadedSubject = null
        currentStaffSession.clear()
        deviceTokenRegistrar?.unregister()
        operationsSession.clear()
        updateState {
            it.copy(
                phase = SessionPhase.TENANT_INPUT,
                tenantUrlInput = it.tenantUrlInput.ifBlank { environment.tenantUrl },
                events = emptyList(),
                selectedEventId = null,
                pendingEventId = null,
                errorMessage = null,
            )
        }
    }

    fun submitTenantUrl(input: String) {
        val normalized = normalizeTenantUrl(input)
        if (normalized.isEmpty()) {
            updateState {
                it.copy(
                    phase = SessionPhase.TENANT_INPUT,
                    errorMessage = "テナントURLを入力してください",
                )
            }
            return
        }
        resolveJob?.cancel()
        updateState {
            it.copy(
                phase = SessionPhase.TENANT_INPUT,
                tenantUrlInput = normalized,
                errorMessage = null,
            )
        }
        resolveTenant(
            tenantUrl = normalized,
            returnToInputOnError = true,
        )
    }

    private fun normalizeTenantUrl(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            return ""
        }
        if (trimmed.contains("://")) {
            return trimmed
        }
        val host = trimmed.substringBefore('/').substringBefore(':')
        val scheme = if (
            host == "localhost" ||
            host.endsWith(".localhost") ||
            host.startsWith("127.") ||
            host == "[::1]"
        ) {
            "http"
        } else {
            "https"
        }
        return "$scheme://$trimmed"
    }

    fun beginEventExchange(eventId: String) {
        val event = currentState.events.firstOrNull { it.eventId == eventId } ?: run {
            logger.warn { "Selected event is not in the current list: eventId=$eventId" }
            return
        }
        updateState {
            it.copy(
                phase = SessionPhase.EXCHANGING_EVENT,
                pendingEventId = event.eventId,
                errorMessage = null,
            )
        }
        logger.info { "Started event access exchange: eventId=${event.eventId}, name=${event.name}" }
    }

    fun completeEventExchange(eventId: String, accessToken: String) {
        val event = currentState.events.firstOrNull { it.eventId == eventId } ?: run {
            failEventExchange("イベント情報を取得できませんでした")
            return
        }
        if (accessToken.isBlank()) {
            logger.warn { "Event access exchange returned a blank token: eventId=$eventId" }
            failEventExchange("イベントのアクセストークンを取得できませんでした")
            return
        }
        if (currentState.pendingEventId != eventId) {
            logger.warn {
                "Event access exchange completed for an unexpected event: eventId=$eventId, pendingEventId=${currentState.pendingEventId}"
            }
            failEventExchange("イベント選択が一致しません")
            return
        }
        operationsSession.bind(
            tenantId = currentState.tenantId,
            eventId = event.eventId,
            eventName = event.name,
            venueName = event.venueName,
            eventStartsAtIso = event.startTimeIso,
            eventEndsAtIso = event.endTimeIso,
            accessToken = accessToken,
        )
        updateState {
            it.copy(
                phase = SessionPhase.READY,
                selectedEventId = event.eventId,
                pendingEventId = null,
                errorMessage = null,
            )
        }
        logger.info { "Completed event access exchange: eventId=${event.eventId}" }
    }

    fun failEventExchange(message: String) {
        logger.warn { "Event access exchange failed: message=$message" }
        updateState {
            it.copy(
                phase = SessionPhase.EVENT_SELECTION,
                pendingEventId = null,
                errorMessage = message,
            )
        }
    }

    private fun observeAuthState() {
        authRepository.state
            .onEach { authState ->
                when (authState.phase) {
                    AuthPhase.RESTORING -> if (currentState.phase == SessionPhase.LOADING) {
                        updateState { it.copy(phase = SessionPhase.RESTORING) }
                    }

                    AuthPhase.AUTHENTICATED -> onAuthenticated(authState.subject)
                    AuthPhase.AUTHORIZING -> updateState {
                        it.copy(
                            phase = SessionPhase.AUTHORIZING,
                            errorMessage = null,
                        )
                    }

                    AuthPhase.SIGNED_OUT,
                    AuthPhase.ERROR,
                    -> {
                        loadedSubject = null
                        loadJob?.cancel()
                        currentStaffSession.clear()
                        operationsSession.clearAuth()
                        if (currentState.phase != SessionPhase.TENANT_INPUT) {
                            updateState {
                                it.copy(
                                    phase = SessionPhase.AUTH_REQUIRED,
                                    events = emptyList(),
                                    selectedEventId = null,
                                    pendingEventId = null,
                                    errorMessage = if (authState.phase == AuthPhase.ERROR) {
                                        "ログインに失敗しました"
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                }
            }
            .launchIn(viewModelScope)
    }

    private fun observeTenantTokens() {
        authRepository.tokensFlow
            .onEach { tokens ->
                if (tokens != null &&
                    tenantResolved &&
                    authRepository.state.value.phase == AuthPhase.AUTHENTICATED
                ) {
                    operationsSession.updateTenantAccessToken(tokens.tenantAccessToken)
                }
            }
            .launchIn(viewModelScope)
    }

    private fun onAuthenticated(subject: String?) {
        if (!tenantResolved) {
            return
        }
        val tenantToken = authRepository.validTenantAccessToken()
        if (tenantToken.isNullOrBlank()) {
            authRepository.fail(dev.usbharu.tolo_staff.feature.auth.AuthFailure.SESSION_EXPIRED)
            return
        }
        operationsSession.updateTenantAccessToken(tenantToken)
        if (loadedSubject == subject) {
            return
        }
        loadedSubject = subject
        loadMembershipAndEvents()
    }

    private fun onTenantResolved() {
        when (authRepository.state.value.phase) {
            AuthPhase.AUTHENTICATED -> onAuthenticated(authRepository.state.value.subject)
            AuthPhase.RESTORING -> updateState { it.copy(phase = SessionPhase.RESTORING) }
            else -> updateState { it.copy(phase = SessionPhase.AUTH_REQUIRED) }
        }
    }

    private fun resolveTenant(
        tenantUrl: String = environment.tenantUrl,
        returnToInputOnError: Boolean,
    ) {
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            updateState { it.copy(phase = SessionPhase.LOADING, errorMessage = null) }
            val previousTenantId = currentState.tenantId
            try {
                val urls = stackUrlResolver.resolve(tenantUrl, environment)
                val previousUrls = endpointProvider.current
                val stackChanged = stackResolved && previousUrls != null &&
                    (previousUrls.gatewayUrl != urls.gatewayUrl ||
                        previousUrls.issuerUrl != urls.issuerUrl ||
                        previousUrls.resourceBaseUrl != urls.resourceBaseUrl)
                var sessionDiscarded = false
                if (stackChanged) {
                    logger.info {
                        "Stack changed; discarding the previous session: previousIssuer=${previousUrls.issuerUrl}, issuer=${urls.issuerUrl}"
                    }
                    discardSessionForNewTarget()
                    sessionDiscarded = true
                }
                endpointProvider.update(urls)
                stackResolved = true
                val tenant = tenantDirectory.resolveTenant(urls.tenantSubdomain)
                tenantResolved = true
                if (!sessionDiscarded &&
                    previousTenantId.isNotEmpty() &&
                    previousTenantId != tenant.tenantId
                ) {
                    logger.info {
                        "Tenant changed; discarding the previous session: previousTenantId=$previousTenantId, tenantId=${tenant.tenantId}"
                    }
                    discardSessionForNewTarget()
                }
                operationsSession.bindTenant(tenant.tenantId)
                updateState {
                    it.copy(
                        tenantSubdomain = tenant.subdomain,
                        tenantId = tenant.tenantId,
                        tenantUrlInput = tenantUrl,
                        errorMessage = null,
                    )
                }
                logger.info {
                    "Resolved tenant: environment=${environment.id}, subdomain=${tenant.subdomain}, tenantId=${tenant.tenantId}, gateway=${urls.gatewayUrl}, issuer=${urls.issuerUrl}"
                }
                onTenantResolved()
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.warn(throwable) { "Failed to resolve the app session: environment=${environment.id}, tenantUrl=$tenantUrl" }
                updateState {
                    it.copy(
                        phase = if (returnToInputOnError) {
                            SessionPhase.TENANT_INPUT
                        } else {
                            SessionPhase.ERROR
                        },
                        errorMessage = throwable.message ?: "接続先の解決に失敗しました",
                    )
                }
            }
        }
    }

    private fun discardSessionForNewTarget() {
        loadJob?.cancel()
        loadJob = null
        loadedSubject = null
        currentStaffSession.clear()
        deviceTokenRegistrar?.unregister()
        operationsSession.clear()
        authRepository.logout()
    }

    private fun loadMembershipAndEvents() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            updateState { it.copy(phase = SessionPhase.LOADING, errorMessage = null) }
            try {
                val tenantId = currentState.tenantId
                val membership = membershipDirectory.getMyMembership(expectedTenantId = tenantId)
                require(membership.tenantId == tenantId) {
                    "Membership tenant does not match the resolved tenant: membershipTenantId=${membership.tenantId}, resolvedTenantId=$tenantId"
                }
                currentStaffSession.updateAuthenticatedStaff(
                    staffId = membership.userId,
                    displayName = membership.displayName,
                    roleLabel = when (membership.tenantRole) {
                        dev.usbharu.tolo_staff.feature.tenant.TenantRole.OWNER -> "オーナー"
                        dev.usbharu.tolo_staff.feature.tenant.TenantRole.STAFF -> "スタッフ"
                        dev.usbharu.tolo_staff.feature.tenant.TenantRole.ADMIN -> "管理者"
                        dev.usbharu.tolo_staff.feature.tenant.TenantRole.UNKNOWN -> null
                    },
                )
                // The tenant API already filters events by the caller's roles
                // (owners see every event even when they hold no event role).
                val events = tenantDirectory.listEvents(tenantId)
                val options = events.map(TenantEvent::toOption)
                logger.info {
                    "Loaded events: tenantId=$tenantId, count=${options.size}, assignedEvents=${membership.assignedEventIds.size}"
                }
                when {
                    options.isEmpty() -> updateState {
                        it.copy(
                            phase = SessionPhase.ERROR,
                            events = emptyList(),
                            errorMessage = "担当イベントがありません",
                        )
                    }

                    options.size == 1 -> {
                        updateState {
                            it.copy(
                                phase = SessionPhase.EVENT_SELECTION,
                                events = options,
                                selectedEventId = null,
                                errorMessage = null,
                            )
                        }
                        beginEventExchange(options.single().eventId)
                    }

                    else -> updateState {
                        it.copy(
                            phase = SessionPhase.EVENT_SELECTION,
                            events = options,
                            selectedEventId = null,
                            errorMessage = null,
                        )
                    }
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                loadedSubject = null
                logger.warn(throwable) { "Failed to load membership and events: tenantId=${currentState.tenantId}" }
                updateState {
                    it.copy(
                        phase = SessionPhase.ERROR,
                        errorMessage = throwable.message ?: "イベント情報の取得に失敗しました",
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
    venueName = venueName,
    startTimeIso = startTimeIso,
    endTimeIso = endTimeIso,
)
