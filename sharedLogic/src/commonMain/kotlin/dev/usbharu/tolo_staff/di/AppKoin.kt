package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.auth.DpopKeyStore
import dev.usbharu.tolo_staff.auth.createDpopKeyStore
import dev.usbharu.tolo_staff.feature.appshell.AppShellViewModel
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.feature.auth.AuthViewModel
import dev.usbharu.tolo_staff.feature.contactchat.ContactChatService
import dev.usbharu.tolo_staff.feature.contactchat.ContactChatViewModel
import dev.usbharu.tolo_staff.feature.sample.SampleViewModel
import dev.usbharu.tolo_staff.feature.session.SessionViewModel
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.runtime.defaultDeploymentEnvironment
import dev.usbharu.tolo_staff.streaming.AppForegroundState
import dev.usbharu.tolo_staff.streaming.AuthenticatedCurrentStaffSession
import dev.usbharu.tolo_staff.streaming.CurrentStaffSession
import dev.usbharu.tolo_staff.streaming.GrpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.InstallationDeviceId
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.grpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepository
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepositoryImpl
import dev.usbharu.tolo_staff.streaming.randomUuidString
import org.koin.core.context.startKoin
import org.koin.dsl.module
import org.koin.mp.KoinPlatform
import kotlinx.coroutines.flow.MutableStateFlow

val coreModule = module {
    single<DpopKeyStore> { createDpopKeyStore() }
    single<GrpcMetadataProvider> { get<OperationsScope>().grpcMetadataProvider() }
    single { AppForegroundState() }
    single<CurrentStaffSession> { AuthenticatedCurrentStaffSession() }
    single<OperationsOverviewRepository> { OperationsOverviewRepositoryImpl(dataSource = get(), eventRepository = get()) }
    factory {
        AppShellViewModel(
            overviewRepository = get(),
            dataSource = get(),
            contactChatService = get(),
            currentStaffSession = get(),
            reportRepository = get(),
            assignmentStatusService = get(),
        )
    }
    factory { ContactChatViewModel(service = get(), currentStaffSession = get()) }
    factory { SampleViewModel() }
    factory {
        SessionViewModel(
            environment = get(),
            tenantDirectory = get(),
            membershipDirectory = get(),
            authRepository = get(),
            currentStaffSession = get(),
            operationsSession = get(),
            endpointProvider = get(),
            stackUrlResolver = get(),
        )
    }
    factory { AuthViewModel(repository = get()) }
}

object KoinInitializer {
    private val logger = AppLogger.withTag("KoinInitializer")
    private val started = MutableStateFlow(false)

    fun start(scope: OperationsScope = OperationsScope()) {
        start(scope = scope, environment = defaultDeploymentEnvironment())
    }

    fun start(
        scope: OperationsScope,
        environment: DeploymentEnvironment,
    ) {
        start(
            scope = scope,
            environment = environment,
            authRepository = AuthRepository().apply { restoreWithoutSession() },
        )
    }

    fun start(
        scope: OperationsScope,
        environment: DeploymentEnvironment,
        authRepository: AuthRepository,
        deviceId: String = randomUuidString(),
    ) {
        if (KoinPlatform.getKoinOrNull() != null) {
            logger.debug { "start skipped because Koin is already initialized" }
            return
        }
        if (!started.compareAndSet(expect = false, update = true)) {
            logger.debug { "start skipped because another start is already in progress" }
            return
        }

        try {
            if (KoinPlatform.getKoinOrNull() != null) {
                logger.debug { "start skipped because Koin was initialized concurrently" }
                return
            }
            logger.info {
                "Starting Koin modules for shared logic: environment=${environment.id}, eventIdBlank=${scope.eventId.isBlank()}, tenantIdBlank=${scope.tenantId.isBlank()}, tenantTokenBlank=${scope.tenantAccessToken.isBlank()}, eventTokenBlank=${scope.accessToken.isBlank()}, deviceId=$deviceId"
            }
            startKoin {
                modules(
                    module {
                        single { scope }
                        single { environment }
                        single { authRepository }
                        single { InstallationDeviceId(deviceId) }
                    },
                    coreModule,
                    platformModule(),
                )
            }
            logger.info { "Koin started successfully" }
        } catch (error: Throwable) {
            started.value = false
            throw error
        }
    }
}
