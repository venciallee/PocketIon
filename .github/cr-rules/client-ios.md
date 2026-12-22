# Client Code Review Rules — iOS / Swift 6 / Extensions

Review only concrete, reachable defects introduced by this PR. Mechanical checks (`semgrep`, `verify_compat_guardrails.py`, `verify_ui_perf_guardrails.py`, `verify_advisory_hygiene.py`, `esdd_inspector.py`) already run in Layer 1 — do not duplicate them.

## Semantic Defect Checks

- **`CLI-IOS-001` Actor Reentrancy & Isolation (`P0`/`P1`)**: Flag actor methods mutating state across an `await` where reentrancy can overwrite newer state or duplicate side effects, or `Task.detached` capturing mutable UI/store state unsafely.
- **`CLI-IOS-002` Main-Thread Blocking (`P0`/`P1`)**: Flag UI updates off `@MainActor`, or synchronous disk I/O, large JSON/Protobuf parsing, `DispatchSemaphore.wait()`, or blocking locks on `@MainActor`.
- **`CLI-IOS-003` Retain Cycles & Lifecycle Leaks (`P1`)**: Flag escaping closures, `Timer`, `NotificationCenter`, Combine `AnyCancellable`, or long-lived `Task`/`AsyncStream` loops strongly capturing `self` without `[weak self]` or teardown cancellation.
- **`CLI-IOS-004` Crash Hazards (`P0`/`P1`)**: Outside test targets, flag force unwraps (`!`), `as!`, unchecked array subscripting, or reachable `fatalError()` on external/persisted data.
- **`CLI-IOS-005` Extension Memory Ceiling (`P0`)**: Under `apps/ios/Extensions/` and `apps/ios/SharedUI/LiveActivity/`, flag un-downsampled image decoding, unbounded history loads, or allocations risking the 30 MB extension ceiling.
- **`CLI-IOS-006` Storage Compatibility (`P1`)**: Flag local persistence / projection schema changes that crash or wipe state on older on-disk files.
- **`CLI-IOS-008` Modal Teardown Races & Accessibility (`P1`/`P2`)**: Flag `.sheet`/`.fullScreenCover`/`.popover` callbacks mutating root-switching state before `onDismiss` completes, chained sibling `.sheet(isPresented:)` on one view, missing `accessibilityLabel`, or fixed-height text clipping under Dynamic Type.
- **`CLI-IOS-009` Hot-Path Allocations & Motion (`P1`/`P2`)**: Flag synchronous `UIImage(data:)`, `NSRegularExpression` compilation, or full-array sort/filter inside SwiftUI `body`/row builders, animated dynamic `.blur`/`.shadow` on dragged surfaces, or high-frequency `TimelineView` loops lacking `accessibilityReduceMotion` guards.

## Test Gap Review (`TEST-GAP-*`)

Use `test_gap_audit` in `context.json`; report in the summary's **Test Gap Review** section (never inline):
- **`TEST-GAP-001` (`P1`)**: For `stale_test_ids`, name the UI test lines still using the old identifier and the replacement identifier (or flag removal without replacement).
- **`TEST-GAP-002` (`P2`)**: For `must_review` UI/UX flows, name 1–3 changed user-visible behaviors and the `AntigravityInteractiveUITests` (+ Android Compose parity) test cases to add/update.
- **`TEST-GAP-003` (`P2`)**: Validate whether any `无需新增用例` waiver holds against the diff.

## Do-Not-Report
Omit style/naming nitpicks, untouched pre-existing issues, speculative risks without a concrete failure path, praise, diff summaries, or Layer 1 findings.
