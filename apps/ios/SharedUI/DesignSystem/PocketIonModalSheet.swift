import AntigravityData
import SwiftUI

/// The one frame of every sheet (`v2-ds-sheets`). It has six places, and a sheet fills them in: how high it opens and
/// its way out, the title or a search field, one action, rows in sections or a state instead of them, one thing pinned
/// at the bottom, and whether something typed would be lost.
///
///     .sheet(isPresented: $showsBranches) {
///         PocketIonModalSheet(
///             .list,
///             header: .search("Search 214 branches", text: $query),
///             state: isFirstLoad ? .loading : .content
///         ) {
///             PocketIonSheetSection("ledger-svc") {
///                 ForEach(branches) { PocketIonListRow(title: $0.name, trailingValue: $0.age) }
///             }
///         } pinned: {
///             PocketIonSheetSection { NewWorktreeRow(isOn: $newWorktree) }
///         }
///     }
///
/// The frame sets the height, the grabber, the background and the corner. Set none of them outside, and write no number,
/// no colour and no height in a sheet: they are in `PocketIonPopupSpec`. A sheet never opens another sheet, it goes
/// deeper inside (`PocketIonSheetStack`).
public struct PocketIonModalSheet<Content: View, Pinned: View>: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.isPresented) private var isPresented
    @Environment(\.pocketIonSheetPlace) private var place
    @Environment(\.pocketIonSheetPop) private var sheetPop

    private let kind: PocketIonSheetKind
    private let header: PocketIonSheetHeader
    private let action: PocketIonSheetAction?
    private let state: PocketIonSheetState
    private let isDirty: Bool
    private let skeleton: PocketIonSheetSkeleton?
    private let lastRow: PocketIonSheetLastRow?
    private let identifiers: PocketIonSheetIdentifiers
    private let onRefresh: (@MainActor () async -> Void)?
    private let onClose: (() -> Void)?
    private let showsPinned: Bool
    private let content: Content
    private let pinned: Pinned

    @State private var ownHeight: PocketIonSheetHeight
    @State private var measured = PocketIonSheetMeasuresBox()
    @State private var latestRows = PocketIonSheetLatestRows()
    @State private var wait = LoadingWait()
    /// What the sheet showed before it had to wait.
    @State private var before: PocketIonSheetBefore
    /// The message whose Retry was tapped. It stays, with a ring in that button, until the answer: it never turns into grey
    /// rows.
    @State private var retried: PocketIonSheetState.Message?
    @State private var retries = 0

    /// `onRefresh` is for a list from the computer: it can be pulled. The ring goes when it returns; how it ended is said by
    /// `lastRow`.
    ///
    /// `onClose` is for a caller that keeps "open" somewhere else than in the binding of `.sheet`: it runs when Close or
    /// Cancel is tapped, on top of closing.
    ///
    /// `skeleton`: nil for a list that is on the phone. It has no grey rows. `showsPinned` is for a button that isn't always
    /// there.
    public init(
        _ kind: PocketIonSheetKind,
        header: PocketIonSheetHeader,
        action: PocketIonSheetAction? = nil,
        state: PocketIonSheetState = .content,
        isDirty: Bool = false,
        skeleton: PocketIonSheetSkeleton? = .init(),
        lastRow: PocketIonSheetLastRow? = nil,
        identifiers: PocketIonSheetIdentifiers = .init(),
        onRefresh: (@MainActor () async -> Void)? = nil,
        onClose: (() -> Void)? = nil,
        showsPinned: Bool = true,
        @ViewBuilder content: () -> Content,
        @ViewBuilder pinned: () -> Pinned
    ) {
        self.kind = kind
        self.header = header
        self.action = action
        self.state = state
        self.isDirty = isDirty
        self.skeleton = skeleton
        self.lastRow = lastRow
        self.identifiers = identifiers
        self.onRefresh = onRefresh
        self.onClose = onClose
        self.showsPinned = showsPinned
        self.content = content()
        self.pinned = pinned()
        self._ownHeight = State(initialValue: PocketIonSheetHeight(kind: kind))
        self._before = State(initialValue: PocketIonSheetBefore(state))
    }

    public var body: some View {
        if case .alone = place {
            tracked
                .modifier(PocketIonSheetPresentation(height: ownHeight))
                // One element for the whole sheet, so that a name given to it from outside is there once.
                .accessibilityElement(children: .contain)
        } else {
            tracked
        }
    }

    // MARK: Height

    private var height: PocketIonSheetHeight {
        place.height ?? ownHeight
    }

    /// The frame, and what it tells the one place that sets the sheet's height.
    private var tracked: some View {
        frame
            .onChange(of: kind, initial: true) { _, kind in
                if place.isFirstPage { height.setKind(kind) }
                applyFittingHeight()
            }
            .onChange(of: height.isFull) {
                if needsRowsHeight, latestRows.height > 0, abs(measured.rows - latestRows.height) > 0.5 {
                    measured.rows = latestRows.height
                    applyFittingHeight()
                }
            }
            .onChange(of: isDirty, initial: true) { _, isDirty in
                height.setDirty(isDirty, page: place.page)
            }
            .onChange(of: header.query) { _, query in
                if !query.isEmpty { height.openFully() }
            }
            .onChange(of: PocketIonSheetShown(state)) {
                if !state.isLoading { before = PocketIonSheetBefore(state) }
                applyFittingHeight()
            }
            .onChange(of: rowsPlace == .bars) {
                applyFittingHeight()
            }
            .onChange(of: state.isLoading) { _, isLoading in
                if !isLoading { retried = nil }
            }
            .task(id: RetryRun(isLoading: state.isLoading, retries: retries)) { await endRetryThatLoadsNothing() }
            .task(id: isWaiting) {
                if isWaiting { await wait.run() } else { await wait.finish() }
            }
            .accessibilityAction(.escape) { leave(by: header.wayOut) }
    }

    private func applyFittingHeight() {
        guard place.isFirstPage, kind != .form else { return }
        height.fit(to: fittingHeight)
    }

    /// A list whose rows aren't there opens half, also while nothing shows yet. Empty and failed keep the height the sheet
    /// has.
    private var fittingHeight: PocketIonSheetRest.Fit {
        if rowsPlace == .asBefore, !before.isNothing { return .keep }
        let isWithoutRows = rowsPlace != .content
        if isWithoutRows && kind != .short { return .loading }
        let rows = isWithoutRows ? measured.skeleton : measured.rows
        guard isWithoutRows || message == nil, rows > 0 else { return .keep }
        // Not `height.underPinned`: that grows when the sheet goes full, and this is about the height before.
        let pinned = hasPinned ? measured.pinned + PocketIonPopupSpec.pinnedBottom : 0
        return .content(measured.header + PocketIonPopupSpec.underHeader + rows + bottomMargin + pinned)
    }

    /// A long list makes its rows while it scrolls, so its height changes all the way. Once the sheet is full nobody asks
    /// for it.
    private var needsRowsHeight: Bool {
        kind == .short || (kind == .list && !height.isFull)
    }

    /// Under the last row: the sheet's own margin, or room to scroll clear of what is pinned.
    private var bottomMargin: CGFloat {
        hasPinned ? PocketIonPopupSpec.pinnedFade : PocketIonPopupSpec.edge
    }

    // MARK: States

    private var isWaiting: Bool {
        state.isLoading && retried == nil
    }

    /// Grey rows come only when the answer takes longer than `Wait.show`, as on a page. Those that were seen stay for half
    /// a second, so they never flicker.
    private var rowsPlace: LoadingPlace {
        wait.place(isLoading: isWaiting)
    }

    private var message: PocketIonSheetState.Message? {
        if rowsPlace == .asBefore, case .message(let message) = before { return message }
        return state.isLoading ? retried : state.message
    }

    /// The list may start to load a moment after the tap: the first page of a stack hears of it one update later. Kotlin has
    /// the same rule in `PocketIonSheetBody.kt`.
    private func endRetryThatLoadsNothing() async {
        guard retried != nil, !state.isLoading else { return }
        do {
            try await Task.sleep(for: .seconds(PocketIonSpec.Wait.hold))
        } catch {
            return // It loads, or Retry was tapped once more.
        }
        retried = nil
    }

    private func retry(_ action: () -> Void) {
        retried = message
        retried?.isRetrying = true
        retries += 1
        action()
    }

    // MARK: Parts

    private var frame: some View {
        PocketIonSheetFrame(
            isPage: kind == .form,
            isFull: height.isFull,
            isNativeSheet: place.isNativeSheet ?? isPresented,
            underPinned: hasPinned ? height.underPinned : nil,
            measuresHeight: place.isFirstPage && kind != .form,
            onHeaderHeightChange: { newHeight in
                guard abs(measured.header - newHeight) > 0.5 else { return }
                measured.header = newHeight
                applyFittingHeight()
            },
            onPinnedHeightChange: { newHeight in
                guard abs(measured.pinned - newHeight) > 0.5 else { return }
                measured.pinned = newHeight
                applyFittingHeight()
            }
        ) {
            headerRow
        } content: {
            middle
        } pinned: {
            if hasPinned {
                PocketIonSheetPinned(identifier: identifiers.pinned) { pinned }
            }
        }
        .accessibilityElement(children: .contain)
    }

    @ViewBuilder
    private var headerRow: some View {
        Group {
            switch header.place {
            case .title(let title, let subtitle, let wayOut):
                PocketIonSheetTitleHeader(
                    title: title,
                    subtitle: subtitle,
                    wayOut: wayOut,
                    action: action,
                    isForm: kind == .form,
                    identifiers: identifiers,
                    leave: { leave(by: wayOut) }
                )
            case .search(let placeholder, let text, let wayOut):
                PocketIonSheetSearchHeader(
                    placeholder: placeholder,
                    text: text,
                    wayOut: wayOut,
                    isFull: height.isFull,
                    identifiers: identifiers,
                    onFocus: { height.openFully() },
                    leave: { leave(by: wayOut) }
                )
            }
        }
        .padding(.horizontal, PocketIonPopupSpec.edge)
        .padding(.top, PocketIonPopupSpec.edge)
    }

    private var middle: some View {
        rowsOrMessage
            .animation(.easeOut(duration: PocketIonPopupSpec.contentFade), value: rowsPlace == .bars)
    }

    /// While nothing shows, the grey rows have their room already: the sheet doesn't move when they come.
    private var hasRoomForGreyRows: Bool {
        rowsPlace == .bars || (rowsPlace == .asBefore && before.isNothing)
    }

    @ViewBuilder
    private var rowsOrMessage: some View {
        if rowsPlace != .bars, let message {
            PocketIonSheetMessage(message: message, identifiers: identifiers) { action in retry(action) }
                .transition(.opacity)
        } else {
            PocketIonSheetScroll(
                bottomMargin: bottomMargin,
                fade: hasPinned ? PocketIonPopupSpec.pinnedFade : nil,
                reachesBottomEdge: kind == .short && !hasPinned
            ) {
                ZStack(alignment: .top) {
                    if hasRoomForGreyRows {
                        skeleton
                            .accessibilityIdentifier(identifiers.skeleton)
                            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                                guard abs(measured.skeleton - newHeight) > 0.5 else { return }
                                measured.skeleton = newHeight
                                applyFittingHeight()
                            }
                            .opacity(rowsPlace == .bars ? 1 : 0)
                            .accessibilityHidden(rowsPlace != .bars)
                            .transition(.opacity)
                    } else if place.isFirstPage && kind != .form {
                        rows
                            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                                latestRows.height = newHeight
                                if needsRowsHeight, abs(measured.rows - newHeight) > 0.5 {
                                    measured.rows = newHeight
                                    applyFittingHeight()
                                }
                            }
                            .transition(.opacity)
                    } else {
                        rows
                            .transition(.opacity)
                    }
                }
                .antigravityPullToRefreshStyle(isEnabled: onRefresh != nil)
            }
            .antigravityRefreshable(isEnabled: onRefresh != nil) { await onRefresh?() }
            .accessibilityIdentifier(identifiers.list)
        }
    }

    private var rows: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: PocketIonPopupSpec.section) {
                content
            }
            PocketIonSheetLastRowView(row: lastRow, identifiers: identifiers)
        }
    }

    private var hasPinned: Bool {
        showsPinned && Pinned.self != EmptyView.self
    }

    // MARK: Way out

    private func leave(by wayOut: PocketIonSheetWayOut? = nil) {
        if let action = wayOut?.action {
            action()
            return
        }
        if wayOut?.kind == .back, let sheetPop {
            sheetPop()
            return
        }
        if wayOut?.kind != .back { onClose?() }
        dismiss()
    }
}

