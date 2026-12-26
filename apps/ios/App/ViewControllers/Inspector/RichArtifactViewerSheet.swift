import SwiftUI
import AntigravityData
#if canImport(PDFKit)
import PDFKit
#endif
#if canImport(WebKit)
import WebKit
#endif
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Unified Full-Screen Zoom Transition

private struct PocketIonZoomDestinationModifier<SourceID: Hashable>: ViewModifier {
    let sourceID: SourceID
    let namespace: Namespace.ID

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isReducedMotionVisible: Bool = false

    func body(content: Content) -> some View {
        #if os(iOS)
        if #available(iOS 18.0, *), !reduceMotion {
            content
                .navigationTransition(.zoom(sourceID: sourceID, in: namespace))
        } else if #available(iOS 27.0, *) {
            content
                .navigationTransition(.crossFade)
        } else {
            content
                .opacity(reduceMotion ? (isReducedMotionVisible ? 1 : 0) : 1)
                .onAppear {
                    guard reduceMotion else { return }
                    withAnimation(.easeInOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)) {
                        isReducedMotionVisible = true
                    }
                }
        }
        #else
        content
        #endif
    }
}

/// The card that a full-screen viewer grows out of, for a viewer that is presented by the screen around the card.
public struct PocketIonZoomSource: Hashable, Sendable {
    let id: String
    let namespace: Namespace.ID
}

private struct PocketIonFadingCoverModifier<Value: Equatable>: ViewModifier {
    let value: Value

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content.transaction(value: value) { transaction in
            if reduceMotion, #unavailable(iOS 27.0) { transaction.disablesAnimations = true }
        }
    }
}

public extension View {
    /// Before iOS 27 a cover only slides. Under Reduce Motion it comes without that, and what is on it fades in. `value`
    /// is what the cover is presented by.
    func pocketIonCoverFadesUnderReduceMotion<Value: Equatable>(value: Value) -> some View {
        modifier(PocketIonFadingCoverModifier(value: value))
    }

    /// Marks an inline card or attachment chip as the source of an iOS 18+ interactive
    /// `.navigationTransition(.zoom)` full-screen preview.
    @ViewBuilder
    func pocketIonZoomTransitionSource<ID: Hashable>(
        id: ID,
        in namespace: Namespace.ID?
    ) -> some View {
        #if os(iOS)
        if #available(iOS 18.0, *), let namespace {
            self.matchedTransitionSource(id: id, in: namespace)
        } else {
            self
        }
        #else
        self
        #endif
    }

    /// Applies the shared iOS 18+ interactive zoom-out shrink transition on a full-screen viewer,
    /// falling back to a fade when Reduce Motion is enabled: the system's from iOS 27 on, before that our own of 200 ms.
    func pocketIonZoomTransitionDestination<ID: Hashable>(
        sourceID: ID,
        in namespace: Namespace.ID
    ) -> some View {
        modifier(PocketIonZoomDestinationModifier(sourceID: sourceID, namespace: namespace))
    }

    func pocketIonZoomTransitionDestination(from source: PocketIonZoomSource) -> some View {
        pocketIonZoomTransitionDestination(sourceID: source.id, in: source.namespace)
    }
}

// MARK: - Unified Full-Screen Document / Embed / Table / Diagram Viewer Frame

/// Controls whether content scrolls underneath the floating glass top bar (long-form documents)
/// or starts cleanly below it (interactive WebViews, pinned-header tables, zoomable canvases).
public enum PocketIonDocumentTopBarPlacement: Sendable, Equatable {
    case floatingOverlay
    case dockedAboveContent
}

/// Trailing Share control style for `PocketIonDocumentViewerFrame`.
public enum PocketIonDocumentShareAction {
    case none
    case text(String)
    case action(() -> Void)

    var hasButton: Bool {
        switch self {
        case .none:
            return false
        case .text(let value):
            return !value.isEmpty
        case .action:
            return true
        }
    }
}

/// Shared reusable full-screen viewer container used across every document, long-text message,
/// HTML/SVG/PDF/video/code embed, wide table, and Mermaid diagram viewer:
/// obsidian canvas, Liquid Glass top bar (`✕` / `<`, centered title + subtitle, optional trailing
/// actions + Share button), and optional bottom-right floating glass Edit/Copy capsule.
public struct PocketIonDocumentViewerFrame<TrailingExtra: View, Content: View>: View {
    public let title: String
    public let subtitle: String
    public let titleTruncationMode: Text.TruncationMode
    public let closeSystemImage: String
    public let closeIconSize: CGFloat
    public let closeAccessibilityLabel: String
    public let closeAccessibilityIdentifier: String
    public let onClose: (() -> Void)?
    public let shareAction: PocketIonDocumentShareAction
    public let shareAccessibilityLabel: String
    public let shareAccessibilityIdentifier: String
    public let showsCopyDock: Bool
    public let didCopy: Bool
    public let copyAccessibilityLabel: String
    public let copyAccessibilityIdentifier: String
    public let onCopy: () -> Void
    public let editAccessibilityLabel: String
    public let editAccessibilityIdentifier: String
    public let onEdit: (() -> Void)?
    public let topBarPlacement: PocketIonDocumentTopBarPlacement
    public let usesSymmetricOverlayTitle: Bool
    public let canvasColor: Color
    public let containerAccessibilityIdentifier: String?
    @ViewBuilder public let trailingExtra: () -> TrailingExtra
    @ViewBuilder public let content: () -> Content

    @Environment(\.dismiss) private var dismiss

