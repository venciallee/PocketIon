import AntigravityData
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

#if canImport(UIKit)
/// An inline name inside the TextKit 2 composer (`\u{FFFC}`). One UTF-16 slot for the cursor,
/// Backspace, selection, and Undo.
internal final class InlineNameTextAttachment: NSTextAttachment {
    let ref: ComposerNameRef
    let capsule: PromptCapsule

    init(
        ref: ComposerNameRef,
        image: UIImage,
        bounds: CGRect,
        language: AppLanguage
    ) {
        self.ref = ref
        self.capsule = ref.capsule
        super.init(data: nil, ofType: nil)
        self.image = image
        self.bounds = bounds
        self.accessibilityLabel = ref.spokenName(language)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("InlineNameTextAttachment is created in code only")
    }
}

/// Renders and caches the small grey inline capsule for TextKit 2 `NSTextAttachment`.
/// Geometry comes strictly from `PocketIonSpec.Chip`:
/// - height: `Chip.inBox` (20pt scaled), corner: `Chip.inBoxCorner` (10pt scaled), side padding: `Chip.inBoxSide` (6pt scaled)
/// - fill: `inkReading` at 7% light / 12% dark, no border, no blue, no `✕`
/// - glyph: `Chip.inMessage` (15pt scaled) + `Chip.inMessageGap` (3pt scaled), same colors as sent messages
/// - label: composer text size, medium weight, `inkReading`, exact baseline alignment, middle-truncated if wider than line.
@MainActor
internal enum InlineComposerCapsuleRenderer {
    private static let cache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.countLimit = 256
        return c
    }()

    static func bodyFont(for traitCollection: UITraitCollection?) -> UIFont {
        let base = UIFont.systemFont(ofSize: PocketIonTypography.Style.callout.basePointSize, weight: .regular)
        return UIFontMetrics(forTextStyle: .callout).scaledFont(for: base, compatibleWith: traitCollection)
    }

    static func fontScale(for bodyFont: UIFont) -> CGFloat {
        max(1.0, bodyFont.pointSize / PocketIonTypography.Style.callout.basePointSize)
    }

    static func lineHeight(for bodyFont: UIFont) -> CGFloat {
        let scale = fontScale(for: bodyFont)
        let capsuleH = PocketIonSpec.Chip.inBox * scale
        return max(ceil(bodyFont.lineHeight), ceil(capsuleH) + 1)
    }

    static func attachment(
        for ref: ComposerNameRef,
        bodyFont: UIFont,
        maxWidth: CGFloat,
        colorScheme: ColorScheme,
        displayScale: CGFloat,
        language: AppLanguage
    ) -> InlineNameTextAttachment {
        let scale = fontScale(for: bodyFont)
        let capsuleH = PocketIonSpec.Chip.inBox * scale
        let corner = PocketIonSpec.Chip.inBoxCorner * scale
        let sidePad = PocketIonSpec.Chip.inBoxSide * scale
        let isDark = (colorScheme == .dark)

        let mediumFont = UIFont.systemFont(ofSize: bodyFont.pointSize, weight: .medium)
        let capsule = ref.capsule
        let glyphImage = InlinePromptGlyphs.image(
            for: capsule,
            scale: scale,
            colorScheme: colorScheme,
            displayScale: displayScale
        )
        let glyphAdvance = glyphImage?.size.width ?? 0

        // Baseline math: place capsule vertically centered on capHeight / 2 without dipping below
        // bodyFont.descender so TextKit 2 keeps the exact same line fragment height (± 0.0pt) for
        // both Latin and CJK lines.
        let midAboveBaseline = bodyFont.capHeight * 0.5
        let baselineOffsetY = max(bodyFont.descender, midAboveBaseline - capsuleH * 0.5)
        let baselineYInImage = capsuleH + baselineOffsetY

        let trait = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
        let resolvedInk = UIColor(AntigravityTheme.inkReading).resolvedColor(with: trait)
        let labelAttr: [NSAttributedString.Key: Any] = [
            .font: mediumFont,
            .foregroundColor: resolvedInk,
        ]
        let rawLabel = ref.label as NSString
        let fullLabelWidth = ceil(rawLabel.size(withAttributes: labelAttr).width)

        let minChipNameWidth = ceil(
            CGFloat(PocketIonSpec.Limit.chipName) * mediumFont.pointSize * 0.52
        )
        let effectiveMaxWidth = max(
            min(maxWidth, sidePad * 2 + glyphAdvance + fullLabelWidth),
            min(maxWidth, sidePad * 2 + glyphAdvance + minChipNameWidth)
        )
        let clampedAvailableLabelWidth = max(16, effectiveMaxWidth - sidePad * 2 - glyphAdvance)
        let needsTruncation = fullLabelWidth > clampedAvailableLabelWidth + 0.5
        let drawnLabelWidth = needsTruncation ? clampedAvailableLabelWidth : fullLabelWidth
        let capsuleW = ceil(sidePad * 2 + glyphAdvance + drawnLabelWidth)

        let bucketedWidth = Int(capsuleW.rounded(.up))
        let fileKey = capsule.glyph == .file
            ? FileTypeIconResolver.drawingKey(for: capsule.filePath, isDirectory: capsule.kind == .folder)
            : ""
        let cacheKey = "\(ref.kind.rawValue)|\(ref.label)|\(fileKey)|\(Int((bodyFont.pointSize * 10).rounded()))|\(isDark)|\(Int((displayScale * 10).rounded()))|\(bucketedWidth)" as NSString

        let bounds = CGRect(x: 0, y: baselineOffsetY, width: capsuleW, height: capsuleH)
        if let cached = cache.object(forKey: cacheKey) {
            return InlineNameTextAttachment(ref: ref, image: cached, bounds: bounds, language: language)
        }

        let format = UIGraphicsImageRendererFormat()
        format.scale = max(1, displayScale)
        format.opaque = false
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: capsuleW, height: capsuleH), format: format)
        let rendered = renderer.image { ctx in
            let rect = CGRect(origin: .zero, size: CGSize(width: capsuleW, height: capsuleH))
            let bgAlpha: CGFloat = isDark ? 0.12 : 0.07
            resolvedInk.withAlphaComponent(bgAlpha).setFill()
            UIBezierPath(roundedRect: rect, cornerRadius: corner).fill()

            if let glyphImage {
                let glyphY = (capsuleH - glyphImage.size.height) * 0.5
                glyphImage.draw(in: CGRect(x: sidePad, y: glyphY, width: glyphImage.size.width, height: glyphImage.size.height))
            }

            let textX = sidePad + glyphAdvance
            let textY = baselineYInImage - mediumFont.ascender
            let textRect = CGRect(
                x: textX,
                y: textY,
                width: drawnLabelWidth,
                height: ceil(mediumFont.lineHeight)
            )
            let pStyle = NSMutableParagraphStyle()
            pStyle.lineBreakMode = .byTruncatingMiddle
            var drawAttrs = labelAttr
            drawAttrs[.paragraphStyle] = pStyle
            rawLabel.draw(
                with: textRect,
                options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine],
                attributes: drawAttrs,
                context: nil
            )
        }
        cache.setObject(rendered, forKey: cacheKey)
        return InlineNameTextAttachment(ref: ref, image: rendered, bounds: bounds, language: language)
    }
}

