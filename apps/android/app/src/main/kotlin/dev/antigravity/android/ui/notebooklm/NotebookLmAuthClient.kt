package dev.antigravity.android.ui.notebooklm

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import dev.antigravity.shared.model.NotebookLmError
import dev.antigravity.shared.model.NotebookLmOAuthProtocol
import dev.antigravity.shared.model.NotebookLmPreferences
import dev.antigravity.shared.model.NotebookLmSavedNote
import dev.antigravity.shared.model.NotebookLmUsedNotebookRecord
import dev.antigravity.shared.protocol.NotebookLmApiClient
import dev.antigravity.shared.protocol.NotebookLmApiException
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Device-local Google OAuth 2.0 PKCE & persistence manager for Sync to NotebookLM (`v2-ds-notebooklm`).
 *
 * Security & privacy invariants:
 * - Zero developer servers and zero client secret shipped in the APK (`client_id` + PKCE S256 only).
 * - Tokens stay in app-private storage (`android:allowBackup="false"`).
 * - `disconnect()` immediately wipes stored access/refresh tokens and cached email.
 */
object NotebookLmAuthClient {
    private const val PREFS_NAME = "pocketion_notebooklm_v1"
    private const val KEY_ACCESS_TOKEN = "oauth_access_token"
    private const val KEY_REFRESH_TOKEN = "oauth_refresh_token"
    private const val KEY_EXPIRES_AT_MS = "oauth_expires_at_ms"
    private const val KEY_EMAIL = "google_email"
    private const val KEY_PREFERENCES = "notebooklm_preferences_json"
    private const val KEY_SAVED_NOTE_PREFIX = "saved_note_"
    private const val KEY_PENDING_VERIFIER = "pending_pkce_verifier"
    private const val KEY_PENDING_STATE = "pending_pkce_state"
    private const val KEY_CUSTOM_CLIENT_ID = "custom_oauth_client_id"
    private const val METADATA_CLIENT_ID = "POCKETION_GOOGLE_NOTEBOOKLM_CLIENT_ID"

    const val REDIRECT_URI: String = NotebookLmOAuthProtocol.FALLBACK_REDIRECT_URI

    private val json = Json { ignoreUnknownKeys = true }
    private val refreshMutex = Mutex()
    private val secureRandom = SecureRandom()

    private val _connectedEmail = MutableStateFlow<String?>(null)
    val connectedEmail: StateFlow<String?> = _connectedEmail.asStateFlow()

    private val _preferences = MutableStateFlow(NotebookLmPreferences())
    val preferences: StateFlow<NotebookLmPreferences> = _preferences.asStateFlow()

    private val _authEvent = MutableStateFlow<NotebookLmAuthOutcome?>(null)
    val authEvent: StateFlow<NotebookLmAuthOutcome?> = _authEvent.asStateFlow()

    var apiClient: NotebookLmApiClient = NotebookLmApiClient()

    sealed interface NotebookLmAuthOutcome {
        data class Connected(val email: String?) : NotebookLmAuthOutcome
        data class Failed(val error: NotebookLmError) : NotebookLmAuthOutcome
    }

    fun refreshState(context: Context) {
        val p = prefs(context)
        val access = p.getString(KEY_ACCESS_TOKEN, null)?.trim()
        val refresh = p.getString(KEY_REFRESH_TOKEN, null)?.trim()
        val email = p.getString(KEY_EMAIL, null)?.trim()
        val hasCred = !access.isNullOrEmpty() || !refresh.isNullOrEmpty()
        _connectedEmail.value = if (hasCred) email?.takeIf { it.isNotEmpty() } ?: "Google" else null
        _preferences.value = loadPreferences(context)
    }

    fun isConnected(context: Context): Boolean {
        refreshState(context)
        return _connectedEmail.value != null
    }

