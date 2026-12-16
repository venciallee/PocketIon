import SwiftUI
import AntigravityData

/// Full-screen command output sheet (`v2-ds-turn-expanded` panel ④):
/// - Presented at `.large` detent with header `"Command output"` + close button.
/// - Shows the full command and metadata (`cwd · exit N · duration · N lines`) at top.
/// - Displays all output lines with right-aligned line numbers, scrolled to the bottom on open.
/// - Bottom bar contains only `Wrap` toggle and `Copy output`.
public struct CommandOutputFullScreenSheet: View {
    public let commandLine: String
    public let output: String
    public let exitCode: Int?
    public let durationMs: Int?
    public let cwd: String?
    public let lang: AppLanguage
    public let onDismiss: () -> Void

    @State private var wrapLines: Bool = true
    @State private var didCopyOutput: Bool = false

    public init(
        commandLine: String,
        output: String,
        exitCode: Int?,
        durationMs: Int?,
        cwd: String?,
        lang: AppLanguage,
        onDismiss: @escaping () -> Void
    ) {
        self.commandLine = commandLine
        self.output = output
        self.exitCode = exitCode
        self.durationMs = durationMs
        self.cwd = cwd
        self.lang = lang
        self.onDismiss = onDismiss
    }

    private var parsedOutput: CommandOutputTailPreview {
        CommandOutputFormatter.computeTail(rawOutput: output)
    }

    private var abbreviatedCwd: String? {
        guard let raw = cwd?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        let parts = raw.split(separator: "/")
        return parts.last.map(String.init) ?? raw
    }

    public var body: some View {
        let parsed = parsedOutput
        let lines = parsed.allLines
        let lineNumberWidth: CGFloat = max(24, CGFloat(String(max(1, lines.count)).count) * 8 + 6)

        VStack(spacing: 0) {
            PocketIonSheetHeaderBar(
                title: lang.t("Command output", "命令输出"),
                closeAccessibilityLabel: lang.t("Close command output", "关闭命令输出"),
                closeAccessibilityIdentifier: "btn-close-command-output",
                horizontalPadding: PocketIonSpacing.s16,
                onClose: onDismiss
            )
            .padding(.top, PocketIonSpacing.s14)
            .padding(.bottom, PocketIonSpacing.s10)

            // Command + metadata header well
            VStack(alignment: .leading, spacing: 6) {
                Text("$ \(commandLine)")
                    .font(.system(size: 12, weight: .regular, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .fixedSize(horizontal: false, vertical: true)
                    .textSelection(.enabled)

                HStack(spacing: 6) {
                    if let dir = abbreviatedCwd {
                        Text(dir)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Text("·")
                            .foregroundStyle(AntigravityTheme.inkMuted)
                    }
                    if let code = exitCode {
                        Text("exit \(code)")
                            .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                            .foregroundStyle(
                                code == 0
                                    ? PocketIonAccentSlot.emerald.textColor
                                    : PocketIonAccentSlot.coral.textColor
                            )
                    }
                    let meta = CommandOutputFormatter.formatMetadataLine(
                        durationMs: durationMs,
                        totalLineCount: parsed.totalLineCount,
                        isChinese: lang == .chinese
                    )
                    if !meta.isEmpty {
                        if exitCode != nil {
                            Text("·")
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                        Text(meta)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }
                .font(.system(size: 11.5))
                .lineLimit(1)
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.vertical, PocketIonSpacing.s10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AntigravityTheme.surfaceCodeBlock)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.bottom, PocketIonSpacing.s10)

            // Numbered output lines, scrolled to the bottom on open
            if lines.isEmpty {
                VStack(spacing: PocketIonSpacing.s8) {
                    Spacer()
                    Text(lang.t("No output", "无输出内容"))
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Spacer()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollViewReader { proxy in
                    ScrollView(wrapLines ? [.vertical] : [.vertical, .horizontal], showsIndicators: true) {
                        LazyVStack(alignment: .leading, spacing: 2) {
                            ForEach(Array(lines.enumerated()), id: \.offset) { idx, line in
                                HStack(alignment: .top, spacing: 10) {
                                    Text("\(idx + 1)")
                                        .font(.system(size: 11, design: .monospaced))
                                        .monospacedDigit()
                                        .foregroundStyle(AntigravityTheme.inkMuted)
                                        .frame(width: lineNumberWidth, alignment: .trailing)

                                    Text(line.isEmpty ? " " : line)
                                        .font(.system(size: 11.5, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.inkLabel)
                                        .fixedSize(horizontal: !wrapLines, vertical: true)
                                        .frame(maxWidth: wrapLines ? .infinity : nil, alignment: .leading)
                                }
                                .id(idx)
                            }
                        }
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.vertical, PocketIonSpacing.s8)
                    }
                    .onAppear {
                        if let lastIdx = lines.indices.last {
                            proxy.scrollTo(lastIdx, anchor: .bottom)
                        }
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }

            // Bottom action bar: Wrap + Copy output only
            HStack(spacing: PocketIonSpacing.s10) {
                Button {
                    AntigravityHaptics.selection()
                    wrapLines.toggle()
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.turn.down.left")
                            .font(.system(size: 13, weight: .semibold))
                        Text(lang.t("Wrap", "自动换行"))
                            .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                    }
                    .foregroundStyle(wrapLines ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .frame(height: 44)
                    .background(
                        Capsule()
                            .fill(wrapLines ? AntigravityTheme.surfaceElevated : AntigravityTheme.surfaceCard)
                    )
                    .overlay(
                        Capsule()
                            .strokeBorder(
                                wrapLines ? AntigravityTheme.inkMuted.opacity(0.45) : AntigravityTheme.glassHairline,
                                lineWidth: 1
                            )
                    )
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.88))
                .accessibilityIdentifier("btn-command-output-wrap")

                Button {
                    AntigravityHaptics.selection()
                    MarkdownClipboardHelper.copyText(output)
                    didCopyOutput = true
                    Task { @MainActor in
                        try? await Task.sleep(for: .seconds(1.4))
                        didCopyOutput = false
                    }
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: didCopyOutput ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 13, weight: .semibold))
                        Text(
                            didCopyOutput
                                ? lang.t("Copied", "已复制")
                                : lang.t("Copy output", "复制输出")
                        )
                        .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                    }
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(maxWidth: .infinity)
                    .frame(height: 44)
                    .background(
                        Capsule()
                            .fill(AntigravityTheme.surfaceElevated)
                    )
                    .overlay(
                        Capsule()
                            .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.98, pressedOpacity: 0.88))
                .accessibilityIdentifier("btn-command-output-copy")
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s10)
            .padding(.bottom, PocketIonSpacing.s16)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("command-output-fullscreen-sheet")
    }
}
