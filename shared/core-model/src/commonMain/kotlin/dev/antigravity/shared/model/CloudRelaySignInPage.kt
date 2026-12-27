package dev.antigravity.shared.model

/**
 * What the sign-in page shows: Google's page, or a cover over it with one thing to say.
 *
 * It is told what the web view does and never tells it anything. How signing in works (cookies, capture, retries,
 * limits) is decided elsewhere and doesn't know about this. Hosts are compared in lower case. The Swift twin is
 * `CloudRelaySignInPage.swift`; the tests of both have the same cases.
 */
public data class CloudRelaySignInPage(
    /** Where the first page is asked for. The bar shows it until there is a page. */
    public val startHost: String,
    /** The host of the page that is there, null until the first one. */
    public val pageHost: String? = null,
    /** The host a load is on its way to, or was when it failed. */
    public val nextHost: String? = null,
    public val failure: Failure? = null,
    /** Since when the cover says it is opening. */
    public val waitingSinceMs: Long,
    /** Since when the page that is there has finished loading. */
    public val loadedSinceMs: Long? = null,
    /** Google's cookies for the relay were there the last time somebody looked. */
    public val hasCookies: Boolean = false,
    /** Since when it is signed in: the cookies are there and the page is the relay's. */
    public val signedInSinceMs: Long? = null,
    /** Google's page, or a company's, was open: from here the way leads to the computer. */
    public val hadPage: Boolean = false,
    /** Continue found nothing to go on with: the relay's page is all that can help. */
    public val showsRelayPage: Boolean = false,
) {
    /** [code] is small print under the words, null when there is none. */
    public data class Failure(public val code: String?)

    public enum class Stage {
        /** Nothing is there yet. */
        OPENING,

        /** The same for longer than `UeSpec.Motion.SignIn.STILL`. */
        STILL_OPENING,

        /** Something to do for the person: the page, no cover. */
        PAGE,

        /** Back from Google's page, and the cookies haven't been seen yet. */
        RETURNING,

        SIGNED_IN,

        /** The same for longer than `UeSpec.Motion.SignIn.BUTTON`: with Continue. */
        SIGNED_IN_CONTINUE,

        UNREACHABLE,
        ;

        public val hasCover: Boolean get() = this != PAGE
    }

    public sealed interface Event {
        /** A load began, or was sent on to another host. */
        public data class Started(public val host: String?) : Event

        /** The web view has let go of the old page and shows the new one. */
        public data class Committed(public val host: String?) : Event

        public data class Loaded(public val host: String?) : Event

        /** A load ended without a new page and without an error: cancelled, blocked, a download. */
        public data object Stopped : Event

        /** Somebody has looked for the cookies. Only for a real answer, never for "not known yet". */
        public data class Cookies(public val areThere: Boolean) : Event

        /** Continue was tapped and there were no cookies to go on with. */
        public data object NothingToContinue : Event

        public data class Failed(public val code: String?) : Event

        /** Retry was tapped, or the app tries again by itself. */
        public data object Retry : Event

        /** Use another account: everything from the beginning. */
        public data object Reset : Event
    }

    /** What the bar shows as the address. It is the page's own as soon as there is a page. */
    public val address: String get() = pageHost ?: nextHost ?: startHost

    private val isRelay: Boolean get() = isRelay(nextHost ?: pageHost)

    /**
     * On the relay's page or on the way to it. Only there [hasCookies] counts, so whoever isn't told of new cookies, as
     * on Android, looks for them now.
     */
    public val isAtRelay: Boolean get() = failure == null && isRelay

    // From the moment a load to or from the relay begins, so its page never shines through the fade.
    private val isCovered: Boolean get() = pageHost == null || isRelay(pageHost) || isRelay(nextHost)

    public fun stage(nowMs: Long): Stage = when {
        failure != null -> Stage.UNREACHABLE
        !isCovered -> Stage.PAGE
        signedInSinceMs != null ->
            if (nowMs - signedInSinceMs >= UeSpec.Motion.SignIn.BUTTON) Stage.SIGNED_IN_CONTINUE else Stage.SIGNED_IN
        showsRelayPage || stuckAtMs?.let { nowMs >= it } == true -> Stage.PAGE
        nowMs - waitingSinceMs >= UeSpec.Motion.SignIn.STILL -> Stage.STILL_OPENING
        hadPage && isRelay -> Stage.RETURNING
        else -> Stage.OPENING
    }

    /** When [stage] changes without an event, null when it doesn't. One timer is enough. */
    public fun nextChangeAtMs(nowMs: Long): Long? = when (stage(nowMs)) {
        Stage.OPENING, Stage.RETURNING -> listOfNotNull(waitingSinceMs + UeSpec.Motion.SignIn.STILL, stuckAtMs).min()
        Stage.STILL_OPENING -> stuckAtMs
        Stage.SIGNED_IN -> signedInSinceMs?.plus(UeSpec.Motion.SignIn.BUTTON)
        Stage.PAGE, Stage.SIGNED_IN_CONTINUE, Stage.UNREACHABLE -> null
    }

    // Only for the relay's page when it has loaded and nothing is on its way.
    private val stuckAtMs: Long?
        get() = if (nextHost == null && isRelay(pageHost)) loadedSinceMs?.plus(UeSpec.Motion.SignIn.STUCK) else null

    public fun on(event: Event, nowMs: Long): CloudRelaySignInPage {
        val next = reduce(event, nowMs)
        val isSignedIn = next.failure == null && next.pageHost != null && next.isRelay && next.hasCookies && !next.showsRelayPage
        val signedIn = next.copy(signedInSinceMs = if (isSignedIn) next.signedInSinceMs ?: nowMs else null)
        // A cover that comes back starts to wait anew.
        val comesBack = !stage(nowMs).hasCover && signedIn.stage(nowMs).hasCover
        return if (comesBack) signedIn.copy(waitingSinceMs = nowMs) else signedIn
    }

    private fun reduce(event: Event, nowMs: Long): CloudRelaySignInPage = when (event) {
        is Event.Started -> {
            val from = if (failure == null) this else fromTheBeginning(nowMs)
            from.copy(nextHost = clean(event.host) ?: from.nextHost, showsRelayPage = false)
        }

        is Event.Committed -> {
            val host = clean(event.host)
            // Android commits its own page for an error. An empty page has no host. Neither is a page to show.
            if (failure != null || host == null) {
                this
            } else {
                copy(
                    pageHost = host,
                    nextHost = null,
                    loadedSinceMs = null,
                    showsRelayPage = false,
                    hadPage = hadPage || !isRelay(host),
                    // Google asks: the cookies from before are worth nothing.
                    hasCookies = hasCookies && isRelay(host),
                )
            }
        }

        is Event.Loaded ->
            if (failure == null && pageHost != null && clean(event.host) == pageHost) {
                copy(loadedSinceMs = loadedSinceMs ?: nowMs)
            } else {
                this
            }

        Event.Stopped -> if (failure == null) copy(nextHost = null) else this
        is Event.Cookies -> copy(hasCookies = event.areThere, showsRelayPage = showsRelayPage && !event.areThere)
        Event.NothingToContinue -> copy(hasCookies = false, showsRelayPage = isRelay(pageHost))
        is Event.Failed -> copy(failure = Failure(event.code?.trim()?.ifEmpty { null }))
        Event.Retry -> fromTheBeginning(nowMs)
        Event.Reset -> start(startHost, nowMs)
    }

    private fun fromTheBeginning(nowMs: Long): CloudRelaySignInPage = start(startHost, nowMs).copy(hasCookies = hasCookies)

    public companion object {
        public fun start(host: String, nowMs: Long): CloudRelaySignInPage =
            CloudRelaySignInPage(startHost = host.trim().lowercase(), waitingSinceMs = nowMs)

        private fun clean(host: String?): String? = host?.trim()?.lowercase()?.ifEmpty { null }

        private fun isRelay(host: String?): Boolean = host != null && RemoteHostInstance.isAntigravityRelayHost(host)
    }
}

