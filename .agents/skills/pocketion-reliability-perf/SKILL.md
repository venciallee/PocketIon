---
name: pocketion-reliability-perf
description: Domain invariants for PocketIon networking, host/session state scoping, retries, message/approval delivery, bounded history paging, cross-scroll caching, composer/IME typing, sheets, app shells, launch motion, and streaming UI.
---

# PocketIon Reliability & Runtime Performance Invariants

## 1. Scoping, Connection & Retries
- **Generation & Identity Scoping**: Scope every async state commit and cache entry by `(account, host, cascadeId, generation)`. Stale late responses from an older generation or another host/account must never overwrite newer state, clear active loading indicators, or drift the selected write target.
- **Rolling Credentials vs. Isolation**: Rolling credential refreshes for the same `(account, host, cascadeId)` must preserve validated cached pages/entries; account, host, or session changes must isolate them.
- **Reachability Evidence**: Discovery timeouts must never mark an actively streaming target offline, and another host succeeding must never vouch for the selected host. Never reset the connection pool on ordinary request timeouts or foreground transitions; rebuild only the broken transport channel with rate limits.
- **Single Retry Owner**: Each logical operation has one retry owner sharing one total deadline across queuing, retries, page shrinking, and fallback. Interactive requests (send/approve/open) take priority over background preloads and probes.

## 2. Messages, Approvals & Bounded History
- **Send-Intent Identity**: Bind each user send intent to one stable client ID across optimistic bubble, outbox, retry, and server echo — never deduplicate solely by text (two deliberate identical sends must remain two messages).
- **Ambiguous Write Timeouts**: When a send or approval times out after dispatch, mark it pending reconciliation and verify with the origin host first; never auto-replay without idempotency and never cross-host submit approvals.
- **Bounded Gap-Only Paging**: Never fall back to full-history fetch or auto-scan to step 0. Merge history pages into gaps only (newer overlapping versions win without rewinding latest cursor). Keep adaptive page-size floors monotonic (`EXCELLENT_WIFI >= NORMAL_WIFI >= CELLULAR_5G`) and deduplicate speculative prefetches against the range cache boundary. Preserve scroll anchor and pixel offset on prepend.

## 3. Caching, Rendering & Concurrency Tests
- **Cross-Scroll Bounded Caches**: Bound caches by both entry count and total bytes, key by `(scope, contentVersion, theme, fontScale)`, skip oversized multi-MB entries, and wire into memory-pressure trim hooks evicting `preload` entries before `active`/`running`/`unread` entries. On Android/KMP, prefer synchronized `LinkedHashMap(accessOrder = true)` over `android.util.LruCache` so pure JVM/common tests work without Android stubs.
- **Zero Per-Row Linear Scans & Warm WebView Pools**: Precompute `O(1)` lookup maps outside list item builders; pool inline WebViews with a bounded warm cache (`maxIdle = 4–6`) and defer cold loads while flinging.
- **Flake-Free Async Tests**: Serialize concurrent per-key writes with monotonic generation checks, guard shared test recorders with `Mutex` / `actor`, and await explicit completion handles rather than fixed sleeps.

## 4. Composer, Sheets, Shells, Motion & Release Budgets
- **Zero-Churn Composer & IME Keystroke Hot Path**: Never animate a composer container or Liquid Glass chrome on raw `draft` text changes (animate only on measured height buckets / structural state changes). On iOS TextKit 2 `UIViewRepresentable`, diff rendering-attribute ranges before calling `removeRenderingAttribute`, cache `(textVersion, width, fontSize)` height measurements while guarding non-finite `sizeThatFits` proposals, call `invalidateIntrinsicContentSize()` only when clamped height changes (including during CJK/Pinyin marked text), short-circuit `updateUIView` when the echoed draft matches `lastSyncedDraft`, and keep plain-text draft/trigger scans `O(1)`-allocation without `NSAttributedString` attribute enumeration. On Android Compose `BasicTextField`, keep `CompositionLocalProvider` (e.g. `LocalClipboardManager`) and plain-text `VisualTransformation.None` referentially stable across keystrokes, cache transformed spans, and never read `onTextLayout` state during composition when no inline chips are present.
- **No Layout/Geometry State-Write Cascades**: Store layout-measured dimensions in plain fields rather than writing snapshot/`@State` state inside `Modifier.layout` or per-frame geometry callbacks; read streaming step snapshots untracked inside timeline cells instead of broad `@Observable` array subscriptions.
- **Keep Static/Short Fast Paths on Unified Components**: Render Android modal sheets in-window (never a `ModalBottomSheet` Dialog window), skip `Lazy*`, `Crossfade`, and pull-to-refresh UIKit bridges (`if isEnabled`) on short or non-refreshable sheets.
- **GPU-Offloaded Large-Surface & Launch Motion**: Drive launch reveals, home scale-ins, and sheet translations via CoreAnimation springs/curves or Compose `graphicsLayer { translationY }`, never main-thread 60/120Hz `CustomAnimation` / `GeometryEffect` or layout `.offset`.
- **Android Release DEX UI Budget**: Keep every Release `dev.antigravity.android.ui.*` and `dev.antigravity.android.core.ui.*` method `< 8,500` code units (strictly below ART's `10,000` cu JIT/AOT compiler ceiling).
- **Multi-Round Release Profiling**: Verify perf, sheet, shell, and launch-motion PRs with multi-round Release build profiles (real device or Release APK/iOS build) rather than single-sample Debug runs.

## 5. Multi-Host Relay Sync
- **Per-Host Health Queries**: Ask every push-health or reachability question with a non-blank host ID (e.g. `hasHealthySummaryStreamForTarget(hostId)`). Never decide a conversation's sync behavior from the selected host's state unless that conversation lives on the selected host.
- **Guaranteed Tail Convergence**: For any open conversation on a reachable host, the covered step range must catch up with the server within two probe intervals regardless of step-stream or summary-push state; treat the step stream as an accelerator and close tail gaps with bounded delta reads.
- **Strict Host Isolation**: Events on host B (failure, recovery, or focus change) must never restart, degrade, or block host A's streams, health, or circuit breaker.
- **Opt-In Liveness Votes**: Only requests that exist to prove liveness may count a transient failure against a host. Slowness evidence may pause optional traffic for that host for a bounded time, but must never reject essential reads or mark a host offline.
- **Shared-Only Sync Decisions**: iOS and Android only open/close conversations and render state; delta merging, stream deferral, and sync retries live exclusively in `shared/`. A new periodic poll in the chat loop replaces an existing one and is never added beside it.

Enforced by the source-scan ratchet in `verification/verify_relay_sync_guards.py`: run `python3 verification/verify_relay_sync_guards.py` (or `--update-baseline` after lowering counts).