/// Custom TextKit 2 `UITextView` backing `ComposerInlineTextView`:
/// - Each inline name is a single `InlineNameTextAttachment` (`\u{FFFC}`), giving atomic cursor,
///   Backspace, selection, and Undo behavior out of the box.
/// - Overrides Copy/Cut/Paste so names round-trip as `/plan`, `@bucket.go` and long pastes extract to cards.
/// - Handles tapping an inline name to select it and show the system Cut/Copy menu.
/// - Exposes VoiceOver `accessibilityCustomActions` (`"Remove /plan"`).
internal final class InlineComposerUITextView: UITextView, UIGestureRecognizerDelegate {
    static let unconstrainedContainerHeight = CGFloat(ComposerInlineSizingPolicy.unconstrainedContainerHeight)

    var onCopyDraftSlice: ((NSRange) -> String)?
    var onPastePlainText: ((String) -> Void)?
    var onSelectAttachmentAtOffset: ((Int) -> Void)?
    var onRemoveAttachmentAtOffset: ((Int) -> Void)?
    var onHardwareReturn: (() -> Bool)?
    var onHardwareEscape: (() -> Bool)?
    var onTouched: (() -> Void)?
    var onBoundsWidthChanged: ((CGFloat) -> Void)?
    var onMeasurePureSize: ((CGSize) -> CGSize)?
    var reportedIntrinsicHeight: CGFloat = UIView.noIntrinsicMetric
    var currentLanguage: AppLanguage = .english
    var currentNamesByOffset: [Int: ComposerNameRef] = [:]
    var currentAccessibilityValue: String?

    private(set) var allowsVerticalOverflowScroll: Bool = false

    override var intrinsicContentSize: CGSize {
        // Report no intrinsic width so SwiftUI always dictates the wrapping width, while keeping
        // the clamped height for SwiftUI layout invalidation.
        CGSize(width: UIView.noIntrinsicMetric, height: reportedIntrinsicHeight)
    }

    override var bounds: CGRect {
        didSet {
            if abs(bounds.width - oldValue.width) > 0.5 {
                ensureTextContainerMatchesBoundsWidth()
            }
        }
    }

    override var frame: CGRect {
        didSet {
            if abs(frame.width - oldValue.width) > 0.5 {
                ensureTextContainerMatchesBoundsWidth()
            }
        }
    }

    override var accessibilityValue: String? {
        get {
            if !currentNamesByOffset.isEmpty, let spoken = currentAccessibilityValue {
                return spoken
            }
            return super.accessibilityValue
        }
        set {
            super.accessibilityValue = newValue
        }
    }

    private var editMenuInteraction: UIEditMenuInteraction?
    private var tapRecognizer: UITapGestureRecognizer?
    private var lastSyncedBoundsWidth: CGFloat = 0
    private var isSyncingContainerWidth: Bool = false

    init() {
        // TextKit 2 initialization (`usingTextLayoutManager: true`)
        super.init(frame: .zero, textContainer: nil)
        setup()
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("InlineComposerUITextView is created in code only")
    }

