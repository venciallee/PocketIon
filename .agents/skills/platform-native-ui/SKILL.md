---
name: platform-native-ui
description: Guide PocketIon UI, interaction, capsule-first geometry, material, and motion development across iOS (iOS 26+ Liquid Glass, iOS 18–25 Standard Materials) and Android (Android 16+ Material 3 Expressive, Android 12–15 Material 3 / Material You, Android 10–11 Material 2) using version-adaptive design tokens, spring physics, and shared primitives.
---

# Platform-Native UI, Materials & Motion Skill

Use this skill whenever building or refactoring screens, drawers, sheets, dialogs, popovers, toolbars, or transitions in `apps/ios/` or `apps/android/`.

## 1. Core Principles

1. **Make Things Simple and Safe (`AGENTS.md` Rule 0)**:
   - Every product, feature, and interaction design must embody **Simple = Concise (简洁), Easy to Use (易用), Fluid (流畅), Clear (清晰), Easy to Understand (易懂)** alongside **Safe by default** — favor focused flows, clear hierarchy, plain copy, sensible defaults, and responsive, jank-free interactions over visual clutter or unnecessary controls.
2. **System-Native First, Never Flat Custom Fakes**:
   - Adopt each OS generation's native material, geometry, gesture physics, and sheet container instead of painting flat opaque rectangles with fixed `easeOut` timers.
   - Respect accessibility invariants everywhere: Reduce Motion / Animator Duration Scale, Reduce Transparency / Contrast, Dynamic Type / Font Scale, and RTL layout direction.
3. **Physics Over Fixed Timers**:
   - Use interruptible springs for spatial motion (drawers, sheets, push/pop, press feedback, disclosures, selection pills) and fast non-overshooting effect curves only for opacity/color changes.
   - Never mix conditional mounting (`if mounted` + `.transition(...)`) with manual `.offset(...)` on the same layer, never hardcode `Task.sleep` unmount timers that clip a settling spring, and pass gesture release velocity into settle springs.
4. **Reuse Existing Primitives & Extension Safety**:
   - Read `apps/ios/SharedUI/DesignSystem/` and `apps/android/core-ui/` directly before creating UI primitives; business screens must consume semantic surface, sheet, and motion tokens instead of scattering `#available(...)`, `Build.VERSION.SDK_INT`, or raw spring/tween literals. For brand icons and marks, reuse the SSOT primitives in `apps/ios/SharedUI/Brand/` and `apps/android/core-ui/` instead of ad-hoc assets (follow `.agents/skills/brand-identity/SKILL.md`).
   - Because `apps/ios/SharedUI/DesignSystem/` is also compiled into `PocketIonLiveActivity` and `PocketIonShare`, never call `UIApplication.shared` inside `SharedUI/DesignSystem/`. Keep `apps/ios/Packages/AntigravityData` pure Swift 6 with zero UIKit/SwiftUI imports.
5. **Capsule-First Visual Language (Primary Signature Style)**:
   - Adopt full-pill capsule geometry (`Capsule()` on iOS / `RoundedCornerShape(100.dp)` on Android) as PocketIon's primary contour across interactive chrome and icon carriers — keeping surfaces calm, cohesive, and immediately recognizable across iOS and Android:
     - **Unified Icon Standard (`AntigravityIconBadge` · iOS 26 Liquid Glass Tinted Capsule)**: Always reuse the shared `AntigravityIconBadge` (`34×28pt/dp` full-pill capsule in `apps/ios/SharedUI/DesignSystem/` and `apps/android/core-ui/`) with the closed 7-slot `AntigravityIconTone` (`emerald`, `indigo`, `teal`, `amber`, `coral`, `ionBlue`, `obsidian`) — translucent vertical glass tint (`22–24%` top → `13–14%` bottom), `1pt/dp` crystal rim + subtle top specular highlight (zero offscreen shadows), and a single clean solid rounded glyph (`15pt` SF Symbols `.fill` / `16dp` `Icons.Rounded.*`, or the SSOT monochrome brand mark in `.obsidian`); never hand-roll ad-hoc row icon boxes, nested dual-icons, or bare unframed glyphs in grouped lists.
     - **Actions, Pills & Chips**: Use capsule pills for primary/destructive full-width CTAs (`minHeight: 48pt/dp`), floating/top-bar quick actions (e.g., `Scan QR`), host/permission/filter selectors, status & version badges, and composer prompt capsules — always preserving `≥ 44pt` (iOS) / `48dp` (Android) accessible touch targets.
     - **Grouped List Rhythm**: Pair capsule iconography with solid grouped cards (`18pt/dp` continuous corners), uniform `54pt/dp` rows, inset hairline dividers aligned past the leading icon capsule (`~59pt/dp`), and focused subpages instead of multi-screen inline sprawl.
