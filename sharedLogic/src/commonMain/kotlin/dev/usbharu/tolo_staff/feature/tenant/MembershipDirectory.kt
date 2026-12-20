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

    suspend fun getMyMembership(expectedTenantId: String?): TenantMembership =
        getMyMembership()
}

class GrpcMembershipDirectory(
    private val grpcClient: ConnectCommunicationClient,
    private val currentSubject: () -> String? = { null },
) : MembershipDirectory {
    private val logger = AppLogger.withTag("GrpcMembershipDirectory")

    override suspend fun getMyMembership(): TenantMembership =
        getMyMembership(expectedTenantId = null)

    override suspend fun getMyMembership(expectedTenantId: String?): TenantMembership = try {
        val response = grpcClient.relationAdminService.getMyMembership(GetMyMembershipRequest {})
        response.membership.toTenantMembership(source = "GetMyMembership")
    } catch (failure: ConnectRpcException) {
        if (!failure.code.equals(UNIMPLEMENTED_CODE, ignoreCase = true)) {
            throw failure
        }
        logger.warn {
            "GetMyMembership is not implemented by this deployment; falling back to ListMemberships for the current subject"
        }
        getMyMembershipByListingSelf(expectedTenantId = expectedTenantId)
    }

    private suspend fun getMyMembershipByListingSelf(
        expectedTenantId: String? = null,
    ): TenantMembership {
        val subject = currentSubject()?.takeIf(String::isNotBlank)
            ?: error("Cannot resolve the current membership without an authenticated subject")
        val response = grpcClient.relationAdminService.listMemberships(
            ListMembershipsRequest { filter = ListMembershipsRequest.Filter.UserId(subject) }
        )
        val expectedTenant = expectedTenantId?.takeIf(String::isNotBlank)
        val membership = response.memberships.firstOrNull { candidate ->
            candidate.userId == subject &&
                (expectedTenant == null || candidate.tenantId == expectedTenant)
        }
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
        Role.OWNER -> TenantRole.OWNER
        Role.STAFF -> TenantRole.STAFF
        Role.ADMIN -> TenantRole.ADMIN
        else -> TenantRole.UNKNOWN
    },
    displayName = displayName,
    assignedEventIds = eventRoles.mapNotNull { it.eventId.takeIf(String::isNotBlank) }.toSet(),
)
