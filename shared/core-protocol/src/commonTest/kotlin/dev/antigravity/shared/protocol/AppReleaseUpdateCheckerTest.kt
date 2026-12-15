package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AppDistributionChannel
import dev.antigravity.shared.model.AppUpdateStatus
import dev.antigravity.shared.model.PocketIonAppMetadata
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AppReleaseUpdateCheckerTest {
    @Test
    fun androidSideloadFindsSignedApkUpdateAndCachesResult() = runTest {
        var calls = 0
        val engine = MockEngine { request ->
            calls += 1
            assertTrue(request.url.toString().endsWith("/repos/venciallee/PocketIon/releases/latest"))
            respond(
                content = """
                    {
                      "tag_name": "v0.1.0",
                      "name": "PocketIon 0.1.0",
                      "draft": false,
                      "published_at": "2026-12-15T06:00:00Z",
                      "html_url": "https://github.com/venciallee/PocketIon/releases/tag/v0.1.0",
                      "body": "### What's New\n- Added About PocketIon screen\n- Faster streaming reconnect\n",
                      "assets": [
                        {
                          "name": "pocketion-android-v0.1.0-vc2-signed.apk",
                          "browser_download_url": "https://github.com/venciallee/PocketIon/releases/download/v0.1.0/pocketion-android-v0.1.0-vc2-signed.apk"
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        var now = 1_000L
        val checker = AppReleaseUpdateChecker(
            httpClientOverride = HttpClient(engine),
            nowMs = { now },
        )

        val first = checker.checkForUpdate(
            currentVersion = "0.0.1",
            channel = AppDistributionChannel.ANDROID_GITHUB_APK,
        )
        assertEquals(AppUpdateStatus.UPDATE_AVAILABLE, first.status)
        assertEquals("0.1.0", first.latestVersion)
        assertEquals("2026-12-15", first.releaseDate)
        assertEquals(
            "https://github.com/venciallee/PocketIon/releases/download/v0.1.0/pocketion-android-v0.1.0-vc2-signed.apk",
            first.downloadUrl,
        )
        assertEquals(listOf("Added About PocketIon screen", "Faster streaming reconnect"), first.releaseHighlights)
        assertEquals(1, calls)

        // Cached within TTL
        now += 30_000L
        val second = checker.checkForUpdate(
            currentVersion = "0.0.1",
            channel = AppDistributionChannel.ANDROID_GITHUB_APK,
        )
        assertEquals(first, second)
        assertEquals(1, calls)

        // Force refresh bypasses cache
        val third = checker.checkForUpdate(
            currentVersion = "0.0.1",
            channel = AppDistributionChannel.ANDROID_GITHUB_APK,
            forceRefresh = true,
        )
        assertEquals(AppUpdateStatus.UPDATE_AVAILABLE, third.status)
        assertEquals(2, calls)
    }

    @Test
    fun androidGooglePlayRoutesUpdateToPlayStore() = runTest {
        val engine = MockEngine {
            respond(
                content = """
                    {
                      "tag_name": "v0.2.0",
                      "name": "PocketIon 0.2.0",
                      "html_url": "https://github.com/venciallee/PocketIon/releases/tag/v0.2.0",
                      "assets": [
                        {
                          "name": "pocketion-android-v0.2.0-signed.apk",
                          "browser_download_url": "https://github.com/venciallee/PocketIon/releases/download/v0.2.0/app.apk"
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val checker = AppReleaseUpdateChecker(httpClientOverride = HttpClient(engine))
        val res = checker.checkForUpdate(
            currentVersion = "0.1.0",
            channel = AppDistributionChannel.ANDROID_GOOGLE_PLAY,
        )
        assertEquals(AppUpdateStatus.UPDATE_AVAILABLE, res.status)
        assertEquals(PocketIonAppMetadata.GOOGLE_PLAY_STORE_URL, res.downloadUrl)
        assertEquals("Google Play", res.sourceLabel)
    }

    @Test
    fun iosAppStoreUsesItunesLookupAndFallsBackWhenUnpublished() = runTest {
        val engineLive = MockEngine { request ->
            assertTrue(request.url.toString().contains("itunes.apple.com/lookup"))
            respond(
                content = """
                    {
                      "resultCount": 1,
                      "results": [
                        {
                          "version": "0.1.2",
                          "releaseNotes": "- Liquid Glass polish\n- Bug fixes",
                          "currentVersionReleaseDate": "2026-12-20T10:00:00Z",
                          "trackViewUrl": "https://apps.apple.com/app/id6740000001"
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val liveChecker = AppReleaseUpdateChecker(httpClientOverride = HttpClient(engineLive))
        val liveRes = liveChecker.checkForUpdate(
            currentVersion = "0.0.1",
            channel = AppDistributionChannel.IOS_APP_STORE,
        )
        assertEquals(AppUpdateStatus.UPDATE_AVAILABLE, liveRes.status)
        assertEquals("App Store", liveRes.sourceLabel)
        assertEquals("https://apps.apple.com/app/id6740000001", liveRes.downloadUrl)

        val engineFallback = MockEngine { request ->
            if (request.url.toString().contains("itunes.apple.com")) {
                respond(
                    content = """{"resultCount":0,"results":[]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                respond(
                    content = """{"tag_name":"v0.0.1","html_url":"https://github.com/venciallee/PocketIon/releases/tag/v0.0.1"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val fallbackChecker = AppReleaseUpdateChecker(httpClientOverride = HttpClient(engineFallback))
        val fallbackRes = fallbackChecker.checkForUpdate(
            currentVersion = "0.0.1",
            channel = AppDistributionChannel.IOS_APP_STORE,
        )
        assertEquals(AppUpdateStatus.UP_TO_DATE, fallbackRes.status)
        assertEquals("GitHub Releases", fallbackRes.sourceLabel)
    }

    @Test
    fun handlesNoPublishedReleases404AndRateLimit403() = runTest {
        val noReleaseEngine = MockEngine {
            respond(content = """{"message":"Not Found"}""", status = HttpStatusCode.NotFound)
        }
        val noReleaseRes = AppReleaseUpdateChecker(httpClientOverride = HttpClient(noReleaseEngine))
            .checkForUpdate(currentVersion = "0.0.1", channel = AppDistributionChannel.IOS_TESTFLIGHT)
        assertEquals(AppUpdateStatus.UP_TO_DATE, noReleaseRes.status)

        val rateLimitedEngine = MockEngine {
            respond(content = """{"message":"API rate limit exceeded"}""", status = HttpStatusCode.Forbidden)
        }
        val rateRes = AppReleaseUpdateChecker(httpClientOverride = HttpClient(rateLimitedEngine))
            .checkForUpdate(currentVersion = "0.0.1", channel = AppDistributionChannel.IOS_TESTFLIGHT)
        assertEquals(AppUpdateStatus.FAILED, rateRes.status)
        assertNotNull(rateRes.errorMessage)
    }
}
