package dev.antigravity.shared.model

/** Notes the app writes down itself when a request or a message didn't go through. They are compared, so they stay English. */
public object AppNotes {
    public const val NOT_COMPLETED: String = "Action could not be completed."
    public const val STEPS_NOT_LOADED: String = "Failed to load trajectory steps"
    public const val CHECKING_ARRIVAL: String = "Waiting to verify delivery"
    public const val PREVIOUS_ANSWER_UNCHECKED: String = "Check the previous approval before submitting again"
    public const val REQUEST_CHANGED: String = "The request has just changed. Read it, then tap Allow again."
    public const val REQUEST_NOT_FRESH: String = "Refresh the pending action before continuing"
    public const val REQUEST_IS_OVER: String = "This request is no longer waiting. Open the conversation to review it."
    public const val RECONNECT_TO_ANSWER: String = "Reconnect to check the pending action"
    public const val ANSWER_ON_ITS_WAY: String = "Approval already in progress"
    public const val MESSAGE_ON_ITS_WAY: String = "Send already in progress"

    internal val all: List<String> = listOf(
        NOT_COMPLETED, STEPS_NOT_LOADED, CHECKING_ARRIVAL, PREVIOUS_ANSWER_UNCHECKED, REQUEST_CHANGED, REQUEST_NOT_FRESH,
        REQUEST_IS_OVER, RECONNECT_TO_ANSWER, ANSWER_ON_ITS_WAY, MESSAGE_ON_ITS_WAY,
    )
}

/**
 * What a conversation shows for an error that was written down while the work was done. Those notes are English, are
 * compared by the app, and carry codes and the word host: only what is said on the screen is made here.
 *
 * Swift twin: `PocketIonStoredErrorWords`.
 */
public object StoredErrorWords {
    /** The start of the note about a decision that wasn't carried out. */
    private const val APPROVAL: String = "Approval failed:"

    /** The start of the note about a message that wasn't sent. */
    private const val SEND: String = "Failed to send message"

    private val code = Regex("""^HTTP (\d{3})\b:?\s*""", RegexOption.IGNORE_CASE)

    /** "[a computer] is offline" with the endings the app writes, so that a computer's own sentence stays whole. */
    private val offline = Regex(
        """^([^:·]+?) (is|are) (currently )?offline""" +
            """(\.?$|\. (your decision was not sent|ensure remote control|switch to an online)| or disconnected\.""" +
            """| and this conversation has not been cached)""",
        RegexOption.IGNORE_CASE,
    )
    private val moved = Regex("""\bapproval (host |owner )?changed""")
    private val saysNothing = Regex("""(message dispatch failed|approval failed|could not approve( pending action)?|action could not be completed|failed to load trajectory steps|unknown( error)?|forbidden|error)?[.:]?""", RegexOption.IGNORE_CASE)
    private val stepsNotLoaded = Regex("""^((could not|failed to) load trajectory steps|could not load conversation from)""", RegexOption.IGNORE_CASE)

    /** A step that is gone, or that asks for nothing any more. */
    private val stepIsOver = Regex("""^step \d+ (not found in|has no requestedinteraction)""")

    /**
     * The whole line over the box: what didn't work, and why. Empty only without a note. Over the relay
     * ([isCloudRelay]) it is Google who asks for a sign-in, not the computer.
     */
    public fun line(note: String?, computer: String?, language: AppLanguage, isCloudRelay: Boolean = false): String {
        val said = note?.trim().orEmpty()
        val notLoaded = UeWords.couldnt(language.t("load the messages", "加载消息"), language)
        return when {
            said.isEmpty() -> ""
            said.startsWith(APPROVAL) -> unanswered(said.removePrefix(APPROVAL), computer, language, isCloudRelay)
            said.startsWith(SEND) -> join(
                UeWords.couldntSend(language),
                why(said.removePrefix(SEND).trimStart('.', ':', ' '), computer, language, isCloudRelay),
            )
            stepsNotLoaded.containsMatchIn(said) -> notLoaded
            else -> why(said, computer, language, isCloudRelay) ?: notLoaded
        }
    }

    /**
     * Whether the note only says that the computer is away and nothing new was loaded. Next to a line that says it already
     * it is one too many. A decision or a message that didn't go through is more than that, and so is a refusal.
     */
    public fun saysOnlyThatTheComputerIsAway(note: String?): Boolean {
        val said = note?.trim().orEmpty()
        val isAboutWhatYouSent = said.startsWith(APPROVAL) || said.startsWith(SEND) || "your decision was not sent" in said.lowercase()
        return !isAboutWhatYouSent && (offline.containsMatchIn(said) || stepsNotLoaded.containsMatchIn(said))
    }

