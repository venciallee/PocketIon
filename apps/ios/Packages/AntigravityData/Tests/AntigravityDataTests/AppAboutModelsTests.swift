import XCTest
@testable import AntigravityData

final class AppAboutModelsTests: XCTestCase {
    func testSemanticVersionComparison() {
        XCTAssertEqual(SemanticVersionComparator.normalize("v0.1.0"), "0.1.0")
        XCTAssertEqual(SemanticVersionComparator.normalize("release-ios-v1.2.3"), "1.2.3")
        XCTAssertTrue(SemanticVersionComparator.isNewer(candidate: "0.0.2", current: "0.0.1"))
        XCTAssertTrue(SemanticVersionComparator.isNewer(candidate: "v0.1.0", current: "0.0.9"))
        XCTAssertTrue(SemanticVersionComparator.isNewer(candidate: "1.0.0", current: "1.0.0-beta.2"))
        XCTAssertFalse(SemanticVersionComparator.isNewer(candidate: "0.0.1", current: "0.0.1"))
        XCTAssertFalse(SemanticVersionComparator.isNewer(candidate: "1.0.0-beta.1", current: "1.0.0"))
    }

    func testAppStoreURLValidation() {
        XCTAssertNil(PocketIonAppMetadata.appStoreReviewURLString(appStoreId: ""))
        XCTAssertNil(PocketIonAppMetadata.appStoreReviewURLString(appStoreId: "abc"))
        XCTAssertEqual(
            PocketIonAppMetadata.appStoreReviewURLString(appStoreId: "6740000001"),
            "https://apps.apple.com/app/id6740000001?action=write-review"
        )
    }

    func testHelpAndComplianceURLsMatchOfficialEndpoints() {
        XCTAssertEqual(PocketIonAppMetadata.privacyPolicyURLString, "https://pocketion.com/privacy")
        XCTAssertEqual(PocketIonAppMetadata.supportURLString, "https://pocketion.com/support")
        XCTAssertEqual(PocketIonAppMetadata.feedbackURLString, "https://github.com/venciallee/PocketIon/issues")
    }

    func testReleaseHighlightsExtraction() {
        let notes = """
        ### What's New
        - Added **About PocketIon** screen with `Rate` and [Releases](https://example.com)
        * Improved reconnect speed
        """
        let highlights = AppReleaseUpdateResolver.extractReleaseHighlights(from: notes)
        XCTAssertEqual(highlights, [
            "Added About PocketIon screen with Rate and Releases",
            "Improved reconnect speed"
        ])
    }

    func testOfflineFeatureCatalogHasBilingualEntries() {
        XCTAssertFalse(PocketIonFeatureCatalog.latestReleases.isEmpty)
        XCTAssertGreaterThanOrEqual(PocketIonFeatureCatalog.coreCapabilities.count, 4)
        for cap in PocketIonFeatureCatalog.coreCapabilities {
            XCTAssertFalse(cap.localizedTitle(for: .english).isEmpty)
            XCTAssertFalse(cap.localizedTitle(for: .zhHans).isEmpty)
        }
    }

    func testOpenSourceLicenseCatalogCoversPlatformsAndFullTexts() {
        let iosNotices = PocketIonLicenseCatalog.notices(for: .ios)
        let androidNotices = PocketIonLicenseCatalog.notices(for: .android)

        XCTAssertGreaterThanOrEqual(iosNotices.count, 10)
        XCTAssertGreaterThanOrEqual(androidNotices.count, 15)
        XCTAssertTrue(iosNotices.contains { $0.id == "skie" })
        XCTAssertFalse(iosNotices.contains { $0.id == "jetpack-compose" })
        XCTAssertTrue(androidNotices.contains { $0.id == "jetpack-compose" })
        XCTAssertTrue(androidNotices.contains { $0.id == "google-tink" })
        XCTAssertTrue(androidNotices.contains { $0.id == "mlkit-barcode-scanning" })
        XCTAssertFalse(androidNotices.contains { $0.id == "skie" })
        XCTAssertTrue(iosNotices.contains { $0.id == "mermaid" })
        XCTAssertTrue(androidNotices.contains { $0.id == "mermaid" })

        let allIds = PocketIonLicenseCatalog.allNotices.map(\.id)
        XCTAssertEqual(allIds.count, Set(allIds).count)

        for notice in PocketIonLicenseCatalog.allNotices {
            XCTAssertFalse(notice.name.isEmpty)
            XCTAssertFalse(notice.copyrightHolder.isEmpty)
            XCTAssertFalse(notice.localizedSummary(for: .english).isEmpty)
            XCTAssertFalse(notice.localizedSummary(for: .zhHans).isEmpty)
            XCTAssertTrue(notice.homepageURLString.hasPrefix("https://"))
            XCTAssertGreaterThan(notice.fullLicenseText().count, 120)
            XCTAssertFalse(notice.fullLicenseText().hasPrefix(" "))
            XCTAssertFalse(notice.licenseKind.spdxId.localizedCaseInsensitiveContains("GPL"))
        }

        let iosSections = PocketIonLicenseCatalog.sections(for: .ios)
        XCTAssertFalse(iosSections.isEmpty)
        XCTAssertTrue(iosSections.allSatisfy { !$0.notices.isEmpty })
        XCTAssertTrue(PocketIonLicenseCatalog.summarySubtitle(for: .ios, lang: .english).contains("\(iosNotices.count)"))
        XCTAssertTrue(PocketIonLicenseCatalog.summarySubtitle(for: .ios, lang: .zhHans).contains("\(iosNotices.count)"))
    }
}
