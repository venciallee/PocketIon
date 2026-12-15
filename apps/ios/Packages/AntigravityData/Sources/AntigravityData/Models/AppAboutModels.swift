import Foundation

/// Shared PocketIon metadata, store links, and distribution channel detection (mirrors KMP `PocketIonAppMetadata`).
public enum PocketIonAppMetadata {
    public static let displayName = "PocketIon"
    public static let githubOwner = "venciallee"
    public static let githubRepo = "PocketIon"
    public static let githubRepoURLString = "https://github.com/venciallee/PocketIon"
    public static let githubReleasesURLString = "https://github.com/venciallee/PocketIon/releases"
    public static let privacyPolicyURLString = "https://pocketion.com/privacy"
    public static let supportURLString = "https://pocketion.com/support"
    public static let feedbackURLString = "https://github.com/venciallee/PocketIon/issues"
    public static let iosBundleId = "com.thousandtimes.pocketion"
    public static let copyrightNotice = "Copyright © 2026 PocketIon Contributors"

    public static func appStoreProductURLString(appStoreId: String) -> String? {
        let cleaned = appStoreId
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "^id", with: "", options: .regularExpression)
        guard !cleaned.isEmpty, cleaned.allSatisfy(\.isNumber) else { return nil }
        return "https://apps.apple.com/app/id\(cleaned)"
    }

    public static func appStoreReviewURLString(appStoreId: String) -> String? {
        guard let product = appStoreProductURLString(appStoreId: appStoreId) else { return nil }
        return "\(product)?action=write-review"
    }

    public static func configuredAppStoreId(bundle: Bundle = .main) -> String {
        (bundle.infoDictionary?["POCKETION_APP_STORE_ID"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    public static func detectDistributionChannel(bundle: Bundle = .main) -> AppDistributionChannel {
        #if DEBUG
        return .iosDevOrSideload
        #else
        if bundle.appStoreReceiptURL?.lastPathComponent == "sandboxReceipt" {
            return .iosTestFlight
        }
        return .iosAppStore
        #endif
    }
}

public enum AppDistributionChannel: String, ResilientStringEnum, CaseIterable, Sendable, Equatable {
    case iosAppStore = "ios_app_store"
    case iosTestFlight = "ios_testflight"
    case iosDevOrSideload = "ios_dev_or_sideload"
    case androidGooglePlay = "android_google_play"
    case androidGitHubApk = "android_github_apk"

    public static var unknownFallback: AppDistributionChannel { .iosDevOrSideload }
}

public enum AppUpdateStatus: String, ResilientStringEnum, CaseIterable, Sendable, Equatable {
    case upToDate = "up_to_date"
    case updateAvailable = "update_available"
    case failed = "failed"

    public static var unknownFallback: AppUpdateStatus { .upToDate }
}

public struct AppUpdateCheckResult: Codable, Sendable, Equatable {
    public let status: AppUpdateStatus
    public let currentVersion: String
    public let latestVersion: String?
    public let releaseName: String?
    public let releaseDate: String?
    public let releaseNotes: String
    public let releaseHighlights: [String]
    public let releasePageURL: String?
    public let downloadURL: String?
    public let sourceLabel: String
    public let errorMessage: String?

    public init(
        status: AppUpdateStatus,
        currentVersion: String,
        latestVersion: String? = nil,
        releaseName: String? = nil,
        releaseDate: String? = nil,
        releaseNotes: String = "",
        releaseHighlights: [String] = [],
        releasePageURL: String? = nil,
        downloadURL: String? = nil,
        sourceLabel: String = "",
        errorMessage: String? = nil
    ) {
        self.status = status
        self.currentVersion = currentVersion
        self.latestVersion = latestVersion
        self.releaseName = releaseName
        self.releaseDate = releaseDate
        self.releaseNotes = releaseNotes
        self.releaseHighlights = releaseHighlights
        self.releasePageURL = releasePageURL
        self.downloadURL = downloadURL
        self.sourceLabel = sourceLabel
        self.errorMessage = errorMessage
    }

    public var isUpdateAvailable: Bool {
        status == .updateAvailable
    }
}

public struct AppFeatureHighlight: Sendable, Equatable, Identifiable {
    public let id: String
    public let sfSymbol: String
    public let titleEn: String
    public let titleZh: String
    public let descriptionEn: String
    public let descriptionZh: String

    public init(
        id: String,
        sfSymbol: String,
        titleEn: String,
        titleZh: String,
        descriptionEn: String,
        descriptionZh: String
    ) {
        self.id = id
        self.sfSymbol = sfSymbol
        self.titleEn = titleEn
        self.titleZh = titleZh
        self.descriptionEn = descriptionEn
        self.descriptionZh = descriptionZh
    }

    public func localizedTitle(for lang: AppLanguage) -> String {
        lang == .zhHans ? titleZh : titleEn
    }

    public func localizedDescription(for lang: AppLanguage) -> String {
        lang == .zhHans ? descriptionZh : descriptionEn
    }
}

public struct AppReleaseEntry: Sendable, Equatable, Identifiable {
    public var id: String { version }
    public let version: String
    public let date: String
    public let titleEn: String
    public let titleZh: String
    public let highlightsEn: [String]
    public let highlightsZh: [String]

    public init(
        version: String,
        date: String,
        titleEn: String,
        titleZh: String,
        highlightsEn: [String],
        highlightsZh: [String]
    ) {
        self.version = version
        self.date = date
        self.titleEn = titleEn
        self.titleZh = titleZh
        self.highlightsEn = highlightsEn
        self.highlightsZh = highlightsZh
    }

    public func localizedTitle(for lang: AppLanguage) -> String {
        lang == .zhHans ? titleZh : titleEn
    }

    public func localizedHighlights(for lang: AppLanguage) -> [String] {
        lang == .zhHans ? highlightsZh : highlightsEn
    }
}

public enum PocketIonFeatureCatalog {
    public static let latestReleases: [AppReleaseEntry] = [
        AppReleaseEntry(
            version: "0.0.1",
            date: "2026-12",
            titleEn: "What's New in PocketIon 0.0.1",
            titleZh: "PocketIon 0.0.1 主要更新",
            highlightsEn: [
                "One-tap QR pairing for Antigravity Desktop & Cloud over Official Cloud Relay or Direct LAN.",
                "Native iOS Liquid Glass & Android Material 3 experience with Obsidian Dark and Ion Porcelain Light themes.",
                "Live Activities, Dynamic Island, Android Live Updates, and Apple Watch glanceable run tracking.",
                "New About PocketIon screen with Rate PocketIon, Features & What's New, and channel-aware Update Check."
            ],
            highlightsZh: [
                "支持扫码一键连接 Antigravity 桌面端与云端主机（官方云端中继 / 局域网直连）。",
                "原生 iOS Liquid Glass 与 Android Material 3 体验，支持黑曜石深色与青瓷浅色主题。",
                "支持灵动岛、锁屏实时活动、Android 实时进度通知与 Apple Watch 腕上进度同步。",
                "全新「关于 PocketIon」页面，支持去评分、功能介绍与分渠道版本更新检测。"
            ]
        )
    ]

    public static let coreCapabilities: [AppFeatureHighlight] = [
        AppFeatureHighlight(
            id: "remote-pairing",
            sfSymbol: "qrcode.viewfinder",
            titleEn: "One-Tap Remote Pairing",
            titleZh: "扫码一键远程配对",
            descriptionEn: "Pair with Antigravity Desktop or Cloud across Wi-Fi and 5G with zero desktop scripts.",
            descriptionZh: "跨 Wi-Fi 与 5G 连接 Antigravity 桌面与云端实例，无需额外桌面脚本配置。"
        ),
        AppFeatureHighlight(
            id: "live-chat-approval",
            sfSymbol: "checkmark.shield",
            titleEn: "Live Chat & One-Tap Approvals",
            titleZh: "实时对话与一键命令审批",
            descriptionEn: "Stream agent steps, switch models and thinking effort, and safely approve or deny commands.",
            descriptionZh: "实时查看代理思考流，随时切换模型与推理强度，安全审批或拒绝终端命令。"
        ),
        AppFeatureHighlight(
            id: "live-progress",
            sfSymbol: "platter.filled.top.and.arrow.up.iphone",
            titleEn: "Dynamic Island, Live Updates & Watch",
            titleZh: "灵动岛 / 实时通知与手表",
            descriptionEn: "Follow background agent runs right from the Lock Screen, Dynamic Island, or Apple Watch.",
            descriptionZh: "在锁屏、灵动岛、Android 实时进度通知或 Apple Watch 上随时掌握后台任务状态。"
        ),
        AppFeatureHighlight(
            id: "plan-and-diff",
            sfSymbol: "doc.text.magnifyingglass",
            titleEn: "Plan & Line-Level Diff Review",
            titleZh: "实施计划与逐行 Diff 审阅",
            descriptionEn: "Inspect implementation plans, browse changed files with sticky headers, and post inline comments.",
            descriptionZh: "审阅实施计划、浏览全部变更文件与高亮 Diff，并支持提交行级评审意见。"
        ),
        AppFeatureHighlight(
            id: "automations-skills",
            sfSymbol: "clock.badge.checkmark",
            titleEn: "Automations, Rules & Skills",
            titleZh: "定时自动化与规则技能管理",
            descriptionEn: "Manage scheduled Automations, slash actions, and global or workspace-level rules on mobile.",
            descriptionZh: "移动端查看并触发定时自动化任务，统一管理斜杠命令、全局与项目级规则技能。"
        )
    ]
}

public enum SemanticVersionComparator {
    private struct ParsedVersion {
        let major: Int
        let minor: Int
        let patch: Int
        let preRelease: [String]
    }

    public static func normalize(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let withoutBuild = trimmed.split(separator: "+", maxSplits: 1).first.map(String.init) ?? trimmed
        let lower = withoutBuild.lowercased()
        let stripped: String
        if lower.hasPrefix("release-ios-v") {
            stripped = String(withoutBuild.dropFirst("release-ios-v".count))
        } else if lower.hasPrefix("release-android-v") {
            stripped = String(withoutBuild.dropFirst("release-android-v".count))
        } else if lower.hasPrefix("release-v") {
            stripped = String(withoutBuild.dropFirst("release-v".count))
        } else if lower.hasPrefix("v"), withoutBuild.count > 1, withoutBuild.dropFirst().first?.isNumber == true {
            stripped = String(withoutBuild.dropFirst())
        } else {
            stripped = withoutBuild
        }
        return stripped.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func compare(_ lhs: String, _ rhs: String) -> Int {
        guard let left = parse(lhs), let right = parse(rhs) else { return 0 }
        if left.major != right.major { return left.major < right.major ? -1 : 1 }
        if left.minor != right.minor { return left.minor < right.minor ? -1 : 1 }
        if left.patch != right.patch { return left.patch < right.patch ? -1 : 1 }

        if left.preRelease.isEmpty && right.preRelease.isEmpty { return 0 }
        if left.preRelease.isEmpty { return 1 }
        if right.preRelease.isEmpty { return -1 }

        let maxCount = max(left.preRelease.count, right.preRelease.count)
        for index in 0..<maxCount {
            if index >= left.preRelease.count { return -1 }
            if index >= right.preRelease.count { return 1 }
            let a = left.preRelease[index]
            let b = right.preRelease[index]
            if let aNum = Int(a), let bNum = Int(b) {
                if aNum != bNum { return aNum < bNum ? -1 : 1 }
            } else if Int(a) != nil {
                return -1
            } else if Int(b) != nil {
                return 1
            } else {
                let cmp = a.localizedCaseInsensitiveCompare(b)
                if cmp != .orderedSame {
                    return cmp == .orderedAscending ? -1 : 1
                }
            }
        }
        return 0
    }

    public static func isNewer(candidate: String, current: String) -> Bool {
        compare(candidate, current) > 0
    }

    private static func parse(_ raw: String) -> ParsedVersion? {
        let normalized = normalize(raw)
        guard !normalized.isEmpty else { return nil }
        let parts = normalized.split(separator: "-", maxSplits: 1)
        let core = String(parts[0])
        let pre = parts.count > 1 ? String(parts[1]) : ""
        let nums = core.split(separator: ".").compactMap { Int($0) }
        guard !nums.isEmpty else { return nil }
        return ParsedVersion(
            major: nums[0],
            minor: nums.count > 1 ? nums[1] : 0,
            patch: nums.count > 2 ? nums[2] : 0,
            preRelease: pre.isEmpty ? [] : pre.split(separator: ".").map(String.init).filter { !$0.isEmpty }
        )
    }
}

/// Pure Swift 6 fallback update resolver (used only when the KMP engine is not attached, e.g. SwiftPM tests).
public actor AppReleaseUpdateResolver {
    public static let shared = AppReleaseUpdateResolver()

    public static func extractReleaseHighlights(from notes: String, maxItems: Int = 5) -> [String] {
        guard !notes.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return [] }
        var items: [String] = []
        for rawLine in notes.split(whereSeparator: \.isNewline) {
            let trimmed = rawLine.trimmingCharacters(in: .whitespaces)
            if trimmed.isEmpty || trimmed.hasPrefix("<!--") || trimmed.hasPrefix("<table") || trimmed.hasPrefix("|") {
                continue
            }
            let cleaned: String
            if trimmed.hasPrefix("- ") {
                cleaned = String(trimmed.dropFirst(2)).trimmingCharacters(in: .whitespaces)
            } else if trimmed.hasPrefix("* ") {
                cleaned = String(trimmed.dropFirst(2)).trimmingCharacters(in: .whitespaces)
            } else if trimmed.hasPrefix("• ") {
                cleaned = String(trimmed.dropFirst(2)).trimmingCharacters(in: .whitespaces)
            } else {
                continue
            }
            let readable = cleaned
                .replacingOccurrences(of: #"\[([^\]]+)\]\([^)]+\)"#, with: "$1", options: .regularExpression)
                .replacingOccurrences(of: "`", with: "")
                .replacingOccurrences(of: "**", with: "")
                .trimmingCharacters(in: .whitespaces)
            if !readable.isEmpty {
                items.append(readable)
                if items.count >= maxItems { break }
            }
        }
        return items
    }

    public func checkForUpdate(
        currentVersion: String,
        channel: AppDistributionChannel,
        iosAppStoreId: String = ""
    ) async -> AppUpdateCheckResult {
        let normalizedCurrent = SemanticVersionComparator.normalize(currentVersion)
        let effectiveCurrent = normalizedCurrent.isEmpty ? currentVersion : normalizedCurrent

        if channel == .iosAppStore,
           let itunesResult = await checkItunesLookup(currentVersion: effectiveCurrent, iosAppStoreId: iosAppStoreId) {
            return itunesResult
        }
        return await checkGitHubRelease(
            currentVersion: effectiveCurrent,
            channel: channel,
            iosAppStoreId: iosAppStoreId
        )
    }

    private func checkItunesLookup(currentVersion: String, iosAppStoreId: String) async -> AppUpdateCheckResult? {
        let cleanedId = iosAppStoreId.replacingOccurrences(of: "^id", with: "", options: .regularExpression)
        let query = (!cleanedId.isEmpty && cleanedId.allSatisfy(\.isNumber))
            ? "id=\(cleanedId)"
            : "bundleId=\(PocketIonAppMetadata.iosBundleId)"
        guard let url = URL(string: "https://itunes.apple.com/lookup?\(query)") else { return nil }
        var req = URLRequest(url: url, timeoutInterval: 8)
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        req.setValue("PocketIon-Mobile", forHTTPHeaderField: "User-Agent")

        guard let (data, response) = try? await URLSession.shared.data(for: req),
              let http = response as? HTTPURLResponse,
              (200...299).contains(http.statusCode),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let count = json["resultCount"] as? Int, count > 0,
              let results = json["results"] as? [[String: Any]],
              let first = results.first,
              let rawVersion = first["version"] as? String else {
            return nil
        }

        let latest = SemanticVersionComparator.normalize(rawVersion)
        let effectiveLatest = latest.isEmpty ? rawVersion : latest
        let notes = (first["releaseNotes"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let date = (first["currentVersionReleaseDate"] as? String).map { String($0.prefix(10)) }
        let trackURL = (first["trackViewUrl"] as? String)
            ?? PocketIonAppMetadata.appStoreProductURLString(appStoreId: iosAppStoreId)
            ?? PocketIonAppMetadata.githubReleasesURLString
        let isNewer = SemanticVersionComparator.isNewer(candidate: effectiveLatest, current: currentVersion)

        return AppUpdateCheckResult(
            status: isNewer ? .updateAvailable : .upToDate,
            currentVersion: currentVersion,
            latestVersion: effectiveLatest,
            releaseName: "PocketIon \(effectiveLatest)",
            releaseDate: date,
            releaseNotes: notes,
            releaseHighlights: Self.extractReleaseHighlights(from: notes),
            releasePageURL: trackURL,
            downloadURL: trackURL,
            sourceLabel: "App Store"
        )
    }

    private func checkGitHubRelease(
        currentVersion: String,
        channel: AppDistributionChannel,
        iosAppStoreId: String
    ) async -> AppUpdateCheckResult {
        guard let url = URL(string: "https://api.github.com/repos/\(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo)/releases/latest") else {
            return AppUpdateCheckResult(status: .failed, currentVersion: currentVersion, sourceLabel: "GitHub Releases", errorMessage: "Invalid URL")
        }
        var req = URLRequest(url: url, timeoutInterval: 8)
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        req.setValue("PocketIon-Mobile", forHTTPHeaderField: "User-Agent")

        do {
            let (data, response) = try await URLSession.shared.data(for: req)
            guard let http = response as? HTTPURLResponse else {
                return AppUpdateCheckResult(status: .failed, currentVersion: currentVersion, sourceLabel: "GitHub Releases", errorMessage: "Invalid response")
            }
            if http.statusCode == 404 {
                return AppUpdateCheckResult(
                    status: .upToDate,
                    currentVersion: currentVersion,
                    latestVersion: currentVersion,
                    releasePageURL: PocketIonAppMetadata.githubReleasesURLString,
                    sourceLabel: "GitHub Releases"
                )
            }
            guard (200...299).contains(http.statusCode),
                  let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                return AppUpdateCheckResult(
                    status: .failed,
                    currentVersion: currentVersion,
                    sourceLabel: "GitHub Releases",
                    errorMessage: "HTTP \(http.statusCode)"
                )
            }
            if (json["draft"] as? Bool) == true {
                return AppUpdateCheckResult(
                    status: .upToDate,
                    currentVersion: currentVersion,
                    latestVersion: currentVersion,
                    releasePageURL: PocketIonAppMetadata.githubReleasesURLString,
                    sourceLabel: "GitHub Releases"
                )
            }
            let tag = (json["tag_name"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let latest = SemanticVersionComparator.normalize(tag)
            let effectiveLatest = latest.isEmpty ? tag : latest
            guard !effectiveLatest.isEmpty else {
                return AppUpdateCheckResult(status: .failed, currentVersion: currentVersion, sourceLabel: "GitHub Releases", errorMessage: "Missing tag")
            }
            let name = (json["name"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
            let date = (json["published_at"] as? String).map { String($0.prefix(10)) }
            let notes = (json["body"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let htmlURL = (json["html_url"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
                ?? PocketIonAppMetadata.githubReleasesURLString
            let downloadURL = channel == .iosAppStore
                ? (PocketIonAppMetadata.appStoreProductURLString(appStoreId: iosAppStoreId) ?? htmlURL)
                : htmlURL
            let isNewer = SemanticVersionComparator.isNewer(candidate: effectiveLatest, current: currentVersion)
            return AppUpdateCheckResult(
                status: isNewer ? .updateAvailable : .upToDate,
                currentVersion: currentVersion,
                latestVersion: effectiveLatest,
                releaseName: (name?.isEmpty == false ? name : "PocketIon v\(effectiveLatest)"),
                releaseDate: date,
                releaseNotes: notes,
                releaseHighlights: Self.extractReleaseHighlights(from: notes),
                releasePageURL: htmlURL,
                downloadURL: downloadURL,
                sourceLabel: "GitHub Releases"
            )
        } catch {
            return AppUpdateCheckResult(
                status: .failed,
                currentVersion: currentVersion,
                sourceLabel: "GitHub Releases",
                errorMessage: error.localizedDescription
            )
        }
    }
}
