package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AppDistributionChannel
import dev.antigravity.shared.model.AppUpdateCheckResult
import dev.antigravity.shared.model.AppUpdateStatus
import dev.antigravity.shared.model.PocketIonAppMetadata
import dev.antigravity.shared.model.SemanticVersionComparator
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.Throws

/**
 * Shared KMP channel-aware version update checker used by both iOS and Android.
 *
 * - iOS App Store builds query iTunes Lookup API first (`bundleId` or `appStoreId`) so
 *   published App Store updates stay 100% compliant with App Store Review Guidelines 2.4.5/2.5.2,
 *   falling back to GitHub Releases only if the app is not yet live in the App Store.
 * - Android Google Play builds compare against GitHub Releases and route updates to Google Play.
 * - Android GitHub sideload APK, iOS TestFlight, and dev builds check GitHub Releases latest
 *   and surface the signed APK asset (Android) or Release page (iOS).
 */
public class AppReleaseUpdateChecker(
    private val httpClientOverride: HttpClient? = null,
    private val nowMs: () -> Long = ::currentTimeMillis,
    private val githubApiBaseUrl: String = "https://api.github.com",
    private val itunesLookupBaseUrl: String = "https://itunes.apple.com",
    private val requestTimeoutMs: Long = 8_000L,
    private val cacheTtlMs: Long = 10 * 60 * 1_000L,
) {
    private data class CacheEntry(
        val result: AppUpdateCheckResult,
        val fetchedAtMs: Long,
    ) {
        fun isFresh(now: Long, ttlMs: Long): Boolean = (now - fetchedAtMs) < ttlMs
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val mutex = Mutex()
    private val cache = mutableMapOf<String, CacheEntry>()
    private val inFlight = mutableMapOf<String, CompletableDeferred<AppUpdateCheckResult>>()

    private val lazyClient: HttpClient by lazy {
        httpClientOverride ?: createPlatformHttpClient(
            endpointHost = "api.github.com",
            config = TlsEngineConfig(
                allowLocalSelfSignedTofu = false,
                bypassProxyForLocalHosts = false,
                requestTimeoutMs = requestTimeoutMs,
                connectTimeoutMs = 5_000L,
            ),
        )
    }

    public fun cachedResult(currentVersion: String, channel: AppDistributionChannel): AppUpdateCheckResult? {
        val key = cacheKey(currentVersion, channel)
        val entry = cache[key] ?: return null
        return if (entry.isFresh(nowMs(), cacheTtlMs)) entry.result else null
    }

    @Throws(Throwable::class)
    public suspend fun checkForUpdate(
        currentVersion: String,
        channel: AppDistributionChannel,
        iosAppStoreId: String = "",
        forceRefresh: Boolean = false,
    ): AppUpdateCheckResult {
        val normalizedCurrent = SemanticVersionComparator.normalize(currentVersion).ifEmpty { currentVersion.trim() }
        val key = cacheKey(normalizedCurrent, channel)
        val now = nowMs()

        var waiter: CompletableDeferred<AppUpdateCheckResult>? = null
        var ownedDeferred: CompletableDeferred<AppUpdateCheckResult>? = null

        mutex.withLock {
            if (!forceRefresh) {
                cache[key]?.let { entry ->
                    if (entry.isFresh(now, cacheTtlMs) && entry.result.status != AppUpdateStatus.FAILED) {
                        return entry.result
                    }
                }
            }
            val existing = inFlight[key]
            if (existing != null) {
                waiter = existing
            } else {
                val created = CompletableDeferred<AppUpdateCheckResult>()
                inFlight[key] = created
                ownedDeferred = created
            }
        }

        if (waiter != null) {
            return waiter!!.await()
        }

        val deferred = ownedDeferred!!
        val result: AppUpdateCheckResult = try {
            performCheck(
                currentVersion = normalizedCurrent,
                channel = channel,
                iosAppStoreId = iosAppStoreId.trim(),
            )
        } catch (c: CancellationException) {
            mutex.withLock { inFlight.remove(key) }
            deferred.cancel(c)
            throw c
        } catch (t: Throwable) {
            AppUpdateCheckResult(
                status = AppUpdateStatus.FAILED,
                currentVersion = normalizedCurrent,
                errorMessage = t.message?.takeIf { it.isNotBlank() } ?: "Network error",
            )
        }

        val completedAt = nowMs()
        mutex.withLock {
            inFlight.remove(key)
            if (result.status != AppUpdateStatus.FAILED) {
                cache[key] = CacheEntry(result = result, fetchedAtMs = completedAt)
            }
        }
        deferred.complete(result)
        return result
    }

    private suspend fun performCheck(
        currentVersion: String,
        channel: AppDistributionChannel,
        iosAppStoreId: String,
    ): AppUpdateCheckResult {
        if (channel == AppDistributionChannel.IOS_APP_STORE) {
            val itunesOutcome = checkItunesLookup(currentVersion = currentVersion, iosAppStoreId = iosAppStoreId)
            if (itunesOutcome != null) {
                return itunesOutcome
            }
        }
        return checkGitHubLatestRelease(
            currentVersion = currentVersion,
            channel = channel,
            iosAppStoreId = iosAppStoreId,
        )
    }

    private suspend fun checkItunesLookup(
        currentVersion: String,
        iosAppStoreId: String,
    ): AppUpdateCheckResult? {
        val cleanedId = iosAppStoreId.removePrefix("id").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
        val base = itunesLookupBaseUrl.trimEnd('/')
        val url = if (cleanedId != null) {
            "$base/lookup?id=$cleanedId"
        } else {
            "$base/lookup?bundleId=${PocketIonAppMetadata.IOS_BUNDLE_ID}"
        }

        val response = withContext(Dispatchers.Default) {
            withTimeoutOrNull(requestTimeoutMs) {
                lazyClient.get(url) {
                    header("Accept", "application/json")
                    header("User-Agent", "PocketIon-Mobile")
                }
            }
        } ?: return null

        if (response.status.value !in 200..299) {
            return null
        }

        val body = response.bodyAsText()
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        val count = (root["resultCount"] as? JsonPrimitive)?.intOrNull ?: 0
        if (count <= 0) {
            return null
        }
        val first = (root["results"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val latestRaw = (first["version"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (latestRaw.isEmpty()) return null

        val latestVersion = SemanticVersionComparator.normalize(latestRaw).ifEmpty { latestRaw }
        val notes = (first["releaseNotes"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val releaseDate = (first["currentVersionReleaseDate"] as? JsonPrimitive)?.contentOrNull?.take(10)
        val trackViewUrl = (first["trackViewUrl"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?: PocketIonAppMetadata.appStoreProductUrl(iosAppStoreId)
            ?: PocketIonAppMetadata.GITHUB_RELEASES_URL
        val isNewer = SemanticVersionComparator.isNewer(latestVersion, currentVersion)

        return AppUpdateCheckResult(
            status = if (isNewer) AppUpdateStatus.UPDATE_AVAILABLE else AppUpdateStatus.UP_TO_DATE,
            currentVersion = currentVersion,
            latestVersion = latestVersion,
            releaseName = "PocketIon $latestVersion",
            releaseDate = releaseDate,
            releaseNotes = notes,
            releaseHighlights = extractReleaseHighlights(notes),
            releasePageUrl = trackViewUrl,
            downloadUrl = trackViewUrl,
            sourceLabel = "App Store",
        )
    }

    private suspend fun checkGitHubLatestRelease(
        currentVersion: String,
        channel: AppDistributionChannel,
        iosAppStoreId: String,
    ): AppUpdateCheckResult {
        val base = githubApiBaseUrl.trimEnd('/')
        val url = "$base/repos/${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}/releases/latest"

        val response = withContext(Dispatchers.Default) {
            withTimeoutOrNull(requestTimeoutMs) {
                lazyClient.get(url) {
                    header("Accept", "application/vnd.github+json")
                    header("User-Agent", "PocketIon-Mobile")
                }
            }
        } ?: return AppUpdateCheckResult(
            status = AppUpdateStatus.FAILED,
            currentVersion = currentVersion,
            sourceLabel = "GitHub Releases",
            errorMessage = "Request timed out",
        )

        val statusCode = response.status.value
        if (statusCode == 404) {
            // Repository has not published a GitHub Release yet; treat current build as up to date.
            return AppUpdateCheckResult(
                status = AppUpdateStatus.UP_TO_DATE,
                currentVersion = currentVersion,
                latestVersion = currentVersion,
                releasePageUrl = PocketIonAppMetadata.GITHUB_RELEASES_URL,
                sourceLabel = "GitHub Releases",
            )
        }
        if (statusCode == 403 || statusCode == 429) {
            return AppUpdateCheckResult(
                status = AppUpdateStatus.FAILED,
                currentVersion = currentVersion,
                sourceLabel = "GitHub Releases",
                errorMessage = "GitHub API rate limit exceeded ($statusCode)",
            )
        }
        if (statusCode !in 200..299) {
            return AppUpdateCheckResult(
                status = AppUpdateStatus.FAILED,
                currentVersion = currentVersion,
                sourceLabel = "GitHub Releases",
                errorMessage = "HTTP $statusCode",
            )
        }

        val body = response.bodyAsText()
        val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return AppUpdateCheckResult(
                status = AppUpdateStatus.FAILED,
                currentVersion = currentVersion,
                sourceLabel = "GitHub Releases",
                errorMessage = "Invalid release response",
            )

        val isDraft = (obj["draft"] as? JsonPrimitive)?.booleanOrNull == true
        if (isDraft) {
            return AppUpdateCheckResult(
                status = AppUpdateStatus.UP_TO_DATE,
                currentVersion = currentVersion,
                latestVersion = currentVersion,
                releasePageUrl = PocketIonAppMetadata.GITHUB_RELEASES_URL,
                sourceLabel = "GitHub Releases",
            )
        }

        val tagName = (obj["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val latestVersion = SemanticVersionComparator.normalize(tagName).ifEmpty { tagName }
        if (latestVersion.isEmpty()) {
            return AppUpdateCheckResult(
                status = AppUpdateStatus.FAILED,
                currentVersion = currentVersion,
                sourceLabel = "GitHub Releases",
                errorMessage = "Missing release version tag",
            )
        }

        val releaseName = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotBlank() } ?: "PocketIon v$latestVersion"
        val releaseDate = (obj["published_at"] as? JsonPrimitive)?.contentOrNull?.take(10)
        val notes = (obj["body"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val htmlUrl = (obj["html_url"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotBlank() } ?: PocketIonAppMetadata.GITHUB_RELEASES_URL
        val apkDownloadUrl = extractAndroidApkUrl(obj["assets"] as? JsonArray)

        val resolvedDownloadUrl = when (channel) {
            AppDistributionChannel.ANDROID_GOOGLE_PLAY -> PocketIonAppMetadata.GOOGLE_PLAY_STORE_URL
            AppDistributionChannel.ANDROID_GITHUB_APK -> apkDownloadUrl ?: htmlUrl
            AppDistributionChannel.IOS_APP_STORE ->
                PocketIonAppMetadata.appStoreProductUrl(iosAppStoreId) ?: htmlUrl
            AppDistributionChannel.IOS_TESTFLIGHT,
            AppDistributionChannel.IOS_DEV_OR_SIDELOAD -> htmlUrl
        }
        val sourceLabel = when (channel) {
            AppDistributionChannel.ANDROID_GOOGLE_PLAY -> "Google Play"
            else -> "GitHub Releases"
        }
        val isNewer = SemanticVersionComparator.isNewer(latestVersion, currentVersion)

        return AppUpdateCheckResult(
            status = if (isNewer) AppUpdateStatus.UPDATE_AVAILABLE else AppUpdateStatus.UP_TO_DATE,
            currentVersion = currentVersion,
            latestVersion = latestVersion,
            releaseName = releaseName,
            releaseDate = releaseDate,
            releaseNotes = notes,
            releaseHighlights = extractReleaseHighlights(notes),
            releasePageUrl = htmlUrl,
            downloadUrl = resolvedDownloadUrl,
            sourceLabel = sourceLabel,
        )
    }

    private fun extractAndroidApkUrl(assets: JsonArray?): String? {
        if (assets == null) return null
        val candidates = assets.mapNotNull { element ->
            val asset = element as? JsonObject ?: return@mapNotNull null
            val name = (asset["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val url = (asset["browser_download_url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                name to url
            } else {
                null
            }
        }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { (name, _) -> name.contains("signed", ignoreCase = true) }?.second
            ?: candidates.first().second
    }

    private fun cacheKey(currentVersion: String, channel: AppDistributionChannel): String =
        "${channel.rawValue}:${currentVersion.lowercase()}"

    public companion object {
        public fun extractReleaseHighlights(releaseNotes: String, maxItems: Int = 5): List<String> {
            if (releaseNotes.isBlank()) return emptyList()
            val items = mutableListOf<String>()
            for (rawLine in releaseNotes.lineSequence()) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty()) continue
                if (trimmed.startsWith("<!--") || trimmed.startsWith("<table") || trimmed.startsWith("|")) continue
                val cleaned = when {
                    trimmed.startsWith("- ") -> trimmed.removePrefix("- ").trim()
                    trimmed.startsWith("* ") -> trimmed.removePrefix("* ").trim()
                    trimmed.startsWith("• ") -> trimmed.removePrefix("• ").trim()
                    else -> continue
                }
                val readable = cleaned
                    .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
                    .replace("`", "")
                    .replace("**", "")
                    .trim()
                if (readable.isNotBlank()) {
                    items.add(readable)
                    if (items.size >= maxItems) break
                }
            }
            if (items.isNotEmpty()) return items
            val firstParagraph = releaseNotes.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("<") }
            return if (firstParagraph != null) listOf(firstParagraph.take(180)) else emptyList()
        }
    }
}
