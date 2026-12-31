package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.NotebookLmError
import dev.antigravity.shared.model.NotebookLmNotebook
import dev.antigravity.shared.model.NotebookLmOAuthProtocol
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.contentType
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Exception carrying a structured [NotebookLmError] from Google's Gemini Notebook API. */
public class NotebookLmApiException(
    public val apiError: NotebookLmError,
    override val message: String = apiError.toString(),
) : Exception(message)

/** Parsed remote source state from `GET /v1/{parent}/sources` or `GET /v1/{name}`. */
public data class NotebookLmRemoteSource(
    public val name: String,
    public val displayName: String,
    public val mimeType: String,
    public val state: String, // PROCESSING | ACTIVE | FAILED | DELETING
    public val errorCode: Int? = null,
    public val errorMessage: String? = null,
)

/** OAuth token bundle returned by `https://oauth2.googleapis.com/token`. */
public data class NotebookLmOAuthTokens(
    public val accessToken: String,
    public val refreshToken: String? = null,
    public val expiresInSeconds: Int = 3600,
)

/**
 * Shared KMP REST client for Google's official Gemini Notebook API (`https://notebook.googleapis.com/v1`)
 * and OAuth 2.0 PKCE token endpoints (`https://oauth2.googleapis.com/token`).
 *
 * Verified against `developers.google.com/notebook/docs` (Dec 2026):
 * - `GET /v1/notebooks`
 * - `POST /v1/notebooks`
 * - `GET /v1/{parent=notebooks/{id}}/sources` (counts sources in 1 call per notebook)
 * - `POST /v1/{parent=notebooks/{id}}/sources` (`text_content` / `web_content`)
 * - `POST /upload/v1/{parent=notebooks/{id}}/sources:upload?uploadType=multipart` (`multipart/related`)
 * - `GET /v1/{name=notebooks/{id}/sources/{sourceId}}` (poll until `ACTIVE` or `FAILED`)
 */
