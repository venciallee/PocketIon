package dev.antigravity.android.ui.feedback

import android.content.Context
import android.content.SharedPreferences
import dev.antigravity.shared.model.FeedbackDeviceFlowCode
import dev.antigravity.shared.model.FeedbackDraft
import dev.antigravity.shared.model.FeedbackEnvironmentSnapshot
import dev.antigravity.shared.model.FeedbackGitHubError
import dev.antigravity.shared.model.FeedbackMarkdownBuilder
import dev.antigravity.shared.model.FeedbackPostedIssue
import dev.antigravity.shared.model.PocketIonAppMetadata
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * GitHub Device Flow & Issue creation client for Android `/feedback` (`v2-ds-feedback`).
 *
 * Security & privacy invariants:
 * - Ships zero client secret (Device Flow uses `client_id` only, optionally configured via manifest meta-data).
 * - Disconnect immediately clears the stored token and cached `@handle`.
 */
object GitHubFeedbackClient {
    private const val PREFS_NAME = "pocketion_github_feedback_v1"
    private const val KEY_TOKEN = "oauth_access_token"
    private const val KEY_HANDLE = "github_handle"
    private const val METADATA_CLIENT_ID = "POCKETION_GITHUB_FEEDBACK_CLIENT_ID"

    private val json = Json { ignoreUnknownKeys = true }

    private val _connectedHandle = MutableStateFlow<String?>(null)
    val connectedHandle: StateFlow<String?> = _connectedHandle.asStateFlow()

    fun refreshConnectionState(context: Context) {
        val prefs = prefs(context)
        val token = prefs.getString(KEY_TOKEN, null)?.trim()
        val handle = prefs.getString(KEY_HANDLE, null)?.trim()
        _connectedHandle.value = if (!token.isNullOrEmpty() && !handle.isNullOrEmpty()) handle else null
    }

    fun isConnected(context: Context): Boolean {
        val prefs = prefs(context)
        val token = prefs.getString(KEY_TOKEN, null)?.trim()
        val handle = prefs.getString(KEY_HANDLE, null)?.trim()
        val connected = !token.isNullOrEmpty() && !handle.isNullOrEmpty()
        _connectedHandle.value = if (connected) handle else null
        return connected
    }

    fun disconnect(context: Context) {
        prefs(context).edit()
            .remove(KEY_TOKEN)
            .remove(KEY_HANDLE)
            .apply()
        _connectedHandle.value = null
    }

    fun configuredClientId(context: Context): String {
        val raw = runCatching {
            val appInfo = context.packageManager.getApplicationInfo(
                context.packageName,
                android.content.pm.PackageManager.GET_META_DATA,
            )
            appInfo.metaData?.getString(METADATA_CLIENT_ID)?.trim().orEmpty()
        }.getOrDefault("")
        if (raw.isEmpty() || raw.startsWith("\${")) return ""
        return raw
    }

    fun isDeviceFlowConfigured(context: Context): Boolean = configuredClientId(context).isNotEmpty()

