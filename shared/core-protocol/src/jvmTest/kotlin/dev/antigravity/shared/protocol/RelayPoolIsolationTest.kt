package dev.antigravity.shared.protocol

import com.sun.net.httpserver.HttpServer
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentLinkedQueue
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

class RelayPoolIsolationTest {
    @Test
    fun nativeErrorsUseOnlyAllowlistedLabels() {
        assertEquals("dns", relayTransportFailure(IllegalStateException(UnknownHostException("private"))))
        assertEquals("tls", relayTransportFailure(SSLHandshakeException("private")))
        assertEquals("socket-timeout", relayTransportFailure(SocketTimeoutException("private")))
        assertEquals("transport", relayTransportFailure(Exception("private")))
    }

    @Test
    fun comparisonUsesAnotherSocketAndLeavesTheOldOneOpen() = runBlocking {
        val ports = ConcurrentLinkedQueue<Int>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { request ->
            ports.add(request.remoteAddress.port)
            request.sendResponseHeaders(200, 2)
            request.responseBody.use { it.write("ok".toByteArray()) }
        }
        server.start()
        val url = "http://127.0.0.1:${server.address.port}/"
        val main = createManagedPlatformHttpClient("127.0.0.1", TlsEngineConfig())
        val watch = RelayStopwatch()
        val independent = createManagedPlatformHttpClient("127.0.0.1", TlsEngineConfig(), watch)
        try {
            assertEquals("ok", main.client.get(url).bodyAsText())
            assertEquals("ok", independent.client.get(url).bodyAsText())
            independent.client.close()
            independent.evictIdleConnections()
            assertEquals("ok", main.client.get(url).bodyAsText())
            val seen = ports.toList()
            assertEquals(3, seen.size)
            assertNotEquals(seen[0], seen[1])
            assertEquals(seen[0], seen[2])
            assertNotNull(watch.connection?.connectMs)
            assertEquals(false, watch.connection?.reused)
        } finally {
            independent.client.close()
            main.client.close()
            main.evictIdleConnections()
            server.stop(0)
        }
    }
}
