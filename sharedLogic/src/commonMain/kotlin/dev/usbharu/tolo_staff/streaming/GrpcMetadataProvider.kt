package dev.usbharu.tolo_staff.streaming

/**
 * Supplies gRPC metadata such as the `authorization` header.
 *
 * Authentication is implemented outside of the networking layer so that the client can be
 * constructed before an OIDC session is restored.
 */
fun interface GrpcMetadataProvider {
    suspend fun metadata(): Map<String, String>
}

object NoOpGrpcMetadataProvider : GrpcMetadataProvider {
    override suspend fun metadata(): Map<String, String> = emptyMap()
}

/**
 * Supplies a DPoP proof for requests that carry a DPoP-bound access token.
 * Returning null leaves the request untouched.
 */
fun interface GrpcDpopProofProvider {
    suspend fun proof(method: String, url: String, accessToken: String): String?
}

object NoOpGrpcDpopProofProvider : GrpcDpopProofProvider {
    override suspend fun proof(method: String, url: String, accessToken: String): String? = null
}
