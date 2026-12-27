import Foundation

public enum ActionFeedbackKind: String, Sendable, Equatable, Hashable {
    case pin
    case unpin
    case archive
    case unarchive
    case markRead
    case sync
    case copyID
    /// Says in sentences what went wrong, or what the computer can't do yet.
    case notice
    case general
}

public enum ActionFeedbackTone: String, Sendable, Equatable, Hashable {
    case neutral
    case progress
    case success
    case error
}

/// What an act can't do without. While that isn't there it is no try, and its toast only says why it can't work now.
public enum ActionFeedbackNeed: Sendable, Equatable, Hashable {
    case nothing
    case network
    case computer
}

public struct ActionFeedbackAction: Sendable, Equatable, Hashable, Identifiable {
    public let id: String
    public let labelEn: String
    public let labelZh: String

    public init(id: String, labelEn: String, labelZh: String) {
        self.id = id
        self.labelEn = labelEn
        self.labelZh = labelZh
    }

    public func localizedLabel(isChinese: Bool) -> String {
        isChinese ? labelZh : labelEn
    }
}

/// Why a computer could not be removed from the account's Remote Control list.
/// Kotlin twin: `HostRemovalFailure` in `ActionFeedback.kt`.
public enum HostRemovalFailure: Sendable, Equatable {
    case hostOnline
    case hostInUse
    case signInExpired
    case serverError(statusCode: Int)
    case unreachable

    public var reason: (en: String, zh: String) {
        switch self {
        case .hostOnline:
            return ("Turn off Remote Control on it first", "请先在该电脑上关闭 Remote Control")
        case .hostInUse:
            return ("It’s in use. Sign out & disconnect instead", "正在使用中，请改用“退出登录并断开连接”")
        case .signInExpired:
            return ("Google sign-in expired", "Google 登录已过期")
        case .serverError:
            return ("Google had a problem", "Google 服务出错")
        case .unreachable:
            return ("Couldn’t reach Google", "无法连接 Google")
        }
    }

    /// Whether the same request can succeed without the user changing anything first.
    public var canRetry: Bool {
        switch self {
        case .serverError, .unreachable: return true
        case .hostOnline, .hostInUse, .signInExpired: return false
        }
    }
}

/// App-level transient result toast payload. How long it stays is in `PocketIonSpec.Toast`: longer with an action, so there
/// is time to read it and reach its button, and longest for a notice.
/// Pure Swift 6 model (no UIKit/SwiftUI); callbacks are held separately by the store.
public struct ActionFeedback: Sendable, Equatable, Hashable, Identifiable {
    /// Quicker than this and only the result is said.
    public static let pendingSpinnerDelayMilliseconds = UInt64(PocketIonSpec.Wait.show * 1000)
    public static let autoDismissNoActionMilliseconds: UInt64 = PocketIonSpec.Toast.plain
    public static let autoDismissWithActionMilliseconds: UInt64 = PocketIonSpec.Toast.withAction
    public static let autoDismissNoticeMilliseconds: UInt64 = PocketIonSpec.Toast.notice

    public let id: String
    public let kind: ActionFeedbackKind
    public let textEn: String
    public let textZh: String
    public let action: ActionFeedbackAction?
    public let tone: ActionFeedbackTone
    public let autoDismissMilliseconds: UInt64?
    public let needs: ActionFeedbackNeed

    public init(
        id: String = UUID().uuidString,
        kind: ActionFeedbackKind,
        textEn: String,
        textZh: String,
        action: ActionFeedbackAction? = nil,
        tone: ActionFeedbackTone = .neutral,
        autoDismissMilliseconds: UInt64? = nil,
        needs: ActionFeedbackNeed? = nil
    ) {
        self.id = id
        self.kind = kind
        self.textEn = textEn
        self.textZh = textZh
        self.action = action
        self.tone = tone
        self.needs = needs ?? Self.defaultNeed(of: kind)
        if let autoDismissMilliseconds {
            self.autoDismissMilliseconds = autoDismissMilliseconds
        } else {
            self.autoDismissMilliseconds = Self.defaultAutoDismissMilliseconds(
                tone: tone,
                hasAction: action != nil
            )
        }
    }

