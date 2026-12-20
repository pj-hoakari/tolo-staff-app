@file:OptIn(ExperimentalRpcApi::class, InternalRpcApi::class)

package dev.usbharu.tolo_staff.streaming

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.io.readByteArray
import kotlinx.rpc.internal.utils.ExperimentalRpcApi
import kotlinx.rpc.internal.utils.InternalRpcApi
import tolo.graph.v1.GetPublishedGraphResponse
import tolo.graph.v1.GraphDocument
import tolo.graph.v1.GraphEdge
import tolo.graph.v1.GraphNode
import tolo.graph.v1.invoke
import tolo.kernel.v1.GraphAnchor
import tolo.kernel.v1.invoke
import tolo.operation.v1.Audience
import tolo.operation.v1.ListReassignmentsResponse
import tolo.operation.v1.ListReassignmentsResponseInternal
import tolo.operation.v1.ListStaffMessagesResponse
import tolo.operation.v1.ListStaffMessagesResponseInternal
import tolo.operation.v1.Reassignment
import tolo.operation.v1.ReassignmentStatus
import tolo.operation.v1.ReportPriority
import tolo.operation.v1.StaffMessage
import tolo.operation.v1.StaffMessageKind
import tolo.operation.v1.invoke
import tolo.relation.v1.ListMembershipsResponse
import tolo.relation.v1.ListMembershipsResponseInternal
import tolo.relation.v1.Membership
import tolo.relation.v1.Role
import tolo.relation.v1.invoke

class GrpcOperationsPollingRemoteDataSourceTest {
    @Test
    fun `reassignment maps directed status to pending assignment`() {
        val reassignment = Reassignment {
            reassignmentId = "reassignment-1"
            eventId = "event-1"
            staffUserId = "tanaka"
            status = ReassignmentStatus.DIRECTED
            target = Reassignment.Target.ObservationPointId("point-1")
        }

        val mapped = reassignment.toOperationAssignment()

        assertEquals("reassignment-1", mapped.assignId)
        assertEquals("tanaka", mapped.staffId)
        assertEquals("point-1", mapped.pointId)
        assertEquals(OperationAssignmentStatus.PENDING, mapped.status)
    }

    @Test
    fun `reassignment maps acknowledged status to en route assignment`() {
        val reassignment = Reassignment {
            reassignmentId = "reassignment-2"
            staffUserId = "tanaka"
            status = ReassignmentStatus.ACKNOWLEDGED
            target = Reassignment.Target.GatePointId("gate-1")
        }

        assertEquals(OperationAssignmentStatus.EN_ROUTE, reassignment.toOperationAssignment().status)
    }

    @Test
    fun `reassignment maps arrived status to active assignment`() {
        val reassignment = Reassignment {
            reassignmentId = "reassignment-2"
            staffUserId = "tanaka"
            status = ReassignmentStatus.ARRIVED
            target = Reassignment.Target.GatePointId("gate-1")
        }

        val mapped = reassignment.toOperationAssignment()

        assertEquals("gate-1", mapped.pointId)
        assertEquals(OperationAssignmentStatus.ACTIVE, mapped.status)
    }

    @Test
    fun `reassignment anchor on a point maps to the anchor point id`() {
        val reassignment = Reassignment {
            reassignmentId = "reassignment-3"
            staffUserId = "tanaka"
            status = ReassignmentStatus.DIRECTED
            target = Reassignment.Target.Anchor(
                GraphAnchor {
                    target = GraphAnchor.Target.PointId("point-2")
                }
            )
        }

        assertEquals("point-2", reassignment.toOperationAssignment().pointId)
    }

    @Test
    fun `reassignment anchor on a route keeps the route id as the point id`() {
        val reassignment = Reassignment {
            reassignmentId = "reassignment-4"
            staffUserId = "tanaka"
            status = ReassignmentStatus.DIRECTED
            target = Reassignment.Target.Anchor(
                GraphAnchor {
                    target = GraphAnchor.Target.RouteId("route-1")
                }
            )
        }

        assertEquals("route-1", reassignment.toOperationAssignment().pointId)
    }

    @Test
    fun `staff message maps to active instruction for the requesting staff`() {
        val message = StaffMessage {
            messageId = "message-1"
            eventId = "event-1"
            senderUserId = "headquarters"
            audience = Audience.STAFF
            body = "列整理を開始\nAゲート前に誘導してください"
            sentAt = Timestamp {
                seconds = 1_750_324_800L
                nanos = 123_000_000
            }
            kind = StaffMessageKind.NORMAL
        }

        val mapped = message.toOperationInstruction(staffIds = listOf("tanaka"))

        assertEquals("message-1", mapped.instructionId)
        assertEquals(listOf("tanaka"), mapped.staffIds)
        assertEquals("列整理を開始", mapped.title)
        assertEquals("Aゲート前に誘導してください", mapped.description)
        assertEquals(OperationInstructionStatus.ACTIVE, mapped.status)
        assertEquals("staff", mapped.threadId)
        assertEquals("headquarters", mapped.senderId)
        assertEquals("headquarters", mapped.senderName)
        assertEquals(Instant.fromEpochSeconds(1_750_324_800L, 123_000_000).toString(), mapped.updatedAt)
    }

