import Testing
@testable import AntigravityData

/// When the sign-in page hears of a page: with the first thing it draws, not with its first bytes. Events only.
struct CloudRelaySignInArrivalTests {
    private typealias Page = CloudRelaySignInArrival.Page

    private let relay = "antigravity.google.com"
    private let google = "accounts.google.com"

    @Test func aPageIsShownOnceWhenItIsDrawn() {
        var arrival = CloudRelaySignInArrival()
        let page = arrival.arrive(at: google)
        #expect(page.host == google)
        // First it is drawn, then its time is up, then it has loaded.
        let shown = [arrival.drawn(page), arrival.drawn(page)]
        #expect(shown == [true, false])
        let later = [arrival.loaded(), arrival.stopped()]
        #expect(later == [nil, nil])
    }

    @Test func aPageThatDrawsNothingIsShownWhenItHasLoaded() {
        var arrival = CloudRelaySignInArrival()
        let page = arrival.arrive(at: google)
        let loaded = arrival.loaded()
        #expect(loaded == page)
        let drawn = arrival.drawn(page)
        #expect(!drawn)
    }

    @Test func aPageThatOnlyLeadsOnIsNeverShown() {
        var arrival = CloudRelaySignInArrival()
        let first = arrival.arrive(at: relay)
        arrival.started()
        let whileTheNextIsOnItsWay = arrival.drawn(first)
        #expect(!whileTheNextIsOnItsWay)
        let loaded = arrival.loaded()
        #expect(loaded == nil)
        let second = arrival.committed(host: google)
        let shown = [arrival.drawn(first), arrival.drawn(second)]
        #expect(shown == [false, true])
    }

    @Test func twoPagesOfOneHostAreTwoPages() {
        var arrival = CloudRelaySignInArrival()
        let first = arrival.arrive(at: google)
        let second = arrival.arrive(at: google)
        let shown = [arrival.drawn(first), arrival.drawn(second)]
        #expect(shown == [false, true])
    }

    /// Otherwise the cover would lie over it for good.
    @Test func aPageStaysWhenWhatWasToReplaceItStops() {
        var arrival = CloudRelaySignInArrival()
        let page = arrival.arrive(at: google)
        arrival.started()
        let drawn = arrival.drawn(page)
        #expect(!drawn)
        let stopped = arrival.stopped()
        #expect(stopped == page)
    }

    @Test func afterAnErrorOrANewBeginningItIsNeverShown() {
        var arrival = CloudRelaySignInArrival()
        let page = arrival.arrive(at: google)
        arrival.dropped()
        let drawn = arrival.drawn(page)
        #expect(!drawn)
        let later = [arrival.loaded(), arrival.stopped()]
        #expect(later == [nil, nil])
    }
}

private extension CloudRelaySignInArrival {
    /// A load from its start to its commit.
    mutating func arrive(at host: String) -> Page {
        started()
        return committed(host: host)
    }
}
