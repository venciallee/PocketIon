import AntigravityData

/// Maps platform-neutral `AntigravityData.SemanticIcon` identifiers to iOS SF Symbol names
/// and their closed 7-slot PocketIon v2 accent (`PocketIonAccentSlot`).
///
/// Aligned with Boards `001_v2_Tokens`, `043_iOS_命令`, `072_iOS_富内容_提示块`, `074_iOS_富内容_嵌入`, and `094_iOS_Permissions`.
public extension SemanticIcon {
    var sfSymbolName: String {
        switch self {
        // Markdown Alert Callouts (Board 072)
        case .alertInfo: return "info.circle.fill"
        case .alertTip: return "sparkles"
        case .alertImportant: return "doc.text.fill"
        case .alertWarning: return "exclamationmark.triangle.fill"
        case .alertCaution: return "xmark.octagon.fill"

        // Markdown Embed Kinds (Board 073 & 074)
        case .embedHtmlWidget: return "sparkles.rectangle.stack"
        case .embedImage: return "photo.fill"
        case .embedSvg: return "point.3.connected.trianglepath.dotted"
        case .embedVideo: return "play.rectangle.fill"
        case .embedAudio: return "waveform"
        case .embedPdf: return "doc.text.fill"
        case .embedDocument: return "doc.fill"
        case .embedMarkdown: return "doc.richtext.fill"
        case .embedWebLink: return "globe"
        case .embedSidecar: return "puzzlepiece.extension.fill"
        case .embedArtifact: return "doc.badge.gearshape.fill"

        // Permission Presets (Board 001 Risk Ramp & Board 094)
        case .permissionReview: return "eye.fill"
        case .permissionSandbox: return "lock.fill"
        case .permissionAuto: return "checkmark.shield.fill"
        case .permissionTurbo: return "bolt.fill"
        case .permissionInheritGlobal: return "slider.horizontal.3"

        // Slash Commands (Board 043)
        case .commandPlan: return "doc.text.magnifyingglass"
        case .commandGrillMe: return "questionmark.bubble.fill"
        case .commandGoal: return "flag.checkered.2.crossed"
        case .commandCompact: return "rectangle.compress.vertical"
        case .commandBoost: return "bolt.fill"
        case .commandSwarm: return "hexagon.fill"
        case .commandTeamwork: return "person.3.sequence.fill"
        case .commandWorkflow: return "flowchart.fill"
        case .commandSideQuestion: return "bubble.left.and.text.bubble.right.fill"
        case .commandSchedule: return "clock.fill"
        case .commandBrowser: return "safari.fill"
        case .commandLearn: return "sparkles"
        case .commandPlugin: return "puzzlepiece.extension.fill"
        case .commandCustomizations: return "slider.horizontal.3"
        case .commandGuide: return "book.fill"
        case .commandAutomation: return "clock.arrow.circlepath"
        case .commandGenerativeUI: return "wand.and.stars"
        case .commandVoice: return "mic.fill"
        case .commandNewChat: return "square.and.pencil"
        case .commandModel: return "cpu.fill"
        case .commandPermissions: return "shield.lefthalf.filled"
        case .commandConversations: return "bubble.left.and.bubble.right.fill"
        case .commandMigrate: return "arrow.triangle.2.circlepath"
        case .commandCustomSkill: return "puzzlepiece.extension.fill"
        case .commandFeedback: return "ellipsis.message.fill"
        }
    }

    /// Closed 7-slot PocketIon v2 accent mapping for each semantic icon so feature screens never duplicate color switches.
    var accentSlot: PocketIonAccentSlot {
        switch self {
        // Callouts (Board 072: Note=Ion Blue, Tip=Emerald, Important=Violet, Warning=Amber, Caution=Coral)
        case .alertInfo: return .ionBlue
        case .alertTip: return .emerald
        case .alertImportant: return .violet
        case .alertWarning: return .amber
        case .alertCaution: return .coral

        // Embeds
        case .embedHtmlWidget, .embedArtifact, .embedMarkdown: return .violet
        case .embedSidecar: return .cyan
        case .embedWebLink: return .emerald
        case .embedImage, .embedVideo, .embedAudio, .embedPdf: return .coral
        case .embedSvg: return .amber
        case .embedDocument: return .neutral

        // Permission Risk Ramp (Board 001 & 094)
        case .permissionReview: return .emerald
        case .permissionSandbox: return .cyan
        case .permissionAuto: return .ionBlue
        case .permissionTurbo: return .amber
        case .permissionInheritGlobal: return .neutral

        // Slash Commands
        case .commandPlan, .commandSchedule, .commandAutomation, .commandGoal: return .violet
        case .commandPlugin, .commandCustomSkill, .commandWorkflow, .commandSideQuestion, .commandFeedback: return .cyan
        case .commandBrowser: return .emerald
        case .commandBoost, .commandPermissions: return .amber
        case .commandSwarm, .commandTeamwork, .commandModel, .commandLearn, .commandGenerativeUI, .commandVoice:
            return .ionBlue
        case .commandGrillMe, .commandCompact, .commandCustomizations, .commandGuide,
             .commandNewChat, .commandConversations, .commandMigrate:
            return .neutral
        }
    }
}
