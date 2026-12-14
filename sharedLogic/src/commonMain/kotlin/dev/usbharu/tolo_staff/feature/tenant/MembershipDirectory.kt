package dev.usbharu.tolo_staff.feature.tenant

import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import tolo.relation.v1.GetMyMembershipRequest
import tolo.relation.v1.Membership
import tolo.relation.v1.Role
import tolo.relation.v1.invoke

data class TenantMembership(
    val userId: String,
    val tenantId: String,
    val tenantRole: TenantRole,
    val displayName: String,
    val assignedEventIds: Set<String>,
)

enum class TenantRole {
    OWNER,
    STAFF,
    ADMIN,
    UNKNOWN,
}

interface MembershipDirectory {
    suspend fun getMyMembership(): TenantMembership
}

class GrpcMembershipDirectory(
    private val grpcClient: ConnectCommunicationClient,
) : MembershipDirectory {
    private val logger = AppLogger.withTag("GrpcMembershipDirectory")

    override suspend fun getMyMembership(): TenantMembership {
        val response = grpcClient.relationAdminService.GetMyMembership(GetMyMembershipRequest {})
        val membership = response.membership
            ?: error("Tenant Management returned no membership for the current user")
        val mapped = membership.toTenantMembership()
        logger.info {
            "Loaded current membership: tenantId=${mapped.tenantId}, userId=${mapped.userId}, role=${mapped.tenantRole}, assignedEvents=${mapped.assignedEventIds.size}"
        }
        return mapped
    }
}

internal fun Membership.toTenantMembership(): TenantMembership = TenantMembership(
    userId = userId,
    tenantId = tenantId,
    tenantRole = when (tenantRole) {
        Role.ROLE_OWNER -> TenantRole.OWNER
        Role.ROLE_STAFF -> TenantRole.STAFF
        Role.ROLE_ADMIN -> TenantRole.ADMIN
        else -> TenantRole.UNKNOWN
    },
    displayName = displayName,
    assignedEventIds = eventRoles.mapNotNull { it.eventId.takeIf(String::isNotBlank) }.toSet(),
)