6. **Neutral Base + Brand Anchor + 6-Hue Chromatic Accent System (Anti-Blue-Flood Rule)**:
   - **85 / 8 / 7 Visual Budget**: Keep ~85% of every screen in calm **Obsidian Dark / Ion Porcelain Light** neutrals (cards, neutral `Done`/`×` header chrome, subtle neutral selected-row fills `surfaceSheetChip`/`surfaceSubtleBox`); reserve **Ion Blue** (`accentPeriwinkle` / `accentCobaltCTA`) strictly for primary CTAs, live running energy, and core agent flow — never pile blue onto sheet headers, full-row washes, and every row icon simultaneously.
   - **Closed 6-Hue Point-Accent Palette (`12–14%` Tinted Carriers Only)**: Draw chromatic accents strictly from the 6 adaptive theme tokens inside compact carriers (`34×28` icon capsules, status chips, checkmarks, dots; never ad-hoc inline hexes or heavy non-warning row washes):
     - **Emerald** (`statusDone`: `#198754` light / `#6FD8A6` dark): connectivity, online/done states, browser/web workflow.
     - **Teal** (`capsuleTeal`: `#0D9488` light / `#5EEAD4` dark): strict review (`Request Review`), language/locale, actions/commands, device files.
     - **Indigo** (`capsuleIndigo`: `#4F46E5` light / `#A5B4FC` dark): appearance/theme, balanced default (`Default`), workspace files & Drive.
     - **Ion Blue** (`accentPeriwinkle`: `#255CE6` light / `#8EB4FF` dark): smart agent autonomy (`Auto`), mentions (`@`), mid-turn messaging, running progress.
     - **Amber** (`statusWaiting`: `#B86E00` light / `#F2B866` dark): approvals, permissions, folders, high-autonomy caution (`Turbo` + subtle amber callout).
     - **Coral** (`statusError`: `#CF372E` light / `#F07167` dark): alerts/notifications, photos/media accent, error/destructive states.
     - **Neutral Elevated** (`surfaceElevated` + `inkReading`/`textPrimary`): monochrome brand marks, About, and system chrome.

## 2. OS Version Design Language Intent

- **iOS 26+ (Liquid Glass)**:
  - Reserve Liquid Glass strictly for floating navigation/chrome (floating tab bars, back bars, pills, popovers); keep content-layer cards on solid/grouped surfaces for legibility.
  - Omit solid `.presentationBackground(Color)` on partial-detent `.sheet` so iOS 26 applies floating inset Liquid Glass at partial detents and transitions cleanly to opaque at `.large`.
  - Apply soft top scroll-edge blur beneath floating Liquid Glass bars, and guard all iOS 26 APIs with `#if compiler(>=6.2)` + `if #available(iOS 26.0, *)` so Xcode 16.x continues compiling.
- **iOS 18–25**: Use `.ultraThinMaterial` / `.regularMaterial` with subtle hairline borders and adaptive shadows for floating chrome, and solid semantic grouped cards for content.
- **Android 16+ (M3 Expressive)**: Drive spatial transitions with expressive springs, rounded corners, tactile press scale, and predictive back.
- **Android 12–15 (M3 / Material You)**: Support wallpaper Dynamic Color when enabled while keeping semantic status colors (`running`, `waiting`, `done`, `error`) locked; use near-critically damped springs.
- **Android 10–11 (M2 Fallback)**: Use static semantic Obsidian Light/Dark surfaces with crisp 1dp hairline borders and conservative shadows (no dynamic color or expensive `RenderEffect` blur).

## 3. Interaction Checklist

1. **Sidebar Drawer**: Drive with a single continuous `0...1` progress and velocity-preserving springs (no `.transition(.offset)` + `.offset` mix) plus subtle background parallax; on iOS keep the drawer full-height edge-to-edge with a straight trailing edge (`0pt`) and adaptive scrim/shadow.
2. **Sheets, Search & Secondary Screens**: Present sheets through the shared adaptive sheet wrapper, auto-focus search cleanly on live presentation, and keep floating back chrome + soft top scroll-edge blur on pushed iOS screens.
3. **Modal Lifecycle & Root Teardown**: Never mutate root-switching state synchronously inside a `.sheet` / `.fullScreenCover` callback before `onDismiss` completes, and never chain multiple `.sheet(isPresented:)` modifiers on one view (use a single `.sheet(item:onDismiss:)` enum or host the modal above the root switcher). On Android Compose, clear sibling overlay/dialog flags atomically on every route transition and keep `CookieManager`/I/O reads off the main thread. Any E2E test covering modal-close + route-switch must perform a real post-transition tap on the destination screen to prove no ghost scrim intercepts touches.
4. **Future OS Generations**: Extend the design-language enum and profile mapping in `SharedUI/DesignSystem/` or `core-ui/` rather than branching inside feature screens.

