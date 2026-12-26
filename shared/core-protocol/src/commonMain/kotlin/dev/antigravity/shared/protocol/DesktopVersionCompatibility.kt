package dev.antigravity.shared.protocol

/**
 * Declares the minimum Desktop Antigravity version floor required by this PocketIon build.
 *
 * Newer desktop releases are treated as compatible unless a real runtime protocol error occurs.
 */
public data class DesktopCompatibilityRange(
    val minSupportedDesktopVersion: String = "2.34.0",
) {
    public companion object {
        public val CURRENT: DesktopCompatibilityRange = DesktopCompatibilityRange()
    }
}

/**
 * Trailing status indicator for `Settings › System › Versions` (UE `v2-ds-settings-3`).
 */
public enum class DesktopVersionSettingsStatus {
    COMPATIBLE,
    UPDATE_PC,
    UPDATE_APP,
    CHECK_VERSIONS,
}

/**
 * Bidirectional PC <-> Mobile version compatibility guidance.
 *
 * Product invariant: PocketIon NEVER hard-locks or blocks the user based on version numbers alone.
 * Chat and approvals remain usable; version hints are dismissible and protocol errors surface inline
 * on the failed action.
 */
public sealed class DesktopCompatibilityAction {
    public data object Compatible : DesktopCompatibilityAction()

    public data class RecommendDesktopUpgrade(
        val serverVersion: String?,
        val missingCapabilities: List<HostCapability>,
    ) : DesktopCompatibilityAction()

    public data class RequireDesktopUpgrade(
        val serverVersion: String,
        val minRequiredVersion: String,
    ) : DesktopCompatibilityAction()

    public data class RecommendMobileUpgrade(
        val serverVersion: String?,
        val latestAppVersion: String?,
        val triggerError: String,
    ) : DesktopCompatibilityAction()

    public data class VerifyBothSides(
        val serverVersion: String?,
        val errorSummary: String,
    ) : DesktopCompatibilityAction()
}

public data class DesktopCompatibilityAssessment(
    val action: DesktopCompatibilityAction,
    val isBlocking: Boolean = false,
    val serverVersion: String?,
    val range: DesktopCompatibilityRange = DesktopCompatibilityRange.CURRENT,
    val dismissKey: String? = null,
    val activeProtocolError: String? = null,
) {
    /** An offline computer gets no version prompt, but Settings still compares the version it last reported. */
    public val settingsStatus: DesktopVersionSettingsStatus
        get() = when (action) {
            is DesktopCompatibilityAction.Compatible ->
                DesktopVersionCompatibilityEvaluator.settingsStatusOf(serverVersion, range)
            is DesktopCompatibilityAction.RecommendDesktopUpgrade,
            is DesktopCompatibilityAction.RequireDesktopUpgrade,
            -> DesktopVersionSettingsStatus.UPDATE_PC
            is DesktopCompatibilityAction.RecommendMobileUpgrade ->
                DesktopVersionSettingsStatus.UPDATE_APP
            is DesktopCompatibilityAction.VerifyBothSides ->
                DesktopVersionSettingsStatus.CHECK_VERSIONS
        }
}

public object DesktopVersionCompatibilityEvaluator {

    private val semverRegex = Regex("""(\d+)\.(\d+)\.(\d+)""")

    private fun parseSemVer(raw: String?): Triple<Int, Int, Int>? {
        if (raw.isNullOrBlank()) return null
        val match = semverRegex.find(raw) ?: return null
        return Triple(
            match.groupValues[1].toIntOrNull() ?: return null,
            match.groupValues[2].toIntOrNull() ?: return null,
            match.groupValues[3].toIntOrNull() ?: return null,
        )
    }

    private fun compareSemVer(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>): Int {
        if (a.first != b.first) return a.first.compareTo(b.first)
        if (a.second != b.second) return a.second.compareTo(b.second)
        return a.third.compareTo(b.third)
    }

    public fun normalizeVersion(raw: String?): String? {
        val parsed = parseSemVer(raw) ?: return null
        return "${parsed.first}.${parsed.second}.${parsed.third}"
    }

    internal fun settingsStatusOf(
        serverVersion: String?,
        range: DesktopCompatibilityRange,
    ): DesktopVersionSettingsStatus {
        val version = parseSemVer(serverVersion) ?: return DesktopVersionSettingsStatus.CHECK_VERSIONS
        val oldest = parseSemVer(range.minSupportedDesktopVersion)
        return when {
            oldest != null && compareSemVer(version, oldest) < 0 -> DesktopVersionSettingsStatus.UPDATE_PC
            else -> DesktopVersionSettingsStatus.COMPATIBLE
        }
    }