/** The words of the sign-in page, and of Welcome while it connects. */
public object CloudRelaySignInWords {
    public fun title(language: AppLanguage): String = language.t("Sign in with Google", "使用 Google 登录")

    public fun reload(language: AppLanguage): String = language.t("Reload", "重新加载")

    public fun anotherAccount(language: AppLanguage): String = language.t("Use another account", "换个账号")

    /** The first line on the cover. */
    public fun headline(stage: CloudRelaySignInPage.Stage, language: AppLanguage): String? = when (stage) {
        CloudRelaySignInPage.Stage.OPENING -> language.t("Opening Google", "正在打开 Google")
        CloudRelaySignInPage.Stage.STILL_OPENING -> language.t("Still opening", "还在打开")
        CloudRelaySignInPage.Stage.SIGNED_IN, CloudRelaySignInPage.Stage.SIGNED_IN_CONTINUE -> language.t("Signed in", "已登录")
        CloudRelaySignInPage.Stage.UNREACHABLE -> language.t("Google can’t be reached", "无法打开 Google")
        CloudRelaySignInPage.Stage.RETURNING, CloudRelaySignInPage.Stage.PAGE -> null
    }

    /** The second line. [computer] is its name as the app has it, also when that is only a placeholder. */
    public fun line(stage: CloudRelaySignInPage.Stage, computer: String?, language: AppLanguage): String? = when (stage) {
        CloudRelaySignInPage.Stage.OPENING -> language.t("This can take a few seconds.", "可能需要几秒")
        CloudRelaySignInPage.Stage.STILL_OPENING -> language.t("Check your network or your VPN.", "请检查网络或 VPN")
        CloudRelaySignInPage.Stage.RETURNING,
        CloudRelaySignInPage.Stage.SIGNED_IN,
        CloudRelaySignInPage.Stage.SIGNED_IN_CONTINUE,
        -> connectingTo(computer, language)

        CloudRelaySignInPage.Stage.UNREACHABLE -> language.t(
            "Check your network or your VPN. It tries again by itself when the network is back.",
            "请检查网络或 VPN，网络恢复后会自动重试",
        )

        CloudRelaySignInPage.Stage.PAGE -> null
    }

