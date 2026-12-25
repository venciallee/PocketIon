import Foundation

/// Shared PocketIon metadata, store links, and distribution channel detection (mirrors KMP `PocketIonAppMetadata`).
public enum PocketIonAppMetadata {
    public static let displayName = "PocketIon"
    public static let githubOwner = "venciallee"
    public static let githubRepo = "PocketIon"
    public static let githubRepoURLString = "https://github.com/venciallee/PocketIon"
    public static let githubReleasesURLString = "https://github.com/venciallee/PocketIon/releases"
    public static let githubNoticeURLString = "https://github.com/venciallee/PocketIon/blob/main/NOTICE"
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
                "One-tap QR pairing for Antigravity on your computer and in Cloud via Remote Control.",
                "Native iOS Liquid Glass & Android Material 3 experience with Obsidian Dark and Ion Porcelain Light themes.",
                "Live Activities, Dynamic Island, Android Live Updates, and Apple Watch glanceable run tracking.",
                "New About PocketIon screen with Rate PocketIon, Features & What's New, and channel-aware Update Check."
            ],
            highlightsZh: [
                "支持扫码一键连接电脑上的 Antigravity 与云端。",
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
            descriptionEn: "Pair with Antigravity on your computer or in Cloud over Wi-Fi and 5G, with no scripts to install.",
            descriptionZh: "跨 Wi-Fi 与 5G 连接电脑上的 Antigravity 与云端，无需安装脚本。"
        ),
        AppFeatureHighlight(
            id: "live-chat-approval",
            sfSymbol: "checkmark.shield",
            titleEn: "Live Conversations & One-Tap Approvals",
            titleZh: "实时对话与一键命令审批",
            descriptionEn: "Stream agent steps, switch models and thinking effort, and safely approve or deny commands.",
            descriptionZh: "实时查看 Agent 的思考过程，随时切换模型与推理强度，安全批准或拒绝终端命令。"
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
            descriptionEn: "Manage scheduled Automations, slash actions, and global or project-level rules on mobile.",
            descriptionZh: "移动端查看并触发定时自动化任务，统一管理斜杠命令、全局与项目级规则技能。"
        )
    ]
}

public enum OpenSourceLicensePlatform: String, Sendable, Equatable, CaseIterable {
    case all
    case ios
    case android

    public func includes(_ target: OpenSourceLicensePlatform) -> Bool {
        self == .all || target == .all || self == target
    }
}

public enum OpenSourceLicenseCategory: String, Sendable, Equatable, CaseIterable, Identifiable {
    case coreAndNetworking = "core_and_networking"
    case uiAndVisuals = "ui_and_visuals"
    case platformAndSecurity = "platform_and_security"
    case project = "project"

    public var id: String { rawValue }

    public func localizedTitle(for lang: AppLanguage) -> String {
        switch self {
        case .coreAndNetworking:
            return lang == .zhHans ? "核心框架与网络" : "Core & Networking"
        case .uiAndVisuals:
            return lang == .zhHans ? "界面、图表与图标" : "UI, Diagrams & Icons"
        case .platformAndSecurity:
            return lang == .zhHans ? "平台能力与安全" : "Platform & Security"
        case .project:
            return lang == .zhHans ? "本项目" : "Project"
        }
    }
}

public enum OpenSourceLicenseKind: String, Sendable, Equatable, CaseIterable {
    case mit = "MIT"
    case apache2 = "Apache-2.0"
    case apache2OrMpl2 = "Apache-2.0 OR MPL-2.0"
    case googleApisTos = "Google-APIs-ToS"

    public var spdxId: String { rawValue }

    public var shortLabel: String {
        switch self {
        case .mit: return "MIT"
        case .apache2, .apache2OrMpl2: return "Apache 2.0"
        case .googleApisTos: return "Google SDK ToS"
        }
    }

    public func fullText(copyrightHolder: String) -> String {
        switch self {
        case .mit:
            return """
            MIT License

            \(copyrightHolder)

            \(PocketIonLicenseCatalog.mitLicenseBody)
            """
        case .apache2:
            return """
            \(copyrightHolder)

            \(PocketIonLicenseCatalog.apache2LicenseText)
            """
        case .apache2OrMpl2:
            return """
            \(copyrightHolder)

            Dual-licensed under the Apache License 2.0 and Mozilla Public License 2.0.
            PocketIon distributes this component under the terms of the Apache License 2.0.

            \(PocketIonLicenseCatalog.apache2LicenseText)
            """
        case .googleApisTos:
            return """
            \(copyrightHolder)

            \(PocketIonLicenseCatalog.googleApisTosNotice)
            """
        }
    }
}

