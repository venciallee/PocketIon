import AntigravityData
import CoreGraphics
import Foundation

/// Every number of a popup, by its use. The same names as on Android.
///
/// Only the parts read these (`PocketIonModalSheet` and what is in it). A sheet names its kind, header and rows and
/// holds no number itself. Every value comes from `specs/ue/ue-spec.json`; change it there and all popups follow.
public enum PocketIonPopupSpec {
    /// Edge of a sheet to everything in it: the header, the boxes, what is pinned.
    public static let edge: CGFloat = {
        #if DEBUG
        // The UI tests open every sheet with another edge, to prove that all of them read this one number.
        let arguments = ProcessInfo.processInfo.arguments
        if let flag = arguments.firstIndex(of: "--ui-sheet-edge"),
           arguments.indices.contains(flag + 1),
           let value = Double(arguments[flag + 1]) {
            return CGFloat(value)
        }
        #endif
        return PocketIonSpec.Distance.edge
    }()

    /// The row of the header, and its round buttons and capsules.
    public static let headerHeight = PocketIonSpec.Button.bar
    /// The search field that stands in for a title.
    public static let fieldHeight = PocketIonSpec.Sheet.field
    /// Header to what is under it.
    public static let underHeader = PocketIonSpec.Sheet.underHeader
    /// Section title to its box.
    public static let underTitle = PocketIonSpec.Distance.underTitle
    /// Between sections.
    public static let section = PocketIonSpec.Distance.section

    /// Above what stays at the bottom.
    public static let pinnedTop = PocketIonSpec.Sheet.pinnedTop
    /// Under what stays at the bottom, to the sheet's edge. The home indicator is in it, except in a full sheet: there it
    /// takes more than this, and what is pinned stays clear of it.
    public static let pinnedBottom = PocketIonSpec.Sheet.pinnedBottom
    /// The list fades out above it over this much.
    public static let pinnedFade = PocketIonSpec.Sheet.pinnedFade

    /// A list opens as high as its rows up to here, else half.
    public static let fittedMax = PocketIonSpec.Sheet.fittedMax
    /// Grey rows while a list comes.
    public static let skeletonRows = PocketIonSpec.Limit.skeletonRows

    /// Grey bars become content, in seconds. Reduce Motion: everything the sheet moves itself.
    public static let contentFade = PocketIonSpec.Motion.Base.fade
    /// A toast and suggestions come up by this much.
    public static let rise = PocketIonSpec.Motion.Base.rise
    /// How long a toast stays, in milliseconds: alone, and with a button in it.
    public static let toast = PocketIonSpec.Toast.plain
    public static let toastWithAction = PocketIonSpec.Toast.withAction
}
