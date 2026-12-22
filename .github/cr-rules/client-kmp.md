# Client Code Review Rules — KMP / Kotlin / Android / Swift Bridge

Review only concrete, reachable defects introduced by this PR. Mechanical checks (`semgrep`, `verify_compat_guardrails.py`, `verify_ui_perf_guardrails.py`, `verify_advisory_hygiene.py`) already run in Layer 1 — do not duplicate them.

## KMP & Bridge (`CLI-KMP-*`)
- **`CLI-KMP-001` Flow / Coroutine Cancellation (`P1`)**: Flag Kotlin `Flow`/`StateFlow`/`suspend` bridged to Swift without cancellation binding, or mismatched Ktor/JVM/`@MainActor` threading assumptions.
- **`CLI-KMP-002` Contract Parity (`P1`)**: Flag protocol DTO or wire-schema changes made on one side (`shared/`, `AntigravityData`, `mac-companion-bridge.py`) without updating its mirror counterpart.
- **`CLI-KMP-003` `commonMain` Purity (`P1`)**: Flag platform-specific or blocking calls leaking into `commonMain`.
- **`CLI-KMP-004` Umbrella Bloat (`P2`)**: Flag unnecessary `export(...)` additions in `shared/umbrella/build.gradle.kts`.

## Android / Kotlin (`CLI-AND-*`)
- **`CLI-AND-001` Swallowed `CancellationException` (`P0`/`P1`)**: Flag broad `catch (e: Exception)` / `catch (t: Throwable)` in `suspend` blocks that fail to rethrow `CancellationException`.
- **`CLI-AND-002` Main Thread & ANR Hazards (`P0`/`P1`)**: Flag `runBlocking` on UI threads, `SharedPreferences.commit()`, uncached `SharedPreferences`/`AppGraph.init` reads on Frame 0, `CookieManager` reads in click callbacks, synchronous `BitmapFactory`/Base64 decoding in composition, or disk/network I/O on `Dispatchers.Main`.
- **`CLI-AND-003` Context Leaks (`P1`)**: Flag static/singleton references to `Activity` or `View` `Context`.
- **`CLI-AND-004` Compose Side Effects & Overlays (`P1`/`P2`)**: Flag I/O directly in Composable bodies, route transitions that leave sibling overlay/dialog flags set, layout-phase `.offset` for continuous drags (use `graphicsLayer`), heterogeneous `LazyColumn` items missing `contentType`, or unmemoized hot-path `Regex`/`Brush` allocations.
- **`CLI-AND-005` Process Death & Binder Limits (`P1`)**: Flag large payloads in `Bundle`/`Intent` or critical flow state missing `SavedStateHandle`.
- **`CLI-AND-006` Background & Resource Leaks (`P1`)**: Flag unguarded Android 12+ foreground-service launches or unclosed `Cursor`/`WakeLock`/streams outside `use {}`/`finally`.
- **`CLI-AND-007` R8 Safety (`P1`)**: Flag reflection/JNI/`kotlinx-serialization` types missing `@Keep` or ProGuard keep rules.

## Test Gap Review (`TEST-GAP-*`)
Report in the summary's **Test Gap Review** section (never inline):
- **`TEST-GAP-101` (`P1`)**: For `kmp-core`/`rpc-relay`/`sync-store`/`auth` signals, name the changed transition and the `commonTest` (preferred over `jvmTest` so `iosSimulatorArm64Test` also runs) or `AntigravityDataTests` case needed.
- **`TEST-GAP-102` (`P2`)**: Flag timing-sensitive real-time assertions not tied to policy constants.
- **`TEST-GAP-103` (`P2`)**: Flag missing sibling-platform tests when `cross-platform` signals fire.

## Do-Not-Report
Omit style/naming nitpicks, untouched code, speculative risks without a failure path, praise, and Layer 1 findings.