    public static func defaultAutoDismissMilliseconds(tone: ActionFeedbackTone, hasAction: Bool) -> UInt64? {
        if tone == .progress {
            return nil
        }
        return hasAction ? autoDismissWithActionMilliseconds : autoDismissNoActionMilliseconds
    }

    private static func defaultNeed(of kind: ActionFeedbackKind) -> ActionFeedbackNeed {
        switch kind {
        case .pin, .unpin, .archive, .unarchive, .markRead, .sync, .notice: return .computer
        case .copyID, .general: return .nothing
        }
    }

    /// How long it stays, `nil` until it is closed. With VoiceOver nobody reaches a button in three seconds,
    /// so a toast that has one waits.
    public func dismissAfterMilliseconds(isScreenReaderOn: Bool) -> UInt64? {
        isScreenReaderOn && action != nil ? nil : autoDismissMilliseconds
    }

    public func localizedText(isChinese: Bool) -> String {
        isChinese ? textZh : textEn
    }

    public var sfSymbolName: String {
        switch tone {
        case .error:
            return "exclamationmark.triangle.fill"
        case .progress:
            return "arrow.trianglehead.2.clockwise"
        case .success, .neutral:
            switch kind {
            case .pin: return "pin.fill"
            case .unpin: return "pin.slash"
            case .archive: return "archivebox"
            case .unarchive: return "tray.and.arrow.up"
            case .markRead: return "checkmark.circle.fill"
            case .sync: return "checkmark.circle.fill"
            case .copyID: return "doc.on.doc"
            case .notice: return "exclamationmark.triangle.fill"
            case .general: return "checkmark.circle.fill"
            }
        }
    }

    /// The reason when nothing better is known.
    public static let tryAgain: (en: String, zh: String) = (PocketIonWords.retry(.english), PocketIonWords.retry(.zhHans))

    public static func resolveFailureReason(
        hostName: String?,
        isHostOffline: Bool,
        isMethodUnimplemented: Bool,
        otherwise: (en: String, zh: String) = tryAgain
    ) -> (en: String, zh: String) {
        if isHostOffline {
            let trimmed = hostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !trimmed.isEmpty {
                return ("\(trimmed) is offline", "\(trimmed) 已离线")
            }
            return (PocketIonComputerWords.isOffline(nil, .english), PocketIonComputerWords.isOffline(nil, .zhHans))
        }
        if isMethodUnimplemented {
            return ("Needs a newer Antigravity", "需要更新版 Antigravity")
        }
        return otherwise
    }

