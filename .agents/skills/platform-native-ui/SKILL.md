---
name: platform-native-ui
description: Domain UI, capsule-first geometry, color budget, material, and modal interaction intent across iOS and Android in PocketIon.
---

# Platform-Native UI Intent

Start with [`docs/ue/STANDARD.md`](../../../docs/ue/STANDARD.md): what wins, which part is for what, and every size, colour, word, time and motion. It is made from `specs/ue/ue-spec.json`. Where this page and the standard disagree, the standard counts. The boards, by subject: `docs/ue/index.html`. A PR that changes a screen shows the app next to its board: `python3 scripts/ue-diff.py --app <folder of <board>.png>`.

1. **System-Native Materials & Physics**: Use each OS generation's native material, sheet container, and interruptible spring physics (passing gesture release velocity into settle springs). Respect Reduce Motion, Reduce Transparency, Dynamic Type, and RTL. Never mix conditional mounting (`.transition`) with manual `.offset` on the same layer, and never clip settling springs with fixed unmount timers.
2. **Capsule-First Chrome & 85/8/7 Color Budget**: Use full-pill capsule geometry (`Capsule()` / `RoundedCornerShape(100.dp)`) for primary/destructive CTAs (`>= 48pt/dp`), quick actions, selectors, status badges, and icon carriers (`AntigravityIconBadge`). Keep ~85% of every screen in neutral Obsidian Dark / Ion Porcelain Light surfaces; reserve Ion Blue for primary CTAs and active running energy (anti-blue-flood) and draw semantic chromatic accents strictly from existing DesignSystem / `core-ui` theme tokens (never ad-hoc inline hexes). Maintain `>= 44pt` (iOS) / `48dp` (Android) touch targets.
3. **OS-Generation Boundaries**:
   - **iOS 26+ Liquid Glass**: Use Liquid Glass only on floating navigation/chrome; keep content cards solid/grouped. Omit solid `.presentationBackground(Color)` on partial-detent `.sheet` so iOS 26 floats inset glass at partial detents and transitions cleanly at `.large`.
   - **Android 12+ Dynamic Color**: Keep semantic status hues (`running`, `waiting`, `done`, `merged`, `error`) locked even when Dynamic Color is enabled; avoid heavy blur on Android 10–11.
4. **Modal & Accessibility Discipline**: Never mutate root-switching state synchronously inside a `.sheet`/`.fullScreenCover` callback before `onDismiss` completes; use a single `.sheet(item:onDismiss:)` enum rather than chained sibling `.sheet(isPresented:)` modifiers. On Android Compose, clear sibling overlay/dialog flags atomically on route transitions, and use `clearAndSetSemantics { text = AnnotatedString(...) }` when custom graphics/wordmarks replace text.
5. **Brand Changes**: Present 2–3 visual options before major brand/icon redesigns; edit only `assets/brand/` and run `python3 scripts/render-brand-icons.py`.
