// Shared accessibility identifiers for the PocketIon iOS app and its XCUITests.
//
// This file is compiled into BOTH the `PocketIon` app target and the `PocketIonUITests`
// target (see project.yml). Views set identifiers from these constants and UI tests query
// them, so renaming or removing an identifier here breaks the UI-test build instead of
// silently leaving a test that looks for an element that no longer exists.
//
// Keep it Foundation-free and UI-free: plain `String` constants and small builders only.
// When you add a new interactive element that a UI test should reach, add its identifier
// here and use the constant on both sides.

public enum PocketIonAccessibilityID {
    /// Agents Home hero, top bar and sidebar entry points.
    public enum Home {
        public static let heroGreeting = "home-hero-greeting"
        public static let heroSubtitle = "home-hero-subtitle"
        public static let sidebarButton = "btn-sidebar"
        public static let drawerNavSettings = "drawer-nav-settings"
    }

    /// Unified two-state composer (`ChatComposerView`, Home and Chat).
    public enum Composer {
        public static let addContext = "composer-btn-add-context"
        public static let textInput = "composer-text-input"
        public static let mic = "composer-btn-mic"
        public static let send = "composer-btn-send"
        public static let stop = "composer-btn-stop"
        public static let model = "composer-btn-model"
        public static let voiceStop = "composer-btn-voice-stop"
        public static let voiceCancel = "composer-btn-voice-cancel"
        public static let confirmQueuedEdit = "composer-btn-confirm-queued-edit"
    }

    /// `+` Add Context sheet (`AddContextSheetView`).
    public enum AddContext {
        public static let liveMenu = "add-context-live-menu"
        public static let close = "btn-close-add-context"
        public static let pickPhotos = "ctx-row-pick-photos"
        public static let attachDeviceFile = "ctx-row-attach-device-file"
        public static let photos = "ctx-menu-photos"
        public static let files = "ctx-menu-files"
        public static let folder = "ctx-menu-folder"
        public static let mentions = "ctx-menu-mentions"
        public static let actions = "ctx-menu-actions"
        public static let browser = "ctx-menu-browser"
        public static let drive = "ctx-menu-drive"
        public static let permission = "ctx-menu-permission"
    }

    /// Chat header overflow menu (`CascadeChatViewController` / `ConversationMenuView`).
    public enum ChatMenu {
        public static let moreButton = "btn-chat-more-menu"
        public static let popover = "chat-more-menu-popover"
        public static let stop = "chat-menu-stop"
        public static let overview = "chat-menu-overview"
        public static let artifacts = overview
        public static let rename = "chat-menu-rename"
        public static let fork = "chat-menu-fork"
        public static let pin = "chat-menu-pin"
        public static let unread = "chat-menu-unread"
        public static let exportSummary = "chat-menu-export-summary"
        public static let archive = "chat-menu-archive"
        public static let syncLatest = "chat-menu-sync-latest"
        public static let activity = "chat-menu-activity"
        public static let copyId = "chat-menu-copy-id"
        public static let delete = "chat-menu-delete"
    }

    /// Inline queued messages under the running turn (`UserPromptCapsuleViews`).
    public enum Queued {
        public static let inlineCaption = "queued-inline-caption"
        public static let inlineSendNow = "btn-queued-inline-send-now"
    }

    /// Sidebar Display Options sheet (`DisplayOptionsSheetView`).
    public enum DisplayOptions {
        public static let groupByRow = "row-group-by"

        /// `group-opt-<option>`, where `option` is the lowercased raw value (`project`, `host`, `none`).
        public static func groupOption(_ option: String) -> String {
            "group-opt-\(option.lowercased())"
        }

        /// `sort-opt-<option>`, lowercased with spaces turned into dashes (`title`, `last-updated`).
        public static func sortOption(_ option: String) -> String {
            "sort-opt-\(option.lowercased().replacingOccurrences(of: " ", with: "-"))"
        }
    }

    /// Settings subpages (`RemotePairingViewController`).
    public enum Settings {
        public static let appearanceCard = "card-appearance-mode"
        public static let appearanceSystem = "appearance-mode-system"
        public static let appearanceLight = "appearance-mode-light"
        public static let appearanceDark = "appearance-mode-dark"

        /// `settings-permission-<preset raw value>` on the This Mac/PC tab,
        /// `settings-remote-permission-<preset raw value>` on the Cloud tab.
        public static func permissionPreset(_ rawValue: String, isRemote: Bool = false) -> String {
            "\(isRemote ? "settings-remote-permission" : "settings-permission")-\(rawValue)"
        }
    }
}
