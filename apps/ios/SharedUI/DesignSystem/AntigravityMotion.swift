import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Centralized numeric timing, spring, stagger, and gesture-threshold SSOT for all 8 PocketIon v2 Motion Boards
/// (`153_动效_弹层` through `160_动效_模型切换`).
///
/// What `specs/ue/ue-spec.json` has comes from there. Change any other response, damping, duration, or threshold here once and
/// every surface updates consistently.
public enum PocketIonMotionSpec {
    // MARK: Reduce Motion: one fade for everything (`v2-ds-standard`)
    public static let reduceMotionCrossfadeDuration: Double = PocketIonSpec.Motion.Base.fade

    // MARK: Motion 01 — Sheets & Popovers (`v2-ds-standard` SSOT + Board 153)
    public static let sheetSpringResponse: Double = 0.35
    public static let sheetSpringDamping: Double = 0.86
    public static let sheetScrimFadeDuration: Double = 0.25
    public static let sheetRowFadeDuration: Double = 0.20
    public static let sheetRowStaggerStep: Double = 0.03
    public static let sheetRowStaggerMaxIndex: Int = 5
    public static let sheetRowRiseOffsetPt: CGFloat = 8.0
    public static let popoverSpringResponse: Double = 0.30
    public static let popoverSpringDamping: Double = 0.82
    public static let popoverInitialScale: CGFloat = 0.92
    public static let pressSpringResponse: Double = PocketIonSpec.Motion.Spring.pressResponse
    public static let pressSpringDamping: Double = PocketIonSpec.Motion.Spring.pressDamping
    public static let sheetDismissVelocityThresholdPtPerSec: CGFloat = 600.0
    public static let sheetDismissProgressThreshold: CGFloat = 0.40
    public static let sheetReduceMotionFadeDuration: Double = reduceMotionCrossfadeDuration

    // MARK: Motion 02 — Loading & Progress (Board 154)
    public static let loadingShowDelaySeconds: Double = PocketIonSpec.Wait.show
    public static let loadingFadeInDuration: Double = 0.15
    public static let loadingMinVisibleSeconds: Double = PocketIonSpec.Wait.hold
    public static let ringRotateDuration: Double = 1.00
    public static let ringArcBreatheDuration: Double = 1.40
    public static let ringArcMinFraction: Double = 5.0 / 60.0
    public static let ringArcMaxFraction: Double = 24.0 / 60.0
    public static let skeletonShimmerDuration: Double = 1.20
    public static let skeletonShimmerHighlightOpacity: Double = 0.06
    public static let skeletonReduceMotionTintOpacity: Double = 0.04
    /// On a sheet's glass the bars are a wash of the ink: a solid grey is lighter than the glass in light mode.
    public static let skeletonOnSheetLightOpacity: Double = 0.08
    public static let skeletonOnSheetDarkOpacity: Double = 0.10
    public static let stepSegmentFillDuration: Double = 0.45
    public static let stepSegmentPulseDuration: Double = 1.60
    public static let stepSegmentPulseMinOpacity: Double = 0.60
    public static let caretBlinkPeriodSeconds: Double = 1.00
    public static let doneCheckDrawDuration: Double = 0.22

    // MARK: Motion 03 — Page Transitions & Drawer (Board 155)
    public static let pagePushSpringResponse: Double = 0.35
    public static let pagePushSpringDamping: Double = 1.00
    public static let pagePushParallaxFraction: CGFloat = -0.30
    public static let pagePushDimOpacity: Double = 0.40
    public static let drawerSpringResponse: Double = 0.32
    public static let drawerSpringDamping: Double = 0.90
    public static let pageReduceMotionFadeDuration: Double = reduceMotionCrossfadeDuration

