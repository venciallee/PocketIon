import Foundation
import Testing
@testable import AntigravityData

@MainActor
struct SignInComputerNameTests {
    private let relay = "https://antigravity.google.com"
    private let store = AntigravitySessionStore.makeESDDVerificationStore()

    @Test func theOpenComputerHasItsName() {
        #expect(store.activeHost.hostname == "MacBook Pro")
        #expect(store.signInComputerName(relayURL: "\(relay)/r/\(store.activeHost.instanceId)") == "MacBook Pro")
    }

    @Test func aSignInWithoutAComputerIsForTheOpenOne() {
        #expect(store.signInComputerName(relayURL: relay) == "MacBook Pro")
        #expect(store.signInComputerName(relayURL: "") == "MacBook Pro")
    }

    @Test func anotherKnownComputerHasItsOwnName() {
        store.availableRelayInstances = [
            RelayInstanceInfo(
                uuid: "office-imac", name: "Office iMac", version: "2.35.0", supportsChunking: true, status: .connected
            ),
        ]
        #expect(store.signInComputerName(relayURL: "\(relay)/r/office-imac") == "Office iMac")
    }

    @Test func anUnknownComputerNeverHasTheNameOfTheOpenOne() {
        #expect(store.signInComputerName(relayURL: "\(relay)/r/0f0f0f0f-1a1a-2b2b-3c3c-4d4d4d4d4d4d") == nil)
    }
}
