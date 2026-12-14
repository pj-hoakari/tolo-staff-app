package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.feature.appshell.AppShellViewModel
import dev.usbharu.tolo_staff.feature.contactchat.ContactChatService
import dev.usbharu.tolo_staff.feature.contactchat.ContactChatViewModel
import dev.usbharu.tolo_staff.feature.sample.SampleViewModel
import dev.usbharu.tolo_staff.feature.session.SessionViewModel
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.runtime.defaultDeploymentEnvironment
import dev.usbharu.tolo_staff.streaming.CurrentStaffSession
import dev.usbharu.tolo_staff.streaming.GrpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.MockCurrentStaffSession
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.grpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepository
import dev.usbharu.tolo_staff.streaming.OperationsOverviewRepositoryImpl
import org.koin.core.context.startKoin
import org.koin.dsl.module

val coreModule = module {
    single<GrpcMetadataProvider> { get<OperationsScope>().grpcMetadataProvider() }
    single<CurrentStaffSession> { MockCurrentStaffSession(dataSource = get()) }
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
            operationsSession = get(),
        )
    }
}

object KoinInitializer {
    private val logger = AppLogger.withTag("KoinInitializer")
    private var started = false

    fun start(scope: OperationsScope = OperationsScope()) {
        start(scope = scope, environment = defaultDeploymentEnvironment())
    }

    fun start(
        scope: OperationsScope,
        environment: DeploymentEnvironment,
    ) {
        if (started) {
            logger.debug { "start skipped because Koin is already initialized" }
            return
        }

        logger.info {
            "Starting Koin modules for shared logic: environment=${environment.id}, eventIdBlank=${scope.eventId.isBlank()}, tenantIdBlank=${scope.tenantId.isBlank()}, accessTokenBlank=${scope.accessToken.isBlank()}"
        }
        startKoin {
            modules(
                module {
                    single { scope }
                    single { environment }
                },
                coreModule,
                platformModule(),
            )
        }
        started = true
        logger.info { "Koin started successfully" }
    }
}
