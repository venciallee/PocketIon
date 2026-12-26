package dev.antigravity.shared.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.internal.concurrent.TaskRunner
import okhttp3.internal.http2.ErrorCode
import okhttp3.internal.http2.Header
import okhttp3.internal.http2.Http2Connection
import okhttp3.internal.http2.Http2Stream
import okio.Buffer
import okio.BufferedSink
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import okio.ForwardingSink
import okio.ForwardingSource
import okio.Sink
import okio.Source
import okio.buffer
import okio.sink
import okio.source
import kotlin.concurrent.thread
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * Loopback TLS + HTTP/2 relay that can turn live connections into silent black holes.
 *
 * A black-holed connection stays ESTABLISHED: no FIN, no RST, no PONG, no response. That is what a
 * phone sees after a CG-NAT mapping expires or a VPN/cell handoff drops the old route, and it is the
 * one failure a `MockEngine` cannot reproduce because the bug lives in connection reuse.
 */
internal class BlackholeRelayServer(
    port: Int = 0,
    /** Simulates a slow link; 0 means unlimited. */
    private val bytesPerSecond: Long = 0L,
    private val openStream: (RpcCall, StreamWriter) -> Unit = { _, _ -> },
    private val respond: (RpcCall) -> Reply,
) : Closeable {
    /** One proxied Desktop call. [body] is its JSON request, or null when it was not JSON. */
    data class RpcCall(val rpcMethod: String, val body: JsonObject?)

    /** Pushes frames into a long-lived `StreamProxyCommand` response, which stays open. */
    class StreamWriter(private val sink: BufferedSink) {
        private var isFirst = true

        @Synchronized
        fun send(json: String) {
            val chunk = ConnectEnvelope.encode(json.encodeToByteArray()).toByteString().base64()
            sink.writeUtf8(if (isFirst) "[" else ",").writeUtf8("""["$chunk"]""").flush()
            isFirst = false
        }
    }

    data class Reply(val status: Int = 200, val body: String, val delayMs: Long = 0L)

    data class ServedRequest(val connectionId: Int, val rpcMethod: String)

    private class Gate {
        @Volatile
        var frozen: Boolean = false
        val closed: CountDownLatch = CountDownLatch(1)

        fun awaitIfFrozen() {
            if (!frozen) return
            closed.await()
            throw IOException("black-holed connection closed")
        }
    }

    private val serverSocket: SSLServerSocket =
        (sslContext.serverSocketFactory.createServerSocket(port, 50, java.net.InetAddress.getByName("127.0.0.1")) as SSLServerSocket)
    private val nextConnectionId = AtomicInteger(0)
    private val gates = ConcurrentHashMap<Int, Gate>()
    private val sockets = ConcurrentHashMap<Int, SSLSocket>()
    private val received = CopyOnWriteArrayList<ServedRequest>()
    private val pings = AtomicInteger(0)
    private val bytesSent = AtomicLong(0L)

    val port: Int get() = serverSocket.localPort
    val connectionCount: Int get() = nextConnectionId.get()
    val requests: List<ServedRequest> get() = received.toList()
    val pingCount: Int get() = pings.get()
    val sentBytes: Long get() = bytesSent.get()

    init {
        thread(isDaemon = true, name = "blackhole-relay-accept") {
            while (!serverSocket.isClosed) {
                val socket = try {
                    serverSocket.accept() as SSLSocket
                } catch (_: IOException) {
                    break
                }
                thread(isDaemon = true, name = "blackhole-relay-conn") { serve(socket) }
            }
        }
    }

    /** Every connection open right now goes silent. Connections opened later are unaffected. */
    fun blackholeOpenConnections(exceptConnectionId: Int? = null) {
        gates.forEach { (id, gate) -> if (id != exceptConnectionId) gate.frozen = true }
    }

    fun requestCount(rpcMethod: String): Int = received.count { it.rpcMethod == rpcMethod }

    private fun serve(socket: SSLSocket) {
        val id = nextConnectionId.incrementAndGet()
        val gate = Gate()
        try {
            socket.sslParameters = socket.sslParameters.apply { applicationProtocols = arrayOf("h2") }
            socket.startHandshake()
            gates[id] = gate
            sockets[id] = socket
            Http2Connection.Builder(false, TaskRunner.INSTANCE)
                .socket(
                    socket,
                    "blackhole-relay-$id",
                    gatedSource(socket.source(), gate).buffer(),
                    gatedSink(socket.sink(), gate).buffer(),
                )
                .listener(object : Http2Connection.Listener() {
                    override fun onStream(stream: Http2Stream) = handle(id, stream)
                })
                .build()
                .start()
        } catch (_: IOException) {
            runCatching { socket.close() }
        }
    }

    private fun handle(connectionId: Int, stream: Http2Stream) {
        val requestHeaders = stream.takeHeaders()
        val path = requestHeaders[":path"].orEmpty()
        if (path == BLACKHOLE_PATH) blackholeOpenConnections(exceptConnectionId = connectionId)
        if (requestHeaders[":method"] == "HEAD") {
            pings.incrementAndGet()
            runCatching {
                stream.writeHeaders(listOf(Header(":status".encodeUtf8(), "204".encodeUtf8())), outFinished = true, flushHeaders = true)
            }
            return
        }
        val requestBody = Buffer().apply { writeAll(stream.getSource()) }.readUtf8()
        val call = parseCall(path, requestBody)
        received += ServedRequest(connectionId, call.rpcMethod)
        if (path.contains("/StreamProxyCommand")) {
            serveStream(stream, call)
            return
        }
        val reply = respond(call)
        if (reply.delayMs > 0L) Thread.sleep(reply.delayMs)
        if (!stream.isOpen) return
        val headers = listOf(
            Header(":status".encodeUtf8(), reply.status.toString().encodeUtf8()),
            Header("content-type".encodeUtf8(), "application/json+protobuf".encodeUtf8()),
        )
        try {
            stream.writeHeaders(headers, outFinished = false, flushHeaders = false)
            stream.getSink().buffer().use { it.writeUtf8(reply.body) }
        } catch (_: IOException) {
            stream.closeLater(ErrorCode.CANCEL)
        }
    }

    private fun serveStream(stream: Http2Stream, call: RpcCall) {
        try {
            stream.writeHeaders(
                listOf(
                    Header(":status".encodeUtf8(), "200".encodeUtf8()),
                    Header("content-type".encodeUtf8(), "application/json+protobuf".encodeUtf8()),
                ),
                outFinished = false,
                flushHeaders = true,
            )
            openStream(call, StreamWriter(stream.getSink().buffer()))
        } catch (_: IOException) {
            stream.closeLater(ErrorCode.CANCEL)
        }
    }

    private fun parseCall(path: String, requestBody: String): RpcCall {
        val outer = runCatching { Json.parseToJsonElement(requestBody) as JsonArray }.getOrNull()
        val method = (outer?.getOrNull(1) as? JsonPrimitive)?.content?.substringAfterLast('/')
            ?: return RpcCall(path.substringBefore('?').substringAfterLast('/'), body = null)
        val payload = CloudRelayJspbCodec.decodeBase64Flexible((outer[2] as JsonPrimitive).content) ?: ByteArray(0)
        val inner = if (path.contains("/StreamProxyCommand")) payload.drop(CONNECT_HEADER_BYTES).toByteArray() else payload
        return RpcCall(method, runCatching { Json.parseToJsonElement(inner.decodeToString()) as JsonObject }.getOrNull())
    }

    private fun gatedSource(delegate: Source, gate: Gate): Source = object : ForwardingSource(delegate) {
        override fun read(sink: Buffer, byteCount: Long): Long {
            gate.awaitIfFrozen()
            val staging = Buffer()
            val read = super.read(staging, byteCount)
            gate.awaitIfFrozen()
            if (read > 0L) sink.writeAll(staging)
            return read
        }

        override fun close() {
            gate.closed.countDown()
            super.close()
        }
    }

    private fun gatedSink(delegate: Sink, gate: Gate): Sink = object : ForwardingSink(delegate) {
        override fun write(source: Buffer, byteCount: Long) {
            if (gate.frozen) {
                source.skip(byteCount)
                return
            }
            if (bytesPerSecond > 0L) Thread.sleep(byteCount * 1_000L / bytesPerSecond)
            super.write(source, byteCount)
            bytesSent.addAndGet(byteCount)
        }
    }

    override fun close() {
        runCatching { serverSocket.close() }
        gates.values.forEach { it.closed.countDown() }
        sockets.values.forEach { runCatching { it.close() } }
    }

    companion object {
        /** Lets a client in another process, such as an iOS Simulator test, trigger the failure. */
        const val BLACKHOLE_PATH = "/__blackhole"
        private const val CONNECT_HEADER_BYTES = 5
        private const val STORE_PASSWORD = "loopback-test-only"

        /** Self-signed loopback identity generated per test JVM, so no key material is committed. */
        private val sslContext: SSLContext by lazy {
            val dir = Files.createTempDirectory("blackhole-relay").toFile().apply { deleteOnExit() }
            val store = File(dir, "loopback.p12").apply { deleteOnExit() }
            val process = ProcessBuilder(
                File(System.getProperty("java.home"), "bin/keytool").path,
                "-genkeypair", "-alias", "loopback", "-keyalg", "RSA", "-keysize", "2048",
                "-validity", "2", "-dname", "CN=localhost", "-ext", "san=ip:127.0.0.1,dns:localhost",
                "-storetype", "PKCS12", "-keystore", store.path,
                "-storepass", STORE_PASSWORD, "-keypass", STORE_PASSWORD,
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0) { "keytool failed: $output" }
            val keyStore = KeyStore.getInstance("PKCS12").apply {
                store.inputStream().use { load(it, STORE_PASSWORD.toCharArray()) }
            }
            val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keyStore, STORE_PASSWORD.toCharArray())
            }.keyManagers
            SSLContext.getInstance("TLS").apply { init(keyManagers, null, null) }
        }
    }
}
