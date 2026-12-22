package dev.usbharu.tolo_staff.feature.session

import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.feature.auth.AuthTokens
import dev.usbharu.tolo_staff.feature.tenant.MembershipDirectory
import dev.usbharu.tolo_staff.feature.tenant.TenantDirectory
import dev.usbharu.tolo_staff.feature.tenant.TenantEvent
import dev.usbharu.tolo_staff.feature.tenant.TenantEventStatus
import dev.usbharu.tolo_staff.feature.tenant.TenantIdentity
import dev.usbharu.tolo_staff.feature.tenant.TenantMembership
import dev.usbharu.tolo_staff.feature.tenant.TenantRole
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.runtime.EnvironmentCatalog
import dev.usbharu.tolo_staff.runtime.StackEndpointProvider
import dev.usbharu.tolo_staff.streaming.AuthenticatedCurrentStaffSession
import dev.usbharu.tolo_staff.streaming.DeviceTokenRegistrar
import dev.usbharu.tolo_staff.streaming.FakePushTokenProvider
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsSession
import dev.usbharu.tolo_staff.streaming.RecordingDeviceTokenService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class SessionViewModelTest {
    private val environment = DeploymentEnvironment(
        id = "test",
        displayName = "Test",
        tenantUrl = "https://test.example.com",
    )

    @Test
    fun `auto selects the only event`() = runTest {
        val operationsSession = OperationsSession(OperationsScope())
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(
                events = listOf(event("event-1", "One")),
            ),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = operationsSession,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )

        advanceUntilIdle()

        assertEquals(SessionPhase.EXCHANGING_EVENT, viewModel.uiState.value.phase)
        viewModel.completeEventExchange("event-1", "event-token")

        assertEquals(SessionPhase.READY, viewModel.uiState.value.phase)
        assertEquals("event-1", viewModel.uiState.value.selectedEventId)
        assertEquals("tenant-1", operationsSession.current.tenantId)
        assertEquals("event-1", operationsSession.current.eventId)
        assertEquals("One", operationsSession.current.eventName)
        viewModel.clear()
    }

    @Test
    fun `shows the selection screen when several events exist`() = runTest {
        val operationsSession = OperationsSession(OperationsScope())
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(
                events = listOf(
                    event("event-1", "One"),
                    event("event-2", "Two"),
                ),
            ),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1", "event-2")),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = operationsSession,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )

        advanceUntilIdle()

        assertEquals(SessionPhase.EVENT_SELECTION, viewModel.uiState.value.phase)
        assertEquals(2, viewModel.uiState.value.events.size)
        assertEquals("", operationsSession.current.eventId)

        viewModel.beginEventExchange("event-2")
        assertEquals(SessionPhase.EXCHANGING_EVENT, viewModel.uiState.value.phase)
        viewModel.completeEventExchange("event-2", "event-token")

        assertEquals(SessionPhase.READY, viewModel.uiState.value.phase)
        assertEquals("event-2", operationsSession.current.eventId)
        assertEquals("Two", operationsSession.current.eventName)
        viewModel.clear()
    }

    @Test
    fun `keeps all events returned by the server even when assigned event ids are empty`() = runTest {
        val operationsSession = OperationsSession(OperationsScope())
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(
                events = listOf(
                    event("event-1", "Assigned"),
                    event("event-2", "Unassigned"),
                ),
            ),
            membershipDirectory = FakeMembershipDirectory(emptySet()),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = operationsSession,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )

        advanceUntilIdle()

        assertEquals(SessionPhase.EVENT_SELECTION, viewModel.uiState.value.phase)
        assertEquals(listOf("event-1", "event-2"), viewModel.uiState.value.events.map { it.eventId })
        viewModel.beginEventExchange("event-1")
        viewModel.completeEventExchange("event-1", "event-token")
        assertEquals(SessionPhase.READY, viewModel.uiState.value.phase)
        assertEquals("event-1", operationsSession.current.eventId)
        viewModel.clear()
    }

    @Test
    fun `binds selected event venue and schedule metadata into the operations session`() = runTest {
        val operationsSession = OperationsSession(OperationsScope())
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(
                events = listOf(
                    event(
                        id = "event-1",
                        name = "One",
                        venueName = "東京ビッグサイト",
                        startTimeIso = "2026-06-19T09:00:00Z",
                        endTimeIso = "2026-06-19T17:00:00Z",
                    ),
                ),
            ),
            membershipDirectory = FakeMembershipDirectory(emptySet()),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = operationsSession,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )

        advanceUntilIdle()

        val option = viewModel.uiState.value.events.single()
        assertEquals("東京ビッグサイト", option.venueName)
        assertEquals("2026-06-19T09:00:00Z", option.startTimeIso)
        assertEquals("2026-06-19T17:00:00Z", option.endTimeIso)

        viewModel.completeEventExchange("event-1", "event-token")

        assertEquals("東京ビッグサイト", operationsSession.current.venueName)
        assertEquals("2026-06-19T09:00:00Z", operationsSession.current.eventStartsAtIso)
        assertEquals("2026-06-19T17:00:00Z", operationsSession.current.eventEndsAtIso)

        operationsSession.clearEvent()
        assertEquals("", operationsSession.current.venueName)
        assertEquals("", operationsSession.current.eventStartsAtIso)
        assertEquals("", operationsSession.current.eventEndsAtIso)
        viewModel.clear()
    }

    @Test
    fun `requires login before loading events`() = runTest {
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = AuthRepository().apply { restoreWithoutSession() },
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            coroutineContext = StandardTestDispatcher(testScheduler),
        )

        advanceUntilIdle()

        assertEquals(SessionPhase.AUTH_REQUIRED, viewModel.uiState.value.phase)
        assertEquals("tenant-1", viewModel.tenantIdForLogin)
        viewModel.clear()
    }

    @Test
    fun `reports an empty event list`() = runTest {
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(events = emptyList()),
            membershipDirectory = FakeMembershipDirectory(emptySet()),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            coroutineContext = StandardTestDispatcher(testScheduler),
        )

        advanceUntilIdle()

        assertEquals(SessionPhase.ERROR, viewModel.uiState.value.phase)
        assertEquals("担当イベントがありません", viewModel.uiState.value.errorMessage)
        viewModel.clear()
    }

    @Test
    fun `resolves the tenant entered on the tenant input screen`() = runTest {
        val tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One")))
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = tenantDirectory,
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        viewModel.showTenantInput()
        advanceUntilIdle()

        assertEquals(SessionPhase.TENANT_INPUT, viewModel.uiState.value.phase)
        assertEquals("https://test.example.com", viewModel.uiState.value.tenantUrlInput)

        viewModel.submitTenantUrl("other.example.com")
        advanceUntilIdle()

        assertEquals("other", tenantDirectory.lastSubdomain)
        assertEquals("https://other.example.com", viewModel.uiState.value.tenantUrlInput)
        assertEquals(SessionPhase.EXCHANGING_EVENT, viewModel.uiState.value.phase)
        viewModel.clear()
    }

    @Test
    fun `starts on the tenant input screen when no stack URL is configured`() = runTest {
        val provider = StackEndpointProvider()
        val viewModel = SessionViewModel(
            environment = EnvironmentCatalog.staging(tenantUrl = ""),
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = AuthRepository().apply { restoreWithoutSession() },
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            endpointProvider = provider,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )

        advanceUntilIdle()

        assertEquals(SessionPhase.TENANT_INPUT, viewModel.uiState.value.phase)
        assertEquals(null, provider.current)
        viewModel.clear()
    }

    @Test
    fun `resolves a local single-origin URL into the shared stack endpoints`() = runTest {
        val provider = StackEndpointProvider()
        val tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One")))
        val viewModel = SessionViewModel(
            environment = EnvironmentCatalog.local(tenantUrl = ""),
            tenantDirectory = tenantDirectory,
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = AuthRepository().apply { restoreWithoutSession() },
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            endpointProvider = provider,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        viewModel.submitTenantUrl("https://ancient-widely-observations-worth.trycloudflare.com")
        advanceUntilIdle()

        val urls = provider.current
        assertNotNull(urls)
        assertEquals("ancient-widely-observations-worth", urls.tenantSubdomain)
        assertEquals("https://ancient-widely-observations-worth.trycloudflare.com", urls.gatewayUrl)
        assertEquals("https://ancient-widely-observations-worth.trycloudflare.com", urls.issuerUrl)
        assertEquals("https://api.example.com", urls.resourceBaseUrl)
        assertEquals("ancient-widely-observations-worth", tenantDirectory.lastSubdomain)
        assertEquals(SessionPhase.AUTH_REQUIRED, viewModel.uiState.value.phase)
        viewModel.clear()
    }

    @Test
    fun `switching to another stack URL discards the previous session`() = runTest {
        val provider = StackEndpointProvider()
        val authRepository = authenticatedRepository()
        val currentStaffSession = AuthenticatedCurrentStaffSession()
        val viewModel = SessionViewModel(
            environment = EnvironmentCatalog.local(tenantUrl = ""),
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authRepository,
            currentStaffSession = currentStaffSession,
            operationsSession = OperationsSession(OperationsScope()),
            endpointProvider = provider,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        viewModel.submitTenantUrl("https://first.trycloudflare.com")
        advanceUntilIdle()
        assertEquals(SessionPhase.EXCHANGING_EVENT, viewModel.uiState.value.phase)
        assertEquals("user-1", currentStaffSession.currentStaff.value.staffId)

        viewModel.submitTenantUrl("https://second.trycloudflare.com")
        advanceUntilIdle()

        assertEquals("https://second.trycloudflare.com", provider.current?.gatewayUrl)
        assertEquals(SessionPhase.AUTH_REQUIRED, viewModel.uiState.value.phase)
        assertEquals(dev.usbharu.tolo_staff.feature.auth.AuthPhase.SIGNED_OUT, authRepository.state.value.phase)
        assertEquals("unknown", currentStaffSession.currentStaff.value.staffId)
        assertEquals(false, currentStaffSession.isReady.value)
        viewModel.clear()
    }

    @Test
    fun `keeps the tenant input screen when the entered tenant URL is invalid`() = runTest {
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        viewModel.showTenantInput()
        viewModel.submitTenantUrl("not-a-tenant")
        advanceUntilIdle()

        assertEquals(SessionPhase.TENANT_INPUT, viewModel.uiState.value.phase)
        assertNotNull(viewModel.uiState.value.errorMessage)
        viewModel.clear()
    }

    @Test
    fun `reports resolution failures`() = runTest {
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(error = IllegalStateException("network down")),
            membershipDirectory = FakeMembershipDirectory(emptySet()),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            coroutineContext = StandardTestDispatcher(testScheduler),
        )

        advanceUntilIdle()

        assertEquals(SessionPhase.ERROR, viewModel.uiState.value.phase)
        assertEquals("network down", viewModel.uiState.value.errorMessage)
        viewModel.clear()
    }

    @Test
    fun `logout clears the event scope and access tokens`() = runTest {
        val operationsSession = OperationsSession(OperationsScope())
        val authRepository = authenticatedRepository()
        val currentStaffSession = AuthenticatedCurrentStaffSession()
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authRepository,
            currentStaffSession = currentStaffSession,
            operationsSession = operationsSession,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        viewModel.completeEventExchange("event-1", "event-token")
        assertEquals("event-1", operationsSession.current.eventId)
        assertEquals("event-token", operationsSession.current.accessToken)
        assertEquals("tenant-token", operationsSession.current.tenantAccessToken)
        assertEquals("user-1", currentStaffSession.currentStaff.value.staffId)

        authRepository.logout()
        advanceUntilIdle()

        assertEquals("", operationsSession.current.eventId)
        assertEquals("", operationsSession.current.accessToken)
        assertEquals("", operationsSession.current.tenantAccessToken)
        assertEquals("tenant-1", operationsSession.current.tenantId)
        assertEquals(SessionPhase.AUTH_REQUIRED, viewModel.uiState.value.phase)
        assertEquals("unknown", currentStaffSession.currentStaff.value.staffId)
        assertEquals(false, currentStaffSession.isReady.value)
        viewModel.clear()
    }

    @Test
    fun `propagates refreshed tenant tokens to the operations session while authenticated`() = runTest {
        val operationsSession = OperationsSession(OperationsScope())
        val authRepository = authenticatedRepository()
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authRepository,
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = operationsSession,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        assertEquals("tenant-token", operationsSession.current.tenantAccessToken)

        authRepository.updateTokens(
            AuthTokens(
                tenantAccessToken = "tenant-token-refreshed",
                tenantExpiresAtEpochSeconds = Long.MAX_VALUE,
                refreshToken = "refresh-token-2",
                subject = "user-1",
            )
        )
        advanceUntilIdle()

        assertEquals("tenant-token-refreshed", operationsSession.current.tenantAccessToken)
        assertEquals(dev.usbharu.tolo_staff.feature.auth.AuthPhase.AUTHENTICATED, authRepository.state.value.phase)
        viewModel.clear()
    }

    @Test
    fun `submitting a new tenant URL cancels an in-flight resolution`() = runTest {
        val tenantDirectory = FakeTenantDirectory(
            events = listOf(event("event-1", "One")),
            suspendForeverSubdomain = "slow",
        )
        val viewModel = SessionViewModel(
            environment = environment.copy(tenantUrl = "https://slow.example.com"),
            tenantDirectory = tenantDirectory,
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        assertEquals("slow", tenantDirectory.lastSubdomain)

        viewModel.submitTenantUrl("https://fast.example.com")
        advanceUntilIdle()

        assertEquals("fast", tenantDirectory.lastSubdomain)
        assertEquals(SessionPhase.EXCHANGING_EVENT, viewModel.uiState.value.phase)
        assertEquals("https://fast.example.com", viewModel.uiState.value.tenantUrlInput)
        viewModel.clear()
    }

    @Test
    fun `retry resolves the user-entered tenant URL instead of the environment URL`() = runTest {
        val tenantDirectory = FakeTenantDirectory(
            events = listOf(event("event-1", "One")),
            error = IllegalStateException("temporary failure"),
        )
        val viewModel = SessionViewModel(
            environment = environment.copy(tenantUrl = ""),
            tenantDirectory = tenantDirectory,
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        assertEquals(SessionPhase.TENANT_INPUT, viewModel.uiState.value.phase)

        viewModel.submitTenantUrl("https://custom.example.com")
        advanceUntilIdle()
        assertEquals(SessionPhase.TENANT_INPUT, viewModel.uiState.value.phase)
        assertEquals("https://custom.example.com", viewModel.uiState.value.tenantUrlInput)

        tenantDirectory.error = null
        viewModel.retry()
        advanceUntilIdle()

        assertEquals("custom", tenantDirectory.lastSubdomain)
        assertEquals("https://custom.example.com", viewModel.uiState.value.tenantUrlInput)
        assertEquals(SessionPhase.EXCHANGING_EVENT, viewModel.uiState.value.phase)
        viewModel.clear()
    }

    @Test
    fun `completeEventExchange rejects blank tokens and mismatched pending events`() = runTest {
        val operationsSession = OperationsSession(OperationsScope())
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(
                events = listOf(event("event-1", "One"), event("event-2", "Two")),
            ),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1", "event-2")),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = operationsSession,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        viewModel.beginEventExchange("event-1")
        viewModel.completeEventExchange("event-1", "  ")
        assertEquals(SessionPhase.EVENT_SELECTION, viewModel.uiState.value.phase)
        assertEquals(false, operationsSession.current.isBound)

        viewModel.beginEventExchange("event-1")
        viewModel.completeEventExchange("event-2", "event-token")
        assertEquals(SessionPhase.EVENT_SELECTION, viewModel.uiState.value.phase)
        assertEquals(false, operationsSession.current.isBound)

        viewModel.beginEventExchange("event-1")
        viewModel.completeEventExchange("event-1", "event-token")
        assertEquals(SessionPhase.READY, viewModel.uiState.value.phase)
        assertEquals("event-1", operationsSession.current.eventId)
        viewModel.clear()
    }

    @Test
    fun `retry reloads membership after a failed load`() = runTest {
        var attempts = 0
        val expectedTenantIds = mutableListOf<String?>()
        val membershipDirectory = object : MembershipDirectory {
            override suspend fun getMyMembership(): TenantMembership = TenantMembership(
                userId = "user-1",
                tenantId = "tenant-1",
                tenantRole = TenantRole.STAFF,
                displayName = "User One",
                assignedEventIds = setOf("event-1"),
            )

            override suspend fun getMyMembership(expectedTenantId: String?): TenantMembership {
                expectedTenantIds += expectedTenantId
                attempts++
                if (attempts == 1) {
                    error("temporary membership failure")
                }
                return getMyMembership()
            }
        }
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = membershipDirectory,
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        assertEquals(SessionPhase.ERROR, viewModel.uiState.value.phase)

        viewModel.retry()
        advanceUntilIdle()

        assertEquals(SessionPhase.EXCHANGING_EVENT, viewModel.uiState.value.phase)
        assertEquals(2, expectedTenantIds.size)
        assertEquals("tenant-1", expectedTenantIds[0])
        assertEquals("tenant-1", expectedTenantIds[1])
        viewModel.clear()
    }

    @Test
    fun `switching to another tenant clears the previous event scope and tokens`() {
        val operationsSession = OperationsSession(OperationsScope())
        operationsSession.bind(
            tenantId = "tenant-old",
            eventId = "event-old",
            accessToken = "event-token",
        )
        operationsSession.updateTenantAccessToken("tenant-token")

        operationsSession.bindTenant("tenant-new")

        assertEquals("tenant-new", operationsSession.current.tenantId)
        assertEquals("", operationsSession.current.eventId)
        assertEquals("", operationsSession.current.accessToken)
        assertEquals("", operationsSession.current.tenantAccessToken)
        assertEquals(false, operationsSession.current.isBound)
    }

    @Test
    fun `showing tenant input clears the previous event scope`() = runTest {
        val operationsSession = OperationsSession(OperationsScope())
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authenticatedRepository(),
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = operationsSession,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        viewModel.completeEventExchange("event-1", "event-token")
        assertEquals(true, operationsSession.current.isBound)

        viewModel.showTenantInput()

        assertEquals(false, operationsSession.current.isBound)
        viewModel.clear()
    }

    @Test
    fun `waits in restoring while an expired session is refreshed`() = runTest {
        val operationsSession = OperationsSession(OperationsScope())
        val authRepository = AuthRepository().apply {
            restore(
                AuthTokens(
                    tenantAccessToken = "expired-token",
                    tenantExpiresAtEpochSeconds = 1_000,
                    refreshToken = "refresh-token",
                    subject = "user-1",
                ),
                nowEpochSeconds = 2_000,
            )
        }
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authRepository,
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = operationsSession,
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        assertEquals(SessionPhase.RESTORING, viewModel.uiState.value.phase)

        authRepository.updateTokens(
            AuthTokens(
                tenantAccessToken = "tenant-token",
                tenantExpiresAtEpochSeconds = Long.MAX_VALUE,
                refreshToken = "refresh-token-2",
                subject = "user-1",
            )
        )
        advanceUntilIdle()

        assertEquals(SessionPhase.EXCHANGING_EVENT, viewModel.uiState.value.phase)
        assertEquals("tenant-token", operationsSession.current.tenantAccessToken)
        viewModel.clear()
    }

    @Test
    fun `shows login when restoring the expired session fails`() = runTest {
        val authRepository = AuthRepository().apply {
            restore(
                AuthTokens(
                    tenantAccessToken = "expired-token",
                    tenantExpiresAtEpochSeconds = 1_000,
                    refreshToken = "refresh-token",
                    subject = "user-1",
                ),
                nowEpochSeconds = 2_000,
            )
        }
        val viewModel = SessionViewModel(
            environment = environment,
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authRepository,
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = OperationsSession(OperationsScope()),
            coroutineContext = StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()
        assertEquals(SessionPhase.RESTORING, viewModel.uiState.value.phase)

        authRepository.fail(dev.usbharu.tolo_staff.feature.auth.AuthFailure.SESSION_EXPIRED)
        advanceUntilIdle()

        assertEquals(SessionPhase.AUTH_REQUIRED, viewModel.uiState.value.phase)
        viewModel.clear()
    }

    @Test
    fun `leaving the tenant unregisters the device while the tenant session is still bound`() = runTest {
        val operationsSession = OperationsSession(OperationsScope())
        val authRepository = authenticatedRepository()
        val service = RecordingDeviceTokenService(operationsSession)
        val provider = StackEndpointProvider()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val viewModel = SessionViewModel(
            environment = EnvironmentCatalog.local(tenantUrl = ""),
            tenantDirectory = FakeTenantDirectory(events = listOf(event("event-1", "One"))),
            membershipDirectory = FakeMembershipDirectory(setOf("event-1")),
            authRepository = authRepository,
            currentStaffSession = AuthenticatedCurrentStaffSession(),
            operationsSession = operationsSession,
            endpointProvider = provider,
            deviceTokenRegistrar = DeviceTokenRegistrar(
                session = operationsSession,
                authRepository = authRepository,
                deviceTokenService = service,
                pushTokenProvider = FakePushTokenProvider(),
                deviceId = "device-1",
                coroutineContext = dispatcher,
            ),
            coroutineContext = dispatcher,
        )
        viewModel.submitTenantUrl("https://first.trycloudflare.com")
        advanceUntilIdle()

        viewModel.showTenantInput()
        viewModel.submitTenantUrl("https://first.trycloudflare.com")
        advanceUntilIdle()

        val expected = listOf(
            "register device-1 fcm-1 as tenant-token",
            "unregister device-1 as tenant-token",
            "register device-1 fcm-2 as tenant-token",
        )
        assertEquals(expected, service.calls)

        var gatewayAtUnregister: String? = null
        service.onUnregister = { gatewayAtUnregister = provider.current?.gatewayUrl }
        viewModel.submitTenantUrl("https://second.trycloudflare.com")
        advanceUntilIdle()

        assertEquals(expected + "unregister device-1 as tenant-token", service.calls)
        assertEquals("https://first.trycloudflare.com", gatewayAtUnregister)
        viewModel.clear()
    }

    private fun authenticatedRepository(): AuthRepository = AuthRepository().apply {
        authenticate(
            AuthTokens(
                tenantAccessToken = "tenant-token",
                tenantExpiresAtEpochSeconds = Long.MAX_VALUE,
                subject = "user-1",
            )
        )
    }

    private fun event(
        id: String,
        name: String,
        venueName: String = "",
        startTimeIso: String = "",
        endTimeIso: String = "",
    ): TenantEvent = TenantEvent(
        eventId = id,
        name = name,
        status = TenantEventStatus.OPEN,
        venueName = venueName,
        startTimeIso = startTimeIso,
        endTimeIso = endTimeIso,
    )

    private class FakeMembershipDirectory(
        private val assignedEventIds: Set<String>,
    ) : MembershipDirectory {
        var lastExpectedTenantId: String? = null
            private set

        override suspend fun getMyMembership(): TenantMembership = TenantMembership(
            userId = "user-1",
            tenantId = "tenant-1",
            tenantRole = TenantRole.STAFF,
            displayName = "User One",
            assignedEventIds = assignedEventIds,
        )

        override suspend fun getMyMembership(expectedTenantId: String?): TenantMembership {
            lastExpectedTenantId = expectedTenantId
            return getMyMembership()
        }
    }

    private class FakeTenantDirectory(
        private val events: List<TenantEvent> = emptyList(),
        var error: Throwable? = null,
        private val suspendForeverSubdomain: String? = null,
    ) : TenantDirectory {
        var lastSubdomain: String? = null
            private set

        override suspend fun resolveTenant(subdomain: String): TenantIdentity {
            lastSubdomain = subdomain
            error?.let { throw it }
            if (subdomain == suspendForeverSubdomain) {
                awaitCancellation()
            }
            return TenantIdentity(subdomain = subdomain, tenantId = "tenant-1")
        }

        override suspend fun listEvents(tenantId: String): List<TenantEvent> {
            error?.let { throw it }
            return events
        }
    }
}