    // MARK: Motion 04 — Dynamic Island & Live Updates (`v2-ds-standard` SSOT + Board 156)
    public static let islandNumericRollDuration: Double = 0.25
    public static let islandStatusDotDuration: Double = 0.15
    public static let islandStatusDotInitialScale: CGFloat = 0.60
    public static let islandExpandSpringResponse: Double = 0.45
    public static let islandExpandSpringDamping: Double = 0.78
    public static let islandContentFadeDuration: Double = 0.18
    public static let islandContentFadeDelay: Double = 0.15
    public static let islandCollapseSpringResponse: Double = 0.35
    public static let islandCollapseSpringDamping: Double = 0.88
    public static let islandAllowedCollapseDelaySeconds: Double = 4.0
    public static let islandDoneEndDelaySeconds: Double = 8.0

    // MARK: Motion 05 — Expand & Collapse (Board 157)
    public static let chevronRotateDuration: Double = 0.20
    public static let expandHeightSpringResponse: Double = PocketIonSpec.Motion.Spring.openResponse
    public static let expandHeightSpringDamping: Double = PocketIonSpec.Motion.Spring.openDamping
    public static let disclosureSpringResponse: Double = 0.30
    public static let disclosureSpringDamping: Double = 0.90
    public static let fadeMaskOutDuration: Double = 0.12
    public static let revealedContentFadeDuration: Double = 0.18
    public static let revealedContentFadeDelay: Double = 0.06
    public static let collapseHeightSpringResponse: Double = PocketIonSpec.Motion.Spring.closeResponse
    public static let collapseHeightSpringDamping: Double = PocketIonSpec.Motion.Spring.closeDamping
    public static let expandReduceMotionFadeDuration: Double = reduceMotionCrossfadeDuration

    // MARK: Motion 06 — Composer (Board 158)
    public static let composerHeightSpringResponse: Double = PocketIonSpec.Motion.Spring.composerResponse
    public static let composerHeightSpringDamping: Double = PocketIonSpec.Motion.Spring.composerDamping
    public static let composerToolbarFadeDelay: Double = 0.12
    public static let composerToolbarFadeDuration: Double = 0.15
    public static let composerModelChipWidthSpringResponse: Double = 0.30
    public static let composerModelChipWidthSpringDamping: Double = 0.82
    public static let composerActionMorphDuration: Double = 0.16
    public static let composerActionInitialScale: CGFloat = 0.70
    public static let composerStopMorphDuration: Double = 0.18
    public static let composerChipSpringResponse: Double = 0.30
    public static let composerChipSpringDamping: Double = 0.80
    public static let composerSendSpringResponse: Double = 0.35
    public static let composerSendSpringDamping: Double = 0.85
    public static let composerQueueSpringResponse: Double = 0.30
    public static let composerQueueSpringDamping: Double = 0.90

    // MARK: Motion 07 — Voice Input (Board 159)
    public static let voiceStartSpringResponse: Double = 0.30
    public static let voiceStartSpringDamping: Double = 0.85
    public static let voiceWaveformFPS: Double = 30.0
    public static let voiceWaveformBarWidthPt: CGFloat = 3.0
    public static let voiceWaveformFadeTailCount: Int = 7
    public static let voiceWordFadeDuration: Double = 0.12
    public static let voiceStopSpringResponse: Double = 0.25
    public static let voiceStopSpringDamping: Double = 1.00
    public static let voiceCancelFadeDuration: Double = 0.15

    // MARK: Motion 08 — Model Switch (Board 160)
    public static let modelPressScale: CGFloat = 0.98
    public static let modelPressDuration: Double = 0.09
    public static let modelOldCheckFadeDuration: Double = 0.09
    public static let modelCardMoveSpringResponse: Double = 0.35
    public static let modelCardMoveSpringDamping: Double = 0.86
    public static let modelEffortGrowSpringResponse: Double = 0.30
    public static let modelEffortGrowSpringDamping: Double = 0.90
    public static let modelCheckDrawDuration: Double = 0.17
    public static let modelRowValueSwapDuration: Double = 0.15
    public static let quotaBarFillDuration: Double = 0.30
}