public struct OpenSourceLicenseNotice: Sendable, Equatable, Identifiable {
    public let id: String
    public let name: String
    public let version: String?
    public let category: OpenSourceLicenseCategory
    public let platform: OpenSourceLicensePlatform
    public let licenseKind: OpenSourceLicenseKind
    public let copyrightHolder: String
    public let summaryEn: String
    public let summaryZh: String
    public let homepageURLString: String
    public let sfSymbol: String
    public let bundledNoticesEn: String?
    public let bundledNoticesZh: String?

    public init(
        id: String,
        name: String,
        version: String? = nil,
        category: OpenSourceLicenseCategory,
        platform: OpenSourceLicensePlatform,
        licenseKind: OpenSourceLicenseKind,
        copyrightHolder: String,
        summaryEn: String,
        summaryZh: String,
        homepageURLString: String,
        sfSymbol: String,
        bundledNoticesEn: String? = nil,
        bundledNoticesZh: String? = nil
    ) {
        self.id = id
        self.name = name
        self.version = version
        self.category = category
        self.platform = platform
        self.licenseKind = licenseKind
        self.copyrightHolder = copyrightHolder
        self.summaryEn = summaryEn
        self.summaryZh = summaryZh
        self.homepageURLString = homepageURLString
        self.sfSymbol = sfSymbol
        self.bundledNoticesEn = bundledNoticesEn
        self.bundledNoticesZh = bundledNoticesZh
    }

    public func localizedSummary(for lang: AppLanguage) -> String {
        lang == .zhHans ? summaryZh : summaryEn
    }

    public func localizedBundledNotices(for lang: AppLanguage) -> String? {
        lang == .zhHans ? bundledNoticesZh : bundledNoticesEn
    }

    public func fullLicenseText() -> String {
        licenseKind.fullText(copyrightHolder: copyrightHolder)
    }
}

public struct OpenSourceLicenseSection: Sendable, Equatable, Identifiable {
    public var id: String { category.id }
    public let category: OpenSourceLicenseCategory
    public let notices: [OpenSourceLicenseNotice]

    public init(category: OpenSourceLicenseCategory, notices: [OpenSourceLicenseNotice]) {
        self.category = category
        self.notices = notices
    }
}

