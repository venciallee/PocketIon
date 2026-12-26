import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Virtualized full-document Markdown reader backed by UIKit `UICollectionView` (`UIHostingConfiguration`)
/// so opening and scrolling long Markdown documents (with Mermaid diagrams, wide tables, code blocks,
/// and dense inline code pills) mounts only visible blocks on Frame 0, avoids per-frame SwiftUI
/// `AttributeGraph` dirty propagation while scrolling, recycles off-screen `WKWebView` cells back into
/// their warm pools, and hoists all modal presentations (`.fullScreenCover`, `.sheet`, `.alert`) to one
/// document-level root.
public struct AntigravityMarkdownDocumentView<Header: View, Footer: View>: View {
    private static var asyncParseByteThreshold: Int { 32_768 }

    public let markdown: String
    public let variant: MarkdownRenderVariant
    public let store: AntigravitySessionStore?
    public let horizontalPadding: CGFloat
    public let topInset: CGFloat
    public let bottomInset: CGFloat
    public let showsHeader: Bool
    public let showsFooter: Bool
    public let headerFooterFingerprint: Int
    @ViewBuilder public let header: () -> Header
    @ViewBuilder public let footer: () -> Footer

    @Environment(\.appLanguage) private var lang
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @Environment(\.openURL) private var systemOpenURL
    @Environment(PageNow.self) private var pageNow: PageNow?

    @State private var plan: MarkdownBlockRenderPlan?
    @State private var planSourceKey: String?
    @State private var fullScreenModal: FullScreenModal?
    @State private var inspectedArtifactURI: InspectedArtifact?
    @State private var desktopOnlyLinkNotice: MarkdownDesktopOnlyLinkKind?
    @State private var copiedRefLabel: String?
    @State private var copyGeneration: Int = 0

    private enum FullScreenModal: Identifiable {
        case mermaid(MermaidFullScreenPresentation)
        case table(MarkdownTableFullScreenPresentation)
        case image(ImagePreviewPresentation)

        var id: String {
            switch self {
            case .mermaid(let p): return "mermaid-\(p.id.uuidString)"
            case .table(let p): return "table-\(p.id.uuidString)"
            case .image(let p): return "image-\(p.id)"
            }
        }
    }

    private struct InspectedArtifact: Identifiable {
        let id = UUID()
        let uri: String
    }

    public init(
        markdown: String,
        variant: MarkdownRenderVariant = .assistant,
        store: AntigravitySessionStore? = nil,
        horizontalPadding: CGFloat = 16,
        topInset: CGFloat = 0,
        bottomInset: CGFloat = 24,
        showsHeader: Bool = false,
        showsFooter: Bool = false,
        headerFooterFingerprint: Int = 0,
        @ViewBuilder header: @escaping () -> Header,
        @ViewBuilder footer: @escaping () -> Footer
    ) {
        self.markdown = markdown
        self.variant = variant
        self.store = store
        self.horizontalPadding = horizontalPadding
        self.topInset = topInset
        self.bottomInset = bottomInset
        self.showsHeader = showsHeader
        self.showsFooter = showsFooter
        self.headerFooterFingerprint = headerFooterFingerprint
        self.header = header
        self.footer = footer

        let key = Self.sourceKey(markdown: markdown, variant: variant)
        if let cachedBlocks = MarkdownASTCache.peek(markdown) {
            self._plan = State(initialValue: MarkdownBlockRenderPlan.build(blocks: cachedBlocks, variant: variant))
            self._planSourceKey = State(initialValue: key)
        } else if markdown.utf8.count <= Self.asyncParseByteThreshold {
            let parsed = MarkdownASTCache.parse(markdown)
            self._plan = State(initialValue: MarkdownBlockRenderPlan.build(blocks: parsed, variant: variant))
            self._planSourceKey = State(initialValue: key)
        } else {
            self._plan = State(initialValue: nil)
            self._planSourceKey = State(initialValue: nil)
        }
    }

    private static func sourceKey(markdown: String, variant: MarkdownRenderVariant) -> String {
        "\(markdown.utf8.count)|\(markdown.hashValue)|\(variant)"
    }