    /** The one button on the cover. */
    public fun button(stage: CloudRelaySignInPage.Stage, language: AppLanguage): String? = when (stage) {
        CloudRelaySignInPage.Stage.SIGNED_IN_CONTINUE -> language.t("Continue", "继续")
        CloudRelaySignInPage.Stage.UNREACHABLE -> UeWords.retry(language)
        CloudRelaySignInPage.Stage.OPENING,
        CloudRelaySignInPage.Stage.STILL_OPENING,
        CloudRelaySignInPage.Stage.RETURNING,
        CloudRelaySignInPage.Stage.SIGNED_IN,
        CloudRelaySignInPage.Stage.PAGE,
        -> null
    }

    /** At the bottom of the cover while Google opens. */
    public fun note(stage: CloudRelaySignInPage.Stage, language: AppLanguage): String? = when (stage) {
        CloudRelaySignInPage.Stage.OPENING, CloudRelaySignInPage.Stage.STILL_OPENING -> language.t(
            "You type your password on Google’s page. PocketIon keeps only what Google gives back, on this phone.",
            "密码在 Google 的页面上输入，PocketIon 只在本机保存 Google 返回的登录状态。",
        )

        CloudRelaySignInPage.Stage.RETURNING,
        CloudRelaySignInPage.Stage.SIGNED_IN,
        CloudRelaySignInPage.Stage.SIGNED_IN_CONTINUE,
        CloudRelaySignInPage.Stage.UNREACHABLE,
        CloudRelaySignInPage.Stage.PAGE,
        -> null
    }

    /** At the bottom of the cover when Google can't be reached. */
    public fun code(code: String, language: AppLanguage): String = language.t("Code $code", "错误码 $code")

    /** "Connecting to MacBook Pro", or to your computer when [computer] is no name. */
    public fun connectingTo(computer: String?, language: AppLanguage): String =
        computerName(computer)?.let { UeWords.connectingTo(it, language) }
            ?: language.t("Connecting to your computer", "正在连接你的电脑")

    /** Null for what stands in for a name: nothing, an id, the app's own words for "not known yet". */
    public fun computerName(raw: String?): String? {
        val name = raw?.trim().orEmpty()
        val isId = AntigravityCloudDetector.isStandardHyphenatedUuid(name) ||
            (name.endsWith("-v2", ignoreCase = true) && AntigravityCloudDetector.isStandardHyphenatedUuid(name.dropLast(3)))
        return name.takeUnless { it.isEmpty() || isId || it.lowercase() in STAND_INS }
    }

    private val STAND_INS = setOf("auto", "unpaired", "desktop", "cloud", "antigravity", "antigravity desktop")
}