    public fun evaluate(
        serverVersion: String?,
        isHostOffline: Boolean = false,
        missingCapabilities: List<HostCapability> = emptyList(),
        recentProtocolError: String? = null,
        hasAppUpdateAvailable: Boolean = false,
        latestAppVersion: String? = null,
        range: DesktopCompatibilityRange = DesktopCompatibilityRange.CURRENT,
    ): DesktopCompatibilityAssessment {
        val normalizedVersion = normalizeVersion(serverVersion)
        if (isHostOffline) {
            return DesktopCompatibilityAssessment(
                action = DesktopCompatibilityAction.Compatible,
                isBlocking = false,
                serverVersion = normalizedVersion,
                range = range,
                dismissKey = null,
            )
        }

        val effectiveError = recentProtocolError?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedLatestApp = latestAppVersion?.trim()?.takeIf { it.isNotEmpty() }
        val parsedServer = parseSemVer(normalizedVersion)
        val minVer = parseSemVer(range.minSupportedDesktopVersion)

        if (normalizedVersion != null && parsedServer != null) {
            if (minVer != null && compareSemVer(parsedServer, minVer) < 0) {
                return DesktopCompatibilityAssessment(
                    action = DesktopCompatibilityAction.RequireDesktopUpgrade(
                        serverVersion = normalizedVersion,
                        minRequiredVersion = range.minSupportedDesktopVersion,
                    ),
                    isBlocking = false,
                    serverVersion = normalizedVersion,
                    range = range,
                    dismissKey = "pc-old:$normalizedVersion:${range.minSupportedDesktopVersion}",
                    activeProtocolError = effectiveError,
                )
            }
            if (effectiveError != null) {
                if (hasAppUpdateAvailable) {
                    return DesktopCompatibilityAssessment(
                        action = DesktopCompatibilityAction.RecommendMobileUpgrade(
                            serverVersion = normalizedVersion,
                            latestAppVersion = normalizedLatestApp,
                            triggerError = effectiveError,
                        ),
                        isBlocking = false,
                        serverVersion = normalizedVersion,
                        range = range,
                        dismissKey = "mobile-upgrade:$normalizedVersion:${normalizedLatestApp ?: "update"}",
                        activeProtocolError = effectiveError,
                    )
                }
                return DesktopCompatibilityAssessment(
                    action = DesktopCompatibilityAction.VerifyBothSides(
                        serverVersion = normalizedVersion,
                        errorSummary = effectiveError,
                    ),
                    isBlocking = false,
                    serverVersion = normalizedVersion,
                    range = range,
                    dismissKey = "verify-both:$normalizedVersion",
                    activeProtocolError = effectiveError,
                )
            }
            if (missingCapabilities.isNotEmpty()) {
                return DesktopCompatibilityAssessment(
                    action = DesktopCompatibilityAction.RecommendDesktopUpgrade(
                        serverVersion = normalizedVersion,
                        missingCapabilities = missingCapabilities,
                    ),
                    isBlocking = false,
                    serverVersion = normalizedVersion,
                    range = range,
                    dismissKey = "pc-upgrade:$normalizedVersion:${missingCapabilities.map { it.name }.sorted().joinToString(",")}",
                )
            }
            return DesktopCompatibilityAssessment(
                action = DesktopCompatibilityAction.Compatible,
                isBlocking = false,
                serverVersion = normalizedVersion,
                range = range,
            )
        }

        if (effectiveError != null) {
            if (hasAppUpdateAvailable) {
                return DesktopCompatibilityAssessment(
                    action = DesktopCompatibilityAction.RecommendMobileUpgrade(
                        serverVersion = normalizedVersion,
                        latestAppVersion = normalizedLatestApp,
                        triggerError = effectiveError,
                    ),
                    isBlocking = false,
                    serverVersion = normalizedVersion,
                    range = range,
                    dismissKey = "mobile-upgrade:unknown:${normalizedLatestApp ?: "update"}",
                    activeProtocolError = effectiveError,
                )
            }
            return DesktopCompatibilityAssessment(
                action = DesktopCompatibilityAction.VerifyBothSides(
                    serverVersion = normalizedVersion,
                    errorSummary = effectiveError,
                ),
                isBlocking = false,
                serverVersion = normalizedVersion,
                range = range,
                dismissKey = "verify-both:unknown",
                activeProtocolError = effectiveError,
            )
        }
        if (missingCapabilities.isNotEmpty()) {
            return DesktopCompatibilityAssessment(
                action = DesktopCompatibilityAction.RecommendDesktopUpgrade(
                    serverVersion = normalizedVersion,
                    missingCapabilities = missingCapabilities,
                ),
                isBlocking = false,
                serverVersion = normalizedVersion,
                range = range,
                dismissKey = "pc-upgrade:unknown:${missingCapabilities.map { it.name }.sorted().joinToString(",")}",
            )
        }
        return DesktopCompatibilityAssessment(
            action = DesktopCompatibilityAction.Compatible,
            isBlocking = false,
            serverVersion = normalizedVersion,
            range = range,
        )
    }

    public fun shouldPresent(
        assessment: DesktopCompatibilityAssessment,
        dismissedKeys: Set<String>,
    ): Boolean = when (assessment.action) {
        is DesktopCompatibilityAction.Compatible -> false
        is DesktopCompatibilityAction.RecommendMobileUpgrade ->
            assessment.dismissKey?.let { it !in dismissedKeys } ?: true
        is DesktopCompatibilityAction.RequireDesktopUpgrade -> {
            if (assessment.activeProtocolError != null) true
            else assessment.dismissKey?.let { it !in dismissedKeys } ?: true
        }
        is DesktopCompatibilityAction.RecommendDesktopUpgrade,
        is DesktopCompatibilityAction.VerifyBothSides,
        -> assessment.dismissKey?.let { it !in dismissedKeys } ?: true
    }
}