    public var body: some View {
        let activeKey = Self.sourceKey(markdown: markdown, variant: variant)
        let activePlan = (planSourceKey == activeKey) ? plan : nil

        ZStack(alignment: .bottom) {
            if let activePlan {
                documentList(plan: activePlan)
            } else {
                PocketIonRingSpinner(
                    size: PocketIonSpec.Ring.alone,
                    tint: AntigravityTheme.inkSecondary,
                    label: PocketIonWords.loading(lang.t("the document", "文档"), lang)
                )
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }

            if let copiedRefLabel {
                HStack(spacing: PocketIonSpacing.s6) {
                    Image(systemName: "checkmark.circle.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.statusDone)
                    Text(lang.t("Copied \(copiedRefLabel)", "已复制 \(copiedRefLabel)"))
                        .pocketIonFont(.caption1, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkLabel)
                        .lineLimit(1)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.vertical, PocketIonSpacing.s6)
                .background(AntigravityTheme.surfaceElevated, in: Capsule())
                .padding(.bottom, max(20, bottomInset * 0.3))
                .transition(.opacity)
            }
        }
        .task(id: activeKey) {
            guard planSourceKey != activeKey else { return }
            if let cachedBlocks = MarkdownASTCache.peek(markdown) {
                plan = MarkdownBlockRenderPlan.build(blocks: cachedBlocks, variant: variant)
                planSourceKey = activeKey
                return
            }
            let source = markdown
            let targetVariant = variant
            let computed = await Task.detached(priority: .userInitiated) { () -> ([MarkdownBlock], MarkdownBlockRenderPlan) in
                let blocks = AntigravityMarkdownParser.parse(source)
                let built = MarkdownBlockRenderPlan.build(blocks: blocks, variant: targetVariant)
                return (blocks, built)
            }.value
            guard !Task.isCancelled else { return }
            MarkdownASTCache.store(computed.0, for: source)
            plan = computed.1
            planSourceKey = activeKey
        }
        .fullScreenCover(item: $fullScreenModal) { modal in
            switch modal {
            case .mermaid(let presentation):
                MermaidFullScreenModalView(
                    source: presentation.source,
                    metadata: MermaidDocumentBuilder.inspect(presentation.source),
                    cachedDiagram: RenderedMermaidSVGCache.entry(
                        for: presentation.source,
                        isDarkMode: colorScheme == .dark
                    ),
                    showsSource: presentation.showsSource
                )
                .pocketIonZoomTransitionDestination(from: presentation.zoomSource)
            case .table(let presentation):
                MarkdownTableFullScreenView(written: presentation.written, shown: presentation.shown, title: presentation.title)
                    .pocketIonZoomTransitionDestination(from: presentation.zoomSource)
            case .image(let presentation):
                FullScreenImagePreviewSheet(
                    items: presentation.items,
                    initialIndex: presentation.initialIndex,
                    store: store
                )
            }
        }
        .pocketIonCoverFadesUnderReduceMotion(value: fullScreenModal?.id)
        .sheet(item: $inspectedArtifactURI) { target in
            RemoteArtifactPreviewSheet(uri: target.uri, store: store)
        }
        .alert(
            desktopOnlyLinkNotice?.alertTitle(language: lang) ?? "",
            isPresented: Binding(
                get: { desktopOnlyLinkNotice != nil },
                set: { if !$0 { desktopOnlyLinkNotice = nil } }
            ),
            presenting: desktopOnlyLinkNotice
        ) { _ in
            Button(lang.t("OK", "知道了"), role: .cancel) {
                desktopOnlyLinkNotice = nil
            }
        } message: { kind in
            Text(kind.alertMessage(language: lang))
        }
    }

    @ViewBuilder
    private func documentList(plan: MarkdownBlockRenderPlan) -> some View {
        #if canImport(UIKit)
        MarkdownDocumentCollectionRepresentable(
            sourceKey: Self.sourceKey(markdown: markdown, variant: variant),
            headerFooterFingerprint: headerFooterFingerprint,
            items: plan.items,
            fallbackPlainText: plan.items.isEmpty ? markdown : nil,
            variant: variant,
            store: store,
            horizontalPadding: horizontalPadding,
            topInset: topInset,
            bottomInset: bottomInset,
            showsHeader: showsHeader,
            showsFooter: showsFooter,
            lang: lang,
            colorScheme: colorScheme,
            dynamicTypeSize: dynamicTypeSize,
            duoLayout: duoLayout,
            // A cell doesn't get the clock of the page around it.
            headerBuilder: { AnyView(header().environment(pageNow)) },
            footerBuilder: { AnyView(footer().environment(pageNow)) },
            onInspectArtifact: { uri in inspectedArtifactURI = InspectedArtifact(uri: uri) },
            onOpenImagePreview: { presentation in fullScreenModal = .image(presentation) },
            onOpenMermaidFullScreen: { presentation in fullScreenModal = .mermaid(presentation) },
            onOpenTableFullScreen: { presentation in fullScreenModal = .table(presentation) },
            onDesktopOnlyLinkNotice: { kind in desktopOnlyLinkNotice = kind },
            onOpenURL: { url in handleOpenURL(url) }
        )
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        #else
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                if showsHeader {
                    header()
                }
                if plan.items.isEmpty {
                    SafeChunkedPlainTextView(
                        text: markdown,
                        style: variant.textStyle,
                        color: variant.textColor,
                        allowsTextSelection: true
                    )
                } else {
                    ForEach(plan.items) { item in
                        MarkdownRenderedItemView(item: item, variant: variant, store: store)
                    }
                }
                if showsFooter {
                    footer()
                }
            }
            .padding(.horizontal, horizontalPadding)
            .padding(.top, topInset)
            .padding(.bottom, bottomInset)
        }
        #endif
    }

    private func handleOpenURL(_ url: URL) -> OpenURLAction.Result {
        if url.scheme == "antigravity-desktop" {
            let kind = MarkdownLinkFormatting.extractDesktopOnlyLinkKind(from: url)
            Task { @MainActor in
                #if canImport(UIKit)
                let generator = UINotificationFeedbackGenerator()
                generator.notificationOccurred(.warning)
                #endif
                desktopOnlyLinkNotice = kind
            }
            return .handled
        }
        if url.scheme == "antigravity-ref" {
            guard let targetRef = MarkdownFileReference.destination(from: url) else { return .handled }
            let shortBadge = MarkdownLinkFormatting.shortFileBadge(targetRef)
            let isPreviewableArtifact = ResolvedEmbedResource.isPreviewableArtifactPath(targetRef)
            Task { @MainActor in
                if isPreviewableArtifact, store != nil {
                    inspectedArtifactURI = InspectedArtifact(uri: targetRef)
                    return
                }
                MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(targetRef))
                copyGeneration += 1
                let currentGen = copyGeneration
                withAnimation(.easeInOut(duration: 0.16)) {
                    copiedRefLabel = shortBadge
                }
                try? await Task.sleep(for: .seconds(1.8))
                if copyGeneration == currentGen {
                    withAnimation(.easeInOut(duration: 0.16)) {
                        copiedRefLabel = nil
                    }
                }
            }
            return .handled
        }
        if let pr = AntigravityMarkdownParser.extractGitHubPRLinks(from: url.absoluteString).first {
            Task { @MainActor in
                store?.markPullRequestOpenedExternally(pr)
            }
        }
        systemOpenURL(url)
        return .handled
    }
}

