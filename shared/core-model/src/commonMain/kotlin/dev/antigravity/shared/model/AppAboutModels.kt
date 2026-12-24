package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * Shared public metadata & store links for PocketIon across iOS and Android.
 */
public object PocketIonAppMetadata {
    public const val DISPLAY_NAME: String = "PocketIon"
    public const val GITHUB_OWNER: String = "venciallee"
    public const val GITHUB_REPO: String = "PocketIon"
    public const val GITHUB_REPO_URL: String = "https://github.com/venciallee/PocketIon"
    public const val GITHUB_RELEASES_URL: String = "https://github.com/venciallee/PocketIon/releases"
    public const val GITHUB_NOTICE_URL: String = "https://github.com/venciallee/PocketIon/blob/main/NOTICE"
    public const val PRIVACY_POLICY_URL: String = "https://pocketion.com/privacy"
    public const val SUPPORT_URL: String = "https://pocketion.com/support"
    public const val FEEDBACK_URL: String = "https://github.com/venciallee/PocketIon/issues"
    public const val IOS_BUNDLE_ID: String = "com.thousandtimes.pocketion"
    public const val ANDROID_APPLICATION_ID: String = "com.thousandtimes.pocketion"
    public const val GOOGLE_PLAY_STORE_URL: String =
        "https://play.google.com/store/apps/details?id=com.thousandtimes.pocketion"
    public const val GOOGLE_PLAY_MARKET_URI: String =
        "market://details?id=com.thousandtimes.pocketion"
    public const val COPYRIGHT_NOTICE: String = "Copyright © 2026 PocketIon Contributors"

    public fun appStoreProductUrl(appStoreId: String): String? {
        val cleaned = appStoreId.trim().removePrefix("id")
        if (cleaned.isEmpty() || !cleaned.all { it.isDigit() }) return null
        return "https://apps.apple.com/app/id$cleaned"
    }

    public fun appStoreReviewUrl(appStoreId: String): String? {
        val product = appStoreProductUrl(appStoreId) ?: return null
        return "$product?action=write-review"
    }
}

public object AppDistributionChannelSerializer : ResilientEnumSerializer<AppDistributionChannel>(
    serialName = "dev.antigravity.shared.model.AppDistributionChannel",
    entriesProvider = { AppDistributionChannel.entries },
    fallbackProvider = { AppDistributionChannel.ANDROID_GITHUB_APK },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        AppDistributionChannel.entries.firstOrNull { normalizeResilientEnumToken(it.rawValue) == norm }
    },
)

/**
 * Installation / distribution channel used to choose App Store / Play / GitHub update & rating behavior.
 */
@Serializable(with = AppDistributionChannelSerializer::class)
public enum class AppDistributionChannel(public val rawValue: String) {
    IOS_APP_STORE("ios_app_store"),
    IOS_TESTFLIGHT("ios_testflight"),
    IOS_DEV_OR_SIDELOAD("ios_dev_or_sideload"),
    ANDROID_GOOGLE_PLAY("android_google_play"),
    ANDROID_GITHUB_APK("android_github_apk"),
    ;

    public companion object {
        public fun fromRaw(raw: String): AppDistributionChannel =
            entries.firstOrNull { it.rawValue.equals(raw.trim(), ignoreCase = true) }
                ?: ANDROID_GITHUB_APK
    }
}

public object AppUpdateStatusSerializer : ResilientEnumSerializer<AppUpdateStatus>(
    serialName = "dev.antigravity.shared.model.AppUpdateStatus",
    entriesProvider = { AppUpdateStatus.entries },
    fallbackProvider = { AppUpdateStatus.UP_TO_DATE },
    extraMatcher = { raw ->
        val norm = normalizeResilientEnumToken(raw)
        AppUpdateStatus.entries.firstOrNull { normalizeResilientEnumToken(it.rawValue) == norm }
    },
)

@Serializable(with = AppUpdateStatusSerializer::class)
public enum class AppUpdateStatus(public val rawValue: String) {
    UP_TO_DATE("up_to_date"),
    UPDATE_AVAILABLE("update_available"),
    FAILED("failed"),
}

