import Foundation

/// What the sign-in page shows: Google's page, or a cover over it with one thing to say.
///
/// It is told what the web view does and never tells it anything. How signing in works (cookies, capture, retries,
/// limits) is decided in `CloudRelaySignInUXPolicy` and the web view's controller, which don't know about this. Hosts
/// are compared in lower case, times are seconds of any clock that only goes forward. The Kotlin twin is
/// `CloudRelaySignInPage.kt`; the tests of both have the same cases.
public struct CloudRelaySignInPage: Equatable, Sendable {
    /// `code` is small print under the words, `nil` when there is none.
    public struct Failure: Equatable, Sendable {
        public let code: String?

        public init(code: String?) {
            self.code = code
        }
    }

    public enum Stage: String, CaseIterable, Sendable {
        /// Nothing is there yet.
        case opening
        /// The same for longer than `PocketIonSpec.Motion.SignIn.still`.
        case stillOpening
        /// Something to do for the person: the page, no cover.
        case page
        /// Back from Google's page, and the cookies haven't been seen yet.
        case returning
        case signedIn
        /// The same for longer than `PocketIonSpec.Motion.SignIn.button`: with Continue.
        case signedInContinue
        case unreachable

        public var hasCover: Bool { self != .page }
    }

    public enum Event: Equatable, Sendable {
        /// A load began, or was sent on to another host.
        case started(String?)
        /// The web view has let go of the old page and shows the new one.
        case committed(String?)
        case loaded(String?)
        /// A load ended without a new page and without an error: cancelled, blocked, a download.
        case stopped
        /// Somebody has looked for the cookies. Only for a real answer, never for "not known yet".
        case cookies(areThere: Bool)
        /// Continue was tapped and there were no cookies to go on with.
        case nothingToContinue
        case failed(code: String?)
        /// Retry was tapped, or the app tries again by itself.
        case retry
        /// Use another account: everything from the beginning.
        case reset
    }

    /// Where the first page is asked for. The bar shows it until there is a page.
    public private(set) var startHost: String
    /// The host of the page that is there, `nil` until the first one.
    public private(set) var pageHost: String?
    /// The host a load is on its way to, or was when it failed.
    public private(set) var nextHost: String?
    public private(set) var failure: Failure?
    /// Since when the cover says it is opening.
    public private(set) var waitingSince: TimeInterval
    /// Since when the page that is there has finished loading.
    public private(set) var loadedSince: TimeInterval?
    /// Google's cookies for the relay were there the last time somebody looked.
    public private(set) var hasCookies = false
    /// Since when it is signed in: the cookies are there and the page is the relay's.
    public private(set) var signedInSince: TimeInterval?
    /// Google's page, or a company's, was open: from here the way leads to the computer.
    public private(set) var hadPage = false
    /// Continue found nothing to go on with: the relay's page is all that can help.
    public private(set) var showsRelayPage = false

    public init(startHost: String, now: TimeInterval) {
        self.startHost = startHost.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        self.waitingSince = now
    }

    /// What the bar shows as the address. It is the page's own as soon as there is a page.
    public var address: String { pageHost ?? nextHost ?? startHost }

    // From the moment a load to or from the relay begins, so its page never shines through the fade.
    private var isCovered: Bool { pageHost == nil || Self.isRelay(pageHost) || Self.isRelay(nextHost) }

    private var isOnRelay: Bool { Self.isRelay(nextHost ?? pageHost) }

    // Only for the relay's page when it has loaded and nothing is on its way.
    private var stuckAt: TimeInterval? {
        guard nextHost == nil, Self.isRelay(pageHost) else { return nil }
        return loadedSince.map { $0 + PocketIonSpec.Motion.SignIn.stuck }
    }

