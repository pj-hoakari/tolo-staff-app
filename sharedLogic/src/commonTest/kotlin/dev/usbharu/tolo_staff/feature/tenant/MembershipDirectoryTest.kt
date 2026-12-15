package dev.usbharu.tolo_staff.feature.tenant

import kotlin.test.Test
import kotlin.test.assertEquals
import tolo.relation.v1.EventRole
import tolo.relation.v1.Membership
import tolo.relation.v1.Role
import tolo.relation.v1.invoke

class MembershipDirectoryTest {
    @Test
    fun `maps the membership and assigned event ids`() {
        val membership = Membership {
            userId = "user-1"
            tenantId = "tenant-1"
            tenantRole = Role.ROLE_STAFF
            displayName = "User One"
            eventRoles = listOf(
                EventRole {
                    eventId = "event-1"
                    role = Role.ROLE_STAFF
                },
                EventRole {
                    eventId = ""
                    role = Role.ROLE_STAFF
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
}