@Serializable
public data class AppUpdateCheckResult(
    val status: AppUpdateStatus,
    val currentVersion: String,
    val latestVersion: String? = null,
    val releaseName: String? = null,
    val releaseDate: String? = null,
    val releaseNotes: String = "",
    val releaseHighlights: List<String> = emptyList(),
    val releasePageUrl: String? = null,
    val downloadUrl: String? = null,
    val sourceLabel: String = "",
    val errorMessage: String? = null,
) {
    public val isUpdateAvailable: Boolean
        get() = status == AppUpdateStatus.UPDATE_AVAILABLE
}

@Serializable
public data class AppFeatureHighlight(
    val id: String,
    val iconKey: String,
    val titleEn: String,
    val titleZh: String,
    val descriptionEn: String,
    val descriptionZh: String,
) {
    public fun localizedTitle(lang: AppLanguage): String =
        if (lang == AppLanguage.ZH_HANS) titleZh else titleEn

    public fun localizedDescription(lang: AppLanguage): String =
        if (lang == AppLanguage.ZH_HANS) descriptionZh else descriptionEn
}

@Serializable
public data class AppReleaseEntry(
    val version: String,
    val date: String,
    val titleEn: String,
    val titleZh: String,
    val highlightsEn: List<String>,
    val highlightsZh: List<String>,
) {
    public fun localizedTitle(lang: AppLanguage): String =
        if (lang == AppLanguage.ZH_HANS) titleZh else titleEn

    public fun localizedHighlights(lang: AppLanguage): List<String> =
        if (lang == AppLanguage.ZH_HANS) highlightsZh else highlightsEn
}

/**
 * Offline bundled release notes and core capabilities shown on the "Features & What's New" screen.
 */
public object PocketIonFeatureCatalog {
    public val latestReleases: List<AppReleaseEntry> = listOf(
        AppReleaseEntry(
            version = "0.0.1",
            date = "2026-12",
            titleEn = "What's New in PocketIon 0.0.1",
            titleZh = "PocketIon 0.0.1 主要更新",
            highlightsEn = listOf(
                "One-tap QR pairing for Antigravity on your computer and in Cloud via Remote Control.",
                "Native iOS Liquid Glass & Android Material 3 experience with Obsidian Dark and Ion Porcelain Light themes.",
                "Live Activities, Dynamic Island, Android Live Updates, and Apple Watch glanceable run tracking.",
                "New About PocketIon screen with Rate PocketIon, Features & What's New, and channel-aware Update Check.",
            ),
            highlightsZh = listOf(
                "支持扫码一键连接电脑上的 Antigravity 与云端。",
                "原生 iOS Liquid Glass 与 Android Material 3 体验，支持黑曜石深色与青瓷浅色主题。",
                "支持灵动岛、锁屏实时活动、Android 实时进度通知与 Apple Watch 腕上进度同步。",
                "全新「关于 PocketIon」页面，支持去评分、功能介绍与分渠道版本更新检测。",
            ),
        ),
    )

    public val coreCapabilities: List<AppFeatureHighlight> = listOf(
        AppFeatureHighlight(
            id = "remote-pairing",
            iconKey = "pairing",
            titleEn = "One-Tap Remote Pairing",
            titleZh = "扫码一键远程配对",
            descriptionEn = "Pair with Antigravity on your computer or in Cloud over Wi-Fi and 5G, with no scripts to install.",
            descriptionZh = "跨 Wi-Fi 与 5G 连接电脑上的 Antigravity 与云端，无需安装脚本。",
        ),
        AppFeatureHighlight(
            id = "live-chat-approval",
            iconKey = "chat",
            titleEn = "Live Conversations & One-Tap Approvals",
            titleZh = "实时对话与一键命令审批",
            descriptionEn = "Stream agent steps, switch models and thinking effort, and safely approve or deny commands.",
            descriptionZh = "实时查看 Agent 的思考过程，随时切换模型与推理强度，安全批准或拒绝终端命令。",
        ),
        AppFeatureHighlight(
            id = "live-progress",
            iconKey = "live_activity",
            titleEn = "Dynamic Island, Live Updates & Watch",
            titleZh = "灵动岛 / 实时通知与手表",
            descriptionEn = "Follow background agent runs right from the Lock Screen, Dynamic Island, or Apple Watch.",
            descriptionZh = "在锁屏、灵动岛、Android 实时进度通知或 Apple Watch 上随时掌握后台任务状态。",
        ),
        AppFeatureHighlight(
            id = "plan-and-diff",
            iconKey = "diff",
            titleEn = "Plan & Line-Level Diff Review",
            titleZh = "实施计划与逐行 Diff 审阅",
            descriptionEn = "Inspect implementation plans, browse changed files with sticky headers, and post inline comments.",
            descriptionZh = "审阅实施计划、浏览全部变更文件与高亮 Diff，并支持提交行级评审意见。",
        ),
        AppFeatureHighlight(
            id = "automations-skills",
            iconKey = "automations",
            titleEn = "Automations, Rules & Skills",
            titleZh = "定时自动化与规则技能管理",
            descriptionEn = "Manage scheduled Automations, slash actions, and global or project-level rules on mobile.",
            descriptionZh = "移动端查看并触发定时自动化任务，统一管理斜杠命令、全局与项目级规则技能。",
        ),
    )
}

