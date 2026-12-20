package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.feature.appshell.AssignmentStatusService
import dev.usbharu.tolo_staff.feature.appshell.EventRepository
import dev.usbharu.tolo_staff.feature.appshell.NoOpAssignmentStatusService
import dev.usbharu.tolo_staff.feature.appshell.NoOpEventRepository
import dev.usbharu.tolo_staff.feature.appshell.NoOpReportRepository
import dev.usbharu.tolo_staff.feature.appshell.ReportRepository
import dev.usbharu.tolo_staff.feature.contactchat.ContactChatService
import dev.usbharu.tolo_staff.feature.contactchat.NoOpContactChatService
import dev.usbharu.tolo_staff.feature.tenant.MembershipDirectory
import dev.usbharu.tolo_staff.feature.tenant.TenantDirectory
import dev.usbharu.tolo_staff.feature.tenant.TenantEvent
import dev.usbharu.tolo_staff.feature.tenant.TenantIdentity
import dev.usbharu.tolo_staff.feature.tenant.TenantMembership
import dev.usbharu.tolo_staff.feature.tenant.TenantRole
import dev.usbharu.tolo_staff.runtime.StackEndpointProvider
import dev.usbharu.tolo_staff.runtime.StackUrlResolver
import dev.usbharu.tolo_staff.streaming.NoOpOperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.NoOpOperationsStreamDataSource
import dev.usbharu.tolo_staff.streaming.OperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsSession
import dev.usbharu.tolo_staff.streaming.OperationsStreamDataSource
import org.koin.core.module.Module
import org.koin.dsl.module

actual fun platformModule(): Module = module {
    single<OperationsChangeNotifier> { NoOpOperationsChangeNotifier() }
    single<OperationsStreamDataSource> { NoOpOperationsStreamDataSource() }
    single<ContactChatService> { NoOpContactChatService() }
    single<ReportRepository> { NoOpReportRepository() }
    single<EventRepository> { NoOpEventRepository() }
    single<AssignmentStatusService> { NoOpAssignmentStatusService() }

    single<TenantDirectory> { JvmStubTenantDirectory() }
    single<MembershipDirectory> { JvmStubMembershipDirectory() }
    single { OperationsSession(getOrNull<OperationsScope>() ?: OperationsScope()) }
    single { StackEndpointProvider() }
    single { StackUrlResolver() }
}

private const val JVM_STUB_TENANT_ID = "jvm-stub-tenant"

private class JvmStubTenantDirectory : TenantDirectory {
    override suspend fun resolveTenant(subdomain: String): TenantIdentity =
        TenantIdentity(subdomain = subdomain, tenantId = JVM_STUB_TENANT_ID)

    override suspend fun listEvents(tenantId: String): List<TenantEvent> = emptyList()
}

private class JvmStubMembershipDirectory : MembershipDirectory {
    override suspend fun getMyMembership(): TenantMembership = TenantMembership(
        userId = "jvm-stub-user",
        tenantId = JVM_STUB_TENANT_ID,
        tenantRole = TenantRole.STAFF,
        displayName = "JVM Stub",
        assignedEventIds = emptySet(),
    )
}