public class NotebookLmApiClient(
    private val apiBaseUrl: String = NotebookLmOAuthProtocol.API_BASE_URL,
    private val tokenEndpoint: String = NotebookLmOAuthProtocol.TOKEN_ENDPOINT,
    private val userInfoEndpoint: String = NotebookLmOAuthProtocol.USERINFO_ENDPOINT,
    private val httpClientOverride: HttpClient? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun client(): HttpClient = httpClientOverride ?: createPlatformHttpClient(
        endpointHost = "notebook.googleapis.com",
        config = TlsEngineConfig(
            allowLocalSelfSignedTofu = false,
            bypassProxyForLocalHosts = false,
            requestTimeoutMs = 45_000L,
            connectTimeoutMs = 12_000L,
        ),
    )

    public suspend fun exchangeAuthorizationCode(
        clientId: String,
        code: String,
        codeVerifier: String,
        redirectUri: String,
    ): NotebookLmOAuthTokens {
        val form = buildForm(
            "client_id" to clientId,
            "code" to code,
            "code_verifier" to codeVerifier,
            "redirect_uri" to redirectUri,
            "grant_type" to "authorization_code",
        )
        return postTokenRequest(form)
    }

    public suspend fun refreshAccessToken(
        clientId: String,
        refreshToken: String,
    ): NotebookLmOAuthTokens {
        val form = buildForm(
            "client_id" to clientId,
            "refresh_token" to refreshToken,
            "grant_type" to "refresh_token",
        )
        return postTokenRequest(form)
    }

    private suspend fun postTokenRequest(formBody: String): NotebookLmOAuthTokens {
        val http = client()
        val response = try {
            http.post(tokenEndpoint) {
                contentType(ContentType.Application.FormUrlEncoded)
                setBody(formBody)
            }
        } catch (t: Throwable) {
            throw NotebookLmApiException(NotebookLmError.NothingSynced(t.message.orEmpty()))
        } finally {
            if (httpClientOverride == null) http.close()
        }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            val errCode = runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            if (response.status.value == 400 && errCode == "invalid_grant") {
                throw NotebookLmApiException(NotebookLmError.SignedOut, "OAuth invalid_grant")
            }
            if (response.status.value == 401 || response.status.value == 403) {
                throw NotebookLmApiException(NotebookLmError.SignedOut, "HTTP ${response.status.value}")
            }
            throw NotebookLmApiException(NotebookLmError.NothingSynced("HTTP ${response.status.value}"))
        }
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw NotebookLmApiException(NotebookLmError.NothingSynced("Malformed token JSON"))
        val access = obj["access_token"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (access.isEmpty()) {
            throw NotebookLmApiException(NotebookLmError.SignedOut, "Missing access_token")
        }
        val refresh = obj["refresh_token"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val expiresIn = obj["expires_in"]?.jsonPrimitive?.intOrNull ?: 3600
        return NotebookLmOAuthTokens(accessToken = access, refreshToken = refresh, expiresInSeconds = expiresIn)
    }

    public suspend fun fetchUserEmail(accessToken: String): String? {
        val http = client()
        return try {
            val response = http.get(userInfoEndpoint) {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
            if (response.status.value !in 200..299) return null
            val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
            obj["email"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        } finally {
            if (httpClientOverride == null) http.close()
        }
    }

    public suspend fun listNotebooks(
        accessToken: String,
        accountEmail: String? = null,
        pageSize: Int = 50,
    ): List<NotebookLmNotebook> {
        val http = client()
        val response = try {
            http.get("${apiBaseUrl.trimEnd('/')}/v1/notebooks") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                parameter("pageSize", pageSize)
                parameter("filter", "notebook.is_owner = true")
            }
        } catch (t: Throwable) {
            throw NotebookLmApiException(NotebookLmError.NothingSynced(t.message.orEmpty()))
        } finally {
            if (httpClientOverride == null) http.close()
        }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw mapHttpError(response.status.value, text, accountEmail, sourceCountAtLimit = false)
        }
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val arr = root["notebooks"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            val displayName = obj["displayName"]?.jsonPrimitive?.contentOrNull?.trim()
                ?: obj["display_name"]?.jsonPrimitive?.contentOrNull?.trim()
                ?: "Untitled"
            val createTime = obj["createTime"]?.jsonPrimitive?.contentOrNull?.trim()
                ?: obj["create_time"]?.jsonPrimitive?.contentOrNull?.trim()
                ?: ""
            NotebookLmNotebook(name = name, displayName = displayName, createTimeIso = createTime)
        }
    }

    public suspend fun createNotebook(
        accessToken: String,
        displayName: String,
        accountEmail: String? = null,
    ): NotebookLmNotebook {
        val http = client()
        val payload = buildJsonObject {
            put("display_name", displayName.trim().take(500))
        }.toString()
        val response = try {
            http.post("${apiBaseUrl.trimEnd('/')}/v1/notebooks") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
        } catch (t: Throwable) {
            throw NotebookLmApiException(NotebookLmError.NothingSynced(t.message.orEmpty()))
        } finally {
            if (httpClientOverride == null) http.close()
        }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw mapHttpError(response.status.value, text, accountEmail, sourceCountAtLimit = false)
        }
        val obj = json.parseToJsonElement(text).jsonObject
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val title = obj["displayName"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: obj["display_name"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: displayName.trim()
        val createTime = obj["createTime"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: obj["create_time"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: ""
        if (name.isEmpty()) {
            throw NotebookLmApiException(NotebookLmError.NothingSynced("Missing notebook name"))
        }
        return NotebookLmNotebook(name = name, displayName = title, createTimeIso = createTime, sourceCount = 0)
    }

    /** Lists all sources of a notebook in one paginated query (`v2-ds-notebooklm`: one question for all sources). */
    public suspend fun listSources(
        accessToken: String,
        notebookName: String,
        accountEmail: String? = null,
    ): List<NotebookLmRemoteSource> {
        val all = mutableListOf<NotebookLmRemoteSource>()
        var pageToken: String? = null
        var pages = 0
        do {
            val http = client()
            val response = try {
                http.get("${apiBaseUrl.trimEnd('/')}/v1/${notebookName.trimStart('/')}/sources") {
                    header(HttpHeaders.Authorization, "Bearer $accessToken")
                    parameter("pageSize", 100)
                    if (!pageToken.isNullOrBlank()) parameter("pageToken", pageToken)
                }
            } catch (t: Throwable) {
                throw NotebookLmApiException(NotebookLmError.NothingSynced(t.message.orEmpty()))
            } finally {
                if (httpClientOverride == null) http.close()
            }
            val text = response.bodyAsText()
            if (response.status.value !in 200..299) {
                throw mapHttpError(response.status.value, text, accountEmail, sourceCountAtLimit = false)
            }
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: break
            val arr = root["sources"] as? JsonArray
            arr?.forEach { el ->
                (el as? JsonObject)?.let { parseRemoteSource(it) }?.let { all += it }
            }
            pageToken = root["nextPageToken"]?.jsonPrimitive?.contentOrNull
                ?: root["next_page_token"]?.jsonPrimitive?.contentOrNull
            pages++
        } while (!pageToken.isNullOrBlank() && pages < 8)
        return all
    }

    public suspend fun createTextSource(
        accessToken: String,
        notebookName: String,
        displayName: String,
        markdownContent: String,
        accountEmail: String? = null,
        knownSourceCount: Int? = null,
    ): NotebookLmRemoteSource {
        val payload = buildJsonObject {
            put("display_name", displayName.trim().take(500))
            put("mime_type", "text/markdown")
            putJsonObject("text_content") {
                put("content", markdownContent)
            }
        }.toString()
        val http = client()
        val response = try {
            http.post("${apiBaseUrl.trimEnd('/')}/v1/${notebookName.trimStart('/')}/sources") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
        } catch (t: Throwable) {
            throw NotebookLmApiException(NotebookLmError.NothingSynced(t.message.orEmpty()))
        } finally {
            if (httpClientOverride == null) http.close()
        }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw mapHttpError(response.status.value, text, accountEmail, isSourceCountAtCap(knownSourceCount))
        }
        return parseRemoteSource(json.parseToJsonElement(text).jsonObject)
            ?: throw NotebookLmApiException(NotebookLmError.NothingSynced("Malformed source response"))
    }

    public suspend fun createWebSource(
        accessToken: String,
        notebookName: String,
        displayName: String?,
        url: String,
        accountEmail: String? = null,
        knownSourceCount: Int? = null,
    ): NotebookLmRemoteSource {
        val payload = buildJsonObject {
            if (!displayName.isNullOrBlank()) put("display_name", displayName.trim().take(500))
            putJsonObject("web_content") {
                put("url", url.trim())
            }
        }.toString()
        val http = client()
        val response = try {
            http.post("${apiBaseUrl.trimEnd('/')}/v1/${notebookName.trimStart('/')}/sources") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
        } catch (t: Throwable) {
            throw NotebookLmApiException(NotebookLmError.NothingSynced(t.message.orEmpty()))
        } finally {
            if (httpClientOverride == null) http.close()
        }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw mapHttpError(response.status.value, text, accountEmail, isSourceCountAtCap(knownSourceCount))
        }
        return parseRemoteSource(json.parseToJsonElement(text).jsonObject)
            ?: throw NotebookLmApiException(NotebookLmError.NothingSynced("Malformed source response"))
    }

    public suspend fun uploadFileSource(
        accessToken: String,
        notebookName: String,
        displayName: String,
        mimeType: String,
        bytes: ByteArray,
        accountEmail: String? = null,
        knownSourceCount: Int? = null,
    ): NotebookLmRemoteSource {
        val boundary = "pocketion_notebook_upload_boundary_7f3a"
        val metadataJson = buildJsonObject {
            putJsonObject("source") {
                put("displayName", displayName.trim().take(500))
            }
        }.toString()
        val prefix = buildString {
            append("--").append(boundary).append("\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadataJson).append("\r\n")
            append("--").append(boundary).append("\r\n")
            append("Content-Type: ").append(mimeType).append("\r\n\r\n")
        }.encodeToByteArray()
        val suffix = "\r\n--$boundary--\r\n".encodeToByteArray()
        val multipartBody = ByteArray(prefix.size + bytes.size + suffix.size)
        prefix.copyInto(multipartBody, 0)
        bytes.copyInto(multipartBody, prefix.size)
        suffix.copyInto(multipartBody, prefix.size + bytes.size)

        val http = client()
        val response = try {
            http.post("${apiBaseUrl.trimEnd('/')}/upload/v1/${notebookName.trimStart('/')}/sources:upload") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
                parameter("uploadType", "multipart")
                setBody(
                    ByteArrayContent(
                        bytes = multipartBody,
                        contentType = ContentType("multipart", "related").withParameter("boundary", boundary),
                    ),
                )
            }
        } catch (t: Throwable) {
            throw NotebookLmApiException(NotebookLmError.NothingSynced(t.message.orEmpty()))
        } finally {
            if (httpClientOverride == null) http.close()
        }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw mapHttpError(response.status.value, text, accountEmail, isSourceCountAtCap(knownSourceCount))
        }
        val root = json.parseToJsonElement(text).jsonObject
        val inner = root["source"]?.jsonObject ?: root
        return parseRemoteSource(inner)
            ?: throw NotebookLmApiException(NotebookLmError.NothingSynced("Malformed upload response"))
    }

    public suspend fun getSource(
        accessToken: String,
        sourceName: String,
        accountEmail: String? = null,
    ): NotebookLmRemoteSource {
        val http = client()
        val response = try {
            http.get("${apiBaseUrl.trimEnd('/')}/v1/${sourceName.trimStart('/')}") {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
        } catch (t: Throwable) {
            throw NotebookLmApiException(NotebookLmError.NothingSynced(t.message.orEmpty()))
        } finally {
            if (httpClientOverride == null) http.close()
        }
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw mapHttpError(response.status.value, text, accountEmail, sourceCountAtLimit = false)
        }
        return parseRemoteSource(json.parseToJsonElement(text).jsonObject)
            ?: throw NotebookLmApiException(NotebookLmError.NothingSynced("Malformed source payload"))
    }

    /** Polls a notebook's sources in batches (`listSources`) until all [targetSourceNames] reach `ACTIVE` or `FAILED`. */
    public suspend fun pollSourcesUntilSettled(
        accessToken: String,
        notebookName: String,
        targetSourceNames: Set<String>,
        accountEmail: String? = null,
        maxWaitMs: Long = 120_000L,
        initialDelayMs: Long = 1_500L,
        onUpdate: suspend (Map<String, NotebookLmRemoteSource>) -> Unit = {},
    ): Map<String, NotebookLmRemoteSource> {
        if (targetSourceNames.isEmpty()) return emptyMap()
        val deadline = currentTimeMillis() + maxWaitMs
        var delayMs = initialDelayMs
        var latest = emptyMap<String, NotebookLmRemoteSource>()
        while (currentTimeMillis() < deadline) {
            val all = listSources(accessToken, notebookName, accountEmail)
            latest = all.filter { it.name in targetSourceNames }.associateBy { it.name }
            onUpdate(latest)
            val allSettled = targetSourceNames.all { name ->
                val st = latest[name]?.state
                st == "ACTIVE" || st == "FAILED"
            }
            if (allSettled) return latest
            delay(delayMs)
            delayMs = ((delayMs * 3) / 2).coerceAtMost(8_000L)
        }
        return latest
    }

    internal fun mapHttpError(
        statusCode: Int,
        rawBody: String,
        accountEmail: String?,
        sourceCountAtLimit: Boolean,
    ): NotebookLmApiException {
        val lower = rawBody.lowercase()
        val errorObj = runCatching { json.parseToJsonElement(rawBody).jsonObject["error"]?.jsonObject }.getOrNull()
        val message = errorObj?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
        val err = when {
            statusCode == 401 -> NotebookLmError.SignedOut
            statusCode == 403 && lower.contains("workspace_account_not_supported") ->
                NotebookLmError.WorkspaceAccountNotSupported(accountEmail)
            statusCode == 403 -> NotebookLmError.SignedOut
            statusCode == 404 && (lower.contains("account not found") || lower.contains("never signed in")) ->
                NotebookLmError.AccountNotInitialized
            statusCode == 429 -> {
                if (sourceCountAtLimit || lower.contains("source limit")) {
                    NotebookLmError.NotebookFull
                } else {
                    val retrySec = parseRetryDelaySeconds(errorObj) ?: 15
                    NotebookLmError.RateLimited(retryAfterSeconds = retrySec)
                }
            }
            else -> NotebookLmError.NothingSynced(message.ifBlank { "HTTP $statusCode" })
        }
        return NotebookLmApiException(err, message.ifBlank { "HTTP $statusCode" })
    }

    private fun isSourceCountAtCap(knownSourceCount: Int?): Boolean {
        if (knownSourceCount == null) return false
        return knownSourceCount == 50 || knownSourceCount == 100 || knownSourceCount == 300 || knownSourceCount >= 600
    }

    private fun parseRetryDelaySeconds(errorObj: JsonObject?): Int? {
        val details = errorObj?.get("details") as? JsonArray ?: return null
        for (el in details) {
            val obj = el as? JsonObject ?: continue
            val rawDelay = obj["retryDelay"]?.jsonPrimitive?.contentOrNull ?: continue
            val secs = rawDelay.trim().removeSuffix("s").toDoubleOrNull()?.toInt()
            if (secs != null && secs > 0) return secs
        }
        return null
    }

    private fun parseRemoteSource(obj: JsonObject): NotebookLmRemoteSource? {
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (name.isEmpty()) return null
        val displayName = obj["displayName"]?.jsonPrimitive?.contentOrNull
            ?: obj["display_name"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val mimeType = obj["mimeType"]?.jsonPrimitive?.contentOrNull
            ?: obj["mime_type"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val state = obj["state"]?.jsonPrimitive?.contentOrNull ?: "PROCESSING"
        val errObj = obj["error"] as? JsonObject
        return NotebookLmRemoteSource(
            name = name,
            displayName = displayName,
            mimeType = mimeType,
            state = state,
            errorCode = errObj?.get("code")?.jsonPrimitive?.intOrNull,
            errorMessage = errObj?.get("message")?.jsonPrimitive?.contentOrNull,
        )
    }

    private fun buildForm(vararg pairs: Pair<String, String>): String =
        pairs.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }

    private fun urlEncode(value: String): String {
        val bytes = value.encodeToByteArray()
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val ok = (c in 'A'.code..'Z'.code) ||
                (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            if (ok) {
                sb.append(c.toChar())
            } else {
                sb.append('%')
                sb.append("0123456789ABCDEF"[c ushr 4])
                sb.append("0123456789ABCDEF"[c and 0x0F])
            }
        }
        return sb.toString()
    }
}
