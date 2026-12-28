package dev.antigravity.shared.protocol

import kotlin.concurrent.Volatile

/** No request, response, exception text, address or credential is retained. Times are in milliseconds. */
public data class RelayExchange(
    val elapsedMs: Long,
    val status: Int?,
    val headersAtMs: Long?,
    val firstBodyAtMs: Long?,
    val bytes: Long,
    val failure: String?,
    val connection: RelayConnectionTiming? = null,
    val lastBodyAtMs: Long? = null,
) {
    internal val ok: Boolean get() = failure == null && status != null && status in 200..299
    internal val authRejected: Boolean get() = status == 401 || status == 403
    internal val phase: String get() = when {
        failure == null || failure == "http" -> "done"
        failure == "setup" -> "setup"
        failure == "invalid-response" -> "decode"
        headersAtMs != null -> "body"
        failure == "dns" || failure == "tls" || failure == "connect" -> failure
        else -> "before-headers"
    }

    internal fun line(): String = buildString {
        append("http=${status ?: "-"} phase=$phase result=${failure ?: "ok"} total=${elapsedMs}ms")
        append(" headersAt=${headersAtMs ?: "-"} firstBodyAt=${firstBodyAtMs ?: "-"}")
        append(" lastBodyAt=${lastBodyAtMs ?: "-"}")
        append(" bodyMs=${headersAtMs?.let { (elapsedMs - it).coerceAtLeast(0) } ?: "-"} bytes=$bytes")
        connection?.let {
            append(" dnsMs=${it.dnsMs ?: "-"} connectMs=${it.connectMs ?: "-"} tlsMs=${it.tlsMs ?: "-"}")
            append(" reused=${it.reused ?: "-"}")
        }
    }
}

/** The connect interval includes TLS when negotiated. A missing metric is never a zero-duration sample. */
public data class RelayConnectionTiming(
    val dnsMs: Long? = null,
    val connectMs: Long? = null,
    val tlsMs: Long? = null,
    val reused: Boolean? = null,
)

/** One recorder per exchange. Native callbacks on the single-use comparison client never compete for a tag. */
internal class RelayStopwatch(private val now: () -> Long = OperationDeadlineBudget::defaultMonotonicClockMs) {
    private val start = now()
    fun elapsed(): Long = (now() - start).coerceAtLeast(0L)
    @Volatile var connection: RelayConnectionTiming? = null
    @Volatile private var headers: Long? = null
    @Volatile private var status: Int? = null
    @Volatile private var first: Long? = null
    @Volatile private var last: Long? = null
    @Volatile private var bytes = 0L
    @Volatile var failure: String? = null

    fun headers(code: Int) {
        status = code
        if (headers == null) headers = elapsed()
    }

    fun progress(total: Long) {
        if (total <= 0) return
        val at = elapsed()
        if (first == null) first = at
        last = at
        bytes = total
    }

    fun snapshot(reason: String? = failure): RelayExchange =
        RelayExchange(elapsed(), status, headers, first, bytes, reason, connection, last)
}

internal expect fun relayTransportFailure(error: Throwable): String
