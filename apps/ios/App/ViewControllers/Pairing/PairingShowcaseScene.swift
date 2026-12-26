import SwiftUI
import AntigravityData

/// Pairing in the states a simulator doesn't get into by itself: with a camera, with somebody else's code, without a
/// network, without a camera, and Welcome after the link has expired. All codes are made up.
struct PairingShowcaseScene: View {
    let store: AntigravitySessionStore
    let showcaseCase: ShowcaseSceneCase

    @State private var acceptedCode: String?
    @State private var isScannerShown = true

    private let code = "https://antigravity.google.com/r/11111111-2222-3333-4444-555555555555"

    var body: some View {
        if showcaseCase == .linkExpired {
            AntigravityWelcomeView(store: store)
                .onAppear { store.connectionStatusText = "Google Sign-In Expired" }
        } else {
            AntigravityTheme.canvasObsidian
                .ignoresSafeArea()
                .overlay { accepted }
                .onAppear { store.isDeviceNetworkReachable = !isOffline }
                .sheet(isPresented: $isScannerShown) {
                    RemoteControlQRScannerSheet(
                        store: store,
                        showcase: showcase,
                        onScannedQR: { scanned in
                            acceptedCode = scanned
                            isScannerShown = false
                        },
                        onDismiss: { isScannerShown = false }
                    )
                }
        }
    }

    @ViewBuilder
    private var accepted: some View {
        if let acceptedCode {
            Text(verbatim: acceptedCode)
                .accessibilityIdentifier("showcase-accepted-code")
        }
    }

    private var isOffline: Bool { showcaseCase == .pairQROffline || showcaseCase == .pairQRNoCameraOffline }

    private var showcase: RemoteControlQRScannerSheet.Showcase {
        switch showcaseCase {
        case .pairQRForeign: return .init(scan: PairingScan(notice: .foreignCode))
        case .pairQROffline, .pairQRBackOnline: return .init(scan: PairingScan(code: code, notice: .noNetwork))
        case .pairQRNoCamera: return .init(hasCamera: false)
        case .pairQRNoCameraOffline:
            return .init(scan: PairingScan(code: code, notice: .noNetwork, source: .picture), hasCamera: false)
        default: return .init()
        }
    }
}
