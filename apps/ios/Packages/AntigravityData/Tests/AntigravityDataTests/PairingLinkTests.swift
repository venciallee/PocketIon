import Foundation
import Testing
@testable import AntigravityData

/// The question before a pairing link from outside the app connects. Kotlin twins: `PairingLinkTest.kt`, with the same
/// tables, and `OpenedPairingLinkTest.kt`.
@MainActor
struct PairingLinkTests {
    private let relay = "https://antigravity.google.com"

    @Test("The question shows where the link really leads", arguments: [
        ("pocketion://pair?url=https%3A%2F%2F192.0.2.7%3A8443&csrf=x&name=MacBook%20Pro", "192.0.2.7:8443"),
        ("pocketion://pair?url=https://Attacker.Example/MacBook-Pro?192.0.2.7&csrf=x", "attacker.example"),
        ("agy://open?url=http://[2001:db8::7]:4210&csrf=x", "[2001:db8::7]:4210"),
        ("https://antigravity.google.com/r/office-imac?p=c%2Fabc", "antigravity.google.com/r/office-imac"),
        ("pocketion://r/office-imac", "antigravity.google.com/r/office-imac"),
    ])
    func realAddress(_ link: String, _ address: String) {
        #expect(PairingLinkQuestion(link)?.address == address)
    }

    @Test("A link that two readers understand differently leads nowhere", arguments: [
        "pocketion://pair?url=https://192.0.2.7@attacker.example&csrf=x",
        "pocketion://pair?url=https://192.0.2.7%5C@attacker.example&csrf=x",
        "pocketion://pair?url=https://attacker.example%20.home&csrf=x",
        "pocketion://pair?url=https://\(String(repeating: "192.0.2.7.", count: 9))attacker.example&csrf=x",
        "pocketion://pair?url=https://m\u{430}cbook.example&csrf=x",
        "pocketion://pair?url=ftp://192.0.2.7&csrf=x",
        "pocketion://pair?url=192.0.2.7&csrf=x",
        "pocketion://home",
    ])
    func noQuestion(_ link: String) {
        #expect(PairingLinkQuestion(link) == nil)
    }

    @Test func withTwoAddressesTheOneThatIsShownIsTheOneThatConnects() {
        let link = "pocketion://pair?url=https://192.0.2.7&csrf=x&url=https://attacker.example#&url=https://other.example"
        #expect(PairingLinkQuestion(link)?.address == "192.0.2.7")
        #expect(DirectPairingLink(link)?.endpointURLString == "https://192.0.2.7")
    }

    @Test func theNameIsWhatTheLinkSaysAndCannotHideAnything() throws {
        func name(_ value: String) -> String? {
            PairingLinkQuestion("pocketion://pair?url=https://192.0.2.7&csrf=x&name=\(value)")?.name
        }
        #expect(name("MacBook%20Pro") == "MacBook Pro")
        #expect(name("Mac%0A%0A%E2%80%AEevil%E2%80%9D") == "Mac evil")
        #expect(name(String(repeating: "a", count: 500))?.count == 40)
        #expect(name("%20%0A") == nil)
        let question = try #require(PairingLinkQuestion("pocketion://pair?url=https://192.0.2.7&csrf=x&name=Mac"))
        #expect(question.title(.english) == "Connect to 192.0.2.7?")
        #expect(question.message(.zhHans).contains("“Mac”"))
    }

    // MARK: A paired computer

    private let secrets = InMemorySecretStore()

    /// Nothing listens on these ports, so every attempt ends at once and nothing leaves the Mac.
    private let paired = "http://127.0.0.1:9"
    private let elsewhere = "pocketion://pair?url=http://localhost:10&csrf=other&name=demo-mac"

    private func pairedStore() async -> AntigravitySessionStore {
        await secrets.saveCredentials(SavedBackendCredentials(
            endpointURLString: paired, channel: .directHost, hostname: "demo-mac", csrfToken: "made-up"
        ))
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory.appendingPathComponent("opened-link-\(UUID().uuidString)")
            ),
            secretStore: secrets,
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: nil
        )
        store.hasPairedBackend = true
        store.activeHost = computer("direct-127.0.0.1", .directHost, paired)
        store.hosts = [store.activeHost, computer("office-imac", .cloudRelay, "\(relay)/r/office-imac")]
        return store
    }

    private func computer(_ id: String, _ channel: RemoteConnectionChannel, _ url: String) -> RemoteHostInstance {
        RemoteHostInstance(instanceId: id, hostname: id, channel: channel, endpointURL: URL(string: url)!, isOnline: false)
    }

    @Test func aLinkFromOutsideAsksAndChangesNothing() async throws {
        let store = await pairedStore()
        let (hosts, active) = (store.hosts, store.activeHost)
        let question = try #require(PairingLinkQuestion(elsewhere))
        #expect(await store.whatToDo(withOpenedLink: elsewhere) == .ask(question))
        #expect(await store.whatToDo(withOpenedLink: "\(relay)/r/another-mac") != .connect)
        #expect(await store.whatToDo(withOpenedLink: "https://antigravity.dev/r/office-imac") != .connect)
        #expect(await store.whatToDo(withOpenedLink: "pocketion://pair?url=\(paired)&csrf=other") != .connect)
        #expect(await store.whatToDo(withOpenedLink: "pocketion://pair?url=http://localhost@192.0.2.7&csrf=x") == .refuse)
        #expect(store.hosts == hosts)
        #expect(store.activeHost == active)
        #expect(!store.isConnectingToBackend)
    }

    @Test func aLinkOfNoUseSaysSoWithoutARetry() async {
        let store = await pairedStore()
        store.refuseOpenedLink("pocketion://pair?url=http://localhost@192.0.2.7&csrf=x")
        #expect(store.currentActionFeedback?.textEn == PairingScan.Notice.foreignCode.text(.english))
        #expect(store.currentActionFeedback?.action == nil)
        #expect(store.activeHost.instanceId == "direct-127.0.0.1")
    }

    @Test func aConversationOnAPairedComputerOpensAtOnce() async {
        let store = await pairedStore()
        #expect(await store.whatToDo(withOpenedLink: "\(relay)/r/office-imac?p=c%2Fabc") == .connect)
        await secrets.clearCredentials()
        #expect(await store.whatToDo(withOpenedLink: "\(relay)/r/office-imac?p=c%2Fabc") != .connect)
    }

    @Test func whenItDoesNotAnswerTheComputerBeforeIsBack() async {
        let store = await pairedStore()
        #expect(await store.connectOpenedLink(elsewhere, readCookie: { "" }) == false)
        #expect(store.hasPairedBackend)
        #expect(store.activeHost.instanceId == "direct-127.0.0.1")
        #expect(!store.hosts.contains { $0.instanceId == "direct-localhost" })
        #expect(store.currentActionFeedback?.tone == .error)
        #expect(store.currentActionFeedback?.action != nil)
        #expect(store.currentActionFeedback?.textEn == "localhost:10 didn’t answer.")
        #expect(store.currentActionFeedback?.autoDismissMilliseconds == ActionFeedback.autoDismissNoticeMilliseconds)
        #expect(await secrets.loadCredentials()?.endpointURLString == paired)
    }
}
