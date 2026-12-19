import XCTest
import AntigravityData

final class KeychainIsolationTests: XCTestCase {
    @MainActor
    func testUnitTestsKeepSecretsLocalToEachStore() async {
        guard KeychainStore.usesInMemorySecrets else { return XCTFail("Unit tests must never use the system keychain") }
        let store = KeychainStore()
        let other = KeychainStore()
        let key = "test-secret"
        await store.storeSecret("sample", forKey: key)
        let saved = await store.readSecret(forKey: key)
        let unrelated = await other.readSecret(forKey: key)
        XCTAssertEqual(saved, "sample")
        XCTAssertNil(unrelated)
        XCTAssertNil(KeychainStore.peekSavedHostLaunchHintSync())
        await store.removeSecret(forKey: key)
        let removed = await store.readSecret(forKey: key)
        XCTAssertNil(removed)
    }
}
