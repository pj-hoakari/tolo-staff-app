package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.feature.appshell.AssignmentStatusService
import dev.usbharu.tolo_staff.feature.appshell.EventRepository
import dev.usbharu.tolo_staff.feature.appshell.GrpcAssignmentStatusService
import dev.usbharu.tolo_staff.feature.appshell.NoOpReportRepository
import dev.usbharu.tolo_staff.feature.appshell.ReportRepository
import dev.usbharu.tolo_staff.feature.contactchat.ContactChatService
import dev.usbharu.tolo_staff.feature.contactchat.GrpcContactChatService
import dev.usbharu.tolo_staff.feature.session.SessionEventRepository
import dev.usbharu.tolo_staff.feature.tenant.GrpcMembershipDirectory
import dev.usbharu.tolo_staff.feature.tenant.GrpcTenantDirectory
import dev.usbharu.tolo_staff.feature.tenant.MembershipDirectory
import dev.usbharu.tolo_staff.feature.tenant.TenantDirectory
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.runtime.DeploymentUrls
import dev.usbharu.tolo_staff.streaming.GrpcBackedOperationsStreamDataSource
import dev.usbharu.tolo_staff.streaming.GrpcCommunicationClient
import dev.usbharu.tolo_staff.streaming.GrpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.GrpcOperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.GrpcOperationsPollingRemoteDataSource
import dev.usbharu.tolo_staff.streaming.NoOpGrpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.OperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.OperationsPollingConfig
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsSession
import dev.usbharu.tolo_staff.streaming.OperationsStreamDataSource
import dev.usbharu.tolo_staff.streaming.defaultOperationsPollingConfig
import dev.usbharu.tolo_staff.streaming.eventGrpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.tenantGrpcMetadataProvider
import org.koin.core.module.Module
import org.koin.core.scope.Scope
import org.koin.dsl.module

fun grpcOperationsModule(
    changeNotifier: Scope.() -> OperationsChangeNotifier = { GrpcOperationsChangeNotifier(config = get()) },
): Module = module {
    single { defaultOperationsPollingConfig() }
    single { get<DeploymentEnvironment>().resolveUrls() }
    single {
        val urls = get<DeploymentUrls>()
        val scope = get<OperationsScope>()
        fun client(metadataProvider: GrpcMetadataProvider) =
            GrpcCommunicationClient(
                host = urls.gatewayHost,
                port = urls.gatewayPort,
                secure = urls.gatewaySecure,
                metadataProvider = metadataProvider,
            )

        GrpcClients(
            public = client(NoOpGrpcMetadataProvider),
            tenant = client(scope.tenantGrpcMetadataProvider()),
            event = client(scope.eventGrpcMetadataProvider()),
        )
    }
    single<GrpcCommunicationClient> { get<GrpcClients>().event }
    single { OperationsSession(get<OperationsScope>()) }
    single<TenantDirectory> {
        val clients = get<GrpcClients>()
        GrpcTenantDirectory(
            publicClient = clients.public,
            tenantClient = clients.tenant,
        )
    }
    single<MembershipDirectory> { GrpcMembershipDirectory(grpcClient = get<GrpcClients>().tenant) }
    single<OperationsChangeNotifier> { changeNotifier() }
    single<ReportRepository> { NoOpReportRepository() }
    single<EventRepository> { SessionEventRepository(session = get()) }
    single<AssignmentStatusService> {
        GrpcAssignmentStatusService(
            grpcClient = get(),
            session = get(),
        )
    }
    single<OperationsStreamDataSource> {
        GrpcBackedOperationsStreamDataSource(
            remoteDataSource = GrpcOperationsPollingRemoteDataSource(
                grpcClient = get(),
                session = get(),
            ),
            changeNotifier = get(),
        )
    }
    single<ContactChatService> { GrpcContactChatService(dataSource = get(), grpcClient = get()) }
}