public enum class OpenSourceLicensePlatform(public val rawValue: String) {
    ALL("all"),
    IOS("ios"),
    ANDROID("android"),
    ;

    public fun includes(target: OpenSourceLicensePlatform): Boolean =
        this == ALL || target == ALL || this == target
}

public enum class OpenSourceLicenseCategory(
    public val rawValue: String,
    public val titleEn: String,
    public val titleZh: String,
) {
    CORE_AND_NETWORKING(
        rawValue = "core_and_networking",
        titleEn = "Core & Networking",
        titleZh = "核心框架与网络",
    ),
    UI_AND_VISUALS(
        rawValue = "ui_and_visuals",
        titleEn = "UI, Diagrams & Icons",
        titleZh = "界面、图表与图标",
    ),
    PLATFORM_AND_SECURITY(
        rawValue = "platform_and_security",
        titleEn = "Platform & Security",
        titleZh = "平台能力与安全",
    ),
    PROJECT(
        rawValue = "project",
        titleEn = "Project",
        titleZh = "本项目",
    ),
    ;

    public fun localizedTitle(lang: AppLanguage): String =
        if (lang == AppLanguage.ZH_HANS) titleZh else titleEn
}

public enum class OpenSourceLicenseKind(
    public val spdxId: String,
    public val shortLabel: String,
) {
    MIT(spdxId = "MIT", shortLabel = "MIT"),
    APACHE_2_0(spdxId = "Apache-2.0", shortLabel = "Apache 2.0"),
    APACHE_2_0_OR_MPL_2_0(spdxId = "Apache-2.0 OR MPL-2.0", shortLabel = "Apache 2.0"),
    GOOGLE_APIS_TOS(spdxId = "Google-APIs-ToS", shortLabel = "Google SDK ToS"),
    ;

    public fun fullText(copyrightHolder: String): String = when (this) {
        MIT -> "MIT License\n\n$copyrightHolder\n\n${PocketIonLicenseCatalog.MIT_LICENSE_BODY}"
        APACHE_2_0 -> "$copyrightHolder\n\n${PocketIonLicenseCatalog.APACHE_2_0_LICENSE_TEXT}"
        APACHE_2_0_OR_MPL_2_0 ->
            "$copyrightHolder\n\n" +
                "Dual-licensed under the Apache License 2.0 and Mozilla Public License 2.0.\n" +
                "PocketIon distributes this component under the terms of the Apache License 2.0.\n\n" +
                PocketIonLicenseCatalog.APACHE_2_0_LICENSE_TEXT
        GOOGLE_APIS_TOS -> "$copyrightHolder\n\n${PocketIonLicenseCatalog.GOOGLE_APIS_TOS_NOTICE}"
    }
}

public data class OpenSourceLicenseNotice(
    val id: String,
    val name: String,
    val version: String? = null,
    val category: OpenSourceLicenseCategory,
    val platform: OpenSourceLicensePlatform,
    val licenseKind: OpenSourceLicenseKind,
    val copyrightHolder: String,
    val summaryEn: String,
    val summaryZh: String,
    val homepageUrl: String,
    val iconKey: String,
    val bundledNoticesEn: String? = null,
    val bundledNoticesZh: String? = null,
) {
    public fun localizedSummary(lang: AppLanguage): String =
        if (lang == AppLanguage.ZH_HANS) summaryZh else summaryEn

    public fun localizedBundledNotices(lang: AppLanguage): String? =
        if (lang == AppLanguage.ZH_HANS) bundledNoticesZh else bundledNoticesEn

    public fun fullLicenseText(): String = licenseKind.fullText(copyrightHolder)
}

