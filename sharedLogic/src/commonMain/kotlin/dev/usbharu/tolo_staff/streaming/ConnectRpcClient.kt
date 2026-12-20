package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlinx.io.write
import kotlinx.rpc.grpc.marshaller.GrpcMarshaller
import kotlinx.rpc.internal.utils.ExperimentalRpcApi
import kotlinx.rpc.internal.utils.InternalRpcApi
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * A Connect protocol failure returned by the gateway.
 *
 * [code] uses the Connect error code names (`invalid_argument`,
 * `permission_denied`, `unavailable`, ...), [message] is the server-provided
 * description and [httpStatus] is the HTTP status of the response.
 */
class ConnectRpcException(
    val code: String,
    message: String,
    val httpStatus: Int,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Minimal Connect unary client over Ktor.
 *
 * A unary request is a plain HTTP POST:
 *
 * ```
 * POST {gatewayUrl}/{serviceFullName}/{methodName}
 * Content-Type: application/proto
 * Connect-Protocol-Version: 1
 * ```
 *
 * The request and response bodies are protobuf messages encoded by the
 * marshallers generated for the existing service definitions.
 */
internal class ConnectRpcClient(
    private val gatewayUrlProvider: () -> String,
    private val metadataProvider: GrpcMetadataProvider = NoOpGrpcMetadataProvider,
    private val timeout: Duration = DEFAULT_TIMEOUT,
    private val httpClient: HttpClient = createConnectHttpClient(timeout.inWholeMilliseconds),
    private val dpopProofProvider: GrpcDpopProofProvider? = null,
) {
    constructor(
        gatewayUrl: String,
        metadataProvider: GrpcMetadataProvider = NoOpGrpcMetadataProvider,
        timeout: Duration = DEFAULT_TIMEOUT,
        httpClient: HttpClient = createConnectHttpClient(timeout.inWholeMilliseconds),
        dpopProofProvider: GrpcDpopProofProvider? = null,
    ) : this({ gatewayUrl }, metadataProvider, timeout, httpClient, dpopProofProvider)

    private val logger = AppLogger.withTag("ConnectRpcClient")
    private var lastDpopToken: String? = null
    private var lastDpopBoundJwt: Boolean = false

    internal fun withMetadataProvider(metadataProvider: GrpcMetadataProvider): ConnectRpcClient =
        ConnectRpcClient(gatewayUrlProvider, metadataProvider, timeout, httpClient, dpopProofProvider)

    fun close() {
        httpClient.close()
    }

    @OptIn(InternalRpcApi::class, ExperimentalRpcApi::class)
    suspend fun <Req : Any, Res : Any> unary(
        serviceFullName: String,
        methodName: String,
        request: Req,
        requestMarshaller: GrpcMarshaller<Req>,
        responseMarshaller: GrpcMarshaller<Res>,
    ): Res {
        val baseUrl = gatewayUrlProvider().trimEnd('/')
        require(baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) {
            "gatewayUrl must be an http(s) URL: $baseUrl"
        }
        val url = "$baseUrl/$serviceFullName/$methodName"
        val requestBytes = requestMarshaller.encode(request, null).readByteArray()
        val metadata = metadataProvider.metadata()
        val dpopProof = dpopProofProvider?.let { provider ->
            val accessToken = bearerToken(metadata)
            if (accessToken != null && isDpopBoundJwtCached(accessToken)) {
                provider.proof("POST", url, accessToken)
            } else {
                null
            }
        }

        val response = httpClient.post(url) {
            contentType(PROTO_CONTENT_TYPE)
            header(HttpHeaders.Accept, PROTO_CONTENT_TYPE.toString())
            header(CONNECT_PROTOCOL_VERSION_HEADER, CONNECT_PROTOCOL_VERSION)
            header(CONNECT_TIMEOUT_HEADER, timeout.inWholeMilliseconds.toString())
            metadata.forEach { (name, value) -> header(name, value) }
            dpopProof?.takeIf(String::isNotBlank)?.let { proof -> header(DPOP_HEADER, proof) }
            setBody(requestBytes)
        }

        if (!response.status.isSuccess()) {
            val body = readBodySafely(response)
            val error = parseErrorBody(body)
            val isJsonError = error != null
            val code = error?.code?.takeIf(String::isNotBlank)
                ?: if (isJsonError) UNKNOWN_CODE else codeForHttpStatus(response.status.value) ?: UNKNOWN_CODE
            val rawErrorMessage = error?.message?.takeIf(String::isNotBlank)
            val message = rawErrorMessage
                ?: (if (isJsonError) null else nonJsonErrorMessage(body))
                ?: "Connect RPC failed with HTTP ${response.status.value}"
            val loggedMessage = (rawErrorMessage ?: body)
                .trim()
                .replace(WHITESPACE_REGEX, " ")
                .take(MAX_LOG_MESSAGE_CHARS)
            logger.warn {
                "Connect RPC failed: service=$serviceFullName, method=$methodName, httpStatus=${response.status.value}, code=$code, message=${loggedMessage.ifBlank { "<empty>" }}"
            }
            throw ConnectRpcException(
                code = code,
                message = message,
                httpStatus = response.status.value,
            )
        }

        val contentTypeHeader = response.headers[HttpHeaders.ContentType]
        val responseContentType = contentTypeHeader?.let { value ->
            runCatching { ContentType.parse(value) }.getOrNull()
        }
        if (
            responseContentType == null ||
            !responseContentType.contentType.equals(PROTO_CONTENT_TYPE.contentType, ignoreCase = true) ||
            !responseContentType.contentSubtype.equals(PROTO_CONTENT_TYPE.contentSubtype, ignoreCase = true)
        ) {
            val bodyPreview = readBodySafely(response)
                .trim()
                .replace(WHITESPACE_REGEX, " ")
                .take(MAX_LOG_MESSAGE_CHARS)
            logger.warn {
                "Connect RPC returned unexpected content type: service=$serviceFullName, method=$methodName, httpStatus=${response.status.value}, contentType=${contentTypeHeader?.take(MAX_MESSAGE_CHARS) ?: "<missing>"}, body=${bodyPreview.ifBlank { "<empty>" }}"
            }
            throw ConnectRpcException(
                code = INTERNAL_CODE,
                message = "Unexpected response content type: ${contentTypeHeader?.take(MAX_MESSAGE_CHARS) ?: "<missing>"}",
                httpStatus = response.status.value,
            )
        }

        val responseBytes = response.body<ByteArray>()
        return try {
            responseMarshaller.decode(Buffer().apply { write(responseBytes) }, null)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Throwable) {
            throw ConnectRpcException(
                code = INTERNAL_CODE,
                message = "Failed to decode $serviceFullName.$methodName response: ${failure.message}",
                httpStatus = response.status.value,
                cause = failure,
            )
        }
    }

    private suspend fun readBodySafely(response: HttpResponse): String = try {
        response.bodyAsText()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Throwable) {
        ""
    }

    private fun parseErrorBody(body: String): ConnectErrorBody? =
        runCatching { JSON.decodeFromString<ConnectErrorBody>(body) }.getOrNull()

    private fun codeForHttpStatus(status: Int): String? = when (status) {
        401 -> "unauthenticated"
        403 -> "permission_denied"
        404 -> "unimplemented"
        408 -> "deadline_exceeded"
        429, 502, 503, 504 -> "unavailable"
        else -> null
    }

    private fun nonJsonErrorMessage(body: String): String? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        if (
            lower.startsWith("<") ||
            lower.contains("<html") ||
            lower.contains("<!doctype") ||
            lower.contains("<body")
        ) {
            return null
        }
        return trimmed.replace(WHITESPACE_REGEX, " ").take(MAX_MESSAGE_CHARS)
    }

    @Serializable
    private data class ConnectErrorBody(
        val code: String? = null,
        val message: String? = null,
    )

    private fun bearerToken(metadata: Map<String, String>): String? {
        val authorization = metadata.entries
            .firstOrNull { (name, _) -> name.equals(HttpHeaders.Authorization, ignoreCase = true) }
            ?.value
            ?.trim()
            ?: return null
        if (!authorization.startsWith("Bearer ", ignoreCase = true)) return null
        return authorization.substring("Bearer ".length).trim().takeIf(String::isNotEmpty)
    }

    private fun isDpopBoundJwtCached(token: String): Boolean {
        if (token == lastDpopToken) {
            return lastDpopBoundJwt
        }
        val bound = isDpopBoundJwt(token)
        lastDpopToken = token
        lastDpopBoundJwt = bound
        return bound
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun isDpopBoundJwt(token: String): Boolean {
        val payload = token.split('.').getOrNull(1) ?: return false
        if (payload.isEmpty()) return false
        return runCatching {
            val decoded = Base64.UrlSafe
                .withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
                .decode(payload)
                .decodeToString()
            val claims = Json.parseToJsonElement(decoded).jsonObject
            val cnf = claims["cnf"] as? JsonObject ?: return@runCatching false
            val jkt = cnf["jkt"] as? JsonPrimitive ?: return@runCatching false
            jkt.isString && jkt.content.isNotBlank()
        }.getOrDefault(false)
    }

    private companion object {
        val DEFAULT_TIMEOUT = 30.seconds
        val PROTO_CONTENT_TYPE = ContentType("application", "proto")
        const val CONNECT_PROTOCOL_VERSION_HEADER = "Connect-Protocol-Version"
        const val CONNECT_PROTOCOL_VERSION = "1"
        const val CONNECT_TIMEOUT_HEADER = "Connect-Timeout-Ms"
        const val DPOP_HEADER = "DPoP"
        const val UNKNOWN_CODE = "unknown"
        const val INTERNAL_CODE = "internal"
        const val MAX_MESSAGE_CHARS = 256
        const val MAX_LOG_MESSAGE_CHARS = 512
        val WHITESPACE_REGEX = Regex("\\s+")
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
