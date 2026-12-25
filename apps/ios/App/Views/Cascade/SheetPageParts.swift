import AntigravityData
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// On top of a page inside a sheet: the whole name, and under it how it stands. The header above has only room for one line.
struct PocketIonSheetPageHeading<Line: View>: View {
    let title: String
    @ViewBuilder let line: Line

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
            Text(title)
                .pocketIonFont(.headline)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
            line
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, PocketIonSpec.Distance.inset)
        .accessibilityElement(children: .combine)
    }
}

/// A command or its output in a box, with Copy at the right of its title.
struct PocketIonSheetCodeBlock: View {
    @Environment(\.appLanguage) private var lang

    let title: String
    let text: String
    /// Colours the words of a shell command.
    var isCommand = false
    /// There is nothing yet, and nothing to copy.
    var isPlaceholder = false
    let copyIdentifier: String

    @State private var copies = 0
    @State private var isCopied = false

    var body: some View {
        PocketIonSheetSection(title) {
            Group {
                if isCommand {
                    Text(Self.highlighted(text))
                } else {
                    Text(text)
                        .foregroundStyle(isPlaceholder ? AntigravityTheme.inkSecondary : AntigravityTheme.inkReading)
                }
            }
            .pocketIonFont(.monoRegular)
            .textSelection(.enabled)
            .frame(maxWidth: .infinity, alignment: .leading)
            .pocketIonSheetRow(lines: 1, hasIcon: false)
        } trailing: {
            if !isPlaceholder { copyButton }
        }
        .task(id: copies) {
            guard copies > 0 else { return }
            do {
                try await Task.sleep(for: .milliseconds(PocketIonSpec.Toast.plain))
                isCopied = false
            } catch {
                return // Copied again: the next run takes the check away.
            }
        }
    }

    private var copyButton: some View {
        let margin = (PocketIonMetrics.minTouchTargetPt - PocketIonTypography.Style.eyebrow.lineHeight) / 2
        return Button {
            #if canImport(UIKit)
            UIPasteboard.general.string = text
            #endif
            AntigravityHaptics.selection()
            isCopied = true
            copies += 1
        } label: {
            Image(systemName: isCopied ? "checkmark" : "doc.on.doc")
                .pocketIonFont(.footnoteSemibold)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .contentTransition(.symbolEffect(.replace))
                .padding(margin)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(-margin)
        .accessibilityLabel(lang.t("Copy \(title)", "复制\(title)"))
        .accessibilityValue(isCopied ? lang.t("Copied", "已复制") : "")
        .accessibilityIdentifier(copyIdentifier)
    }

    private static func highlighted(_ command: String) -> AttributedString {
        var result = AttributedString(command)
        result.foregroundColor = AntigravityTheme.inkReading

        let patterns: [(String, Color)] = [
            (#"(?m)(?:^|&&\s*|\|\|\s*|\|\s*|;\s*)([./A-Za-z0-9_-]+)"#, AntigravityTheme.syntaxNumber),
            (#"\b(for|in|do|done|if|then|else|fi|export|local|return)\b|&&|\|\||\|"#, AntigravityTheme.syntaxKeyword),
            (#"(?<=\s)(--?[A-Za-z0-9_-]+)"#, AntigravityTheme.syntaxType),
            (#"\"(?:\\.|[^\"\\])*\"|'(?:[^']*)'"#, AntigravityTheme.syntaxString),
        ]
        let whole = NSRange(location: 0, length: (command as NSString).length)
        for (pattern, color) in patterns {
            guard let regex = try? NSRegularExpression(pattern: pattern) else { continue }
            for match in regex.matches(in: command, range: whole) {
                let hasGroup = match.numberOfRanges > 1 && match.range(at: 1).location != NSNotFound
                guard let range = Range(hasGroup ? match.range(at: 1) : match.range, in: command),
                      let start = AttributedString.Index(range.lowerBound, within: result),
                      let end = AttributedString.Index(range.upperBound, within: result) else { continue }
                result[start..<end].foregroundColor = color
            }
        }
        return result
    }
}