public data class OpenSourceLicenseSection(
    val category: OpenSourceLicenseCategory,
    val notices: List<OpenSourceLicenseNotice>,
)

/**
 * Single source of truth for all shipped open-source and platform SDK attributions across iOS and Android.
 * Kept in sync with `gradle/libs.versions.toml`, `assets/vendor/mermaid.min.js`, and repository `NOTICE`.
 */
public object PocketIonLicenseCatalog {
    public val allNotices: List<OpenSourceLicenseNotice> = listOf(
        // 1. Core & Networking
        OpenSourceLicenseNotice(
            id = "kotlin-multiplatform",
            name = "Kotlin & Kotlin Multiplatform",
            version = "2.1.21",
            category = OpenSourceLicenseCategory.CORE_AND_NETWORKING,
            platform = OpenSourceLicensePlatform.ALL,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © JetBrains s.r.o. and Kotlin Programming Language contributors",
            summaryEn = "Cross-platform shared domain and protocol runtime",
            summaryZh = "跨平台共享领域模型与协议核心运行时",
            homepageUrl = "https://github.com/JetBrains/kotlin",
            iconKey = "core",
        ),
        OpenSourceLicenseNotice(
            id = "kotlinx-coroutines",
            name = "kotlinx.coroutines",
            version = "1.10.2",
            category = OpenSourceLicenseCategory.CORE_AND_NETWORKING,
            platform = OpenSourceLicensePlatform.ALL,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © JetBrains s.r.o.",
            summaryEn = "Structured concurrency and reactive state streams",
            summaryZh = "结构化并发与响应式状态流引擎",
            homepageUrl = "https://github.com/Kotlin/kotlinx.coroutines",
            iconKey = "async",
        ),
        OpenSourceLicenseNotice(
            id = "kotlinx-serialization",
            name = "kotlinx.serialization",
            version = "1.8.1",
            category = OpenSourceLicenseCategory.CORE_AND_NETWORKING,
            platform = OpenSourceLicensePlatform.ALL,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © JetBrains s.r.o.",
            summaryEn = "Multiplatform JSON and wire-protocol serialization",
            summaryZh = "多平台 JSON 与通信协议序列化",
            homepageUrl = "https://github.com/Kotlin/kotlinx.serialization",
            iconKey = "serialization",
        ),
        OpenSourceLicenseNotice(
            id = "ktor-client",
            name = "Ktor Client",
            version = "3.1.3",
            category = OpenSourceLicenseCategory.CORE_AND_NETWORKING,
            platform = OpenSourceLicensePlatform.ALL,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © JetBrains s.r.o.",
            summaryEn = "Async HTTP and streaming Connect-RPC client (Darwin / OkHttp engines)",
            summaryZh = "异步 HTTP 与 Connect-RPC 流式客户端（Darwin / OkHttp 引擎）",
            homepageUrl = "https://github.com/ktorio/ktor",
            iconKey = "network",
        ),
        OpenSourceLicenseNotice(
            id = "okio",
            name = "Okio",
            version = "3.10.2",
            category = OpenSourceLicenseCategory.CORE_AND_NETWORKING,
            platform = OpenSourceLicensePlatform.ALL,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © Square, Inc.",
            summaryEn = "Multiplatform byte buffers and binary stream framing",
            summaryZh = "多平台二进制缓冲与流式帧解析",
            homepageUrl = "https://github.com/square/okio",
            iconKey = "io",
        ),
        OpenSourceLicenseNotice(
            id = "skie",
            name = "SKIE",
            version = "0.10.6",
            category = OpenSourceLicenseCategory.CORE_AND_NETWORKING,
            platform = OpenSourceLicensePlatform.IOS,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © Touchlab, Inc.",
            summaryEn = "Swift async/await and enum interop for Kotlin Multiplatform",
            summaryZh = "Kotlin Multiplatform 到 Swift 的异步与枚举桥接",
            homepageUrl = "https://github.com/touchlab/SKIE",
            iconKey = "bridge",
        ),
        OpenSourceLicenseNotice(
            id = "okhttp",
            name = "OkHttp",
            version = null,
            category = OpenSourceLicenseCategory.CORE_AND_NETWORKING,
            platform = OpenSourceLicensePlatform.ANDROID,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © Square, Inc.",
            summaryEn = "HTTP/2 and TLS transport engine bundled with Ktor on Android",
            summaryZh = "Android 端 Ktor 内置的 HTTP/2 与 TLS 网络传输引擎",
            homepageUrl = "https://github.com/square/okhttp",
            iconKey = "network",
        ),
        // 2. UI, Diagrams & Icons
        OpenSourceLicenseNotice(
            id = "material-icon-theme",
            name = "Material Icon Theme",
            version = null,
            category = OpenSourceLicenseCategory.UI_AND_VISUALS,
            platform = OpenSourceLicensePlatform.ALL,
            licenseKind = OpenSourceLicenseKind.MIT,
            copyrightHolder = "Copyright © Philipp Kief & Material Extensions contributors",
            summaryEn = "File-type vector icons for diffs, files and context mentions",
            summaryZh = "文件列表、Diff 与上下文引用矢量图标",
            homepageUrl = "https://github.com/material-extensions/vscode-material-icon-theme",
            iconKey = "icons",
        ),
        OpenSourceLicenseNotice(
            id = "mermaid",
            name = "Mermaid",
            version = "11.4.1",
            category = OpenSourceLicenseCategory.UI_AND_VISUALS,
            platform = OpenSourceLicensePlatform.ALL,
            licenseKind = OpenSourceLicenseKind.MIT,
            copyrightHolder = "Copyright © Knut Sveidqvist & Mermaid contributors",
            summaryEn = "Offline flowchart, sequence and architecture diagram renderer",
            summaryZh = "离线流程图、时序图与架构图渲染引擎",
            homepageUrl = "https://github.com/mermaid-js/mermaid",
            iconKey = "diagram",
            bundledNoticesEn = "The bundled Mermaid 11.4.1 build also embeds permissive open-source sub-packages including D3 (ISC), Dagre, Cytoscape, Marked, Day.js, lodash-es (MIT), Chevrotain (Apache 2.0), DOMPurify (Apache 2.0 / MPL 2.0), and js-yaml (MIT).",
            bundledNoticesZh = "内置的 Mermaid 11.4.1 打包文件同时包含宽松协议子依赖：D3（ISC）、Dagre、Cytoscape、Marked、Day.js、lodash-es（MIT）、Chevrotain（Apache 2.0）、DOMPurify（Apache 2.0 / MPL 2.0）与 js-yaml（MIT）。",
        ),
        OpenSourceLicenseNotice(
            id = "dompurify",
            name = "DOMPurify",
            version = "3.2.1",
            category = OpenSourceLicenseCategory.UI_AND_VISUALS,
            platform = OpenSourceLicensePlatform.ALL,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0_OR_MPL_2_0,
            copyrightHolder = "Copyright © Cure53 and DOMPurify contributors",
            summaryEn = "SVG and HTML sanitization bundled with Mermaid",
            summaryZh = "Mermaid 内置的 SVG 与 HTML 安全净化组件",
            homepageUrl = "https://github.com/cure53/DOMPurify",
            iconKey = "security",
        ),
        OpenSourceLicenseNotice(
            id = "js-yaml",
            name = "js-yaml",
            version = "4.1.0",
            category = OpenSourceLicenseCategory.UI_AND_VISUALS,
            platform = OpenSourceLicensePlatform.ALL,
            licenseKind = OpenSourceLicenseKind.MIT,
            copyrightHolder = "Copyright © Vitaly Puzrin",
            summaryEn = "YAML frontmatter parser bundled with Mermaid",
            summaryZh = "Mermaid 内置的 YAML 配置解析器",
            homepageUrl = "https://github.com/nodeca/js-yaml",
            iconKey = "parser",
        ),
        OpenSourceLicenseNotice(
            id = "jetpack-compose",
            name = "Jetpack Compose & Material 3",
            version = "BOM 2025.10.00",
            category = OpenSourceLicenseCategory.UI_AND_VISUALS,
            platform = OpenSourceLicensePlatform.ANDROID,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © The Android Open Source Project",
            summaryEn = "Declarative Android UI toolkit, Material 3, Adaptive layouts and Material Icons",
            summaryZh = "声明式 Android UI 框架、Material 3、自适应布局与矢量图标库",
            homepageUrl = "https://developer.android.com/jetpack/compose",
            iconKey = "ui",
        ),
        // 3. Platform & Security (Android runtime libraries)
        OpenSourceLicenseNotice(
            id = "androidx-jetpack",
            name = "AndroidX Jetpack Libraries",
            version = null,
            category = OpenSourceLicenseCategory.PLATFORM_AND_SECURITY,
            platform = OpenSourceLicensePlatform.ANDROID,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © The Android Open Source Project",
            summaryEn = "Core 1.17.0, Activity 1.10.1, Lifecycle 2.9.0, Navigation 2.8.9, DataStore 1.1.4 & Glance 1.1.1",
            summaryZh = "Core 1.17.0、Activity 1.10.1、Lifecycle 2.9.0、Navigation 2.8.9、DataStore 1.1.4 与 Glance 1.1.1",
            homepageUrl = "https://developer.android.com/jetpack/androidx",
            iconKey = "platform",
        ),
        OpenSourceLicenseNotice(
            id = "androidx-camerax",
            name = "AndroidX CameraX",
            version = "1.4.2",
            category = OpenSourceLicenseCategory.PLATFORM_AND_SECURITY,
            platform = OpenSourceLicensePlatform.ANDROID,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © The Android Open Source Project",
            summaryEn = "Camera preview and frame capture for pairing by QR code",
            summaryZh = "扫码配对相机预览与图像帧采集",
            homepageUrl = "https://developer.android.com/training/camerax",
            iconKey = "camera",
        ),
        OpenSourceLicenseNotice(
            id = "google-tink",
            name = "Google Tink",
            version = "1.16.0",
            category = OpenSourceLicenseCategory.PLATFORM_AND_SECURITY,
            platform = OpenSourceLicensePlatform.ANDROID,
            licenseKind = OpenSourceLicenseKind.APACHE_2_0,
            copyrightHolder = "Copyright © Google LLC",
            summaryEn = "AEAD cryptographic library for encrypted local credential storage",
            summaryZh = "本地凭据与令牌的 AEAD 加密存储库",
            homepageUrl = "https://github.com/tink-crypto/tink-java",
            iconKey = "crypto",
        ),
        OpenSourceLicenseNotice(
            id = "mlkit-barcode-scanning",
            name = "ML Kit Barcode Scanning",
            version = "17.3.0",
            category = OpenSourceLicenseCategory.PLATFORM_AND_SECURITY,
            platform = OpenSourceLicensePlatform.ANDROID,
            licenseKind = OpenSourceLicenseKind.GOOGLE_APIS_TOS,
            copyrightHolder = "Copyright © Google LLC",
            summaryEn = "On-device QR code recognition for pairing a computer",
            summaryZh = "端侧二维码识别，用于快速配对电脑",
            homepageUrl = "https://developers.google.com/ml-kit/vision/barcode-scanning",
            iconKey = "qr",
        ),
        // 4. Project
        OpenSourceLicenseNotice(
            id = "pocketion",
            name = PocketIonAppMetadata.DISPLAY_NAME,
            version = null,
            category = OpenSourceLicenseCategory.PROJECT,
            platform = OpenSourceLicensePlatform.ALL,
            licenseKind = OpenSourceLicenseKind.MIT,
            copyrightHolder = PocketIonAppMetadata.COPYRIGHT_NOTICE,
            summaryEn = "Independent open-source companion client · ${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}",
            summaryZh = "独立开源移动伴侣客户端 · ${PocketIonAppMetadata.GITHUB_OWNER}/${PocketIonAppMetadata.GITHUB_REPO}",
            homepageUrl = PocketIonAppMetadata.GITHUB_REPO_URL,
            iconKey = "project",
        ),
    )