    /** The line on the request itself, when Allow or Deny didn't go through. */
    public fun unanswered(note: String?, computer: String?, language: AppLanguage, isCloudRelay: Boolean = false): String = join(
        UeWords.couldnt(language.t("answer the request", "回应这条请求"), language),
        why(note, computer, language, isCloudRelay),
    )

    /** Only the reason, for where the line already says what didn't work. `null` when nobody knows one. */
    public fun why(note: String?, computer: String?, language: AppLanguage, isCloudRelay: Boolean = false): String? {
        val written = note?.trim().orEmpty()
        val status = code.find(written)?.groupValues?.get(1)?.toIntOrNull()
        val said = written.replaceFirst(code, "").trim()
        fun about(sentence: String) = sentence.trimEnd('.', '。')
        return known(said, computer, language, isCloudRelay) ?: when {
            status == 401 || status == 403 -> refused(computer, language, isCloudRelay)
            status == 408 || status == 504 -> about(ComputerWords.didntAnswer(computer, language))
            !saysNothing.matches(said) -> said
            status != null -> about(ComputerWords.answeredWithError(computer, language))
            else -> null
        }
    }

    /** The notes the app writes itself, in the words of the screen. `null` for what a computer wrote. */
    private fun known(said: String, computer: String?, language: AppLanguage, isCloudRelay: Boolean): String? {
        val lower = said.lowercase()
        fun named(en: String, zh: String) = ComputerWords.fill(language.t(en, zh), computer, language)
        return when {
            lower.startsWith("no internet connection") -> UeWords.noInternet(language)
            lower.startsWith("unauthorized") || lower.startsWith("antigravity cloud denied access") ->
                refused(computer, language, isCloudRelay)
            lower.startsWith("not sent in time") || lower.startsWith("send timed out while") -> language.t("It waited too long", "等待时间过长")
            "this phone has no working connection" in lower ->
                language.t("This phone has no working connection", "手机没有可用的网络连接")
            "the connection was lost before an answer arrived" in lower -> language.t(
                "The connection was lost before an answer arrived. Check whether it worked, then retry.",
                "连接在收到回应前断开。请先确认是否已生效，再重试。",
            )
            "not found on this host" in lower || "not be found on this host" in lower ||
                lower.startsWith("this cloud conversation is no longer accessible") ->
                named("{name} doesn’t have this conversation any more", "{name} 上已经没有这个对话")
            lower.startsWith("could not verify the pending") ->
                named("Couldn’t check it on {name}. Tap Allow to retry.", "无法在 {name} 上核对。点击“允许”重试。")
            "already resolved on desktop" in lower -> named("Already answered on {name}", "已在 {name} 上处理")
            moved.containsMatchIn(lower) || said.startsWith(AppNotes.REQUEST_CHANGED) || said.startsWith(AppNotes.REQUEST_NOT_FRESH) ->
                UeWords.requestChanged(language)
            said.startsWith(AppNotes.REQUEST_IS_OVER) || stepIsOver.containsMatchIn(lower) -> UeWords.requestIsOver(language)
            said.startsWith(AppNotes.RECONNECT_TO_ANSWER) || lower.startsWith("cannot submit this approval") ->
                UeWords.reconnectToAnswer(language)
            said.startsWith(AppNotes.CHECKING_ARRIVAL) || said.startsWith(AppNotes.PREVIOUS_ANSWER_UNCHECKED) ->
                UeWords.checkingArrival(language)
            said.startsWith(AppNotes.ANSWER_ON_ITS_WAY) || said.startsWith(AppNotes.MESSAGE_ON_ITS_WAY) ->
                language.t("It is already being sent", "正在发送中")
            lower.startsWith("host offline") || lower.startsWith("no reachable antigravity desktop") ->
                ComputerWords.isOffline(computer, language)
            lower.startsWith("request timed out") -> ComputerWords.didntAnswer(computer, language).trimEnd('.', '。')
            else -> offline.find(said)?.let { ComputerWords.isOffline(nameIn(it.groupValues[1]) ?: computer, language) }
        }
    }

    /** Cloud and the relay go by the Google sign-in, a computer by its pairing. */
    private fun refused(computer: String?, language: AppLanguage, isCloudRelay: Boolean): String =
        if (isCloudRelay || ComputerWords.isCloud(computer)) {
            UeWords.googleSignInExpired(language)
        } else {
            ComputerWords.refusedAccess(computer, language)
        }

    /** The computer a note names. "Selected Antigravity Desktop host" is none. */
    private fun nameIn(subject: String): String? =
        subject.takeUnless { "antigravity desktop" in it.lowercase() || it.lowercase() == "your computer" }?.let(ComputerWords::name)

    private fun join(what: String, why: String?): String = if (why == null) what else "$what · $why"
}