    suspend fun startDeviceFlow(context: Context): Result<FeedbackDeviceFlowCode> {
        val clientId = configuredClientId(context)
        if (clientId.isEmpty()) {
            return Result.failure(FeedbackErrorException(FeedbackGitHubError.ClientNotConfigured))
        }
        return withContext(Dispatchers.IO) {
            try {
                val formBody = "client_id=${URLEncoder.encode(clientId, "UTF-8")}"
                val (status, body, _) = executeHttp(
                    urlString = "https://github.com/login/device/code",
                    method = "POST",
                    headers = mapOf(
                        "Accept" to "application/json",
                        "Content-Type" to "application/x-www-form-urlencoded",
                        "User-Agent" to "PocketIon-Android",
                    ),
                    body = formBody,
                    timeoutMs = 20_000,
                )
                if (status !in 200..299) {
                    return@withContext Result.failure(FeedbackErrorException(FeedbackGitHubError.OfflineOrServer(status)))
                }
                val obj = json.parseToJsonElement(body).jsonObject
                val deviceCode = obj["device_code"]?.jsonPrimitive?.contentOrNull
                val userCode = obj["user_code"]?.jsonPrimitive?.contentOrNull
                val verificationUri = obj["verification_uri"]?.jsonPrimitive?.contentOrNull
                if (deviceCode.isNullOrBlank() || userCode.isNullOrBlank() || verificationUri.isNullOrBlank()) {
                    return@withContext Result.failure(
                        FeedbackErrorException(FeedbackGitHubError.Unknown("Unexpected response from GitHub device login.")),
                    )
                }
                val expiresIn = obj["expires_in"]?.jsonPrimitive?.intOrNull ?: 900
                val interval = (obj["interval"]?.jsonPrimitive?.intOrNull ?: 5).coerceAtLeast(5)
                Result.success(
                    FeedbackDeviceFlowCode(
                        deviceCode = deviceCode,
                        userCode = userCode,
                        verificationUri = verificationUri,
                        expiresInSeconds = expiresIn,
                        intervalSeconds = interval,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: FeedbackErrorException) {
                Result.failure(e)
            } catch (e: Throwable) {
                Result.failure(FeedbackErrorException(mapThrowable(e)))
            }
        }
    }

    suspend fun pollForAuthorization(
        context: Context,
        deviceFlow: FeedbackDeviceFlowCode,
    ): Result<String> {
        val clientId = configuredClientId(context)
        if (clientId.isEmpty()) {
            return Result.failure(FeedbackErrorException(FeedbackGitHubError.ClientNotConfigured))
        }
        var intervalSec = deviceFlow.intervalSeconds.coerceAtLeast(5)
        val deadlineMs = System.currentTimeMillis() + (deviceFlow.expiresInSeconds.coerceAtLeast(30) * 1000L)

        while (System.currentTimeMillis() < deadlineMs) {
            delay(intervalSec * 1000L)
            val stepResult = withContext(Dispatchers.IO) {
                try {
                    val formBody = buildString {
                        append("client_id=").append(URLEncoder.encode(clientId, "UTF-8"))
                        append("&device_code=").append(URLEncoder.encode(deviceFlow.deviceCode, "UTF-8"))
                        append("&grant_type=urn:ietf:params:oauth:grant-type:device_code")
                    }
                    val (status, body, _) = executeHttp(
                        urlString = "https://github.com/login/oauth/access_token",
                        method = "POST",
                        headers = mapOf(
                            "Accept" to "application/json",
                            "Content-Type" to "application/x-www-form-urlencoded",
                            "User-Agent" to "PocketIon-Android",
                        ),
                        body = formBody,
                        timeoutMs = 20_000,
                    )
                    if (status !in 200..299) {
                        return@withContext PollOutcome.Fail(FeedbackGitHubError.OfflineOrServer(status))
                    }
                    val obj = json.parseToJsonElement(body).jsonObject
                    val token = obj["access_token"]?.jsonPrimitive?.contentOrNull?.trim()
                    if (!token.isNullOrEmpty()) {
                        val handle = fetchAuthenticatedHandle(token) ?: "github-user"
                        prefs(context).edit()
                            .putString(KEY_TOKEN, token)
                            .putString(KEY_HANDLE, handle)
                            .apply()
                        _connectedHandle.value = handle
                        return@withContext PollOutcome.Approved(handle)
                    }
                    when (val err = obj["error"]?.jsonPrimitive?.contentOrNull) {
                        "authorization_pending" -> PollOutcome.Pending
                        "slow_down" -> PollOutcome.SlowDown
                        "expired_token" -> PollOutcome.Fail(FeedbackGitHubError.DeviceCodeExpired)
                        "access_denied" -> PollOutcome.Fail(FeedbackGitHubError.AccessDenied)
                        else -> PollOutcome.Fail(FeedbackGitHubError.Unknown(err ?: "Authorization failed"))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    PollOutcome.Fail(mapThrowable(e))
                }
            }
            when (stepResult) {
                is PollOutcome.Approved -> return Result.success(stepResult.handle)
                PollOutcome.Pending -> continue
                PollOutcome.SlowDown -> intervalSec += 5
                is PollOutcome.Fail -> return Result.failure(FeedbackErrorException(stepResult.error))
            }
        }
        return Result.failure(FeedbackErrorException(FeedbackGitHubError.DeviceCodeExpired))
    }

    suspend fun postIssue(
        context: Context,
        draft: FeedbackDraft,
        environment: FeedbackEnvironmentSnapshot,
    ): Result<FeedbackPostedIssue> {
        val token = prefs(context).getString(KEY_TOKEN, null)?.trim()
        if (token.isNullOrEmpty()) {
            return Result.failure(FeedbackErrorException(FeedbackGitHubError.Unauthorized))
        }
        return withContext(Dispatchers.IO) {
            try {
                val title = FeedbackMarkdownBuilder.issueTitle(draft)
                val body = FeedbackMarkdownBuilder.issueBody(draft, environment)
                val payload = buildJsonObject {
                    put("title", title)
                    put("body", body)
                }.toString()

                val endpoint = "https://api.github.com/repos/${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}/issues"
                val (status, respBody, retryAfter) = executeHttp(
                    urlString = endpoint,
                    method = "POST",
                    headers = mapOf(
                        "Accept" to "application/vnd.github+json",
                        "X-GitHub-Api-Version" to "2022-11-28",
                        "Authorization" to "Bearer $token",
                        "Content-Type" to "application/json",
                        "User-Agent" to "PocketIon-Android",
                    ),
                    body = payload,
                    timeoutMs = 25_000,
                )
                if (status == 401) {
                    disconnect(context)
                    return@withContext Result.failure(FeedbackErrorException(FeedbackGitHubError.Unauthorized))
                }
                if (status !in 200..299) {
                    return@withContext Result.failure(
                        FeedbackErrorException(FeedbackMarkdownBuilder.mapHttpStatus(status, retryAfter)),
                    )
                }
                val obj: JsonObject = json.parseToJsonElement(respBody).jsonObject
                val number = obj["number"]?.jsonPrimitive?.intOrNull
                val htmlUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull
                if (number == null || htmlUrl.isNullOrBlank()) {
                    return@withContext Result.failure(
                        FeedbackErrorException(FeedbackGitHubError.Unknown("Issue created, but response could not be read.")),
                    )
                }
                val postedTitle = obj["title"]?.jsonPrimitive?.contentOrNull ?: title
                Result.success(FeedbackPostedIssue(number = number, htmlUrl = htmlUrl, title = postedTitle))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(FeedbackErrorException(mapThrowable(e)))
            }
        }
    }

    private fun fetchAuthenticatedHandle(token: String): String? {
        return runCatching {
            val (status, body, _) = executeHttp(
                urlString = "https://api.github.com/user",
                method = "GET",
                headers = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "Authorization" to "Bearer $token",
                    "User-Agent" to "PocketIon-Android",
                ),
                body = null,
                timeoutMs = 15_000,
            )
            if (status !in 200..299) return@runCatching null
            json.parseToJsonElement(body).jsonObject["login"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun executeHttp(
        urlString: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int,
    ): Triple<Int, String, Int?> {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            doInput = true
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { os ->
                    os.write(body.toByteArray(Charsets.UTF_8))
                }
            }
            val status = conn.responseCode
            val retryAfter = conn.getHeaderField("Retry-After")?.trim()?.toIntOrNull()
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val responseText = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            return Triple(status, responseText, retryAfter)
        } finally {
            conn.disconnect()
        }
    }

    private fun mapThrowable(e: Throwable): FeedbackGitHubError = when (e) {
        is FeedbackErrorException -> e.error
        is SocketTimeoutException -> FeedbackGitHubError.TimedOut
        else -> FeedbackGitHubError.OfflineOrServer(null)
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private sealed interface PollOutcome {
        data class Approved(val handle: String) : PollOutcome
        data object Pending : PollOutcome
        data object SlowDown : PollOutcome
        data class Fail(val error: FeedbackGitHubError) : PollOutcome
    }
}

class FeedbackErrorException(val error: FeedbackGitHubError) : Exception()