    public fun noticesFor(platform: OpenSourceLicensePlatform): List<OpenSourceLicenseNotice> =
        allNotices.filter { it.platform.includes(platform) }

    public fun sectionsFor(platform: OpenSourceLicensePlatform): List<OpenSourceLicenseSection> {
        val visible = noticesFor(platform)
        return OpenSourceLicenseCategory.entries.mapNotNull { category ->
            val items = visible.filter { it.category == category }
            if (items.isEmpty()) null else OpenSourceLicenseSection(category = category, notices = items)
        }
    }

    public fun summarySubtitle(platform: OpenSourceLicensePlatform, lang: AppLanguage): String {
        val count = noticesFor(platform).size
        return if (lang == AppLanguage.ZH_HANS) {
            "$count 项开源许可与致谢（MIT · Apache 2.0 等）"
        } else {
            "$count open-source notices (MIT · Apache 2.0)"
        }
    }

    public const val MIT_LICENSE_BODY: String =
        "Permission is hereby granted, free of charge, to any person obtaining a copy " +
            "of this software and associated documentation files (the \"Software\"), to deal " +
            "in the Software without restriction, including without limitation the rights " +
            "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell " +
            "copies of the Software, and to permit persons to whom the Software is " +
            "furnished to do so, subject to the following conditions:\n\n" +
            "The above copyright notice and this permission notice shall be included in all " +
            "copies or substantial portions of the Software.\n\n" +
            "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR " +
            "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, " +
            "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE " +
            "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER " +
            "LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, " +
            "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE " +
            "SOFTWARE."

