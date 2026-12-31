import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

public enum NotebookLmNoteViewMode: Sendable, Equatable {
    case preview
    case reading
    case editedAfterSync
}

/// Unified Notion-style Preview, Reading, and inline-editing page on iOS (`v2-ios-notebooklm-preview`,
/// `v2-ds-notebooklm`, `v2-ds-notebooklm-notes`):
/// - Tap any title, heading, paragraph, list item, checklist, code block, or figure caption to edit directly.
/// - Floating iOS 26 Liquid Glass `48pt` keyboard toolbar with `Turn into`, `B`, `Delete`, `Undo`, `Redo`, `Hide keyboard`.
public struct NotebookLmNoteEditorView: View {
    public let language: AppLanguage
    public let mode: NotebookLmNoteViewMode
    public let format: NotebookLmFormat
    public let notebookTitle: String
    @Binding public var history: NotebookLmNoteEditorHistory
    public let goesWithItSummary: String
    @Binding public var previewEveryTime: Bool
    public let isSignedOutOnPreview: Bool
    public let imageBytesByPath: [String: Data]
    public let onDocumentChanged: (NotebookLmNoteDocument) -> Void
    public let onSyncPrimary: () -> Void
    public let onConnectAgain: () -> Void
    public let onOpenInNotebookLM: () -> Void
    public let onSharePdf: () -> Void
    public let onBack: () -> Void

    @FocusState private var focusedField: EditorField?

    private enum EditorField: Hashable {
        case title
        case block(String)
    }

    private var focusedBlock: NotebookLmNoteBlock? {
        guard case .block(let id) = focusedField else { return nil }
        return history.current.blocks.first { $0.id == id }
    }

    private var headerTitle: String {
        switch mode {
        case .preview: return PocketIonWords.preview(language)
        case .reading, .editedAfterSync: return format.label(language)
        }
    }

    private var headerSubtitle: String {
        switch mode {
        case .preview: return PocketIonWords.tapToEdit(language)
        case .reading: return PocketIonWords.syncedTo(notebookTitle, language)
        case .editedAfterSync: return PocketIonWords.editedNotSynced(language)
        }
    }