/// Single source of truth for all shipped open-source and platform SDK attributions (mirrors KMP `PocketIonLicenseCatalog`).
public enum PocketIonLicenseCatalog {
    public static let allNotices: [OpenSourceLicenseNotice] = [
        // 1. Core & Networking
        OpenSourceLicenseNotice(
            id: "kotlin-multiplatform",
            name: "Kotlin & Kotlin Multiplatform",
            version: "2.1.21",
            category: .coreAndNetworking,
            platform: .all,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © JetBrains s.r.o. and Kotlin Programming Language contributors",
            summaryEn: "Cross-platform shared domain and protocol runtime",
            summaryZh: "跨平台共享领域模型与协议核心运行时",
            homepageURLString: "https://github.com/JetBrains/kotlin",
            sfSymbol: "cpu"
        ),
        OpenSourceLicenseNotice(
            id: "kotlinx-coroutines",
            name: "kotlinx.coroutines",
            version: "1.10.2",
            category: .coreAndNetworking,
            platform: .all,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © JetBrains s.r.o.",
            summaryEn: "Structured concurrency and reactive state streams",
            summaryZh: "结构化并发与响应式状态流引擎",
            homepageURLString: "https://github.com/Kotlin/kotlinx.coroutines",
            sfSymbol: "bolt.horizontal.fill"
        ),
        OpenSourceLicenseNotice(
            id: "kotlinx-serialization",
            name: "kotlinx.serialization",
            version: "1.8.1",
            category: .coreAndNetworking,
            platform: .all,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © JetBrains s.r.o.",
            summaryEn: "Multiplatform JSON and wire-protocol serialization",
            summaryZh: "多平台 JSON 与通信协议序列化",
            homepageURLString: "https://github.com/Kotlin/kotlinx.serialization",
            sfSymbol: "curlybraces"
        ),
        OpenSourceLicenseNotice(
            id: "ktor-client",
            name: "Ktor Client",
            version: "3.1.3",
            category: .coreAndNetworking,
            platform: .all,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © JetBrains s.r.o.",
            summaryEn: "Async HTTP and streaming Connect-RPC client (Darwin / OkHttp engines)",
            summaryZh: "异步 HTTP 与 Connect-RPC 流式客户端（Darwin / OkHttp 引擎）",
            homepageURLString: "https://github.com/ktorio/ktor",
            sfSymbol: "network"
        ),
        OpenSourceLicenseNotice(
            id: "okio",
            name: "Okio",
            version: "3.10.2",
            category: .coreAndNetworking,
            platform: .all,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © Square, Inc.",
            summaryEn: "Multiplatform byte buffers and binary stream framing",
            summaryZh: "多平台二进制缓冲与流式帧解析",
            homepageURLString: "https://github.com/square/okio",
            sfSymbol: "internaldrive.fill"
        ),
        OpenSourceLicenseNotice(
            id: "skie",
            name: "SKIE",
            version: "0.10.6",
            category: .coreAndNetworking,
            platform: .ios,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © Touchlab, Inc.",
            summaryEn: "Swift async/await and enum interop for Kotlin Multiplatform",
            summaryZh: "Kotlin Multiplatform 到 Swift 的异步与枚举桥接",
            homepageURLString: "https://github.com/touchlab/SKIE",
            sfSymbol: "swift"
        ),
        OpenSourceLicenseNotice(
            id: "okhttp",
            name: "OkHttp",
            version: nil,
            category: .coreAndNetworking,
            platform: .android,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © Square, Inc.",
            summaryEn: "HTTP/2 and TLS transport engine bundled with Ktor on Android",
            summaryZh: "Android 端 Ktor 内置的 HTTP/2 与 TLS 网络传输引擎",
            homepageURLString: "https://github.com/square/okhttp",
            sfSymbol: "network"
        ),
        // 2. UI, Diagrams & Icons
        OpenSourceLicenseNotice(
            id: "material-icon-theme",
            name: "Material Icon Theme",
            version: nil,
            category: .uiAndVisuals,
            platform: .all,
            licenseKind: .mit,
            copyrightHolder: "Copyright © Philipp Kief & Material Extensions contributors",
            summaryEn: "File-type vector icons for diffs, files and context mentions",
            summaryZh: "文件列表、Diff 与上下文引用矢量图标",
            homepageURLString: "https://github.com/material-extensions/vscode-material-icon-theme",
            sfSymbol: "doc.text.fill"
        ),
        OpenSourceLicenseNotice(
            id: "mermaid",
            name: "Mermaid",
            version: "11.4.1",
            category: .uiAndVisuals,
            platform: .all,
            licenseKind: .mit,
            copyrightHolder: "Copyright © Knut Sveidqvist & Mermaid contributors",
            summaryEn: "Offline flowchart, sequence and architecture diagram renderer",
            summaryZh: "离线流程图、时序图与架构图渲染引擎",
            homepageURLString: "https://github.com/mermaid-js/mermaid",
            sfSymbol: "point.3.connected.trianglepath.dotted",
            bundledNoticesEn: "The bundled Mermaid 11.4.1 build also embeds permissive open-source sub-packages including D3 (ISC), Dagre, Cytoscape, Marked, Day.js, lodash-es (MIT), Chevrotain (Apache 2.0), DOMPurify (Apache 2.0 / MPL 2.0), and js-yaml (MIT).",
            bundledNoticesZh: "内置的 Mermaid 11.4.1 打包文件同时包含宽松协议子依赖：D3（ISC）、Dagre、Cytoscape、Marked、Day.js、lodash-es（MIT）、Chevrotain（Apache 2.0）、DOMPurify（Apache 2.0 / MPL 2.0）与 js-yaml（MIT）。"
        ),
        OpenSourceLicenseNotice(
            id: "dompurify",
            name: "DOMPurify",
            version: "3.2.1",
            category: .uiAndVisuals,
            platform: .all,
            licenseKind: .apache2OrMpl2,
            copyrightHolder: "Copyright © Cure53 and DOMPurify contributors",
            summaryEn: "SVG and HTML sanitization bundled with Mermaid",
            summaryZh: "Mermaid 内置的 SVG 与 HTML 安全净化组件",
            homepageURLString: "https://github.com/cure53/DOMPurify",
            sfSymbol: "checkmark.shield.fill"
        ),
        OpenSourceLicenseNotice(
            id: "js-yaml",
            name: "js-yaml",
            version: "4.1.0",
            category: .uiAndVisuals,
            platform: .all,
            licenseKind: .mit,
            copyrightHolder: "Copyright © Vitaly Puzrin",
            summaryEn: "YAML frontmatter parser bundled with Mermaid",
            summaryZh: "Mermaid 内置的 YAML 配置解析器",
            homepageURLString: "https://github.com/nodeca/js-yaml",
            sfSymbol: "list.bullet.indent"
        ),
        OpenSourceLicenseNotice(
            id: "jetpack-compose",
            name: "Jetpack Compose & Material 3",
            version: "BOM 2025.10.00",
            category: .uiAndVisuals,
            platform: .android,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © The Android Open Source Project",
            summaryEn: "Declarative Android UI toolkit, Material 3, Adaptive layouts and Material Icons",
            summaryZh: "声明式 Android UI 框架、Material 3、自适应布局与矢量图标库",
            homepageURLString: "https://developer.android.com/jetpack/compose",
            sfSymbol: "square.grid.2x2.fill"
        ),
        // 3. Platform & Security (Android runtime libraries)
        OpenSourceLicenseNotice(
            id: "androidx-jetpack",
            name: "AndroidX Jetpack Libraries",
            version: nil,
            category: .platformAndSecurity,
            platform: .android,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © The Android Open Source Project",
            summaryEn: "Core 1.17.0, Activity 1.10.1, Lifecycle 2.9.0, Navigation 2.8.9, DataStore 1.1.4 & Glance 1.1.1",
            summaryZh: "Core 1.17.0、Activity 1.10.1、Lifecycle 2.9.0、Navigation 2.8.9、DataStore 1.1.4 与 Glance 1.1.1",
            homepageURLString: "https://developer.android.com/jetpack/androidx",
            sfSymbol: "square.stack.3d.up.fill"
        ),
        OpenSourceLicenseNotice(
            id: "androidx-camerax",
            name: "AndroidX CameraX",
            version: "1.4.2",
            category: .platformAndSecurity,
            platform: .android,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © The Android Open Source Project",
            summaryEn: "Camera preview and frame capture for pairing by QR code",
            summaryZh: "扫码配对相机预览与图像帧采集",
            homepageURLString: "https://developer.android.com/training/camerax",
            sfSymbol: "camera.fill"
        ),
        OpenSourceLicenseNotice(
            id: "google-tink",
            name: "Google Tink",
            version: "1.16.0",
            category: .platformAndSecurity,
            platform: .android,
            licenseKind: .apache2,
            copyrightHolder: "Copyright © Google LLC",
            summaryEn: "AEAD cryptographic library for encrypted local credential storage",
            summaryZh: "本地凭据与令牌的 AEAD 加密存储库",
            homepageURLString: "https://github.com/tink-crypto/tink-java",
            sfSymbol: "lock.shield.fill"
        ),
        OpenSourceLicenseNotice(
            id: "mlkit-barcode-scanning",
            name: "ML Kit Barcode Scanning",
            version: "17.3.0",
            category: .platformAndSecurity,
            platform: .android,
            licenseKind: .googleApisTos,
            copyrightHolder: "Copyright © Google LLC",
            summaryEn: "On-device QR code recognition for pairing a computer",
            summaryZh: "端侧二维码识别，用于快速配对电脑",
            homepageURLString: "https://developers.google.com/ml-kit/vision/barcode-scanning",
            sfSymbol: "qrcode.viewfinder"
        ),
        // 4. Project
        OpenSourceLicenseNotice(
            id: "pocketion",
            name: PocketIonAppMetadata.displayName,
            version: nil,
            category: .project,
            platform: .all,
            licenseKind: .mit,
            copyrightHolder: PocketIonAppMetadata.copyrightNotice,
            summaryEn: "Independent open-source companion client · \(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo)",
            summaryZh: "独立开源移动伴侣客户端 · \(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo)",
            homepageURLString: PocketIonAppMetadata.githubRepoURLString,
            sfSymbol: "chevron.left.forwardslash.chevron.right"
        )
    ]

