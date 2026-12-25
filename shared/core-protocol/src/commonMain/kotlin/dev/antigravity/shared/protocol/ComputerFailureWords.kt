package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords

/**
 * Why a computer didn't do what it was asked, in a sentence for the screen: who, what happened, and what helps.
 * Never a status code. What the computer itself said is passed on as it is, and a refusal is always called one.
 *
 * Swift twin: `PocketIonComputerFailureWords`.
 */
public object ComputerFailureWords {
    /** [computer] is its name, or `null` when it isn't certain which one was asked. */
    public fun sentence(
        error: Throwable,
        computer: String?,
        language: AppLanguage,
        isCloudRelay: Boolean = false,
    ): String = when (error) {
        is AntigravityRpcError.Unauthorized -> if (isCloudRelay) signInExpired(language) else refusedThisDevice(computer, language)
        is AntigravityRpcError.InvalidEndpoint -> cantBeReached(computer, language)
        is AntigravityRpcError.DecodingError -> ComputerWords.fill(
            language.t("{name} sent a reply this app can’t read", "{name} 返回了无法识别的内容"),
            computer,
            language,
        )
        is AntigravityRpcError.InteractionRejected -> error.detail.trim().ifEmpty {
            ComputerWords.fill(language.t("{name} refused this action", "{name} 拒绝了该操作"), computer, language)
        }
        is AntigravityRpcError.HttpError -> httpSentence(error, computer, language)
        else -> transportSentence(error, computer, language)
    }

    /** What the computer said about a failure, without the code around it. `null` when it only sent a code. */
    public fun computersOwnWords(error: Throwable): String? {
        val said = when (error) {
            is AntigravityRpcError.HttpError -> ProtocolCompatibilityEngine.unwrapErrorDetail(error.body, error.statusCode)
            is AntigravityRpcError.Unauthorized -> ProtocolCompatibilityEngine.unwrapErrorDetail(error.detail.replaceFirst(ownNote, ""))
            is AntigravityRpcError.InteractionRejected -> error.detail
            else -> return null
        }.trim()
        return said.takeUnless { it.isEmpty() || it.startsWith("<") || emptyWords.matches(it) }
    }

    private fun httpSentence(error: AntigravityRpcError.HttpError, computer: String?, language: AppLanguage): String {
        val body = error.body.lowercase()
        return when {
            error.statusCode == 401 || error.statusCode == 403 -> ComputerWords.refusedAccess(computer, language)
            ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) || body.contains("is offline") ->
                ComputerWords.isOffline(computer, language)
            error.statusCode in timeoutCodes || body.contains("timed out") || body.contains("deadline exceeded") ->
                ComputerWords.didntAnswer(computer, language)
            error.statusCode <= 0 -> cantBeReached(computer, language)
            else -> computersOwnWords(error) ?: ComputerWords.didntAnswer(computer, language)
        }
    }

    private fun transportSentence(error: Throwable, computer: String?, language: AppLanguage): String {
        val said = error.message?.trim().orEmpty()
        return if (said.isEmpty() || transport.containsMatchIn(said)) ComputerWords.didntAnswer(computer, language) else said
    }

    private fun signInExpired(language: AppLanguage): String =
        language.t("Your Google sign-in expired. Sign in again.", "Google 登录已过期，请重新登录。")

    private fun refusedThisDevice(computer: String?, language: AppLanguage): String = ComputerWords.fill(
        language.t(
            "{name} refused this device. Check the pairing token or pair again.",
            "{name} 拒绝了这台设备。请检查配对令牌或重新配对。",
        ),
        computer,
        language,
    )

    private fun cantBeReached(computer: String?, language: AppLanguage): String = ComputerWords.fill(
        language.t("{name} can’t be reached right now", "暂时无法连接 {name}"),
        computer,
        language,
    )

    /** What the app writes in front of a refusal for its log: "HTTP 403 [GetTurnDiff]: ". */
    private val ownNote = Regex("""^HTTP \d{3} \[[^\]]*\]:?""", RegexOption.IGNORE_CASE)
    private val timeoutCodes = setOf(408, 504)
    private val emptyWords = Regex("""(HTTP )?\d{3}|unknown( error)?\.?|unauthorized( \(401/403\))?\.?|forbidden\.?|error\.?""", RegexOption.IGNORE_CASE)
    private val transport = Regex("time[d-]?\\s?out|connect|resolve|unreachable|network|socket|reset|refused|closed", RegexOption.IGNORE_CASE)
}
