@file:OptIn(ExperimentalRpcApi::class, InternalRpcApi::class)

package dev.usbharu.tolo_staff.streaming

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlinx.io.write
import kotlinx.rpc.internal.utils.ExperimentalRpcApi
import kotlinx.rpc.internal.utils.InternalRpcApi
import tolo.operation.v1.ListReassignmentsRequest
import tolo.operation.v1.ListReassignmentsRequestInternal
import tolo.operation.v1.ListReassignmentsResponse
import tolo.operation.v1.ListReassignmentsResponseInternal
import tolo.operation.v1.Reassignment
import tolo.operation.v1.invoke

class ConnectRpcClientTest {
    @Test
    fun `posts a protobuf unary request to the connect method path`() = runTest {
        var captured: HttpRequestData? = null
        val httpClient = HttpClient(
            MockEngine { request ->
                captured = request
                respond(
                    content = ByteReadChannel(
                        ListReassignmentsResponseInternal.MARSHALLER.encode(
                            ListReassignmentsResponse {
                                reassignments = listOf(Reassignment { reassignmentId = "reassignment-1" })
                            },
                            null,
                        ).readByteArray(),
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            },
        )
        val client = ConnectRpcClient(
            gatewayUrl = "https://gateway.example",
            httpClient = httpClient,
        )

        val response = client.unary(
            serviceFullName = "tolo.operation.v1.OperationControlService",
            methodName = "ListReassignments",
            request = ListReassignmentsRequest {
                eventId = "event-1"
                tenantId = "tenant-1"
            },
            requestMarshaller = ListReassignmentsRequestInternal.MARSHALLER,
            responseMarshaller = ListReassignmentsResponseInternal.MARSHALLER,
        )

        assertEquals(listOf("reassignment-1"), response.reassignments.map { it.reassignmentId })
        val request = assertNotNull(captured)
        assertEquals(HttpMethod.Post, request.method)
        assertEquals(
            "https://gateway.example/tolo.operation.v1.OperationControlService/ListReassignments",
            request.url.toString(),
        )
        assertEquals("application/proto", request.body.contentType?.toString())
        assertEquals("1", request.headers["Connect-Protocol-Version"])
        val decoded = ListReassignmentsRequestInternal.MARSHALLER.decode(
            Buffer().apply { write(request.body.toByteArray()) },
            null,
        )
        assertEquals("event-1", decoded.eventId)
        assertEquals("tenant-1", decoded.tenantId)
    }

    @Test
    fun `adds authorization header from the metadata provider`() = runTest {
        var captured: HttpRequestData? = null
        val httpClient = HttpClient(
            MockEngine { request ->
                captured = request
                respond(
                    content = ByteReadChannel(
                        ListReassignmentsResponseInternal.MARSHALLER.encode(
                            ListReassignmentsResponse {},
                            null,
                        ).readByteArray(),
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                )
            },
        )
        val client = ConnectRpcClient(
            gatewayUrl = "https://gateway.example/",
            metadataProvider = GrpcMetadataProvider { mapOf("authorization" to "Bearer event-token") },
            httpClient = httpClient,
        )

        client.unary(
            serviceFullName = "tolo.operation.v1.OperationControlService",
            methodName = "ListReassignments",
            request = ListReassignmentsRequest {},
            requestMarshaller = ListReassignmentsRequestInternal.MARSHALLER,
            responseMarshaller = ListReassignmentsResponseInternal.MARSHALLER,
        )

        val request = assertNotNull(captured)
        assertEquals("Bearer event-token", request.headers[HttpHeaders.Authorization])
    }

    @Test
    fun `maps a connect error json body to ConnectRpcException`() = runTest {
        val httpClient = HttpClient(
            MockEngine {
                respond(
                    content = ByteReadChannel(
                        """{"code":"permission_denied","message":"missing event role"}"""
                    ),
                    status = HttpStatusCode.Forbidden,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val client = ConnectRpcClient(
            gatewayUrl = "https://gateway.example",
            httpClient = httpClient,
        )

        val failure = assertFailsWith<ConnectRpcException> {
            client.unary(
                serviceFullName = "tolo.operation.v1.OperationControlService",
                methodName = "ListReassignments",
                request = ListReassignmentsRequest {},
                requestMarshaller = ListReassignmentsRequestInternal.MARSHALLER,
                responseMarshaller = ListReassignmentsResponseInternal.MARSHALLER,
            )
        }

        assertEquals("permission_denied", failure.code)
        assertEquals("missing event role", failure.message)
        assertEquals(403, failure.httpStatus)
    }
}