    public func stage(_ now: TimeInterval) -> Stage {
        if failure != nil { return .unreachable }
        if !isCovered { return .page }
        if let signedInSince {
            return now - signedInSince >= PocketIonSpec.Motion.SignIn.button ? .signedInContinue : .signedIn
        }
        if showsRelayPage { return .page }
        if let stuckAt, now >= stuckAt { return .page }
        if now - waitingSince >= PocketIonSpec.Motion.SignIn.still { return .stillOpening }
        return hadPage && isOnRelay ? .returning : .opening
    }

    /// When `stage` changes without an event, `nil` when it doesn't. One timer is enough.
    public func nextChange(after now: TimeInterval) -> TimeInterval? {
        switch stage(now) {
        case .opening, .returning:
            return min(waitingSince + PocketIonSpec.Motion.SignIn.still, stuckAt ?? .infinity)
        case .stillOpening:
            return stuckAt
        case .signedIn:
            return signedInSince.map { $0 + PocketIonSpec.Motion.SignIn.button }
        case .page, .signedInContinue, .unreachable:
            return nil
        }
    }

    public func on(_ event: Event, now: TimeInterval) -> CloudRelaySignInPage {
        var next = reduced(by: event, now: now)
        let isSignedIn = next.failure == nil && next.pageHost != nil && next.isOnRelay
            && next.hasCookies && !next.showsRelayPage
        next.signedInSince = isSignedIn ? next.signedInSince ?? now : nil
        // A cover that comes back starts to wait anew.
        if !stage(now).hasCover, next.stage(now).hasCover { next.waitingSince = now }
        return next
    }

    private func reduced(by event: Event, now: TimeInterval) -> CloudRelaySignInPage {
        var next = self
        switch event {
        case .started(let host):
            if failure != nil { next = fromTheBeginning(now) }
            next.nextHost = Self.cleaned(host) ?? next.nextHost
            next.showsRelayPage = false

        case .committed(let host):
            // An empty page has no host, and what is committed after an error is no page to show.
            guard failure == nil, let host = Self.cleaned(host) else { return self }
            next.pageHost = host
            next.nextHost = nil
            next.loadedSince = nil
            next.showsRelayPage = false
            next.hadPage = hadPage || !Self.isRelay(host)
            // Google asks: the cookies from before are worth nothing.
            next.hasCookies = hasCookies && Self.isRelay(host)

        case .loaded(let host):
            guard failure == nil, let pageHost, Self.cleaned(host) == pageHost else { return self }
            next.loadedSince = loadedSince ?? now

        case .stopped:
            guard failure == nil else { return self }
            next.nextHost = nil

        case .cookies(let areThere):
            next.hasCookies = areThere
            next.showsRelayPage = showsRelayPage && !areThere

        case .nothingToContinue:
            next.hasCookies = false
            next.showsRelayPage = Self.isRelay(pageHost)

        case .failed(let code):
            let code = code?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            next.failure = Failure(code: code.isEmpty ? nil : code)

        case .retry:
            next = fromTheBeginning(now)

        case .reset:
            next = CloudRelaySignInPage(startHost: startHost, now: now)
        }
        return next
    }

    private func fromTheBeginning(_ now: TimeInterval) -> CloudRelaySignInPage {
        var next = CloudRelaySignInPage(startHost: startHost, now: now)
        next.hasCookies = hasCookies
        return next
    }

    private static func cleaned(_ host: String?) -> String? {
        let host = host?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
        return host.isEmpty ? nil : host
    }

    private static func isRelay(_ host: String?) -> Bool {
        host.map(RemoteHostInstance.isAntigravityRelayHost) ?? false
    }
}

/// The words of the sign-in page, and of Welcome while it connects.
public enum CloudRelaySignInWords {
    public static func title(_ language: AppLanguage) -> String {
        language.t("Sign in with Google", "使用 Google 登录")
    }

    public static func reload(_ language: AppLanguage) -> String { language.t("Reload", "重新加载") }

    public static func anotherAccount(_ language: AppLanguage) -> String {
        language.t("Use another account", "换个账号")
    }