/// Semantic, physics-driven SwiftUI motion tokens calibrated to Apple HIG and PocketIon v2 Motion Boards (153–160).
///
/// Separates **Spatial** motion (interruptible springs for position, scale, and layout changes)
/// from **Effect** motion (critically damped / ease curves for opacity and tint without overshoot),
/// and degrades cleanly when Reduce Motion is enabled.
public enum AntigravityMotion {

    // MARK: - Motion 01: Sheets & Popovers (Board 153)

    /// Floating sheet entry (`spring response 0.35, damping 0.86`; the one fade when Reduce Motion is on).
    public static func sheetPresent(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.sheetReduceMotionFadeDuration)
            : .spring(
                response: PocketIonMotionSpec.sheetSpringResponse,
                dampingFraction: PocketIonMotionSpec.sheetSpringDamping
            )
    }

    /// Modal sheet backdrop scrim (`250ms ease-out`; the one fade when Reduce Motion is on).
    public static func sheetScrimFade(reduceMotion: Bool = false) -> Animation {
        .easeOut(
            duration: reduceMotion
                ? PocketIonMotionSpec.sheetReduceMotionFadeDuration
                : PocketIonMotionSpec.sheetScrimFadeDuration
        )
    }

    /// Staggered sheet row entrance (`200ms ease-out`, `+30ms` per row capped at 5 rows).
    public static func sheetRowAppear(index: Int, reduceMotion: Bool = false) -> Animation {
        if reduceMotion {
            return .easeOut(duration: PocketIonMotionSpec.sheetReduceMotionFadeDuration)
        }
        let clampedIndex = min(max(index, 0), PocketIonMotionSpec.sheetRowStaggerMaxIndex)
        return .easeOut(duration: PocketIonMotionSpec.sheetRowFadeDuration)
            .delay(Double(clampedIndex) * PocketIonMotionSpec.sheetRowStaggerStep)
    }

    /// Popover / context menu scale from anchor (`spring response 0.30, damping 0.82`).
    public static func popoverPresent(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.sheetReduceMotionFadeDuration)
            : .spring(
                response: PocketIonMotionSpec.popoverSpringResponse,
                dampingFraction: PocketIonMotionSpec.popoverSpringDamping
            )
    }

    /// Velocity-matched spring when releasing an interactive sheet drag gesture.
    public static func sheetDismiss(
        initialVelocity: CGFloat = 0.0,
        reduceMotion: Bool = false
    ) -> Animation {
        if reduceMotion {
            return .easeOut(duration: PocketIonMotionSpec.sheetReduceMotionFadeDuration)
        }
        let clampedVelocity = Double(min(max(initialVelocity, -14.0), 14.0))
        return .interpolatingSpring(
            duration: 0.32,
            bounce: 0.0,
            initialVelocity: clampedVelocity
        )
    }

    // MARK: - Motion 02: Loading & Progress (Board 154)

    /// Brand open-ring continuous rotation (`1000ms linear ∞`; opacity pulse when Reduce Motion is on).
    public static func ringRotate(reduceMotion: Bool = false) -> Animation {
        if reduceMotion {
            return .easeInOut(duration: PocketIonMotionSpec.stepSegmentPulseDuration)
                .repeatForever(autoreverses: true)
        }
        return .linear(duration: PocketIonMotionSpec.ringRotateDuration)
            .repeatForever(autoreverses: false)
    }

    /// Brand open-ring breathing arc sweep (`1400ms ease-in-out ∞`, `5/60 ↔ 24/60`).
    public static func ringArcBreathe(reduceMotion: Bool = false) -> Animation {
        if reduceMotion {
            return .easeInOut(duration: PocketIonMotionSpec.stepSegmentPulseDuration)
                .repeatForever(autoreverses: true)
        }
        return .easeInOut(duration: PocketIonMotionSpec.ringArcBreatheDuration)
            .repeatForever(autoreverses: true)
    }

    /// Skeleton list shimmer sweep (`1200ms linear ∞`). Callers should render static 4% tint when `reduceMotion == true`.
    public static func skeletonShimmer(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .linear(duration: PocketIonMotionSpec.skeletonShimmerDuration)
                .repeatForever(autoreverses: false)
    }

    /// Loading indicator delayed fade-in (`150ms ease-out`, shown only after `loadingShowDelaySeconds`).
    public static func loadingFadeIn(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.loadingFadeInDuration)
    }

    /// Step progress bar segment fill (`450ms ease-out`).
    public static func stepSegmentFill(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.stepSegmentFillDuration)
    }

    /// Active step segment pulse (`1600ms ease-in-out ∞`, `60% ↔ 100%` opacity).
    public static func stepSegmentPulse(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .easeInOut(duration: PocketIonMotionSpec.stepSegmentPulseDuration)
                .repeatForever(autoreverses: true)
    }

    /// Completion checkmark stroke draw (`220ms ease-out`).
    public static func doneCheckDraw(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.doneCheckDrawDuration)
    }

    // MARK: - Motion 03: Page Transitions & Sidebar Drawer (Board 155)

    /// iOS navigation push / pop (`spring response 0.35, damping 1.0`; the one fade on Reduce Motion).
    public static func pagePush(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.pageReduceMotionFadeDuration)
            : .spring(
                response: PocketIonMotionSpec.pagePushSpringResponse,
                dampingFraction: PocketIonMotionSpec.pagePushSpringDamping
            )
    }

    /// Opening transition for the left sidebar drawer (`spring response 0.32, damping 0.90` per Board 155).
    public static func drawerOpen(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.drawerSpringResponse,
                dampingFraction: PocketIonMotionSpec.drawerSpringDamping
            )
    }

    /// Closing transition when dismissing the drawer by tap or button (`spring response 0.32, damping 0.90`).
    public static func drawerClose(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.drawerSpringResponse,
                dampingFraction: PocketIonMotionSpec.drawerSpringDamping
            )
    }

    /// Velocity-preserving spring settle when releasing an interactive drawer drag gesture.
    public static func drawerSettle(
        initialVelocity: CGFloat = 0.0,
        isClosing: Bool = false,
        reduceMotion: Bool = false
    ) -> Animation {
        if reduceMotion {
            return .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
        }
        let clampedVelocity = Double(min(max(initialVelocity, -14.0), 14.0))
        return .interpolatingSpring(
            duration: isClosing ? 0.28 : 0.32,
            bounce: isClosing ? 0.0 : 0.02,
            initialVelocity: clampedVelocity
        )
    }

    /// Converts a raw horizontal gesture velocity (`vx` in pt/s, positive toward open)
    /// into a SwiftUI spring `initialVelocity` normalized toward `targetProgress`.
    public static func normalizedDrawerSpringVelocity(
        horizontalVelocityPtPerSec: CGFloat,
        drawerWidthPt: CGFloat,
        currentProgress: CGFloat,
        targetProgress: CGFloat
    ) -> CGFloat {
        CGFloat(
            SidebarDrawerGestureMath.normalizedSpringVelocity(
                horizontalVelocityPtPerSec: Double(horizontalVelocityPtPerSec),
                drawerWidthPt: Double(drawerWidthPt),
                currentProgress: Double(currentProgress),
                targetProgress: Double(targetProgress)
            )
        )
    }

    /// Matched-geometry Liquid Glass bar morph between pages (`spring 0.32 / 0.90`).
    public static func glassMorph(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.pageReduceMotionFadeDuration)
            : .spring(
                response: PocketIonMotionSpec.drawerSpringResponse,
                dampingFraction: PocketIonMotionSpec.drawerSpringDamping
            )
    }

    /// Interactive navigation pop fallback.
    public static func navigationPop(reduceMotion: Bool = false) -> Animation {
        pagePush(reduceMotion: reduceMotion)
    }

    // MARK: - Motion 04: Dynamic Island & Live Updates (Board 156)

    /// Trailing step count numeric roll (`250ms ease-out`).
    public static func islandNumericRoll(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.islandNumericRollDuration)
    }

    /// Amber / coral status dot appearing in the brand ring gap (`150ms ease-out`).
    public static func islandStatusDot(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.islandStatusDotDuration)
    }

    /// Dynamic Island single expansion on "Needs you" (`spring 0.45 / 0.78`; the one fade on Reduce Motion).
    public static func islandExpand(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.islandExpandSpringResponse,
                dampingFraction: PocketIonMotionSpec.islandExpandSpringDamping
            )
    }

    /// Expanded Island approval content fade-in (`180ms ease-out`, delayed `150ms`).
    public static func islandContentFade(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .easeOut(duration: PocketIonMotionSpec.islandContentFadeDuration)
                .delay(PocketIonMotionSpec.islandContentFadeDelay)
    }

    /// Dynamic Island collapse after approval (`spring 0.35 / 0.88`).
    public static func islandCollapse(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.islandCollapseSpringResponse,
                dampingFraction: PocketIonMotionSpec.islandCollapseSpringDamping
            )
    }

    // MARK: - Motion 05: Expand & Collapse (Board 157)

    /// Disclosure chevron 180° rotation (`200ms ease-in-out`).
    public static func chevronRotate(reduceMotion: Bool = false) -> Animation {
        .easeInOut(duration: reduceMotion ? PocketIonMotionSpec.expandReduceMotionFadeDuration : PocketIonMotionSpec.chevronRotateDuration)
    }

    /// Command dock & diff file height expansion (the `open` spring; the one fade on Reduce Motion).
    public static func expandHeight(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.expandReduceMotionFadeDuration)
            : .spring(
                response: PocketIonMotionSpec.expandHeightSpringResponse,
                dampingFraction: PocketIonMotionSpec.expandHeightSpringDamping
            )
    }

    /// Expanding or collapsing thinking / tool groups, filters, and inline disclosures (`spring 0.30 / 0.90`).
    public static func disclosure(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.expandReduceMotionFadeDuration)
            : .spring(
                response: PocketIonMotionSpec.disclosureSpringResponse,
                dampingFraction: PocketIonMotionSpec.disclosureSpringDamping
            )
    }

    /// Something opens in its place, or closes again. Under Reduce Motion the caller only fades.
    public static func inPlace(opens: Bool) -> Animation {
        opens
            ? .spring(response: PocketIonSpec.Motion.Spring.openResponse, dampingFraction: PocketIonSpec.Motion.Spring.openDamping)
            : .spring(response: PocketIonSpec.Motion.Spring.closeResponse, dampingFraction: PocketIonSpec.Motion.Spring.closeDamping)
    }

    /// Collapse height return (the `close` spring, crisp zero-overshoot close).
    public static func collapseHeight(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.expandReduceMotionFadeDuration)
            : .spring(
                response: PocketIonMotionSpec.collapseHeightSpringResponse,
                dampingFraction: PocketIonMotionSpec.collapseHeightSpringDamping
            )
    }

    /// Bottom gradient mask fading out as long code expands (`120ms linear`).
    public static func fadeMaskOut(reduceMotion: Bool = false) -> Animation {
        .linear(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.fadeMaskOutDuration)
    }

    /// Newly revealed lines fading in a beat after height springs (`180ms ease-out`, `+60ms` delay).
    public static func revealedContentFade(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.expandReduceMotionFadeDuration)
            : .easeOut(duration: PocketIonMotionSpec.revealedContentFadeDuration)
                .delay(PocketIonMotionSpec.revealedContentFadeDelay)
    }

    // MARK: - Motion 06: Composer (Board 158)

    /// Composer height growth per line (the `composer` spring).
    public static func composerHeight(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .linear(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.composerHeightSpringResponse,
                dampingFraction: PocketIonMotionSpec.composerHeightSpringDamping
            )
    }

    /// Expanded composer bottom toolbar fade-in (`150ms ease-out`, delayed `120ms` after height grows).
    public static func composerToolbarFade(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .easeOut(duration: PocketIonMotionSpec.composerToolbarFadeDuration)
                .delay(PocketIonMotionSpec.composerToolbarFadeDelay)
    }

    /// Composer model chip width spring on model/effort switch (`spring 0.30 / 0.82`).
    public static func composerModelChipWidth(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.composerModelChipWidthSpringResponse,
                dampingFraction: PocketIonMotionSpec.composerModelChipWidthSpringDamping
            )
    }

    /// Trailing action slot morph (`mic → send`: `160ms ease-out`, scale `0.7 → 1`).
    public static func composerActionMorph(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.composerActionMorphDuration)
    }

    /// Trailing action shape morph (`send → stop`: `180ms ease-in-out`).
    public static func composerStopMorph(reduceMotion: Bool = false) -> Animation {
        .easeInOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.composerStopMorphDuration)
    }

    /// Attachment chip scaling out of `+` into the chip row (`spring 0.30 / 0.80`).
    public static func composerChipInsert(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.composerChipSpringResponse,
                dampingFraction: PocketIonMotionSpec.composerChipSpringDamping
            )
    }

    /// Sent message lifting into the user bubble (`spring 0.35 / 0.85`).
    public static func composerMessageSend(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.composerSendSpringResponse,
                dampingFraction: PocketIonMotionSpec.composerSendSpringDamping
            )
    }

    /// Queued message collapsing into the "Queued · N" pill while agent runs (`spring 0.30 / 0.90`).
    public static func composerQueuePill(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.composerQueueSpringResponse,
                dampingFraction: PocketIonMotionSpec.composerQueueSpringDamping
            )
    }

    // MARK: - Motion 07: Voice Input (Board 159)

    /// Voice dictation bar morph (`mic → 38pt stop`, grows to 2 rows: `spring 0.30 / 0.85`).
    public static func voiceStartMorph(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.voiceStartSpringResponse,
                dampingFraction: PocketIonMotionSpec.voiceStartSpringDamping
            )
    }

    /// Streaming transcript word fade-in (`120ms ease-out`).
    public static func voiceWordFade(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.voiceWordFadeDuration)
    }

    /// Voice stop returning to editable typing state (`spring 0.25 / 1.0`).
    public static func voiceStopMorph(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.voiceStopSpringResponse,
                dampingFraction: PocketIonMotionSpec.voiceStopSpringDamping
            )
    }

    /// Voice cancel (`×` or swipe left) fading out (`150ms ease-in`).
    public static func voiceCancelFade(reduceMotion: Bool = false) -> Animation {
        .easeIn(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.voiceCancelFadeDuration)
    }

    // MARK: - Motion 08: Model Switch (Board 160)

    /// Model row press compression (`scale 0.98`, `90ms ease-out`).
    public static func modelPressScale(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: PocketIonMotionSpec.modelPressDuration)
    }

    /// Previous checkmark exit (`90ms ease-in`).
    public static func modelOldCheckFade(reduceMotion: Bool = false) -> Animation {
        .easeIn(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.modelOldCheckFadeDuration)
    }

    /// Selected model card frame move (`matchedGeometryEffect`) & sibling row reflow (`spring 0.35 / 0.86`).
    public static func modelCardMove(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.modelCardMoveSpringResponse,
                dampingFraction: PocketIonMotionSpec.modelCardMoveSpringDamping
            )
    }

    /// Thinking effort segmented control expanding inside newly selected model card (`spring 0.30 / 0.90`).
    public static func modelEffortGrow(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.modelEffortGrowSpringResponse,
                dampingFraction: PocketIonMotionSpec.modelEffortGrowSpringDamping
            )
    }

    /// New checkmark stroke trim `0 → 1` (`170ms ease-out`).
    public static func modelCheckDraw(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.modelCheckDrawDuration)
    }

    /// `+` sheet model summary row swap (`150ms ease-out`).
    public static func modelRowValueSwap(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.modelRowValueSwapDuration)
    }

    /// Quota progress bar smooth fill (`300ms ease-out`).
    public static func quotaBarFill(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : PocketIonMotionSpec.quotaBarFillDuration)
    }

    // MARK: - Shared Controls & Backward-Compatible Presets

    /// In-sheet sub-page push/pop (e.g. Model ↔ Usage).
    public static func sheetSubpage(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeInOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(response: 0.34, dampingFraction: 0.86)
    }

    /// Sliding pill / segmented control indicator & selection toggles.
    public static func selectionPill(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeInOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(response: 0.28, dampingFraction: 0.80)
    }

    /// Tactile micro-spring for button press scale / release rebound (the `press` spring).
    public static func pressFeedback(reduceMotion: Bool = false) -> Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
            : .spring(
                response: PocketIonMotionSpec.pressSpringResponse,
                dampingFraction: PocketIonMotionSpec.pressSpringDamping
            )
    }

    /// Standard Reduce Motion cross-fade (no scale or slide per `v2-ds-standard`).
    public static func reduceMotionCrossfade() -> Animation {
        .easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration)
    }

    /// A fade with a length of its own; the one fade when Reduce Motion is on.
    public static func fade(_ duration: Double, reduceMotion: Bool) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : duration)
    }

    /// Dimmed scrim opacity transitions.
    public static func scrimFade(reduceMotion: Bool = false) -> Animation {
        sheetScrimFade(reduceMotion: reduceMotion)
    }

    /// Subtle tint / border / copy-state confirmation transitions.
    public static func stateTint(reduceMotion: Bool = false) -> Animation {
        .easeInOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : 0.18)
    }

    /// Lightweight crossfade for filtered lists and live status indicators.
    public static func contentCrossfade(reduceMotion: Bool = false) -> Animation {
        .easeOut(duration: reduceMotion ? PocketIonMotionSpec.reduceMotionCrossfadeDuration : 0.18)
    }
}