    public static func pendingPin(id: String = UUID().uuidString, isPinning: Bool) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: isPinning ? .pin : .unpin,
            textEn: isPinning ? "Pinning\u{2026}" : "Unpinning\u{2026}",
            textZh: isPinning ? "正在置顶\u{2026}" : "正在取消置顶\u{2026}",
            tone: .progress
        )
    }

    public static func confirmedPin(
        id: String = UUID().uuidString,
        isPinned: Bool,
        undoActionId: String = "undo_pin"
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: isPinned ? .pin : .unpin,
            textEn: isPinned ? "Pinned to the top" : "Unpinned",
            textZh: isPinned ? "已置顶" : "已取消置顶",
            action: isPinned ? undo(undoActionId) : nil,
            tone: .success
        )
    }

    public static func failedPin(
        id: String = UUID().uuidString,
        isPinning: Bool,
        reasonEn: String,
        reasonZh: String,
        retryActionId: String = "retry_pin"
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: isPinning ? .pin : .unpin,
            textEn: isPinning ? "Couldn’t pin \u{00B7} \(reasonEn)" : "Couldn’t unpin \u{00B7} \(reasonEn)",
            textZh: isPinning ? "无法置顶 \u{00B7} \(reasonZh)" : "无法取消置顶 \u{00B7} \(reasonZh)",
            action: ActionFeedbackAction(id: retryActionId, labelEn: PocketIonWords.retry(.english), labelZh: PocketIonWords.retry(.zhHans)),
            tone: .error
        )
    }

    public static func pendingArchive(id: String = UUID().uuidString, isArchiving: Bool) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: isArchiving ? .archive : .unarchive,
            textEn: isArchiving ? "Archiving\u{2026}" : "Unarchiving\u{2026}",
            textZh: isArchiving ? "正在归档\u{2026}" : "正在取消归档\u{2026}",
            tone: .progress
        )
    }

    public static func confirmedArchive(
        id: String = UUID().uuidString,
        isArchived: Bool,
        undoActionId: String = "undo_archive"
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: isArchived ? .archive : .unarchive,
            textEn: isArchived ? "Archived" : "Moved back to the list",
            textZh: isArchived ? "已归档" : "已移回列表",
            action: isArchived ? undo(undoActionId) : nil,
            tone: .success
        )
    }

    public static func failedArchive(
        id: String = UUID().uuidString,
        isArchiving: Bool,
        reasonEn: String,
        reasonZh: String,
        retryActionId: String = "retry_archive"
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: isArchiving ? .archive : .unarchive,
            textEn: isArchiving ? "Couldn’t archive \u{00B7} \(reasonEn)" : "Couldn’t unarchive \u{00B7} \(reasonEn)",
            textZh: isArchiving ? "无法归档 \u{00B7} \(reasonZh)" : "无法取消归档 \u{00B7} \(reasonZh)",
            action: ActionFeedbackAction(id: retryActionId, labelEn: PocketIonWords.retry(.english), labelZh: PocketIonWords.retry(.zhHans)),
            tone: .error
        )
    }

    /// A list that was pulled and got nothing.
    public static func failedRefresh(
        id: String = UUID().uuidString,
        retryActionId: String = "retry_refresh"
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .sync,
            textEn: PocketIonWords.couldntRefresh(.english),
            textZh: PocketIonWords.couldntRefresh(.zhHans),
            action: ActionFeedbackAction(
                id: retryActionId,
                labelEn: PocketIonWords.retry(.english),
                labelZh: PocketIonWords.retry(.zhHans)
            ),
            tone: .error
        )
    }

    /// A reply names an automation, and its computer didn't send the list.
    public static func failedAutomations(
        id: String = UUID().uuidString,
        retryActionId: String = "retry_automations"
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .sync,
            textEn: PocketIonWords.couldnt("load automations", .english),
            textZh: PocketIonWords.couldnt("加载自动化", .zhHans),
            action: ActionFeedbackAction(
                id: retryActionId,
                labelEn: PocketIonWords.retry(.english),
                labelZh: PocketIonWords.retry(.zhHans)
            ),
            tone: .error
        )
    }

    public static func failedHostRemoval(
        id: String = UUID().uuidString,
        hostName: String,
        failure: HostRemovalFailure,
        retryActionId: String = "retry_remove_host"
    ) -> ActionFeedback {
        let name = hostName.trimmingCharacters(in: .whitespacesAndNewlines)
        return ActionFeedback(
            id: id,
            kind: .general,
            textEn: "Couldn’t remove \(name.isEmpty ? "this computer" : name) \u{00B7} \(failure.reason.en)",
            textZh: "\(name.isEmpty ? "无法移除这台电脑" : "无法移除 \(name)") \u{00B7} \(failure.reason.zh)",
            action: failure.canRetry
                ? ActionFeedbackAction(id: retryActionId, labelEn: PocketIonWords.retry(.english), labelZh: PocketIonWords.retry(.zhHans))
                : nil,
            tone: .error,
            needs: .network
        )
    }

    /// Pictures or files that could not be added to a draft.
    public static func failedAttachments(id: String = UUID().uuidString, names: [String]) -> ActionFeedback {
        let what: (en: String, zh: String) = names.count == 1
            ? (names[0], " \(names[0])")
            : ("\(names.count) files", " \(names.count) 个文件")
        return ActionFeedback(
            id: id,
            kind: .general,
            textEn: "Couldn’t add \(what.en) \u{00B7} Unreadable or too large (pictures 24 MB, files 8 MB)",
            textZh: "无法添加\(what.zh) \u{00B7} 打不开或太大（图片上限 24 MB，其他文件 8 MB）",
            tone: .error
        )
    }

    public static func idCopied(id: String = UUID().uuidString) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .copyID,
            textEn: "ID copied",
            textZh: "已复制 ID",
            tone: .success
        )
    }

    /// - Parameter en, zh: what was copied, if the page has more than one thing to copy.
    public static func copied(
        id: String = UUID().uuidString,
        en: String = "Copied",
        zh: String = "已复制"
    ) -> ActionFeedback {
        ActionFeedback(id: id, kind: .copyID, textEn: en, textZh: zh, tone: .success)
    }

    /// "Path copied". A name that is the same in both languages is given once.
    public static func copied(what en: String, _ zh: String? = nil) -> ActionFeedback {
        copied(en: PocketIonWords.copied(en, .english), zh: PocketIonWords.copied(zh ?? en, .zhHans))
    }

    /// Something failed that isn't on the screen, so no row can say it. Its button does the same again.
    /// - Parameter retryActionId: `nil` where what failed has its own button. Then it stays as long as a notice.
    public static func failed(
        id: String = UUID().uuidString,
        en: String,
        zh: String,
        needs: ActionFeedbackNeed,
        retryActionId: String?
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .general,
            textEn: en,
            textZh: zh,
            action: retryActionId.map {
                ActionFeedbackAction(
                    id: $0,
                    labelEn: PocketIonWords.retry(.english),
                    labelZh: PocketIonWords.retry(.zhHans)
                )
            },
            tone: .error,
            autoDismissMilliseconds: retryActionId == nil ? autoDismissNoticeMilliseconds : nil,
            needs: needs
        )
    }

    /// A pairing link that was opened outside the app. No page asked for it, so this is the only place that says it.
    /// - Parameter retryActionId: `nil` where the same link again changes nothing.
    public static func failedPairingLink(
        id: String = UUID().uuidString,
        en: String,
        zh: String,
        retryActionId: String?
    ) -> ActionFeedback {
        let said = failed(id: id, en: en, zh: zh, needs: .network, retryActionId: retryActionId)
        return ActionFeedback(
            id: said.id, kind: said.kind, textEn: en, textZh: zh, action: said.action, tone: said.tone,
            autoDismissMilliseconds: autoDismissNoticeMilliseconds, needs: said.needs
        )
    }

    public static func feedbackPosted(
        id: String = UUID().uuidString,
        issueNumber: Int,
        openActionId: String = "open_feedback_issue"
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .general,
            textEn: "Issue #\(issueNumber) posted",
            textZh: "Issue #\(issueNumber) 已提交",
            action: ActionFeedbackAction(
                id: openActionId,
                labelEn: "Open",
                labelZh: "查看"
            ),
            tone: .success
        )
    }

    public static func feedbackBodyCopied(id: String = UUID().uuidString) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .copyID,
            textEn: "Report body copied \u{2014} paste on GitHub",
            textZh: "正文已复制，请在 GitHub 粘贴",
            tone: .success
        )
    }

    public static func markedAllRead(
        id: String = UUID().uuidString,
        count: Int,
        undoActionId: String = "undo_mark_all_read"
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .markRead,
            textEn: "Marked \(count) as read",
            textZh: "已将 \(count) 项标为已读",
            action: undo(undoActionId),
            tone: .success
        )
    }

    public static func markedRead(
        id: String = UUID().uuidString,
        undoActionId: String = "undo_mark_read"
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .markRead,
            textEn: "Marked as read",
            textZh: "已标为已读",
            action: undo(undoActionId),
            tone: .success
        )
    }

    public static func failedUnread(
        id: String = UUID().uuidString,
        isUnread: Bool,
        reasonEn: String,
        reasonZh: String,
        retryActionId: String = "retry_unread"
    ) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .markRead,
            textEn: isUnread ? "Couldn’t mark as unread \u{00B7} \(reasonEn)" : "Couldn’t mark as read \u{00B7} \(reasonEn)",
            textZh: isUnread ? "无法标为未读 \u{00B7} \(reasonZh)" : "无法标为已读 \u{00B7} \(reasonZh)",
            action: ActionFeedbackAction(
                id: retryActionId,
                labelEn: PocketIonWords.retry(.english),
                labelZh: PocketIonWords.retry(.zhHans)
            ),
            tone: .error
        )
    }

    /// - Parameter message: in the app's language already.
    public static func notice(id: String, message: String) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .notice,
            textEn: message,
            textZh: message,
            tone: .error,
            autoDismissMilliseconds: autoDismissNoticeMilliseconds
        )
    }

    private static func undo(_ actionId: String) -> ActionFeedbackAction {
        ActionFeedbackAction(
            id: actionId,
            labelEn: PocketIonWords.undo(.english),
            labelZh: PocketIonWords.undo(.zhHans)
        )
    }
}
