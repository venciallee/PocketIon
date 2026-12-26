import SwiftUI
import AntigravityData

/// App-level transient result toast rendered in Liquid Glass.
/// 40pt height, 15pt leading glyph (or spinner for `.progress`), 14/600 text,
/// optional hairline + action button. Supports swipe-down dismissal.
public struct PocketIonToast: View {
    public let feedback: ActionFeedback
    public let isChinese: Bool
    public let onAction: () -> Void
    public let onDismiss: () -> Void

    @State private var dragOffsetY: CGFloat = 0

    public init(
        feedback: ActionFeedback,
        isChinese: Bool,
        onAction: @escaping () -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.feedback = feedback
        self.isChinese = isChinese
        self.onAction = onAction
        self.onDismiss = onDismiss
    }

    private var glyphColor: Color {
        switch feedback.tone {
        case .error:
            return AntigravityTheme.statusError
        case .progress, .success, .neutral:
            return AntigravityTheme.inkReading
        }
    }

    public var body: some View {
        HStack(spacing: 8) {
            if feedback.tone == .progress {
                ProgressView()
                    .controlSize(.small)
                    .tint(AntigravityTheme.inkReading)
                    .frame(width: 15, height: 15)
            } else {
                Image(systemName: feedback.sfSymbolName)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(glyphColor)
                    .accessibilityHidden(true)
            }

            Text(feedback.localizedText(isChinese: isChinese))
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(2)
                .truncationMode(.tail)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.vertical, 6)

            if let action = feedback.action {
                Rectangle()
                    .fill(AntigravityTheme.glassHairline)
                    .frame(width: 1, height: 18)
                    .accessibilityHidden(true)

                Button {
                    onAction()
                } label: {
                    Text(action.localizedLabel(isChinese: isChinese))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .lineLimit(1)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("pocketion-action-toast-button")
            }
        }
        .padding(.horizontal, 14)
        .frame(minHeight: 40)
        .background(toastBackground)
        .overlay(
            Capsule()
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .shadow(color: AntigravityTheme.glassShadow, radius: 14, x: 0, y: 6)
        .offset(y: max(0, dragOffsetY))
        .gesture(
            DragGesture(minimumDistance: 8)
                .onChanged { value in
                    if value.translation.height > 0 {
                        dragOffsetY = value.translation.height
                    }
                }
                .onEnded { value in
                    if value.translation.height > 18 || value.predictedEndTranslation.height > 44 {
                        onDismiss()
                    }
                    dragOffsetY = 0
                }
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("pocketion-action-toast")
        // With VoiceOver a toast with a button stays: a scrub with two fingers closes it, as the swipe does.
        .accessibilityAction(.escape, onDismiss)
    }

    @ViewBuilder
    private var toastBackground: some View {
        #if os(iOS) && compiler(>=6.2)
        if #available(iOS 26.0, *) {
            Capsule()
                .fill(.clear)
                .glassEffect(.regular, in: .capsule)
        } else {
            ZStack {
                Capsule().fill(.ultraThinMaterial)
                Capsule().fill(AntigravityTheme.surfacePopover.opacity(0.88))
            }
        }
        #else
        ZStack {
            Capsule().fill(.ultraThinMaterial)
            Capsule().fill(AntigravityTheme.surfacePopover.opacity(0.88))
        }
        #endif
    }
}