public typealias PocketIonMotion = AntigravityMotion

/// Extension-safe tactile haptic helpers for iOS controls (never references `UIApplication.shared`).
///
/// Per Section 4 UI Performance Guardrails, invoke these directly inside button/selection action handlers
/// rather than attaching body-level `.sensoryFeedback(..., trigger: store.*)` modifiers to sheets.
@MainActor
public enum AntigravityHaptics {
    public static func selection() {
        #if canImport(UIKit) && os(iOS)
        let generator = UISelectionFeedbackGenerator()
        generator.selectionChanged()
        #endif
    }

    public static func lightImpact() {
        #if canImport(UIKit) && os(iOS)
        let generator = UIImpactFeedbackGenerator(style: .light)
        generator.impactOccurred()
        #endif
    }

    public static func softImpact() {
        #if canImport(UIKit) && os(iOS)
        let generator = UIImpactFeedbackGenerator(style: .soft)
        generator.impactOccurred()
        #endif
    }

    /// Warning notification haptic (Board 156: Dynamic Island / "Needs you" approval alert).
    public static func warningNotification() {
        #if canImport(UIKit) && os(iOS)
        let generator = UINotificationFeedbackGenerator()
        generator.notificationOccurred(.warning)
        #endif
    }

    /// Success notification haptic (approval allowed / task done / copy confirmed).
    public static func successNotification() {
        #if canImport(UIKit) && os(iOS)
        let generator = UINotificationFeedbackGenerator()
        generator.notificationOccurred(.success)
        #endif
    }

    /// Error notification haptic (destructive failure / rejected action).
    public static func errorNotification() {
        #if canImport(UIKit) && os(iOS)
        let generator = UINotificationFeedbackGenerator()
        generator.notificationOccurred(.error)
        #endif
    }
}

public typealias PocketIonHaptics = AntigravityHaptics
