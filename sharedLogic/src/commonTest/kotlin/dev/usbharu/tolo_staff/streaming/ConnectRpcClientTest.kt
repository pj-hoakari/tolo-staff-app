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
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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
    fun `adds dpop header when the bearer token is bound and a proof provider is configured`() = runTest {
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
        val boundToken = jwt("""{"sub":"user-1","cnf":{"jkt":"thumbprint-1"}}""")
        var proofMethod: String? = null
        var proofUrl: String? = null
        var proofToken: String? = null
        val client = ConnectRpcClient(
            gatewayUrl = "https://gateway.example/",
            metadataProvider = GrpcMetadataProvider { mapOf("authorization" to "Bearer $boundToken") },
            httpClient = httpClient,
            dpopProofProvider = GrpcDpopProofProvider { method, url, accessToken ->
                proofMethod = method
                proofUrl = url
                proofToken = accessToken
                "generated-proof"
            },
        )

        client.unary(
            serviceFullName = "tolo.operation.v1.OperationControlService",
            methodName = "ListReassignments",
            request = ListReassignmentsRequest {},
            requestMarshaller = ListReassignmentsRequestInternal.MARSHALLER,
            responseMarshaller = ListReassignmentsResponseInternal.MARSHALLER,
        )

        val request = assertNotNull(captured)
        assertEquals("generated-proof", request.headers["DPoP"])
        assertEquals("Bearer $boundToken", request.headers[HttpHeaders.Authorization])
        assertEquals("POST", proofMethod)
        assertEquals(
            "https://gateway.example/tolo.operation.v1.OperationControlService/ListReassignments",
            proofUrl,
        )
        assertEquals(boundToken, proofToken)
    }

    @Test
    fun `does not add dpop header when the bearer token is unbound`() = runTest {
        var captured: HttpRequestData? = null
        var providerCalls = 0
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
        val unboundToken = jwt("""{"sub":"user-1","aud":"backend-api"}""")
        val client = ConnectRpcClient(
            gatewayUrl = "https://gateway.example",
            metadataProvider = GrpcMetadataProvider { mapOf("authorization" to "Bearer $unboundToken") },
            httpClient = httpClient,
            dpopProofProvider = GrpcDpopProofProvider { _, _, _ ->
                providerCalls += 1
                "generated-proof"
            },
        )

        client.unary(
            serviceFullName = "tolo.operation.v1.OperationControlService",
            methodName = "ListReassignments",
            request = ListReassignmentsRequest {},
            requestMarshaller = ListReassignmentsRequestInternal.MARSHALLER,
            responseMarshaller = ListReassignmentsResponseInternal.MARSHALLER,
        )

        val request = assertNotNull(captured)
        assertEquals(0, providerCalls)
        assertNull(request.headers["DPoP"])
        assertEquals("Bearer $unboundToken", request.headers[HttpHeaders.Authorization])
    }

    @Test
    fun `does not add dpop header without authorization metadata`() = runTest {
        var captured: HttpRequestData? = null
        var providerCalls = 0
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
            gatewayUrl = "https://gateway.example",
            httpClient = httpClient,
            dpopProofProvider = GrpcDpopProofProvider { _, _, _ ->
                providerCalls += 1
                "generated-proof"
            },
        )

        client.unary(
            serviceFullName = "tolo.operation.v1.OperationControlService",
            methodName = "ListReassignments",
            request = ListReassignmentsRequest {},
            requestMarshaller = ListReassignmentsRequestInternal.MARSHALLER,
            responseMarshaller = ListReassignmentsResponseInternal.MARSHALLER,
        )

        val request = assertNotNull(captured)
        assertEquals(0, providerCalls)
        assertNull(request.headers["DPoP"])
    }

    @Test
    fun `treats a malformed bearer token as unbound without failing the request`() = runTest {
        var captured: HttpRequestData? = null
        var providerCalls = 0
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
            gatewayUrl = "https://gateway.example",
            metadataProvider = GrpcMetadataProvider { mapOf("authorization" to "Bearer not-a-jwt") },
            httpClient = httpClient,
            dpopProofProvider = GrpcDpopProofProvider { _, _, _ ->
                providerCalls += 1
                "generated-proof"
            },
        )

        client.unary(
            serviceFullName = "tolo.operation.v1.OperationControlService",
            methodName = "ListReassignments",
            request = ListReassignmentsRequest {},
            requestMarshaller = ListReassignmentsRequestInternal.MARSHALLER,
            responseMarshaller = ListReassignmentsResponseInternal.MARSHALLER,
        )

        val request = assertNotNull(captured)
        assertEquals(0, providerCalls)
        assertNull(request.headers["DPoP"])
    }

    @Test
    fun `withMetadataProvider keeps the dpop proof provider`() = runTest {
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
        val boundToken = jwt("""{"cnf":{"jkt":"thumbprint-1"}}""")
        val client = ConnectRpcClient(
            gatewayUrl = "https://gateway.example",
            metadataProvider = GrpcMetadataProvider { mapOf("authorization" to "Bearer other") },
            httpClient = httpClient,
            dpopProofProvider = GrpcDpopProofProvider { _, _, _ -> "generated-proof" },
        ).withMetadataProvider(
            GrpcMetadataProvider { mapOf("authorization" to "Bearer $boundToken") },
        )

        client.unary(
            serviceFullName = "tolo.operation.v1.OperationControlService",
            methodName = "ListReassignments",
            request = ListReassignmentsRequest {},
            requestMarshaller = ListReassignmentsRequestInternal.MARSHALLER,
            responseMarshaller = ListReassignmentsResponseInternal.MARSHALLER,
        )

        assertEquals("generated-proof", assertNotNull(captured).headers["DPoP"])
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun jwt(payloadJson: String): String {
        val encoder = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        val header = encoder.encode("""{"alg":"RS256","typ":"JWT"}""".encodeToByteArray())
        val payload = encoder.encode(payloadJson.encodeToByteArray())
        return "$header.$payload.signature"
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

    @Test
    fun `rejects non-proto successful responses before protobuf decoding`() = runTest {
        val httpClient = HttpClient(
            MockEngine {
                respond(
                    content = ByteReadChannel("<!DOCTYPE html><html><body>proxy login page</body></html>"),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "text/html"),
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

        assertEquals("internal", failure.code)
        assertEquals(200, failure.httpStatus)
        assertFalse(failure.message.orEmpty().contains("<html"))
    }

    @Test
    fun `maps http error statuses when the error body is not json`() = runTest {
        val expectedCodes = mapOf(
            401 to "unauthenticated",
            403 to "permission_denied",
            404 to "unimplemented",
            408 to "deadline_exceeded",
            429 to "unavailable",
            502 to "unavailable",
            503 to "unavailable",
            504 to "unavailable",
        )
        expectedCodes.forEach { (status, expectedCode) ->
            val httpClient = HttpClient(
                MockEngine {
                    respond(
                        content = ByteReadChannel("<!DOCTYPE html><html><body>gateway error $status</body></html>"),
                        status = HttpStatusCode.fromValue(status),
                        headers = headersOf(HttpHeaders.ContentType, "text/html"),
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

            assertEquals(expectedCode, failure.code)
            assertEquals(status, failure.httpStatus)
            assertFalse(failure.message.orEmpty().contains("<html"))
            assertFalse(failure.message.orEmpty().contains("gateway error"))
        }
    }

    @Test
    fun `keeps a short plain text error body but maps the status code`() = runTest {
        val httpClient = HttpClient(
            MockEngine {
                respond(
                    content = ByteReadChannel("upstream overloaded"),
                    status = HttpStatusCode.ServiceUnavailable,
                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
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

        assertEquals("unavailable", failure.code)
        assertEquals("upstream overloaded", failure.message)
        assertEquals(503, failure.httpStatus)
    }
}
