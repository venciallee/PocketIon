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
                "One-tap QR pairing for Antigravity Desktop & Cloud over Official Cloud Relay or Direct LAN.",
                "Native iOS Liquid Glass & Android Material 3 experience with Obsidian Dark and Ion Porcelain Light themes.",
                "Live Activities, Dynamic Island, Android Live Updates, and Apple Watch glanceable run tracking.",
                "New About PocketIon screen with Rate PocketIon, Features & What's New, and channel-aware Update Check.",
            ),
            highlightsZh = listOf(
                "支持扫码一键连接 Antigravity 桌面端与云端主机（官方云端中继 / 局域网直连）。",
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
            descriptionEn = "Pair with Antigravity Desktop or Cloud across Wi-Fi and 5G with zero desktop scripts.",
            descriptionZh = "跨 Wi-Fi 与 5G 连接 Antigravity 桌面与云端实例，无需额外桌面脚本配置。",
        ),
        AppFeatureHighlight(
            id = "live-chat-approval",
            iconKey = "chat",
            titleEn = "Live Chat & One-Tap Approvals",
            titleZh = "实时对话与一键命令审批",
            descriptionEn = "Stream agent steps, switch models and thinking effort, and safely approve or deny commands.",
            descriptionZh = "实时查看代理思考流，随时切换模型与推理强度，安全审批或拒绝终端命令。",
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
            descriptionEn = "Manage scheduled Automations, slash actions, and global or workspace-level rules on mobile.",
            descriptionZh = "移动端查看并触发定时自动化任务，统一管理斜杠命令、全局与项目级规则技能。",
        ),
    )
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