    @Test
    fun `single line staff message keeps full body as description`() {
        val message = StaffMessage {
            messageId = "message-2"
            senderUserId = "headquarters"
            audience = Audience.STAFF
            body = "配置を確認してください"
            sentAt = Timestamp { seconds = 1_750_324_800L }
        }

        val mapped = message.toOperationInstruction(staffIds = listOf("tanaka"))

        assertEquals("本部からの連絡", mapped.title)
        assertEquals("配置を確認してください", mapped.description)
    }

    @Test
    fun `staff instruction resolves sender display name from staff list`() {
        val message = StaffMessage {
            messageId = "message-3"
            senderUserId = "sato"
            audience = Audience.STAFF
            body = "巡回を開始します"
        }

        val mapped = message.toOperationInstruction(
            staffIds = listOf("tanaka"),
            staffNames = mapOf("sato" to "佐藤"),
        )

        assertEquals("佐藤", mapped.senderName)
        assertEquals("sato", mapped.senderId)
    }

    @Test
    fun `report messages are not mapped to instructions`() {
        val message = StaffMessage {
            messageId = "report-1"
            senderUserId = "tanaka"
            audience = Audience.STAFF
            body = "混雑報告\n南口が混雑"
            kind = StaffMessageKind.REPORT
            priority = ReportPriority.HIGH
        }

        assertNull(message.toOperationInstructionOrNull(staffIds = listOf("tanaka")))
    }

    @Test
    fun `staff messages are mapped to event wide operation messages with report links`() {
        val reportMessage = StaffMessage {
            messageId = "report-1"
            senderUserId = "tanaka"
            audience = Audience.STAFF
            body = "混雑報告\n南口が混雑"
            kind = StaffMessageKind.REPORT
            sentAt = Timestamp { seconds = 1_750_324_800L }
        }
        val plainMessage = StaffMessage {
            messageId = "message-1"
            senderUserId = "sato"
            audience = Audience.STAFF
            body = "配置につきました"
            kind = StaffMessageKind.NORMAL
            sentAt = Timestamp { seconds = 1_750_324_900L }
        }

        val reportOperationMessage = reportMessage.toOperationMessage(mapOf("tanaka" to "田中"))
        val plainOperationMessage = plainMessage.toOperationMessage(mapOf("sato" to "佐藤"))

        assertEquals("staff", reportOperationMessage.threadId)
        assertEquals(OperationMessageType.REPORT, reportOperationMessage.messageType)
        assertEquals("report-1", reportOperationMessage.reportId)
        assertEquals("report-1", reportOperationMessage.messageId)
        assertEquals("田中", reportOperationMessage.senderName)
        assertEquals("混雑報告\n南口が混雑", reportOperationMessage.text)

        assertEquals("staff", plainOperationMessage.threadId)
        assertEquals(OperationMessageType.SIMPLE, plainOperationMessage.messageType)
        assertEquals(null, plainOperationMessage.reportId)
        assertEquals("佐藤", plainOperationMessage.senderName)
        assertEquals("配置につきました", plainOperationMessage.text)
    }

    @Test
    fun `staff messages are deduplicated across audiences and sorted oldest first`() {
        val newer = StaffMessage {
            messageId = "message-2"
            sentAt = Timestamp { seconds = 2_000L }
        }
        val older = StaffMessage {
            messageId = "message-1"
            sentAt = Timestamp { seconds = 1_000L }
        }

        val sorted = listOf(newer, older, newer).oldestStaffMessagesFirst()

        assertEquals(listOf("message-1", "message-2"), sorted.map { it.messageId })
    }

    @Test
    fun `staff thread uses the latest message sent time`() {
        val thread = buildStaffThread(
            listOf(
                StaffMessage {
                    messageId = "message-1"
                    sentAt = Timestamp { seconds = 1_000L }
                },
                StaffMessage {
                    messageId = "message-2"
                    sentAt = Timestamp { seconds = 2_000L }
                },
            )
        )

        assertEquals("staff", thread.threadId)
        assertEquals("スタッフ連絡", thread.displayTitle)
        assertEquals(emptyList(), thread.members)
        assertEquals(Instant.fromEpochSeconds(2_000L).toString(), thread.updatedAt)
    }

