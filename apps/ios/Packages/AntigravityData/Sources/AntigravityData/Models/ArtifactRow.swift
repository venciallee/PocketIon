import Foundation

/// The tabs of Artifacts, in their order (`v2-ios-artifacts`, `v2-and-artifacts`). Kotlin twin: `ArtifactRow.kt`.
public enum ArtifactTab: CaseIterable, Sendable {
    case all
    case documents
    case code
    case media
    case pullRequests

    /// "Docs 3". With large text the numbers go first (`showsCount` false), then the tabs scroll.
    public func label(_ count: Int, showsCount: Bool, _ language: AppLanguage) -> String {
        let name = switch self {
        case .all: language.t("All", "全部")
        case .documents: language.t("Docs", "文档")
        case .code: language.t("Code", "代码")
        case .media: language.t("Media", "媒体")
        case .pullRequests: language.t("PRs", "PR")
        }
        return showsCount ? "\(name) \(count)" : name
    }
}

/// What the box of changed files says about itself.
public enum ArtifactCodeChanges {
    /// "Code changes · 4 files"
    public static func title(_ fileCount: Int, _ language: AppLanguage) -> String {
        language.t(
            fileCount == 1 ? "Code changes · 1 file" : "Code changes · \(fileCount) files",
            "代码变更 · \(fileCount) 个文件"
        )
    }

    /// "+128 −14", with a real minus. A side without lines is left out; `nil` when nothing is known.
    public static func lines(additions: Int, deletions: Int) -> String? {
        let sides = [additions > 0 ? "+\(additions)" : nil, deletions > 0 ? "−\(deletions)" : nil].compactMap { $0 }
        return sides.isEmpty ? nil : sides.joined(separator: " ")
    }
}

public extension ArtifactSnapshot {
    /// Under the title of a document: what it waits for, else its version, its comments and what it is about.
    func rowLine(commentCount: Int, _ language: AppLanguage) -> SheetRowLine {
        if requestFeedback {
            return SheetRowLine([
                .init(PocketIonWords.draft(language)),
                .init(PocketIonWords.needsReview(language), tone: .needsYou),
            ])
        }
        let about = summary.firstFilledLine
        guard kind == .implementationPlan || kind == .walkthrough else {
            return SheetRowLine(about ?? FilePatchDiff.cleanDisplayFilePath(artifactPath))
        }
        let comments = commentCount > 0
            ? language.t(commentCount == 1 ? "1 comment" : "\(commentCount) comments", "\(commentCount) 条评论")
            : nil
        return SheetRowLine(["v\(version)", comments, about].compactMap { $0 }.map { SheetRowLine.Part($0) })
    }
}
