import Foundation

/// Known commands and composer draft helpers for `AntigravitySessionStore`.
extension AntigravitySessionStore {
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
