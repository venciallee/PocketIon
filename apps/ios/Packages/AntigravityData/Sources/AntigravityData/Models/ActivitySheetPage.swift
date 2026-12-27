/// What the sheet of tasks and agents shows. It is worked out once for each redraw and handed to every part, because
/// the snapshot goes through all steps of the conversation.
public struct ActivitySheetPage: Sendable {
    public let activity: ConversationActivitySnapshot
    public let tab: ConversationActivityTab
    /// It was opened for the agents, even if there are none.
    public let isAboutSwarm: Bool

    public init(
        activity: ConversationActivitySnapshot,
        selectedTab: ConversationActivityTab,
        initialTab: ConversationActivityTab?
    ) {
        self.activity = activity
        if activity.showsTabSwitcher {
            tab = selectedTab
        } else if initialTab == .swarm && !activity.hasTasks {
            tab = .swarm
        } else {
            tab = activity.hasSwarm && !activity.hasTasks ? .swarm : .tasks
        }
        isAboutSwarm = tab == .swarm || initialTab == .swarm
    }

    /// Rows that are there don't change while the sheet comes up. With nothing to show somebody waits for the answer, so the
    /// computer is asked at once.
    public var timeBeforeAsking: Duration {
        activity.hasAnyActivity ? .seconds(PocketIonSpec.Wait.settle) : .zero
    }
}