    public var body: some View {
        PocketIonModalSheet(
            .list,
            header: .title(headerTitle, subtitle: headerSubtitle, wayOut: .back(onBack)),
            action: mode == .preview ? nil : PocketIonSheetAction(
                language.t("Share", "分享"),
                systemImage: "square.and.arrow.up",
                run: onSharePdf
            ),
            skeleton: nil
        ) {
            titleField
            if mode == .preview {
                previewMetaSection
            }
            VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                ForEach(Array(history.current.blocks.enumerated()), id: \.element.id) { idx, block in
                    blockEditorRow(block: block, index: idx)
                }
            }
        } pinned: {
            if focusedField != nil {
                floatingKeyboardToolbar
            } else {
                footerControls
            }
        }
        .accessibilityIdentifier("page-notebooklm-note-editor")
    }

    // MARK: - Title & Preview Meta

    private var titleField: some View {
        TextField(
            PocketIonWords.sourceTitle(language),
            text: Binding(
                get: { history.current.title },
                set: { updated in
                    history = history.updateTitle(updated)
                    onDocumentChanged(history.current)
                }
            ),
            axis: .vertical
        )
        .font(.system(size: 22, weight: .bold))
        .foregroundStyle(AntigravityTheme.inkReading)
        .focused($focusedField, equals: .title)
        .onChange(of: focusedField) { _, newValue in
            if case .block(let id) = newValue {
                history.focusedBlockId = id
            } else {
                history.focusedBlockId = nil
            }
        }
        .accessibilityIdentifier("field-notebooklm-note-title")
    }

    private var previewMetaSection: some View {
        PocketIonSheetSection {
            if !goesWithItSummary.isEmpty {
                PocketIonListRow(
                    title: PocketIonWords.goesWithIt(language),
                    subtitle: goesWithItSummary,
                    subtitleLineLimit: 2
                )
                .accessibilityIdentifier("row-notebooklm-goes-with-it")
            }
            PocketIonListRow(
                title: PocketIonWords.previewEveryTime(language)
            ) {
                Toggle("", isOn: $previewEveryTime)
                    .labelsHidden()
                    .tint(AntigravityTheme.statusDone)
                    .accessibilityIdentifier("switch-notebooklm-preview-every-time")
            }
            .accessibilityIdentifier("row-notebooklm-preview-every-time")
        }
    }

    // MARK: - Editable Block Rows

    @ViewBuilder
    private func blockEditorRow(block: NotebookLmNoteBlock, index: Int) -> some View {
        let binding = Binding<String>(
            get: { block.text },
            set: { updated in
                history = history.updateBlockText(block.id, text: updated)
                onDocumentChanged(history.current)
            }
        )

        switch block.kind {
        case .heading:
            TextField("", text: binding, axis: .vertical)
                .pocketIonFont(.headline)
                .foregroundStyle(AntigravityTheme.inkReading)
                .padding(.top, PocketIonSpacing.s6)
                .focused($focusedField, equals: .block(block.id))
                .accessibilityIdentifier("block-notebooklm-\(block.id)")

        case .text:
            inlineTextOrField(
                blockId: block.id,
                text: block.text,
                binding: binding,
                color: AntigravityTheme.inkReading
            )
            .accessibilityIdentifier("block-notebooklm-\(block.id)")

        case .bulletedList:
            HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                Text("•")
                    .pocketIonFont(.body)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                inlineTextOrField(
                    blockId: block.id,
                    text: block.text,
                    binding: binding,
                    color: AntigravityTheme.inkReading
                )
            }
            .accessibilityIdentifier("block-notebooklm-\(block.id)")

        case .numberedList:
            HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                Text("\(numberedIndex(at: index)).")
                    .pocketIonFont(.body)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                inlineTextOrField(
                    blockId: block.id,
                    text: block.text,
                    binding: binding,
                    color: AntigravityTheme.inkReading
                )
            }
            .accessibilityIdentifier("block-notebooklm-\(block.id)")

        case .checklist:
            HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                Button {
                    history = history.toggleChecklist(block.id)
                    onDocumentChanged(history.current)
                } label: {
                    Image(systemName: block.checked ? "checkmark.circle.fill" : "circle")
                        .font(.system(size: 20))
                        .foregroundStyle(block.checked ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted)
                }
                .buttonStyle(.plain)
                inlineTextOrField(
                    blockId: block.id,
                    text: block.text,
                    binding: binding,
                    color: block.checked ? AntigravityTheme.inkSecondary : AntigravityTheme.inkReading
                )
            }
            .accessibilityIdentifier("block-notebooklm-\(block.id)")

        case .codeBlock:
            TextField("", text: binding, axis: .vertical)
                .font(.system(size: 13.5, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkReading)
                .padding(PocketIonSpacing.s12)
                .background(
                    RoundedRectangle(cornerRadius: PocketIonSpec.Corner.content, style: .continuous)
                        .fill(AntigravityTheme.surfaceCodeBlock)
                )
                .focused($focusedField, equals: .block(block.id))
                .accessibilityIdentifier("block-notebooklm-\(block.id)")

        case .figure:
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                #if canImport(UIKit)
                if let path = block.imagePath,
                   let data = imageBytesByPath[path],
                   let uiImage = UIImage(data: data) {
                    Image(uiImage: uiImage)
                        .resizable()
                        .scaledToFit()
                        .frame(maxHeight: 220)
                        .clipShape(RoundedRectangle(cornerRadius: PocketIonSpec.Corner.content, style: .continuous))
                        .onTapGesture { focusedField = .block(block.id) }
                } else {
                    figurePlaceholder(label: block.imageLabel ?? block.imagePath ?? "Figure", blockId: block.id)
                }
                #else
                figurePlaceholder(label: block.imageLabel ?? block.imagePath ?? "Figure", blockId: block.id)
                #endif

                TextField("", text: binding, axis: .vertical)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .focused($focusedField, equals: .block(block.id))
                    .accessibilityIdentifier("caption-notebooklm-\(block.id)")
            }
        }
    }

    private func figurePlaceholder(label: String, blockId: String) -> some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Image(systemName: "photo")
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Text(label)
                .pocketIonFont(.footnote)
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Spacer()
        }
        .padding(PocketIonSpacing.s12)
        .background(
            RoundedRectangle(cornerRadius: PocketIonSpec.Corner.content, style: .continuous)
                .fill(AntigravityTheme.surfaceWell)
        )
        .onTapGesture { focusedField = .block(blockId) }
    }

    @ViewBuilder
    private func inlineTextOrField(
        blockId: String,
        text: String,
        binding: Binding<String>,
        color: Color
    ) -> some View {
        if focusedField == .block(blockId) || !text.contains("**") {
            TextField("", text: binding, axis: .vertical)
                .pocketIonFont(.body)
                .foregroundStyle(color)
                .focused($focusedField, equals: .block(blockId))
        } else {
            Text(inlineBoldAttributedString(text))
                .pocketIonFont(.body)
                .foregroundStyle(color)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
                .onTapGesture { focusedField = .block(blockId) }
        }
    }

    private func inlineBoldAttributedString(_ raw: String) -> AttributedString {
        if let parsed = try? AttributedString(
            markdown: raw,
            options: AttributedString.MarkdownParsingOptions(interpretedSyntax: .inlineOnlyPreservingWhitespace)
        ) {
            return parsed
        }
        return AttributedString(raw.replacingOccurrences(of: "**", with: ""))
    }

    private func numberedIndex(at index: Int) -> Int {
        var count = 1
        var cursor = index - 1
        while cursor >= 0 && history.current.blocks[cursor].kind == .numberedList {
            count += 1
            cursor -= 1
        }
        return count
    }

    // MARK: - Floating Liquid Glass 48pt Keyboard Toolbar

    private var floatingKeyboardToolbar: some View {
        let canTurnInto = focusedBlock != nil && focusedBlock?.kind != .figure
        let canBold = focusedBlock != nil && focusedBlock?.kind != .figure && focusedBlock?.kind != .codeBlock
        let canDelete = focusedBlock != nil && history.current.blocks.count > 1

        return HStack(spacing: 0) {
            Menu {
                ForEach(NotebookLmNoteBlockKind.editableTextKinds, id: \.self) { kind in
                    Button {
                        if let blk = focusedBlock {
                            history = history.turnBlockInto(blk.id, kind: kind)
                            onDocumentChanged(history.current)
                        }
                    } label: {
                        HStack {
                            Text(kind.label(language))
                            if focusedBlock?.kind == kind {
                                Image(systemName: "checkmark")
                            }
                        }
                    }
                }
            } label: {
                HStack(spacing: 4) {
                    Text((focusedBlock?.kind ?? .text).label(language))
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Image(systemName: "chevron.up.chevron.down")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .padding(.leading, 14)
                .padding(.trailing, 8)
                .frame(height: 44)
            }
            .disabled(!canTurnInto)
            .opacity(canTurnInto ? 1 : 0.38)
            .accessibilityLabel(PocketIonWords.turnInto(language))
            .accessibilityIdentifier("btn-editor-turn-into")

            Button {
                history = history.toggleBoldOnFocusedBlock()
                onDocumentChanged(history.current)
            } label: {
                Text("B")
                    .font(.system(size: 17, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: 44, height: 44)
            }
            .disabled(!canBold)
            .opacity(canBold ? 1 : 0.38)
            .accessibilityLabel(PocketIonWords.bold(language))
            .accessibilityIdentifier("btn-editor-bold")

            Button {
                if let blk = focusedBlock {
                    history = history.deleteBlock(blk.id)
                    onDocumentChanged(history.current)
                }
            } label: {
                Image(systemName: "trash")
                    .font(.system(size: 18))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: 44, height: 44)
            }
            .disabled(!canDelete)
            .opacity(canDelete ? 1 : 0.38)
            .accessibilityLabel(PocketIonWords.delete(language))
            .accessibilityIdentifier("btn-editor-delete")

            Spacer(minLength: 4)

            Button {
                history = history.undo()
                onDocumentChanged(history.current)
            } label: {
                Image(systemName: "arrow.uturn.backward")
                    .font(.system(size: 18))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: 44, height: 44)
            }
            .disabled(!history.canUndo)
            .opacity(history.canUndo ? 1 : 0.38)
            .accessibilityLabel(PocketIonWords.undo(language))
            .accessibilityIdentifier("btn-editor-undo")

            Button {
                history = history.redo()
                onDocumentChanged(history.current)
            } label: {
                Image(systemName: "arrow.uturn.forward")
                    .font(.system(size: 18))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: 44, height: 44)
            }
            .disabled(!history.canRedo)
            .opacity(history.canRedo ? 1 : 0.38)
            .accessibilityLabel(PocketIonWords.redo(language))
            .accessibilityIdentifier("btn-editor-redo")

            Button {
                focusedField = nil
            } label: {
                Image(systemName: "keyboard.chevron.compact.down")
                    .font(.system(size: 18))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(width: 44, height: 44)
            }
            .accessibilityLabel(PocketIonWords.hideKeyboard(language))
            .accessibilityIdentifier("btn-editor-hide-keyboard")
        }
        .frame(height: 48)
        .background(
            Capsule(style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
                .shadow(color: AntigravityTheme.inkReading.opacity(0.12), radius: 10, y: 2)
        )
        .accessibilityIdentifier("toolbar-notebooklm-editor")
    }

    // MARK: - Footer

    @ViewBuilder
    private var footerControls: some View {
        VStack(spacing: PocketIonSpacing.s12) {
            if mode == .preview && isSignedOutOnPreview {
                NotebookLmAlertCardView(
                    systemImage: "lock.fill",
                    tint: AntigravityTheme.statusError,
                    title: PocketIonWords.googleSignedOut(language),
                    message: PocketIonWords.noteIsKept(language)
                )
                notebookLmSolidButton(PocketIonWords.connectAgain(language), action: onConnectAgain)
                    .accessibilityIdentifier("btn-notebooklm-connect-again")
            } else if mode == .preview {
                notebookLmSolidButton(
                    PocketIonWords.syncTo(PocketIonWords.notebookApp(language), language),
                    action: onSyncPrimary
                )
                .accessibilityIdentifier("btn-notebooklm-preview-sync")
            } else if mode == .reading {
                notebookLmSolidButton(
                    PocketIonWords.openIn(PocketIonWords.notebookApp(language), language),
                    action: onOpenInNotebookLM
                )
                .accessibilityIdentifier("btn-notebooklm-reading-open")
            } else {
                Text(PocketIonWords.cantReplace(language))
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                notebookLmSolidButton(PocketIonWords.syncAsNew(language), action: onSyncPrimary)
                    .accessibilityIdentifier("btn-notebooklm-sync-as-new")
            }
        }
    }
}