    fun buildConfiguredClientId(context: Context): String {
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

    fun customClientId(context: Context): String =
        prefs(context).getString(KEY_CUSTOM_CLIENT_ID, null)?.trim().orEmpty()

    fun setCustomClientId(context: Context, raw: String) {
        val clean = raw.trim()
        prefs(context).edit().apply {
            if (clean.isEmpty()) remove(KEY_CUSTOM_CLIENT_ID) else putString(KEY_CUSTOM_CLIENT_ID, clean)
        }.apply()
    }

    fun configuredClientId(context: Context): String {
        val builtIn = buildConfiguredClientId(context)
        return builtIn.ifEmpty { customClientId(context) }
    }

    fun isOAuthConfigured(context: Context): Boolean = configuredClientId(context).isNotEmpty()

    /** Opens Google's OAuth 2.0 PKCE consent page in the system browser (`auth/notebook`). */
    fun launchGoogleSignIn(context: Context, forceSelectAccount: Boolean = false): Result<Unit> {
        val clientId = configuredClientId(context)
        if (clientId.isEmpty()) {
            return Result.failure(NotebookLmApiException(NotebookLmError.ClientNotConfigured))
        }
        val verifier = randomBase64Url(48)
        val state = randomBase64Url(24)
        val challenge = sha256Base64Url(verifier)
        prefs(context).edit()
            .putString(KEY_PENDING_VERIFIER, verifier)
            .putString(KEY_PENDING_STATE, state)
            .apply()
        val url = NotebookLmOAuthProtocol.buildAuthorizeUrl(
            clientId = clientId,
            redirectUri = NotebookLmOAuthProtocol.redirectUri(clientId),
            codeChallenge = challenge,
            state = state,
            forceSelectAccount = forceSelectAccount,
        )
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun isNotebookLmOAuthCallback(uri: Uri?): Boolean {
        if (uri == null) return false
        val scheme = uri.scheme.orEmpty().lowercase()
        val path = uri.path.orEmpty()
        if (scheme == "pocketion" && uri.host.equals("oauth", ignoreCase = true) && path.startsWith("/notebooklm")) {
            return true
        }
        return scheme.startsWith("com.googleusercontent.apps.") && path.startsWith("/oauth2redirect")
    }

    /** Completes OAuth 2.0 PKCE code exchange when `MainActivity` receives the Google OAuth redirect. */
    suspend fun handleOAuthCallback(context: Context, uri: Uri): NotebookLmAuthOutcome {
        val p = prefs(context)
        val expectedState = p.getString(KEY_PENDING_STATE, null).orEmpty()
        val verifier = p.getString(KEY_PENDING_VERIFIER, null).orEmpty()
        p.edit().remove(KEY_PENDING_STATE).remove(KEY_PENDING_VERIFIER).apply()

        val clientId = configuredClientId(context)
        if (clientId.isEmpty() || expectedState.isEmpty() || verifier.isEmpty()) {
            val out = NotebookLmAuthOutcome.Failed(NotebookLmError.SignedOut)
            _authEvent.value = out
            return out
        }
        val (code, err) = NotebookLmOAuthProtocol.parseRedirectCallback(uri.toString(), expectedState)
        if (err != null || code.isNullOrBlank()) {
            val out = NotebookLmAuthOutcome.Failed(NotebookLmError.SignedOut)
            _authEvent.value = out
            return out
        }
        return try {
            val tokens = apiClient.exchangeAuthorizationCode(
                clientId = clientId,
                code = code,
                codeVerifier = verifier,
                redirectUri = NotebookLmOAuthProtocol.redirectUri(clientId),
            )
            val email = apiClient.fetchUserEmail(tokens.accessToken)
            saveTokens(context, tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds, email)
            val out = NotebookLmAuthOutcome.Connected(email)
            _authEvent.value = out
            out
        } catch (e: NotebookLmApiException) {
            val out = NotebookLmAuthOutcome.Failed(e.apiError)
            _authEvent.value = out
            out
        } catch (t: Throwable) {
            val out = NotebookLmAuthOutcome.Failed(NotebookLmError.NothingSynced(t.message.orEmpty()))
            _authEvent.value = out
            out
        }
    }

    fun consumeAuthEvent() {
        _authEvent.value = null
    }

    /** Returns a valid Bearer token, transparently refreshing if expired. Throws [NotebookLmApiException] on 401/invalid_grant. */
    suspend fun requireValidAccessToken(context: Context, forceRefresh: Boolean = false): String =
        refreshMutex.withLock {
            val p = prefs(context)
            val access = p.getString(KEY_ACCESS_TOKEN, null)?.trim().orEmpty()
            val refresh = p.getString(KEY_REFRESH_TOKEN, null)?.trim().orEmpty()
            val expiresAt = p.getLong(KEY_EXPIRES_AT_MS, 0L)
            val now = System.currentTimeMillis()

            if (!forceRefresh && access.isNotEmpty() && (expiresAt == 0L || now < expiresAt - 60_000L)) {
                return@withLock access
            }
            if (refresh.isEmpty()) {
                if (access.isNotEmpty() && !forceRefresh) return@withLock access
                throw NotebookLmApiException(NotebookLmError.SignedOut, "No refresh token")
            }
            val clientId = configuredClientId(context)
            if (clientId.isEmpty()) {
                throw NotebookLmApiException(NotebookLmError.ClientNotConfigured)
            }
            val renewed = try {
                apiClient.refreshAccessToken(clientId = clientId, refreshToken = refresh)
            } catch (e: NotebookLmApiException) {
                if (e.apiError is NotebookLmError.SignedOut) {
                    clearTokensOnly(context)
                }
                throw e
            }
            saveTokens(
                context = context,
                accessToken = renewed.accessToken,
                refreshToken = renewed.refreshToken ?: refresh,
                expiresInSeconds = renewed.expiresInSeconds,
                email = p.getString(KEY_EMAIL, null),
            )
            renewed.accessToken
        }

    fun saveTokens(
        context: Context,
        accessToken: String,
        refreshToken: String?,
        expiresInSeconds: Int,
        email: String?,
    ) {
        val expiresAt = System.currentTimeMillis() + (expiresInSeconds.coerceAtLeast(60) * 1000L)
        prefs(context).edit().apply {
            putString(KEY_ACCESS_TOKEN, accessToken)
            if (!refreshToken.isNullOrBlank()) putString(KEY_REFRESH_TOKEN, refreshToken)
            putLong(KEY_EXPIRES_AT_MS, expiresAt)
            if (!email.isNullOrBlank()) putString(KEY_EMAIL, email.trim())
        }.apply()
        refreshState(context)
    }

    private fun clearTokensOnly(context: Context) {
        prefs(context).edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT_MS)
            .apply()
        refreshState(context)
    }

    fun disconnect(context: Context) {
        prefs(context).edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT_MS)
            .remove(KEY_EMAIL)
            .remove(KEY_PENDING_STATE)
            .remove(KEY_PENDING_VERIFIER)
            .apply()
        _connectedEmail.value = null
    }

