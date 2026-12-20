---
name: scroll-render-perf
description: Enforce PocketIon runtime performance standards for scrolling, live streaming, history paging/prefetch, rich media (HTML/video/image/PDF/Markdown), and high-density code diff lists across iOS, Android, and shared KMP. Activate before modifying chat timelines, scroll engines, Markdown/media renderers, diff/artifact sheets, or paging budgets.
---

# PocketIon Scroll, Render & Paging Performance Skill

Use this skill alongside `.agents/skills/platform-native-ui/SKILL.md` (Section 4) whenever touching chat timelines, history pagination/prefetch, rich-media embeds, Markdown/table/code rendering, diff/artifact sheets, or shared KMP list/interval helpers.

## 1. Scroll-Time State Gating & Subscription Scope

1. **Defer Non-Urgent Updates During Active Scroll**: While the user is dragging or flinging through history (`!isPinnedToBottom`), buffer and coalesce live streaming step deltas and periodic background summary polls (iOS scroll-deferred coalescing with settle cooldown; Android upstream Flow gating before `collectAsStateWithLifecycle`). Flush immediately on scroll settle, explicit user actions (send/approve/expand/retry), or history prepends; keep verification mode synchronous.
2. **Narrow Subscriptions to Active Scope**: Never collect full `syncState` or unfiltered `chatState` in app roots, diff/artifact sheets, or non-active screens. Filter out mutations to inactive `cascadeId`s (e.g., background preloads) and self-writeback UI fields (e.g., `historyPaginationTopStateByCascadeId`) via `distinctUntilChanged` before Compose/SwiftUI schedules invalidation.
3. **Decouple Structural Memoization from Volatile Scroll Metrics**: Never include continuously changing scroll metrics (such as EMA row-height estimates or pixel offsets) in `remember` / cache keys that guard structural calculations (`coveredStepIntervals`, display-item projection); compute structure once per data revision and apply height/offset math in `O(1)`.

## 2. Main-Thread Algorithmic Guardrails (Zero Hidden `O(N²)` / `O(N log N)`)

1. **Zero Per-Row Linear Scans**: Inside `LazyColumn` / `LazyVStack` / cell-binding paths, never call helpers that scan `activeSteps` or `summaries` (`outputSource`, `isSupersededWaitingStep`, `isTerminalErrorStep`, `canRetryErrorStep`, `cleanDisplayFilePath` per line). Precompute `O(1)` lookup maps/sets (`Map<Int, CascadeStep>`, `Set<String>`) once per timeline revision outside the list loop.
2. **Fast-Path Sorted Collections in Shared KMP**: For hot interval/gap utilities (`coveredStepIntervals`), perform a single-pass `O(N)` zero-allocation scan when indices are already non-decreasing, falling back to `distinct().sorted()` only when an out-of-order element is encountered.

## 3. High-Density Lists, Markdown & Multi-Artifact Media

1. **Cross-Scroll Caching for Expensive Formatting & Measurement**:
   - Cache syntax-highlighted diff lines, Markdown code blocks, and Markdown table column widths in bounded cross-scroll LRU / `NSCache` stores keyed by `(contentSignature, theme, fontScale/density)`; skip caching huge multi-MB dumps.
   - On Android, prefer a tiny synchronized `LinkedHashMap(accessOrder = true)` LRU over `android.util.LruCache` for caches tested in pure JVM unit tests (avoids `android.jar` stub nulls).
   - Wire every cross-scroll cache and view pool into iOS memory-warning and Android `onTrimMemory` handlers.
2. **Native Recycled Cells for Homogeneous High-Density Lists (iOS)**: When SwiftUI `LazyVStack` shows measurable frame drops on dense line-by-line views (e.g., multi-file code diffs), use UIKit `UICollectionView` with recycled cells and pre-cached `NSAttributedString`s.
3. **Pool Inline WebViews & Defer Cold Loads While Flinging**: Never instantiate or destroy `WKWebView` / Android `WebView` per scroll-in. Maintain a bounded signature-keyed warm pool (`maxIdle = 4–6`); attach warm signature hits in 0ms, and defer cold `loadHTMLString` / `loadDataWithBaseURL` while the parent list is actively scrolling.
4. **Off-Main Media Decoding & Instant Cache Peek**: Always decode inline images, extract video poster frames, and render PDF thumbnail strips off the main thread (`Dispatchers.Default`/`IO` or detached tasks), checking an `O(1)` synchronous memory cache before showing placeholders or spawning work. Keep inline video on a static poster until explicitly tapped.

## 4. History Paging, Prefetch Granularity & Sheet Latency

1. **Monotonic Adaptive Page-Size Floors**: Dynamic sparse-band expansion (`ChatViewportHistory`) must only **widen** pages (`max(tierBudget, expanded)`), never shrink fast Wi-Fi budgets (`EXCELLENT_WIFI >= NORMAL_WIFI >= CELLULAR_5G`). Keep iOS and Android page-size formulas symmetric and lock invariants with cross-tier unit tests.
2. **Range-Cache-Aware Prefetch Deduplication**: Speculative prefetches write to the range cache without mutating `activeSteps`. Track the last speculatively cached boundary and check `cachedContiguousFloorBefore` before scheduling another speculative fetch so fast Wi-Fi (`depth = 2`) never spins re-fetching an already-cached gap.
3. **Anchor Preservation & Parallel Sheet Loads**: After history prepends, verify anchor drift before calling `scrollToItem` so stable-key tracking preserves fling inertia. In artifact/diff sheets, fetch independent RPCs in parallel and apply presentation settle delays only when cached content is already visible (0ms when empty).

## 5. Verification & Anti-Regression Checklist

- Run `python3 verification/verify_ui_perf_guardrails.py` and `./scripts/verify.py` on every change.
- Add deterministic unit tests for: ① scroll-deferred state gating & settle flush, ② unrelated-conversation / writeback equivalence filtering, ③ cross-tier page-size monotonicity, ④ cache hit/eviction behavior.
- Before claiming frame-rate wins on iOS/Android, verify against a live control baseline (fixed device, session size, warm/cold cache) and state explicitly when an emulator/device was unavailable.
