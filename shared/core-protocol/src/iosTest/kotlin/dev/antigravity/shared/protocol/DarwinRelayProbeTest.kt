@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.antigravity.shared.protocol

import io.ktor.client.engine.darwin.DarwinHttpRequestException
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSError
import platform.Foundation.NSURLErrorDomain
import platform.posix.getenv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class DarwinRelayProbeTest {
    @Test
    fun darwinErrorsPreserveOnlySafeCodes() {
        fun failure(code: Long) = relayTransportFailure(
            DarwinHttpRequestException(NSError.errorWithDomain(NSURLErrorDomain, code, null)),
        )
        assertEquals("dns", failure(-1003))
        assertEquals("connect", failure(-1004))
        assertEquals("url(-1005)", failure(-1005))
        assertEquals("tls", failure(-1200))
        assertEquals(
            -1004L,
            platformUrlErrorCode(
                DarwinHttpRequestException(NSError.errorWithDomain(NSURLErrorDomain, -1004, null)),
            ),
        )
        assertEquals(null, platformUrlErrorCode(IllegalStateException("plain error")))
    }

    /** Optional loopback fixture: an HTTPS keep-alive server returning the peer port for each GET. */
    @Test
    fun isolatedDarwinSessionReportsMetricsAndPreservesMainSocket() {
        val port = getenv("POCKETION_RELAY_TEST_PORT")?.toKString()?.toIntOrNull() ?: return
        runBlocking(Dispatchers.Default) {
            val url = "https://127.0.0.1:$port/"
            val watch = RelayStopwatch()
            val main = createManagedPlatformHttpClient("127.0.0.1", TlsEngineConfig())
            val separate = createManagedPlatformHttpClient("127.0.0.1", TlsEngineConfig(), watch)
            try {
                val first = main.client.get(url).bodyAsText()
                val other = separate.client.get(url).bodyAsText()
                separate.client.close()
                val last = main.client.get(url).bodyAsText()
                assertEquals(first, last)
                kotlin.test.assertNotEquals(first, other)
                assertNotNull(watch.snapshot().headersAtMs)
                assertNotNull(watch.connection?.connectMs)
                assertNotNull(watch.connection?.tlsMs)
                assertEquals(false, watch.connection?.reused)
                println("Darwin independent connection: ${watch.snapshot().line()}")
            } finally {
                separate.client.close()
                main.client.close()
            }
        }
    }
}