    public static func notices(for platform: OpenSourceLicensePlatform) -> [OpenSourceLicenseNotice] {
        allNotices.filter { $0.platform.includes(platform) }
    }

    public static func sections(for platform: OpenSourceLicensePlatform) -> [OpenSourceLicenseSection] {
        let visible = notices(for: platform)
        return OpenSourceLicenseCategory.allCases.compactMap { category in
            let items = visible.filter { $0.category == category }
            return items.isEmpty ? nil : OpenSourceLicenseSection(category: category, notices: items)
        }
    }

    public static func summarySubtitle(for platform: OpenSourceLicensePlatform, lang: AppLanguage) -> String {
        let count = notices(for: platform).count
        return lang == .zhHans
            ? "\(count) 项开源许可与致谢（MIT · Apache 2.0 等）"
            : "\(count) open-source notices (MIT · Apache 2.0)"
    }

    public static let mitLicenseBody: String = """
    Permission is hereby granted, free of charge, to any person obtaining a copy \
    of this software and associated documentation files (the "Software"), to deal \
    in the Software without restriction, including without limitation the rights \
    to use, copy, modify, merge, publish, distribute, sublicense, and/or sell \
    copies of the Software, and to permit persons to whom the Software is \
    furnished to do so, subject to the following conditions:

    The above copyright notice and this permission notice shall be included in all \
    copies or substantial portions of the Software.

    THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR \
    IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, \
    FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE \
    AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER \
    LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, \
    OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE \
    SOFTWARE.
    """

