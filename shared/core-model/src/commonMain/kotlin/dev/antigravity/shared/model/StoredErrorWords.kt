package dev.antigravity.shared.model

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
    private val offline = Regex("""^(.+?) is offline(\b.*)?$""", RegexOption.IGNORE_CASE)
    private val moved = Regex("""\bapproval (host |owner )?changed""")
    private val saysNothing = Regex("""(message dispatch failed|approval failed|could not approve( pending action)?|unknown( error)?|forbidden|error)?[.:]?""", RegexOption.IGNORE_CASE)

    /** The whole line over the box: what didn't work, and why. */
    public fun line(note: String?, computer: String?, language: AppLanguage): String {
        val said = note?.trim().orEmpty()
        return when {
            said.startsWith(APPROVAL) -> unanswered(said.removePrefix(APPROVAL), computer, language)
            said.startsWith(SEND) -> join(UeWords.couldntSend(language), why(said.removePrefix(SEND).trimStart('.', ':', ' '), computer, language))
            said.startsWith("Could not load trajectory steps") ->
                UeWords.couldnt(language.t("load the messages", "加载消息"), language)
            else -> why(said, computer, language).orEmpty()
        }
    }

    /** The line on the request itself, when Allow or Deny didn't go through. */
    public fun unanswered(note: String?, computer: String?, language: AppLanguage): String =
        join(UeWords.couldnt(language.t("answer the request", "回应这条请求"), language), why(note, computer, language))

    /** Only the reason, for where the line already says what didn't work. `null` when nobody knows one. */
    public fun why(note: String?, computer: String?, language: AppLanguage): String? {
        val written = note?.trim().orEmpty()
        val status = code.find(written)?.groupValues?.get(1)?.toIntOrNull()
        val said = written.replaceFirst(code, "").trim()
        fun about(sentence: String) = sentence.trimEnd('.', '。')
        return known(said, computer, language) ?: when {
            status == 401 || status == 403 -> refused(computer, language)
            status == 408 || status == 504 -> about(ComputerWords.didntAnswer(computer, language))
            !saysNothing.matches(said) -> said
            status != null -> about(ComputerWords.answeredWithError(computer, language))
            else -> null
        }
    }

    /** The notes the app writes itself, in the words of the screen. `null` for what a computer wrote. */
    private fun known(said: String, computer: String?, language: AppLanguage): String? {
        val lower = said.lowercase()
        fun named(en: String, zh: String) = ComputerWords.fill(language.t(en, zh), computer, language)
        return when {
            lower.startsWith("no internet connection") -> UeWords.noInternet(language)
            lower.startsWith("unauthorized") -> refused(computer, language)
            lower.startsWith("not sent in time") || lower.startsWith("send timed out while") -> language.t("It waited too long", "等待时间过长")
            "this phone has no working connection" in lower ->
                language.t("This phone has no working connection", "手机没有可用的网络连接")
            "the connection was lost before an answer arrived" in lower -> language.t(
                "The connection was lost before an answer arrived. Check whether it worked, then retry.",
                "连接在收到回应前断开。请先确认是否已生效，再重试。",
            )
            "not found on this host" in lower || "not be found on this host" in lower ->
                named("{name} doesn’t have this conversation any more", "{name} 上已经没有这个对话")
            lower.startsWith("could not verify the pending") ->
                named("Couldn’t check it on {name}. Tap Allow to retry.", "无法在 {name} 上核对。点击“允许”重试。")
            "already resolved on desktop" in lower -> named("Already answered on {name}", "已在 {name} 上处理")
            moved.containsMatchIn(lower) ->
                language.t("The request has changed. Look at it again, then decide.", "请求已变化，请查看后再决定。")
            lower.startsWith("host offline") -> ComputerWords.isOffline(computer, language)
            lower.startsWith("request timed out") -> ComputerWords.didntAnswer(computer, language).trimEnd('.', '。')
            else -> offline.find(said)?.let { ComputerWords.isOffline(nameIn(it.groupValues[1]) ?: computer, language) }
        }
    }

    /** Cloud goes by the Google sign-in, a computer by its pairing. */
    private fun refused(computer: String?, language: AppLanguage): String =
        if (ComputerWords.isCloud(computer)) UeWords.googleSignInExpired(language) else ComputerWords.refusedAccess(computer, language)

    /** The computer a note names. "Selected Antigravity Desktop host" is none. */
    private fun nameIn(subject: String): String? =
        subject.takeUnless { "antigravity desktop" in it.lowercase() || it.lowercase() == "your computer" }?.let(ComputerWords::name)

    private fun join(what: String, why: String?): String = if (why == null) what else "$what · $why"
}
