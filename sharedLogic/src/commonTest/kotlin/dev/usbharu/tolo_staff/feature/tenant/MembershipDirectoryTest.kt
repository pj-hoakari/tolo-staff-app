package dev.usbharu.tolo_staff.feature.tenant

import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.ConnectRpcException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import tolo.relation.v1.*
import tolo.relation.v1.invoke

class MembershipDirectoryTest {
    @Test
    fun `maps the membership and assigned event ids`() {
        val membership = Membership {
            userId = "user-1"
            tenantId = "tenant-1"
            tenantRole = Role.STAFF
            displayName = "User One"
            eventRoles = listOf(
                EventRole {
                    eventId = "event-1"
                    role = Role.STAFF
                },
                EventRole {
                    eventId = ""
                    role = Role.STAFF
                },
            )
        }

        val mapped = membership.toTenantMembership()

        assertEquals("user-1", mapped.userId)
        assertEquals("tenant-1", mapped.tenantId)
        assertEquals(TenantRole.STAFF, mapped.tenantRole)
        assertEquals("User One", mapped.displayName)
        assertEquals(setOf("event-1"), mapped.assignedEventIds)
    }

    @Test
    fun `falls back to listing memberships for a case-insensitive unimplemented code and filters by tenant`() = runTest {
        val service = FakeRelationAdminService(
            getMyMembershipError = ConnectRpcException(
                code = "UNIMPLEMENTED",
                message = "not implemented",
                httpStatus = 501,
            ),
            memberships = listOf(
                membership("user-1", "tenant-1"),
                membership("user-2", "tenant-2"),
                membership("user-1", "tenant-2"),
            ),
        )
        val directory = GrpcMembershipDirectory(
            grpcClient = fakeConnectClient(service),
            currentSubject = { "user-1" },
        )

        val result = directory.getMyMembership(expectedTenantId = "tenant-2")

        assertEquals("user-1", result.userId)
        assertEquals("tenant-2", result.tenantId)
    }

    @Test
    fun `rethrows non-unimplemented getMyMembership failures`() = runTest {
        val failure = ConnectRpcException(
            code = "INTERNAL",
            message = "boom",
            httpStatus = 500,
        )
        val service = FakeRelationAdminService(getMyMembershipError = failure)
        val directory = GrpcMembershipDirectory(
            grpcClient = fakeConnectClient(service),
            currentSubject = { "user-1" },
        )

        val thrown = assertFailsWith<ConnectRpcException> {
            directory.getMyMembership()
        }
        assertEquals("INTERNAL", thrown.code)
    }

    private fun membership(userId: String, tenantId: String): Membership = Membership {
        this.userId = userId
        this.tenantId = tenantId
        tenantRole = Role.STAFF
        displayName = "User $userId"
    }

    private fun fakeConnectClient(
        service: RelationAdminService,
    ): ConnectCommunicationClient = object : ConnectCommunicationClient("https://gateway.example") {
        override val relationAdminService: RelationAdminService = service
    }
}

private class FakeRelationAdminService(
    private val getMyMembershipError: Throwable? = null,
    private val memberships: List<Membership> = emptyList(),
) : RelationAdminService {
    override suspend fun getMyMembership(message: GetMyMembershipRequest): GetMyMembershipResponse {
        getMyMembershipError?.let { throw it }
        val membership = memberships.firstOrNull()
            ?: error("No membership configured for test")
        return GetMyMembershipResponse {
            this.membership = membership
        }
    }

    override suspend fun listMemberships(message: ListMembershipsRequest): ListMembershipsResponse =
        ListMembershipsResponse {
            this.memberships = this@FakeRelationAdminService.memberships
        }

    override suspend fun createTenantInvitation(message: CreateTenantInvitationRequest): CreateTenantInvitationResponse =
        error("unused")

    override suspend fun listTenantInvitations(message: ListTenantInvitationsRequest): ListTenantInvitationsResponse =
        error("unused")

    override suspend fun revokeTenantInvitation(message: RevokeTenantInvitationRequest): RevokeTenantInvitationResponse =
        error("unused")

    override suspend fun acceptTenantInvitation(message: AcceptTenantInvitationRequest): AcceptTenantInvitationResponse =
        error("unused")

    override suspend fun addTenantMember(message: AddTenantMemberRequest): AddTenantMemberResponse =
        error("unused")

    override suspend fun changeTenantRole(message: ChangeTenantRoleRequest): ChangeTenantRoleResponse =
        error("unused")

    override suspend fun grantEventRole(message: GrantEventRoleRequest): GrantEventRoleResponse =
        error("unused")

    override suspend fun revokeRole(message: RevokeRoleRequest): RevokeRoleResponse =
        error("unused")
}