public extension AntigravityMarkdownDocumentView where Header == EmptyView, Footer == EmptyView {
    init(
        markdown: String,
        variant: MarkdownRenderVariant = .assistant,
        store: AntigravitySessionStore? = nil,
        horizontalPadding: CGFloat = 16,
        topInset: CGFloat = 0,
        bottomInset: CGFloat = 24
    ) {
        self.init(
            markdown: markdown,
            variant: variant,
            store: store,
            horizontalPadding: horizontalPadding,
            topInset: topInset,
            bottomInset: bottomInset,
            showsHeader: false,
            showsFooter: false,
            header: { EmptyView() },
            footer: { EmptyView() }
        )
    }
}

public extension AntigravityMarkdownDocumentView where Footer == EmptyView {
    init(
        markdown: String,
        variant: MarkdownRenderVariant = .assistant,
        store: AntigravitySessionStore? = nil,
        horizontalPadding: CGFloat = 16,
        topInset: CGFloat = 0,
        bottomInset: CGFloat = 24,
        headerFooterFingerprint: Int = 0,
        @ViewBuilder header: @escaping () -> Header
    ) {
        self.init(
            markdown: markdown,
            variant: variant,
            store: store,
            horizontalPadding: horizontalPadding,
            topInset: topInset,
            bottomInset: bottomInset,
            showsHeader: true,
            showsFooter: false,
            headerFooterFingerprint: headerFooterFingerprint,
            header: header,
            footer: { EmptyView() }
        )
    }
}

