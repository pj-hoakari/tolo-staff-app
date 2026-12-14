package dev.usbharu.tolo_staff.feature.tenant

import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.ConnectRpcException
import tolo.relation.v1.GetMyMembershipRequest
import tolo.relation.v1.ListMembershipsRequest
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
    private val currentSubject: () -> String? = { null },
) : MembershipDirectory {
    private val logger = AppLogger.withTag("GrpcMembershipDirectory")

    override suspend fun getMyMembership(): TenantMembership = try {
        val response = grpcClient.relationAdminService.GetMyMembership(GetMyMembershipRequest {})
        response.membership.toTenantMembership(source = "GetMyMembership")
    } catch (failure: ConnectRpcException) {
        if (failure.code != UNIMPLEMENTED_CODE) {
            throw failure
        }
        logger.warn {
            "GetMyMembership is not implemented by this deployment; falling back to ListMemberships for the current subject"
        }
        getMyMembershipByListingSelf()
    }

    private suspend fun getMyMembershipByListingSelf(): TenantMembership {
        val subject = currentSubject()?.takeIf(String::isNotBlank)
            ?: error("Cannot resolve the current membership without an authenticated subject")
        val response = grpcClient.relationAdminService.ListMemberships(
            ListMembershipsRequest { filter = ListMembershipsRequest.Filter.UserId(subject) }
        )
        val membership = response.memberships.firstOrNull { it.userId == subject }
        return membership.toTenantMembership(source = "ListMemberships")
    }

    private fun Membership?.toTenantMembership(source: String): TenantMembership {
        val membership = this
            ?: error("Tenant Management returned no membership for the current user")
        val mapped = membership.toTenantMembership()
        logger.info {
            "Loaded current membership: source=$source, tenantId=${mapped.tenantId}, userId=${mapped.userId}, role=${mapped.tenantRole}, assignedEvents=${mapped.assignedEventIds.size}"
        }
        return mapped
    }

    private companion object {
        const val UNIMPLEMENTED_CODE = "unimplemented"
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