    public static let apache2LicenseText: String = """
    Apache License
    Version 2.0, January 2004
    http://www.apache.org/licenses/

    TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION

    1. Definitions.
    "License" shall mean the terms and conditions for use, reproduction, and distribution as defined by Sections 1 through 9 of this document.
    "Licensor" shall mean the copyright owner or entity authorized by the copyright owner that is granting the License.
    "Legal Entity" shall mean the union of the acting entity and all other entities that control, are controlled by, or are under common control with that entity.
    "You" (or "Your") shall mean an individual or Legal Entity exercising permissions granted by this License.
    "Source" form shall mean the preferred form for making modifications, including but not limited to software source code, documentation source, and configuration files.
    "Object" form shall mean any form resulting from mechanical transformation or translation of a Source form, including but not limited to compiled object code, generated documentation, and conversions to other media types.
    "Work" shall mean the work of authorship, whether in Source or Object form, made available under the License.
    "Derivative Works" shall mean any work, whether in Source or Object form, that is based on (or derived from) the Work and for which the editorial revisions, annotations, elaborations, or other modifications represent, as a whole, an original work of authorship.
    "Contribution" shall mean any work of authorship intentionally submitted to Licensor for inclusion in the Work by the copyright owner or authorized representative.
    "Contributor" shall mean Licensor and any individual or Legal Entity on behalf of whom a Contribution has been received by Licensor and subsequently incorporated within the Work.

    2. Grant of Copyright License. Subject to the terms and conditions of this License, each Contributor hereby grants to You a perpetual, worldwide, non-exclusive, no-charge, royalty-free, irrevocable copyright license to reproduce, prepare Derivative Works of, publicly display, publicly perform, sublicense, and distribute the Work and such Derivative Works in Source or Object form.

    3. Grant of Patent License. Subject to the terms and conditions of this License, each Contributor hereby grants to You a perpetual, worldwide, non-exclusive, no-charge, royalty-free, irrevocable (except as stated in this section) patent license to make, have made, use, offer to sell, sell, import, and otherwise transfer the Work.

    4. Redistribution. You may reproduce and distribute copies of the Work or Derivative Works thereof in any medium, with or without modifications, and in Source or Object form, provided that You meet the following conditions:
    (a) You must give any other recipients of the Work or Derivative Works a copy of this License; and
    (b) You must cause any modified files to carry prominent notices stating that You changed the files; and
    (c) You must retain, in the Source form of any Derivative Works that You distribute, all copyright, patent, trademark, and attribution notices from the Source form of the Work; and
    (d) If the Work includes a "NOTICE" text file as part of its distribution, then any Derivative Works that You distribute must include a readable copy of the attribution notices contained within such NOTICE file.

    5. Submission of Contributions. Unless You explicitly state otherwise, any Contribution intentionally submitted for inclusion in the Work by You to the Licensor shall be under the terms and conditions of this License, without any additional terms or conditions.

    6. Trademarks. This License does not grant permission to use the trade names, trademarks, service marks, or product names of the Licensor, except as required for reasonable and customary use in describing the origin of the Work.

    7. Disclaimer of Warranty. Unless required by applicable law or agreed to in writing, Licensor provides the Work (and each Contributor provides its Contributions) on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied, including, without limitation, any warranties or conditions of TITLE, NON-INFRINGEMENT, MERCHANTABILITY, or FITNESS FOR A PARTICULAR PURPOSE.

    8. Limitation of Liability. In no event and under no legal theory, whether in tort (including negligence), contract, or otherwise, unless required by applicable law, shall any Contributor be liable to You for damages, including any direct, indirect, special, incidental, or consequential damages of any character arising as a result of this License or out of the use or inability to use the Work.

    9. Accepting Warranty or Additional Liability. While redistributing the Work or Derivative Works thereof, You may choose to offer, and charge a fee for, acceptance of support, warranty, indemnity, or other liability obligations consistent with this License.
    """

    public static let googleApisTosNotice: String = """
    ML Kit Barcode Scanning SDK is provided by Google LLC under the Google APIs Terms of Service \
    and ML Kit Terms of Service (https://developers.google.com/ml-kit/terms). \
    On-device barcode scanning processes camera frames locally on the device.
    """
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