    fun loadPreferences(context: Context): NotebookLmPreferences {
        val raw = prefs(context).getString(KEY_PREFERENCES, null) ?: return NotebookLmPreferences()
        return runCatching { json.decodeFromString<NotebookLmPreferences>(raw) }.getOrDefault(NotebookLmPreferences())
    }

    fun updatePreferences(context: Context, transform: (NotebookLmPreferences) -> NotebookLmPreferences): NotebookLmPreferences {
        val updated = transform(loadPreferences(context))
        prefs(context).edit().putString(KEY_PREFERENCES, json.encodeToString(updated)).apply()
        _preferences.value = updated
        return updated
    }

    fun recordNotebookUsed(context: Context, name: String, displayName: String, sourceCount: Int, syncedAtMs: Long) {
        updatePreferences(context) { current ->
            val filtered = current.usedNotebooks.filterNot { it.name == name }
            val nextRecord = NotebookLmUsedNotebookRecord(
                name = name,
                displayName = displayName,
                sourceCount = sourceCount,
                lastSyncedEpochMs = syncedAtMs,
            )
            current.copy(
                defaultNotebookName = name,
                defaultNotebookTitle = displayName,
                usedNotebooks = (listOf(nextRecord) + filtered).take(12),
            )
        }
    }

    fun loadSavedNote(context: Context, cascadeId: String): NotebookLmSavedNote? {
        if (cascadeId.isBlank()) return null
        val raw = prefs(context).getString("$KEY_SAVED_NOTE_PREFIX$cascadeId", null) ?: return null
        return runCatching { json.decodeFromString<NotebookLmSavedNote>(raw) }.getOrNull()
    }

    fun saveNote(context: Context, saved: NotebookLmSavedNote) {
        if (saved.cascadeId.isBlank()) return
        prefs(context).edit().putString("$KEY_SAVED_NOTE_PREFIX${saved.cascadeId}", json.encodeToString(saved)).apply()
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun randomBase64Url(numBytes: Int): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun sha256Base64Url(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.encodeToByteArray())
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }
}
