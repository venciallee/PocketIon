package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppAboutModelsTest {
    @Test
    fun semanticVersionNormalizationAndComparison() {
        assertEquals("0.1.0", SemanticVersionComparator.normalize("v0.1.0"))
        assertEquals("1.2.3", SemanticVersionComparator.normalize("release-ios-v1.2.3"))
        assertEquals("1.2.3", SemanticVersionComparator.normalize("release-android-v1.2.3+45"))

        assertTrue(SemanticVersionComparator.isNewer("0.0.2", "0.0.1"))
        assertTrue(SemanticVersionComparator.isNewer("v0.1.0", "0.0.9"))
        assertTrue(SemanticVersionComparator.isNewer("1.0.0", "1.0.0-beta.2"))
        assertTrue(SemanticVersionComparator.isNewer("1.0.0-beta.10", "1.0.0-beta.2"))
        assertFalse(SemanticVersionComparator.isNewer("0.0.1", "0.0.1"))
        assertFalse(SemanticVersionComparator.isNewer("0.0.1", "0.0.2"))
        assertFalse(SemanticVersionComparator.isNewer("1.0.0-beta.1", "1.0.0"))
    }

    @Test
    fun appStoreUrlsValidateNumericId() {
        assertNull(PocketIonAppMetadata.appStoreReviewUrl(""))
        assertNull(PocketIonAppMetadata.appStoreReviewUrl("not-an-id"))
        assertEquals(
            "https://apps.apple.com/app/id6740000001?action=write-review",
            PocketIonAppMetadata.appStoreReviewUrl("6740000001"),
        )
        assertEquals(
            "https://apps.apple.com/app/id6740000001",
            PocketIonAppMetadata.appStoreProductUrl("id6740000001"),
        )
    }

    @Test
    fun helpAndComplianceUrlsMatchOfficialEndpoints() {
        assertEquals("https://pocketion.com/privacy", PocketIonAppMetadata.PRIVACY_POLICY_URL)
        assertEquals("https://pocketion.com/support", PocketIonAppMetadata.SUPPORT_URL)
        assertEquals("https://github.com/venciallee/PocketIon/issues", PocketIonAppMetadata.FEEDBACK_URL)
    }

    @Test
    fun offlineFeatureCatalogHasBilingualContent() {
        assertTrue(PocketIonFeatureCatalog.latestReleases.isNotEmpty())
        assertTrue(PocketIonFeatureCatalog.coreCapabilities.size >= 4)
        for (release in PocketIonFeatureCatalog.latestReleases) {
            assertTrue(release.localizedTitle(AppLanguage.ENGLISH).isNotBlank())
            assertTrue(release.localizedTitle(AppLanguage.ZH_HANS).isNotBlank())
            assertTrue(release.localizedHighlights(AppLanguage.ENGLISH).isNotEmpty())
            assertTrue(release.localizedHighlights(AppLanguage.ZH_HANS).isNotEmpty())
        }
        for (cap in PocketIonFeatureCatalog.coreCapabilities) {
            assertTrue(cap.localizedTitle(AppLanguage.ENGLISH).isNotBlank())
            assertTrue(cap.localizedTitle(AppLanguage.ZH_HANS).isNotBlank())
            assertTrue(cap.localizedDescription(AppLanguage.ENGLISH).isNotBlank())
            assertTrue(cap.localizedDescription(AppLanguage.ZH_HANS).isNotBlank())
        }
    }
}
