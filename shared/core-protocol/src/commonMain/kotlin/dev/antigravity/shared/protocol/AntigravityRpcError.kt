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

        /**
         * Nothing answered on the phone's own network path, not even the relay. This says nothing about the
         * Desktop host, so it must never mark the host offline.
         */
        public val isPhonePathFailure: Boolean
            get() = statusCode == 504 && body.contains(PHONE_PATH_SILENT_MARKER)

        /** The write never left the phone, so sending it again cannot duplicate it. */
        public val isNotSent: Boolean
            get() = isPhonePathFailure && body.startsWith(NOT_SENT_PREFIX)

        /** An action left the phone and its answer never came, so nobody knows yet whether it took effect. */
        public val isUnconfirmedWrite: Boolean
            get() {
                val method = body.substringAfter("ProxyCommand/", missingDelimiterValue = "").substringBefore(' ')
                return isPhonePathFailure && !isNotSent && method.isNotEmpty() &&
                    ReadRequestPolicy.isMutatingWriteMethod(method)
            }

        /** The app refused this request itself, so it is not new evidence about the Desktop host. */
        public val isLocalCircuitOpen: Boolean
            get() = statusCode == 503 && body.startsWith("CIRCUIT_OPEN:")

        /** The request never got far enough to learn anything about the Desktop host. */
        public val saysNothingAboutHost: Boolean
            get() = isDiscoveryFailure || isPhonePathFailure || isLocalCircuitOpen
    }
    public data class DecodingError(public val detail: String) :
        AntigravityRpcError("Decoding error: $detail")
    public data class InteractionRejected(public val detail: String) :
        AntigravityRpcError("Interaction rejected: $detail")

    internal companion object {
        /** Kept in the message so that it survives the Swift bridge. */
        const val PHONE_PATH_SILENT_MARKER: String = "no answer on the phone network path"
        const val NOT_SENT_PREFIX: String = "Not sent: "
    }
}

/** The computer has no project with this name, so nothing was sent to it. */
public class ProjectNotFoundException(public val project: String) :
    IllegalArgumentException("Project \"$project\" was not found on this computer.")