#if canImport(UIKit)
private struct MarkdownDocumentCollectionRepresentable: UIViewControllerRepresentable {
    let sourceKey: String
    let headerFooterFingerprint: Int
    let items: [MarkdownBlockRenderPlan.Item]
    let fallbackPlainText: String?
    let variant: MarkdownRenderVariant
    let store: AntigravitySessionStore?
    let horizontalPadding: CGFloat
    let topInset: CGFloat
    let bottomInset: CGFloat
    let showsHeader: Bool
    let showsFooter: Bool
    let lang: AppLanguage
    let colorScheme: ColorScheme
    let dynamicTypeSize: DynamicTypeSize
    let duoLayout: AntigravityDuoLayoutProfile
    let headerBuilder: @MainActor () -> AnyView
    let footerBuilder: @MainActor () -> AnyView
    let onInspectArtifact: @MainActor (String) -> Void
    let onOpenImagePreview: @MainActor (ImagePreviewPresentation) -> Void
    let onOpenMermaidFullScreen: @MainActor (MermaidFullScreenPresentation) -> Void
    let onOpenTableFullScreen: @MainActor (MarkdownTableFullScreenPresentation) -> Void
    let onDesktopOnlyLinkNotice: @MainActor (MarkdownDesktopOnlyLinkKind) -> Void
    let onOpenURL: @MainActor (URL) -> OpenURLAction.Result

    func makeUIViewController(context: Context) -> MarkdownDocumentCollectionViewController {
        MarkdownDocumentCollectionViewController()
    }

    func updateUIViewController(_ uiViewController: MarkdownDocumentCollectionViewController, context: Context) {
        uiViewController.apply(
            sourceKey: sourceKey,
            headerFooterFingerprint: headerFooterFingerprint,
            items: items,
            fallbackPlainText: fallbackPlainText,
            variant: variant,
            store: store,
            horizontalPadding: horizontalPadding,
            topInset: topInset,
            bottomInset: bottomInset,
            showsHeader: showsHeader,
            showsFooter: showsFooter,
            lang: lang,
            colorScheme: colorScheme,
            dynamicTypeSize: dynamicTypeSize,
            duoLayout: duoLayout,
            headerBuilder: headerBuilder,
            footerBuilder: footerBuilder,
            onInspectArtifact: onInspectArtifact,
            onOpenImagePreview: onOpenImagePreview,
            onOpenMermaidFullScreen: onOpenMermaidFullScreen,
            onOpenTableFullScreen: onOpenTableFullScreen,
            onDesktopOnlyLinkNotice: onDesktopOnlyLinkNotice,
            onOpenURL: onOpenURL
        )
    }
}

/// Native UIKit `UICollectionView` backing full-screen Markdown previews.
/// Each top-level rendered Markdown block is an independent self-sizing cell (`UIHostingConfiguration`),
/// preventing Frame-0 layout of off-screen content and eliminating per-frame SwiftUI `ScrollView`
/// `AttributeGraph` dirty propagation while scrolling.
@MainActor
internal final class MarkdownDocumentCollectionViewController: UIViewController, UICollectionViewDelegate {
    private static let headerRowId = "__md_doc_header__"
    private static let footerRowId = "__md_doc_footer__"
    private static let fallbackRowId = "__md_doc_fallback__"

    private static let listTypeWarmup = Task.detached(priority: .utility) {
        let types: [Any.Type] = [
            UICollectionView.CellRegistration<UICollectionViewCell, String>.self,
            UICollectionViewDiffableDataSource<Int, String>.self,
            NSDiffableDataSourceSnapshot<Int, String>.self,
            UIHostingConfiguration<AnyView, EmptyView>.self,
        ]
        _ = types.map(ObjectIdentifier.init)
    }

    static func warmUpListTypes() {
        _ = listTypeWarmup
    }

    private struct RenderSignature: Equatable {
        let sourceKey: String
        let headerFooterFingerprint: Int
        let itemIds: [String]
        let fallbackPlainTextCount: Int
        let variant: MarkdownRenderVariant
        let horizontalPadding: CGFloat
        let showsHeader: Bool
        let showsFooter: Bool
        let lang: AppLanguage
        let colorScheme: ColorScheme
        let dynamicTypeSize: DynamicTypeSize
        let duoLayout: AntigravityDuoLayoutProfile
    }

