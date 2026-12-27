import XCTest
@testable import AntigravityData

/// The same cases as `SheetListStateTest.kt`.
final class SheetListStateTests: XCTestCase {
    private let noAnswer = SheetListFailure(kind: .noAnswer, detail: "timeout")
    private let signIn = SheetListFailure(kind: .signIn, detail: "Unauthorized (401/403)")
    private let googleSignIn = SheetListFailure(kind: .signIn, detail: "Unauthorized (401/403)", isHostRefusal: false)

    private func state(
        hasRows: Bool = false,
        isLoading: Bool = false,
        isOffline: Bool = false,
        isPhoneOffline: Bool = false,
        failure: SheetListFailure? = nil,
        computer: String = "MacBook Pro",
        language: AppLanguage = .english
    ) -> SheetListState {
        .of(
            hasRows: hasRows,
            isLoading: isLoading,
            isOffline: isOffline,
            failure: failure,
            what: language.t("load artifacts", "加载产物"),
            computer: computer,
            language: language,
            isPhoneOffline: isPhoneOffline
        )
    }

    private func failed(_ title: String, _ message: String) -> SheetListState {
        SheetListState(body: .failed(title: title, message: message))
    }

    func testWithoutRows() {
        XCTAssertEqual(state(), SheetListState(body: .empty))
        XCTAssertEqual(state(isLoading: true), SheetListState(body: .loading))
        XCTAssertEqual(
            state(isLoading: true, isOffline: true, failure: noAnswer),
            SheetListState(body: .loading),
            "Retry shows that it tries"
        )
        XCTAssertEqual(
            state(isOffline: true, failure: noAnswer),
            failed("Couldn’t load artifacts", "MacBook Pro is offline")
        )
        XCTAssertEqual(state(failure: noAnswer), failed("Couldn’t load artifacts", "MacBook Pro didn’t answer."))
        XCTAssertEqual(
            state(failure: noAnswer, language: .zhHans),
            failed("无法加载产物", "MacBook Pro 没有回应。")
        )
    }

    func testARejectedSessionIsNeverAnEmptyList() {
        XCTAssertEqual(
            state(failure: signIn),
            failed("Couldn’t load artifacts", "Sign in again on MacBook Pro, then retry.")
        )
        XCTAssertEqual(
            state(failure: signIn, language: .zhHans),
            failed("无法加载产物", "请在 MacBook Pro 上重新登录，然后重试。")
        )
        XCTAssertEqual(
            state(hasRows: true, failure: signIn).lastRow,
            .failed("Sign in again on MacBook Pro, then retry.")
        )
    }

    func testRowsStayAndTheLastOneSaysWhatIsWrong() {
        XCTAssertEqual(state(hasRows: true), SheetListState(body: .content))
        XCTAssertEqual(
            state(hasRows: true, isLoading: true),
            SheetListState(body: .content),
            "A quiet refresh shows nothing"
        )
        XCTAssertEqual(
            state(hasRows: true, isOffline: true, failure: noAnswer),
            SheetListState(body: .content, lastRow: .note("MacBook Pro is offline"))
        )
        XCTAssertEqual(
            state(hasRows: true, isOffline: true, language: .zhHans).lastRow,
            .note("MacBook Pro 已离线")
        )
        XCTAssertEqual(
            state(hasRows: true, failure: noAnswer),
            SheetListState(body: .content, lastRow: .failed("Couldn’t load artifacts"))
        )
        XCTAssertEqual(
            state(hasRows: true, isLoading: true, isOffline: true, failure: noAnswer),
            SheetListState(body: .content, lastRow: .loading)
        )
    }

    func testAnExpiredGoogleSignInDoesNotBlameTheComputer() {
        let said = "Your Google sign-in has expired. Sign in again, then retry."
        XCTAssertEqual(state(failure: googleSignIn), failed("Couldn’t load artifacts", said))
        XCTAssertEqual(state(hasRows: true, failure: googleSignIn).lastRow, .failed(said))
        XCTAssertEqual(
            googleSignIn.message(computer: "MacBook Pro", language: .zhHans),
            "Google 登录已过期。请重新登录，然后重试。"
        )
    }

    func testARejectedSignInMakesTheComputerLookOfflineAndStillAsksToSignIn() {
        for failure in [signIn, googleSignIn] {
            let said = failure.message(computer: "MacBook Pro", language: .english)
            XCTAssertEqual(state(isOffline: true, failure: failure), failed("Couldn’t load artifacts", said))
            XCTAssertEqual(state(hasRows: true, isOffline: true, failure: failure).lastRow, .failed(said))
        }
    }

    func testWithoutANetworkNobodyCanSignIn() {
        XCTAssertEqual(
            state(isOffline: true, isPhoneOffline: true, failure: googleSignIn),
            failed("Couldn’t load artifacts", "MacBook Pro is offline")
        )
        XCTAssertEqual(
            state(hasRows: true, isPhoneOffline: true, failure: googleSignIn).lastRow,
            .note("MacBook Pro is offline")
        )
    }

