package dev.antigravity.shared.protocol

/**
 * Typed protocol & transport error hierarchy shared across Direct LAN and Google Cloud Relay channels.
 */
public sealed class AntigravityRpcError(message: String) : Exception(message) {
    public data class Unauthorized(public val detail: String = "Unauthorized (401/403)") :
        AntigravityRpcError(detail)
    public data class InvalidEndpoint(public val rawEndpoint: String) :
        AntigravityRpcError("Invalid endpoint: $rawEndpoint")
    public data class HttpError(public val statusCode: Int, public val body: String) :
        AntigravityRpcError("HTTP $statusCode: $body") {
        /** List lookup failed before Desktop was contacted. Preserve the marker across the Swift bridge. */
        public val isDiscoveryFailure: Boolean
            get() = (statusCode == -1 || statusCode == 408 || statusCode in 500..599) &&
                body.startsWith("ListInstances ")
    }
    public data class DecodingError(public val detail: String) :
        AntigravityRpcError("Decoding error: $detail")
    public data class InteractionRejected(public val detail: String) :
        AntigravityRpcError("Interaction rejected: $detail")
}