    private var collectionView: UICollectionView!
    private var dataSource: UICollectionViewDiffableDataSource<Int, String>!
    private var itemsById: [String: MarkdownBlockRenderPlan.Item] = [:]
    private var currentRowIds: [String] = []
    private var lastSignature: RenderSignature?

    private var fallbackPlainText: String?
    private var variant: MarkdownRenderVariant = .assistant
    private var store: AntigravitySessionStore?
    private var horizontalPadding: CGFloat = 16
    private var lang: AppLanguage = .english
    private var colorScheme: ColorScheme = .dark
    private var dynamicTypeSize: DynamicTypeSize = .large
    private var duoLayout: AntigravityDuoLayoutProfile = AntigravityDuoLayoutProfile()
    private var headerBuilder: (@MainActor () -> AnyView)?
    private var footerBuilder: (@MainActor () -> AnyView)?
    private var onInspectArtifact: (@MainActor (String) -> Void)?
    private var onOpenImagePreview: (@MainActor (ImagePreviewPresentation) -> Void)?
    private var onOpenMermaidFullScreen: (@MainActor (MermaidFullScreenPresentation) -> Void)?
    private var onOpenTableFullScreen: (@MainActor (MarkdownTableFullScreenPresentation) -> Void)?
    private var onDesktopOnlyLinkNotice: (@MainActor (MarkdownDesktopOnlyLinkKind) -> Void)?
    private var onOpenURL: (@MainActor (URL) -> OpenURLAction.Result)?

    private var isUserScrolling: Bool = false
    private var mermaidPrewarmTask: Task<Void, Never>?

    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        mermaidPrewarmTask?.cancel()
        mermaidPrewarmTask = nil
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear

        let itemSize = NSCollectionLayoutSize(
            widthDimension: .fractionalWidth(1.0),
            heightDimension: .estimated(64)
        )
        let item = NSCollectionLayoutItem(layoutSize: itemSize)
        let group = NSCollectionLayoutGroup.vertical(layoutSize: itemSize, subitems: [item])
        let section = NSCollectionLayoutSection(group: group)
        section.interGroupSpacing = 0

        let layout = UICollectionViewCompositionalLayout(section: section)
        collectionView = UICollectionView(frame: .zero, collectionViewLayout: layout)
        collectionView.translatesAutoresizingMaskIntoConstraints = false
        collectionView.backgroundColor = .clear
        collectionView.alwaysBounceVertical = true
        collectionView.allowsSelection = false
        collectionView.keyboardDismissMode = .interactive
        collectionView.delaysContentTouches = false
        collectionView.selfSizingInvalidation = .enabledIncludingConstraints
        collectionView.delegate = self

        view.addSubview(collectionView)
        NSLayoutConstraint.activate([
            collectionView.topAnchor.constraint(equalTo: view.topAnchor),
            collectionView.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            collectionView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            collectionView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
        ])

        let proseReg = makeCellRegistration()
        let tableReg = makeCellRegistration()
        let codeReg = makeCellRegistration()
        let mermaidReg = makeCellRegistration()
        let embedReg = makeCellRegistration()
        let chromeReg = makeCellRegistration()