    public const val APACHE_2_0_LICENSE_TEXT: String =
        "Apache License\n" +
            "Version 2.0, January 2004\n" +
            "http://www.apache.org/licenses/\n\n" +
            "TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION\n\n" +
            "1. Definitions.\n" +
            "\"License\" shall mean the terms and conditions for use, reproduction, and distribution as defined by Sections 1 through 9 of this document.\n" +
            "\"Licensor\" shall mean the copyright owner or entity authorized by the copyright owner that is granting the License.\n" +
            "\"Legal Entity\" shall mean the union of the acting entity and all other entities that control, are controlled by, or are under common control with that entity.\n" +
            "\"You\" (or \"Your\") shall mean an individual or Legal Entity exercising permissions granted by this License.\n" +
            "\"Source\" form shall mean the preferred form for making modifications, including but not limited to software source code, documentation source, and configuration files.\n" +
            "\"Object\" form shall mean any form resulting from mechanical transformation or translation of a Source form, including but not limited to compiled object code, generated documentation, and conversions to other media types.\n" +
            "\"Work\" shall mean the work of authorship, whether in Source or Object form, made available under the License.\n" +
            "\"Derivative Works\" shall mean any work, whether in Source or Object form, that is based on (or derived from) the Work and for which the editorial revisions, annotations, elaborations, or other modifications represent, as a whole, an original work of authorship.\n" +
            "\"Contribution\" shall mean any work of authorship intentionally submitted to Licensor for inclusion in the Work by the copyright owner or authorized representative.\n" +
            "\"Contributor\" shall mean Licensor and any individual or Legal Entity on behalf of whom a Contribution has been received by Licensor and subsequently incorporated within the Work.\n\n" +
            "2. Grant of Copyright License. Subject to the terms and conditions of this License, each Contributor hereby grants to You a perpetual, worldwide, non-exclusive, no-charge, royalty-free, irrevocable copyright license to reproduce, prepare Derivative Works of, publicly display, publicly perform, sublicense, and distribute the Work and such Derivative Works in Source or Object form.\n\n" +
            "3. Grant of Patent License. Subject to the terms and conditions of this License, each Contributor hereby grants to You a perpetual, worldwide, non-exclusive, no-charge, royalty-free, irrevocable (except as stated in this section) patent license to make, have made, use, offer to sell, sell, import, and otherwise transfer the Work.\n\n" +
            "4. Redistribution. You may reproduce and distribute copies of the Work or Derivative Works thereof in any medium, with or without modifications, and in Source or Object form, provided that You meet the following conditions:\n" +
            "(a) You must give any other recipients of the Work or Derivative Works a copy of this License; and\n" +
            "(b) You must cause any modified files to carry prominent notices stating that You changed the files; and\n" +
            "(c) You must retain, in the Source form of any Derivative Works that You distribute, all copyright, patent, trademark, and attribution notices from the Source form of the Work; and\n" +
            "(d) If the Work includes a \"NOTICE\" text file as part of its distribution, then any Derivative Works that You distribute must include a readable copy of the attribution notices contained within such NOTICE file.\n\n" +
            "5. Submission of Contributions. Unless You explicitly state otherwise, any Contribution intentionally submitted for inclusion in the Work by You to the Licensor shall be under the terms and conditions of this License, without any additional terms or conditions.\n\n" +
            "6. Trademarks. This License does not grant permission to use the trade names, trademarks, service marks, or product names of the Licensor, except as required for reasonable and customary use in describing the origin of the Work.\n\n" +
            "7. Disclaimer of Warranty. Unless required by applicable law or agreed to in writing, Licensor provides the Work (and each Contributor provides its Contributions) on an \"AS IS\" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied, including, without limitation, any warranties or conditions of TITLE, NON-INFRINGEMENT, MERCHANTABILITY, or FITNESS FOR A PARTICULAR PURPOSE.\n\n" +
            "8. Limitation of Liability. In no event and under no legal theory, whether in tort (including negligence), contract, or otherwise, unless required by applicable law, shall any Contributor be liable to You for damages, including any direct, indirect, special, incidental, or consequential damages of any character arising as a result of this License or out of the use or inability to use the Work.\n\n" +
            "9. Accepting Warranty or Additional Liability. While redistributing the Work or Derivative Works thereof, You may choose to offer, and charge a fee for, acceptance of support, warranty, indemnity, or other liability obligations consistent with this License."