    public init(
        title: String,
        subtitle: String,
        titleTruncationMode: Text.TruncationMode = .tail,
        closeSystemImage: String = "xmark",
        closeIconSize: CGFloat = 16,
        closeAccessibilityLabel: String,
        closeAccessibilityIdentifier: String,
        onClose: (() -> Void)? = nil,
        shareAction: PocketIonDocumentShareAction = .none,
        shareAccessibilityLabel: String = "Share",
        shareAccessibilityIdentifier: String = "btn-document-viewer-share",
        showsCopyDock: Bool = false,
        didCopy: Bool = false,
        copyAccessibilityLabel: String = "Copy",
        copyAccessibilityIdentifier: String = "btn-document-viewer-copy",
        onCopy: @escaping () -> Void = {},
        editAccessibilityLabel: String = "Edit",
        editAccessibilityIdentifier: String = "btn-long-text-edit",
        onEdit: (() -> Void)? = nil,
        topBarPlacement: PocketIonDocumentTopBarPlacement = .floatingOverlay,
        usesSymmetricOverlayTitle: Bool = TrailingExtra.self != EmptyView.self,
        canvasColor: Color = AntigravityTheme.canvasObsidian,
        containerAccessibilityIdentifier: String? = nil,
        @ViewBuilder trailingExtra: @escaping () -> TrailingExtra,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.title = title
        self.subtitle = subtitle
        self.titleTruncationMode = titleTruncationMode
        self.closeSystemImage = closeSystemImage
        self.closeIconSize = closeIconSize
        self.closeAccessibilityLabel = closeAccessibilityLabel
        self.closeAccessibilityIdentifier = closeAccessibilityIdentifier
        self.onClose = onClose
        self.shareAction = shareAction
        self.shareAccessibilityLabel = shareAccessibilityLabel
        self.shareAccessibilityIdentifier = shareAccessibilityIdentifier
        self.showsCopyDock = showsCopyDock
        self.didCopy = didCopy
        self.copyAccessibilityLabel = copyAccessibilityLabel
        self.copyAccessibilityIdentifier = copyAccessibilityIdentifier
        self.onCopy = onCopy
        self.editAccessibilityLabel = editAccessibilityLabel
        self.editAccessibilityIdentifier = editAccessibilityIdentifier
        self.onEdit = onEdit
        self.topBarPlacement = topBarPlacement
        self.usesSymmetricOverlayTitle = usesSymmetricOverlayTitle
        self.canvasColor = canvasColor
        self.containerAccessibilityIdentifier = containerAccessibilityIdentifier
        self.trailingExtra = trailingExtra
        self.content = content
    }

    public var body: some View {
        Group {
            switch topBarPlacement {
            case .floatingOverlay:
                ZStack(alignment: .top) {
                    canvasColor.ignoresSafeArea()

                    content()
                        .frame(maxWidth: .infinity, maxHeight: .infinity)

                    topBar
                        .antigravityTopChromeBackdrop(fadeHeight: 14)
                }
            case .dockedAboveContent:
                VStack(spacing: 0) {
                    topBar

                    content()
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                }
                .background(canvasColor.ignoresSafeArea())
            }
        }
        .overlay(alignment: .bottomTrailing) {
            if showsCopyDock {
                PocketIonDocumentActions(
                    didCopy: didCopy,
                    copyAccessibilityLabel: copyAccessibilityLabel,
                    copyAccessibilityIdentifier: copyAccessibilityIdentifier,
                    onCopy: onCopy,
                    editAccessibilityLabel: editAccessibilityLabel,
                    editAccessibilityIdentifier: editAccessibilityIdentifier,
                    onEdit: onEdit
                )
            }
        }
        #if os(iOS)
        .toolbar(.hidden, for: .navigationBar)
        #endif
        .modifier(OptionalViewerContainerAccessibilityModifier(identifier: containerAccessibilityIdentifier))
    }

    private var titleStack: some View {
        VStack(spacing: PocketIonSpacing.s2) {
            Text(verbatim: title)
                .pocketIonFont(.calloutSemibold, maxPointSize: 19)
                .fontWeight(.bold)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)

            if !subtitle.isEmpty {
                Text(verbatim: subtitle)
                    .pocketIonFont(.caption1, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
            }
        }
        .truncationMode(titleTruncationMode)
        .multilineTextAlignment(.center)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }

