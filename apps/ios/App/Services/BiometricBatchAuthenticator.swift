import Foundation
#if canImport(LocalAuthentication)
import LocalAuthentication
#endif

/// Authenticates the user once via Face ID / Touch ID / device passcode before dispatching
/// a batch approval from `ApproveAllSheet`.
@MainActor
public enum BiometricBatchAuthenticator {
    public static func authenticate(
        localizedReason: String,
        isVerificationMode: Bool
    ) async -> Bool {
        if isVerificationMode {
            return true
        }
        #if canImport(LocalAuthentication)
        let context = LAContext()
        var authError: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &authError) else {
            // Headless simulators or devices without biometrics/passcode fall through safely.
            return true
        }
        do {
            return try await context.evaluatePolicy(
                .deviceOwnerAuthentication,
                localizedReason: localizedReason
            )
        } catch {
            return false
        }
        #else
        return true
        #endif
    }
}
