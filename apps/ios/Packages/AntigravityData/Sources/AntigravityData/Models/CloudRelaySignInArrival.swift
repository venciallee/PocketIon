import Foundation

/// The page in the sign-in web view between its commit and the first thing it draws.
///
/// A commit only says that a page begins to arrive. Shown already then, an empty white page would shine through the
/// cover while it fades. So `CloudRelaySignInPage` hears of the page when there is something to see. Signing in doesn't
/// wait for that. Android's web view says by itself when a page can be seen, so this has no Kotlin twin.
public struct CloudRelaySignInArrival: Sendable {
    public struct Page: Equatable, Sendable {
        public let host: String?
        fileprivate let load: Int
    }

    private var loads = 0
    private var arriving: Page?

    public init() {}

    /// A load has begun. The page that still arrives waits until it is known what becomes of this one.
    public mutating func started() {
        loads += 1
    }

    /// The page of the newest load begins to arrive, in place of one that arrived before it.
    public mutating func committed(host: String?) -> Page {
        let page = Page(host: host, load: loads)
        arriving = page
        return page
    }

    /// Something of `page` is drawn, or it has waited long enough. Whether to show it: once, and only while no newer
    /// load is on its way.
    public mutating func drawn(_ page: Page) -> Bool {
        guard arriving == page, page.load == loads else { return false }
        arriving = nil
        return true
    }

    /// The page has loaded. It is shown as it is, also when there was nothing to draw.
    public mutating func loaded() -> Page? {
        guard let page = arriving, drawn(page) else { return nil }
        return page
    }

    /// The newest load has stopped: what was there before it stays, so it is shown.
    public mutating func stopped() -> Page? {
        defer { arriving = nil }
        return arriving
    }

    /// An error or a new beginning: the page is never shown.
    public mutating func dropped() {
        arriving = nil
    }
}