    @Test
    fun `staff list merges memberships with assignment only staff`() {
        val memberships = listOf(
            Membership {
                userId = "tanaka"
                displayName = "田中"
                tenantRole = Role.STAFF
            },
            Membership {
                userId = "sato"
                displayName = ""
                tenantRole = Role.OWNER
            },
        )
        val assignments = listOf(
            OperationAssignment(
                assignId = "assign-1",
                pointId = "point-1",
                staffId = "tanaka",
                status = OperationAssignmentStatus.ACTIVE,
            ),
            OperationAssignment(
                assignId = "assign-2",
                pointId = "point-2",
                staffId = "suzuki",
                status = OperationAssignmentStatus.ACTIVE,
            ),
        )

        val merged = mergeOperationStaff(memberships, assignments)

        assertEquals(listOf("tanaka", "sato", "suzuki"), merged.map { it.staffId })
        assertEquals("田中", merged.first().name)
        assertEquals(listOf("スタッフ"), merged.first().roles)
        assertEquals("sato", merged[1].name)
        assertEquals(listOf("オーナー"), merged[1].roles)
        assertEquals("suzuki", merged[2].name)
    }

    @Test
    fun `published graph response maps nodes and edges to points`() {
        val response = GetPublishedGraphResponse {
            revisionId = "rev-1"
            document = GraphDocument {
                nodes = listOf(
                    GraphNode {
                        nodeId = "node-a"
                        labels = mapOf("ja" to "Aゲート", "en" to "Gate A")
                    },
                    GraphNode {
                        nodeId = "node-b"
                        labels = mapOf("en" to "Gate B")
                    },
                    GraphNode {
                        nodeId = "node-c"
                    },
                )
                edges = listOf(
                    GraphEdge {
                        edgeId = "edge-1"
                        sourceNodeId = "node-a"
                        targetNodeId = "node-b"
                    },
                    GraphEdge {
                        edgeId = "edge-2"
                        sourceNodeId = "node-a"
                        targetNodeId = "node-b"
                        label = "連絡通路"
                    },
                )
            }
        }

        val points = response.toOperationPoints().associateBy { it.pointId }

        assertEquals("Aゲート", points["node-a"]?.name)
        assertEquals("地点", points["node-a"]?.description)
        assertEquals("Gate B", points["node-b"]?.name)
        assertEquals("node-c", points["node-c"]?.name)
        assertEquals("Aゲート → Gate B", points["edge-1"]?.name)
        assertEquals("通路", points["edge-1"]?.description)
        assertEquals("連絡通路", points["edge-2"]?.name)
        assertEquals("graph.getPublishedGraph", points["node-a"]?.reason)
    }

    @Test
    fun `zero timestamps format as empty strings`() {
        assertEquals("", (null as Timestamp?).toIsoString())
        assertEquals("", Timestamp { seconds = 0L; nanos = 0 }.toIsoString())
        assertEquals(
            Instant.fromEpochSeconds(1_750_324_800L).toString(),
            Timestamp { seconds = 1_750_324_800L }.toIsoString(),
        )
    }

    @Test
    fun `staff snapshot fetches memberships and staff messages once`() = runTest {
        val requestPaths = mutableListOf<String>()
        val httpClient = HttpClient(
            MockEngine { request ->
                val path = request.url.encodedPath
                requestPaths += path
                val bytes = when {
                    path.endsWith("/ListMemberships") -> ListMembershipsResponseInternal.MARSHALLER
                        .encode(ListMembershipsResponse {}, null)
                        .readByteArray()

                    path.endsWith("/ListReassignments") -> ListReassignmentsResponseInternal.MARSHALLER
                        .encode(ListReassignmentsResponse {}, null)
                        .readByteArray()

                    path.endsWith("/ListStaffMessages") -> ListStaffMessagesResponseInternal.MARSHALLER
                        .encode(
                            ListStaffMessagesResponse {
                                messages = listOf(
                                    StaffMessage {
                                        messageId = "message-1"
                                        eventId = "event-1"
                                        senderUserId = "tanaka"
                                        audience = Audience.STAFF
                                        body = "hello"
                                        kind = StaffMessageKind.NORMAL
                                        sentAt = Timestamp { seconds = 1_000L }
                                    }
                                )
                            },
                            null,
                        )
                        .readByteArray()

                    else -> error("Unexpected request path: $path")
                }
                respond(
                    content = ByteReadChannel(bytes),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            },
        )
        val client = ConnectCommunicationClient(
            gatewayUrl = "https://gateway.example",
            httpClient = httpClient,
        )
        val session = OperationsSession(
            OperationsScope(
                tenantId = "tenant-1",
                eventId = "event-1",
                accessToken = "token",
            )
        )
        val remote = GrpcOperationsPollingRemoteDataSource(
            grpcClient = client,
            session = session,
            tenantClient = client,
        )

        val snapshot = remote.fetchStaffSnapshot()

        assertEquals(1, snapshot.messages.size)
        assertEquals(1, requestPaths.count { it.endsWith("/ListMemberships") })
        assertEquals(1, requestPaths.count { it.endsWith("/ListReassignments") })
        assertEquals(2, requestPaths.count { it.endsWith("/ListStaffMessages") })
    }
}