/// Shared non-red inline alert box used across `401` on Preview, `403`, `404`, `429`, and `nothing` (`v2-ds-notebooklm`).
public struct NotebookLmAlertCardView: View {
    public let systemImage: String
    public let tint: Color
    public let title: String
    public let message: String

    public var body: some View {
        HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
            Image(systemName: systemImage)
                .font(.system(size: 19, weight: .medium))
                .foregroundStyle(tint)
                .frame(width: 24, height: 22)
            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .pocketIonFont(.headline)
                    .foregroundStyle(AntigravityTheme.inkReading)
                Text(message)
                    .pocketIonFont(.subhead)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            Spacer(minLength: 0)
        }
        .padding(PocketIonSpacing.s16)
        .background(
            RoundedRectangle(cornerRadius: PocketIonSpec.Corner.box, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
    }
}

@MainActor
public func notebookLmSolidButton(
    _ title: String,
    isEnabled: Bool = true,
    isLoading: Bool = false,
    action: @escaping () -> Void
) -> some View {
    Button(action: action) {
        HStack(spacing: 8) {
            if isLoading {
                ProgressView()
                    .tint(AntigravityTheme.monochromeCTAForeground)
            } else {
                Text(title)
                    .font(.system(size: 17, weight: .semibold))
            }
        }
        .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
        .frame(maxWidth: .infinity)
        .frame(height: PocketIonSpec.Button.full)
        .background(
            Capsule(style: .continuous)
                .fill(AntigravityTheme.monochromeCTABackground)
        )
        .opacity(isEnabled ? 1 : 0.38)
    }
    .buttonStyle(.plain)
    .disabled(!isEnabled || isLoading)
}

@MainActor
public func notebookLmTonalButton(
    _ title: String,
    systemImage: String? = nil,
    height: CGFloat = PocketIonSpec.Button.full,
    fullWidth: Bool = true,
    action: @escaping () -> Void
) -> some View {
    Button(action: action) {
        HStack(spacing: 6) {
            if let systemImage {
                Image(systemName: systemImage)
                    .font(.system(size: height > 40 ? 17 : 14, weight: .semibold))
            }
            Text(title)
                .font(.system(size: height > 40 ? 17 : 14, weight: .semibold))
        }
        .foregroundStyle(AntigravityTheme.inkReading)
        .padding(.horizontal, 16)
        .frame(maxWidth: fullWidth ? .infinity : nil)
        .frame(height: height)
        .background(
            Capsule(style: .continuous)
                .fill(AntigravityTheme.surfaceTonalButton)
        )
    }
    .buttonStyle(.plain)
}

@MainActor
public func notebookLmQuietButton(
    _ title: String,
    action: @escaping () -> Void
) -> some View {
    Button(action: action) {
        Text(title)
            .font(.system(size: 15, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .frame(maxWidth: .infinity)
            .frame(height: PocketIonSpec.Button.bar)
    }
    .buttonStyle(.plain)
}
