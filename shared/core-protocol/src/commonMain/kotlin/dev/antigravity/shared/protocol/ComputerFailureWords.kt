package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.StoredErrorWords
import dev.antigravity.shared.model.UeWords
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Why a computer didn't do what it was asked, in a sentence for the screen: who, what happened, and what helps.
 * Never a status code. What the computer itself said is passed on as it is, and a refusal is always called one.
 *
 * Swift twin: `PocketIonComputerFailureWords`.
 */
public object ComputerFailureWords {
    /** [computer] is its name, or `null` when it isn't certain which one was asked. Cloud always goes by the Google sign-in. */
    public fun sentence(
        error: Throwable,
        computer: String?,
        language: AppLanguage,
        isCloudRelay: Boolean = false,
    ): String = when (error) {
        is AntigravityRpcError.Unauthorized -> if (isCloudRelay || ComputerWords.isCloud(computer)) {
            UeWords.googleSignInExpired(language)
        } else {
            refusedThisDevice(computer, language)
        }
        is AntigravityRpcError.InvalidEndpoint -> cantBeReached(computer, language)
        is AntigravityRpcError.DecodingError -> ComputerWords.fill(
            language.t("{name} sent a reply this app can’t read", "{name} 返回了无法识别的内容"),
            computer,
            language,
        )
        // Most of them are the app's own notes: nothing was sent, or the request is another one by now.
        is AntigravityRpcError.InteractionRejected -> StoredErrorWords.why(error.detail, computer, language, isCloudRelay)
            ?: ComputerWords.fill(language.t("{name} refused this action", "{name} 拒绝了该操作"), computer, language)
        is AntigravityRpcError.HttpError -> httpSentence(error, computer, language)
        is ProjectNotFoundException -> ComputerWords.fill(
            language.t(
                "“{project}” isn’t a project on {name}. Refresh, then retry.",
                "{name} 上没有项目“{project}”。请刷新，然后重试。",
            ),
            computer,
            language,
        ).replace("{project}", error.project)
        else -> transportSentence(error, computer, language)
    }

    /**
     * "Couldn’t [what] · why". An action whose answer got lost may have worked, so that one is only told as it is.
     */
    public fun couldnt(
        what: String,
        error: Throwable,
        computer: String?,
        language: AppLanguage,
        isCloudRelay: Boolean = false,
    ): String {
        val why = sentence(error, computer, language, isCloudRelay)
        val mayHaveWorked = error is AntigravityRpcError.HttpError && error.isUnconfirmedWrite
        return if (mayHaveWorked) why else "${UeWords.couldnt(what, language)} · $why"
    }

    /** What the computer said about a failure, without the code around it. `null` when it only sent a code. */
    public fun computersOwnWords(error: Throwable): String? {
        val said = when (error) {
            is AntigravityRpcError.HttpError -> ProtocolCompatibilityEngine.unwrapErrorDetail(error.body, error.statusCode)
            is AntigravityRpcError.Unauthorized -> ProtocolCompatibilityEngine.unwrapErrorDetail(error.detail.replaceFirst(ownNote, ""))
            is AntigravityRpcError.InteractionRejected -> error.detail
            else -> return null
        }.trim().replaceFirst(connectCode, "")
        return said.takeUnless {
            it.isEmpty() || it.startsWith("<") || emptyWords.matches(it) || appsOwnNote.containsMatchIn(it) || isJson(it)
        }
    }

    private fun isJson(text: String): Boolean =
        runCatching { Json.parseToJsonElement(text) }.getOrNull().let { it is JsonObject || it is JsonArray }

    private fun httpSentence(error: AntigravityRpcError.HttpError, computer: String?, language: AppLanguage): String {
        val body = error.body.lowercase()
        return when {
            error.isUnconfirmedWrite -> language.t(
                "The connection was lost before an answer arrived. Check whether it worked, then retry.",
                "连接在收到回应前断开。请先确认是否已生效，再重试。",
            )
            error.isPhonePathFailure -> language.t(
                "This phone has no working connection. Check your network, then retry.",
                "手机目前没有可用的网络连接。请检查网络，然后重试。",
            )
            error.saysNothingAboutHost || neverAsked.containsMatchIn(error.body) -> cantBeReached(computer, language)
            approvalMoved.containsMatchIn(error.body) -> language.t(
                "This approval has changed. Refresh the conversation, then retry.",
                "这项确认已有变化。请刷新对话，然后重试。",
            )
            error.statusCode == 401 || error.statusCode == 403 -> ComputerWords.refusedAccess(computer, language)
            ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) || body.contains("is offline") ->
                ComputerWords.isOffline(computer, language)
            error.statusCode in timeoutCodes || body.contains("timed out") || body.contains("deadline exceeded") ->
                ComputerWords.didntAnswer(computer, language)
            error.statusCode <= 0 -> cantBeReached(computer, language)
            else -> computersOwnWords(error) ?: ComputerWords.answeredWithError(computer, language)
        }
    }

    private fun transportSentence(error: Throwable, computer: String?, language: AppLanguage): String {
        val said = error.message?.trim().orEmpty()
        return if (said.isEmpty() || transport.containsMatchIn(said)) ComputerWords.didntAnswer(computer, language) else said
    }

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

    /** What the app writes in front of a refusal for its log: "HTTP 403 [GetTurnDiff]: ", "ProxyCommand/GetTurnDiff: ". */
    private val ownNote = Regex("""^(HTTP \d{3} \[[^\]]*\]|ProxyCommand/\w+):?""", RegexOption.IGNORE_CASE)

    /** The name of an error that a server writes in front of its sentence: "internal: disk is full". */
    private val connectCode = Regex(
        """^(\d+|cancell?ed|unknown|invalid_argument|deadline_exceeded|not_found|already_exists|permission_denied|""" +
            """resource_exhausted|failed_precondition|aborted|out_of_range|unimplemented|internal|unavailable|data_loss|""" +
            """unauthenticated):\s*""",
        RegexOption.IGNORE_CASE,
    )

    /** Written by the app itself for a request that never reached a computer. */
    private val neverAsked = Regex(
        """^(CIRCUIT_OPEN:|Deferred non-critical|(List|Delete)Instances? |Host not connected|No active |No connected |""" +
            """No reachable |Cloud trigger \w+ unavailable|Signed in to Google, but no online)""",
    )

    private val approvalMoved = Regex("^Approval (host|owner) changed")

    /** Any other body the app wrote itself. None of these is the computer's own sentence. */
    private val appsOwnNote = Regex(
        """^(Client timeout:|Not sent:|ProxyCommand/|StreamProxyCommand )|${neverAsked.pattern}|${approvalMoved.pattern}""",
    )
    private val timeoutCodes = setOf(408, 504)
    private val emptyWords = Regex("""(HTTP )?\d{3}|unknown( error)?\.?|unauthorized( \(401/403\))?\.?|forbidden\.?|error\.?""", RegexOption.IGNORE_CASE)
    private val transport = Regex("time[d-]?\\s?out|connect|resolve|unreachable|network|socket|reset|refused|closed", RegexOption.IGNORE_CASE)
}