    public const val GOOGLE_APIS_TOS_NOTICE: String =
        "ML Kit Barcode Scanning SDK is provided by Google LLC under the Google APIs Terms of Service " +
            "and ML Kit Terms of Service (https://developers.google.com/ml-kit/terms). " +
            "On-device barcode scanning processes camera frames locally on the device."
}

/**
 * Pure Kotlin SemVer comparator supporting release tags like `v0.1.0`, `release-ios-v0.2.0`,
 * and prerelease precedence (`0.1.0-beta.1 < 0.1.0`).
 */
public object SemanticVersionComparator {
    private data class ParsedVersion(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val preRelease: List<String>,
    )

    public fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withoutBuild = trimmed.substringBefore('+').trim()
        val lower = withoutBuild.lowercase()
        val stripped = when {
            lower.startsWith("release-ios-v") -> withoutBuild.substring("release-ios-v".length)
            lower.startsWith("release-android-v") -> withoutBuild.substring("release-android-v".length)
            lower.startsWith("release-v") -> withoutBuild.substring("release-v".length)
            lower.startsWith("v") && withoutBuild.length > 1 && withoutBuild[1].isDigit() -> withoutBuild.substring(1)
            else -> withoutBuild
        }
        return stripped.trim()
    }

    public fun compare(lhs: String, rhs: String): Int {
        val left = parse(lhs) ?: return 0
        val right = parse(rhs) ?: return 0
        if (left.major != right.major) return left.major.compareTo(right.major)
        if (left.minor != right.minor) return left.minor.compareTo(right.minor)
        if (left.patch != right.patch) return left.patch.compareTo(right.patch)

        val leftPre = left.preRelease
        val rightPre = right.preRelease
        if (leftPre.isEmpty() && rightPre.isEmpty()) return 0
        if (leftPre.isEmpty()) return 1 // Stable > prerelease
        if (rightPre.isEmpty()) return -1 // Prerelease < stable

        val maxLen = maxOf(leftPre.size, rightPre.size)
        for (i in 0 until maxLen) {
            if (i >= leftPre.size) return -1
            if (i >= rightPre.size) return 1
            val a = leftPre[i]
            val b = rightPre[i]
            val aNum = a.toIntOrNull()
            val bNum = b.toIntOrNull()
            val cmp = when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1 // Numeric identifiers have lower precedence than non-numeric
                bNum != null -> 1
                else -> a.compareTo(b, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    public fun isNewer(candidate: String, current: String): Boolean =
        compare(candidate, current) > 0

    private fun parse(raw: String): ParsedVersion? {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) return null
        val corePart = normalized.substringBefore('-')
        val prePart = normalized.substringAfter('-', missingDelimiterValue = "")
        val nums = corePart.split('.').mapNotNull { it.toIntOrNull() }
        if (nums.isEmpty()) return null
        return ParsedVersion(
            major = nums.getOrElse(0) { 0 },
            minor = nums.getOrElse(1) { 0 },
            patch = nums.getOrElse(2) { 0 },
            preRelease = if (prePart.isBlank()) emptyList() else prePart.split('.').filter { it.isNotBlank() },
        )
    }
}
