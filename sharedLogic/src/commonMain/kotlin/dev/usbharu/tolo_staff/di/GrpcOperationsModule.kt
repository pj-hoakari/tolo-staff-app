package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.auth.DpopKeyStore
import dev.usbharu.tolo_staff.feature.appshell.AssignmentStatusService
import dev.usbharu.tolo_staff.feature.appshell.EventRepository
import dev.usbharu.tolo_staff.feature.appshell.GrpcAssignmentStatusService
import dev.usbharu.tolo_staff.feature.appshell.ReportRepository
import dev.usbharu.tolo_staff.feature.appshell.createGrpcReportRepository
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.feature.contactchat.ContactChatService
import dev.usbharu.tolo_staff.feature.contactchat.GrpcContactChatService
import dev.usbharu.tolo_staff.feature.contactchat.GrpcContactChatWriter
import dev.usbharu.tolo_staff.feature.session.SessionEventRepository
import dev.usbharu.tolo_staff.feature.tenant.GrpcMembershipDirectory
import dev.usbharu.tolo_staff.feature.tenant.GrpcTenantDirectory
import dev.usbharu.tolo_staff.feature.tenant.MembershipDirectory
import dev.usbharu.tolo_staff.feature.tenant.TenantDirectory
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.runtime.StackEndpointProvider
import dev.usbharu.tolo_staff.runtime.StackUrlResolver
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.ConnectionStateReporter
import dev.usbharu.tolo_staff.streaming.FirestoreTokenIssuer
import dev.usbharu.tolo_staff.streaming.GrpcDpopProofProvider
import dev.usbharu.tolo_staff.streaming.GrpcBackedOperationsStreamDataSource
import dev.usbharu.tolo_staff.streaming.GrpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.GrpcOperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.GrpcOperationsPollingRemoteDataSource
import dev.usbharu.tolo_staff.streaming.InstallationDeviceId
import dev.usbharu.tolo_staff.streaming.NoOpGrpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.OperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.OperationsPollingConfig
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsSession
import dev.usbharu.tolo_staff.streaming.OperationsStreamDataSource
import dev.usbharu.tolo_staff.streaming.defaultOperationsPollingConfig
import org.koin.core.module.Module
import org.koin.core.scope.Scope
import org.koin.dsl.module

fun grpcOperationsModule(
    changeNotifier: Scope.() -> OperationsChangeNotifier = { GrpcOperationsChangeNotifier(config = get()) },
): Module = module {
    single { defaultOperationsPollingConfig() }
    single { StackUrlResolver() }
    single {
        val environment = get<DeploymentEnvironment>()
        val resolver = get<StackUrlResolver>()
        StackEndpointProvider(
            initial = if (environment.tenantUrl.isBlank()) {
                null
            } else {
                runCatching { resolver.resolve(environment.tenantUrl, environment) }.getOrNull()
            },
        )
    }
    single { OperationsSession(get<OperationsScope>()) }
    single {
        val endpoints = get<StackEndpointProvider>()
        val session = get<OperationsSession>()
        val dpopKeyStore = get<DpopKeyStore>()
        val dpopProofProvider = GrpcDpopProofProvider { method, url, accessToken ->
            dpopKeyStore.proof(method = method, url = url, accessToken = accessToken)
        }
        fun client(
            metadataProvider: GrpcMetadataProvider,
            dpopProofProvider: GrpcDpopProofProvider? = null,
        ) = ConnectCommunicationClient(
            gatewayUrlProvider = {
                endpoints.current?.gatewayUrl
                    ?: error("The stack URL has not been resolved yet")
            },
            metadataProvider = metadataProvider,
            dpopProofProvider = dpopProofProvider,
        )

        ConnectClients(
            public = client(NoOpGrpcMetadataProvider),
            tenant = client(
                GrpcMetadataProvider {
                    val token = session.current.tenantAccessToken
                    if (token.isBlank()) emptyMap() else mapOf("authorization" to "Bearer $token")
                },
                dpopProofProvider,
            ),
            event = client(
                GrpcMetadataProvider {
                    val token = session.current.accessToken
                    if (token.isBlank()) emptyMap() else mapOf("authorization" to "Bearer $token")
                },
                dpopProofProvider,
            ),
        )
    }
    single<ConnectCommunicationClient> { get<ConnectClients>().event }
    single {
        FirestoreTokenIssuer(
            realtime = get<ConnectCommunicationClient>().realtimeFetchService,
        )
    }
    single<TenantDirectory> {
        val clients = get<ConnectClients>()
        GrpcTenantDirectory(
            publicClient = clients.public,
            tenantClient = clients.tenant,
        )
    }
    single<MembershipDirectory> {
        val authRepository = get<AuthRepository>()
        GrpcMembershipDirectory(
            grpcClient = get<ConnectClients>().tenant,
            currentSubject = { authRepository.state.value.subject },
        )
    }
    single<OperationsChangeNotifier> { changeNotifier() }
    single<ReportRepository> {
        createGrpcReportRepository(
            eventClient = get<ConnectClients>().event,
            session = get(),
            changeNotifier = get(),
        )
    }
    single {
        val session = get<OperationsSession>()
        val eventClient = get<ConnectClients>().event
        ConnectionStateReporter(
            session = session,
            deliveryCoordination = eventClient.deliveryCoordinationService,
            deviceId = get<InstallationDeviceId>().value,
            scopedDeliveryCoordination = { scope ->
                eventClient.withMetadataProvider(
                    GrpcMetadataProvider {
                        mapOf("authorization" to "Bearer ${scope.accessToken}")
                    }
                ).deliveryCoordinationService
            },
        )
    }
    single<EventRepository> { SessionEventRepository(session = get()) }
    single<AssignmentStatusService> {
        GrpcAssignmentStatusService(
            grpcClient = get(),
            session = get(),
        )
    }
    single<OperationsStreamDataSource> {
        val clients = get<ConnectClients>()
        val session = get<OperationsSession>()
        GrpcBackedOperationsStreamDataSource(
            remoteDataSource = GrpcOperationsPollingRemoteDataSource(
                grpcClient = clients.event,
                session = session,
                tenantClient = clients.tenant,
            ),
            changeNotifier = get(),
        )
    }
    single<ContactChatService> {
        val clients = get<ConnectClients>()
        val session = get<OperationsSession>()
        GrpcContactChatService(
            dataSource = get(),
            writer = GrpcContactChatWriter(
                grpcClient = clients.event,
                session = session,
            ),
        )
    }
}