    /// The first line on the cover.
    public static func headline(_ stage: CloudRelaySignInPage.Stage, _ language: AppLanguage) -> String? {
        switch stage {
        case .opening: return language.t("Opening Google", "正在打开 Google")
        case .stillOpening: return language.t("Still opening", "还在打开")
        case .signedIn, .signedInContinue: return language.t("Signed in", "已登录")
        case .unreachable: return language.t("Google can’t be reached", "无法打开 Google")
        case .returning, .page: return nil
        }
    }

    /// The second line. `computer` is its name as the app has it, also when that is only a placeholder.
    public static func line(
        _ stage: CloudRelaySignInPage.Stage,
        computer: String?,
        _ language: AppLanguage
    ) -> String? {
        switch stage {
        case .opening: return language.t("This can take a few seconds.", "可能需要几秒")
        case .stillOpening: return language.t("Check your network or your VPN.", "请检查网络或 VPN")
        case .returning, .signedIn, .signedInContinue: return connectingTo(computer, language)
        case .unreachable:
            return language.t(
                "Check your network or your VPN. It tries again by itself when the network is back.",
                "请检查网络或 VPN，网络恢复后会自动重试"
            )
        case .page: return nil
        }
    }

    /// The one button on the cover.
    public static func button(_ stage: CloudRelaySignInPage.Stage, _ language: AppLanguage) -> String? {
        switch stage {
        case .signedInContinue: return language.t("Continue", "继续")
        case .unreachable: return PocketIonWords.retry(language)
        case .opening, .stillOpening, .returning, .signedIn, .page: return nil
        }
    }

    /// At the bottom of the cover while Google opens.
    public static func note(_ stage: CloudRelaySignInPage.Stage, _ language: AppLanguage) -> String? {
        switch stage {
        case .opening, .stillOpening:
            return language.t(
                "You type your password on Google’s page. PocketIon keeps only what Google gives back, on this phone.",
                "密码在 Google 的页面上输入，PocketIon 只在本机保存 Google 返回的登录状态。"
            )
        case .returning, .signedIn, .signedInContinue, .unreachable, .page: return nil
        }
    }

    /// At the bottom of the cover when Google can't be reached.
    public static func code(_ code: String, _ language: AppLanguage) -> String {
        language.t("Code \(code)", "错误码 \(code)")
    }

    /// What VoiceOver reads for the words on the cover, `nil` when there is no cover.
    public static func spoken(
        _ stage: CloudRelaySignInPage.Stage,
        computer: String?,
        _ language: AppLanguage
    ) -> String? {
        joined([headline(stage, language), line(stage, computer: computer, language)], language)
    }

    /// What VoiceOver says by itself when `stage` begins: the words, and the button that came with it.
    public static func announcement(
        _ stage: CloudRelaySignInPage.Stage,
        computer: String?,
        _ language: AppLanguage
    ) -> String? {
        joined([spoken(stage, computer: computer, language), button(stage, language)], language)
    }

    private static func joined(_ parts: [String?], _ language: AppLanguage) -> String? {
        let words = parts.compactMap { $0 }
        return words.isEmpty ? nil : words.joined(separator: language.t(", ", "，"))
    }

    /// "Connecting to MacBook Pro", or to your computer when `computer` is no name.
    public static func connectingTo(_ computer: String?, _ language: AppLanguage) -> String {
        guard let name = computerName(computer) else {
            return language.t("Connecting to your computer", "正在连接你的电脑")
        }
        return PocketIonWords.connectingTo(name, language)
    }

    /// `nil` for what stands in for a name: nothing, an id, the app's own words for "not known yet".
    public static func computerName(_ raw: String?) -> String? {
        let name = raw?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !RemoteHostInstance.isRawUuidPlaceholder(name), !standIns.contains(name.lowercased()) else { return nil }
        return name
    }

    private static let standIns: Set<String> = [
        "auto", "unpaired", "desktop", "cloud", "antigravity", "antigravity desktop",
    ]
}
