import Foundation

/// Pure Swift width-allocation math for a 2-pill horizontal selector row (e.g. Home workspace +
/// branch pills) so neither pill can starve or collapse the other when a repository or branch name
/// is long.
///
/// - When both pills fit within the available width, each keeps its intrinsic width.
/// - When the pair overflows, any pill that fits within half the budget keeps its full width and
///   the longer sibling takes all remaining space (truncating its label tail).
/// - When both pills exceed half the budget, they split the width evenly so both stay readable.
public struct BalancedPillWidthAllocation: Equatable, Sendable {
    public let primary: Double
    public let secondary: Double

    public init(primary: Double, secondary: Double) {
        self.primary = primary
        self.secondary = secondary
    }

    public static func allocate(
        availableWidth: Double,
        spacing: Double,
        primaryIdeal: Double,
        secondaryIdeal: Double
    ) -> BalancedPillWidthAllocation {
        let safePrimary = max(0.0, primaryIdeal)
        let safeSecondary = max(0.0, secondaryIdeal)
        let effectiveSpacing = safeSecondary > 0.0 ? max(0.0, spacing) : 0.0
        let budget = max(0.0, availableWidth - effectiveSpacing)
        guard budget > 0.0 else {
            return BalancedPillWidthAllocation(primary: 0.0, secondary: 0.0)
        }
        if safeSecondary <= 0.0 {
            return BalancedPillWidthAllocation(primary: min(safePrimary, budget), secondary: 0.0)
        }
        if safePrimary + safeSecondary <= budget {
            return BalancedPillWidthAllocation(primary: safePrimary, secondary: safeSecondary)
        }
        let primaryShare = floor(budget * 0.5)
        let secondaryShare = budget - primaryShare
        if safePrimary <= primaryShare {
            return BalancedPillWidthAllocation(
                primary: safePrimary,
                secondary: max(0.0, budget - safePrimary)
            )
        }
        if safeSecondary <= secondaryShare {
            return BalancedPillWidthAllocation(
                primary: max(0.0, budget - safeSecondary),
                secondary: safeSecondary
            )
        }
        return BalancedPillWidthAllocation(primary: primaryShare, secondary: secondaryShare)
    }
}