## 4. UI Performance & Frame-Pacing Guardrails

Enforced automatically by `python3 verification/verify_ui_perf_guardrails.py` (wired into `scripts/verify.py`, Android CI, and iOS CI):

1. **Narrow State Subscriptions & Leaf Isolation**: Outside dedicated chat/review screens, never subscribe to the full `coordinator.chatState` on Android (`collectAsStateWithLifecycle`); project minimal fields with `.map { ... }.distinctUntilChanged()`. On iOS, isolate high-frequency, transient, or modal-mutated `@Observable` store fields (`isDrawerSyncing`, `selectedModelConfig`, `effectivePermissionPreset`, drag progress) in small leaf views/modifiers rather than reading them inside heavy `LazyVStack`/sidebar bodies or large behind-sheet containers hosting a `TextField`/`UIViewRepresentable` (`TextViewAdaptor`).
2. **Avoid Body-Level `.sensoryFeedback(trigger: store.*)` & Gate Picker Rows with `Equatable` (iOS)**: Never attach `.sensoryFeedback(..., trigger: store.<prop>)` to a top-level sheet `body` (forces whole-sheet invalidation on every tap); call `AntigravityHaptics.selection()` directly in the action handler on value change, and wrap picker rows in a thin observer + `Equatable` row (`.equatable()`) so unchanged rows skip `body`.
3. **Stable `Menu` Anchors & Post-Collapse Deferral (iOS)**: Never attach dynamic `.id(...)` inside a SwiftUI `Menu` label or `.id(...)`/`.animation(...)` directly on a `Menu` container (recreating the anchor breaks UIKit's `UIMenu` / Liquid Glass morph). Defer heavy store/persistence selection mutations (`selectHostScope`, `selectHomeProject`, `updatePendingDraftProject`, `updatePendingDraftHost`) past UIKit's `UIMenu` collapse morph (~140ms, keeping verification mode synchronous).
4. **Zero Side Effects During Scroll & Transitions**: Never fire preloads or network calls directly from per-row `.onAppear` (iOS) or `LaunchedEffect` (Android), and defer drawer/sheet-open background refreshes and preloads until the presentation spring settles (~450ms, keeping verification mode synchronous). When a live cache already exists, keep automatic sheet refreshes silent (do not toggle `isRefreshing*` spinners) and guard every `@Observable` store write with `if newValue != oldValue` so unchanged responses cause zero SwiftUI invalidations. Coalesce visible conversation preloads until scrolling settles (`DrawerScrollPreloadCoalescer` + `.onScrollPhaseChange` on iOS; `snapshotFlow { listState.isScrollInProgress }` on Android), and avoid per-keystroke unthrottled full-text search tasks.
5. **Resizable Sheet Detents, Lazy Lists & Low-Overdraw Chrome**:
   - On multi-detent iOS sheets (e.g. `[.fraction(0.80), .large]` / `[.medium, .large]`), avoid `.scrollBounceBehavior(.basedOnSize)` on the primary `ScrollView` (it resists scroll-to-detent handoff when content height sits near the partial detent), avoid `GeometryReader` inside resizable sheet `ScrollView`s (prefer `scaleEffect(x:anchor:)` / `containerRelativeFrame` / native shapes to avoid geometry re-layout passes during detent morphs), initialize conditional disclosure `@State` in `init` rather than flipping it in `.onAppear`, and isolate volatile refresh/quota flags (`isRefreshingModels`, `hasLiveModelCatalog`, `usageQuota`) in leaf views.
   - Render dynamic repo/conversation/context collections in `LazyVStack` / `LazyColumn` with stable keys, hoist query normalization/filtering outside item loops (`remember` / precomputed local vars), keep Android's `AntigravityMaterialSheetContainer` default `shadowElevation = 0.dp` (use M3 tonal surfaces + 1dp hairline borders), avoid offscreen `.shadow(...)` on cards inside resizing Liquid Glass sheets (use hairline borders + elevated fills), and replace large-radius (≥ 16pt) full-height `.shadow(...)` on iOS drawer backdrops with a lightweight trailing `LinearGradient` strip.
6. **iOS Profiling Playbook**: Profile on a real device in Release (`Cmd + I`), inspect `SwiftUI → Long View Body Updates` first to catch hidden behind-sheet parent or `TextViewAdaptor` redraws, and drag-select only the interaction window in `Time Profiler` (expanding `Main Thread → start` with system libraries visible) to separate cold-start `dyld` noise from `CA::Transaction::commit` / `UISheetPresentationController` / `@MainActor` spikes.
