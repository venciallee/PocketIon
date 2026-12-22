import SwiftUI
import AntigravityData
import UIKit
import ObjectiveC

/// THROWAWAY experiment (reverted before the PR): which menu construction survives live updates?
@MainActor
enum MenuExperiment {
    static let arm = ProcessInfo.processInfo.environment["ANTIGRAVITY_MENU_ARM"] ?? "content"
    static var contentBuilds = 0
    static var visibleUpdates = 0
    static var setMenuCalls = 0
    static var lastSignature = ""
    static var signatureChanges = 0
    private static var installed = false
    private static var lastTick = ""

    static func log(_ message: String) {
        NSLog("[MENUDIAG] arm=%@ %@ builds=%d visibleUpdates=%d setMenu=%d sigChanges=%d",
              arm, message, contentBuilds, visibleUpdates, setMenuCalls, signatureChanges)
    }

    static func noteBuild(_ groups: [ConversationMenuGroup]) {
        install()
        contentBuilds += 1
        let signature = groups.flatMap(\.items).map { "\($0.id.rawValue):\($0.labelEn):\($0.subtitle ?? "")" }.joined(separator: ",")
        if signature != lastSignature {
            signatureChanges += 1
            lastSignature = signature
        }
    }

    private static func install() {
        guard !installed else { return }
        installed = true
        swizzle(UIContextMenuInteraction.self, "updateVisibleMenuWithBlock:") { visibleUpdates += 1 }
        swizzle(UIButton.self, "setMenu:") { setMenuCalls += 1 }
        Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { _ in
            MainActor.assumeIsolated {
                let now = "\(contentBuilds)/\(visibleUpdates)/\(setMenuCalls)"
                if now != lastTick { lastTick = now; log("tick") }
            }
        }
    }

    private static func swizzle(_ cls: AnyClass, _ name: String, _ note: @escaping @MainActor () -> Void) {
        let selector = NSSelectorFromString(name)
        guard let method = class_getInstanceMethod(cls, selector) else {
            NSLog("[MENUDIAG] missing %@", name)
            return
        }
        typealias Original = @convention(c) (AnyObject, Selector, UnsafeRawPointer?) -> Void
        let original = unsafeBitCast(method_getImplementation(method), to: Original.self)
        let replacement: @convention(block) (AnyObject, UnsafeRawPointer?) -> Void = { object, argument in
            MainActor.assumeIsolated { note() }
            original(object, selector, argument)
        }
        method_setImplementation(method, imp_implementationWithBlock(replacement))
    }
}

struct MenuExperimentButton: View, Equatable {
    let snapshot: ChatOverflowMenuSnapshot
    let onSelect: (ConversationMenuItemID, ForkConversationTarget?, ChatOverflowMenuSnapshot) -> Void
    let freeze: Bool
    @State private var openSnapshot: ChatOverflowMenuSnapshot?

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.snapshot == rhs.snapshot && lhs.freeze == rhs.freeze
    }

    var body: some View {
        Menu {
            ChatOverflowMenuContent(snapshot: freeze ? (openSnapshot ?? snapshot) : snapshot, onSelect: onSelect)
                .equatable()
                .onAppear {
                    MenuExperiment.log("appear")
                    if freeze { openSnapshot = snapshot }
                }
                .onDisappear {
                    MenuExperiment.log("disappear")
                    if freeze { openSnapshot = nil }
                }
        } label: {
            MenuExperimentLabel()
        }
    }
}

struct MenuExperimentLabel: View {
    var body: some View {
        Image(systemName: "ellipsis")
            .font(.system(size: 17, weight: .medium))
            .foregroundStyle(AntigravityTheme.inkReading)
            .frame(
                width: PocketIonMetrics.GlassControl.iconButtonSize,
                height: PocketIonMetrics.GlassControl.iconButtonSize
            )
            .antigravityLiquidGlass(in: Circle(), isInteractive: true)
            .contentShape(Circle())
    }
}
