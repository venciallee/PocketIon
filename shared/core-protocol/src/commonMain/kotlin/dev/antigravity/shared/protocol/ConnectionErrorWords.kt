package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.PairingScan
import dev.antigravity.shared.model.UeWords

/**
 * Why there is no connection, for the screen. The note that connecting writes down is English, is compared by the app,
 * and carries codes and whole links.
 *
 * Swift twin: `AntigravitySessionStore.connectionErrorReason`.
 */
public object ConnectionErrorWords {
    private val foreignCode = Regex("""^Invalid (endpoint( URL)?|Remote Control link):""")
    private val signInMissing = Regex("""required to pair via cloud relay|missing google session""", RegexOption.IGNORE_CASE)
    private val refused = Regex("""\b(401|403)\b|unauthorized|authentication rejected""", RegexOption.IGNORE_CASE)
    private val offline = Regex("""not registered|unregistered|tunnel|offline|no online|no reachable""", RegexOption.IGNORE_CASE)
    private val relayIsDown = Regex("""\b(502|503)\b""")
    private val noAnswer = Regex(
        """time[d-]?\s?out|\b504\b|not responding|connect|resolve|unreachable|network|socket|reset|refused|closed""",
        RegexOption.IGNORE_CASE,
    )

    /** For a computer that is paired, and that is tried again by itself. */
    public fun reason(
        note: String?,
        isDeviceNetworkReachable: Boolean,
        requiresCloudSignIn: Boolean,
        language: AppLanguage,
    ): String {
        val said = note.orEmpty()
        return when {
            foreignCode.containsMatchIn(said) -> PairingScan.Notice.FOREIGN_CODE.text(language)
            "Cloud state sync failed" in said -> UeWords.couldnt(language.t("refresh Cloud", "刷新云端"), language)
            else -> ConnectionPowerPolicy.formatConciseOfflineReason(
                isDeviceNetworkReachable = isDeviceNetworkReachable,
                requiresCloudSignIn = requiresCloudSignIn,
                errorText = note,
                isChinese = language.isChinese,
            )
        }
    }

    /** What connecting writes down for [error]: the note the other functions read. */
    public fun note(error: Throwable): String = when (error) {
        is AntigravityRpcError.Unauthorized ->
            error.detail.ifBlank { "Authentication rejected (401/403). Please re-authenticate." }
        is AntigravityRpcError.HttpError -> ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        else -> error.message ?: "Connection failed"
    }

    /** The link or the code isn't one of ours: trying it again changes nothing. */
    public fun isForeignCode(note: String?): Boolean = foreignCode.containsMatchIn(note.orEmpty())

    /** For a first pairing that failed. Nothing tries it again, so it never speaks of a retry that is under way. */
    public fun pairing(note: String?, computer: String?, isDeviceNetworkReachable: Boolean, language: AppLanguage): String {
        val said = note.orEmpty()
        if (foreignCode.containsMatchIn(said)) return PairingScan.Notice.FOREIGN_CODE.text(language)
        if (isSignInMissing(note)) return UeWords.signInToConnect(language)
        val why = when {
            !isDeviceNetworkReachable -> UeWords.noInternet(language)
            refused.containsMatchIn(said) -> UeWords.pairingRefused(language)
            offline.containsMatchIn(said) -> UeWords.pairingOffline(language)
            relayIsDown.containsMatchIn(said) -> UeWords.relayUnavailable(language)
            noAnswer.containsMatchIn(said) -> UeWords.pairingNoAnswer(language)
            else -> null
        }
        val what = ComputerWords.fill(UeWords.couldntConnectTo(ComputerWords.PLACE, language), computer, language)
        return if (why == null) what else "$what · $why"
    }

    /** [pairing] for a toast: it has two lines, and a Retry of its own. */
    public fun pairingInToast(
        note: String?,
        address: String?,
        isDeviceNetworkReachable: Boolean,
        language: AppLanguage,
    ): String {
        val said = pairing(note, address, isDeviceNetworkReachable, language)
        if (address == null || UeWords.pairingNoAnswer(language) !in said) return said
        return UeWords.didntAnswer(address, language)
    }

    /** Nobody has signed in to Google on this phone yet, which is something else than a sign-in that ran out. */
    public fun isSignInMissing(note: String?): Boolean = signInMissing.containsMatchIn(note.orEmpty())
}