    func testWhatTheComputerSaidIsNeverShown() {
        let other = SheetListFailure(kind: .other, detail: "HTTP 500: internal")
        XCTAssertEqual(other.message(computer: "MacBook Pro", language: .english), "MacBook Pro answered with an error.")
        XCTAssertEqual(other.message(computer: "MacBook Pro", language: .zhHans), "MacBook Pro 返回了错误。")
        XCTAssertEqual(other.message(computer: "", language: .english), "Your computer answered with an error.")
    }

    func testWhyInOneLine() {
        func why(_ failure: SheetListFailure, isOffline: Bool, _ language: AppLanguage = .english) -> String {
            failure.why(computer: "MacBook Pro", isOffline: isOffline, language: language)
        }
        XCTAssertEqual(why(noAnswer, isOffline: false), "MacBook Pro didn’t answer.")
        XCTAssertEqual(why(noAnswer, isOffline: true), "MacBook Pro is offline")
        XCTAssertEqual(why(noAnswer, isOffline: true, .zhHans), "MacBook Pro 已离线")
        XCTAssertEqual(why(signIn, isOffline: true), "Sign in again on MacBook Pro, then retry.", "Only this can be done")
    }

    func testAComputerWithoutAName() {
        XCTAssertEqual(noAnswer.message(computer: " ", language: .english), "Your computer didn’t answer.")
        XCTAssertEqual(signIn.message(computer: " ", language: .english), "Sign in again on your computer, then retry.")
        XCTAssertEqual(signIn.message(computer: "", language: .zhHans), "请在你的电脑上重新登录，然后重试。")
        XCTAssertEqual(
            state(hasRows: true, isOffline: true, computer: "").lastRow,
            .note("Your computer is offline")
        )
        XCTAssertEqual(
            state(failure: signIn, computer: ""),
            failed("Couldn’t load artifacts", "Sign in again on your computer, then retry.")
        )
    }

    /// A folder that couldn't be read comes back as words only. A rejected sign-in must not end as an empty folder.
    func testAFailureThatIsOnlyWords() {
        XCTAssertNil(SheetListFailure.from(message: nil))
        XCTAssertNil(SheetListFailure.from(message: "  \n"))
        for words in ["Unauthorized", "Unauthorized (401/403).", "HTTP 401", "http error 403: forbidden", "HTTP 403: /srv/connection-pool"] {
            XCTAssertEqual(SheetListFailure.from(message: words)?.kind, .signIn, words)
        }
        for words in ["The request timed out.", "Host is offline", "The network connection was lost.", "HTTP 503", "HTTP -1: reset"] {
            XCTAssertEqual(SheetListFailure.from(message: words)?.kind, .noAnswer, words)
        }
        XCTAssertEqual(SheetListFailure.from(message: "HTTP 500: internal")?.kind, .other)
        // The name of a folder says nothing about the reason.
        for words in [
            "HTTP 500: open /Users/dev/app-403: permission denied",
            "HTTP 500: /srv/connection-pool is offline",
            "Couldn’t read /Users/dev/app-403",
            "Couldn’t read /srv/connection-pool",
        ] {
            XCTAssertEqual(SheetListFailure.from(message: words)?.kind, .other, words)
        }
        let google = SheetListFailure.from(message: "Session expired", needsGoogleSignIn: true)
        XCTAssertEqual(google?.kind, .signIn)
        XCTAssertEqual(google?.message(computer: "MacBook Pro", language: .english), googleSignIn.message(computer: "MacBook Pro", language: .english))
    }

    /// A list every computer should have: one that doesn't know the request has answered with an error.
    func testAnUnknownRequestCanBeShownAsAnError() {
        let unknown = AntigravityRPCError.httpError(
            statusCode: 404, body: #"{"code":"unimplemented","message":"not implemented"}"#
        )
        XCTAssertNil(SheetListFailure.from(unknown))
        XCTAssertEqual(SheetListFailure.toShow(unknown).kind, .other)
    }

    func testAnExpiredGoogleSignInIsNoRefusalOfTheComputer() {
        XCTAssertFalse(googleSignIn.isRefusal, "The Google sign-in ran out: the computer refused nothing")
        XCTAssertTrue(googleSignIn.isGoogleSignIn)
        XCTAssertTrue(SheetListFailure(kind: .signIn).isRefusal)
        XCTAssertFalse(SheetListFailure(kind: .signIn).isGoogleSignIn, "Signing in to Google changes nothing there")
        XCTAssertFalse(SheetListFailure(kind: .other).isRefusal)
        XCTAssertFalse(SheetListFailure(kind: .other, isHostRefusal: false).isGoogleSignIn)
    }
}