        dataSource = UICollectionViewDiffableDataSource<Int, String>(collectionView: collectionView) { [weak self] collectionView, indexPath, rowId in
            guard let self else {
                return collectionView.dequeueConfiguredReusableCell(using: proseReg, for: indexPath, item: rowId)
            }
            if rowId == Self.headerRowId || rowId == Self.footerRowId || rowId == Self.fallbackRowId {
                return collectionView.dequeueConfiguredReusableCell(using: chromeReg, for: indexPath, item: rowId)
            }
            switch self.itemsById[rowId]?.reuseCategory {
            case .mermaid:
                return collectionView.dequeueConfiguredReusableCell(using: mermaidReg, for: indexPath, item: rowId)
            case .table:
                return collectionView.dequeueConfiguredReusableCell(using: tableReg, for: indexPath, item: rowId)
            case .code:
                return collectionView.dequeueConfiguredReusableCell(using: codeReg, for: indexPath, item: rowId)
            case .embed:
                return collectionView.dequeueConfiguredReusableCell(using: embedReg, for: indexPath, item: rowId)
            case .prose, .none:
                return collectionView.dequeueConfiguredReusableCell(using: proseReg, for: indexPath, item: rowId)
            }
        }
    }

    private func makeCellRegistration() -> UICollectionView.CellRegistration<UICollectionViewCell, String> {
        UICollectionView.CellRegistration<UICollectionViewCell, String> { [weak self] cell, _, rowId in
            guard let self else { return }
            if cell.backgroundConfiguration == nil {
                cell.backgroundConfiguration = UIBackgroundConfiguration.clear()
            }
            let content = self.cellContent(for: rowId)
            cell.contentConfiguration = UIHostingConfiguration {
                content
            }
            .margins(.all, 0)
            .background(.clear)
        }
    }

    private func cellContent(for rowId: String) -> AnyView {
        let base: AnyView
        if rowId == Self.headerRowId, let headerBuilder {
            base = AnyView(
                headerBuilder()
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, horizontalPadding)
            )
        } else if rowId == Self.footerRowId, let footerBuilder {
            base = AnyView(
                footerBuilder()
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, horizontalPadding)
            )
        } else if rowId == Self.fallbackRowId, let fallbackPlainText {
            base = AnyView(
                SafeChunkedPlainTextView(
                    text: fallbackPlainText,
                    style: variant.textStyle,
                    color: variant.textColor,
                    allowsTextSelection: false
                )
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, horizontalPadding)
            )
        } else if let item = itemsById[rowId] {
            base = AnyView(
                MarkdownRenderedItemView(item: item, variant: variant, store: store)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, horizontalPadding)
            )
        } else {
            base = AnyView(EmptyView())
        }

        let inspectArtifact = onInspectArtifact
        let openImagePreview = onOpenImagePreview
        let openMermaid = onOpenMermaidFullScreen
        let openTable = onOpenTableFullScreen
        let desktopNotice = onDesktopOnlyLinkNotice
        let openURLHandler = onOpenURL

        return AnyView(
            base
                .tint(AntigravityTheme.accentPeriwinkle)
                .environment(\.appLanguage, lang)
                .environment(\.colorScheme, colorScheme)
                .environment(\.dynamicTypeSize, dynamicTypeSize)
                .environment(\.antigravityDuoLayoutProfile, duoLayout)
                .environment(\.antigravityInlineTextSelectionEnabled, false)
                .environment(\.antigravityIsScrollingActive) { [weak self] in
                    guard let self else { return false }
                    return self.isUserScrolling || self.collectionView.isDragging || self.collectionView.isDecelerating
                }
                .environment(\.antigravityInspectArtifact, inspectArtifact)
                .environment(\.antigravityOpenImagePreview, openImagePreview)
                .environment(\.antigravityOpenMermaidFullScreen, openMermaid)
                .environment(\.antigravityOpenTableFullScreen, openTable)
                .environment(\.antigravityShowDesktopOnlyLinkNotice, desktopNotice)
                .environment(\.openURL, OpenURLAction { url in
                    openURLHandler?(url) ?? .systemAction
                })
        )
    }

    func apply(
        sourceKey: String,
        headerFooterFingerprint: Int,
        items: [MarkdownBlockRenderPlan.Item],
        fallbackPlainText: String?,
        variant: MarkdownRenderVariant,
        store: AntigravitySessionStore?,
        horizontalPadding: CGFloat,
        topInset: CGFloat,
        bottomInset: CGFloat,
        showsHeader: Bool,
        showsFooter: Bool,
        lang: AppLanguage,
        colorScheme: ColorScheme,
        dynamicTypeSize: DynamicTypeSize,
        duoLayout: AntigravityDuoLayoutProfile,
        headerBuilder: @escaping @MainActor () -> AnyView,
        footerBuilder: @escaping @MainActor () -> AnyView,
        onInspectArtifact: @escaping @MainActor (String) -> Void,
        onOpenImagePreview: @escaping @MainActor (ImagePreviewPresentation) -> Void,
        onOpenMermaidFullScreen: @escaping @MainActor (MermaidFullScreenPresentation) -> Void,
        onOpenTableFullScreen: @escaping @MainActor (MarkdownTableFullScreenPresentation) -> Void,
        onDesktopOnlyLinkNotice: @escaping @MainActor (MarkdownDesktopOnlyLinkKind) -> Void,
        onOpenURL: @escaping @MainActor (URL) -> OpenURLAction.Result
    ) {
        loadViewIfNeeded()

        let targetInsets = UIEdgeInsets(top: topInset, left: 0, bottom: bottomInset, right: 0)
        if collectionView.contentInset != targetInsets {
            let wasAtTop = collectionView.contentOffset.y <= -collectionView.contentInset.top + 1
            collectionView.contentInset = targetInsets
            collectionView.verticalScrollIndicatorInsets = UIEdgeInsets(
                top: max(0, topInset - 8),
                left: 0,
                bottom: 0,
                right: 0
            )
            if wasAtTop {
                collectionView.contentOffset = CGPoint(x: 0, y: -topInset)
            }
        }

        self.fallbackPlainText = fallbackPlainText
        self.variant = variant
        self.store = store
        self.horizontalPadding = horizontalPadding
        self.lang = lang
        self.colorScheme = colorScheme
        self.dynamicTypeSize = dynamicTypeSize
        self.duoLayout = duoLayout
        self.headerBuilder = headerBuilder
        self.footerBuilder = footerBuilder
        self.onInspectArtifact = onInspectArtifact
        self.onOpenImagePreview = onOpenImagePreview
        self.onOpenMermaidFullScreen = onOpenMermaidFullScreen
        self.onOpenTableFullScreen = onOpenTableFullScreen
        self.onDesktopOnlyLinkNotice = onDesktopOnlyLinkNotice
        self.onOpenURL = onOpenURL

        var nextIds: [String] = []
        nextIds.reserveCapacity(items.count + 2)
        var nextMap: [String: MarkdownBlockRenderPlan.Item] = [:]
        nextMap.reserveCapacity(items.count)

        if showsHeader {
            nextIds.append(Self.headerRowId)
        }
        if items.isEmpty && fallbackPlainText != nil {
            nextIds.append(Self.fallbackRowId)
        } else {
            for (index, item) in items.enumerated() {
                // Ensure uniqueness even if duplicate AST IDs appear in malformed documents.
                let rowId = nextMap[item.id] == nil ? item.id : "\(item.id)#\(index)"
                nextIds.append(rowId)
                nextMap[rowId] = item
            }
        }
        if showsFooter {
            nextIds.append(Self.footerRowId)
        }

        let signature = RenderSignature(
            sourceKey: sourceKey,
            headerFooterFingerprint: headerFooterFingerprint,
            itemIds: nextIds,
            fallbackPlainTextCount: fallbackPlainText?.utf8.count ?? 0,
            variant: variant,
            horizontalPadding: horizontalPadding,
            showsHeader: showsHeader,
            showsFooter: showsFooter,
            lang: lang,
            colorScheme: colorScheme,
            dynamicTypeSize: dynamicTypeSize,
            duoLayout: duoLayout
        )

        self.itemsById = nextMap
        guard lastSignature != signature else { return }
        let previousIds = Set(currentRowIds)
        self.lastSignature = signature
        self.currentRowIds = nextIds

        var snapshot = NSDiffableDataSourceSnapshot<Int, String>()
        snapshot.appendSections([0])
        snapshot.appendItems(nextIds, toSection: 0)
        let retainedIds = nextIds.filter { previousIds.contains($0) }
        if !retainedIds.isEmpty {
            snapshot.reconfigureItems(retainedIds)
        }
        dataSource.apply(snapshot, animatingDifferences: false)

        if items.contains(where: { $0.reuseCategory == .mermaid }), mermaidPrewarmTask == nil {
            mermaidPrewarmTask = Task { @MainActor [weak self] in
                await MermaidWebViewPrewarmer.prewarmIfNeeded {
                    self?.isUserScrolling ?? true
                }
            }
        }
    }

    // MARK: - UIScrollViewDelegate

    func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
        isUserScrolling = true
    }

    func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
        if !decelerate {
            isUserScrolling = false
        }
    }

    func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
        isUserScrolling = false
    }

    func scrollViewDidEndScrollingAnimation(_ scrollView: UIScrollView) {
        isUserScrolling = false
    }
}
#endif