public extension PocketIonModalSheet where Pinned == EmptyView {
    init(
        _ kind: PocketIonSheetKind,
        header: PocketIonSheetHeader,
        action: PocketIonSheetAction? = nil,
        state: PocketIonSheetState = .content,
        isDirty: Bool = false,
        skeleton: PocketIonSheetSkeleton? = .init(),
        lastRow: PocketIonSheetLastRow? = nil,
        identifiers: PocketIonSheetIdentifiers = .init(),
        onRefresh: (@MainActor () async -> Void)? = nil,
        onClose: (() -> Void)? = nil,
        @ViewBuilder content: () -> Content
    ) {
        self.init(
            kind,
            header: header,
            action: action,
            state: state,
            isDirty: isDirty,
            skeleton: skeleton,
            lastRow: lastRow,
            identifiers: identifiers,
            onRefresh: onRefresh,
            onClose: onClose,
            content: content,
            pinned: { EmptyView() }
        )
    }
}

/// What a sheet showed last. It stays while a wait may still be over in a moment.
private enum PocketIonSheetBefore {
    case nothing
    case rows
    case message(PocketIonSheetState.Message)

    init(_ state: PocketIonSheetState) {
        if state.isLoading {
            self = .nothing
        } else if let message = state.message {
            self = .message(message)
        } else {
            self = .rows
        }
    }

    var isNothing: Bool {
        if case .nothing = self { return true }
        return false
    }
}

/// Measured heights for detent fitting. Held in a non-observable reference box so reporting geometry never
/// invalidates or re-evaluates `PocketIonModalSheet.body` or its child rows.
@MainActor
private final class PocketIonSheetMeasuresBox {
    var header: CGFloat = 0
    var rows: CGFloat = 0
    var skeleton: CGFloat = 0
    var pinned: CGFloat = 0
}

/// The height the rows have now. It draws nothing, so a change of it draws nothing again.
private final class PocketIonSheetLatestRows {
    var height: CGFloat = 0
}

private struct PocketIonSheetShown: Equatable {
    let isLoading: Bool
    let title: String?
    let text: String?

    init(_ state: PocketIonSheetState) {
        isLoading = state.isLoading
        title = state.message?.title
        text = state.message?.text
    }
}

/// Starts the wait for a list to load again: with every Retry, and it ends when the list does.
private struct RetryRun: Equatable {
    let isLoading: Bool
    let retries: Int
}