    private func setup() {
        backgroundColor = .clear
        // Keep `isScrollEnabled = true` at all times so UIKit never enters non-scrolling
        // auto-shrink mode (which can collapse TextKit 2's container/content width on IME edits
        // and SwiftUI probes). Overflow scrolling is gated via `bounces` + `showsVerticalScrollIndicator`
        // + zeroed `contentOffset` when all lines fit inside `maxVisibleLines`.
        isScrollEnabled = true
        bounces = false
        alwaysBounceVertical = false
        alwaysBounceHorizontal = false
        contentInsetAdjustmentBehavior = .never
        font = InlineComposerCapsuleRenderer.bodyFont(for: traitCollection)
        textContainerInset = .zero
        textContainer.lineFragmentPadding = 0
        textContainer.lineBreakMode = .byWordWrapping
        textContainer.widthTracksTextView = true
        textContainer.heightTracksTextView = false
        textContainer.maximumNumberOfLines = 0
        adjustsFontForContentSizeCategory = true
        keyboardDismissMode = .interactive
        returnKeyType = .default
        autocorrectionType = .default
        spellCheckingType = .default
        showsHorizontalScrollIndicator = false
        showsVerticalScrollIndicator = false

        let tap = UITapGestureRecognizer(target: self, action: #selector(handleAttachmentTap(_:)))
        tap.cancelsTouchesInView = false
        tap.delegate = self
        addGestureRecognizer(tap)
        self.tapRecognizer = tap

        let menu = UIEditMenuInteraction(delegate: nil)
        addInteraction(menu)
        self.editMenuInteraction = menu
    }

    func updateOverflowScrolling(enabled: Bool) {
        if allowsVerticalOverflowScroll != enabled {
            allowsVerticalOverflowScroll = enabled
        }
        if showsVerticalScrollIndicator != enabled {
            showsVerticalScrollIndicator = enabled
        }
        if bounces != enabled {
            bounces = enabled
        }
        if !enabled && !isDragging && !isDecelerating {
            if abs(contentOffset.x) > 0.5 || abs(contentOffset.y) > 0.5 {
                setContentOffset(.zero, animated: false)
            }
        }
    }

    override func sizeThatFits(_ size: CGSize) -> CGSize {
        if let onMeasurePureSize {
            return onMeasurePureSize(size)
        }
        let fallbackWidth = CGFloat(
            ComposerInlineSizingPolicy.resolvedLiveMeasurementWidth(
                boundsWidth: Double(bounds.width),
                fallbackWindowWidth: window.map { Double($0.bounds.width) }
            )
        )
        let safeWidth = (size.width.isFinite && size.width > 1) ? size.width : fallbackWidth
        let safeHeight = (reportedIntrinsicHeight.isFinite && reportedIntrinsicHeight > 0)
            ? reportedIntrinsicHeight
            : InlineComposerCapsuleRenderer.lineHeight(for: font ?? InlineComposerCapsuleRenderer.bodyFont(for: traitCollection))
        return CGSize(width: safeWidth, height: safeHeight)
    }

    override func layoutSubviews() {
        ensureTextContainerMatchesBoundsWidth()
        super.layoutSubviews()
        ensureTextContainerMatchesBoundsWidth()
        if !isDragging && !isDecelerating {
            if !allowsVerticalOverflowScroll {
                if abs(contentOffset.x) > 0.5 || abs(contentOffset.y) > 0.5 {
                    setContentOffset(.zero, animated: false)
                }
            } else if abs(contentOffset.x) > 0.5 {
                setContentOffset(CGPoint(x: 0, y: contentOffset.y), animated: false)
            }
        }
        if bounds.width > 1, abs(bounds.width - lastSyncedBoundsWidth) > 0.5 {
            lastSyncedBoundsWidth = bounds.width
            onBoundsWidthChanged?(bounds.width)
        }
    }

    func ensureTextContainerMatchesBoundsWidth() {
        guard !isSyncingContainerWidth else { return }
        let horizontalInsets = textContainerInset.left + textContainerInset.right
        guard let targetWidthDouble = ComposerInlineSizingPolicy.resolvedContainerWidth(
            boundsWidth: Double(bounds.width),
            horizontalInsets: Double(horizontalInsets)
        ) else {
            return
        }
        let targetWidth = CGFloat(targetWidthDouble)
        if !textContainer.widthTracksTextView {
            textContainer.widthTracksTextView = true
        }
        if textContainer.heightTracksTextView {
            textContainer.heightTracksTextView = false
        }
        if ComposerInlineSizingPolicy.needsContainerWidthSync(
            currentContainerWidth: Double(textContainer.size.width),
            targetContainerWidth: Double(targetWidth)
        ) {
            isSyncingContainerWidth = true
            defer { isSyncingContainerWidth = false }
            textContainer.size = CGSize(width: targetWidth, height: Self.unconstrainedContainerHeight)
            if let layoutManager = textLayoutManager {
                layoutManager.invalidateLayout(for: layoutManager.documentRange)
                if window != nil {
                    layoutManager.textViewportLayoutController.layoutViewport()
                }
            }
        }
    }

    override var keyCommands: [UIKeyCommand]? {
        let enter = UIKeyCommand(input: "\r", modifierFlags: [], action: #selector(handleHardwareReturnKey))
        enter.wantsPriorityOverSystemBehavior = true
        let escape = UIKeyCommand(input: UIKeyCommand.inputEscape, modifierFlags: [], action: #selector(handleHardwareEscapeKey))
        escape.wantsPriorityOverSystemBehavior = true
        return [enter, escape]
    }

    @objc private func handleHardwareReturnKey() {
        if onHardwareReturn?() == true {
            return
        }
        insertText("\n")
    }

    @objc private func handleHardwareEscapeKey() {
        _ = onHardwareEscape?()
    }

    override func copy(_ sender: Any?) {
        let sel = selectedRange
        guard sel.length > 0 else {
            super.copy(sender)
            return
        }
        if let serialized = onCopyDraftSlice?(sel) {
            UIPasteboard.general.string = serialized
        } else {
            super.copy(sender)
        }
    }

    override func cut(_ sender: Any?) {
        let sel = selectedRange
        guard sel.length > 0 else {
            super.cut(sender)
            return
        }
        if let serialized = onCopyDraftSlice?(sel) {
            UIPasteboard.general.string = serialized
        }
        if let range = selectedTextRange {
            replace(range, withText: "")
        }
    }

    override func paste(_ sender: Any?) {
        if let pasted = UIPasteboard.general.string, !pasted.isEmpty {
            onPastePlainText?(pasted)
            return
        }
        super.paste(sender)
    }

    func gestureRecognizer(
        _ gestureRecognizer: UIGestureRecognizer,
        shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer
    ) -> Bool {
        true
    }

    @objc private func handleAttachmentTap(_ recognizer: UITapGestureRecognizer) {
        guard recognizer.state == .ended else { return }
        onTouched?()
        let point = recognizer.location(in: self)
        guard let hitOffset = attachmentOffset(at: point) else { return }
        if !isFirstResponder {
            becomeFirstResponder()
        }
        let targetRange = NSRange(location: hitOffset, length: 1)
        if selectedRange != targetRange {
            selectedRange = targetRange
        }
        onSelectAttachmentAtOffset?(hitOffset)
        if let startPos = position(from: beginningOfDocument, offset: hitOffset),
           let endPos = position(from: startPos, offset: 1),
           let textRange = textRange(from: startPos, to: endPos) {
            let rect = firstRect(for: textRange)
            let anchor = CGPoint(x: rect.midX, y: rect.minY)
            let config = UIEditMenuConfiguration(identifier: "inline-name-\(hitOffset)", sourcePoint: anchor)
            editMenuInteraction?.presentEditMenu(with: config)
        }
    }

    private func attachmentOffset(at point: CGPoint) -> Int? {
        guard !currentNamesByOffset.isEmpty else { return nil }
        for (offset, _) in currentNamesByOffset {
            guard let start = position(from: beginningOfDocument, offset: offset),
                  let end = position(from: start, offset: 1),
                  let range = textRange(from: start, to: end) else { continue }
            let rect = firstRect(for: range).insetBy(dx: -3, dy: -4)
            if rect.contains(point) {
                return offset
            }
        }
        return nil
    }

    func rebuildAccessibilityCustomActions() {
        let sorted = currentNamesByOffset.sorted { $0.key < $1.key }
        if sorted.isEmpty {
            if accessibilityCustomActions != nil {
                accessibilityCustomActions = nil
            }
            return
        }
        let lang = currentLanguage
        accessibilityCustomActions = sorted.map { offset, ref in
            UIAccessibilityCustomAction(name: PocketIonWords.removeWhat(ref.label, lang)) { [weak self] _ in
                self?.onRemoveAttachmentAtOffset?(offset)
                return true
            }
        }
    }
}

/// SwiftUI bridge around `InlineComposerUITextView` (TextKit 2).
/// Replaces `SwiftUI.TextField` + `TypedTokenColor` across Home, Conversation, New Automation, and Share handoff.
internal struct ComposerInlineTextView: UIViewRepresentable {
    @Binding var draft: ComposerDraft
    @Binding var cursorOffset: Int
    @Binding var isFocused: Bool
    @Binding var hasTouched: Bool
    @Binding var hasMarkedText: Bool
    @Binding var measuredHeightBucket: Int
    let placeholder: String
    let isLargePlaceholderHidden: Bool
    let knownCommands: KnownCommands
    let resolveSlashCommand: (String) -> SlashCommandItem?
    let language: AppLanguage
    let isVoiceActive: Bool
    let maxVisibleLines: Int
    let onSelectHighlightedAutocomplete: () -> Bool
    let onDismissAutocomplete: () -> Bool
    let onSubmit: () -> Void
    let onPasteLongText: (String) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var displayScale

    func makeCoordinator() -> Coordinator {
        Coordinator(self)
    }

    func makeUIView(context: Context) -> InlineComposerUITextView {
        let tv = InlineComposerUITextView()
        tv.delegate = context.coordinator
        tv.tintColor = UIColor(AntigravityTheme.accentPeriwinkle)
        tv.textColor = UIColor(AntigravityTheme.inkReading)
        tv.accessibilityIdentifier = PocketIonAccessibilityID.Composer.textInput
        tv.accessibilityLabel = placeholder
        tv.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        tv.setContentHuggingPriority(.defaultLow, for: .horizontal)
        tv.setContentHuggingPriority(.required, for: .vertical)
        tv.setContentCompressionResistancePriority(.required, for: .vertical)

        context.coordinator.bindCallbacks(on: tv)
        context.coordinator.syncFromSwiftUI(tv: tv, parent: self, colorScheme: colorScheme, displayScale: displayScale)
        return tv
    }

    func updateUIView(_ uiView: InlineComposerUITextView, context: Context) {
        context.coordinator.parent = self
        context.coordinator.colorScheme = colorScheme
        context.coordinator.displayScale = displayScale
        if uiView.currentLanguage != language {
            uiView.currentLanguage = language
        }
        if uiView.accessibilityLabel != placeholder {
            uiView.accessibilityLabel = placeholder
        }
        context.coordinator.syncFromSwiftUI(tv: uiView, parent: self, colorScheme: colorScheme, displayScale: displayScale)
    }

    func sizeThatFits(
        _ proposal: ProposedViewSize,
        uiView: InlineComposerUITextView,
        context: Context
    ) -> CGSize? {
        let proposedWidth = proposal.width.map { Double($0) }
        let windowWidth = uiView.window.map { Double($0.bounds.width) }
        let resolution = ComposerInlineSizingPolicy.resolveProposal(
            proposalWidth: proposedWidth,
            boundsWidth: Double(uiView.bounds.width),
            fallbackWindowWidth: windowWidth
        )
        switch resolution {
        case .collapsedMinimum:
            let style = context.coordinator.resolvedStyle(for: uiView.traitCollection)
            let verticalInsets = uiView.textContainerInset.top + uiView.textContainerInset.bottom
            let minHeight = ceil(style.lineHeight + verticalInsets)
            return CGSize(width: 0, height: minHeight)

        case .fallbackFullWidth(let fallbackWidthDouble):
            let fallbackWidth = CGFloat(fallbackWidthDouble)
            let layout = context.coordinator.measuredLayout(
                for: uiView,
                width: fallbackWidth,
                maxVisibleLines: maxVisibleLines
            )
            return CGSize(width: fallbackWidth, height: layout.clampedHeight)

        case .concrete(let safeWidthDouble):
            let safeWidth = CGFloat(safeWidthDouble)
            let layout = context.coordinator.measuredLayout(
                for: uiView,
                width: safeWidth,
                maxVisibleLines: maxVisibleLines
            )
            let isSpeculative = ComposerInlineSizingPolicy.isSpeculativeWidthProbe(
                probeWidth: safeWidthDouble,
                boundsWidth: Double(uiView.bounds.width)
            )
            if !isSpeculative {
                uiView.reportedIntrinsicHeight = layout.clampedHeight
                context.coordinator.recordLayoutHeight(layout.clampedHeight)
                uiView.updateOverflowScrolling(enabled: layout.shouldScroll)
            }
            return CGSize(width: safeWidth, height: layout.clampedHeight)
        }
    }

    @MainActor
    final class Coordinator: NSObject, UITextViewDelegate {
        struct CachedStyle {
            let contentSizeCategory: UIContentSizeCategory
            let font: UIFont
            let fontPointSizeTenths: Int
            let lineHeight: CGFloat
            let baseAttributes: [NSAttributedString.Key: Any]
        }

        struct CachedMeasurement {
            let textVersion: UInt64
            let quantizedWidth: Int
            let fontPointSizeTenths: Int
            let maxVisibleLines: Int
            let clampedHeight: CGFloat
            let shouldScroll: Bool
        }

        var parent: ComposerInlineTextView
        var colorScheme: ColorScheme = .light
        var displayScale: CGFloat = 2.0
        private var isApplyingProgrammaticUpdate = false
        private var lastSyncedDraft: ComposerDraft?
        private var lastRenderStyleKey: String = ""
        private var textVersion: UInt64 = 0
        private var lastReportedHeight: CGFloat = 0
        private var lastHighlightRange: NSRange?
        private var lastSelectionVersion: UInt64 = .max
        private var lastSelectionCursor: Int = -1
        private var cachedStyle: CachedStyle?
        private var cachedMeasurement: CachedMeasurement?
        private weak var textView: InlineComposerUITextView?

        init(_ parent: ComposerInlineTextView) {
            self.parent = parent
        }

        func recordLayoutHeight(_ height: CGFloat) {
            lastReportedHeight = height
        }

        func bindCallbacks(on tv: InlineComposerUITextView) {
            self.textView = tv
            tv.onTouched = { [weak self] in
                guard let self else { return }
                if !self.parent.hasTouched {
                    self.parent.hasTouched = true
                }
            }
            tv.onBoundsWidthChanged = { [weak self, weak tv] _ in
                guard let self, let tv else { return }
                self.cachedMeasurement = nil
                self.updateHeightIfNeeded(for: tv, allowSyncBindingUpdate: false)
            }
            tv.onMeasurePureSize = { [weak self, weak tv] requested in
                guard let self, let tv else { return requested }
                let fallbackWidth = CGFloat(
                    ComposerInlineSizingPolicy.resolvedLiveMeasurementWidth(
                        boundsWidth: Double(tv.bounds.width),
                        fallbackWindowWidth: tv.window.map { Double($0.bounds.width) }
                    )
                )
                let safeWidth = (requested.width.isFinite && requested.width > 1) ? requested.width : fallbackWidth
                let layout = self.measuredLayout(
                    for: tv,
                    width: safeWidth,
                    maxVisibleLines: self.parent.maxVisibleLines
                )
                return CGSize(width: safeWidth, height: layout.clampedHeight)
            }
            tv.onCopyDraftSlice = { [weak self, weak tv] range in
                guard let self, let tv else { return "" }
                let draft = self.extractDraft(from: tv)
                let snap = draft.toAttachmentSnapshot()
                let ns = snap.text as NSString
                let safeStart = max(0, min(range.location, ns.length))
                let safeEnd = max(safeStart, min(range.location + range.length, ns.length))
                let sub = ns.substring(with: NSRange(location: safeStart, length: safeEnd - safeStart))
                var subMap: [Int: ComposerNameRef] = [:]
                for (offset, ref) in snap.namesByOffset where offset >= safeStart && offset < safeEnd {
                    subMap[offset - safeStart] = ref
                }
                return ComposerDraft.fromAttachmentSnapshot(text: sub, namesByOffset: subMap).plainText
            }
            tv.onPastePlainText = { [weak self, weak tv] pasted in
                guard let self, let tv else { return }
                self.handlePaste(pasted, in: tv)
            }
            tv.onSelectAttachmentAtOffset = { [weak self] offset in
                guard let self else { return }
                self.parent.cursorOffset = offset
            }
            tv.onRemoveAttachmentAtOffset = { [weak self, weak tv] offset in
                guard let self, let tv else { return }
                self.removeAttachment(at: offset, in: tv)
            }
            tv.onHardwareReturn = { [weak self, weak tv] in
                guard let self, let tv else { return false }
                if tv.markedTextRange != nil { return false }
                if self.parent.onSelectHighlightedAutocomplete() {
                    return true
                }
                if self.tryCommitKnownName(in: tv, triggerChar: "\n") {
                    return true
                }
                self.parent.onSubmit()
                return true
            }
            tv.onHardwareEscape = { [weak self] in
                self?.parent.onDismissAutocomplete() ?? false
            }
        }

        func resolvedStyle(for traitCollection: UITraitCollection) -> CachedStyle {
            let category = traitCollection.preferredContentSizeCategory
            if let existing = cachedStyle, existing.contentSizeCategory == category {
                return existing
            }
            let bodyFont = InlineComposerCapsuleRenderer.bodyFont(for: traitCollection)
            let lineH = InlineComposerCapsuleRenderer.lineHeight(for: bodyFont)
            let pStyle = NSMutableParagraphStyle()
            pStyle.minimumLineHeight = lineH
            pStyle.maximumLineHeight = lineH
            pStyle.lineBreakMode = .byWordWrapping
            pStyle.lineBreakStrategy = []
            let attrs: [NSAttributedString.Key: Any] = [
                .font: bodyFont,
                .foregroundColor: UIColor(AntigravityTheme.inkReading),
                .paragraphStyle: pStyle,
            ]
            let built = CachedStyle(
                contentSizeCategory: category,
                font: bodyFont,
                fontPointSizeTenths: Int((bodyFont.pointSize * 10).rounded()),
                lineHeight: lineH,
                baseAttributes: attrs
            )
            cachedStyle = built
            return built
        }

        func measuredLayout(
            for tv: InlineComposerUITextView,
            width: CGFloat,
            maxVisibleLines: Int
        ) -> (clampedHeight: CGFloat, shouldScroll: Bool) {
            let style = resolvedStyle(for: tv.traitCollection)
            let quantizedWidth = Int(width.rounded())
            if let cached = cachedMeasurement,
               cached.textVersion == textVersion,
               cached.quantizedWidth == quantizedWidth,
               cached.fontPointSizeTenths == style.fontPointSizeTenths,
               cached.maxVisibleLines == maxVisibleLines {
                return (cached.clampedHeight, cached.shouldScroll)
            }

            let verticalInsets = tv.textContainerInset.top + tv.textContainerInset.bottom
            let minHeight = ceil(style.lineHeight + verticalInsets)

            let clampedHeight: CGFloat
            let shouldScroll: Bool
            if let attributed = tv.attributedText, attributed.length > 0 {
                // Measure purely offscreen via NSAttributedString.boundingRect so speculative
                // SwiftUI width probes and per-keystroke IME checks never mutate the live
                // UITextView's NSTextContainer or force TextKit 2 container relayouts.
                let horizontalInsets = tv.textContainerInset.left + tv.textContainerInset.right
                let targetContainerWidth = max(1, width - horizontalInsets)
                let rawRect = attributed.boundingRect(
                    with: CGSize(
                        width: targetContainerWidth,
                        height: InlineComposerUITextView.unconstrainedContainerHeight
                    ),
                    options: [.usesLineFragmentOrigin, .usesFontLeading],
                    context: nil
                )
                let rawString = attributed.string
                let hasTrailingNewline = rawString.hasSuffix("\n") || rawString.hasSuffix("\r")
                let resolved = ComposerInlineSizingPolicy.resolvedClampedHeight(
                    measuredTextHeight: Double(rawRect.height),
                    hasTrailingNewline: hasTrailingNewline,
                    lineHeight: Double(style.lineHeight),
                    verticalInsets: Double(verticalInsets),
                    maxVisibleLines: maxVisibleLines
                )
                clampedHeight = CGFloat(resolved.clampedHeight)
                shouldScroll = resolved.shouldScroll
            } else {
                clampedHeight = minHeight
                shouldScroll = false
            }

            cachedMeasurement = CachedMeasurement(
                textVersion: textVersion,
                quantizedWidth: quantizedWidth,
                fontPointSizeTenths: style.fontPointSizeTenths,
                maxVisibleLines: maxVisibleLines,
                clampedHeight: clampedHeight,
                shouldScroll: shouldScroll
            )
            return (clampedHeight, shouldScroll)
        }

        private func updateHeightIfNeeded(
            for tv: InlineComposerUITextView,
            allowSyncBindingUpdate: Bool
        ) {
            let hasBoundsWidth = tv.bounds.width > 1
            let safeWidth = CGFloat(
                ComposerInlineSizingPolicy.resolvedLiveMeasurementWidth(
                    boundsWidth: Double(tv.bounds.width),
                    fallbackWindowWidth: tv.window.map { Double($0.bounds.width) }
                )
            )
            let layout = measuredLayout(for: tv, width: safeWidth, maxVisibleLines: parent.maxVisibleLines)
            tv.reportedIntrinsicHeight = layout.clampedHeight
            if hasBoundsWidth {
                tv.updateOverflowScrolling(enabled: layout.shouldScroll)
            }
            if abs(layout.clampedHeight - lastReportedHeight) > 0.5 {
                lastReportedHeight = layout.clampedHeight
                tv.invalidateIntrinsicContentSize()
                let nextBucket = Int(layout.clampedHeight.rounded())
                if parent.measuredHeightBucket != nextBucket {
                    if allowSyncBindingUpdate {
                        parent.measuredHeightBucket = nextBucket
                    } else {
                        Task { @MainActor [weak self] in
                            guard let self else { return }
                            if self.parent.measuredHeightBucket != nextBucket {
                                self.parent.measuredHeightBucket = nextBucket
                            }
                        }
                    }
                }
            }
        }

        func syncFromSwiftUI(
            tv: InlineComposerUITextView,
            parent: ComposerInlineTextView,
            colorScheme: ColorScheme,
            displayScale: CGFloat
        ) {
            // Focus sync
            if parent.isFocused && !tv.isFirstResponder && !parent.isVoiceActive && tv.window != nil {
                DispatchQueue.main.async { [weak tv] in
                    guard let tv, tv.window != nil, !tv.isFirstResponder else { return }
                    tv.becomeFirstResponder()
                }
            } else if !parent.isFocused && tv.isFirstResponder {
                DispatchQueue.main.async { [weak tv] in
                    guard let tv, tv.isFirstResponder else { return }
                    tv.resignFirstResponder()
                }
            }

            tv.ensureTextContainerMatchesBoundsWidth()

            // Never clobber active IME marked text (Chinese/Pinyin composition).
            if tv.markedTextRange != nil {
                return
            }

            let style = resolvedStyle(for: tv.traitCollection)
            if tv.font == nil || abs((tv.font?.pointSize ?? 0) - style.font.pointSize) > 0.1 {
                tv.font = style.font
            }
            let containerWidth = max(180, tv.bounds.width - tv.textContainerInset.left - tv.textContainerInset.right - 4)
            let widthBucket = parent.draft.hasNames ? Int(containerWidth / 16) : 0
            let styleKey = "\(style.fontPointSizeTenths)|\(colorScheme == .dark)|\(Int((displayScale * 10).rounded()))|\(widthBucket)|\(parent.language.rawValue)"

            let styleChanged = (styleKey != lastRenderStyleKey)
            let draftChanged = (lastSyncedDraft == nil) || (parent.draft != lastSyncedDraft)

            guard draftChanged || styleChanged else { return }

            lastRenderStyleKey = styleKey
            if !draftChanged && parent.draft.isEmpty && tv.attributedText.length == 0 {
                tv.typingAttributes = style.baseAttributes
                updateHeightIfNeeded(for: tv, allowSyncBindingUpdate: false)
                return
            }

            let liveDraft = draftChanged ? extractDraft(from: tv) : parent.draft
            let needsApply = styleChanged || (parent.draft != liveDraft) || lastSyncedDraft == nil
            lastSyncedDraft = parent.draft
            if needsApply {
                applyDraft(
                    parent.draft,
                    to: tv,
                    targetCursor: draftChanged ? parent.cursorOffset : tv.selectedRange.location,
                    style: style,
                    maxWidth: containerWidth,
                    colorScheme: colorScheme,
                    displayScale: displayScale
                )
            }
        }

        private func ensureTypingAttributesIfNeeded(on tv: InlineComposerUITextView, style: CachedStyle) {
            if tv.attributedText.length == 0 {
                tv.typingAttributes = style.baseAttributes
                return
            }
            let currentFont = tv.typingAttributes[.font] as? UIFont
            if currentFont == nil || abs((currentFont?.pointSize ?? 0) - style.font.pointSize) > 0.1 || tv.typingAttributes[.paragraphStyle] == nil {
                tv.typingAttributes = style.baseAttributes
            }
        }

        private func buildAttributedString(
            for draft: ComposerDraft,
            style: CachedStyle,
            maxWidth: CGFloat,
            colorScheme: ColorScheme,
            displayScale: CGFloat
        ) -> (attributed: NSMutableAttributedString, namesByOffset: [Int: ComposerNameRef]) {
            let attrs = style.baseAttributes
            let out = NSMutableAttributedString()
            var map: [Int: ComposerNameRef] = [:]
            var utf16Offset = 0
            for part in draft.parts {
                switch part {
                case .text(let value):
                    out.append(NSAttributedString(string: value, attributes: attrs))
                    utf16Offset += value.utf16.count
                case .name(let ref):
                    let attachment = InlineComposerCapsuleRenderer.attachment(
                        for: ref,
                        bodyFont: style.font,
                        maxWidth: maxWidth,
                        colorScheme: colorScheme,
                        displayScale: displayScale,
                        language: parent.language
                    )
                    let piece = NSMutableAttributedString(attachment: attachment)
                    piece.addAttributes(attrs, range: NSRange(location: 0, length: piece.length))
                    out.append(piece)
                    map[utf16Offset] = ref
                    utf16Offset += piece.length
                }
            }
            return (out, map)
        }

        private func applyDraft(
            _ draft: ComposerDraft,
            to tv: InlineComposerUITextView,
            targetCursor: Int,
            style: CachedStyle,
            maxWidth: CGFloat,
            colorScheme: ColorScheme,
            displayScale: CGFloat
        ) {
            isApplyingProgrammaticUpdate = true
            defer { isApplyingProgrammaticUpdate = false }

            let built = buildAttributedString(
                for: draft,
                style: style,
                maxWidth: maxWidth,
                colorScheme: colorScheme,
                displayScale: displayScale
            )
            textVersion &+= 1
            cachedMeasurement = nil
            lastHighlightRange = nil
            tv.attributedText = built.attributed
            tv.typingAttributes = style.baseAttributes
            if !built.namesByOffset.isEmpty || !tv.currentNamesByOffset.isEmpty {
                tv.currentNamesByOffset = built.namesByOffset
                tv.currentAccessibilityValue = draft.hasNames ? draft.accessibilityText(parent.language) : nil
                tv.rebuildAccessibilityCustomActions()
            }

            let clamped = max(0, min(targetCursor, built.attributed.length))
            tv.selectedRange = NSRange(location: clamped, length: 0)
            lastSelectionVersion = textVersion
            lastSelectionCursor = clamped
            updateActiveTriggerHighlight(in: tv, draft: draft)
            updateHeightIfNeeded(for: tv, allowSyncBindingUpdate: false)
            if parent.hasMarkedText && tv.markedTextRange == nil {
                Task { @MainActor [weak self] in
                    guard let self, self.textView?.markedTextRange == nil else { return }
                    if self.parent.hasMarkedText {
                        self.parent.hasMarkedText = false
                    }
                }
            }
        }

        func extractDraft(from tv: InlineComposerUITextView) -> ComposerDraft {
            guard let attr = tv.attributedText, attr.length > 0 else { return .empty }
            let raw = attr.string
            if !raw.utf16.contains(ComposerDraft.attachmentUTF16) {
                return ComposerDraft(parts: [.text(raw)])
            }
            var map: [Int: ComposerNameRef] = [:]
            attr.enumerateAttribute(.attachment, in: NSRange(location: 0, length: attr.length), options: []) { value, range, _ in
                if let inlineAtt = value as? InlineNameTextAttachment {
                    map[range.location] = inlineAtt.ref
                }
            }
            return ComposerDraft.fromAttachmentSnapshot(text: raw, namesByOffset: map)
        }

        private func updateActiveTriggerHighlight(in tv: InlineComposerUITextView, draft: ComposerDraft) {
            let desiredRange: NSRange?
            if tv.markedTextRange == nil,
               let trigger = draft.activeTrigger(atAttachmentCursor: tv.selectedRange.location) {
                let startOffset: Int
                let endOffset: Int
                switch trigger {
                case .slash(_, let s, let e), .mention(_, let s, let e):
                    startOffset = s
                    endOffset = e
                }
                desiredRange = startOffset < endOffset
                    ? NSRange(location: startOffset, length: endOffset - startOffset)
                    : nil
            } else {
                desiredRange = nil
            }

            if desiredRange == lastHighlightRange {
                return
            }

            guard let layout = tv.textLayoutManager,
                  let content = layout.textContentManager else {
                lastHighlightRange = nil
                return
            }

            if lastHighlightRange != nil {
                layout.removeRenderingAttribute(.foregroundColor, for: layout.documentRange)
            }

            if let desiredRange,
               let start = content.location(content.documentRange.location, offsetBy: desiredRange.location),
               let end = content.location(start, offsetBy: desiredRange.length),
               let range = NSTextRange(location: start, end: end) {
                layout.addRenderingAttribute(
                    .foregroundColor,
                    value: UIColor(PocketIonAccentSlot.ionBlue.textColor),
                    for: range
                )
                lastHighlightRange = desiredRange
            } else {
                lastHighlightRange = nil
            }
        }

        private func tryCommitKnownName(in tv: InlineComposerUITextView, triggerChar: String) -> Bool {
            guard tv.markedTextRange == nil else { return false }
            let draft = extractDraft(from: tv)
            let cursor = tv.selectedRange.location
            guard let active = draft.activeTrigger(atAttachmentCursor: cursor) else { return false }
            let replaceStart: Int
            let replaceEnd: Int
            switch active {
            case .slash(_, let s, let e), .mention(_, let s, let e):
                replaceStart = s
                replaceEnd = e
            }
            let snap = draft.toAttachmentSnapshot()
            let ns = snap.text as NSString
            guard replaceStart < replaceEnd, replaceEnd <= ns.length else { return false }
            let token = ns.substring(with: NSRange(location: replaceStart, length: replaceEnd - replaceStart))
            let insertedRef: ComposerNameRef? = {
                if token.hasPrefix("/"), let cmd = parent.resolveSlashCommand(token), cmd.insertsDraftOnSelection {
                    return ComposerNameRef.fromSlashCommand(cmd)
                }
                if token.hasPrefix("/"), parent.knownCommands.contains(token) {
                    return ComposerNameRef.fromCommandToken(token, known: parent.knownCommands)
                }
                return nil
            }()
            guard let insertedRef else { return false }

            let style = resolvedStyle(for: tv.traitCollection)
            let containerWidth = max(180, tv.bounds.width - tv.textContainerInset.left - tv.textContainerInset.right - 4)
            let attachment = InlineComposerCapsuleRenderer.attachment(
                for: insertedRef,
                bodyFont: style.font,
                maxWidth: containerWidth,
                colorScheme: colorScheme,
                displayScale: displayScale,
                language: parent.language
            )
            let attrs = style.baseAttributes
            let replacement = NSMutableAttributedString(attachment: attachment)
            replacement.addAttributes(attrs, range: NSRange(location: 0, length: replacement.length))
            let suffixChar = (triggerChar == "\n") ? " " : triggerChar
            replacement.append(NSAttributedString(string: suffixChar, attributes: attrs))

            let replaceRange = NSRange(location: replaceStart, length: max(0, replaceEnd - replaceStart))
            replaceAttributedRangeWithUndo(replaceRange, with: replacement, in: tv, newCursor: replaceStart + replacement.length)
            return true
        }

        private func replaceAttributedRangeWithUndo(
            _ range: NSRange,
            with replacement: NSAttributedString,
            in tv: InlineComposerUITextView,
            newCursor: Int
        ) {
            let oldSlice = tv.attributedText.attributedSubstring(from: range)
            let oldSelected = tv.selectedRange
            let undo = tv.undoManager

            isApplyingProgrammaticUpdate = true
            tv.textStorage.beginEditing()
            tv.textStorage.replaceCharacters(in: range, with: replacement)
            tv.textStorage.endEditing()
            let clampedCursor = max(0, min(newCursor, tv.attributedText.length))
            tv.selectedRange = NSRange(location: clampedCursor, length: 0)
            isApplyingProgrammaticUpdate = false
            textVersion &+= 1
            cachedMeasurement = nil

            undo?.registerUndo(withTarget: self) { [weak tv] coordinator in
                guard let tv else { return }
                let undoRange = NSRange(location: range.location, length: replacement.length)
                guard undoRange.location + undoRange.length <= tv.attributedText.length else { return }
                coordinator.replaceAttributedRangeWithUndo(
                    undoRange,
                    with: oldSlice,
                    in: tv,
                    newCursor: oldSelected.location
                )
            }

            publishLiveState(from: tv)
        }

        private func handlePaste(_ pasted: String, in tv: InlineComposerUITextView) {
            if !parent.isVoiceActive,
               let extraction = LongText.extractLongPaste(
                   previous: "",
                   updated: pasted,
                   columns: LongText.defaultColumns,
                   limit: LongTextDeviceThreshold.lineLimit
               ) {
                parent.onPasteLongText(extraction.card.text)
                let rem = extraction.remainingText
                if !rem.isEmpty {
                    insertParsedText(rem, in: tv)
                }
                return
            }
            insertParsedText(pasted, in: tv)
        }

        private func insertParsedText(_ raw: String, in tv: InlineComposerUITextView) {
            let parsed = ComposerDraft.fromMessage(message: raw, known: parent.knownCommands).draft
            let style = resolvedStyle(for: tv.traitCollection)
            let containerWidth = max(180, tv.bounds.width - tv.textContainerInset.left - tv.textContainerInset.right - 4)
            let built = buildAttributedString(
                for: parsed,
                style: style,
                maxWidth: containerWidth,
                colorScheme: colorScheme,
                displayScale: displayScale
            )
            let sel = tv.selectedRange
            replaceAttributedRangeWithUndo(sel, with: built.attributed, in: tv, newCursor: sel.location + built.attributed.length)
        }

        private func removeAttachment(at offset: Int, in tv: InlineComposerUITextView) {
            let draft = extractDraft(from: tv)
            let snap = draft.toAttachmentSnapshot()
            let ns = snap.text as NSString
            guard offset >= 0, offset < ns.length, snap.namesByOffset[offset] != nil else { return }
            let hasTrailingSpace = (offset + 1 < ns.length) && ns.character(at: offset + 1) == 0x20
            let precededByBoundary = (offset == 0) || CharacterSet.whitespacesAndNewlines.contains(UnicodeScalar(ns.character(at: offset - 1)) ?? " ")
            let deleteLen = (hasTrailingSpace && precededByBoundary) ? 2 : 1
            let deleteRange = NSRange(location: offset, length: min(deleteLen, ns.length - offset))
            replaceAttributedRangeWithUndo(deleteRange, with: NSAttributedString(), in: tv, newCursor: offset)
        }

        private func publishLiveState(from tv: InlineComposerUITextView) {
            let nextDraft = extractDraft(from: tv)
            if nextDraft.hasNames || !tv.currentNamesByOffset.isEmpty {
                let nextNames = nextDraft.hasNames ? nextDraft.toAttachmentSnapshot().namesByOffset : [:]
                if tv.currentNamesByOffset != nextNames {
                    tv.currentNamesByOffset = nextNames
                    tv.currentAccessibilityValue = nextDraft.hasNames ? nextDraft.accessibilityText(parent.language) : nil
                    tv.rebuildAccessibilityCustomActions()
                } else if nextDraft.hasNames {
                    tv.currentAccessibilityValue = nextDraft.accessibilityText(parent.language)
                }
            }
            lastSyncedDraft = nextDraft
            let cursor = tv.selectedRange.location
            lastSelectionVersion = textVersion
            lastSelectionCursor = cursor
            updateActiveTriggerHighlight(in: tv, draft: nextDraft)
            updateHeightIfNeeded(for: tv, allowSyncBindingUpdate: true)

            if parent.draft != nextDraft {
                parent.draft = nextDraft
            }
            if parent.cursorOffset != cursor {
                parent.cursorOffset = cursor
            }
        }

        private func syncMarkedTextState(from tv: InlineComposerUITextView) {
            let hasMarked = (tv.markedTextRange.map { !$0.isEmpty } ?? false) && tv.hasText
            if parent.hasMarkedText != hasMarked {
                parent.hasMarkedText = hasMarked
            }
        }

        // MARK: - UITextViewDelegate

        func textViewDidBeginEditing(_ textView: UITextView) {
            if !parent.isFocused {
                parent.isFocused = true
            }
            if !parent.hasTouched {
                parent.hasTouched = true
            }
        }

        func textViewDidEndEditing(_ textView: UITextView) {
            if parent.isFocused {
                parent.isFocused = false
            }
            if let tv = textView as? InlineComposerUITextView {
                syncMarkedTextState(from: tv)
                if tv.markedTextRange == nil {
                    publishLiveState(from: tv)
                }
            }
        }

        func textView(
            _ textView: UITextView,
            shouldChangeTextIn range: NSRange,
            replacementText text: String
        ) -> Bool {
            guard let tv = textView as? InlineComposerUITextView else { return true }
            if tv.markedTextRange != nil {
                return true
            }
            if text == "\n" {
                if parent.onSelectHighlightedAutocomplete() {
                    return false
                }
                if tryCommitKnownName(in: tv, triggerChar: "\n") {
                    return false
                }
                return true
            }
            if text == " " {
                if tryCommitKnownName(in: tv, triggerChar: " ") {
                    return false
                }
                return true
            }
            // Catch programmatic / system pastes that route through shouldChangeTextIn instead of paste(_:)
            if text.count > 1, !parent.isVoiceActive,
               let extraction = LongText.extractLongPaste(
                   previous: "",
                   updated: text,
                   columns: LongText.defaultColumns,
                   limit: LongTextDeviceThreshold.lineLimit
               ) {
                parent.onPasteLongText(extraction.card.text)
                if !extraction.remainingText.isEmpty {
                    insertParsedText(extraction.remainingText, in: tv)
                }
                return false
            }
            return true
        }

        func textViewDidChange(_ textView: UITextView) {
            guard !isApplyingProgrammaticUpdate,
                  let tv = textView as? InlineComposerUITextView else { return }
            textVersion &+= 1
            cachedMeasurement = nil
            tv.ensureTextContainerMatchesBoundsWidth()
            if !parent.hasTouched {
                parent.hasTouched = true
            }
            syncMarkedTextState(from: tv)
            // While IME composing Chinese/Pinyin, hide placeholder immediately without converting any token to a name.
            if tv.markedTextRange != nil {
                if lastHighlightRange != nil {
                    updateActiveTriggerHighlight(in: tv, draft: .empty)
                }
                updateHeightIfNeeded(for: tv, allowSyncBindingUpdate: true)
                return
            }
            let style = resolvedStyle(for: tv.traitCollection)
            ensureTypingAttributesIfNeeded(on: tv, style: style)
            publishLiveState(from: tv)
        }

        func textViewDidChangeSelection(_ textView: UITextView) {
            guard !isApplyingProgrammaticUpdate,
                  let tv = textView as? InlineComposerUITextView else { return }
            syncMarkedTextState(from: tv)
            if tv.markedTextRange != nil { return }
            let cursor = tv.selectedRange.location
            if lastSelectionVersion == textVersion && lastSelectionCursor == cursor {
                return
            }
            lastSelectionVersion = textVersion
            lastSelectionCursor = cursor
            if parent.cursorOffset != cursor {
                parent.cursorOffset = cursor
            }
            let draft = lastSyncedDraft ?? extractDraft(from: tv)
            updateActiveTriggerHighlight(in: tv, draft: draft)
        }
    }
}
#endif