    @ViewBuilder
    private var shareButton: some View {
        switch shareAction {
        case .text(let shareText) where !shareText.isEmpty:
            ShareLink(item: shareText) {
                Image(systemName: "square.and.arrow.up")
                    .font(.system(size: 17, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(
                        width: PocketIonMetrics.GlassControl.iconButtonSize,
                        height: PocketIonMetrics.GlassControl.iconButtonSize
                    )
                    .antigravityLiquidGlass(in: Circle(), isInteractive: true)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(shareAccessibilityLabel)
            .accessibilityIdentifier(shareAccessibilityIdentifier)
        case .action(let action):
            AntigravityGlassIconButton(
                systemImage: "square.and.arrow.up",
                diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                iconSize: 17,
                iconWeight: .medium,
                accessibilityLabel: shareAccessibilityLabel,
                accessibilityIdentifier: shareAccessibilityIdentifier,
                action: action
            )
        default:
            EmptyView()
        }
    }

    private var topBar: some View {
        let closeButton = AntigravityGlassIconButton(
            systemImage: closeSystemImage,
            diameter: PocketIonMetrics.GlassControl.iconButtonSize,
            iconSize: closeIconSize,
            iconWeight: .semibold,
            accessibilityLabel: closeAccessibilityLabel,
            accessibilityIdentifier: closeAccessibilityIdentifier
        ) {
            if let onClose {
                onClose()
            } else {
                dismiss()
            }
        }
        let trailingHorizontalInset = PocketIonMetrics.GlassControl.iconButtonSize * 2 + PocketIonSpacing.s16
        let topPadding = topBarPlacement == .floatingOverlay ? PocketIonSpacing.s10 : PocketIonSpacing.s8
        let bottomPadding = topBarPlacement == .floatingOverlay ? PocketIonSpacing.s4 : PocketIonSpacing.s16

        return Group {
            if usesSymmetricOverlayTitle {
                HStack(spacing: PocketIonSpacing.s8) {
                    closeButton
                    Spacer(minLength: 0)
                    AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
                        HStack(spacing: PocketIonSpacing.s8) {
                            trailingExtra()
                            shareButton
                        }
                    }
                }
                .overlay {
                    titleStack
                        .padding(.horizontal, trailingHorizontalInset)
                }
            } else {
                AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
                    HStack(spacing: PocketIonSpacing.s8) {
                        closeButton

                        titleStack
                            .frame(maxWidth: .infinity)

                        if shareAction.hasButton {
                            shareButton
                        } else {
                            Color.clear
                                .frame(
                                    width: PocketIonMetrics.GlassControl.iconButtonSize,
                                    height: PocketIonMetrics.GlassControl.iconButtonSize
                                )
                        }
                    }
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, topPadding)
        .padding(.bottom, bottomPadding)
    }
}

/// The floating buttons at the bottom right of a document: Edit, if it can be edited, and Copy.
private struct PocketIonDocumentActions: View {
    let didCopy: Bool
    let copyAccessibilityLabel: String
    let copyAccessibilityIdentifier: String
    let onCopy: () -> Void
    var editAccessibilityLabel: String = ""
    var editAccessibilityIdentifier: String = ""
    var onEdit: (() -> Void)?

    var body: some View {
        HStack(spacing: PocketIonSpacing.s4) {
            if let onEdit {
                PocketIonSheetNestedIconButton(
                    systemImage: "pencil",
                    diameter: 40,
                    iconSize: 16,
                    iconWeight: .medium,
                    iconTint: AntigravityTheme.inkReading,
                    accessibilityLabel: editAccessibilityLabel,
                    accessibilityIdentifier: editAccessibilityIdentifier,
                    action: onEdit
                )
            }
            PocketIonSheetNestedIconButton(
                systemImage: didCopy ? "checkmark" : "doc.on.doc",
                diameter: 40,
                iconSize: 16,
                iconWeight: .medium,
                iconTint: didCopy ? PocketIonAccentSlot.emerald.textColor : AntigravityTheme.inkReading,
                accessibilityLabel: copyAccessibilityLabel,
                accessibilityIdentifier: copyAccessibilityIdentifier,
                action: onCopy
            )
        }
        .padding(.horizontal, PocketIonSpacing.s6)
        .frame(height: 52)
        .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
        .padding(.trailing, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s20)
    }
}

public extension PocketIonDocumentViewerFrame where TrailingExtra == EmptyView {
    init(
        title: String,
        subtitle: String,
        titleTruncationMode: Text.TruncationMode = .tail,
        closeSystemImage: String = "xmark",
        closeIconSize: CGFloat = 16,
        closeAccessibilityLabel: String,
        closeAccessibilityIdentifier: String,
        onClose: (() -> Void)? = nil,
        shareText: String?,
        shareAccessibilityLabel: String,
        shareAccessibilityIdentifier: String,
        showsCopyDock: Bool = false,
        didCopy: Bool = false,
        copyAccessibilityLabel: String = "Copy",
        copyAccessibilityIdentifier: String = "btn-document-viewer-copy",
        onCopy: @escaping () -> Void = {},
        editAccessibilityLabel: String = "Edit",
        editAccessibilityIdentifier: String = "btn-long-text-edit",
        onEdit: (() -> Void)? = nil,
        topBarPlacement: PocketIonDocumentTopBarPlacement = .floatingOverlay,
        canvasColor: Color = AntigravityTheme.canvasObsidian,
        containerAccessibilityIdentifier: String? = nil,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.init(
            title: title,
            subtitle: subtitle,
            titleTruncationMode: titleTruncationMode,
            closeSystemImage: closeSystemImage,
            closeIconSize: closeIconSize,
            closeAccessibilityLabel: closeAccessibilityLabel,
            closeAccessibilityIdentifier: closeAccessibilityIdentifier,
            onClose: onClose,
            shareAction: shareText.map { $0.isEmpty ? .none : .text($0) } ?? .none,
            shareAccessibilityLabel: shareAccessibilityLabel,
            shareAccessibilityIdentifier: shareAccessibilityIdentifier,
            showsCopyDock: showsCopyDock,
            didCopy: didCopy,
            copyAccessibilityLabel: copyAccessibilityLabel,
            copyAccessibilityIdentifier: copyAccessibilityIdentifier,
            onCopy: onCopy,
            editAccessibilityLabel: editAccessibilityLabel,
            editAccessibilityIdentifier: editAccessibilityIdentifier,
            onEdit: onEdit,
            topBarPlacement: topBarPlacement,
            usesSymmetricOverlayTitle: false,
            canvasColor: canvasColor,
            containerAccessibilityIdentifier: containerAccessibilityIdentifier,
            trailingExtra: { EmptyView() },
            content: content
        )
    }

    init(
        title: String,
        subtitle: String,
        titleTruncationMode: Text.TruncationMode = .tail,
        closeSystemImage: String = "xmark",
        closeIconSize: CGFloat = 16,
        closeAccessibilityLabel: String,
        closeAccessibilityIdentifier: String,
        onClose: (() -> Void)? = nil,
        shareAction: PocketIonDocumentShareAction = .none,
        shareAccessibilityLabel: String = "Share",
        shareAccessibilityIdentifier: String = "btn-document-viewer-share",
        topBarPlacement: PocketIonDocumentTopBarPlacement = .floatingOverlay,
        canvasColor: Color = AntigravityTheme.canvasObsidian,
        containerAccessibilityIdentifier: String? = nil,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.init(
            title: title,
            subtitle: subtitle,
            titleTruncationMode: titleTruncationMode,
            closeSystemImage: closeSystemImage,
            closeIconSize: closeIconSize,
            closeAccessibilityLabel: closeAccessibilityLabel,
            closeAccessibilityIdentifier: closeAccessibilityIdentifier,
            onClose: onClose,
            shareAction: shareAction,
            shareAccessibilityLabel: shareAccessibilityLabel,
            shareAccessibilityIdentifier: shareAccessibilityIdentifier,
            topBarPlacement: topBarPlacement,
            usesSymmetricOverlayTitle: false,
            canvasColor: canvasColor,
            containerAccessibilityIdentifier: containerAccessibilityIdentifier,
            trailingExtra: { EmptyView() },
            content: content
        )
    }
}

private struct OptionalViewerContainerAccessibilityModifier: ViewModifier {
    let identifier: String?

    func body(content: Content) -> some View {
        if let identifier, !identifier.isEmpty {
            // Without `.contain` the container id replaces the ids of Close / Share / Edit / Copy.
            content
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier(identifier)
        } else {
            content
        }
    }
}

/// Native v2 Artifact Viewer (`105_iOS_Artifact_查看器`):
/// - The page's bar: Back or Close, the artifact's title over the name of its conversation, Share
/// - `vN · time ago` metadata header + generous `20pt` reading margins for Markdown documents
/// - Bottom-right floating glass capsule with Copy action (`Versions` omitted per RPC audit: no verified
///   multi-revision history RPC exists)
/// - Full native rich viewers preserved for PDF (`PDFKit`), Jupyter (`.ipynb`), Image annotation,
///   Video (`AVKit`), Generative UI / URL (`WKWebView`), and Unsupported formats.
public struct RichArtifactViewerSheet: View {
    @Bindable private var store: AntigravitySessionStore
    private let artifactPath: String
    private let isEmbeddedInNavigationStack: Bool

    @State private var showRawNotebook: Bool = false
    @State private var commentDraft: String = ""
    @State private var selectedRegion: CGRect? = nil
    @State private var dragStart: CGPoint? = nil
    @State private var imageCanvasSize: CGSize = CGSize(width: 340, height: 300)
    @State private var resolvedResource: ResolvedEmbedResource? = nil
    @State private var isLoadingResource: Bool = false
    @State private var didCopy: Bool = false

    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(
        store: AntigravitySessionStore,
        artifactPath: String,
        isEmbeddedInNavigationStack: Bool = false
    ) {
        self.store = store
        self.artifactPath = artifactPath
        self.isEmbeddedInNavigationStack = isEmbeddedInNavigationStack
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var artifact: ArtifactSnapshot? {
        store.activeArtifacts.first(where: { $0.artifactPath == artifactPath })
            ?? store.conversationOverview.artifacts.first(where: { $0.artifactPath == artifactPath })
    }

    private var headerTitle: String {
        let raw = artifact?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return raw.isEmpty ? lang.t("Artifact Viewer", "产物查看器") : raw
    }

    private var headerSubtitle: String {
        let conv = store.activeSummary?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !conv.isEmpty { return conv }
        if let art = artifact {
            return FilePatchDiff.cleanDisplayFilePath(art.artifactPath)
        }
        return ""
    }

    private var copyableText: String {
        guard let art = artifact else { return "" }
        let trimmed = art.content.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { return art.content }
        if let text = resolvedResource?.textContent, !text.isEmpty { return text }
        return art.artifactPath
    }

    private var showsFloatingCopyDock: Bool {
        guard let art = artifact else { return false }
        switch art.kind {
        case .implementationPlan, .walkthrough, .taskList, .jupyterNotebook:
            return !copyableText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        default:
            return false
        }
    }

    public var body: some View {
        viewerContent
            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            .safeAreaInset(edge: .top, spacing: 0) {
                pageBar
            }
            .overlay(alignment: .bottomTrailing) {
                if showsFloatingCopyDock {
                    PocketIonDocumentActions(
                        didCopy: didCopy,
                        copyAccessibilityLabel: didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"),
                        copyAccessibilityIdentifier: "btn-artifact-viewer-copy",
                        onCopy: { copyArtifactText(copyableText) }
                    )
                }
            }
            #if os(iOS)
            .toolbar(.hidden, for: .navigationBar)
            #endif
            .modifier(OptionalViewerContainerAccessibilityModifier(identifier: "sheet_rich_artifact_viewer"))
            .pageNow()
            .task(id: artifactPath) {
                guard let art = artifact else { return }
                let needsRemote = art.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    || art.kind == .imageAsset
                    || art.kind == .videoAsset
                    || art.kind == .pdfDocument
                guard needsRemote else { return }
                isLoadingResource = true
                defer { isLoadingResource = false }
                resolvedResource = await store.resolveEmbedResource(uri: art.artifactPath)
            }
    }

    /// It is also shown in the inspector's column and in a sheet, which have no system bar for the buttons.
    private var pageBar: some View {
        PocketIonPageBar(
            title: headerTitle,
            subtitle: headerSubtitle,
            keepsButtonsBesideSystemBar: true
        ) {
            if isEmbeddedInNavigationStack {
                AntigravityBackButton(
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    accessibilityLabel: lang.t("Back", "返回"),
                    accessibilityIdentifier: "btn-artifact-viewer-close",
                    action: close
                )
            } else {
                AntigravityGlassIconButton(
                    systemImage: "xmark",
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                    accessibilityLabel: lang.t("Close", "关闭"),
                    accessibilityIdentifier: "btn-artifact-viewer-close",
                    action: close
                )
            }
        } trailing: {
            if !copyableText.isEmpty {
                ShareLink(item: copyableText) {
                    PocketIonPageBarButtonFace(systemImage: "square.and.arrow.up")
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Share", "分享"))
                .accessibilityIdentifier("btn-artifact-viewer-share")
            }
        }
    }

    private func close() {
        AntigravityHaptics.selection()
        if !isEmbeddedInNavigationStack {
            store.presentedSheet = nil
        }
        dismiss()
    }

    private var viewerContent: some View {
        Group {
            if let art = artifact {
                switch art.kind {
                case .pdfDocument:
                    pdfArtifactView(art)
                case .jupyterNotebook:
                    jupyterArtifactView(art)
                case .imageAsset:
                    imageAnnotationArtifactView(art)
                case .videoAsset:
                    videoArtifactView(art)
                case .generativeUIHTML, .urlBookmark:
                    webArtifactView(art)
                case .unsupportedAsset:
                    unsupportedArtifactView(art)
                default:
                    markdownDocumentView(art)
                }
            } else {
                VStack(spacing: 0) {
                    PocketIonStateCard(
                        systemImage: "doc.questionmark.fill",
                        slot: .neutral,
                        title: lang.t("Artifact not found", "未找到产物"),
                        message: FilePatchDiff.cleanDisplayFilePath(artifactPath)
                    )
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, TopBarPolicy.contentTop())
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    // MARK: - Markdown Document Viewer (Board 105)

    private func markdownDocumentView(_ art: ArtifactSnapshot) -> some View {
        let effectiveContent = art.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? (resolvedResource?.textContent ?? "")
            : art.content
        return Group {
            if effectiveContent.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && isLoadingResource {
                VStack(spacing: PocketIonSpacing.s12) {
                    PocketIonRingSpinner(isLoading: true, size: 22, respectsShowDelay: false)
                    Text(lang.t("Loading artifact…", "正在加载产物内容…"))
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if effectiveContent.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                VStack(spacing: 0) {
                    PocketIonStateCard(
                        systemImage: "doc.text.fill",
                        slot: .neutral,
                        title: lang.t("Content unavailable", "暂无法加载内容"),
                        message: FilePatchDiff.cleanDisplayFilePath(art.artifactPath)
                    )
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, TopBarPolicy.contentTop())
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            } else {
                AntigravityMarkdownDocumentView(
                    markdown: effectiveContent,
                    variant: .assistant,
                    store: store,
                    horizontalPadding: PocketIonSpacing.s20,
                    topInset: TopBarPolicy.contentTop(),
                    bottomInset: 100,
                    headerFooterFingerprint: art.version.hashValue ^ art.updatedAt.hashValue
                ) {
                    TimedText(["v\(max(1, art.version))"], art.updatedAt, lang)
                        .pocketIonFont(.caption1, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.bottom, PocketIonSpacing.s8)
                }
            }
        }
    }

    // MARK: - PDF Viewer (`PDFKit`)

    private func pdfArtifactView(_ art: ArtifactSnapshot) -> some View {
        VStack(spacing: PocketIonSpacing.s12) {
            #if canImport(PDFKit) && canImport(UIKit)
            if let resolvedData = resolvedResource?.binaryData, !resolvedData.isEmpty {
                SandboxedPDFPreviewView(data: resolvedData)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            } else if !art.content.isEmpty {
                PDFKitDocumentContainer(base64OrPath: art.content, fallbackTitle: art.title)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            } else if isLoadingResource {
                PocketIonRingSpinner(isLoading: true, size: 22, respectsShowDelay: false)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                PocketIonStateCard(
                    systemImage: "doc.text.fill",
                    slot: .neutral,
                    title: lang.t("PDF preview unavailable", "暂无法预览 PDF"),
                    message: art.title
                )
            }
            #else
            Text(lang.t("PDF preview: \(art.title)", "PDF 预览：\(art.title)"))
                .foregroundStyle(AntigravityTheme.inkReading)
            #endif

            HStack(spacing: PocketIonSpacing.s10) {
                TextField(lang.t("Comment or quote PDF passage...", "评论或引用 PDF 段落…"), text: $commentDraft)
                    .pocketIonFont(.subhead, maxPointSize: 17)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .frame(minHeight: PocketIonMetrics.Button.regularHeight)
                    .background(AntigravityTheme.surfaceCard, in: Capsule())
                    .overlay(Capsule().strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))

                PocketIonCapsuleButton(
                    lang.t("Quote", "引用"),
                    role: .prominent,
                    size: .regular
                ) {
                    let quote = commentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    store.quoteDiffLinesToComposer(
                        filePath: art.artifactPath,
                        startLine: 1,
                        endLine: 1,
                        snippet: quote.isEmpty ? art.title : quote
                    )
                    commentDraft = ""
                    store.presentedSheet = nil
                    dismiss()
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, TopBarPolicy.contentTop())
        .padding(.bottom, PocketIonSpacing.s16)
    }

    // MARK: - Jupyter Notebook (`.ipynb`) Viewer

    private func jupyterArtifactView(_ art: ArtifactSnapshot) -> some View {
        VStack(spacing: PocketIonSpacing.s12) {
            HStack(spacing: PocketIonSpacing.s4) {
                notebookModePill(title: lang.t("Preview", "预览"), isSelected: !showRawNotebook) {
                    showRawNotebook = false
                }
                notebookModePill(title: lang.t("Raw JSON", "原始 JSON"), isSelected: showRawNotebook) {
                    showRawNotebook = true
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, TopBarPolicy.contentTop())

            if showRawNotebook {
                ScrollView {
                    Text(art.content)
                        .font(.system(size: 12, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkLabel)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.bottom, 96)
                }
            } else if let doc = JupyterNotebookDocument.parse(jsonString: art.content) {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                        HStack {
                            Label(lang.t("Kernel: \(doc.kernelName)", "内核：\(doc.kernelName)"), systemImage: "cpu")
                                .pocketIonFont(.monoSmall, maxPointSize: 15)
                                .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                            Spacer()
                            Text(lang.t("\(doc.cells.count) cells", "\(doc.cells.count) 个单元格"))
                                .pocketIonFont(.caption1, maxPointSize: 15)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        ForEach(Array(doc.cells.enumerated()), id: \.element.id) { idx, cell in
                            PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                                    HStack {
                                        Text(cell.cellType == .code ? "In [\(cell.executionCount.map(String.init) ?? " ")]:" : "Markdown #\(idx + 1)")
                                            .font(.system(size: 11.5, weight: .bold, design: .monospaced))
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                        Spacer()
                                        Button(lang.t("Comment", "评论")) {
                                            AntigravityHaptics.selection()
                                            store.quoteDiffLinesToComposer(
                                                filePath: art.artifactPath,
                                                startLine: idx + 1,
                                                endLine: idx + 1,
                                                snippet: String(cell.source.prefix(240))
                                            )
                                            store.presentedSheet = nil
                                            dismiss()
                                        }
                                        .pocketIonFont(.caption1, maxPointSize: 14)
                                        .fontWeight(.semibold)
                                        .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                                    }
                                    Text(cell.source)
                                        .font(cell.cellType == .code ? .system(size: 12, design: .monospaced) : .system(size: 14))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .padding(PocketIonSpacing.s10)
                                        .background(
                                            AntigravityTheme.surfaceCode,
                                            in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                                        )
                                    ForEach(cell.outputs) { out in
                                        if let errVal = out.errorValue {
                                            Text("\(out.errorName ?? lang.t("Error", "错误")): \(errVal)")
                                                .font(.system(size: 12, design: .monospaced))
                                                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                        } else if let txt = out.text, !txt.isEmpty {
                                            Text(txt)
                                                .font(.system(size: 12, design: .monospaced))
                                                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                                        }
                                    }
                                }
                                .padding(PocketIonSpacing.s12)
                            }
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.bottom, 96)
                }
            } else {
                PocketIonStateCard(
                    systemImage: "exclamationmark.triangle.fill",
                    slot: .coral,
                    title: lang.t("Unable to parse notebook", "无法解析 Jupyter Notebook"),
                    message: lang.t("The notebook JSON could not be decoded.", "无法解析 Jupyter Notebook JSON。")
                )
                .padding(.horizontal, PocketIonSpacing.s16)
            }
        }
    }

    private func notebookModePill(title: String, isSelected: Bool, action: @escaping () -> Void) -> some View {
        Button {
            AntigravityHaptics.selection()
            withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                action()
            }
        } label: {
            Text(title)
                .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                .foregroundStyle(isSelected ? AntigravityTheme.pillActiveForeground : AntigravityTheme.inkSecondary)
                .padding(.horizontal, PocketIonSpacing.s14)
                .frame(height: 30)
                .background(
                    Capsule()
                        .fill(isSelected ? AntigravityTheme.pillActiveBackground : Color.clear)
                )
        }
        .buttonStyle(.plain)
    }

    // MARK: - Fullscreen Image + Drag-to-Select Region Commenting (Zero GeometryReader)

    private func imageAnnotationArtifactView(_ art: ArtifactSnapshot) -> some View {
        let existingComments = store.imageRegionComments.filter { $0.artifactPath == art.artifactPath }
        let decodedImage: UIImage? = {
            #if canImport(UIKit)
            if let data = resolvedResource?.binaryData, let img = UIImage(data: data) {
                return img
            }
            let trimmed = art.content.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty,
               let data = Data(base64Encoded: trimmed, options: .ignoreUnknownCharacters),
               let img = UIImage(data: data) {
                return img
            }
            return nil
            #else
            return nil
            #endif
        }()
        let canvasW = max(1, imageCanvasSize.width)
        let canvasH = max(1, imageCanvasSize.height)

        return VStack(spacing: PocketIonSpacing.s12) {
            ZStack(alignment: .topLeading) {
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                            .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                    .overlay {
                        #if canImport(UIKit)
                        if let decodedImage {
                            Image(uiImage: decodedImage)
                                .resizable()
                                .scaledToFit()
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                                .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
                        } else if isLoadingResource {
                            PocketIonRingSpinner(isLoading: true, size: 22, respectsShowDelay: false)
                        } else {
                            VStack(spacing: PocketIonSpacing.s8) {
                                AntigravityIconBadge(systemName: "photo.fill", slot: .violet)
                                Text(art.title)
                                    .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                Text(lang.t("Drag across image to annotate a specific region", "在图片上拖动以标注特定区域"))
                                    .pocketIonFont(.caption1, maxPointSize: 15)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                        }
                        #else
                        Text(art.title)
                        #endif
                    }

                ForEach(existingComments) { item in
                    Rectangle()
                        .stroke(PocketIonAccentSlot.amber.swatchColor, lineWidth: 2)
                        .background(PocketIonAccentSlot.amber.swatchColor.opacity(0.16))
                        .frame(
                            width: item.normalizedWidth * canvasW,
                            height: item.normalizedHeight * canvasH
                        )
                        .offset(
                            x: item.normalizedX * canvasW,
                            y: item.normalizedY * canvasH
                        )
                }

                if let rect = selectedRegion {
                    Rectangle()
                        .stroke(PocketIonAccentSlot.ionBlue.swatchColor, lineWidth: 2)
                        .background(PocketIonAccentSlot.ionBlue.swatchColor.opacity(0.18))
                        .frame(width: rect.width, height: rect.height)
                        .offset(x: rect.minX, y: rect.minY)
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 300)
            .onGeometryChange(for: CGSize.self) { proxy in
                proxy.size
            } action: { newSize in
                if newSize.width > 0 && newSize.height > 0 {
                    imageCanvasSize = newSize
                }
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 8)
                    .onChanged { value in
                        if dragStart == nil { dragStart = value.startLocation }
                        let start = dragStart ?? value.startLocation
                        let x = min(start.x, value.location.x)
                        let y = min(start.y, value.location.y)
                        let w = abs(value.location.x - start.x)
                        let h = abs(value.location.y - start.y)
                        selectedRegion = CGRect(x: x, y: y, width: max(12, w), height: max(12, h))
                    }
                    .onEnded { _ in
                        dragStart = nil
                    }
            )

            HStack(spacing: PocketIonSpacing.s10) {
                TextField(lang.t("Comment on selected region...", "评论所选区域…"), text: $commentDraft)
                    .pocketIonFont(.subhead, maxPointSize: 17)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .frame(minHeight: PocketIonMetrics.Button.regularHeight)
                    .background(AntigravityTheme.surfaceCard, in: Capsule())
                    .overlay(Capsule().strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))

                PocketIonCapsuleButton(
                    lang.t("Add", "添加"),
                    role: .prominent,
                    size: .regular
                ) {
                    let body = commentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !body.isEmpty else { return }
                    let rect = selectedRegion ?? CGRect(x: 40, y: 40, width: 120, height: 80)
                    store.addImageRegionComment(
                        ImageRegionComment(
                            artifactPath: art.artifactPath,
                            normalizedX: Double(rect.minX / canvasW),
                            normalizedY: Double(rect.minY / canvasH),
                            normalizedWidth: Double(rect.width / canvasW),
                            normalizedHeight: Double(rect.height / canvasH),
                            body: body
                        )
                    )
                    commentDraft = ""
                    selectedRegion = nil
                }
            }

            if !existingComments.isEmpty {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                        ForEach(existingComments) { item in
                            PocketIonGroupedCard(cornerRadius: PocketIonRadii.codeBlock) {
                                Text(lang.t(
                                    "Region (\(Int(item.normalizedX * 100))%, \(Int(item.normalizedY * 100))%): \(item.body)",
                                    "区域（\(Int(item.normalizedX * 100))%, \(Int(item.normalizedY * 100))%）：\(item.body)"
                                ))
                                .pocketIonFont(.footnote, maxPointSize: 15)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(PocketIonSpacing.s12)
                            }
                        }
                    }
                }
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, TopBarPolicy.contentTop())
        .padding(.bottom, PocketIonSpacing.s16)
    }

    // MARK: - Video Artifact Player (`AVKit`)

    private func videoArtifactView(_ art: ArtifactSnapshot) -> some View {
        VStack(spacing: PocketIonSpacing.s12) {
            #if canImport(AVKit) && canImport(UIKit)
            if let data = resolvedResource?.binaryData, !data.isEmpty {
                SandboxedVideoPlayerView(
                    binaryData: data,
                    remoteURL: nil,
                    fileNameHint: art.title.isEmpty ? art.artifactPath : art.title
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            } else if let remoteURL = URL(string: art.content),
                      (art.content.lowercased().hasPrefix("http://") || art.content.lowercased().hasPrefix("https://")) {
                SandboxedVideoPlayerView(
                    binaryData: nil,
                    remoteURL: remoteURL,
                    fileNameHint: art.title
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            } else if isLoadingResource {
                PocketIonRingSpinner(isLoading: true, size: 22, respectsShowDelay: false)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                PocketIonStateCard(
                    systemImage: "play.rectangle.fill",
                    slot: .neutral,
                    title: lang.t("Video preview unavailable", "暂无法预览视频"),
                    message: art.title
                )
            }
            #else
            Text(lang.t("Video preview is available on iOS.", "视频预览仅在 iOS 上可用。"))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            #endif
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, TopBarPolicy.contentTop())
        .padding(.bottom, PocketIonSpacing.s16)
    }

    // MARK: - Generative UI / URL Artifact Sandboxed WebView

    private func webArtifactView(_ art: ArtifactSnapshot) -> some View {
        let effectiveContent = !art.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? art.content
            : (resolvedResource?.textContent ?? "")
        return Group {
            if effectiveContent.isEmpty && isLoadingResource {
                PocketIonRingSpinner(isLoading: true, size: 22, respectsShowDelay: false)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                #if canImport(WebKit) && canImport(UIKit)
                SandboxedArtifactWebView(htmlOrUrl: effectiveContent, isDarkMode: colorScheme == .dark)
                    .padding(.top, TopBarPolicy.contentTop())
                    .ignoresSafeArea(edges: .bottom)
                #else
                ScrollView {
                    Text(effectiveContent)
                        .font(.system(size: 13, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.top, TopBarPolicy.contentTop())
                }
                #endif
            }
        }
    }

    private func unsupportedArtifactView(_ art: ArtifactSnapshot) -> some View {
        ScrollView {
            PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    HStack(spacing: PocketIonSpacing.s12) {
                        AntigravityIconBadge(systemName: "doc.questionmark.fill", slot: .neutral)
                        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                            Text(art.title)
                                .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                                .foregroundStyle(AntigravityTheme.inkReading)
                            if let rawKind = art.rawKindName, !rawKind.isEmpty {
                                Text(lang.t("Format: \(rawKind)", "格式：\(rawKind)"))
                                    .pocketIonFont(.monoSmall, maxPointSize: 14)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                        }
                        Spacer()
                    }
                    if !art.summary.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        Text(art.summary)
                            .pocketIonFont(.subhead, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkLabel)
                    }
                    Text(art.artifactPath)
                        .pocketIonFont(.monoSmall, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(PocketIonSpacing.s10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(
                            AntigravityTheme.surfaceCode,
                            in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                        )
                    Text(lang.t(
                        "This artifact format isn't natively previewable in this iOS build yet. Open it on Desktop or update the iOS app.",
                        "当前 iOS 版本暂不支持原生预览此产物格式。请在桌面端打开，或更新 iOS 客户端。"
                    ))
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkMuted)

                    #if canImport(UIKit)
                    PocketIonCapsuleButton(
                        didCopy ? lang.t("Copied Path", "已复制路径") : lang.t("Copy Artifact Path", "复制产物路径"),
                        systemImage: didCopy ? "checkmark" : "doc.on.doc",
                        role: .prominent,
                        size: .regular,
                        isFullWidth: true
                    ) {
                        copyArtifactText(art.artifactPath)
                    }
                    #endif
                }
                .padding(PocketIonSpacing.s16)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, TopBarPolicy.contentTop())
            .padding(.bottom, PocketIonSpacing.s24)
        }
    }

    private func copyArtifactText(_ text: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = text
        #endif
        withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
            didCopy = true
        }
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(1500))
            withAnimation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion)) {
                didCopy = false
            }
        }
    }
}

#if canImport(PDFKit) && canImport(UIKit)
private struct PDFKitDocumentContainer: UIViewRepresentable {
    let base64OrPath: String
    let fallbackTitle: String

    func makeUIView(context: Context) -> PDFView {
        let view = PDFView()
        view.autoScales = true
        view.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        if let data = Data(base64Encoded: base64OrPath), let doc = PDFDocument(data: data) {
            view.document = doc
        } else if let url = URL(string: base64OrPath), url.isFileURL, let doc = PDFDocument(url: url) {
            view.document = doc
        }
        return view
    }

    func updateUIView(_ uiView: PDFView, context: Context) {}
}
#endif

#if canImport(WebKit) && canImport(UIKit)
private struct SandboxedArtifactWebView: UIViewRepresentable {
    let htmlOrUrl: String
    let isDarkMode: Bool
    @Environment(\.openURL) private var openURL

    func makeCoordinator() -> Coordinator {
        Coordinator(onExternalLink: { url in
            openURL(url)
        })
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        let webView = WKWebView(frame: .zero, configuration: config)
        webView.navigationDelegate = context.coordinator
        webView.uiDelegate = context.coordinator
        webView.isOpaque = false
        webView.backgroundColor = AntigravityTheme.canvasObsidianUIColor
        webView.scrollView.backgroundColor = .clear
        loadContent(into: webView, coordinator: context.coordinator)
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {
        context.coordinator.onExternalLink = { url in
            openURL(url)
        }
        loadContent(into: uiView, coordinator: context.coordinator)
    }

    private func loadContent(into webView: WKWebView, coordinator: Coordinator) {
        let signature = "\(isDarkMode)|\(htmlOrUrl)"
        guard coordinator.lastLoadedSignature != signature else { return }
        coordinator.lastLoadedSignature = signature
        let trimmed = htmlOrUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        if let url = URL(string: trimmed),
           let scheme = url.scheme?.lowercased(),
           (scheme == "https" || scheme == "http"),
           url.host?.isEmpty == false {
            coordinator.allowedRemoteURL = url
            webView.load(URLRequest(url: url))
        } else {
            coordinator.allowedRemoteURL = nil
            let wrapped = AntigravityEmbedHTMLWrapper.wrapHTML(htmlOrUrl, isDarkMode: isDarkMode)
            webView.loadHTMLString(wrapped, baseURL: URL(string: "https://antigravity.local/"))
        }
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate {
        var lastLoadedSignature: String = ""
        var allowedRemoteURL: URL? = nil
        var onExternalLink: @MainActor (URL) -> Void

        init(onExternalLink: @escaping @MainActor (URL) -> Void) {
            self.onExternalLink = onExternalLink
        }

        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationAction: WKNavigationAction
        ) async -> WKNavigationActionPolicy {
            let isMainFrame = navigationAction.targetFrame?.isMainFrame ?? true
            let decision = CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: navigationAction.request.url,
                isMainFrame: isMainFrame,
                isUserLinkTap: navigationAction.navigationType == .linkActivated,
                allowedRemoteURL: allowedRemoteURL
            )
            switch decision {
            case .allowInWebView:
                return .allow
            case .openExternally:
                if let url = navigationAction.request.url {
                    onExternalLink(url)
                }
                return .cancel
            case .block:
                return .cancel
            }
        }

        func webView(
            _ webView: WKWebView,
            createWebViewWith configuration: WKWebViewConfiguration,
            for navigationAction: WKNavigationAction,
            windowFeatures: WKWindowFeatures
        ) -> WKWebView? {
            if navigationAction.navigationType == .linkActivated,
               let url = navigationAction.request.url,
               CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                   url: url,
                   isMainFrame: true,
                   isUserLinkTap: true,
                   allowedRemoteURL: allowedRemoteURL
               ) == .openExternally {
                onExternalLink(url)
            }
            return nil
        }
    }
}
#endif
