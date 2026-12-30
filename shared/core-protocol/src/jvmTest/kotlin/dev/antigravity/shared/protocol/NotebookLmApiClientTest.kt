package dev.antigravity.shared.protocol

import com.sun.net.httpserver.HttpServer
import dev.antigravity.shared.model.NotebookLmError
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class NotebookLmApiClientTest {
    private lateinit var server: HttpServer
    private lateinit var client: NotebookLmApiClient
    private lateinit var http: HttpClient
    private val pollCounter = AtomicInteger(0)

    @BeforeTest
    fun setUp() {
        pollCounter.set(0)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val query = exchange.requestURI.rawQuery.orEmpty()
            val method = exchange.requestMethod
            val auth = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            val bodyBytes = exchange.requestBody.readBytes()
            val body = bodyBytes.decodeToString()

            fun respond(code: Int, json: String) {
                val out = json.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(code, out.size.toLong())
                exchange.responseBody.use { it.write(out) }
            }

            when {
                auth.contains("expired") -> respond(401, """{"error":{"code":401,"message":"Invalid Credentials"}}""")
                auth.contains("workspace") -> respond(403, """{"error":{"code":403,"message":"WORKSPACE_ACCOUNT_NOT_SUPPORTED"}}""")
                auth.contains("uninit") -> respond(404, """{"error":{"code":404,"message":"Account not found for user."}}""")
                auth.contains("busy") -> respond(
                    429,
                    """{"error":{"code":429,"message":"Rate limited","details":[{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"12s"}]}}""",
                )
                method == "GET" && path == "/v1/notebooks" -> respond(
                    200,
                    """{"notebooks":[{"name":"notebooks/nb-1","displayName":"AI Systems Study","createTime":"2026-12-03T10:00:00Z"}]}""",
                )
                method == "POST" && path == "/v1/notebooks" -> respond(
                    200,
                    """{"name":"notebooks/nb-new","displayName":"KV cache","createTime":"2026-12-30T10:00:00Z"}""",
                )
                method == "POST" && path == "/v1/notebooks/nb-1/sources" -> {
                    val isWeb = body.contains("web_content")
                    val id = if (isWeb) "notebooks/nb-1/sources/src-web" else "notebooks/nb-1/sources/src-md"
                    respond(200, """{"name":"$id","displayName":"Note","mimeType":"text/markdown","state":"PROCESSING"}""")
                }
                method == "POST" && path == "/upload/v1/notebooks/nb-1/sources:upload" && query.contains("uploadType=multipart") -> {
                    assertTrue(body.contains("displayName"))
                    respond(200, """{"source":{"name":"notebooks/nb-1/sources/src-pdf","displayName":"latency.pdf","mimeType":"application/pdf","state":"PROCESSING"}}""")
                }
                method == "GET" && path == "/v1/notebooks/nb-1/sources" -> {
                    val step = pollCounter.incrementAndGet()
                    val st = if (step >= 2) "ACTIVE" else "PROCESSING"
                    respond(
                        200,
                        """{"sources":[{"name":"notebooks/nb-1/sources/src-md","displayName":"Note","mimeType":"text/markdown","state":"$st"},{"name":"notebooks/nb-1/sources/src-pdf","displayName":"latency.pdf","mimeType":"application/pdf","state":"$st"}]}""",
                    )
                }
                else -> respond(404, """{"error":{"code":404,"message":"Not found: $method $path"}}""")
            }
        }
        server.start()
        http = HttpClient(OkHttp)
        val base = "http://127.0.0.1:${server.address.port}"
        client = NotebookLmApiClient(
            apiBaseUrl = base,
            tokenEndpoint = "$base/token",
            userInfoEndpoint = "$base/userinfo",
            httpClientOverride = http,
        )
    }

    @AfterTest
    fun tearDown() {
        http.close()
        server.stop(0)
    }

    @Test
    fun endToEndListCreateUploadAndPollToActive() = runTest {
        val list = client.listNotebooks("valid-token")
        assertEquals(1, list.size)
        assertEquals("AI Systems Study", list.single().displayName)

        val created = client.createNotebook("valid-token", "KV cache")
        assertEquals("notebooks/nb-new", created.name)

        val mdSource = client.createTextSource("valid-token", "notebooks/nb-1", "Study notes", "## Abstract\nKV cache.")
        assertEquals("PROCESSING", mdSource.state)

        val pdfSource = client.uploadFileSource(
            accessToken = "valid-token",
            notebookName = "notebooks/nb-1",
            displayName = "latency.pdf",
            mimeType = "application/pdf",
            bytes = "%PDF-1.4\n".encodeToByteArray(),
        )
        assertEquals("notebooks/nb-1/sources/src-pdf", pdfSource.name)

        val settled = client.pollSourcesUntilSettled(
            accessToken = "valid-token",
            notebookName = "notebooks/nb-1",
            targetSourceNames = setOf(mdSource.name, pdfSource.name),
            initialDelayMs = 10L,
        )
        assertEquals("ACTIVE", settled[mdSource.name]?.state)
        assertEquals("ACTIVE", settled[pdfSource.name]?.state)
    }

    @Test
    fun mapsAllOfficialErrorCodesAccurately() = runTest {
        val e401 = assertFailsWith<NotebookLmApiException> { client.listNotebooks("expired-token") }
        assertEquals(NotebookLmError.SignedOut, e401.apiError)

        val e403 = assertFailsWith<NotebookLmApiException> { client.listNotebooks("workspace-token", accountEmail = "alex@school.example") }
        assertEquals(NotebookLmError.WorkspaceAccountNotSupported("alex@school.example"), e403.apiError)

        val e404 = assertFailsWith<NotebookLmApiException> { client.listNotebooks("uninit-token") }
        assertEquals(NotebookLmError.AccountNotInitialized, e404.apiError)

        val e429Busy = assertFailsWith<NotebookLmApiException> { client.createTextSource("busy-token", "notebooks/nb-1", "T", "Body", knownSourceCount = 14) }
        assertEquals(NotebookLmError.RateLimited(12), e429Busy.apiError)

        val e429Full = assertFailsWith<NotebookLmApiException> { client.createTextSource("busy-token", "notebooks/nb-1", "T", "Body", knownSourceCount = 50) }
        assertEquals(NotebookLmError.NotebookFull, e429Full.apiError)
    }
}
