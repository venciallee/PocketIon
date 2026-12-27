import Foundation

/// The commands that were picked from a list are chips in front of the text, in the box on Home and in the one of each
/// conversation. The shared Kotlin store keeps them the same way, for as long as the app runs.
extension AntigravitySessionStore {
    /// The box of a conversation that doesn't exist yet. Home has a box of its own.
    private static let newConversationBox = "new-conversation"

    private func boxKey(onHome: Bool) -> String {
        if onHome { return "" }
        let key = pendingDraftConversation == nil ? Self.canonicalDraftCascadeKey(activeCascadeId) : ""
        return key.isEmpty ? Self.newConversationBox : key
    }

    /// The commands that were picked from a list for the draft on Home or in the open conversation, in small letters.
    public func pickedCommands(onHome: Bool) -> Set<String> {
        pickedCommandsByDraft[boxKey(onHome: onHome)] ?? []
    }

    /// The `commands` at the start of the draft are chips. None when it is typed by hand.
    public func setPickedCommands(_ commands: [String], onHome: Bool) {
        setPickedCommands(commands, inBox: boxKey(onHome: onHome))
    }

    /// The same for a conversation that isn't open.
    internal func setPickedCommands(_ commands: [String], forCascadeId cascadeId: String) {
        setPickedCommands(commands, inBox: Self.canonicalDraftCascadeKey(cascadeId))
    }

    private func setPickedCommands(_ commands: [String], inBox key: String) {
        let picked = Set(commands.map { $0.lowercased() })
        guard picked != pickedCommandsByDraft[key] ?? [] else { return }
        pickedCommandsByDraft[key] = picked.isEmpty ? nil : picked
    }

    /// What the box shows of `draft`.
    public func boxText(of draft: String, onHome: Bool) -> ComposerBoxText {
        ComposerBoxText(draft, picked: pickedCommands(onHome: onHome))
    }

    /// Takes `item` from the list for the `/name` at the end of `draft` and returns the new draft.
    public func pickCommand(_ item: SlashCommandItem, forDraft draft: String, onHome: Bool) -> String {
        let box = boxText(of: draft, onHome: onHome).picking(item)
        setPickedCommands(box.picked, onHome: onHome)
        return box.draft
    }

    /// The commands and skills this phone knows by name.
    public var knownCommands: KnownCommands {
        let skills = effectiveCustomSkillsForSlashMenu
        let live = liveSlashCommands
        if let made = knownCommandsMade {
            let sameSkills = Self.sameArrayBuffer(made.skills, skills)
            let sameLive = Self.sameOptionalArrayBuffer(made.live, live)
            if sameSkills && sameLive {
                return made.names
            }
            if (sameSkills || made.skills == skills) && (sameLive || made.live == live) {
                knownCommandsMade = (skills, live, made.names)
                return made.names
            }
        }
        let names = KnownCommands(activeSlashCommandsForEncoding)
        knownCommandsMade = (skills, live, names)
        return names
    }

    private static func sameArrayBuffer<Element>(_ lhs: [Element], _ rhs: [Element]) -> Bool {
        guard lhs.count == rhs.count else { return false }
        if lhs.isEmpty { return true }
        return lhs.withUnsafeBufferPointer { lb in
            rhs.withUnsafeBufferPointer { rb in
                lb.baseAddress == rb.baseAddress
            }
        }
    }

    private static func sameOptionalArrayBuffer<Element>(_ lhs: [Element]?, _ rhs: [Element]?) -> Bool {
        switch (lhs, rhs) {
        case (nil, nil): return true
        case (let a?, let b?): return sameArrayBuffer(a, b)
        default: return false
        }
    }
}
